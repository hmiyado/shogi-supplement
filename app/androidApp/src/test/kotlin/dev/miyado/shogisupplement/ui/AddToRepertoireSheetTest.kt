package dev.miyado.shogisupplement.ui

import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.miyado.shogisupplement.board.ShogiBoard
import dev.miyado.shogisupplement.repertoire.RepertoireCodec
import dev.miyado.shogisupplement.repertoire.RepertoireDocument
import dev.miyado.shogisupplement.repertoire.RepertoireEntry
import dev.miyado.shogisupplement.repertoire.RepertoireRepository
import dev.miyado.shogisupplement.repertoire.RepertoireStart
import dev.miyado.shogisupplement.repertoire.addGameMoves
import dev.miyado.shogisupplement.repertoire.withLine
import dev.miyado.shogisupplement.ui.repertoire.AddToRepertoireSheet
import dev.miyado.shogisupplement.ui.theme.ShogiTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h1100dp-xxhdpi", application = android.app.Application::class)
class AddToRepertoireSheetTest {
    @get:Rule val rule = createComposeRule()

    private val hirate = ShogiBoard().toSfen()
    private val moves = listOf("7g7f", "3c3d", "2g2f", "8c8d", "2f2e")
    private val document = RepertoireDocument("居飛車", listOf(RepertoireStart(hirate)))
        .withLine(hirate, listOf("7g7f", "3c3d", "2g2f", "4c4d"))

    private fun showSheet(repository: RepertoireRepository) {
        rule.setContent {
            ShogiTheme {
                Surface {
                    AddToRepertoireSheet(
                        repository = repository, owner = "owner", sync = null, movesUsi = moves,
                        initialEndPly = moves.size, suggestedName = "新しい定跡名", userSide = "sente",
                        flip = false, onDismiss = {}, onCompleted = {},
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    @Test fun existingRepertoireIsShownAndReceivesGameMoves() {
        val repository = Repository(document)
        showSheet(repository)
        rule.onNodeWithText("「居飛車」に追加").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(
            document.addGameMoves(moves, 0, moves.size, side = "sente"),
            RepertoireCodec.document(repository.entries("owner").single().payload),
        )
    }

    @Test fun returningFromNewTabShowsExistingRepertoire() {
        showSheet(Repository(document))
        rule.onNodeWithText("新規作成").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("既存の定跡に追加").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("「居飛車」に追加").performScrollTo().assertIsDisplayed()
    }

    private class Repository(document: RepertoireDocument) : RepertoireRepository {
        private var entry = RepertoireEntry("one", "line", RepertoireCodec.encode(document), 1, null, true)
        override fun entries(owner: String) = listOf(entry)
        override fun save(owner: String, id: String, kind: String, payload: String) {
            entry = RepertoireEntry(id, kind, payload, entry.revision + 1, null, true)
        }
        override fun acknowledge(owner: String, id: String, revision: Long, remoteVersion: String) {}
        override fun acceptRemote(owner: String, id: String, kind: String, payload: String, remoteVersion: String) {}
    }
}
