package dev.miyado.shogisupplement.db

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * SettingsRepository の単体テスト。
 * インメモリSQLiteで user_settings・service_account・service_rank の保存復元を検証する。
 */
class SettingsRepositoryTest {

    @Test
    fun walkthroughPersistsEachServiceOnceAndKeepsEstimate() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        ShogiSupplementDatabase.Schema.create(driver)
        fun reopen() = SqlDelightSettingsRepository(ShogiSupplementDatabase(driver))
        val repo = reopen()
        repo.saveRating(1920)
        assertEquals(WalkthroughStage.INTRO, repo.walkthroughStage())
        repo.completeWalkthrough(listOf(
            ServiceDeclaration("shogi_wars", ranks = mapOf("10min" to -2, "3min" to 1)),
            ServiceDeclaration("kiou"),
            ServiceDeclaration("shogi_quest", 1600),
            ServiceDeclaration("lishogi", 1800),
        ))
        val restored = reopen()
        assertEquals(WalkthroughStage.HOME_GUIDE, restored.walkthroughStage())
        restored.completeWalkthrough(listOf(ServiceDeclaration("lishogi", 100)))
        assertEquals(1920, restored.getRating())
        assertEquals(mapOf("lishogi" to 1800, "shogi_quest" to 1600, "kiou" to null, "shogi_wars" to null), restored.selectedServices())
        assertEquals(4, restored.getRatingDeclarationsAtOrBefore(Long.MAX_VALUE).size)
        assertEquals(-2, restored.getAllServiceRanks()["shogi_wars"]?.get("10min"))
        restored.dismissHomeGuide()
        assertEquals(WalkthroughStage.COMPLETE, reopen().walkthroughStage())
    }

    @Test
    fun skippedWalkthroughDoesNotDeclareDefaultRating() {
        val repo = newRepository()
        repo.completeWalkthrough(emptyList())
        assertFalse(repo.hasUserSavedRatingSettings())
        assertEquals(WalkthroughStage.HOME_GUIDE, repo.walkthroughStage())
    }

    @Test
    fun existingInstallationSkipsIntroAndRetainsDeclaredRating() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        ShogiSupplementDatabase.Schema.create(driver)
        val repo = SqlDelightSettingsRepository(ShogiSupplementDatabase(driver))
        repo.saveRatingSettings("shogi_quest", 1700, null, null)
        driver.execute(null, "DROP TABLE walkthrough", 0)
        driver.execute(null, "DROP TABLE selected_service", 0)
        ShogiSupplementDatabase.Schema.migrate(driver, 30, 31)
        assertEquals(WalkthroughStage.COMPLETE, repo.walkthroughStage())
        assertEquals(1700, repo.selectedServices()["shogi_quest"])
    }

    @Test
    fun wipingLocalDataRestartsWalkthroughAfterReopen() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        ShogiSupplementDatabase.Schema.create(driver)
        val database = ShogiSupplementDatabase(driver)
        val settings = SqlDelightSettingsRepository(database)
        settings.completeWalkthrough(listOf(ServiceDeclaration("lishogi", 1600)))
        settings.dismissHomeGuide()
        SqlDelightGameRepository(database).deleteAllLocalData()
        val reopened = SqlDelightSettingsRepository(ShogiSupplementDatabase(driver))
        assertEquals(WalkthroughStage.INTRO, reopened.walkthroughStage())
        assertTrue(reopened.selectedServices().isEmpty())
        reopened.completeWalkthrough(emptyList())
        assertEquals(WalkthroughStage.HOME_GUIDE, reopened.walkthroughStage())
    }

    @Test
    fun debugTogglePreservesRatingsEvenWhenDeferredOnReplay() {
        val repo = newRepository()
        repo.completeWalkthrough(listOf(ServiceDeclaration("lishogi", 1800)))
        repo.setWalkthroughSeen(false)
        repo.dismissHomeGuide()
        assertEquals(WalkthroughStage.INTRO, repo.walkthroughStage())
        repo.setWalkthroughSeen(true)
        assertEquals(WalkthroughStage.COMPLETE, repo.walkthroughStage())
        repo.setWalkthroughSeen(false)
        repo.completeWalkthrough(listOf(ServiceDeclaration("lishogi")))
        assertEquals(1800, repo.selectedServices()["lishogi"])
    }

    private fun newRepository(): SettingsRepository {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        ShogiSupplementDatabase.Schema.create(driver)
        return SqlDelightSettingsRepository(ShogiSupplementDatabase(driver))
    }

    @Test
    fun `レートはupsertで保存・更新でき未設定なら1750`() {
        val repo = newRepository()
        assertEquals(1750, repo.getRating())

        repo.saveRating(1600)
        assertEquals(1600, repo.getRating())

        repo.saveRating(1900)
        assertEquals(1900, repo.getRating())
    }

    @Test
    fun `consent_accepted_atが保存復元できる`() {
        val repo = newRepository()
        // 初期状態は null
        assertNull(repo.getConsentAcceptedAt())

        // 保存
        val epochSeconds = 1_780_000_000L
        repo.saveConsentAcceptedAt(epochSeconds)
        assertEquals(epochSeconds, repo.getConsentAcceptedAt())

        // 上書き（アカウント再作成など）
        val newEpoch = 1_790_000_000L
        repo.saveConsentAcceptedAt(newEpoch)
        assertEquals(newEpoch, repo.getConsentAcceptedAt())
    }

    @Test
    fun `consentAcceptedAt保存後もratingが保持される`() {
        val repo = newRepository()
        repo.saveRating(1850)
        assertEquals(1850, repo.getRating())

        // consent 保存で rating が消えないことを確認
        repo.saveConsentAcceptedAt(1_780_000_000L)
        assertEquals(1850, repo.getRating())
        assertNotNull(repo.getConsentAcceptedAt())
    }

    @Test
    fun `rating保存後もconsentAcceptedAtが保持される`() {
        val repo = newRepository()
        repo.saveConsentAcceptedAt(1_780_000_000L)
        assertNotNull(repo.getConsentAcceptedAt())

        // rating 上書きで consent が消えないことを確認
        repo.saveRating(1600)
        assertEquals(1600, repo.getRating())
        assertNotNull(repo.getConsentAcceptedAt())
    }

    @Test
    fun `autoUploadのデフォルトはfalse`() {
        val repo = newRepository()
        assertFalse(repo.getAutoUpload())
    }

    @Test
    fun `autoUploadが保存復元できる`() {
        val repo = newRepository()
        repo.saveAutoUpload(true)
        assertTrue(repo.getAutoUpload())

        repo.saveAutoUpload(false)
        assertFalse(repo.getAutoUpload())
    }

    @Test
    fun `棋譜一覧の保存条件は同名更新と削除を含めて復元できる`() {
        val repo = newRepository()
        val first = SavedGameFilter(name = "ウォーズ", source = "wars", periodDays = 7)
        val updated = first.copy(timeControl = "10分", periodDays = 30)
        val second = SavedGameFilter(name = "後手", userSide = "gote", periodDays = null)

        assertEquals(emptyList(), repo.getSavedGameFilters())
        repo.saveGameFilter(first)
        repo.saveGameFilter(second)
        repo.saveGameFilter(updated)
        assertEquals(listOf(updated, second), repo.getSavedGameFilters())
        assertEquals(null, repo.getSavedGameFilters().last().periodDays)

        repo.deleteGameFilter("ウォーズ")
        assertEquals(listOf(second), repo.getSavedGameFilters())
    }

    // ─── service_rank ────────────────────────────────────────────────────────

    @Test
    fun `棋力と無関係な保存では未申告のままになる`() {
        val repo = newRepository()
        assertFalse(repo.hasUserSavedRatingSettings())

        // いずれも user_settings の行を作るが、棋力の申告ではない。
        repo.saveThemeMode("dark")
        repo.saveAppPolicyCache("{}")
        repo.saveLastUserSide("sente")
        repo.saveAccountDeclined(true)

        assertFalse(repo.hasUserSavedRatingSettings(), "行ができただけで申告済みにならないはず")
    }

    @Test
    fun `棋力設定を保存すると申告日時が入る`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        ShogiSupplementDatabase.Schema.create(driver)
        val database = ShogiSupplementDatabase(driver)
        val repo = SqlDelightSettingsRepository(database)

        repo.saveRatingSettings("shogi_wars", null, null, "miyado")

        assertTrue(repo.hasUserSavedRatingSettings())
        val declaredAt = database.shogiSupplementQueries.getRatingDeclaredAt().executeAsOne().rating_declared_at
        assertNotNull(declaredAt)
        assertTrue(declaredAt > 1_700_000_000L, "現在時刻が入るはず")
    }

    @Test
    fun `申告済みの印は他の設定を保存しても消えない`() {
        val repo = newRepository()
        repo.saveRatingSettings("lishogi", 1600, null, "miyado")

        repo.saveThemeMode("dark")

        assertTrue(repo.hasUserSavedRatingSettings())
        assertEquals(1600, repo.getRatingSettings().ratingRaw)
    }

    @Test
    fun `service_rankの保存と取得が正しく動作する`() {
        val repo = newRepository()
        repo.saveServiceRank("shogi_wars", "10min", 30)
        repo.saveServiceRank("shogi_wars", "3min", 28)
        repo.saveServiceRank("kiou", "serious", 27)

        val ranks = repo.getAllServiceRanks()
        assertEquals(30, ranks["shogi_wars"]?.get("10min"))
        assertEquals(28, ranks["shogi_wars"]?.get("3min"))
        assertEquals(27, ranks["kiou"]?.get("serious"))
    }

    @Test
    fun `service_rankのupsertは既存行を上書きする`() {
        val repo = newRepository()
        repo.saveServiceRank("shogi_wars", "10min", 30)
        repo.saveServiceRank("shogi_wars", "10min", 31)

        val ranks = repo.getAllServiceRanks()
        assertEquals(31, ranks["shogi_wars"]?.get("10min"))
    }

    @Test
    fun `service_rankの削除が正しく動作する`() {
        val repo = newRepository()
        repo.saveServiceRank("shogi_wars", "10min", 30)
        repo.saveServiceRank("shogi_wars", "3min", 28)

        repo.deleteServiceRank("shogi_wars", "10min")

        val ranks = repo.getAllServiceRanks()
        assertNull(ranks["shogi_wars"]?.get("10min"))
        assertEquals(28, ranks["shogi_wars"]?.get("3min"))
    }

    // ─── service_account ────────────────────────────────────────────────────────

    @Test
    fun `service_accountの保存と取得が正しく動作する`() {
        val repo = newRepository()
        repo.upsertServiceAccount("lishogi", "miyado")
        repo.upsertServiceAccount("shogi_wars", "miyado_wars")

        val accounts = repo.getAllServiceAccounts()
        assertEquals("miyado", accounts["lishogi"])
        assertEquals("miyado_wars", accounts["shogi_wars"])
    }

    @Test
    fun `service_accountのupsertは既存行を上書きする`() {
        val repo = newRepository()
        repo.upsertServiceAccount("lishogi", "old_name")
        repo.upsertServiceAccount("lishogi", "new_name")

        val accounts = repo.getAllServiceAccounts()
        assertEquals("new_name", accounts["lishogi"])
        assertEquals(1, accounts.size)
    }

    @Test
    fun `service_accountの削除が正しく動作する`() {
        val repo = newRepository()
        repo.upsertServiceAccount("lishogi", "miyado")
        repo.upsertServiceAccount("shogi_wars", "miyado_wars")

        repo.deleteServiceAccount("lishogi")

        val accounts = repo.getAllServiceAccounts()
        assertNull(accounts["lishogi"])
        assertEquals("miyado_wars", accounts["shogi_wars"])
    }

    @Test
    fun `hasAnyServiceAccountは未設定でfalseを返す`() {
        val repo = newRepository()
        assertFalse(repo.hasAnyServiceAccount())
    }

    @Test
    fun `hasAnyServiceAccountは設定済みでtrueを返す`() {
        val repo = newRepository()
        repo.upsertServiceAccount("lishogi", "miyado")
        assertTrue(repo.hasAnyServiceAccount())
    }

    @Test
    fun `getServiceAccountByServiceは設定済みサービスの名前を返す`() {
        val repo = newRepository()
        repo.upsertServiceAccount("lishogi", "miyado")

        assertEquals("miyado", repo.getServiceAccountByService("lishogi"))
        assertNull(repo.getServiceAccountByService("shogi_wars"))
    }

    // ─── theme_mode ──────────────────────────────────────────────────────────

    @Test
    fun `themeModeのデフォルトはsystem`() {
        val repo = newRepository()
        assertEquals("system", repo.getThemeMode())
    }

    @Test
    fun `themeModeが保存復元できる`() {
        val repo = newRepository()
        repo.saveThemeMode("dark")
        assertEquals("dark", repo.getThemeMode())

        repo.saveThemeMode("light")
        assertEquals("light", repo.getThemeMode())

        repo.saveThemeMode("system")
        assertEquals("system", repo.getThemeMode())
    }

    @Test
    fun `themeMode保存後も既存設定が保持される`() {
        val repo = newRepository()
        repo.saveRating(1850)
        repo.saveThemeMode("dark")

        assertEquals(1850, repo.getRating())
        assertEquals("dark", repo.getThemeMode())
    }

    // ─── eval_display ────────────────────────────────────────────────────────

    @Test
    fun `evalDisplayのデフォルトはcp`() {
        val repo = newRepository()
        assertEquals("cp", repo.getEvalDisplay())
    }

    @Test
    fun `evalDisplayが保存復元できる`() {
        val repo = newRepository()
        repo.saveEvalDisplay("wp")
        assertEquals("wp", repo.getEvalDisplay())

        repo.saveEvalDisplay("cp")
        assertEquals("cp", repo.getEvalDisplay())
    }

    @Test
    fun `evalDisplay保存後も他の設定が保持される`() {
        val repo = newRepository()
        repo.saveRating(1750)
        repo.saveThemeMode("dark")
        repo.saveEvalDisplay("wp")

        assertEquals(1750, repo.getRating())
        assertEquals("dark", repo.getThemeMode())
        assertEquals("wp", repo.getEvalDisplay())
    }

    // ─── skip_side_confirm ─────────────────────────────────────────────────

    @Test
    fun `skipSideConfirmのデフォルトはfalse`() {
        val repo = newRepository()
        assertFalse(repo.getSkipSideConfirm())
    }

    @Test
    fun `skipSideConfirmが保存復元できる`() {
        val repo = newRepository()
        repo.saveSkipSideConfirm(true)
        assertTrue(repo.getSkipSideConfirm())

        repo.saveSkipSideConfirm(false)
        assertFalse(repo.getSkipSideConfirm())
    }

    @Test
    fun `skipSideConfirm保存後も他の設定が保持される`() {
        val repo = newRepository()
        repo.saveRating(1750)
        repo.saveEvalDisplay("wp")
        repo.saveSkipSideConfirm(true)

        assertEquals(1750, repo.getRating())
        assertEquals("wp", repo.getEvalDisplay())
        assertTrue(repo.getSkipSideConfirm())
    }

    // ─── board_style ───────────────────────────────────────────────────────

    @Test
    fun `boardStyleのデフォルトはnormal`() {
        val repo = newRepository()
        assertEquals("normal", repo.getBoardStyle())
    }

    @Test
    fun `boardStyleが保存復元できる`() {
        val repo = newRepository()
        repo.saveBoardStyle("simple")
        assertEquals("simple", repo.getBoardStyle())

        repo.saveBoardStyle("normal")
        assertEquals("normal", repo.getBoardStyle())
    }

    @Test
    fun `boardStyle保存後も他の設定が保持される`() {
        val repo = newRepository()
        repo.saveRating(1750)
        repo.saveThemeMode("dark")
        repo.saveBoardStyle("simple")

        assertEquals(1750, repo.getRating())
        assertEquals("dark", repo.getThemeMode())
        assertEquals("simple", repo.getBoardStyle())
    }
}
