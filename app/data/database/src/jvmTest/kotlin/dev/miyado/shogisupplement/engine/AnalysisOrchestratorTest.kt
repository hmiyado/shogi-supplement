package dev.miyado.shogisupplement.engine

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.miyado.shogisupplement.blunder.Score
import dev.miyado.shogisupplement.crash.NoopCrashReporter
import dev.miyado.shogisupplement.db.GameRepository
import dev.miyado.shogisupplement.db.ShogiSupplementDatabase
import dev.miyado.shogisupplement.db.SqlDelightGameRepository
import dev.miyado.shogisupplement.judge.CoefficientTable
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

class AnalysisOrchestratorTest {

    @Test
    fun kuroganeSavesVersionedReportAndPreservesRating() = runBlocking {
        val (_, repository, database) = newPvAwareOrchestrator()
        val coef = CoefficientTable.fromJson(resource(CoefficientTable.COEFFICIENTS_FILE_NAME))
        val commands = mutableListOf<String>()
        var closed = false
        val analyzer = KuroganeGameAnalyzer {
            KuroganeGameAnalyzer.Session({ command, _ ->
                commands += command
                if (command == "position startpos") """
                    info depth 5 multipv 1 score cp 10 nodes 12 pv 2g2f 3c3d
                    info depth 5 multipv 2 score cp 0 nodes 12 pv 7g7f
                    info depth 6 multipv 1 score cp 0 nodes 100 pv 2g2f 8c8d
                    info depth 7 multipv 1 score cp 120 lowerbound nodes 200 pv 7g7f
                    bestmove 2g2f
                """.trimIndent() else "info depth 4 score cp 375 nodes 123 pv 3c3d 7g7f\nbestmove 3c3d"
            }, { closed = true })
        }
        val kif = singleMoveKif(listOf("手合割：平手", "先手：太郎", "後手：花子"))
        var progressive = dev.miyado.shogisupplement.pipeline.ProgressiveReportState(
            listOf("7g7f"), version = analyzer.analysisVersion,
        )
        val result = AnalysisOrchestrator(repository, coef, analyzer).analyzeAndSave(
            kif, "local.kif", onPositionResult = { ply, rows -> progressive = progressive.withPosition(ply, rows) },
        )
        val id = (result as? AnalysisOrchestrator.Outcome.Completed)?.gameId ?: fail(result.toString())
        assertEquals(listOf("position startpos moves 7g7f", "position startpos"), commands)
        assertEquals(true, closed)
        assertEquals(AnalysisVersion.KUROGANE_V2, repository.getGameById(id)?.storedAnalysisVersion())
        assertEquals(listOf("2g2f", "8c8d"), progressive.revealedEvals.first().pv)
        assertEquals(listOf("3c3d"), progressive.revealedEvals.last().pv)
        assertEquals(setOf(1), progressive.revealedBlunderPlies)
        assertEquals(1, repository.getReports(id).size)
        val positions = database.shogiSupplementQueries.getPositionEvalsByGameId(id).executeAsList()
        assertEquals(0L, positions.first().second_score_cp)
        assertEquals(-375L, positions.last().score_cp)
        val legacy = dev.miyado.shogisupplement.pipeline.ReportPipeline.analyze(
            progressive.moves, progressive.revealedEvals, coef = coef,
        )
        assertEquals(0, legacy.reports.size)
        assertEquals(legacy.estimatedRating.toLong(), repository.getGameById(id)?.rating)
    }

    private class FakeEngine : Engine {
        override fun analyze(moves: List<String>, nodes: Int): List<PvInfo> = listOf(
            PvInfo(multipv = 1, score = Score.Cp(0), pv = emptyList(), nodes = 0L),
            PvInfo(multipv = 2, score = Score.Cp(0), pv = emptyList(), nodes = 0L),
        )

        override fun analyzeSfen(sfen: String, additionalMoves: List<String>, nodes: Int, multiPv: Int): List<PvInfo> =
            analyze(additionalMoves, nodes)

        override fun quit() = Unit
        override fun newGame() = Unit
    }

    private fun resource(name: String): String =
        checkNotNull(javaClass.classLoader.getResourceAsStream(name)) { "resource not found: $name" }
            .readBytes().decodeToString()

