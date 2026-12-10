package dev.miyado.shogisupplement.ui.common

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StoreReviewPromptPolicyTest {
    @Test
    fun promptsOnThirdUniqueReportClosedSameDayWhenEnoughGamesSaved() {
        val (s1, p1) = StoreReviewPromptPolicy.recordReportClosed(null, gameId = 1L, todayDateKey = "2026-12-10", savedGameCount = 10)
        assertFalse(p1)
        assertEquals(setOf(1L), s1.closedGameIds)

        val (s2, p2) = StoreReviewPromptPolicy.recordReportClosed(s1, gameId = 2L, todayDateKey = "2026-12-10", savedGameCount = 10)
        assertFalse(p2)
        assertEquals(setOf(1L, 2L), s2.closedGameIds)

        val (s3, p3) = StoreReviewPromptPolicy.recordReportClosed(s2, gameId = 3L, todayDateKey = "2026-12-10", savedGameCount = 10)
        assertTrue(p3)
        assertEquals("2026-12-10", s3.lastPromptedDateKey)

        // 同日4局目では再発火しない
        val (_, p4) = StoreReviewPromptPolicy.recordReportClosed(s3, gameId = 4L, todayDateKey = "2026-12-10", savedGameCount = 10)
        assertFalse(p4)
    }

    @Test
    fun doesNotPromptWhenSavedGamesBelowMinimum() {
        var state: StoreReviewPromptState? = null
        var prompted = false
        for (id in 1L..3L) {
            val (next, p) = StoreReviewPromptPolicy.recordReportClosed(state, gameId = id, todayDateKey = "2026-12-10", savedGameCount = 9)
            state = next
            prompted = prompted || p
        }
        assertFalse(prompted)
        assertEquals(null, state?.lastPromptedDateKey)
    }

    @Test
    fun ignoresDuplicateGameIdsOnSameDay() {
        val (s1, _) = StoreReviewPromptPolicy.recordReportClosed(null, gameId = 10L, todayDateKey = "2026-12-10", savedGameCount = 10)
        val (s2, p2) = StoreReviewPromptPolicy.recordReportClosed(s1, gameId = 10L, todayDateKey = "2026-12-10", savedGameCount = 10)
        val (s3, p3) = StoreReviewPromptPolicy.recordReportClosed(s2, gameId = 10L, todayDateKey = "2026-12-10", savedGameCount = 10)
        assertFalse(p2)
        assertFalse(p3)
        assertEquals(setOf(10L), s3.closedGameIds)
    }

    @Test
    fun resetsDailyCountWhenDateChanges() {
        val (s1, _) = StoreReviewPromptPolicy.recordReportClosed(null, gameId = 1L, todayDateKey = "2026-12-10", savedGameCount = 10)
        val (s2, _) = StoreReviewPromptPolicy.recordReportClosed(s1, gameId = 2L, todayDateKey = "2026-12-10", savedGameCount = 10)

        // 翌日になると当日カウントはリセットされる
        val (nextDay1, pNext1) = StoreReviewPromptPolicy.recordReportClosed(s2, gameId = 3L, todayDateKey = "2026-12-11", savedGameCount = 10)
        assertFalse(pNext1)
        assertEquals(setOf(3L), nextDay1.closedGameIds)
        assertEquals("2026-12-11", nextDay1.dateKey)

        val (nextDay2, pNext2) = StoreReviewPromptPolicy.recordReportClosed(nextDay1, gameId = 4L, todayDateKey = "2026-12-11", savedGameCount = 10)
        assertFalse(pNext2)

        val (nextDay3, pNext3) = StoreReviewPromptPolicy.recordReportClosed(nextDay2, gameId = 5L, todayDateKey = "2026-12-11", savedGameCount = 10)
        assertTrue(pNext3)
        assertEquals("2026-12-11", nextDay3.lastPromptedDateKey)
    }

    @Test
    fun enforcesNinetyDayCooldownAfterPrompt() {
        var state: StoreReviewPromptState? = null
        for (id in 1L..3L) {
            val (next, _) = StoreReviewPromptPolicy.recordReportClosed(state, gameId = id, todayDateKey = "2026-01-01", savedGameCount = 10)
            state = next
        }
        assertEquals("2026-01-01", state?.lastPromptedDateKey)

        // 89日後（2026-03-31）はクールダウン中なので3局閉じても発火しない
        var prompted89 = false
        for (id in 11L..13L) {
            val (next, prompted) = StoreReviewPromptPolicy.recordReportClosed(state, gameId = id, todayDateKey = "2026-03-31", savedGameCount = 10)
            state = next
            prompted89 = prompted89 || prompted
        }
        assertFalse(prompted89)

        // 90日後（2026-04-01）はクールダウン解除され、3局目で再発火する
        var prompted90 = false
        for (id in 21L..23L) {
            val (next, prompted) = StoreReviewPromptPolicy.recordReportClosed(state, gameId = id, todayDateKey = "2026-04-01", savedGameCount = 10)
            state = next
            prompted90 = prompted90 || prompted
        }
        assertTrue(prompted90)
        assertEquals("2026-04-01", state?.lastPromptedDateKey)
    }
}
