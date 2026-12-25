package dev.miyado.shogisupplement.navigation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RootNavigationTest {
    @Test fun everyRootCanAddAndAnalyzeGames() {
        RootTab.entries.forEach { tab ->
            assertEquals(AppDestination.MANUAL_KIFU, NavigationMachine.resolve(tab.destination, NavigationEvent.Open(AppDestination.MANUAL_KIFU)))
            assertEquals(AppDestination.ANALYZING, NavigationMachine.resolve(tab.destination, NavigationEvent.AnalysisStarted))
            assertEquals(AppDestination.ANALYZING, NavigationMachine.resolve(tab.destination, NavigationEvent.Open(AppDestination.ANALYZING)))
        }
    }

    @Test fun backgroundCompletionPreservesTheSelectedTab() {
        val state = RootNavigation().select(RootTab.REPERTOIRE).completed(42, watching = false)
        assertEquals(RootTab.REPERTOIRE, state.selected)
        assertEquals(42L, state.completedGameId)
        assertEquals(null, state.consumeCompletion().completedGameId)
        assertEquals(null, RootNavigation().completed(42, watching = true).completedGameId)
    }
    @Test fun detailsReturnToTheirOriginTab() {
        RootTab.entries.forEach { tab ->
            val navigation = RootNavigation().select(tab)
            assertEquals(tab.destination, navigation.back(AppDestination.REPORT))
            assertEquals(tab.destination, navigation.back(AppDestination.ANALYZING))
            assertEquals(AppDestination.SETTINGS, navigation.back(AppDestination.ACCOUNT))
            assertEquals(AppDestination.HOME, navigation.back(tab.destination))
        }
    }
    @Test fun openingRecordReturnsToStatisticsFromEveryTab() {
        assertEquals(AppDestination.OPENING_RECORD,
            NavigationMachine.resolve(AppDestination.STRENGTH_DETAIL, NavigationEvent.Open(AppDestination.OPENING_RECORD)))
        RootTab.entries.forEach { tab ->
            assertEquals(AppDestination.STRENGTH_DETAIL, RootNavigation().select(tab).back(AppDestination.OPENING_RECORD))
        }
    }
    @Test fun detailAndEditorHideTabs() {
        val navigation = RootNavigation()
        assertTrue(navigation.showsTabs(AppDestination.GAME_LIST))
        assertFalse(navigation.showsTabs(AppDestination.REPORT))
        assertFalse(navigation.showsTabs(AppDestination.REPERTOIRE, editing = true))
    }
}
