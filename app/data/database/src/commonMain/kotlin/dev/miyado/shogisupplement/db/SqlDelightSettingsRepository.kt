package dev.miyado.shogisupplement.db

import dev.miyado.shogisupplement.util.currentEpochSeconds
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** user_settings・サービスアカウント・段級（service_rank）のDB永続化リポジトリ（[SettingsRepository]のSQLDelight実装）。 */
class SqlDelightSettingsRepository(private val database: ShogiSupplementDatabase) : SettingsRepository {

    override fun walkthroughStage() = when (database.shogiSupplementQueries.walkthroughState().executeAsOneOrNull()) {
        null -> WalkthroughStage.INTRO
        1L -> WalkthroughStage.HOME_GUIDE
        else -> WalkthroughStage.COMPLETE
    }

    override fun selectedServices() = database.shogiSupplementQueries.selectedServices()
        .executeAsList().associate { it.service to it.rating?.toInt() }

    override fun completeWalkthrough(services: List<ServiceDeclaration>) {
        database.transaction {
            if (walkthroughStage() != WalkthroughStage.INTRO) return@transaction
            val existing = selectedServices()
            for (entry in services.asReversed()) {
                if (entry.rating == null && entry.ranks.isEmpty() && entry.service in existing) continue
                database.shogiSupplementQueries.selectService(entry.service, entry.rating?.toLong())
                if (entry.rating != null || entry.ranks.isNotEmpty()) {
                    saveRatingSettingsBundle(
                        entry.service, entry.rating, null, getAllServiceAccounts(),
                        mapOf(entry.service to entry.ranks),
                    )
                }
            }
            database.shogiSupplementQueries.setWalkthroughState(1)
        }
    }

    override fun setWalkthroughSeen(seen: Boolean) {
        if (seen) database.shogiSupplementQueries.setWalkthroughState(0)
        else database.shogiSupplementQueries.resetWalkthrough()
    }

    override fun dismissHomeGuide() {
        if (walkthroughStage() == WalkthroughStage.HOME_GUIDE) setWalkthroughSeen(true)
    }

    /** ユーザーレートを保存する（upsert）。 */
    override fun saveRating(rating: Int) {
        database.transaction {
            database.shogiSupplementQueries.insertOrIgnoreDefaultSettings()
            database.shogiSupplementQueries.updateRating(rating.toLong())
        }
    }

    /** ユーザーレート・サービス・raw値を保存する（upsert）。 */
    override fun saveRatingFull(rating: Int, service: String, ratingRaw: Int) {
        database.transaction {
            database.shogiSupplementQueries.insertOrIgnoreDefaultSettings()
            database.shogiSupplementQueries.updateRatingFull(rating.toLong(), service, ratingRaw.toLong())
        }
    }

    /** いずれもnullは未申告。推定値のratingはここでは更新しない。 */
    override fun saveRatingSettings(
        service: String?,
        ratingRaw: Int?,
        ratingRule: String?,
        serviceAccountName: String?,
    ) {
        database.transaction {
            database.shogiSupplementQueries.insertOrIgnoreDefaultSettings()
            if (service == "lishogi" || service == "shogi_quest") {
                database.shogiSupplementQueries.selectService(service, ratingRaw?.takeIf { it > 0 }?.toLong())
            }
            val declaredAt = currentEpochSeconds()
            database.shogiSupplementQueries.updateRatingSettings(
                // rating カラムは推定値保存用なのでここでは変更しない（既存値を維持するため現在値で上書き）
                database.shogiSupplementQueries.getRating().executeAsOneOrNull() ?: 1750L,
                service ?: "lishogi",
                ratingRaw?.toLong() ?: 0L,
                ratingRule,
                serviceAccountName,
                declaredAt,
            )
            // ルール別段級位はsaveRatingSettingsBundleが各ルールの値を追記する。
            // ここでは単一値で表せる申告だけを記録し、未申告の解除は履歴に残さない。
            if (service != null && ratingRaw != null) {
                database.shogiSupplementQueries.insertRatingDeclarationHistory(
                    rating_service = service,
                    rating_raw = ratingRaw.toLong(),
                    rating_rule = ratingRule,
                    declared_at = declaredAt,
                )
            }
        }
    }

