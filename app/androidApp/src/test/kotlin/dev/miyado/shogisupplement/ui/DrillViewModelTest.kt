package dev.miyado.shogisupplement.ui

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.miyado.shogisupplement.auth.AuthUser
import dev.miyado.shogisupplement.auth.FakeAuthRepository
import dev.miyado.shogisupplement.blunder.Score
import dev.miyado.shogisupplement.board.ShogiBoard
import dev.miyado.shogisupplement.board.ShogiMove
import dev.miyado.shogisupplement.board.ShogiSquare
import dev.miyado.shogisupplement.classify.ClassificationResult
import dev.miyado.shogisupplement.db.DrillRepository
import dev.miyado.shogisupplement.db.GameRepository
import dev.miyado.shogisupplement.db.SettingsRepository
import dev.miyado.shogisupplement.db.ShogiSupplementDatabase
import dev.miyado.shogisupplement.db.SqlDelightDrillRepository
import dev.miyado.shogisupplement.db.SqlDelightGameRepository
import dev.miyado.shogisupplement.db.SqlDelightSettingsRepository
import dev.miyado.shogisupplement.engine.Engine
import dev.miyado.shogisupplement.engine.PvInfo
import dev.miyado.shogisupplement.judge.Judgement
import dev.miyado.shogisupplement.judge.VerdictKind
import dev.miyado.shogisupplement.pipeline.BlunderReport
import dev.miyado.shogisupplement.ui.common.PvExtState
import dev.miyado.shogisupplement.ui.drill.DrillUiState
import dev.miyado.shogisupplement.ui.drill.DrillViewModel
import dev.miyado.shogisupplement.ui.drill.formatDrillElapsedTime
import dev.miyado.shogisupplement.upload.FakeUploadRepository
import dev.miyado.shogisupplement.upload.UploadOrchestrator
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * DrillViewModel.extendBestPv（読み筋のオンデマンド延長・結果画面の「最善」タブ）の単体テスト。
 *
 * インメモリDB + FakeEngine を注入して検証する（AccountViewModelTest と同じ流儀）。
 * PvExtensionRunner 本体の合法性検証ロジックは ReportViewModel 側と共通（PvExtensionRunner.kt）
 * のため、ここでは DrillViewModel 経由の結線（状態遷移・DB反映・Result.blunder差し替え）を検証する。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DrillViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    // 平手初期局面。sente 番。
    private val sfenBefore = ShogiBoard().toSfen()

    @Before
    fun setUp() {
        // Robolectric の sandbox で JDBC が先に初期化されても、通常のテストの
        // クラスローダーから見える SQLite ドライバーを登録する。
        Class.forName("org.sqlite.JDBC")
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** analyzeSfen の呼び出しに対し、固定の pv（1本のみ）を返すフェイクエンジン。 */
    private class FixedPvEngine(private val pv: List<String>) : Engine {
        var quitCount = 0
            private set

        override fun analyze(moves: List<String>, nodes: Int): List<PvInfo> =
            listOf(PvInfo(multipv = 1, score = Score.Cp(0), pv = pv, nodes = 0L))

        override fun analyzeSfen(sfen: String, additionalMoves: List<String>, nodes: Int, multiPv: Int): List<PvInfo> =
            listOf(PvInfo(multipv = 1, score = Score.Cp(0), pv = pv, nodes = 0L))

        override fun quit() {
            quitCount++
        }

        override fun newGame() {}
    }


    /** 同一インメモリDBを共有する GameRepository/DrillRepository/SettingsRepository の組。 */
    private class TestRepos(
        val game: GameRepository,
        val drill: DrillRepository,
        val settings: SettingsRepository,
    )

    private fun createDb(): TestRepos {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        ShogiSupplementDatabase.Schema.create(driver)
        val database = ShogiSupplementDatabase(driver)
        return TestRepos(SqlDelightGameRepository(database), SqlDelightDrillRepository(database), SqlDelightSettingsRepository(database))
    }

    /**
     * ドリル候補を1件seedし、DrillViewModel を生成して「降参」で即座に結果画面
     * （DrillUiState.Result）へ遷移させる。best_pv は "7g7f 3c3d"（2手）を持つ。
     */
    private fun buildVmAtResult(
        repos: TestRepos = createDb(),
        engineFactory: (() -> Engine)? = null,
        uploadOrchestrator: UploadOrchestrator? = null,
    ): DrillViewModel {
        val report = BlunderReport(
            ply = 1,
            side = "sente",
            moveUsi = "1g1f",
            bestUsi = "7g7f",
            lossWp = 0.1,
            classification = ClassificationResult(
                category = "駒損（タクティクス）",
                diffMaterial = 0,
                punishChecks = 0,
                tookMovedPiece = false,
                missedMateIn = null,
            ),
            judgement = Judgement(
                kind = VerdictKind.TARGET,
                verdict = "○ 出題対象",
                note = "テスト用",
                problem = "テスト問題",
                priority = 1.0,
            ),
            bestPv = "7g7f 3c3d",
        )
        val gameId = repos.game.seedFixtureBlunder(
            fileName = "test.kif",
            contentHash = "test-hash-${System.nanoTime()}",
            rating = 1750,
            coefVersion = "test",
            report = report,
            sfenBefore = sfenBefore,
            userSide = "sente",
        )
        // getDrillAttemptsNotUploadedは棋譜アップロード済みの解答のみを対象にする
        repos.game.updateUploadedAt(gameId, 1L)
        val vm = DrillViewModel(
            gameRepository = repos.game,
            drillRepository = repos.drill,
            settingsRepository = repos.settings,
            engineFactory = engineFactory,
            ioDispatcher = testDispatcher,
            drillAttemptSync = uploadOrchestrator,
        )
        vm.onSurrender()
        return vm
    }

    /** ドリル候補を1件seedし、出題中（DrillUiState.Question）のDrillViewModelを返す。 */
    private fun buildVmAtQuestion(
        repos: TestRepos = createDb(),
        ioDispatcher: CoroutineDispatcher = testDispatcher,
        monotonicNowMs: (() -> Long)? = null,
    ): DrillViewModel {
        val report = BlunderReport(
            ply = 1,
            side = "sente",
            moveUsi = "1g1f",
            bestUsi = "7g7f",
            lossWp = 0.1,
            classification = ClassificationResult(
                category = "駒損（タクティクス）",
                diffMaterial = 0,
                punishChecks = 0,
                tookMovedPiece = false,
                missedMateIn = null,
            ),
            judgement = Judgement(
                kind = VerdictKind.TARGET,
                verdict = "○ 出題対象",
                note = "テスト用",
                problem = "テスト問題",
                priority = 1.0,
            ),
            bestPv = "7g7f 3c3d",
        )
        repos.game.seedFixtureBlunder(
            fileName = "test.kif",
            contentHash = "test-hash-question-${System.nanoTime()}",
            rating = 1750,
            coefVersion = "test",
            report = report,
            sfenBefore = sfenBefore,
            userSide = "sente",
        )
        return if (monotonicNowMs != null) {
            DrillViewModel(
                gameRepository = repos.game,
                drillRepository = repos.drill,
                settingsRepository = repos.settings,
                ioDispatcher = ioDispatcher,
                monotonicNowMs = monotonicNowMs,
            )
        } else {
            DrillViewModel(
                gameRepository = repos.game,
                drillRepository = repos.drill,
                settingsRepository = repos.settings,
                ioDispatcher = ioDispatcher,
            )
        }
    }

    private fun sfenAtLineEnd(bestPv: String): String {
        val board = ShogiBoard.fromSfen(sfenBefore)
        bestPv.split(" ").filter { it.isNotBlank() }.forEach { board.push(ShogiMove.fromUsi(it)) }
        return board.toSfen()
    }

    @Test
    fun onSurrender_transitionsToResult_andStartsDrillAutoUpload() {
        val repos = createDb()
        val upload = FakeUploadRepository()
        val auth = FakeAuthRepository(initialUser = AuthUser("uid1"))
        repos.settings.saveAutoUpload(true)
        val orchestrator = UploadOrchestrator(
            authRepository = auth,
            uploadRepository = upload,
            dbRepository = repos.game,
            drillRepository = repos.drill,
            settingsRepository = repos.settings,
        )

        val vm = buildVmAtResult(repos, uploadOrchestrator = orchestrator)

        assertTrue("解答直後は通信完了を待たず Result へ遷移する", vm.state.value is DrillUiState.Result)
        assertEquals("Result 後に次の一手の成績送信が開始される", 1, upload.drillAttemptCalls.size)
    }

    // ─── 成功: bestPv が伸びる ─────────────────────────────────────────────────

    @Test
    fun extendBestPv_success_appendsToStateAndDb() {
        val repos = createDb()
        val engine = FixedPvEngine(pv = listOf("2g2f"))
        val vm = buildVmAtResult(repos, engineFactory = { engine })

        val before = vm.state.value as DrillUiState.Result
        assertEquals("7g7f 3c3d", before.blunder.bestPv)

        vm.extendBestPv(sfenAtLineEnd(before.blunder.bestPv!!))

        val after = vm.state.value as DrillUiState.Result
        assertEquals("7g7f 3c3d 2g2f", after.blunder.bestPv)
        assertTrue("延長成功後は pvExtState からエントリが消える", vm.pvExtState.value[after.blunder.id] == null)
        // DB側も更新されていること
        val persisted = repos.game.getReports(after.blunder.gameId).first { it.id == after.blunder.id }
        assertEquals("7g7f 3c3d 2g2f", persisted.bestPv)
        assertEquals(1, engine.quitCount)
    }

    @Test
    fun extendUserLine_ユーザーのラインだけを伸ばし最善手順は書き換えない() {
        val repos = createDb()
        val engine = FixedPvEngine(pv = listOf("2g2f"))
        val vm = buildVmAtResult(repos, engineFactory = { engine })

        val before = vm.state.value as DrillUiState.Result
        assertEquals("7g7f 3c3d", before.blunder.bestPv)
        assertEquals(emptyList<String>(), before.userLineExtension)

        vm.extendUserLine(sfenAtLineEnd(before.blunder.bestPv!!))

        val after = vm.state.value as DrillUiState.Result
        assertEquals(listOf("2g2f"), after.userLineExtension)
        assertEquals("最善手順は触らない", "7g7f 3c3d", after.blunder.bestPv)
        val persisted = repos.game.getReports(after.blunder.gameId).first { it.id == after.blunder.id }
        assertEquals("DBのbest_pvも書き換わらない", "7g7f 3c3d", persisted.bestPv)
        assertTrue("延長成功後は pvExtState からエントリが消える", vm.pvExtState.value[after.blunder.id] == null)
        assertEquals(1, engine.quitCount)
    }

    // ─── 非合法PVの切り詰め ────────────────────────────────────────────────────

    @Test
    fun extendBestPv_truncatesIllegalContinuation() {
        // 2g2f の次（後手番）に "9i9h"（先手専用の表記・後手番では非合法）を続けて返す
        // フェイク。先頭手（2g2f）は合法だが2手目が非合法なため、truncateToLegalPrefix で
        // 2手目を切り捨てて1手だけ連結されることを検証する。
        val engine = FixedPvEngine(pv = listOf("2g2f", "9i9h"))
        val vm = buildVmAtResult(engineFactory = { engine })

        val before = vm.state.value as DrillUiState.Result
        vm.extendBestPv(sfenAtLineEnd(before.blunder.bestPv!!))

        val after = vm.state.value as DrillUiState.Result
        assertEquals("7g7f 3c3d 2g2f", after.blunder.bestPv)
    }

    // ─── エラー状態への遷移 ────────────────────────────────────────────────────

    @Test
    fun extendBestPv_emptyPv_setsErrorState() {
        val engine = FixedPvEngine(pv = emptyList())
        val vm = buildVmAtResult(engineFactory = { engine })

        val before = vm.state.value as DrillUiState.Result
        vm.extendBestPv(sfenAtLineEnd(before.blunder.bestPv!!))

        val after = vm.state.value as DrillUiState.Result
        // bestPv は変化しない（DB更新前にエラーになるため）
        assertEquals("7g7f 3c3d", after.blunder.bestPv)
        assertTrue(vm.pvExtState.value[after.blunder.id] is PvExtState.Error)
    }

    @Test
    fun extendBestPv_illegalFirstMove_setsErrorState() {
        // 開始局面（sfenAtLineEnd）で明らかに非合法な手（自陣の空きマスへの着手）を返す。
        val engine = FixedPvEngine(pv = listOf("5e5d"))
        val vm = buildVmAtResult(engineFactory = { engine })

        val before = vm.state.value as DrillUiState.Result
        vm.extendBestPv(sfenAtLineEnd(before.blunder.bestPv!!))

        val after = vm.state.value as DrillUiState.Result
        assertEquals("7g7f 3c3d", after.blunder.bestPv)
        assertTrue(vm.pvExtState.value[after.blunder.id] is PvExtState.Error)
    }

    @Test
    fun extendBestPv_noEngineFactory_setsErrorState() {
        val vm = buildVmAtResult(engineFactory = null)

        val before = vm.state.value as DrillUiState.Result
        vm.extendBestPv(sfenAtLineEnd(before.blunder.bestPv!!))

        val after = vm.state.value as DrillUiState.Result
        assertEquals("7g7f 3c3d", after.blunder.bestPv)
        assertTrue(vm.pvExtState.value[after.blunder.id] is PvExtState.Error)
    }

    @Test
    fun extendBestPv_notInResultState_isNoOp() {
        // Question 状態のまま呼んでも何も起きない（対象は現在出題中の blunder のみ）。
        val vm = buildVmAtQuestion()
        assertTrue(vm.state.value is DrillUiState.Question)

        vm.extendBestPv(sfenAtLineEnd("7g7f 3c3d"))

        assertTrue(vm.state.value is DrillUiState.Question)
        assertNull(vm.pvExtState.value[(vm.state.value as DrillUiState.Question).blunder.id])
    }

    // ─── 読み筋の連続入力（自己説明） ─────────────────────────────────────────

    @Test
    fun questionToSavedAnswerAndNextRound() {
        val repos = createDb()
        val vm = buildVmAtQuestion(repos)
        val question = vm.state.value as DrillUiState.Question
        assertEquals(sfenBefore, question.sfenCurrent)
        assertEquals(0, question.attemptCount)
        assertEquals(1, question.totalCandidates)

        vm.onSquareTapped(ShogiSquare(7, 7))
        val selected = vm.state.value as DrillUiState.Question
        assertEquals(ShogiSquare(7, 7), selected.selectedFrom)
        assertTrue(ShogiSquare(7, 6) in selected.legalDestinations)

        vm.onSquareTapped(ShogiSquare(7, 6))
        val moved = vm.state.value as DrillUiState.Question
        assertEquals(listOf("7g7f"), moved.moves)
        assertEquals(ShogiBoard.fromSfen(sfenBefore).also { it.push(ShogiMove.fromUsi("7g7f")) }.toSfen(), moved.sfenCurrent)

        vm.submitAnswer()
        val result = vm.state.value as DrillUiState.Result
        assertTrue(result.drillResult.isCorrect)
        assertEquals("7g7f", result.drillResult.userMoveUsi)
        val attempts = repos.drill.getDrillAttempts(question.blunder.id)
        assertEquals(1, attempts.size)
        assertEquals("7g7f", attempts.single().userMoveUsi)
        assertTrue(attempts.single().isCorrect)

        vm.loadNextQuestion()
        val next = vm.state.value as DrillUiState.Question
        assertEquals(question.blunder.id, next.blunder.id)
        assertEquals(1, next.attemptCount)
        assertEquals(sfenBefore, next.sfenCurrent)
        assertTrue(next.moves.isEmpty())
    }

    @Test
    fun onSquareTapped_appliesMoveButStaysInQuestion_andAccumulatesMoves() {
        val vm = buildVmAtQuestion()

        // 7g7f（先手の飛車先の歩を突く）を選択→確定
        vm.onSquareTapped(ShogiSquare(7, 7))
        vm.onSquareTapped(ShogiSquare(7, 6))

        val afterFirst = vm.state.value as DrillUiState.Question
        assertEquals(listOf("7g7f"), afterFirst.moves)
        assertEquals(ShogiBoard.fromSfen(sfenBefore).also { it.push(ShogiMove.fromUsi("7g7f")) }.toSfen(), afterFirst.sfenCurrent)

        // 続けて後手の応手（3c3d）も同じ盤へ積める（読み筋の続き）
        vm.onSquareTapped(ShogiSquare(3, 3))
        vm.onSquareTapped(ShogiSquare(3, 4))

        val afterSecond = vm.state.value as DrillUiState.Question
        assertEquals(listOf("7g7f", "3c3d"), afterSecond.moves)
    }

    @Test
    fun submitAnswer_判定中も出題状態のまま盤の入力を保つ() {
        // 判定を止めておくため、IOだけ手動で進めるdispatcherにする。
        val io = StandardTestDispatcher(TestCoroutineScheduler())
        val vm = buildVmAtQuestion(ioDispatcher = io)
        io.scheduler.advanceUntilIdle() // 出題の読み込みだけ先に流す
        vm.onSquareTapped(ShogiSquare(7, 7))
        vm.onSquareTapped(ShogiSquare(7, 6))

        vm.submitAnswer()

        val judging = vm.state.value as DrillUiState.Question
        assertTrue("判定中は出題状態のまま", judging.isJudging)
        assertEquals("指した手が残る", listOf("7g7f"), judging.moves)
    }

    @Test
    fun undoLastMove_removesOnlyLastMove() {
        val vm = buildVmAtQuestion()
        vm.onSquareTapped(ShogiSquare(7, 7))
        vm.onSquareTapped(ShogiSquare(7, 6))
        vm.onSquareTapped(ShogiSquare(3, 3))
        vm.onSquareTapped(ShogiSquare(3, 4))
        assertEquals(listOf("7g7f", "3c3d"), (vm.state.value as DrillUiState.Question).moves)

        vm.undoLastMove()

        val afterUndo = vm.state.value as DrillUiState.Question
        assertEquals(listOf("7g7f"), afterUndo.moves)
        assertEquals(ShogiBoard.fromSfen(sfenBefore).also { it.push(ShogiMove.fromUsi("7g7f")) }.toSfen(), afterUndo.sfenCurrent)
    }

    @Test
    fun undoLastMove_onEmptyMoves_isNoOp() {
        val vm = buildVmAtQuestion()
        vm.undoLastMove()
        assertEquals(emptyList<String>(), (vm.state.value as DrillUiState.Question).moves)
    }

    @Test
    fun resetMoves_clearsAllMovesAndRestoresQuestionSfen() {
        val vm = buildVmAtQuestion()
        vm.onSquareTapped(ShogiSquare(7, 7))
        vm.onSquareTapped(ShogiSquare(7, 6))
        vm.onSquareTapped(ShogiSquare(3, 3))
        vm.onSquareTapped(ShogiSquare(3, 4))

        vm.resetMoves()

        val afterReset = vm.state.value as DrillUiState.Question
        assertEquals(emptyList<String>(), afterReset.moves)
        assertEquals(sfenBefore, afterReset.sfenCurrent)
    }

    @Test
    fun submitAnswer_withoutReadPv_judgesOnlyFirstMoveAndSavesNullReadPv() {
        val repos = createDb()
        val vm = buildVmAtQuestion(repos)
        vm.onSquareTapped(ShogiSquare(7, 7))
        vm.onSquareTapped(ShogiSquare(7, 6))

        vm.submitAnswer()

        val result = vm.state.value as DrillUiState.Result
        assertEquals("7g7f", result.drillResult.userMoveUsi)
        assertTrue("7g7f はbestUsiと一致するため正解", result.drillResult.isCorrect)
        assertNull("読み筋を続けて入力していなければreadPvはnull", result.readPv)

        val saved = repos.drill.getDrillAttempts((vm.state.value as DrillUiState.Result).blunder.id).first()
        assertNull(saved.readPv)
    }

    @Test
    fun submitAnswer_withReadPv_judgesFirstMoveOnly_andSavesContinuationAsReadPv() {
        val repos = createDb()
        val vm = buildVmAtQuestion(repos)
        // 予測手（7g7f）＋ 読み筋として3c3dを続けて入力
        vm.onSquareTapped(ShogiSquare(7, 7))
        vm.onSquareTapped(ShogiSquare(7, 6))
        vm.onSquareTapped(ShogiSquare(3, 3))
        vm.onSquareTapped(ShogiSquare(3, 4))

        vm.submitAnswer()

        val result = vm.state.value as DrillUiState.Result
        // 判定対象は予測手（先頭の7g7f）だけで、続きの読み筋は判定に使わない
        assertEquals("7g7f", result.drillResult.userMoveUsi)
        assertEquals("3c3d", result.readPv)

        val saved = repos.drill.getDrillAttempts(result.blunder.id).first()
        assertEquals("7g7f", saved.userMoveUsi)
        assertEquals("3c3d", saved.readPv)
    }

    @Test
    fun timer_tracksElapsedMsWithPauseResume_andPersistsOnSubmitAndSurrender() {
        val repos = createDb()
        var nowMs = 1_000L
        val vm = buildVmAtQuestion(
            repos = repos,
            monotonicNowMs = { nowMs },
        )

        // 10秒経過後に一時停止 → 一時停止中の5秒は加算されない → 再開後3秒経過して解答 = 13秒
        nowMs += 10_000L
        vm.setTimerPaused(true)
        nowMs += 5_000L
        vm.setTimerPaused(false)
        nowMs += 3_000L

        vm.onSquareTapped(ShogiSquare(7, 7))
        vm.onSquareTapped(ShogiSquare(7, 6))
        vm.submitAnswer()

        val result = vm.state.value as DrillUiState.Result
        assertEquals(13_000L, result.elapsedMs)
        val saved = repos.drill.getDrillAttempts(result.blunder.id).first()
        assertEquals(13_000L, saved.elapsedMs)

        // 次の問題で0にリセットされ、降参時も経過時間が保存される
        vm.loadNextQuestion()
        val nextQ = vm.state.value as DrillUiState.Question
        assertEquals(0L, nextQ.elapsedMs)
        nowMs += 4_500L
        vm.onSurrender()
        val surrendered = vm.state.value as DrillUiState.Result
        assertEquals(4_500L, surrendered.elapsedMs)
        assertEquals("00:00", formatDrillElapsedTime(0L))
        assertEquals("00:42", formatDrillElapsedTime(42_900L))
        assertEquals("1:05:09", formatDrillElapsedTime(3_909_000L))
    }
}
