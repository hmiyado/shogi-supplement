package dev.miyado.shogisupplement.ui

import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import com.github.takahirom.roborazzi.captureRoboImage
import dev.miyado.shogisupplement.ui.strength.EstimatedStrengthDetailScreen
import dev.miyado.shogisupplement.ui.strength.StrengthDetailBestRank
import dev.miyado.shogisupplement.ui.strength.StrengthDetailData
import dev.miyado.shogisupplement.ui.strength.StrengthDetailService
import dev.miyado.shogisupplement.ui.strength.StrengthDetailServiceRule
import dev.miyado.shogisupplement.ui.strength.TrendCounts
import dev.miyado.shogisupplement.ui.strength.StrengthTrendPoint
import dev.miyado.shogisupplement.ui.theme.ShogiTheme
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 棋力統計画面の VRT。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [34],
    qualifiers = "w400dp-h1200dp-xxhdpi",
    application = android.app.Application::class,
)
class EstimatedStrengthDetailScreenScreenshotTest {

    @Test
    fun strength_detail_default() {
        captureRoboImage(
            filePath = "src/test/snapshots/strength_detail_default.png",
            roborazziOptions = screenshotRoborazziOptions,
        ) {
            ShogiTheme {
                Surface {
                    EstimatedStrengthDetailScreen(
                        data = sampleData(),
                        onBack = {},
                        onEditAccounts = {},
                    )
                }
            }
        }
    }

    @Test
    fun strength_detail_dark() {
        captureRoboImage(
            filePath = "src/test/snapshots/strength_detail_dark.png",
            roborazziOptions = screenshotRoborazziOptions,
        ) {
            ShogiTheme(themeMode = "dark") {
                Surface {
                    EstimatedStrengthDetailScreen(
                        data = sampleData(),
                        onBack = {},
                        onEditAccounts = {},
                    )
                }
            }
        }
    }

    /** 対局サービスに何も入力していない状態（空メッセージ表示）。 */
    @Test
    fun strength_detail_no_services() {
        captureRoboImage(
            filePath = "src/test/snapshots/strength_detail_no_services.png",
            roborazziOptions = screenshotRoborazziOptions,
        ) {
            ShogiTheme {
                Surface {
                    EstimatedStrengthDetailScreen(
                        data = sampleData().copy(bestRank = null, services = emptyList()),
                        onBack = {},
                        onEditAccounts = {},
                    )
                }
            }
        }
    }
}

private fun sampleData(): StrengthDetailData = StrengthDetailData(
    deviation = 58.0,
    rangeLow = 54.0,
    rangeHigh = 62.0,
    bestRank = StrengthDetailBestRank(label = "将棋ウォーズ 初段", ruleLabel = "3分切れ負け"),
    trend = listOf(
        StrengthTrendPoint(1, "11/1", 46.0, 11.3, 1, TrendCounts(8, 17, 50)),
        StrengthTrendPoint(2, "11/4", 56.0, 11.3, 4, TrendCounts(5, 20, 50)),
        StrengthTrendPoint(3, "11/13", 54.0, 11.3, 13, TrendCounts(4, 22, 50)),
    ),
    movingAverage = listOf(
        StrengthTrendPoint(null, "11/1", 46.0, 11.3, 1, TrendCounts(8, 17, 50)),
        StrengthTrendPoint(null, "11/4", 51.0, 11.3, 4, TrendCounts(13, 37, 100)),
        StrengthTrendPoint(null, "11/13", 54.0, 11.3, 13, TrendCounts(4, 22, 50)),
    ),
    services = listOf(
        StrengthDetailService(
            serviceId = "shogi_wars",
            label = "将棋ウォーズ",
            accountName = "sample",
            rules = listOf(
                StrengthDetailServiceRule("10分切れ負け", "2級"),
                StrengthDetailServiceRule("3分切れ負け", "初段"),
                StrengthDetailServiceRule("10秒将棋", null),
            ),
        ),
        StrengthDetailService(
            serviceId = "lishogi",
            label = "lishogi",
            accountName = "sample_shogi",
            ratingText = "1542",
        ),
    ),
    openingGames = sampleGames(),
)

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h1200dp", application = android.app.Application::class)
class StrengthTrendSelectorTest {
    @get:org.junit.Rule
    val rule = createComposeRule()

    @Test
    fun opensOpeningRecordFromCard() {
        var opened = 0
        rule.setContent {
            ShogiTheme {
                EstimatedStrengthDetailScreen(
                    data = sampleData(), onBack = {}, onEditAccounts = {}, onOpenOpeningRecord = { opened++ },
                )
            }
        }
        rule.onNodeWithTag("opening_record_entry").performClick()
        rule.runOnIdle { org.junit.Assert.assertEquals(1, opened) }
    }

    @Test
    fun switchesBetweenAverageAndGameDetails() {
        rule.setContent {
            ShogiTheme {
                EstimatedStrengthDetailScreen(data = sampleData(), onBack = {}, onEditAccounts = {})
            }
        }
        rule.onNodeWithText("44%(22/50)", substring = true).assertExists()
        rule.onNodeWithTag("strengthTrend").performTouchInput {
            click(androidx.compose.ui.geometry.Offset(width * 0.18f, center.y))
        }
        rule.onNodeWithText("13%(13/100)", substring = true).assertExists()
        rule.onNodeWithText("7日移動平均").performClick()
        rule.onNodeWithText("対局ごと").performClick()
        rule.onNodeWithText("8%(4/50)", substring = true).assertExists()
        rule.onNodeWithText("対局ごと").performClick()
        rule.onNodeWithText("7日移動平均").performClick()
        rule.onNodeWithText("44%(22/50)", substring = true).assertExists()
        rule.onNodeWithText("30日").performClick()
        rule.onNodeWithText("7日").performClick()
        rule.onNodeWithText("直近1局").assertExists()
        rule.onNodeWithText("7日").performClick()
        rule.onNodeWithText("全期間").performClick()
        rule.onNodeWithText("直近3局").assertExists()
    }

    @Test
    fun showsYearsAcrossNewYearAndKeepsPeriodWhenSwitchingMode() {
        val data = sampleData()
        fun dated(points: List<StrengthTrendPoint>) = listOf(
            points.first().copy(day = -1, dateLabel = "12/31"),
            points.last().copy(day = 31, dateLabel = "2/1"),
        )
        rule.setContent {
            ShogiTheme {
                EstimatedStrengthDetailScreen(
                    data = data.copy(trend = dated(data.trend), movingAverage = dated(data.movingAverage)),
                    onBack = {}, onEditAccounts = {},
                )
            }
        }
        rule.onNodeWithText("30日").performClick()
        rule.onNodeWithText("90日").performClick()
        rule.onNodeWithText("1969/12/31").assertIsDisplayed()
        rule.onNodeWithText("1970/2/1").assertIsDisplayed()
        rule.onNodeWithText("7日移動平均").performClick()
        rule.onNodeWithText("対局ごと").performClick()
        rule.onNodeWithText("90日").assertIsDisplayed()
        rule.onNodeWithText("1969/12/31").assertIsDisplayed()
    }
}
