package dev.miyado.shogisupplement.ui

import dev.miyado.shogisupplement.drill.DrillMode

import dev.miyado.shogisupplement.navigation.AppDestination
import dev.miyado.shogisupplement.navigation.NavigationEvent
import dev.miyado.shogisupplement.navigation.NavigationMachine
import dev.miyado.shogisupplement.ui.strength.StrengthDetailData
import org.junit.Assert.assertEquals
import org.junit.Test

class MainNavigationTest {
    @Test
    fun settingsChildrenUseSharedTransitions() {
        listOf(MainUiState.Account, MainUiState.Licenses, MainUiState.Debug).forEach { child ->
            assertEquals(child.destination, NavigationMachine.next(
                MainUiState.Settings.destination, NavigationEvent.Open(child.destination)))
            assertEquals(AppDestination.SETTINGS,
                NavigationMachine.next(child.destination, NavigationEvent.Back))
        }
    }

    /** 同期後のデータは、読み込み中に移った先の画面へ反映し、統計以外の画面は変えない。 */
    @Test
    fun refreshedStatisticsApplyToTheCurrentScreen() {
        fun data(deviation: Double) = StrengthDetailData(deviation, 0.0, 0.0, null, emptyList(), emptyList())
        val old = data(50.0)
        val new = data(60.0)
        assertEquals(MainUiState.StrengthDetail(new), MainUiState.StrengthDetail(old).withStrengthDetail(new))
        assertEquals(MainUiState.OpeningRecord(new), MainUiState.OpeningRecord(old).withStrengthDetail(new))
        assertEquals(MainUiState.Settings, MainUiState.Settings.withStrengthDetail(new))
    }

    @Test
    fun homeOpensDrillAndSettings() {
        listOf(MainUiState.Drill(), MainUiState.Drill(DrillMode.MATE), MainUiState.Settings).forEach { target ->
            assertEquals(target.destination, NavigationMachine.next(
                MainUiState.Home(emptyList()).destination, NavigationEvent.Open(target.destination)))
        }
    }
}
