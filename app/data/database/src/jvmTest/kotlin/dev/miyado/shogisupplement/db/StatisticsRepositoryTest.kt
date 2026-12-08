package dev.miyado.shogisupplement.db

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.miyado.shogisupplement.classify.ClassificationResult
import dev.miyado.shogisupplement.drill.DrillMode
import dev.miyado.shogisupplement.judge.Judgement
import dev.miyado.shogisupplement.judge.VerdictKind
import dev.miyado.shogisupplement.pipeline.BlunderReport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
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

    @Test
    fun anomalousMovesAcrossBatchBoundaryKeepOtherStatisticsAndAvoidRecomputeLoop() {
        val repo = device()
        val normalMoves = listOf("7g7f", "3c3d", "2g2f", "8c8d")
        repeat(16) { index ->
            repo.saveAnalysis(
                fileName = "normal-$index.kif",
                contentHash = "normal-$index",
                moves = normalMoves,
                headers = emptyMap(),
                reports = emptyList(),
                rating = 1700 + index,
                coefVersion = "v2",
                analyzedAt = 1000L + index,
                kifText = "1 ７六歩(77)",
                userSide = "sente",
            )
        }
        // 16件バッチ境界を跨ぐ17・18局目に、ShogiBoard.pushがIllegalStateExceptionを投げる手順を置く
        repo.saveAnalysis(
            fileName = "empty-origin.kif",
            contentHash = "anomalous-empty-origin",
            moves = listOf("5e5d"),
            headers = emptyMap(),
            reports = emptyList(),
            rating = 1810,
            coefVersion = "v2",
            analyzedAt = 2000L,
            kifText = "1 ５四歩(55)",
            userSide = "sente",
        )
        repo.saveAnalysis(
            fileName = "missing-hand.kif",
            contentHash = "anomalous-missing-hand",
            moves = listOf("P*5e"),
            headers = emptyMap(),
            reports = emptyList(),
            rating = 1820,
            coefVersion = "v2",
            analyzedAt = 2001L,
            kifText = "1 ５五歩打",
            userSide = "gote",
        )

        val firstPass = repo.localStatistics(null).associateBy { it.hash }
        assertEquals(18, firstPass.size)
        val emptyOrigin = requireNotNull(firstPass["anomalous-empty-origin"]).stats
        assertNull(emptyOrigin.black)
        assertNull(emptyOrigin.white)
        assertEquals(1810, emptyOrigin.rating)
        assertEquals("sente", emptyOrigin.side)
        assertEquals(2000L, emptyOrigin.analyzed)
        val missingHand = requireNotNull(firstPass["anomalous-missing-hand"]).stats
        assertNull(missingHand.black)
        assertNull(missingHand.white)
        assertEquals(1820, missingHand.rating)
        assertEquals("gote", missingHand.side)
        assertNotNull(requireNotNull(firstPass["normal-0"]).stats.black)

        val secondPass = repo.localStatistics(null).associateBy { it.hash }
        assertEquals(firstPass, secondPass)
    }

    @Test
    fun corruptLegacyStartposBlunderDoesNotCrashLocalStatisticsOrDrillSelection() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        ShogiSupplementDatabase.Schema.create(driver)
        val db = ShogiSupplementDatabase(driver)
        val gameRepo = SqlDelightGameRepository(db)
        val drillRepo = SqlDelightDrillRepository(db)

        val gameId = gameRepo.saveAnalysis(
            fileName = "legacy.kif",
            contentHash = "legacy-blunder",
            moves = listOf("7g7f", "3c3d"),
            headers = emptyMap(),
            reports = listOf(
                BlunderReport(
                    ply = 1, side = "sente", moveUsi = "7g7f", bestUsi = "2g2f", lossWp = 0.2,
                    classification = ClassificationResult("序盤", 0, 0, false, null),
                    judgement = Judgement(VerdictKind.TARGET, "◎ 最優先", "corrupt", "corrupt", 10.0),
                ),
                BlunderReport(
                    ply = 2, side = "gote", moveUsi = "3c3d", bestUsi = "8c8d", lossWp = 0.15,
                    classification = ClassificationResult("序盤", 0, 0, false, null),
                    judgement = Judgement(VerdictKind.TARGET, "○ 出題対象", "valid", "valid", 5.0),
                ),
            ),
            rating = 1750,
            coefVersion = "v2",
            analyzedAt = 3000L,
            userSide = "sente",
        )
        // 先頭候補（最優先）に旧形式の不正startposを直接書き込み、1.20以前の破損データを再現する
        driver.execute(
            null,
            "UPDATE blunder_report SET sfen_before = 'startpos moves 5e5d' WHERE game_id = $gameId AND ply = 1",
            0,
        )

        val stats = gameRepo.localStatistics(null).single()
        assertEquals(1750, stats.stats.rating)
        assertEquals(2, gameRepo.getBlunderCounts()[gameId])

        val firstCandidate = drillRepo.getFirstDrillCandidate()
        assertNotNull(firstCandidate)
        assertEquals(2L, firstCandidate.ply)

        val nextQuestion = drillRepo.getNextDrillQuestion(DrillMode.NORMAL)
        assertNotNull(nextQuestion.candidate)
        assertEquals(2L, nextQuestion.candidate?.ply)
        assertEquals(1, nextQuestion.totalCandidates)
        assertTrue(drillRepo.hasDrillCandidates(DrillMode.NORMAL))

        val candidates = drillRepo.getDrillCandidatesByGame(gameId)
        assertEquals(listOf(2L), candidates.map { it.ply })
        assertEquals(2, gameRepo.getReports(gameId).size)

        // 正常候補も破損させた場合はクラッシュせず候補なしを返す
        driver.execute(
            null,
            "UPDATE blunder_report SET sfen_before = 'startpos moves P*5e' WHERE game_id = $gameId AND ply = 2",
            0,
        )
        assertNull(drillRepo.getFirstDrillCandidate())
        assertTrue(!drillRepo.hasDrillCandidates(DrillMode.NORMAL))
        val emptyQuestion = drillRepo.getNextDrillQuestion(DrillMode.NORMAL)
        assertNull(emptyQuestion.candidate)
        assertEquals(0, emptyQuestion.totalCandidates)
        driver.close()
    }

    @Test
    fun upgradeFrom120SchemaWithAnomalousMovesAndCorruptLegacyStartposSucceeds() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        ShogiSupplementDatabase.Schema.create(driver)
        // 1.21（28.sqm / 29.sqm）で追加されたテーブル・トリガーを落として1.20（v28）相当を作る
        for (sql in listOf(
            "DROP TRIGGER IF EXISTS stats_capture_generation",
            "DROP TRIGGER IF EXISTS stats_game_insert",
            "DROP TRIGGER IF EXISTS stats_game_update",
            "DROP TRIGGER IF EXISTS stats_game_delete",
            "DROP TRIGGER IF EXISTS stats_position_eval_insert",
            "DROP TRIGGER IF EXISTS stats_position_eval_update",
            "DROP TRIGGER IF EXISTS stats_position_eval_delete",
            "DROP TRIGGER IF EXISTS stats_blunder_report_insert",
            "DROP TRIGGER IF EXISTS stats_blunder_report_update",
            "DROP TRIGGER IF EXISTS stats_blunder_report_delete",
            "DROP TABLE IF EXISTS stats_write_base",
            "DROP TABLE IF EXISTS stats_mode",
            "DROP TABLE IF EXISTS stats_staging",
            "DROP TABLE IF EXISTS local_game_stats",
            "DROP TABLE IF EXISTS synced_game_stats",
            "DROP TABLE IF EXISTS stats_cursor",
        )) {
            driver.execute(null, sql, 0)
        }
        val db = ShogiSupplementDatabase(driver)
        val gameRepo = SqlDelightGameRepository(db)
        val drillRepo = SqlDelightDrillRepository(db)
        val id = gameRepo.saveAnalysis(
            fileName = "v120.kif",
            contentHash = "v120-anomalous",
            moves = listOf("5e5d"),
            headers = emptyMap(),
            reports = listOf(
                BlunderReport(
                    ply = 1, side = "sente", moveUsi = "5e5d", bestUsi = "7g7f", lossWp = 0.2,
                    classification = ClassificationResult("序盤", 0, 0, false, null),
                    judgement = Judgement(VerdictKind.TARGET, "◎ 最優先", "legacy", "legacy", 10.0),
                ),
            ),
            rating = 1720,
            coefVersion = "v2",
            analyzedAt = 4000L,
            userSide = "sente",
        )
        driver.execute(
            null,
            "UPDATE blunder_report SET sfen_before = 'startpos moves 5e5d' WHERE game_id = $id",
            0,
        )

        ShogiSupplementDatabase.Schema.migrate(driver, 28, ShogiSupplementDatabase.Schema.version)

        val stats = gameRepo.localStatistics(null).single().stats
        assertEquals(1720, stats.rating)
        assertNull(stats.black)
        assertNull(drillRepo.getFirstDrillCandidate())
        driver.close()
    }
}