    /**
     * レート・サービス・raw値・ルール・アカウント名をまとめて返す。
     * 未設定なら RatingSettings(1750, "lishogi", 1750, null, null)。
     */
    override fun getRatingSettings(): RatingSettings {
        val row = database.shogiSupplementQueries.getRatingSettings().executeAsOneOrNull()
        return if (row != null) {
            RatingSettings(
                rating = row.rating.toInt(),
                service = row.rating_service,
                ratingRaw = row.rating_raw.toInt(),
                ratingRule = row.rating_rule,
                serviceAccountName = row.service_account_name,
            )
        } else {
            RatingSettings(1750, "lishogi", 1750, null, null)
        }
    }

    /**
     * ユーザーが棋力設定を一度でも保存したかどうか（デフォルト値と区別するため）。
     * Why not 行の存在を見る: 棋力と無関係な保存（テーマ・ポリシーキャッシュなど）でも
     * insertOrIgnoreDefaultSettingsが同じ行を作るため、常に真になってしまう。
     */
    override fun hasUserSavedRatingSettings(): Boolean =
        database.shogiSupplementQueries.getRatingDeclaredAt().executeAsOneOrNull()?.rating_declared_at != null

    override fun getRatingDeclaredAt(): Long? =
        database.shogiSupplementQueries.getRatingDeclaredAt().executeAsOneOrNull()?.rating_declared_at

    override fun getRatingDeclarationsAtOrBefore(epochSeconds: Long): List<RatingDeclaration> =
        database.shogiSupplementQueries.getRatingDeclarationsAtOrBefore(epochSeconds)
            .executeAsList()
            .map {
                RatingDeclaration(
                    service = it.rating_service,
                    ratingRaw = it.rating_raw?.toInt(),
                    ratingRule = it.rating_rule,
                    declaredAt = it.declared_at,
                )
            }

    override fun saveRatingDeclarationHistory(
        service: String?,
        ratingRaw: Int?,
        ratingRule: String?,
        declaredAt: Long,
    ) {
        database.shogiSupplementQueries.insertRatingDeclarationHistory(
            rating_service = service,
            rating_raw = ratingRaw?.toLong(),
            rating_rule = ratingRule,
            declared_at = declaredAt,
        )
    }

    /** 保存されたレートを返す。未設定なら 1750。 */
    override fun getRating(): Int {
        return database.shogiSupplementQueries
            .getRating()
            .executeAsOneOrNull()
            ?.toInt() ?: 1750
    }

    /**
     * 保存されたレート・サービス・raw値を返す。
     * 未設定なら (1750, "lishogi", 1750)。
     */
    override fun getRatingFull(): Triple<Int, String, Int> {
        val row = database.shogiSupplementQueries
            .getRatingFull()
            .executeAsOneOrNull()
        return if (row != null) {
            Triple(row.rating.toInt(), row.rating_service, row.rating_raw.toInt())
        } else {
            Triple(1750, "lishogi", 1750)
        }
    }

    /** サービスアカウント名を返す（未設定なら null）。旧テーブル（user_settings）から取得。 */
    override fun getServiceAccountName(): String? {
        return database.shogiSupplementQueries
            .getServiceAccountName()
            .executeAsOneOrNull()
            ?.service_account_name
    }

    // ─── service_account（v8: サービスごとのアカウント名）─────────────────────

    /**
     * サービスのアカウント名を保存する（upsert）。
     * 先後の自動推定に使用。全サービスのいずれかと一致すればそのサービスの側を推定する。
     */
    override fun upsertServiceAccount(service: String, accountName: String) {
        database.shogiSupplementQueries.upsertServiceAccount(service, accountName)
    }

    /** 全サービスのアカウント名を返す。service → account_name のマップ。 */
    override fun getAllServiceAccounts(): Map<String, String> {
        return database.shogiSupplementQueries
            .getAllServiceAccounts()
            .executeAsList()
            .associate { it.service to it.account_name }
    }

    /** 指定サービスのアカウント名を返す（未設定なら null）。 */
    override fun getServiceAccountByService(service: String): String? {
        return database.shogiSupplementQueries
            .getServiceAccountByService(service)
            .executeAsOneOrNull()
    }

