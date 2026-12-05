package dev.miyado.shogisupplement.upload

import dev.miyado.shogisupplement.db.*
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class StatisticsSyncTest {
    @Test
    fun interruptedPageResumesAndLatestReplacementWins() = runTest {
        val old = StatsChange("A", 14, "g", GameStats())
        val deleted = StatsChange("A", 20, "d", null)
        val staged = mutableListOf<StatsChange>()
        assertFailsWith<IllegalStateException> {
            readStatistics(7, { staged.addAll(it) }) {
                if (it == 7L) StatsPage(17, listOf(old)) else error("offline")
            }
        }
        assertEquals(listOf(old), staged)
        val resumed = readStatistics(staged.last().revision) { StatsPage(20, listOf(deleted)) }
        assertEquals(20L, resumed.latest)
        assertEquals(emptyList(), mergeStatistics(emptyList(), staged + resumed.rows))
        assertFailsWith<IllegalStateException> { readStatistics(20) { StatsPage(21, listOf(old)) } }
    }

    @Test
    fun stalePendingAnalysisCannotReplaceDeletionOrNewerGeneration() {
        val original = GameStats(side = "sente", rating = 1000)
        val local = listOf(LocalStats("A", 1, original, "pending", "g1", true))
        val remote = StatsChange("A", 4, "g1", original.copy(rating = 1400, method = 1))
        assertEquals(1000, mergeStatistics(local, listOf(remote)).single().stats.rating)
        assertEquals(1400, mergeStatistics(local, listOf(remote.copy(generation = "g2"))).single().stats.rating)
        assertEquals(emptyList(), mergeStatistics(local, listOf(remote.copy(payload = null))))
    }
}
