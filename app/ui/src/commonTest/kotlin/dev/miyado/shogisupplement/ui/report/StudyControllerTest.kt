package dev.miyado.shogisupplement.ui.report

import dev.miyado.shogisupplement.blunder.KuroganeWinProb
import dev.miyado.shogisupplement.blunder.PositionEvalDisplay.EvalText
import dev.miyado.shogisupplement.engine.StudyEngine
import dev.miyado.shogisupplement.blunder.Score
import dev.miyado.shogisupplement.board.ShogiBoard
import dev.miyado.shogisupplement.engine.BlockingStudyEngine
import dev.miyado.shogisupplement.engine.Engine
import dev.miyado.shogisupplement.engine.EngineInvariants
import dev.miyado.shogisupplement.engine.LiveStudyEngine
import dev.miyado.shogisupplement.engine.PvInfo
import dev.miyado.shogisupplement.engine.StudySnapshot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 検討木の永続化・分岐操作を保証する。 */
@OptIn(ExperimentalCoroutinesApi::class)
class StudyControllerTest {
    @Test
    fun studyProbabilitiesFollowTheActiveEngineAndUserSide() {
        fun evaluate(useKurogane: Boolean, flip: Boolean): StudyEvalState.Value {
            val engine = MultiPvEngine(listOf(Score.Mate(5) to "3c3d", Score.Cp(500) to "8c8d"))
            val base = BlockingStudyEngine(engine, testDispatcher)
            val controller = StudyController(
                scope = testScope,
                studyEngineFactory = {
                    if (!useKurogane) base else object : StudyEngine by base {
                        override fun displayWinProbability(score: Score) = KuroganeWinProb.forMover(score)
                    }
                },
                evalDisplayProvider = { "wp" },
            )
            controller.startStudy(startSfen, flip, false, 0, null, 0, noOrigin)
            controller.onCandidateSelected("7g7f")
            return assertIs<StudyEvalState.Value>(controller.studyState.value?.evalState)
        }
        val sente = evaluate(true, false)
        assertEquals(EvalText.WinProbability(1), sente.label.value)
        assertEquals(sente.label, sente.candidates.first().label)
        assertEquals(EvalText.WinProbability(32), sente.candidates.last().label.value)
        val gote = evaluate(true, true)
        assertEquals(EvalText.WinProbability(99), gote.label.value)
        assertEquals(EvalText.WinProbability(68), gote.candidates.last().label.value)
        val legacy = evaluate(false, false)
        assertEquals(EvalText.Mate(-5), legacy.label.value)
        assertEquals(EvalText.WinProbability(40), legacy.candidates.last().label.value)
    }

    @Test
    fun inlineRowsFollowSelectedBranchAndKeepSiblingEvaluationsSeparate() {
        val (controller, _) = newController()
        val label = dev.miyado.shogisupplement.blunder.PositionEvalDisplay.EvalLabel("+120", 1)
        val tree = StudyTree(rootChildren = listOf(
            StudyNode(1, "7g7f", evalState = StudyEvalState.Value(label), children = listOf(StudyNode(3, "3c3d"))),
            StudyNode(2, "2g2f", children = listOf(StudyNode(4, "8c8d"))),
        ))
        controller.startStudy(startSfen, false, false, 24, null, 24, noOrigin, initialTree = tree)
        val first = controller.studyState.value!!
        assertEquals(listOf(1L, 2L), first.moveOptions[0].map { it.nodeId })
        assertEquals(listOf(true, false), first.moveOptions[0].map { it.isCurrent })
        assertIs<StudyEvalState.Value>(first.moveOptions[0][0].evalState)
        assertEquals(StudyEvalState.None, first.moveOptions[0][1].evalState)
        controller.onBranchNodeSelected(0, 2)
        val changed = controller.studyState.value!!
        assertEquals(listOf("2g2f"), changed.moves)
        assertEquals(listOf("2g2f", "8c8d"), changed.displayLine)
        assertEquals(listOf(false, true), changed.moveOptions[0].map { it.isCurrent })
        assertEquals(4L, changed.moveOptions[1].single().nodeId)
        assertEquals(24, changed.originAbsolutePly)
        testScope.testScheduler.advanceUntilIdle()
        assertIs<StudyEvalState.Value>(controller.studyState.value!!.moveOptions[0][1].evalState)
        controller.dispose()
    }

    @Test fun labelNavigationSelectsBranchAndSupportsBackAndForward() {
        val (controller, _) = newController()
        val tree = StudyTree(rootChildren = listOf(StudyNode(1, "7g7f"), StudyNode(2, "2g2f", children = listOf(StudyNode(3, "3c3d")))))
        controller.startStudy(startSfen, false, false, 0, null, 0, noOrigin, initialTree = tree)
        controller.navigateToMoves(listOf("2g2f", "3c3d"))
        assertEquals(listOf("2g2f", "3c3d"), controller.studyState.value!!.moves)
        controller.studyStepBack()
        controller.onChipTapped(2)
        assertEquals(3L, controller.studyState.value!!.nodeId)
        controller.dispose()
    }

