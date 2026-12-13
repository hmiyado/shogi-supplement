package dev.miyado.shogisupplement.ui

import dev.miyado.shogisupplement.repertoire.movesAt
import dev.miyado.shogisupplement.board.ShogiMove
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.github.takahirom.roborazzi.captureRoboImage
import dev.miyado.shogisupplement.board.*
import dev.miyado.shogisupplement.engine.StudyEngine
import dev.miyado.shogisupplement.engine.PvInfo
import dev.miyado.shogisupplement.repertoire.*
import dev.miyado.shogisupplement.ui.repertoire.InitialPositionEditorScreen
import dev.miyado.shogisupplement.ui.repertoire.RepertoireScreen
import dev.miyado.shogisupplement.ui.theme.ShogiTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h800dp-xxhdpi", application = android.app.Application::class)
class RepertoireScreenScreenshotTest {
    @get:Rule val rule = createComposeRule()

    @Test fun rootTabsHideDuringRepertoireEditingAndReturnToList() {
        val repo = Repository()
        repo.save("owner", "line", "line", RepertoireCodec.encode(RepertoireDocument("テスト定跡", listOf(RepertoireStart(ShogiBoard().toSfen())))))
        rule.setContent { ShogiTheme { Surface {
            dev.miyado.shogisupplement.ui.navigation.RootTabShell(
                selected = dev.miyado.shogisupplement.navigation.RootTab.REPERTOIRE,
                visible = true, screenKey = "repertoire", onSelect = {}) {
                RepertoireScreen(repo, "owner", null, { Engine() }, {})
            }
        } } }
        rule.onNodeWithText("ホーム").assertIsDisplayed()
        rule.onNodeWithText("テスト定跡").performClick()
        rule.onNodeWithText("ホーム").assertDoesNotExist()
        rule.onNodeWithContentDescription("戻る").performClick()
        rule.onNodeWithText("ホーム").assertIsDisplayed()
    }

    @Test fun deleteRepertoireRequiresConfirmationAndKeepsLabels() {
        val repo = Repository()
        repo.save("owner", "line", "line", RepertoireCodec.encode(RepertoireDocument("削除対象", listOf(RepertoireStart(ShogiBoard().toSfen())))))
        repo.save("owner", "label", "labels", RepertoireCodec.encode(PositionLabels("position", listOf("残すラベル"))))
        rule.setContent { ShogiTheme { Surface { RepertoireScreen(repo, "owner", null, { Engine() }, {}) } } }
        rule.onNodeWithText("定跡一覧").assertIsDisplayed()
        rule.onNodeWithContentDescription("削除する定跡を選択").performClick()
        rule.onNodeWithText("削除対象").performClick()
        rule.onNodeWithContentDescription("定跡を削除").performClick()
        rule.onNodeWithText("キャンセル").performClick()
        rule.onNodeWithText("削除対象").assertIsDisplayed()
        rule.onNodeWithContentDescription("定跡を削除").performClick()
        rule.onNodeWithText("削除", useUnmergedTree = true).performClick()
        rule.onNodeWithText("削除対象").assertDoesNotExist()
        rule.runOnIdle {
            assertEquals(true, RepertoireCodec.document(repo.entries("owner").single { it.kind == "line" }.payload).deleted)
            assertEquals(listOf("残すラベル"), RepertoireCodec.labels(repo.entries("owner").single { it.kind == "labels" }.payload).labels)
        }
    }

    @Test fun partialDeletionStillSynchronizesSuccessfulEntries() {
        val repo = Repository()
        listOf("A", "B").forEach { name -> repo.save("owner", name, "line", RepertoireCodec.encode(RepertoireDocument(name, listOf(RepertoireStart(ShogiBoard().toSfen()))))) }
        val uploaded = mutableListOf<RepertoireEntry>()
        val remote = object : RepertoireRemote {
            override suspend fun list(owner: String) = emptyList<RemoteRepertoireEntry>()
            override suspend fun put(owner: String, entry: RepertoireEntry): String {
                uploaded.add(entry)
                return "version"
            }
        }
        val sync = RepertoireSync(repo, remote) { "owner" }
        rule.setContent { ShogiTheme { Surface { RepertoireScreen(repo, "owner", sync, { Engine() }, {}) } } }
        rule.onNodeWithContentDescription("削除する定跡を選択").performClick()
        rule.onNodeWithText("A").performClick()
        rule.onNodeWithText("B").performClick()
        rule.onNodeWithContentDescription("定跡を削除").performClick()
        rule.runOnIdle {
            uploaded.clear()
            repo.save("owner", "B", "line", RepertoireCodec.encode(RepertoireDocument("変更済みB", listOf(RepertoireStart(ShogiBoard().toSfen())))))
        }
        rule.onNodeWithText("削除", useUnmergedTree = true).performClick()
        rule.waitForIdle()
        rule.runOnIdle {
            assertTrue(uploaded.any { it.id == "A" && RepertoireCodec.document(it.payload).deleted })
            assertFalse(RepertoireCodec.document(repo.entries("owner").single { it.id == "B" }.payload).deleted)
        }
    }

