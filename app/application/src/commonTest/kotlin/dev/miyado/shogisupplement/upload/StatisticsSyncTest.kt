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

    @Test
    fun syncedResultKeepsNewerLocalOpening() {
        fun stats(style: String, classifier: Int, rating: Int) =
            GameStats(side = "sente", rating = rating, black = OpeningStats(style, "", emptyList()), classifier = classifier, method = 1)
        fun merged(local: Int, remote: Int) = mergeStatistics(
            listOf(LocalStats("A", 1, stats("端末", local, 1000), "g1")),
            listOf(StatsChange("A", 4, "g2", stats("同期", remote, 1400))),
        ).single().stats
        assertEquals(stats("端末", 2, 1400), merged(local = 2, remote = 1))
        assertEquals(stats("同期", 2, 1400), merged(local = 2, remote = 2))
        assertEquals(stats("同期", 3, 1400), merged(local = 2, remote = 3))
    }
}