    @Test
    fun `同じ指し手の兄弟へ移動しても遅延解析は元のノードへ反映する`() {
        val engine = FakeEngine(score = Score.Cp(50))
        val controller = StudyController(
            scope = testScope,
            studyEngineFactory = { BlockingStudyEngine(engine, StandardTestDispatcher(testScope.testScheduler)) },
            evalDisplayProvider = { "cp" },
        )
        val tree = StudyTree(rootChildren = listOf(StudyNode(1, "7g7f"), StudyNode(2, "7g7f")))
        controller.startStudy(startSfen, false, false, 0, null, 0, noOrigin, initialTree = tree)
        controller.onChipTapped(1)
        assertEquals(StudyEvalState.Loading, controller.studyState.value!!.evalState)
        controller.onBranchNodeSelected(0, 2)
        assertEquals(2L, controller.studyState.value!!.nodeId)
        testScope.testScheduler.advanceUntilIdle()
        assertEquals(2, engine.analyzeCallCount)
        controller.currentTree()!!.rootChildren.forEach { assertIs<StudyEvalState.Value>(it.evalState) }
        assertEquals(2L, controller.studyState.value!!.nodeId)
        controller.dispose()
    }

    @Test
    fun `同じ指し手の兄弟は別々に選択でき古い分岐削除を拒否する`() {
        val parsed = dev.miyado.shogisupplement.kifu.KifTreeParser().parse(
            "1 ７六歩(77)\n2 ３四歩(33)\n*本譜\n変化：2手\n2 ３四歩(33)\n*別分岐\n&再確認\n3 ６八銀(79)")
        val initial = StudyTree.fromKifu(parsed)
        val siblings = initial.rootChildren.single().children
        val (controller, _) = newController()
        controller.startStudy(startSfen, false, false, 0, null, 0, noOrigin,
            initialTree = initial, protectedMoves = listOf("7g7f", "3c3d"))
        controller.onChipTapped(2)
        val oldId = controller.studyState.value!!.nodeId
        assertFalse(controller.studyState.value!!.canDeleteBranch)
        controller.onBranchNodeSelected(1, siblings[1].id)
        assertEquals(listOf("別分岐"), controller.currentTree()!!.notesAt(controller.studyState.value!!.moves)?.comments)
        assertTrue(controller.studyState.value!!.canDeleteBranch)
        assertEquals(listOf("7g7f", "3c3d", "7i6h"), controller.studyState.value!!.displayLine)
        assertFalse(controller.deleteBranchForPosition(startSfen, listOf("7g7f", "3c3d"), oldId))
        controller.studyResetToStart()
        controller.onBranchNodeSelected(1, siblings[1].id)
        assertEquals(siblings[1].id, controller.studyState.value!!.nodeId)
        assertEquals(listOf("別分岐"), controller.currentTree()!!.notesAt(controller.studyState.value!!.moves)?.comments)
        assertTrue(controller.deleteBranchForPosition(startSfen, listOf("7g7f", "3c3d"), siblings[1].id))
        assertEquals(listOf("本譜"), controller.currentTree()!!.rootChildren.single().children.single().notes.comments)
        controller.dispose()
    }