    private fun newOrchestrator(): Pair<AnalysisOrchestrator, GameRepository> {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        ShogiSupplementDatabase.Schema.create(driver)
        val repository = SqlDelightGameRepository(ShogiSupplementDatabase(driver))
        val coefTable = CoefficientTable.fromJson(resource(CoefficientTable.COEFFICIENTS_FILE_NAME))
        val orchestrator = AnalysisOrchestrator(
            repository = repository,
            coefTable = coefTable,
            analyzer = AnalysisRunner(
                workers = 1,
                crashReporter = NoopCrashReporter,
                engineFactory = { FakeEngine() },
            ),
        )
        return orchestrator to repository
    }

    @Test
    fun versionMustMatchBeforeSavingOrReanalyzing() = runBlocking {
        val (_, repository) = newOrchestrator()
        val coefficients = CoefficientTable.fromJson(resource(CoefficientTable.COEFFICIENTS_FILE_NAME))
        var calls = 0
        var meta: AnalysisEngineMeta? = null
        fun analyzerFor(version: AnalysisVersion) = object : GameAnalyzer {
            override val analysisVersion = version
            override suspend fun analyzeGame(
                moves: List<String>, forceReanalysis: Boolean, requestId: String?,
                onPositionResult: ((Int, List<PvInfo>) -> Unit)?, onProgress: ((Int, Int) -> Unit)?,
            ): GameAnalysisResult {
                calls++
                return GameAnalysisResult(List(moves.size + 1) { FakeEngine().analyze(moves.take(it), 1) }, meta)
            }
        }
        suspend fun analyze(version: AnalysisVersion) = AnalysisOrchestrator(
            repository = repository, coefTable = coefficients, analyzer = analyzerFor(version),
        ).analyzeAndSave(fourMoveKif(), fileName = "mixed.kif", forceReanalysis = true)
        kotlin.test.assertIs<AnalysisOrchestrator.Outcome.Failed>(analyze(AnalysisVersion.KUROGANE_V2))
        assertEquals(0, repository.getAllGames().size)
        meta = AnalysisEngineMeta("test", "eval", 400000, 1, 2, 128, 24, engineId = "kurogane", analysisVersion = 2)
        val saved = kotlin.test.assertIs<AnalysisOrchestrator.Outcome.Completed>(analyze(AnalysisVersion.KUROGANE_V2))
        assertEquals(AnalysisVersion.KUROGANE_V2, AnalysisVersion.read(repository.getGameById(saved.gameId)?.engineMetaJson))
        meta = null
        kotlin.test.assertIs<AnalysisOrchestrator.Outcome.Failed>(analyze(AnalysisVersion.LEGACY))
        assertEquals(2, calls)
    }

    private fun fourMoveKif(): String = listOf(
        "手合割：平手",
        "先手：太郎",
        "後手：花子",
        "手数----指手---------消費時間--",
        "   1 ７六歩(77)",
        "   2 ３四歩(33)",
        "   3 ２六歩(27)",
        "   4 ８四歩(83)",
    ).joinToString("\n")

    /** 全局面がply順に1回ずつ通知される（解析が一瞬で終わる場合も取りこぼさない）。 */
    @Test
    fun `局面の通知はply順で重複しない`() = runBlocking {
        val (orchestrator, _) = newOrchestrator()
        val revealed = mutableListOf<Int>()
        val outcome = orchestrator.analyzeAndSave(
            fourMoveKif(),
            fileName = "reveal.kif",
            onPositionResult = { ply, _ -> revealed.add(ply) },
        )
        if (outcome is AnalysisOrchestrator.Outcome.Failed) fail("解析に失敗した: ${outcome.message}")
        assertEquals(listOf(0, 1, 2, 3, 4), revealed)
    }

    private fun singleMoveKif(headerLines: List<String>): String =
        (headerLines + listOf("手数----指手---------消費時間--", "   1 ７六歩(77)")).joinToString("\n")

    private fun analyzeAndGetSourcePlace(kif: String, fileName: String): String? = runBlocking {
        val (orchestrator, repository) = newOrchestrator()
        val outcome = orchestrator.analyzeAndSave(kif, fileName = fileName)
        val completed = outcome as? AnalysisOrchestrator.Outcome.Completed
            ?: fail("解析に失敗した: ${(outcome as AnalysisOrchestrator.Outcome.Failed).message}")
        repository.getGameById(completed.gameId)?.sourcePlace
    }

    @Test
    fun `wars判定は保存経路でもsource_placeにwarsとして保存される`() {
        val kif = singleMoveKif(listOf("場所：将棋ウォーズ", "手合割：平手", "先手：太郎", "後手：花子"))
        assertEquals("wars", analyzeAndGetSourcePlace(kif, "wars.kif"))
    }