    /** 指定サービスのアカウント名を削除する。 */
    override fun deleteServiceAccount(service: String) {
        database.shogiSupplementQueries.deleteServiceAccountByService(service)
    }

    /** いずれかのサービスにアカウント名が設定されているかどうか。 */
    override fun hasAnyServiceAccount(): Boolean {
        return database.shogiSupplementQueries
            .getAllServiceAccounts()
            .executeAsList()
            .isNotEmpty()
    }

    /** 最後に選んだ user_side を保存する。 */
    override fun saveLastUserSide(userSide: String?) {
        database.transaction {
            database.shogiSupplementQueries.insertOrIgnoreDefaultSettings()
            database.shogiSupplementQueries.updateLastUserSide(userSide)
        }
    }

    /** 最後に選んだ user_side を返す。未設定なら null。 */
    override fun getLastUserSide(): String? {
        return database.shogiSupplementQueries
            .getLastUserSide()
            .executeAsOneOrNull()
            ?.last_user_side
    }

    /**
     * 利用規約・プライバシーポリシーへの同意日時を記録する（Unix epoch 秒）。
     * アカウント作成成功時に呼び出す。
     */
    override fun saveConsentAcceptedAt(epochSeconds: Long) {
        database.transaction {
            database.shogiSupplementQueries.insertOrIgnoreDefaultSettings()
            database.shogiSupplementQueries.updateConsentAcceptedAt(epochSeconds)
        }
    }

    /**
     * 同意日時を返す（Unix epoch 秒）。
     * 未記録なら null。
     */
    override fun getConsentAcceptedAt(): Long? {
        return database.shogiSupplementQueries
            .getConsentAcceptedAt()
            .executeAsOneOrNull()
            ?.consent_accepted_at
    }

    /**
     * 解析後自動アップロード設定を保存する。
     */
    override fun saveAccountDeclined(declined: Boolean) {
        database.transaction {
            database.shogiSupplementQueries.insertOrIgnoreDefaultSettings()
            database.shogiSupplementQueries.updateAccountDeclined(if (declined) 1L else 0L)
        }
    }

    override fun isAccountDeclined(): Boolean =
        (database.shogiSupplementQueries.getAccountDeclined().executeAsOneOrNull() ?: 0L) != 0L

    override fun saveAutoUpload(enabled: Boolean) {
        database.transaction {
            database.shogiSupplementQueries.insertOrIgnoreDefaultSettings()
            database.shogiSupplementQueries.updateAutoUpload(if (enabled) 1L else 0L)
        }
    }

    /**
     * 解析後自動アップロード設定を返す。未設定なら false（デフォルト OFF）。
     */
    override fun getAutoUpload(): Boolean {
        return (database.shogiSupplementQueries
            .getAutoUpload()
            .executeAsOneOrNull() ?: 0L) != 0L
    }

    /**
     * テーマモードを保存する（'system' / 'light' / 'dark'）。
     */
    override fun saveThemeMode(themeMode: String) {
        database.transaction {
            database.shogiSupplementQueries.insertOrIgnoreDefaultSettings()
            database.shogiSupplementQueries.updateThemeMode(themeMode)
        }
    }

    /**
     * テーマモードを返す。未設定なら 'system'。
     */
    override fun getThemeMode(): String {
        return database.shogiSupplementQueries
            .getThemeMode()
            .executeAsOneOrNull() ?: "system"
    }

    /**
     * 盤と駒の表示スタイルを保存する（'normal' / 'simple'）。
     */
    override fun saveBoardStyle(style: String) {
        database.shogiSupplementQueries.upsertBoardStyle(style)
    }

    /**
     * 盤と駒の表示スタイルを返す。未設定なら 'normal'。
     */
    override fun getBoardStyle(): String {
        return database.shogiSupplementQueries
            .getBoardStyle()
            .executeAsOneOrNull() ?: "normal"
    }

    // ─── 棋譜一覧の保存条件 ────────────────────────────────────────────────────

    override fun getSavedGameFilters(): List<SavedGameFilter> {
        val json = database.shogiSupplementQueries
            .getSavedGameFilters()
            .executeAsOneOrNull()
            ?.saved_game_filters
            ?: return emptyList()
        return runCatching { savedFilterJson.decodeFromString<List<SavedGameFilter>>(json) }
            .getOrDefault(emptyList())
    }