    @Test
    fun `本譜は削除できず検討枝の削除後は親局面へ戻る`() {
        val initial = StudyTree().withMovePlayed(emptyList(), "7g7f", 1)
            .withMovePlayed(emptyList(), "2g2f", 2)
            .withMovePlayed(listOf("2g2f"), "8c8d", 3)
        val (controller, _) = newController()
        controller.startStudy(startSfen, false, false, 0, null, 0, noOrigin, initialTree = initial, protectedMoves = listOf("7g7f"))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 6))
        assertFalse(controller.studyState.value!!.canDeleteBranch)
        assertFalse(controller.deleteBranchForPosition(startSfen, listOf("7g7f")))
        controller.studyStepBack()
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(2, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(2, 6))
        assertTrue(controller.studyState.value!!.canDeleteBranch)
        assertTrue(controller.deleteBranchForPosition(startSfen, listOf("2g2f")))
        assertEquals(emptyList(), controller.studyState.value?.moves)
        assertEquals(listOf("7g7f"), controller.studyState.value?.displayLine)
        assertNull(controller.currentTree()?.notesAt(listOf("2g2f", "8c8d")))
        assertNotNull(controller.currentTree()?.notesAt(listOf("7g7f")))
        assertFalse(controller.deleteBranchForPosition(startSfen, listOf("2g2f")))
        controller.dispose()
    }
    @Test
    fun `分岐を削除すると残った兄弟の手順が表示手順に続き次へ進める`() {
        val initial = StudyTree().withMovePlayed(emptyList(), "7g7f", 1)
            .withMovePlayed(listOf("7g7f"), "3c3d", 2)
            .withMovePlayed(listOf("7g7f", "3c3d"), "2g2f", 3)
            .withMovePlayed(listOf("7g7f"), "8c8d", 4)
        val (controller, _) = newController()
        controller.startStudy(startSfen, false, false, 0, null, 0, noOrigin, initialTree = initial, protectedMoves = emptyList())
        controller.navigateToMoves(listOf("7g7f", "8c8d"))
        assertTrue(controller.deleteBranchForPosition(startSfen, listOf("7g7f", "8c8d")))
        val state = controller.studyState.value!!
        assertEquals(listOf("7g7f"), state.moves)
        assertEquals(listOf("7g7f", "3c3d", "2g2f"), state.displayLine)
        controller.onChipTapped(2)
        assertEquals(listOf("7g7f", "3c3d"), controller.studyState.value!!.moves)
        controller.dispose()
    }

    @Test
    fun `保存済みツリーを読み込んで着手編集を保存用に取り出せる`() {
        val initial = StudyTree().withMovePlayed(emptyList(), "7g7f", 500)
            .withNotes(listOf("7g7f"), dev.miyado.shogisupplement.kifu.KifuPositionNotes(listOf("保存済み")))
        val (controller, _) = newController()
        controller.startStudy(startSfen, false, false, 0, null, 0, noOrigin, initialTree = initial)
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 6))
        assertEquals(listOf("保存済み"), controller.currentTree()?.notesAt(controller.studyState.value!!.moves)?.comments)
        controller.studyStepBack()
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(2, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(2, 6))
        val edited = assertNotNull(controller.currentTree())
        assertEquals(listOf("7g7f", "2g2f"), edited.rootChildren.map { it.moveUsi })
        assertTrue(edited.rootChildren.last().id > 500)
        assertEquals(500L, edited.rootChildren.first().id)
        assertEquals(initial.rootChildren.single().notes, edited.rootChildren.first().notes)
        controller.dispose()
    }


    private class NoPvEngine : Engine {
        override fun analyze(moves: List<String>, nodes: Int): List<PvInfo> = emptyList()
        override fun analyzeSfen(sfen: String, additionalMoves: List<String>, nodes: Int, multiPv: Int): List<PvInfo> = emptyList()
        override fun quit() = Unit
        override fun newGame() = Unit
    }

    private class FakeEngine(private val score: Score = Score.Cp(0)) : Engine {
        var analyzeCallCount = 0
            private set
        var quitCount = 0
            private set

        override fun analyze(moves: List<String>, nodes: Int): List<PvInfo> {
            analyzeCallCount++
            return listOf(PvInfo(multipv = 1, score = score, pv = emptyList(), nodes = 0L))
        }

        override fun analyzeSfen(sfen: String, additionalMoves: List<String>, nodes: Int, multiPv: Int): List<PvInfo> {
            analyzeCallCount++
            return listOf(PvInfo(multipv = 1, score = score, pv = emptyList(), nodes = 0L))
        }

        override fun quit() {
            quitCount++
        }

        override fun newGame() {}
    }

    /** MultiPVの本数ぶんPVを返し、要求された本数を記録するエンジン。 */
    private class MultiPvEngine(private val pvs: List<Pair<Score, String>>) : Engine {
        var requestedMultiPv: Int? = null
            private set
        var requestedNodes: Int? = null
            private set

        override fun analyze(moves: List<String>, nodes: Int): List<PvInfo> = emptyList()

        override fun analyzeSfen(sfen: String, additionalMoves: List<String>, nodes: Int, multiPv: Int): List<PvInfo> {
            requestedMultiPv = multiPv
            requestedNodes = nodes
            return pvs.take(multiPv).mapIndexed { index, (score, usi) ->
                PvInfo(multipv = index + 1, score = score, pv = listOf(usi), nodes = 0L)
            }
        }

        override fun quit() = Unit
        override fun newGame() = Unit
    }

    private val testDispatcher = UnconfinedTestDispatcher()
    private val testScope = TestScope(testDispatcher)

    private val startSfen = ShogiBoard().toSfen()
    private val noOrigin = StudyOrigin(label = "開始局面", userCp = null)

    private fun newController(
        engine: FakeEngine = FakeEngine(),
        localEngineLikelyAvailable: () -> Boolean = { true },
    ) = StudyController(
        scope = testScope,
        studyEngineFactory = { BlockingStudyEngine(engine, testDispatcher) },
        evalDisplayProvider = { "cp" },
        localEngineLikelyAvailable = localEngineLikelyAvailable,
    ) to engine

    @Test
    fun `検討木はendStudyでは破棄されず同じ分岐元で再開すると続きから辿れる`() {
        val (controller, _) = newController()
        controller.startStudy(
            baseSfen = startSfen,
            flip = false,
            originIsBestPv = false,
            originPlyIndex = 0,
            originSelectedIdx = null,
            originAbsolutePly = 0,
            origin = noOrigin,
        )
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 6))
        assertEquals(listOf("7g7f"), controller.studyState.value?.moves)

        controller.endStudy()
        assertNull(controller.studyState.value, "endStudyでstudyStateはnullに戻る")

        controller.startStudy(
            baseSfen = startSfen,
            flip = false,
            originIsBestPv = false,
            originPlyIndex = 0,
            originSelectedIdx = null,
            originAbsolutePly = 0,
            origin = noOrigin,
        )
        assertEquals(emptyList(), controller.studyState.value?.moves, "再開直後はルート（moves空）から")

        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 6))
        controller.studyStepBack()
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(2, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(2, 6))
        assertEquals(listOf("2g2f"), controller.studyState.value?.moves)
        assertEquals(listOf(true), controller.studyState.value?.branchFlags)
    }

    @Test
    fun `disposeで検討木が破棄され再開しても新しい木になる`() {
        val (controller, _) = newController()
        controller.startStudy(
            baseSfen = startSfen,
            flip = false,
            originIsBestPv = false,
            originPlyIndex = 0,
            originSelectedIdx = null,
            originAbsolutePly = 0,
            origin = noOrigin,
        )
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 6))
        controller.endStudy()

        controller.dispose()

        controller.startStudy(
            baseSfen = startSfen,
            flip = false,
            originIsBestPv = false,
            originPlyIndex = 0,
            originSelectedIdx = null,
            originAbsolutePly = 0,
            origin = noOrigin,
        )
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(2, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(2, 6))
        assertEquals(listOf("2g2f"), controller.studyState.value?.moves)
        assertEquals(listOf(false), controller.studyState.value?.branchFlags)
    }

    @Test
    fun `異なる分岐元は別々の木として扱われる`() {
        val (controller, _) = newController()
        val altSfen = ShogiBoard().also { it.push(dev.miyado.shogisupplement.board.ShogiMove.fromUsi("7g7f")) }.toSfen()

        controller.startStudy(
            baseSfen = startSfen,
            flip = false,
            originIsBestPv = false,
            originPlyIndex = 0,
            originSelectedIdx = null,
            originAbsolutePly = 0,
            origin = noOrigin,
        )
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(2, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(2, 6))
        controller.endStudy()

        controller.startStudy(
            baseSfen = altSfen,
            flip = false,
            originIsBestPv = false,
            originPlyIndex = 1,
            originSelectedIdx = null,
            originAbsolutePly = 1,
            origin = noOrigin,
        )
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(2, 3))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(2, 4))
        assertEquals(listOf(false), controller.studyState.value?.branchFlags)
    }

    @Test
    fun `指し直しは兄弟ノードを作り既存の変化を消さない`() {
        val (controller, _) = newController()
        controller.startStudy(
            baseSfen = startSfen,
            flip = false,
            originIsBestPv = false,
            originPlyIndex = 0,
            originSelectedIdx = null,
            originAbsolutePly = 0,
            origin = noOrigin,
        )
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 6))
        assertEquals(listOf("7g7f"), controller.studyState.value?.moves)

        controller.studyStepBack()
        assertEquals(emptyList(), controller.studyState.value?.moves)

        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(2, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(2, 6))
        assertEquals(listOf("2g2f"), controller.studyState.value?.moves)
        assertEquals(
            listOf(true),
            controller.studyState.value?.branchFlags,
            "2手が兄弟として存在するので branchFlags[0] は true",
        )

        controller.onChipTapped(0)
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 6))
        assertEquals(listOf("7g7f"), controller.studyState.value?.moves, "既存の変化(7g7f)が消えずに残っている")
    }

    @Test
    fun `分岐チップタップでポップの中身が兄弟変化になり選択で切り替わる`() {
        val (controller, _) = newController()
        controller.startStudy(
            baseSfen = startSfen,
            flip = false,
            originIsBestPv = false,
            originPlyIndex = 0,
            originSelectedIdx = null,
            originAbsolutePly = 0,
            origin = noOrigin,
        )
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 6))
        controller.studyStepBack()
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(2, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(2, 6))
        assertEquals(listOf("2g2f"), controller.studyState.value?.moves)

        controller.onBranchChipTapped(0)
        val options = controller.studyState.value?.branchPopupOptions
        assertNotNull(options)
        assertEquals(setOf("7g7f", "2g2f"), options.map { it.moveUsi }.toSet())
        assertTrue(options.first { it.moveUsi == "2g2f" }.isCurrent)
        assertFalse(options.first { it.moveUsi == "7g7f" }.isCurrent)

        controller.onBranchOptionSelected(0, "7g7f")
        assertEquals(listOf("7g7f"), controller.studyState.value?.moves)
        assertNull(controller.studyState.value?.openBranchPopupDepth, "選択後はポップが閉じる")
    }

    @Test
    fun `analyzeCurrentPositionはmovesが空でも現在局面を解析する`() {
        val (controller, engine) = newController()
        controller.startStudy(
            baseSfen = startSfen,
            flip = false,
            originIsBestPv = false,
            originPlyIndex = 0,
            originSelectedIdx = null,
            originAbsolutePly = 0,
            origin = noOrigin,
        )
        controller.analyzeCurrentPosition()
        assertEquals(1, engine.analyzeCallCount)
        assertIs<StudyEvalState.Value>(controller.studyState.value?.evalState)
    }

    @Test
    fun `engineFactoryが例外を投げるとStudyEvalStateはErrorになる`() {
        val controller = StudyController(
            scope = testScope,
            studyEngineFactory = { error("engine unavailable") },
            evalDisplayProvider = { "cp" },
            localEngineLikelyAvailable = { false },
        )
        controller.startStudy(
            baseSfen = startSfen,
            flip = false,
            originIsBestPv = false,
            originPlyIndex = 0,
            originSelectedIdx = null,
            originAbsolutePly = 0,
            origin = noOrigin,
        )
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 6))
        assertEquals(
            StudyEvalState.Preparing,
            controller.studyState.value?.evalState,
            "自動発火は無効化しているので着手直後はPreparingのまま",
        )

        controller.analyzeCurrentPosition()

        assertEquals(StudyEvalState.Error, controller.studyState.value?.evalState)
    }

    @Test
    fun `analyzeCurrentPositionは解析結果をevalStateに反映する`() {
        val (controller, engine) = newController(
            FakeEngine(score = Score.Cp(120)),
            localEngineLikelyAvailable = { false },
        )
        controller.startStudy(
            baseSfen = startSfen,
            flip = false,
            originIsBestPv = false,
            originPlyIndex = 0,
            originSelectedIdx = null,
            originAbsolutePly = 0,
            origin = noOrigin,
        )
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 6))
        assertEquals(0, engine.analyzeCallCount, "自動発火は無効化しているので着手だけでは呼ばれない")

        controller.analyzeCurrentPosition()

        assertEquals(1, engine.analyzeCallCount)
        val evalState = controller.studyState.value?.evalState
        assertTrue(evalState is StudyEvalState.Value)
    }

    @Test
    fun `指せる手が無くなった局面で読み筋が無ければ詰みとして表示する`() {
        // 5三の金を5二へ動かすと後手玉が詰む（5九の飛車が金を支える）。
        val controller = StudyController(
            scope = testScope,
            studyEngineFactory = { BlockingStudyEngine(NoPvEngine(), testDispatcher) },
            evalDisplayProvider = { "cp" },
        )
        controller.startStudy(
            baseSfen = "4k4/9/4G4/9/9/9/9/9/4R4 b - 1",
            flip = false,
            originIsBestPv = false,
            originPlyIndex = 0,
            originSelectedIdx = null,
            originAbsolutePly = 0,
            origin = noOrigin,
        )
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(5, 3))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(5, 2))

        assertIs<StudyEvalState.Value>(controller.studyState.value?.evalState)
    }

    @Test
    fun `指せる手があるのに読み筋が無ければエラーにする`() {
        val controller = StudyController(
            scope = testScope,
            studyEngineFactory = { BlockingStudyEngine(NoPvEngine(), testDispatcher) },
            evalDisplayProvider = { "cp" },
        )
        controller.startStudy(
            baseSfen = startSfen,
            flip = false,
            originIsBestPv = false,
            originPlyIndex = 0,
            originSelectedIdx = null,
            originAbsolutePly = 0,
            origin = noOrigin,
        )
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 6))

        assertEquals(StudyEvalState.Error, controller.studyState.value?.evalState)
    }

    @Test
    fun `着手すると自動的に解析が走りevalStateがValueになる`() {
        val (controller, engine) = newController(FakeEngine(score = Score.Cp(120)))
        controller.startStudy(
            baseSfen = startSfen,
            flip = false,
            originIsBestPv = false,
            originPlyIndex = 0,
            originSelectedIdx = null,
            originAbsolutePly = 0,
            origin = noOrigin,
        )
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 6))

        assertEquals(1, engine.analyzeCallCount, "ボタン操作なしで自動的に解析が走る")
        assertIs<StudyEvalState.Value>(controller.studyState.value?.evalState)
    }

    @Test
    fun `ローカルエンジンが使える見込みが無いときは自動発火せずPreparingになる`() {
        val (controller, engine) = newController(localEngineLikelyAvailable = { false })
        controller.startStudy(
            baseSfen = startSfen,
            flip = false,
            originIsBestPv = false,
            originPlyIndex = 0,
            originSelectedIdx = null,
            originAbsolutePly = 0,
            origin = noOrigin,
        )
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 6))

        assertEquals(0, engine.analyzeCallCount, "サーバークォータ保護のため着手だけでは解析しない")
        assertEquals(StudyEvalState.Preparing, controller.studyState.value?.evalState)
    }

    @Test
    fun `検討タブの初回評価もローカルエンジンの準備中はPreparingになる`() {
        val (controller, engine) = newController(localEngineLikelyAvailable = { false })
        controller.startStudy(
            baseSfen = startSfen,
            flip = false,
            originIsBestPv = false,
            originPlyIndex = 0,
            originSelectedIdx = null,
            originAbsolutePly = 0,
            origin = noOrigin,
        )

        controller.autoAnalyzeCurrentPosition()

        assertEquals(0, engine.analyzeCallCount, "ローカルエンジン準備中はサーバーへフォールバックしない")
        assertEquals(StudyEvalState.Preparing, controller.studyState.value?.evalState)
    }

    @Test
    fun `Preparing中にローカルエンジンが使えるようになるとユーザー操作なしで解析される`() {
        var available = false
        val (controller, engine) = newController(localEngineLikelyAvailable = { available })
        controller.startStudy(
            baseSfen = startSfen,
            flip = false,
            originIsBestPv = false,
            originPlyIndex = 0,
            originSelectedIdx = null,
            originAbsolutePly = 0,
            origin = noOrigin,
        )
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 6))
        assertEquals(StudyEvalState.Preparing, controller.studyState.value?.evalState)
        assertEquals(0, engine.analyzeCallCount)

        available = true
        testScope.testScheduler.advanceUntilIdle()

        assertEquals(1, engine.analyzeCallCount)
        assertIs<StudyEvalState.Value>(controller.studyState.value?.evalState)
    }

    @Test
    fun `Preparingが上限まで続くとErrorへ昇格する`() {
        val (controller, engine) = newController(localEngineLikelyAvailable = { false })
        controller.startStudy(
            baseSfen = startSfen,
            flip = false,
            originIsBestPv = false,
            originPlyIndex = 0,
            originSelectedIdx = null,
            originAbsolutePly = 0,
            origin = noOrigin,
        )
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 6))
        assertEquals(StudyEvalState.Preparing, controller.studyState.value?.evalState)

        testScope.testScheduler.advanceUntilIdle()

        assertEquals(StudyEvalState.Error, controller.studyState.value?.evalState)
        assertEquals(0, engine.analyzeCallCount, "昇格自体はサーバー解析を発火しない")
    }

    @Test
    fun `上限直前にローカルエンジンが使えるようになればErrorにせず解析する`() {
        var available = false
        val (controller, engine) = newController(localEngineLikelyAvailable = { available })
        controller.startStudy(
            baseSfen = startSfen,
            flip = false,
            originIsBestPv = false,
            originPlyIndex = 0,
            originSelectedIdx = null,
            originAbsolutePly = 0,
            origin = noOrigin,
        )
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 6))

        testScope.testScheduler.advanceTimeBy(28_000)
        assertEquals(StudyEvalState.Preparing, controller.studyState.value?.evalState)
        available = true
        testScope.testScheduler.advanceUntilIdle()

        assertEquals(1, engine.analyzeCallCount)
        assertIs<StudyEvalState.Value>(controller.studyState.value?.evalState)
    }

    @Test
    fun `Error昇格後も明示再試行なら解析できる`() {
        val (controller, engine) = newController(
            FakeEngine(score = Score.Cp(120)),
            localEngineLikelyAvailable = { false },
        )
        controller.startStudy(
            baseSfen = startSfen,
            flip = false,
            originIsBestPv = false,
            originPlyIndex = 0,
            originSelectedIdx = null,
            originAbsolutePly = 0,
            origin = noOrigin,
        )
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 6))
        testScope.testScheduler.advanceUntilIdle()
        assertEquals(StudyEvalState.Error, controller.studyState.value?.evalState)

        controller.analyzeCurrentPosition()

        assertEquals(1, engine.analyzeCallCount)
        assertIs<StudyEvalState.Value>(controller.studyState.value?.evalState)
    }

    @Test
    fun `Error昇格後にさらに着手すると新しい局面はPreparingからやり直す`() {
        val (controller, _) = newController(localEngineLikelyAvailable = { false })
        controller.startStudy(
            baseSfen = startSfen,
            flip = false,
            originIsBestPv = false,
            originPlyIndex = 0,
            originSelectedIdx = null,
            originAbsolutePly = 0,
            origin = noOrigin,
        )
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 6))
        testScope.testScheduler.advanceUntilIdle()
        assertEquals(StudyEvalState.Error, controller.studyState.value?.evalState)

        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(3, 3))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(3, 4))

        assertEquals(StudyEvalState.Preparing, controller.studyState.value?.evalState)
    }

    /** 局面Aの解析中にBへ進むレースで、AをキャッシュしBを取りこぼさないことを保証する。 */
    @Test
    fun `解析中に次の手を指すと古い局面の結果は捨てずにキャッシュしつつ現在局面が解析される`() {
        val engine = FakeEngine(score = Score.Cp(50))
        val ioTestDispatcher = StandardTestDispatcher(testScope.testScheduler)
        val controller = StudyController(
            scope = testScope,
            studyEngineFactory = { BlockingStudyEngine(engine, ioTestDispatcher) },
            evalDisplayProvider = { "cp" },
        )
        controller.startStudy(
            baseSfen = startSfen,
            flip = false,
            originIsBestPv = false,
            originPlyIndex = 0,
            originSelectedIdx = null,
            originAbsolutePly = 0,
            origin = noOrigin,
        )
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 6))
        assertEquals(StudyEvalState.Loading, controller.studyState.value?.evalState)
        assertEquals(0, engine.analyzeCallCount, "ioDispatcherをまだ進めていないのでエンジン未呼び出し")

        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(3, 3))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(3, 4))
        assertEquals(listOf("7g7f", "3c3d"), controller.studyState.value?.moves)
        assertEquals(
            StudyEvalState.None,
            controller.studyState.value?.evalState,
            "Aの解析実行中はBの自動発火が保留される（空スロットのまま）",
        )

        testScope.testScheduler.advanceUntilIdle()

        assertEquals(2, engine.analyzeCallCount, "AがBに割り込まれず、Bも取りこぼされない")
        assertEquals(
            listOf("7g7f", "3c3d"),
            controller.studyState.value?.moves,
            "現在局面はBのまま",
        )
        assertIs<StudyEvalState.Value>(controller.studyState.value?.evalState)
        assertIs<StudyEvalState.Value>(controller.studyState.value?.chipEvalStates?.getOrNull(0))
    }

    @Test
    fun `1手戻ってもdisplayLineは縮まず先の手が残り続ける`() {
        val (controller, _) = newController()
        controller.startStudy(
            baseSfen = startSfen,
            flip = false,
            originIsBestPv = false,
            originPlyIndex = 0,
            originSelectedIdx = null,
            originAbsolutePly = 0,
            origin = noOrigin,
        )
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 6))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(3, 3))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(3, 4))
        assertEquals(listOf("7g7f", "3c3d"), controller.studyState.value?.moves)
        assertEquals(listOf("7g7f", "3c3d"), controller.studyState.value?.displayLine)

        controller.studyStepBack()

        assertEquals(
            listOf("7g7f"),
            controller.studyState.value?.moves,
            "1手戻ったので現在局面はmoves=[7g7f]",
        )
        assertEquals(
            listOf("7g7f", "3c3d"),
            controller.studyState.value?.displayLine,
            "displayLineは縮めず先の手(3c3d)のチップを表示し続ける",
        )
    }

    @Test
    fun `先のチップタップ相当_onChipTapped_で戻らずdisplayLineの先まで進める`() {
        val (controller, _) = newController()
        controller.startStudy(
            baseSfen = startSfen,
            flip = false,
            originIsBestPv = false,
            originPlyIndex = 0,
            originSelectedIdx = null,
            originAbsolutePly = 0,
            origin = noOrigin,
        )
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 6))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(3, 3))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(3, 4))
        controller.studyStepBack()
        assertEquals(listOf("7g7f"), controller.studyState.value?.moves)

        controller.onChipTapped(2)

        assertEquals(
            listOf("7g7f", "3c3d"),
            controller.studyState.value?.moves,
            "displayLineの先のチップをタップすると、そこまで指し直さずに進める",
        )
        assertEquals(listOf("7g7f", "3c3d"), controller.studyState.value?.displayLine)
    }

    @Test
    fun `戻ってから別の手を指すとdisplayLineが新しいラインに置き換わる`() {
        val (controller, _) = newController()
        controller.startStudy(
            baseSfen = startSfen,
            flip = false,
            originIsBestPv = false,
            originPlyIndex = 0,
            originSelectedIdx = null,
            originAbsolutePly = 0,
            origin = noOrigin,
        )
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 6))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(3, 3))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(3, 4))
        controller.studyResetToStart()
        assertEquals(emptyList(), controller.studyState.value?.moves)
        assertEquals(
            listOf("7g7f", "3c3d"),
            controller.studyState.value?.displayLine,
            "リセット直後はまだ旧ラインを表示している",
        )

        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(2, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(2, 6))

        assertEquals(listOf("2g2f"), controller.studyState.value?.moves)
        assertEquals(
            listOf("2g2f"),
            controller.studyState.value?.displayLine,
            "別の手を指したのでdisplayLineは新しいラインに置き換わる（旧ラインは木には残る）",
        )
    }

    @Test
    fun `検討の解析は3候補を要求し、返ってきた候補を評価の高い順に並べる`() {
        // 7g7f のあとの局面（後手番）の候補手を返す。
        val engine = MultiPvEngine(
            listOf(
                Score.Cp(120) to "3c3d",
                Score.Cp(90) to "8c8d",
                Score.Cp(40) to "4a3b",
            ),
        )
        val controller = StudyController(
            scope = testScope,
            studyEngineFactory = { BlockingStudyEngine(engine, testDispatcher) },
            evalDisplayProvider = { "cp" },
        )
        controller.startStudy(
            baseSfen = startSfen,
            flip = false,
            originIsBestPv = false,
            originPlyIndex = 0,
            originSelectedIdx = null,
            originAbsolutePly = 0,
            origin = noOrigin,
        )
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 6))

        assertEquals(Engine.STUDY_MULTI_PV, engine.requestedMultiPv)
        assertEquals(EngineInvariants.NODES, engine.requestedNodes)
        val value = assertIs<StudyEvalState.Value>(controller.studyState.value?.evalState)
        assertEquals(listOf("3c3d", "8c8d", "4a3b"), value.candidates.map { it.moveUsi })
        assertEquals(value.label, value.candidates.first().label, "先頭の候補手は局面の評価と同じ")
    }

    @Test
    fun `候補手を選ぶとその手を指す`() {
        val engine = MultiPvEngine(listOf(Score.Cp(0) to "7g7f"))
        val controller = StudyController(
            scope = testScope,
            studyEngineFactory = { BlockingStudyEngine(engine, testDispatcher) },
            evalDisplayProvider = { "cp" },
        )
        controller.startStudy(
            baseSfen = startSfen,
            flip = false,
            originIsBestPv = false,
            originPlyIndex = 0,
            originSelectedIdx = null,
            originAbsolutePly = 0,
            origin = noOrigin,
        )
        controller.onCandidateSelected("2g2f")
        assertEquals(listOf("2g2f"), controller.studyState.value?.moves)

        controller.onCandidateSelected("9z9z")
        assertEquals(listOf("2g2f"), controller.studyState.value?.moves, "指せない手は無視する")
    }

    @Test
    fun `MultiPV番号が評価の順と食い違っていても候補手は評価の高い順に並ぶ`() {
        // 固定ノードで打ち切ると、最後の反復で番号ごとに深さの違う評価が残ることがある。
        val engine = MultiPvEngine(
            listOf(
                Score.Cp(40) to "3c3d",
                Score.Cp(120) to "8c8d",
                Score.Cp(90) to "4a3b",
            ),
        )
        val controller = StudyController(
            scope = testScope,
            studyEngineFactory = { BlockingStudyEngine(engine, testDispatcher) },
            evalDisplayProvider = { "cp" },
        )
        controller.startStudy(
            baseSfen = startSfen,
            flip = false,
            originIsBestPv = false,
            originPlyIndex = 0,
            originSelectedIdx = null,
            originAbsolutePly = 0,
            origin = noOrigin,
        )
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 6))

        val value = assertIs<StudyEvalState.Value>(controller.studyState.value?.evalState)
        assertEquals(listOf("8c8d", "4a3b", "3c3d"), value.candidates.map { it.moveUsi })
        assertEquals(value.label, value.candidates.first().label, "先頭の候補手は局面の評価と同じ")
    }
    @Test
    fun `局面の確認済み詰みは未確認候補の数値より優先する`() {
        val value = mateCandidates(listOf(Score.Mate(-2) to "3c3d", Score.Cp(-9999) to "8c8d"))
        assertIs<dev.miyado.shogisupplement.blunder.PositionEvalDisplay.EvalText.Mate>(value.label.value)
        assertEquals("3c3d", value.candidates.first().moveUsi)
    }

    @Test
    fun `初手固定候補の詰み手数を局面全体の最短手数にはしない`() {
        val value = mateCandidates(listOf(Score.Cp(9999) to "3c3d", Score.Mate(5) to "8c8d"))
        assertIs<dev.miyado.shogisupplement.blunder.PositionEvalDisplay.EvalText.Cp>(value.label.value)
        assertIs<dev.miyado.shogisupplement.blunder.PositionEvalDisplay.EvalText.Mate>(value.candidates.first().label.value)
    }

    @Test
    fun `詰み確認で最善手が更新されても同じ候補を重複表示しない`() {
        val value = mateCandidates(listOf(Score.Mate(3) to "3c3d", Score.Cp(9999) to "3c3d"))
        assertEquals(1, value.candidates.size)
    }

    private fun mateCandidates(scores: List<Pair<Score, String>>): StudyEvalState.Value {
        val engine = MultiPvEngine(scores)
        val controller = StudyController(
            scope = testScope,
            studyEngineFactory = { BlockingStudyEngine(engine, testDispatcher) },
            evalDisplayProvider = { "cp" },
        )
        controller.startStudy(
            baseSfen = startSfen, flip = false, originIsBestPv = false,
            originPlyIndex = 0, originSelectedIdx = null, originAbsolutePly = 0, origin = noOrigin,
        )
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 7))
        controller.onStudySquareTapped(dev.miyado.shogisupplement.board.ShogiSquare(7, 6))
        return assertIs<StudyEvalState.Value>(controller.studyState.value?.evalState)
    }

    /** 局面ごとの流れをテストから操作する。 */
    private class FakeLiveEngine : LiveStudyEngine {
        val flows = mutableMapOf<List<String>, MutableSharedFlow<StudySnapshot>>()
        var quitCount = 0
        fun flow(moves: List<String>) = flows.getOrPut(moves) { MutableSharedFlow(extraBufferCapacity = 8) }
        override fun analyze(sfen: String, moves: List<String>, multiPv: Int): Flow<StudySnapshot> = flow(moves)
        override fun displayWinProbability(score: Score): Double? = null
        override fun quit() { quitCount++ }
        fun readers(vararg moves: String) = flow(moves.toList()).subscriptionCount.value
    }

    private fun liveController(engine: FakeLiveEngine) = StudyController(
        scope = testScope,
        studyEngineFactory = { error("読み続ける検討では使わない") },
        evalDisplayProvider = { "cp" },
        live = LiveStudy(testDispatcher) { engine },
    ).also { it.startStudy(startSfen, false, false, 0, null, 0, noOrigin) }

    private fun snapshot(depth: Int, move: String, cp: Int) =
        StudySnapshot(depth, listOf(PvInfo(1, Score.Cp(cp), listOf(move), 1L)))

    private fun StudyController.shown() = assertIs<StudyEvalState.Value>(studyState.value?.evalState)

    @Test
    fun `検討パネルが見えている間だけ表示局面を読み続ける`() {
        val engine = FakeLiveEngine()
        val controller = liveController(engine)
        assertEquals(0, engine.readers())
        controller.setPanelVisible(true)
        assertEquals(1, engine.readers())
        assertEquals(StudyEvalState.Loading, controller.studyState.value?.evalState)
        assertTrue(controller.studyState.value!!.isReading)

        engine.flow(emptyList()).tryEmit(snapshot(10, "7g7f", 50))
        testScope.testScheduler.advanceUntilIdle()
        engine.flow(emptyList()).tryEmit(snapshot(11, "2g2f", 80))
        testScope.testScheduler.advanceUntilIdle()
        assertEquals(11, controller.shown().depth)
        assertEquals("2g2f", controller.shown().candidates.single().moveUsi)

        controller.setPanelVisible(false)
        assertEquals(0, engine.readers())
        assertFalse(controller.studyState.value!!.isReading)
        assertEquals(11, controller.shown().depth)
    }

    @Test
    fun `手を進めると前の局面の読みをやめ、戻ったときは浅い読みで上書きしない`() {
        val engine = FakeLiveEngine()
        val controller = liveController(engine)
        controller.setPanelVisible(true)
        engine.flow(emptyList()).tryEmit(snapshot(15, "7g7f", 50))
        testScope.testScheduler.advanceUntilIdle()

        controller.onCandidateSelected("7g7f")
        assertEquals(0, engine.readers())
        assertEquals(1, engine.readers("7g7f"))
        assertEquals(StudyEvalState.Loading, controller.studyState.value?.evalState)

        controller.studyStepBack()
        assertEquals(1, engine.readers())
        engine.flow(emptyList()).tryEmit(snapshot(12, "2g2f", 10))
        testScope.testScheduler.advanceUntilIdle()
        assertEquals(15, controller.shown().depth)
        engine.flow(emptyList()).tryEmit(snapshot(16, "2g2f", 60))
        testScope.testScheduler.advanceUntilIdle()
        assertEquals("2g2f", controller.shown().candidates.single().moveUsi)

        controller.endStudy()
        assertEquals(0, engine.readers())
        assertEquals(1, engine.quitCount)
    }
}
