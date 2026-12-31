package dev.miyado.shogisupplement.db

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.miyado.shogisupplement.classify.ClassificationResult
import dev.miyado.shogisupplement.judge.Judgement
import dev.miyado.shogisupplement.judge.VerdictKind
import dev.miyado.shogisupplement.pipeline.BlunderReport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** version 1の実スキーマから最新までの移行と公開APIの往復を検証する。 */
class SchemaMigrationTest {

    private fun createV1Schema(driver: JdbcSqliteDriver) {
        driver.execute(
            null,
            """
            CREATE TABLE game (
                id INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT,
                file_name TEXT NOT NULL,
                content_hash TEXT NOT NULL,
                move_count INTEGER NOT NULL,
                sente_name TEXT,
                gote_name TEXT,
                analyzed_at INTEGER NOT NULL,
                rating INTEGER NOT NULL,
                rating_sample_moves INTEGER,
                coef_version TEXT NOT NULL,
                kif_text TEXT,
                uploaded_at INTEGER,
                moves_usi TEXT,
                user_side TEXT,
                rating_service TEXT,
                rating_raw INTEGER,
                rating_rule TEXT,
                source_place TEXT,
                game_winner TEXT,
                end_reason TEXT
            )
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            """
            CREATE TABLE user_settings (
                id INTEGER NOT NULL PRIMARY KEY,
                rating INTEGER NOT NULL DEFAULT 1750,
                consent_accepted_at INTEGER,
                auto_upload INTEGER NOT NULL DEFAULT 0,
                rating_service TEXT NOT NULL DEFAULT 'lishogi',
                rating_raw INTEGER NOT NULL DEFAULT 1750,
                last_user_side TEXT,
                service_account_name TEXT,
                rating_rule TEXT,
                theme_mode TEXT NOT NULL DEFAULT 'system',
                eval_display TEXT NOT NULL DEFAULT 'cp',
                skip_side_confirm INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            """
            INSERT INTO game (
                file_name, content_hash, move_count, analyzed_at, rating, coef_version
            ) VALUES ('existing.kif', 'existing-hash', 2, 1, 1750, 'hao_v1')
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            """
            CREATE TABLE blunder_report (
                id INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT,
                game_id INTEGER NOT NULL REFERENCES game(id),
                ply INTEGER NOT NULL,
                side TEXT NOT NULL,
                move_usi TEXT NOT NULL,
                best_usi TEXT,
                loss_wp REAL NOT NULL,
                sfen_before TEXT NOT NULL,
                category TEXT NOT NULL,
                diff_material INTEGER NOT NULL,
                punish_checks INTEGER NOT NULL,
                took_moved_piece INTEGER NOT NULL,
                missed_mate_in INTEGER,
                verdict TEXT NOT NULL,
                note TEXT NOT NULL,
                problem_type TEXT NOT NULL,
                priority REAL NOT NULL,
                best_pv TEXT,
                punish_pv TEXT,
                cp_before INTEGER,
                cp_after INTEGER,
                second_usi TEXT,
                second_cp INTEGER
            )
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            """
            CREATE TABLE position_eval (
                game_id INTEGER NOT NULL REFERENCES game(id),
                ply INTEGER NOT NULL,
                score_cp INTEGER,
                mate_in INTEGER,
                best_usi TEXT,
                second_score_cp INTEGER,
                second_mate_in INTEGER,
                PRIMARY KEY(game_id, ply)
            )
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            """
            CREATE TABLE drill_attempt (
                id INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT,
                blunder_report_id INTEGER NOT NULL REFERENCES blunder_report(id),
                user_move_usi TEXT NOT NULL,
                is_correct INTEGER NOT NULL,
                loss_wp REAL,
                attempted_at INTEGER NOT NULL
            )
            """.trimIndent(),
            0,
        )
        // AndroidSqliteDriver/NativeSqliteDriverはPRAGMA user_versionでスキーマ版数を
        // 管理し、これが実際のschema.versionより小さければmigrateを呼ぶ。ここでは
        // その状態（version=1のDBが既に存在する）を手動で再現する。
        driver.execute(null, "PRAGMA user_version = 1", 0)
    }

    private fun sampleReport() = BlunderReport(
        ply = 2,
        side = "gote",
        moveUsi = "3c3d",
        bestUsi = "8c8d",
        lossWp = 0.2,
        classification = ClassificationResult(
            category = "駒損（タクティクス）",
            diffMaterial = -5,
            punishChecks = 0,
            tookMovedPiece = false,
            missedMateIn = null,
        ),
        judgement = Judgement(
            kind = VerdictKind.TARGET,
            verdict = "○ 出題対象",
            note = "テスト用note",
            problem = "テスト用problem",
            priority = 1.0,
        ),
        secondUsi = "6i7h",
        secondCp = 100,
    )

    @Test
    fun `v1スキーマのDBにSchema_migrateを適用するとINSERT_SELECTが成功する`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        createV1Schema(driver)
        createRankTables(driver)

        ShogiSupplementDatabase.Schema.migrate(
            driver,
            oldVersion = 1,
            newVersion = ShogiSupplementDatabase.Schema.version,
        )

        val repo = SqlDelightGameRepository(ShogiSupplementDatabase(driver))
        val migratedGame = repo.getGameById(1)!!
        assertEquals(GameAnalysisStatus.COMPLETED, migratedGame.analysisStatus)
        assertNull(migratedGame.engineMetaJson)
        val gameId = repo.saveAnalysis(
            fileName = "legacy.kif",
            contentHash = "legacy-hash",
            moves = listOf("7g7f", "3c3d"),
            headers = emptyMap(),
            reports = listOf(sampleReport()),
            rating = 1750,
            coefVersion = "hao_v1",
        )

        val restoredReports = repo.getReports(gameId)
        assertEquals(1, restoredReports.size)
        assertEquals("6i7h", restoredReports[0].secondUsi)

        repo.savePositionEvals(
            gameId,
            listOf(
                PositionEvalRow(ply = 0, scoreCp = 50, mateIn = null, bestUsi = "7g7f", secondUsi = "2g2f"),
            ),
        )
        val restoredEvals = repo.getPositionEvals(gameId)
        assertEquals(1, restoredEvals.size)
        assertEquals("2g2f", restoredEvals[0].secondUsi)
    }

    /** 9.sqm確定直後（バージョン10）相当の user_settings テーブル（11.sqmの移行先）。 */
    private fun createV10UserSettingsTable(driver: JdbcSqliteDriver) {
        driver.execute(
            null,
            """
            CREATE TABLE user_settings (
                id INTEGER NOT NULL PRIMARY KEY,
                rating INTEGER NOT NULL DEFAULT 1750,
                consent_accepted_at INTEGER,
                auto_upload INTEGER NOT NULL DEFAULT 0,
                rating_service TEXT NOT NULL DEFAULT 'lishogi',
                rating_raw INTEGER NOT NULL DEFAULT 1750,
                last_user_side TEXT,
                service_account_name TEXT,
                rating_rule TEXT,
                theme_mode TEXT NOT NULL DEFAULT 'system',
                eval_display TEXT NOT NULL DEFAULT 'cp',
                skip_side_confirm INTEGER NOT NULL DEFAULT 0,
                app_policy_cache TEXT,
                account_declined INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
            0,
        )
    }

    /** 段級位・アカウント名のテーブル（初回公開から形が変わっていない）。 */
    private fun createRankTables(driver: JdbcSqliteDriver) {
        driver.execute(
            null,
            """
            CREATE TABLE service_rank (
                service TEXT NOT NULL,
                rule TEXT NOT NULL,
                rank_raw INTEGER NOT NULL,
                PRIMARY KEY(service, rule)
            )
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            """
            CREATE TABLE service_account (
                service TEXT NOT NULL PRIMARY KEY,
                account_name TEXT NOT NULL
            )
            """.trimIndent(),
            0,
        )
    }

    /** 9.sqm確定直後（バージョン10）相当の game テーブル。 */
    private fun createV10GameTable(driver: JdbcSqliteDriver) {
        driver.execute(
            null,
            """
            CREATE TABLE game (
                id INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT,
                file_name TEXT NOT NULL,
                content_hash TEXT NOT NULL,
                move_count INTEGER NOT NULL,
                sente_name TEXT,
                gote_name TEXT,
                analyzed_at INTEGER NOT NULL,
                rating INTEGER NOT NULL,
                rating_sample_moves INTEGER,
                coef_version TEXT NOT NULL,
                kif_text TEXT,
                uploaded_at INTEGER,
                moves_usi TEXT,
                user_side TEXT,
                rating_service TEXT,
                rating_raw INTEGER,
                rating_rule TEXT,
                source_place TEXT,
                game_winner TEXT,
                end_reason TEXT,
                analysis_status TEXT NOT NULL DEFAULT 'completed',
                opening_style TEXT,
                opening_castle TEXT,
                opening_tags TEXT,
                sente_rating INTEGER,
                gote_rating INTEGER,
                time_control_kind TEXT,
                time_control_base_minutes INTEGER,
                time_control_increment_seconds INTEGER
            )
            """.trimIndent(),
            0,
        )
    }

    @Test
    fun `9sqm確定直後(v10)のtime_control列は10sqmの移行で新2列へ復元される`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        createV10GameTable(driver)
        createV10UserSettingsTable(driver)
        createRankTables(driver)
        driver.execute(
            null,
            """
            INSERT INTO game (
                file_name, content_hash, move_count, analyzed_at, rating, coef_version, source_place,
                time_control_kind, time_control_base_minutes, time_control_increment_seconds
            ) VALUES
            ('lishogi_fischer.kif', 'hash-lishogi-fischer', 1, 1, 1750, 'hao_v1', 'lishogi', 'fischer', 5, 30),
            ('kiou_fischer_5_5.kif', 'hash-kiou-fischer-5-5', 1, 1, 1750, 'hao_v1', 'kiou', 'fischer', 5, 5),
            ('kiou_fischer_10_30.kif', 'hash-kiou-fischer-10-30', 1, 1, 1750, 'hao_v1', 'kiou', 'fischer', 10, 30),
            ('sudden_death.kif', 'hash-sudden-death', 1, 1, 1750, 'hao_v1', NULL, 'sudden_death', 3, NULL),
            ('byoyomi.kif', 'hash-byoyomi', 1, 1, 1750, 'hao_v1', NULL, 'byoyomi', 0, 10),
            ('unset.kif', 'hash-unset', 1, 1, 1750, 'hao_v1', NULL, NULL, NULL, NULL)
            """.trimIndent(),
            0,
        )
        driver.execute(null, "PRAGMA user_version = 10", 0)

        ShogiSupplementDatabase.Schema.migrate(
            driver,
            oldVersion = 10,
            newVersion = 27,
        )

        val repo = SqlDelightGameRepository(ShogiSupplementDatabase(driver))
        val lishogiFischer = repo.getByHash("hash-lishogi-fischer")!!.let { repo.getGameById(it)!! }
        assertEquals("5分+30秒", lishogiFischer.timeControlRaw)

        // 棋桜の(5分,5秒)だけ実サンプルが「追加」付きで出力するため、その表記で復元される。
        val kiouFischer55 = repo.getByHash("hash-kiou-fischer-5-5")!!.let { repo.getGameById(it)!! }
        assertEquals("5分+5秒追加", kiouFischer55.timeControlRaw)

        // 他の組み合わせ（カジュアル/真剣勝負のような曖昧ケース）まで「追加」を付けない。
        val kiouFischer1030 = repo.getByHash("hash-kiou-fischer-10-30")!!.let { repo.getGameById(it)!! }
        assertEquals("10分+30秒", kiouFischer1030.timeControlRaw)

        val suddenDeath = repo.getByHash("hash-sudden-death")!!.let { repo.getGameById(it)!! }
        assertEquals("3分切れ負け", suddenDeath.timeControlRaw)

        val byoyomi = repo.getByHash("hash-byoyomi")!!.let { repo.getGameById(it)!! }
        assertEquals("0分", byoyomi.timeControlRaw)
        assertEquals("10秒", byoyomi.timeControlByoyomiRaw)

        val unset = repo.getByHash("hash-unset")!!.let { repo.getGameById(it)!! }
        assertEquals(null, unset.timeControlRaw)
    }

    @Test
    fun `11sqmの移行は段級位だけを申告した端末を日時不明の申告済みにする`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        createV10GameTable(driver)
        driver.execute(null, "ALTER TABLE game ADD COLUMN time_control_raw TEXT", 0)
        driver.execute(null, "ALTER TABLE game ADD COLUMN time_control_byoyomi_raw TEXT", 0)
        createV10UserSettingsTable(driver)
        createRankTables(driver)
        // 選択中サービスが既定（lishogi/1750）のまま、段級位だけ入れた端末。
        driver.execute(null, "INSERT INTO user_settings (id, rating) VALUES (1, 1750)", 0)
        driver.execute(null, "INSERT INTO service_rank VALUES ('shogi_wars', '10min', 1)", 0)
        driver.execute(null, "PRAGMA user_version = 11", 0)

        ShogiSupplementDatabase.Schema.migrate(
            driver,
            oldVersion = 11,
            newVersion = 27,
        )

        val database = ShogiSupplementDatabase(driver)
        assertEquals(true, SqlDelightSettingsRepository(database).hasUserSavedRatingSettings())
        // 申告があったことは分かるが、いつ申告したかは復元できない。
        assertEquals(0L, database.shogiSupplementQueries.getRatingDeclaredAt().executeAsOne().rating_declared_at)
    }

    @Test
    fun `11sqmの移行は何も申告していない端末を未申告のままにする`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        createV10GameTable(driver)
        driver.execute(null, "ALTER TABLE game ADD COLUMN time_control_raw TEXT", 0)
        driver.execute(null, "ALTER TABLE game ADD COLUMN time_control_byoyomi_raw TEXT", 0)
        createV10UserSettingsTable(driver)
        createRankTables(driver)
        // テーマ保存などで行だけができた端末。
        driver.execute(null, "INSERT INTO user_settings (id, rating) VALUES (1, 1750)", 0)
        driver.execute(null, "PRAGMA user_version = 11", 0)

        ShogiSupplementDatabase.Schema.migrate(
            driver,
            oldVersion = 11,
            newVersion = 27,
        )

        val repo = SqlDelightSettingsRepository(ShogiSupplementDatabase(driver))
        assertEquals(false, repo.hasUserSavedRatingSettings())
    }

    private fun databaseWithGameAt(version: Long): JdbcSqliteDriver {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        createV1Schema(driver)
        createRankTables(driver)
        ShogiSupplementDatabase.Schema.migrate(driver, 1, version)
        driver.execute(null, "UPDATE game SET user_side = 'sente'", 0)
        driver.execute(null, "INSERT OR IGNORE INTO user_settings (id) VALUES (1)", 0)
        driver.execute(null, "UPDATE user_settings SET consent_accepted_at = 1234 WHERE id = 1", 0)
        return driver
    }

    private fun assertUpgradeKeepsDataAndLeavesAnalyticsOff(oldVersion: Long): ShogiSupplementDatabase {
        val driver = databaseWithGameAt(oldVersion)
        val before = SqlDelightGameRepository(ShogiSupplementDatabase(driver)).getGameById(1)!!

        ShogiSupplementDatabase.Schema.migrate(driver, oldVersion, ShogiSupplementDatabase.Schema.version)

        val database = ShogiSupplementDatabase(driver)
        assertEquals(before, SqlDelightGameRepository(database).getGameById(1))
        assertEquals(1234L, SqlDelightSettingsRepository(database).getConsentAcceptedAt())
        val analytics = SqlDelightAnalyticsStorage(database)
        assertEquals(false, analytics.isEnabled())
        assertNull(analytics.getChoiceSource())
        assertNull(analytics.getDistinctId())
        assertEquals(emptyList(), analytics.peekBatch(10))
        analytics.setEnabled(true)
        analytics.enqueue("uuid-app_opened", "app_opened", analytics.getOrCreateDistinctId { "id" }, "{}", "2026-01-01T00:00:00Z")
        assertEquals(1, analytics.peekBatch(10).size)
        return database
    }

    @Test
    fun `v33からの更新は棋譜と同意を保持し戦型の付け直しを積み計測を既定オフで追加する`() {
        val database = assertUpgradeKeepsDataAndLeavesAnalyticsOff(33)
        assertEquals(listOf(1L), database.gameListQueries.staleOpenings().executeAsList().map { it.id })
    }

    @Test
    fun `v34からの更新は棋譜と同意を保持し計測を既定オフで追加する`() {
        assertUpgradeKeepsDataAndLeavesAnalyticsOff(34)
    }
}
