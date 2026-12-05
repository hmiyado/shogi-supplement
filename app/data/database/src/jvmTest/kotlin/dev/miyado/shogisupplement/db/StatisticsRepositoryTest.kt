package dev.miyado.shogisupplement.db

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class StatisticsRepositoryTest {
    private fun device(): GameRepository {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        ShogiSupplementDatabase.Schema.create(driver)
        return SqlDelightGameRepository(ShogiSupplementDatabase(driver))
    }

    @Test
    fun independentCursorsLateAdditionsAndTombstones() {
        val phone = device()
        val tablet = device()
        val recent = StatsChange("a", 5, "first", GameStats(side = "sente", analyzed = 900, rating = 1600))
        val historical = recent.copy(hash = "b", revision = 23, payload = recent.payload!!.copy(analyzed = 10))
        val deleted = StatsChange("a", 34, "delete", null)
        phone.commitStatistics("me", null, 5, listOf(recent))
        tablet.commitStatistics("me", null, 5, listOf(recent))
        phone.commitStatistics("me", 5, 34, listOf(historical, deleted))
        tablet.stageStatistics("me", listOf(historical))
        assertEquals(listOf("a"), tablet.statistics("me").map { it.hash })
        tablet.commitStatistics("me", 5, 34, tablet.stagedStatistics("me") + deleted)
        assertTrue(tablet.stagedStatistics("me").isEmpty())
        tablet.rememberStatistic("me", recent)
        assertEquals(listOf("b"), tablet.statistics("me").map { it.hash })
        assertEquals(phone.statistics("me"), tablet.statistics("me"))
        assertFailsWith<IllegalStateException> { tablet.commitStatistics("me", 5, 6, emptyList()) }
        assertTrue(tablet.statistics("other").isEmpty())
        tablet.clearOtherStatistics(null)
        assertEquals(null, tablet.statisticsCursor("me"))
    }

    @Test
    fun localCopyRemovalKeepsSyncedStatisticsAndInvalidatesDerivedRows() {
        val repo = device()
        val id = repo.savePendingGame("a.kif", "a", listOf("7g7f"), emptyMap(),
            kifText = "1 ７六歩(77)", userSide = "sente")
        assertEquals("sente", repo.localStatistics(null).single().stats.side)
        repo.updateUserSide(id, "gote", null, null)
        assertEquals("gote", repo.localStatistics(null).single().stats.side)
        repo.confirmRestoredGame(id, "me", "g", 100)
        val row = StatsChange("a", 1, "g", GameStats(side = "gote", analyzed = 10, rating = 1500))
        repo.commitStatistics("me", null, 1, listOf(row))
        assertEquals(1500, repo.statistics("me").single().stats.rating)
        assertTrue(repo.statistics("other").isEmpty())
        repo.deleteGame(id)
        assertEquals(1500, repo.statistics("me").single().stats.rating)
        assertTrue(repo.localStatistics("me").isEmpty())
    }

    @Test
    fun conflictChoiceRequiresCurrentGenerationAndRevision() {
        val repo = device()
        val id = repo.savePendingGame("a.kif", "a", listOf("7g7f"), emptyMap(),
            kifText = "1 ７六歩(77)", userSide = "sente")
        val generation = requireNotNull(repo.getAnalysisUploadSnapshot(id)?.generation)
        val row = StatsChange("a", 3, "remote", GameStats(side = "sente", analyzed = 10, rating = 1500))
        repo.setStatisticsMode("me", "write")
        repo.confirmStatisticsMode("me")
        assertTrue(repo.statisticsConfirmed("me"))
        assertTrue(!repo.statisticsConfirmed("other"))
        repo.commitStatistics("me", null, 3, listOf(row))
        assertTrue(!repo.chooseStatistics(id, "me", generation, row.copy(revision = 2), true))
        assertTrue(repo.chooseStatistics(id, "me", generation, row, false))
        assertEquals(3L to true, repo.statsBase(id, "me", generation))
        assertTrue(repo.chooseStatistics(id, "me", generation, row, true))
        val selected = requireNotNull(repo.getAnalysisUploadSnapshot(id)?.generation)
        assertTrue(selected != generation)
        assertEquals(3L to false, repo.statsBase(id, "me", selected))
        assertTrue(!repo.chooseStatistics(id, "me", generation, row, false))
    }
}