    override fun saveGameFilter(filter: SavedGameFilter) {
        database.transaction {
            database.shogiSupplementQueries.insertOrIgnoreDefaultSettings()
            val filters = getSavedGameFilters().toMutableList()
            val existingIndex = filters.indexOfFirst { it.name == filter.name }
            if (existingIndex >= 0) filters[existingIndex] = filter else filters += filter
            database.shogiSupplementQueries.updateSavedGameFilters(savedFilterJson.encodeToString(filters))
        }
    }

    override fun deleteGameFilter(name: String) {
        database.transaction {
            database.shogiSupplementQueries.insertOrIgnoreDefaultSettings()
            val filters = getSavedGameFilters().filterNot { it.name == name }
            database.shogiSupplementQueries.updateSavedGameFilters(savedFilterJson.encodeToString(filters))
        }
    }

    // ─── ルール別棋力（service_rank） ─────────────────────────────────────────

    /** サービスのルール別棋力を保存する（申告のみ、相応判定には使用しない）。 */
    override fun saveServiceRank(service: String, rule: String, rankRaw: Int) {
        database.shogiSupplementQueries.upsertServiceRank(service, rule, rankRaw.toLong())
    }

    /** 全サービスのルール別棋力を返す。service → rule → rankRaw のネスト Map。 */
    override fun getAllServiceRanks(): Map<String, Map<String, Int>> {
        return database.shogiSupplementQueries
            .getServiceRanks()
            .executeAsList()
            .groupBy { it.service }
            .mapValues { (_, rows) ->
                rows.associate { it.rule to it.rank_raw.toInt() }
            }
    }

    /** サービスのルール別棋力を削除する。 */
    override fun deleteServiceRank(service: String, rule: String) {
        database.shogiSupplementQueries.deleteServiceRank(service, rule)
    }

    // ─── 形勢の表示単位（eval_display）─────────────────────────────────────────

    /**
     * 形勢の表示単位を保存する（'cp' = 評価値 / 'wp' = 勝率）。
     * デフォルト='cp'。
     */
    override fun saveEvalDisplay(mode: String) {
        database.transaction {
            database.shogiSupplementQueries.insertOrIgnoreDefaultSettings()
            database.shogiSupplementQueries.updateEvalDisplay(mode)
        }
    }

    /**
     * 形勢の表示単位を返す。未設定なら 'cp'（デフォルト）。
     */
    override fun getEvalDisplay(): String {
        return database.shogiSupplementQueries
            .getEvalDisplay()
            .executeAsOneOrNull() ?: "cp"
    }

    // ─── skip_side_confirm（先後確認の省略・v12）────────────────────────────────

    /**
     * 先後確認の省略設定を保存する。
     * true = アカウント名一致時に側選択ダイアログを出さず棋譜を保存する。
     */
    override fun saveSkipSideConfirm(skip: Boolean) {
        database.transaction {
            database.shogiSupplementQueries.insertOrIgnoreDefaultSettings()
            database.shogiSupplementQueries.updateSkipSideConfirm(if (skip) 1L else 0L)
        }
    }

    /**
     * 先後確認の省略設定を返す。未設定なら false（確認する）。
     */
    override fun getSkipSideConfirm(): Boolean {
        return (database.shogiSupplementQueries
            .getSkipSideConfirm()
            .executeAsOneOrNull() ?: 0L) != 0L
    }

    // ─── app_policy_cache（強制アップデートポリシーの直近取得結果）──────────────

    /**
     * 強制アップデートポリシーの直近取得成功結果をJSONで保存する（upsert）。
     */
    override fun saveAppPolicyCache(json: String) {
        database.transaction {
            database.shogiSupplementQueries.insertOrIgnoreDefaultSettings()
            database.shogiSupplementQueries.updateAppPolicyCache(json)
        }
    }

    /**
     * キャッシュされたポリシーJSONを返す。未取得なら null。
     */
    override fun getAppPolicyCache(): String? {
        return database.shogiSupplementQueries
            .getAppPolicyCache()
            .executeAsOneOrNull()
            ?.app_policy_cache
    }

    private companion object {
        // nullの「期間なし」をJSONへ明示的に書き、期間項目がないJSONは既定30日で復元する。
        val savedFilterJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}
