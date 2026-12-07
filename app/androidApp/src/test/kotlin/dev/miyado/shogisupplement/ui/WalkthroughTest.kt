package dev.miyado.shogisupplement.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.dp
import dev.miyado.shogisupplement.ui.common.LocalScaffoldContentInsets
import dev.miyado.shogisupplement.ui.consent.ConsentScreen
import dev.miyado.shogisupplement.ui.debug.DebugScreen
import dev.miyado.shogisupplement.ui.walkthrough.WalkthroughGate
import dev.miyado.shogisupplement.db.AppDatabase
import dev.miyado.shogisupplement.db.WalkthroughStage
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.github.takahirom.roborazzi.captureRoboImage
import dev.miyado.shogisupplement.db.ServiceDeclaration
import dev.miyado.shogisupplement.ui.theme.ShogiTheme
import dev.miyado.shogisupplement.ui.walkthrough.WalkthroughScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w390dp-h844dp-xhdpi")
class WalkthroughTest {
    @get:Rule val compose = createComposeRule()

    private fun tap(text: String) { compose.onNodeWithText(text).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() } }

    private fun capture(name: String) {
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/snapshots/walkthrough_$name.png", roborazziOptions = screenshotRoborazziOptions)
    }

    @Test
    fun pagerShowsBothPagesBeforeRelease() {
        compose.setContent { ShogiTheme { Surface { WalkthroughScreen {} } } }
        compose.onRoot().performTouchInput {
            down(androidx.compose.ui.geometry.Offset(width * .85f, centerY))
            moveBy(androidx.compose.ui.geometry.Offset(-width * .48f, 0f), 200)
        }
        compose.onNodeWithText("将棋サプリ").assertIsDisplayed()
        compose.onNodeWithText("今の棋力を知る").assertIsDisplayed()
        capture("drag")
        compose.onRoot().performTouchInput {
            moveBy(androidx.compose.ui.geometry.Offset(width * .45f, 0f), 200)
            up()
        }
        compose.onNodeWithText("将棋サプリ").assertIsDisplayed()
    }

    @Test
    fun swipeMovesOnePageWithoutSkippingSelectionOrSubmitting() {
        var completed = false
        compose.setContent { ShogiTheme { Surface { WalkthroughScreen { completed = true } } } }
        fun left() { compose.onRoot().performTouchInput { swipeLeft() } }
        fun right() { compose.onRoot().performTouchInput { swipeRight() } }
        left()
        compose.onNodeWithText("今の棋力を知る").assertExists()
        right()
        compose.onNodeWithText("将棋サプリ").assertExists()
        tap("スキップ")
        left()
        compose.onNodeWithText("棋力を教えてください").assertExists()
        tap("将棋ウォーズ")
        left()
        compose.onNodeWithText("将棋ウォーズの棋力").assertExists()
        left()
        compose.runOnIdle { check(!completed) }
        right()
        compose.onNodeWithText("将棋ウォーズ").assertIsOn()
    }

    @Test
    fun consentRespectsSafeArea() {
        compose.setContent {
            ShogiTheme {
                CompositionLocalProvider(LocalScaffoldContentInsets provides WindowInsets(top = 59.dp, bottom = 34.dp)) {
                    ConsentScreen()
                }
            }
        }
        val bounds = compose.onRoot().getUnclippedBoundsInRoot()
        val title = compose.onNodeWithText("はじめに").getUnclippedBoundsInRoot()
        val action = compose.onNodeWithText("規約に同意して始める").getUnclippedBoundsInRoot()
        check(title.top >= bounds.top + 59.dp)
        check(action.bottom <= bounds.bottom - 34.dp)
        capture("consent_safe_area")
    }

    @Test
    fun debugSwitchChangesNextLaunch() {
        val repository = AppDatabase.settingsRepository(org.robolectric.RuntimeEnvironment.getApplication())
        repository.setWalkthroughSeen(true)
        compose.setContent {
            ShogiTheme {
                WalkthroughGate(repository) {
                    DebugScreen({}, "", "", "", { true }, {})
                }
            }
        }
        val label = "ウォークスルー表示済み"
        tap(label)
        compose.onNodeWithText(label).assertIsOff()
        assertEquals(WalkthroughStage.INTRO, repository.walkthroughStage())
        tap(label)
        compose.onNodeWithText(label).assertIsOn()
        assertEquals(WalkthroughStage.COMPLETE, repository.walkthroughStage())
        capture("debug_switch")
    }

    @Test
    @Config(qualifiers = "w320dp-h700dp-xhdpi")
    fun skipOneServiceAndRetrySave() {
        var fail = true
        var result: List<ServiceDeclaration>? = null
        compose.setContent { ShogiTheme { Surface { WalkthroughScreen {
            check(!fail)
            result = it
        } } } }
        tap("スキップ")
        tap("将棋クエスト")
        tap("lishogi")
        tap("棋力を入力する")
        compose.onNode(hasSetTextAction()).performTextInput("0")
        compose.onNodeWithText("次へ").assertIsNotEnabled()
        tap("このサービスはあとで")
        compose.onNode(hasSetTextAction()).performTextInput("1800")
        tap("はじめる")
        compose.onNodeWithText("保存できませんでした。もう一度お試しください。").assertExists()
        compose.runOnIdle { fail = false }
        tap("はじめる")
        compose.runOnIdle {
            assertEquals(listOf(ServiceDeclaration("shogi_quest"), ServiceDeclaration("lishogi", 1800)), result)
        }
    }

    @Test
    fun multipleServices() {
        var result: List<ServiceDeclaration>? = null
        compose.setContent { ShogiTheme { Surface { WalkthroughScreen { result = it } } } }
        repeat(4) { capture("intro$it"); tap("次へ") }
        tap("将棋ウォーズ")
        tap("lishogi")
        capture("services")
        tap("棋力を入力する")
        tap("未入力")
        tap("九段")
        tap("ルール別に入力する")
        compose.onAllNodesWithText("九段")[1].performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        tap("八段")
        capture("rank")
        tap("次へ")
        compose.onNode(hasSetTextAction()).performTextInput("1600")
        tap("戻る")
        compose.onNodeWithText("八段").assertExists()
        tap("次へ")
        tap("はじめる")
        compose.runOnIdle {
            assertEquals(listOf(8, 9, 9), result!!.first().ranks.values.toList())
            assertEquals(ServiceDeclaration("lishogi", 1600), result!!.last())
        }
    }
}
