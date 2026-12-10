package dev.miyado.shogisupplement.db

enum class WalkthroughStage { INTRO, HOME_GUIDE, COMPLETE }

data class ServiceDeclaration(
    val service: String,
    val rating: Int? = null,
    val ranks: Map<String, Int> = emptyMap(),
)

/** user_settings・サービスアカウント・段級（service_rank）・保存条件の永続化リポジトリのインターフェース。 */
interface SettingsRepository {
    fun walkthroughStage(): WalkthroughStage = WalkthroughStage.COMPLETE
    fun completeWalkthrough(services: List<ServiceDeclaration>) = Unit
    fun setWalkthroughSeen(seen: Boolean) = Unit
    fun dismissHomeGuide() = Unit
    fun selectedServices(): Map<String, Int?> = emptyMap()

    /** ユーザーレートを保存する（upsert）。 */
    fun saveRating(rating: Int)

    /** ユーザーレート・サービス・raw値を保存する（upsert）。 */
    fun saveRatingFull(rating: Int, service: String, ratingRaw: Int)

    /**
     * サービス申告情報のupsert。いずれもnullは未申告。
     * 相応判定の入力ではないため、推定値のratingはここでは更新しない。
     */
    fun saveRatingSettings(
        service: String?,
        ratingRaw: Int?,
        ratingRule: String?,
        serviceAccountName: String?,
    )

    /**
     * レート・サービス・raw値・ルール・アカウント名をまとめて返す。
     * 未設定なら RatingSettings(1750, "lishogi", 1750, null, null)。
     */
    fun getRatingSettings(): RatingSettings

    /** ユーザーが棋力設定を一度でも保存したかどうか（デフォルト値と区別するため）。 */
    fun hasUserSavedRatingSettings(): Boolean

    /** 現在の棋力設定を保存した日時（Unix epoch秒）。未申告ならnull。 */
    fun getRatingDeclaredAt(): Long? = null

    /** 指定時刻以前の申告履歴を新しい順で返す。履歴を持たない実装は空を返す。 */
    fun getRatingDeclarationsAtOrBefore(epochSeconds: Long): List<RatingDeclaration> = emptyList()

    /** 申告履歴を追記する。履歴を持たない実装では何もしない。 */
    fun saveRatingDeclarationHistory(
        service: String?,
        ratingRaw: Int?,
        ratingRule: String?,
        declaredAt: Long,
    ) = Unit

    /** 保存されたレートを返す。未設定なら 1750。 */
    fun getRating(): Int

    /**
     * 保存されたレート・サービス・raw値を返す。
     * 未設定なら (1750, "lishogi", 1750)。
     */
    fun getRatingFull(): Triple<Int, String, Int>

    /** サービスアカウント名を返す（未設定なら null）。旧テーブル（user_settings）から取得。 */
    fun getServiceAccountName(): String?

    /**
     * サービスのアカウント名を保存する（upsert）。
     * 先後の自動推定に使用。全サービスのいずれかと一致すればそのサービスの側を推定する。
     */
    fun upsertServiceAccount(service: String, accountName: String)

    /** 全サービスのアカウント名を返す。service → account_name のマップ。 */
    fun getAllServiceAccounts(): Map<String, String>

    /** 指定サービスのアカウント名を返す（未設定なら null）。 */
    fun getServiceAccountByService(service: String): String?

    /** 指定サービスのアカウント名を削除する。 */
    fun deleteServiceAccount(service: String)

    /** いずれかのサービスにアカウント名が設定されているかどうか。 */
    fun hasAnyServiceAccount(): Boolean

    /** 最後に選んだ user_side を保存する。 */
    fun saveLastUserSide(userSide: String?)

    /** 最後に選んだ user_side を返す。未設定なら null。 */
    fun getLastUserSide(): String?

    /**
     * 利用規約・プライバシーポリシーへの同意日時を記録する（Unix epoch 秒）。
     * アカウント作成成功時に呼び出す。
     */
    fun saveConsentAcceptedAt(epochSeconds: Long)

    /**
     * 同意日時を返す（Unix epoch 秒）。
     * 未記録なら null。
     */
    fun getConsentAcceptedAt(): Long?

    /** アカウントを作らないと決めたか。決めた端末には作成の確認を出さない。 */
    fun saveAccountDeclined(declined: Boolean)

    fun isAccountDeclined(): Boolean

    /** 解析後自動アップロード設定を保存する。 */
    fun saveAutoUpload(enabled: Boolean)

    /** 解析後自動アップロード設定を返す。未設定なら false（デフォルト OFF）。 */
    fun getAutoUpload(): Boolean

    /** テーマモードを保存する（'system' / 'light' / 'dark'）。 */
    fun saveThemeMode(themeMode: String)

    /** テーマモードを返す。未設定なら 'system'。 */
    fun getThemeMode(): String

    /** 盤と駒の表示スタイルを保存する（'normal' / 'simple'）。 */
    fun saveBoardStyle(style: String) = Unit

    /** 盤と駒の表示スタイルを返す。未設定なら 'normal'。 */
    fun getBoardStyle(): String = "normal"

    /** 棋譜一覧で保存した絞り込み条件を返す。 */
    fun getSavedGameFilters(): List<SavedGameFilter> = emptyList()

    /** 棋譜一覧の絞り込み条件を名前単位で保存する。同名なら上書きする。 */
    fun saveGameFilter(filter: SavedGameFilter) = Unit

    /** 棋譜一覧の保存条件を削除する。 */
    fun deleteGameFilter(name: String) = Unit

    /** サービスのルール別棋力を保存する（申告のみ、相応判定には使用しない）。 */
    fun saveServiceRank(service: String, rule: String, rankRaw: Int)

    /** 全サービスのルール別棋力を返す。service → rule → rankRaw のネスト Map。 */
    fun getAllServiceRanks(): Map<String, Map<String, Int>>

    /** サービスのルール別棋力を削除する。 */
    fun deleteServiceRank(service: String, rule: String)

    /**
     * 形勢の表示単位を保存する（'cp' = 評価値 / 'wp' = 勝率）。
     * デフォルト='cp'。
     */
    fun saveEvalDisplay(mode: String)

    /** 形勢の表示単位を返す。未設定なら 'cp'（デフォルト）。 */
    fun getEvalDisplay(): String

    /**
     * 先後確認の省略設定を保存する。
     * true = アカウント名一致時に側選択ダイアログを出さず棋譜を保存する。
     */
    fun saveSkipSideConfirm(skip: Boolean)

    /** 先後確認の省略設定を返す。未設定なら false（確認する）。 */
    fun getSkipSideConfirm(): Boolean

    /** 強制アップデートポリシーの直近の取得成功結果。取得に失敗した起動のフォールバック。 */
    fun saveAppPolicyCache(json: String)

    /** キャッシュされたポリシーJSONを返す。未取得なら null。 */
    fun getAppPolicyCache(): String?
}
