package dev.miyado.shogisupplement.ui

import androidx.compose.material3.Surface
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.github.takahirom.roborazzi.captureRoboImage
import dev.miyado.shogisupplement.board.ShogiBoard
import dev.miyado.shogisupplement.board.ShogiMove
import dev.miyado.shogisupplement.db.GameRecord
import dev.miyado.shogisupplement.engine.PvInfo
import dev.miyado.shogisupplement.engine.StudyEngine
import dev.miyado.shogisupplement.repertoire.*
import dev.miyado.shogisupplement.ui.repertoire.RepertoireScreen
import dev.miyado.shogisupplement.ui.theme.ShogiTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h800dp-xxhdpi", application = android.app.Application::class)
class Release124PromoScreenshotTest {
    @get:Rule val rule = createComposeRule()

    @Test fun repertoireGamesTab() {
        val repo = Repository()
        val hirate = ShogiBoard().toSfen()
        repo.save("owner", "one", "line", RepertoireCodec.encode(
            RepertoireDocument("居飛車の出だし", listOf(RepertoireStart(hirate)))
                .withLine(hirate, listOf("7g7f", "3c3d", "2g2f", "4c4d"))
                .withLine(hirate, listOf("7g7f", "3c3d", "6g6f"))))
        val labelled = ShogiBoard().also { b -> listOf("7g7f", "3c3d").forEach { b.push(ShogiMove.fromUsi(it)) } }.toSfen()
        repo.addPositionLabel("owner", labelled, PositionLabelScope.ALL, "角道を開け合う")
        val plans = listOf(
            listOf("2g2f", "4c4d") to "sente", listOf("2g2f", "4c4d") to "sente", listOf("2g2f", "8c8d") to "gote",
            listOf("2g2f", "4c4d") to "sente", listOf("2g2f", "8c8d") to "sente", listOf("6g6f", "8c8d") to "gote",
            listOf("6g6f", "4c4d") to "sente", listOf("6g6f", "8c8d") to "gote", listOf("2g2f", "4c4d") to "gote",
        )
        val games = plans.mapIndexed { i, (tail, winner) ->
            GameRecord(id = i + 1L, fileName = "対局${i + 1}", contentHash = "h$i", moveCount = 98L + i * 7,
                senteName = "自分", goteName = "相手${'A' + i}", analyzedAt = 1_796_000_000L - i * 86_400L * 3,
                rating = 1750, coefVersion = "", movesUsi = listOf("7g7f", "3c3d") + tail,
                userSide = "sente", gameWinner = winner, sourcePlace = "wars")
        }
        rule.setContent { ShogiTheme { Surface { RepertoireScreen(repo, "owner", null, { Engine() }, {}, games = games) } } }
        rule.onNodeWithText("居飛車の出だし").performClick()
        rule.onNode(hasText("検討") and hasClickAction()).performClick()
        repeat(2) { rule.onNodeWithContentDescription("1手進む").performClick() }
        rule.waitForIdle()
        rule.onNode(hasText("対局", substring = true) and hasClickAction()).performClick()
        rule.waitForIdle()
        rule.onRoot().captureRoboImage(filePath = "src/test/snapshots/release_1_24_games_tab.png", roborazziOptions = screenshotRoborazziOptions)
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