    @Test fun unmatchedLabelRemainsVisibleAndDisabled() {
        rule.setContent { ShogiTheme { Surface {
            dev.miyado.shogisupplement.ui.gamelist.GameListFilterBar(
                allGames = emptyList(), knownPositionLabels = listOf("終盤の課題"),
                filter = dev.miyado.shogisupplement.db.GameListFilter(), onFilterChange = {})
        } } }
        rule.onNodeWithTag("filter_position_label_終盤の課題").assertIsNotEnabled()
    }

    @Test fun dragBoardToHandAndBackOnFlippedBoard() {
        var applied: String? = null
        rule.setContent { ShogiTheme { Surface { InitialPositionEditorScreen(ShogiBoard().toSfen(), false, {}, { applied = it }) } } }
        rule.onNodeWithText("反転").performClick()
        val source = rule.onNodeWithTag("board_sq_8_8").fetchSemanticsNode().boundsInRoot.center
        val hand = rule.onNodeWithTag("hand_region_gote").fetchSemanticsNode().boundsInRoot.center
        rule.onRoot().performTouchInput { swipe(source, hand, 600) }
        rule.onNodeWithTag("hand_piece_gote_B", useUnmergedTree = true).assertExists()
        val held = rule.onNodeWithTag("hand_piece_gote_B", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
        val target = rule.onNodeWithTag("board_sq_5_5").fetchSemanticsNode().boundsInRoot.center
        rule.onRoot().performTouchInput { swipe(held, target, 600) }
        rule.onNodeWithText("この盤面で開始").performClick()
        rule.runOnIdle {
            val board = ShogiBoard.fromSfen(requireNotNull(applied))
            assertNull(board.pieceAt(ShogiSquare(8, 8)))
            assertEquals(ShogiPiece(PieceType.BISHOP, Side.WHITE), board.pieceAt(ShogiSquare(5, 5)))
            assertTrue(board.getHand(Side.WHITE).isEmpty())
        }
    }

    @Test fun labelsShowWholeTreeAndRequireConfirmationToRemove() {
        val repo = Repository()
        val sfen = ShogiBoard().toSfen()
        repo.addPositionLabel("owner", sfen, PositionLabelScope.ALL, "初期局面")
        val later = ShogiBoard().also { it.push(ShogiMove.fromUsi("7g7f")) }.toSfen()
        repo.addPositionLabel("owner", later, PositionLabelScope.BLACK, "角道")
        val doc = RepertoireDocument("定跡", listOf(RepertoireStart(sfen))).withLine(sfen, listOf("7g7f"))
        rule.setContent { ShogiTheme { Surface(Modifier.fillMaxSize()) {
            dev.miyado.shogisupplement.ui.repertoire.PositionLabelEditor(repo, "owner", sfen, {}, document = doc)
        } } }
        rule.onNodeWithText("先手：角道").assertIsDisplayed()
        rule.onNodeWithText("編集").assertDoesNotExist()
        rule.onRoot().captureRoboImage(filePath = "src/test/snapshots/repertoire_labels.png", roborazziOptions = screenshotRoborazziOptions)
        rule.onNodeWithContentDescription("先手：角道 を削除").performClick()
        rule.onNodeWithText("キャンセル").performClick()
        rule.onNodeWithText("先手：角道").assertIsDisplayed()
        rule.onNodeWithContentDescription("先手：角道 を削除").performClick()
        rule.onNodeWithText("削除する").performClick()
        rule.onNodeWithText("先手：角道").assertDoesNotExist()
        rule.onNodeWithText("局面ラベルを付ける").performClick()
        rule.onNodeWithText("ラベル名").performTextInput("自分の形")
        rule.onNodeWithText("追加", useUnmergedTree = true).performClick()
        rule.onAllNodesWithText("先手：自分の形").onFirst().assertIsDisplayed()
    }

    @Test fun gameCardShowsPositionLabels() {
        val game = dev.miyado.shogisupplement.db.GameRecord(id = 1, fileName = "サンプル棋譜", contentHash = "one", moveCount = 10,
            senteName = null, goteName = null, analyzedAt = 0, rating = 0, coefVersion = "", positionLabels = setOf("角道", "居飛車"))
        rule.setContent { ShogiTheme { Surface { dev.miyado.shogisupplement.ui.common.GameCard(game, {}) } } }
        rule.onNodeWithText("角道").assertIsDisplayed()
        rule.onNodeWithText("居飛車").assertIsDisplayed()
        rule.onRoot().captureRoboImage(filePath = "src/test/snapshots/game_card_position_labels.png", roborazziOptions = screenshotRoborazziOptions)
    }

    @Test fun homeRepertoireEntry() {
        rule.setContent { ShogiTheme { Surface {
            dev.miyado.shogisupplement.ui.home.HomeScreen(emptyList(), onOpenKif = {}, onGameClick = {}, onOpenRepertoire = {})
        } } }
        rule.onRoot().captureRoboImage(filePath = "src/test/snapshots/home_repertoire_entry.png", roborazziOptions = screenshotRoborazziOptions)
    }

    @Test fun initialEditor() {
        rule.setContent { ShogiTheme { Surface { InitialPositionEditorScreen(ShogiBoard().toSfen(), false, {}, {}) } } }
        rule.onRoot().captureRoboImage(filePath = "src/test/snapshots/repertoire_editor.png", roborazziOptions = screenshotRoborazziOptions)
    }

    @Test fun selectedPieceMovesToHandByTappingRegionAndApplyConfirmsClearing() {
        var applied: String? = null
        rule.setContent { ShogiTheme { Surface { InitialPositionEditorScreen(ShogiBoard().toSfen(), true, {}, { applied = it }) } } }
        rule.onNodeWithTag("board_sq_7_7").performClick()
        rule.onNodeWithTag("hand_region_gote").performClick()
        rule.onNodeWithTag("hand_piece_gote_P", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("この盤面で開始").performClick()
        rule.onNodeWithText("現在の手順を消して、この盤面から開始します。").assertIsDisplayed()
        assertNull(applied)
        rule.onAllNodesWithText("この盤面で開始").onLast().performClick()
        rule.runOnIdle {
            val board = ShogiBoard.fromSfen(requireNotNull(applied))
            assertNull(board.pieceAt(ShogiSquare(7, 7)))
            assertEquals(1, board.getHand(Side.WHITE)[PieceType.PAWN])
        }
    }

    @Test fun pieceBoxContainsOnlyRemovedPiecesAndReturnsThemToBoard() {
        var applied: String? = null
        rule.setContent { ShogiTheme { Surface { InitialPositionEditorScreen(ShogiBoard().toSfen(), false, {}, { applied = it }) } } }
        rule.onNodeWithTag("board_sq_8_8").performClick()
        rule.onNodeWithTag("editor_piece_box").performClick()
        rule.onNodeWithTag("editor_piece_box").onChildren().filter(hasText("角")).onFirst().performClick()
        rule.onNodeWithTag("board_sq_5_5").performClick()
        rule.onNodeWithText("この盤面で開始").performClick()
        rule.runOnIdle {
            val board = ShogiBoard.fromSfen(requireNotNull(applied))
            assertNull(board.pieceAt(ShogiSquare(8, 8)))
            assertEquals(ShogiPiece(PieceType.BISHOP, Side.BLACK), board.pieceAt(ShogiSquare(5, 5)))
        }
    }

    @Test fun repertoireListAndStudyUseSharedBoardAndStudyPanel() {
        val repo = Repository()
        val openingSfen = ShogiBoard().toSfen()
        repo.save("owner", "one", "line", RepertoireCodec.encode(
            RepertoireDocument("居飛車の出だし", listOf(RepertoireStart(openingSfen))).withLine(openingSfen, listOf("7g7f", "3c3d"))))
        repo.save("owner", "shape", "labels", RepertoireCodec.encode(PositionLabels(
            positionLabelKey(ShogiBoard().toSfen(), PositionLabelScope.WHITE), listOf("平手の形"))))
        rule.setContent { ShogiTheme { Surface { RepertoireScreen(repo, "owner", null, { Engine() }, {}, games = emptyList()) } } }
        rule.onNodeWithText("後手：平手の形").assertIsDisplayed()
        rule.onRoot().captureRoboImage(filePath = "src/test/snapshots/repertoire_list.png", roborazziOptions = screenshotRoborazziOptions)
        rule.onNodeWithText("居飛車の出だし").performClick()
        rule.onRoot().captureRoboImage(filePath = "src/test/snapshots/repertoire_study.png", roborazziOptions = screenshotRoborazziOptions)
        rule.onNode(hasText("検討") and hasClickAction()).performClick()
        rule.onNodeWithContentDescription("1手進む").performClick()
        rule.onNodeWithContentDescription("1手進む").performClick()
        rule.onNodeWithTag("board_sq_2_7").performClick()
        rule.onNodeWithTag("board_sq_2_6").performClick()
        rule.waitForIdle()
        rule.runOnIdle {
            val doc = RepertoireCodec.document(repo.entries("owner").single { it.kind == "line" }.payload)
            assertEquals("2g2f", doc.expandTree(0).single().children.single().children.single().move)
        }
    }

    @Test fun deletingMoveAtPositionSharedByTwoStartsRemovesItFromBoth() {
        val repo = Repository()
        val hirate = ShogiBoard().toSfen()
        val afterPawn = ShogiBoard().also { it.push(ShogiMove.fromUsi("7g7f")) }.toSfen()
        val shared = ShogiBoard().also { b -> listOf("7g7f", "3c3d").forEach { b.push(ShogiMove.fromUsi(it)) } }.toSfen()
        repo.save("owner", "one", "line", RepertoireCodec.encode(
            RepertoireDocument("共有", listOf(RepertoireStart(hirate), RepertoireStart(afterPawn)))
                .withLine(hirate, listOf("7g7f", "3c3d", "2g2f"))
                .withLine(afterPawn, listOf("3c3d", "6g6f"))))
        rule.setContent { ShogiTheme { Surface { RepertoireScreen(repo, "owner", null, { Engine() }, {}, games = emptyList()) } } }
        rule.onNodeWithText("共有").performClick()
        rule.onNode(hasText("検討") and hasClickAction()).performClick()
        repeat(3) { rule.onNodeWithContentDescription("1手進む").performClick() }
        rule.onNodeWithContentDescription("検討の操作").performClick()
        rule.onNodeWithText("分岐を削除").performClick()
        rule.onAllNodesWithText("分岐を削除").onLast().performClick()
        rule.waitForIdle()
        rule.onNode(hasText("定跡") and hasClickAction()).performClick()
        rule.onNodeWithText("開始局面 2").performClick()
        rule.waitForIdle()
        rule.runOnIdle {
            val doc = RepertoireCodec.document(repo.entries("owner").single { it.kind == "line" }.payload)
            assertEquals(listOf("6g6f"), doc.movesAt(shared))
            assertEquals(listOf("6g6f"), doc.expandTree(1).single().children.map { it.move })
        }
    }

    @Test fun playingIntoARepetitionKeepsTheCycleAndReturnsToTheSamePosition() {
        val repo = Repository()
        val hirate = ShogiBoard().toSfen()
        repo.save("owner", "one", "line", RepertoireCodec.encode(RepertoireDocument("循環", listOf(RepertoireStart(hirate)))))
        rule.setContent { ShogiTheme { Surface { RepertoireScreen(repo, "owner", null, { Engine() }, {}, games = emptyList()) } } }
        rule.onNodeWithText("循環").performClick()
        rule.onNode(hasText("検討") and hasClickAction()).performClick()
        listOf("5_9" to "4_8", "5_1" to "4_2", "4_8" to "5_9", "4_2" to "5_1").forEach { (from, to) ->
            rule.onNodeWithTag("board_sq_$from").performClick()
            rule.onNodeWithTag("board_sq_$to").performClick()
            rule.waitForIdle()
        }
        rule.onNodeWithText("検討開始局面").assertIsDisplayed()
        rule.runOnIdle {
            val doc = RepertoireCodec.document(repo.entries("owner").single { it.kind == "line" }.payload)
            assertEquals(listOf("5i4h"), doc.movesAt(hirate))
            assertEquals(4, doc.moves.values.sumOf { it.size })
        }
    }

    private class Engine : StudyEngine {
        override suspend fun analyzeSfen(sfen: String, additionalMoves: List<String>, nodes: Int, multiPv: Int): List<PvInfo> = emptyList()
        override fun quit() {}
    }
    private class Repository : RepertoireRepository {
        private val values = mutableMapOf<String, RepertoireEntry>()
        override fun entries(owner: String) = values.values.toList()
        override fun save(owner: String, id: String, kind: String, payload: String) { values[id] = RepertoireEntry(id, kind, payload, 1, null, true) }
        override fun acknowledge(owner: String, id: String, revision: Long, remoteVersion: String) {}
        override fun acceptRemote(owner: String, id: String, kind: String, payload: String, remoteVersion: String) {}
    }
}
