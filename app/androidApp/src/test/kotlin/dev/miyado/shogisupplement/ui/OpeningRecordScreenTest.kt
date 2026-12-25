package dev.miyado.shogisupplement.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import dev.miyado.shogisupplement.db.OpeningGame
import dev.miyado.shogisupplement.db.OpeningGameFilter
import dev.miyado.shogisupplement.db.OpeningGameResult
import dev.miyado.shogisupplement.db.OpeningStats
import dev.miyado.shogisupplement.db.TIME_CONTROL_OTHER
import dev.miyado.shogisupplement.ui.strength.OpeningRecordFilterAxes
import dev.miyado.shogisupplement.ui.strength.OpeningRecordScreen
import dev.miyado.shogisupplement.ui.theme.ShogiTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h900dp-xxhdpi", application = android.app.Application::class)
class OpeningRecordScreenTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun opening_record_default() = capture("opening_record_default") {
        OpeningRecordScreen(sampleGames(), onBack = {})
    }

    @Test
    fun opening_record_dark() = capture("opening_record_dark", themeMode = "dark") {
        OpeningRecordScreen(sampleGames(), onBack = {})
    }

    @Test
    fun opening_record_empty() = capture("opening_record_empty") {
        OpeningRecordScreen(emptyList(), onBack = {})
    }

    @Test
    fun opening_record_filter_axes() {
        rule.setContent {
            ShogiTheme {
                Surface(Modifier.testTag("axes")) {
                    OpeningRecordFilterAxes(
                        games = sampleGames(),
                        filter = OpeningGameFilter(ownStyles = setOf("角換わり", "腰掛け銀")),
                        onFilterChange = {},
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
        rule.onNodeWithTag("axes")
            .captureRoboImage("src/test/snapshots/opening_record_filter_axes.png", screenshotRoborazziOptions)
    }

    /** 内訳を開いた状態。 */
    @Test
    fun opening_record_expanded() {
        rule.setContent { ShogiTheme { Surface { OpeningRecordScreen(sampleGames(), onBack = {}) } } }
        rule.onNodeWithTag("opening_record_四間飛車").performClick()
        rule.onNodeWithText("相手の戦型").assertExists()
        rule.onNodeWithTag("opening_record_四間飛車")
            .captureRoboImage("src/test/snapshots/opening_record_expanded.png", screenshotRoborazziOptions)
        rule.onNodeWithTag("opening_record_四間飛車").performClick()
        rule.onNodeWithText("相手の戦型").assertDoesNotExist()
    }

    @Test
    fun switchesToOpponentStyles() {
        rule.setContent { ShogiTheme { OpeningRecordScreen(sampleGames(), onBack = {}) } }
        rule.onNodeWithTag("opening_record_四間飛車").assertExists()
        rule.onNodeWithText("相手").performClick()
        rule.onNodeWithText("vs 角換わり").assertExists()
        rule.onNodeWithTag("opening_record_四間飛車").assertDoesNotExist()
    }

    /** 条件は「検索」で反映し、状態の復元後も残り、「絞り込みを解除」で外れる。 */
    @Test
    fun appliesRestoresAndClearsStyleConditions() {
        val restoration = StateRestorationTester(rule)
        restoration.setContent { ShogiTheme { OpeningRecordScreen(sampleGames(), onBack = {}) } }
        rule.onNodeWithTag("filter_open_button").performClick()
        rule.onNodeWithTag("opening_filter_own_角換わり").performScrollTo().performClick()
        rule.onNodeWithTag("opening_filter_own_四間飛車").assertIsNotEnabled()
        rule.onNodeWithTag("opening_filter_own_腰掛け銀").assertIsEnabled().performClick()
        rule.onNodeWithText("24件").assertExists()
        rule.onNodeWithTag("filter_apply_button").performClick()
        rule.onNodeWithText("6 / 24件").assertExists()
        rule.onNodeWithTag("opening_record_四間飛車").assertDoesNotExist()

        restoration.emulateSavedInstanceStateRestore()
        rule.onNodeWithText("6 / 24件").assertExists()

        rule.onNodeWithTag("filter_open_button").performClick()
        rule.onNodeWithTag("filter_clear_button").performClick()
        rule.onNodeWithText("24件").assertExists()
    }

    /** 画面を離れて別のアカウントで開き直すと条件は初期値、元のアカウントでは残る。 */
    @Test
    fun keepsConditionsPerOwnerAcrossReopening() {
        var owner by mutableStateOf<String?>("a")
        rule.setContent {
            val holder = rememberSaveableStateHolder()
            ShogiTheme {
                owner?.let { current ->
                    holder.SaveableStateProvider("screen") {
                        OpeningRecordScreen(sampleGames(), onBack = {}, owner = current)
                    }
                }
            }
        }
        fun reopen(next: String) {
            rule.runOnIdle { owner = null }
            rule.runOnIdle { owner = next }
        }
        rule.onNodeWithTag("filter_open_button").performClick()
        rule.onNodeWithTag("opening_filter_own_腰掛け銀").performScrollTo().performClick()
        rule.onNodeWithTag("filter_apply_button").performClick()
        rule.onNodeWithText("6 / 24件").assertExists()

        reopen("b")
        rule.onNodeWithText("24件").assertExists()
        reopen("a")
        rule.onNodeWithText("6 / 24件").assertExists()
    }

    private fun capture(name: String, themeMode: String = "light", content: @androidx.compose.runtime.Composable () -> Unit) {
        captureRoboImage("src/test/snapshots/$name.png", roborazziOptions = screenshotRoborazziOptions) {
            ShogiTheme(themeMode = themeMode) { Surface { content() } }
        }
    }
}

internal fun sampleGames(): List<OpeningGame> {
    fun games(
        own: List<String>, opponent: List<String>, wins: Int, losses: Int, draws: Int = 0,
        source: String, time: String, side: String,
    ): List<OpeningGame> {
        fun stats(tags: List<String>) = OpeningStats(tags.firstOrNull() ?: "未分類", "", tags)
        fun game(result: OpeningGameResult) = OpeningGame(stats(own), stats(opponent), result, side, source, time)
        return List(wins) { game(OpeningGameResult.WIN) } + List(losses) { game(OpeningGameResult.LOSS) } +
            List(draws) { game(OpeningGameResult.DRAW) }
    }
    return games(listOf("四間飛車"), listOf(), 5, 3, source = "wars", time = "10分切れ負け", side = "sente") +
        games(listOf("四間飛車", "相振り飛車"), listOf("三間飛車", "相振り飛車"), 2, 2, 1, "kiou", "ショート（3分切れ負け）", "gote") +
        games(listOf("角換わり", "腰掛け銀"), listOf("角換わり"), 2, 4, source = "wars", time = "3分切れ負け", side = "gote") +
        games(listOf("角換わり", "棒銀"), listOf("角換わり"), 3, 0, source = "lishogi", time = TIME_CONTROL_OTHER, side = "sente") +
        games(listOf(), listOf("矢倉"), 0, 1, source = "wars", time = "10分切れ負け", side = "sente") +
        games(listOf("矢倉"), listOf("矢倉"), 0, 0, 1, "wars", "10分切れ負け", "sente")
}