    @Test
    fun `lishogi判定は保存経路でもsource_placeにlishogiとして保存される（場所の生URLは残らない）`() {
        val kif = singleMoveKif(
            listOf("場所：https://lishogi.org/abcd1234", "手合割：平手", "先手：太郎", "後手：花子"),
        )
        val sourcePlace = analyzeAndGetSourcePlace(kif, "lishogi.kif")
        assertEquals("lishogi", sourcePlace)
    }

    @Test
    fun `kiou判定は保存経路でもsource_placeにkiouとして保存される`() {
        val kif = singleMoveKif(
            listOf("# ----  KIF形式  ----", "手合割：平手", "先手：太郎", "後手：花子"),
        )
        assertEquals("kiou", analyzeAndGetSourcePlace(kif, "kiou.kif"))
    }

    @Test
    fun `場所ヘッダも棋桜マーカーも無ければ保存経路でもsource_placeにotherとして保存される`() {
        val kif = singleMoveKif(listOf("手合割：平手", "先手：太郎", "後手：花子"))
        assertEquals("other", analyzeAndGetSourcePlace(kif, "other.kif"))
    }

    @Test
    fun `contentHashを明示指定すると原文から再計算されずその値がgame_contentHashに保存される`() = runBlocking {
        val (orchestrator, repository) = newOrchestrator()
        val kif = singleMoveKif(listOf("手合割：平手", "先手：太郎", "後手：花子"))
        val explicitHash = "explicit-hash-from-server"
        val outcome = orchestrator.analyzeAndSave(kif, fileName = "restored.kif", contentHash = explicitHash)
        val completed = outcome as? AnalysisOrchestrator.Outcome.Completed
            ?: fail("解析に失敗した: ${(outcome as AnalysisOrchestrator.Outcome.Failed).message}")
        assertEquals(explicitHash, repository.getGameById(completed.gameId)?.contentHash)
    }

    @Test
    fun `contentHash指定時の重複チェックはその値でgetByHashされ既存game_idが返る`() = runBlocking {
        val (orchestrator, repository) = newOrchestrator()
        val kif = singleMoveKif(listOf("手合割：平手", "先手：太郎", "後手：花子"))
        val sharedHash = "shared-hash"
        val first = orchestrator.analyzeAndSave(kif, fileName = "restored.kif", contentHash = sharedHash)
            as? AnalysisOrchestrator.Outcome.Completed ?: fail("1回目の解析に失敗した")
        // 2回目は原文が同じでも別のfileNameで呼ぶ（原文再計算だと同じハッシュになるため区別できない
        // ケースを避け、explicitHashの指定自体がgetByHash判定に使われていることを固定する）。
        val second = orchestrator.analyzeAndSave(kif, fileName = "restored2.kif", contentHash = sharedHash)
            as? AnalysisOrchestrator.Outcome.Completed ?: fail("2回目の解析に失敗した")
        assertEquals(first.gameId, second.gameId)
        assertEquals(false, first.alreadyExisted)
        assertEquals(true, second.alreadyExisted)
        // 冪等ヒットなのでrepositoryには1件しか保存されていない
        assertEquals(1, repository.getAllGames().size)
    }

    @Test
    fun `sourcePlaceOverrideを指定すると原文からの判定より優先される`() {
        // 場所ヘッダはlishogiのURL形式（本来ならlishogi判定）だが、overrideでkiouを強制する。
        val kif = singleMoveKif(
            listOf("場所：https://lishogi.org/abcd1234", "手合割：平手", "先手：太郎", "後手：花子"),
        )
        val sourcePlace = runBlocking {
            val (orchestrator, repository) = newOrchestrator()
            val outcome = orchestrator.analyzeAndSave(kif, fileName = "override.kif", sourcePlaceOverride = "kiou")
            val completed = outcome as? AnalysisOrchestrator.Outcome.Completed
                ?: fail("解析に失敗した: ${(outcome as AnalysisOrchestrator.Outcome.Failed).message}")
            repository.getGameById(completed.gameId)?.sourcePlace
        }
        assertEquals("kiou", sourcePlace)
    }

    @Test
    fun `持ち時間ヘッダの原文は保存経路でもそのまま保存される`() = runBlocking {
        val (orchestrator, repository) = newOrchestrator()
        val kif = singleMoveKif(
            listOf("持ち時間：3分切れ負け", "手合割：平手", "先手：太郎", "後手：花子"),
        )
        val outcome = orchestrator.analyzeAndSave(kif, fileName = "sudden_death.kif")
        val completed = outcome as? AnalysisOrchestrator.Outcome.Completed
            ?: fail("解析に失敗した: ${(outcome as AnalysisOrchestrator.Outcome.Failed).message}")
        val game = repository.getGameById(completed.gameId)
        assertEquals("3分切れ負け", game?.timeControlRaw)
    }

    @Test
    fun `持ち時間ヘッダが無ければnullのまま保存される`() = runBlocking {
        val (orchestrator, repository) = newOrchestrator()
        val kif = singleMoveKif(listOf("手合割：平手", "先手：太郎", "後手：花子"))
        val outcome = orchestrator.analyzeAndSave(kif, fileName = "no_time_control.kif")
        val completed = outcome as? AnalysisOrchestrator.Outcome.Completed
            ?: fail("解析に失敗した: ${(outcome as AnalysisOrchestrator.Outcome.Failed).message}")
        val game = repository.getGameById(completed.gameId)
        assertEquals(null, game?.timeControlRaw)
    }

    /** pv1/pv2を区別して返すFakeEngine。plyごとに異なる値を返し、先手視点への正規化を検証する。 */
    private class PvAwareFakeEngine : Engine {
        override fun analyze(moves: List<String>, nodes: Int): List<PvInfo> = if (moves.isEmpty()) {
            listOf(
                PvInfo(multipv = 1, score = Score.Cp(100), pv = listOf("7g7f"), nodes = 0L),
                PvInfo(multipv = 2, score = Score.Cp(50), pv = listOf("2g2f"), nodes = 0L),
            )
        } else {
            listOf(
                PvInfo(multipv = 1, score = Score.Cp(10), pv = listOf("3c3d"), nodes = 0L),
                PvInfo(multipv = 2, score = Score.Cp(30), pv = listOf("8c8d"), nodes = 0L),
            )
        }

        override fun analyzeSfen(sfen: String, additionalMoves: List<String>, nodes: Int, multiPv: Int): List<PvInfo> =
            analyze(additionalMoves, nodes)

        override fun quit() = Unit
        override fun newGame() = Unit
    }

    private fun newPvAwareOrchestrator(): Triple<AnalysisOrchestrator, GameRepository, ShogiSupplementDatabase> {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        ShogiSupplementDatabase.Schema.create(driver)
        val database = ShogiSupplementDatabase(driver)
        val repository = SqlDelightGameRepository(database)
        val coefTable = CoefficientTable.fromJson(resource(CoefficientTable.COEFFICIENTS_FILE_NAME))
        val orchestrator = AnalysisOrchestrator(
            repository = repository,
            coefTable = coefTable,
            analyzer = AnalysisRunner(
                workers = 1,
                crashReporter = NoopCrashReporter,
                engineFactory = { PvAwareFakeEngine() },
            ),
        )
        return Triple(orchestrator, repository, database)
    }

    @Test
    fun `解析後にposition_evalへbest_usiとpv2評価値が保存される`() {
        val (orchestrator, _, database) = newPvAwareOrchestrator()
        val kif = singleMoveKif(listOf("手合割：平手", "先手：太郎", "後手：花子"))
        val outcome = runBlocking { orchestrator.analyzeAndSave(kif, fileName = "pv.kif") }
        val completed = outcome as? AnalysisOrchestrator.Outcome.Completed
            ?: fail("解析に失敗した: ${(outcome as AnalysisOrchestrator.Outcome.Failed).message}")

        val rows = database.shogiSupplementQueries.getPositionEvalsByGameId(completed.gameId).executeAsList()
        val ply0 = rows.first { it.ply == 0L }
        assertEquals("7g7f", ply0.best_usi)
        assertEquals(50L, ply0.second_score_cp)
    }

    @Test
    fun `後手番の局面ではpv2評価値が先手視点へ反転されて保存される`() {
        val (orchestrator, _, database) = newPvAwareOrchestrator()
        val kif = singleMoveKif(listOf("手合割：平手", "先手：太郎", "後手：花子"))
        val outcome = runBlocking { orchestrator.analyzeAndSave(kif, fileName = "pv-flip.kif") }
        val completed = outcome as? AnalysisOrchestrator.Outcome.Completed
            ?: fail("解析に失敗した: ${(outcome as AnalysisOrchestrator.Outcome.Failed).message}")

        val rows = database.shogiSupplementQueries.getPositionEvalsByGameId(completed.gameId).executeAsList()
        val ply1 = rows.first { it.ply == 1L }
        // ply=1(後手)はsecond_score_cp=30を返すが、先手視点正規化のため保存値は-30に反転する。
        assertEquals("3c3d", ply1.best_usi)
        assertEquals(-30L, ply1.second_score_cp)
    }
}
