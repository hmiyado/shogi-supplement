package dev.miyado.shogisupplement.ui.strength

/**
 * 棋力統計画面（ホーム画面の推定棋力カードタップで遷移）の表示データ。
 *
 * プラットフォーム非依存のプレーンな Kotlin 型（[dev.miyado.shogisupplement.ui.home.StrengthCardData]と同じ方針）。
 */
data class StrengthDetailData(
    /** 現在の推定棋力（偏差値）。 */
    val deviation: Double,
    /** 推定範囲の下限（偏差値）。 */
    val rangeLow: Double,
    /** 推定範囲の上限（偏差値）。 */
    val rangeHigh: Double,
    /** 対局サービスでの最高段級位（null = どのサービスにも段級位申告が無い）。 */
    val bestRank: StrengthDetailBestRank?,
    /** 対局ごとの推移（解析日時の古い順）。 */
    val trend: List<StrengthTrendPoint>,
    /** 対局サービス一覧（何も入力していないサービスは含めない）。 */
    val services: List<StrengthDetailService>,
    val mateStatistics: dev.miyado.shogisupplement.strength.MateStatistics = dev.miyado.shogisupplement.strength.MateStatistics(),
    val movingAverage: List<StrengthTrendPoint> = emptyList(),
    /** 集計した統計の持ち主。未ログインはnull。 */
    val owner: String? = null,
    /** 未解析の対局も含む。 */
    val openingGames: List<dev.miyado.shogisupplement.db.OpeningGame> = emptyList(),
)

/** 対局サービスでの最高段級位の表示データ。 */
data class StrengthDetailBestRank(
    /** 例: "将棋ウォーズ 初段" */
    val label: String,
    /** 由来ルール名。例: "3分切れ負け" */
    val ruleLabel: String,
)

/** 推移グラフの1点（1局または7日間）。 */
data class StrengthTrendPoint(
    val gameId: Long?,
    /** x軸ラベル。例: "8/17" */
    val dateLabel: String,
    /** 表示対象の推定棋力（偏差値）。 */
    val deviation: Double,
    /** 推定範囲の±幅（偏差値）。 */
    val deviationWidth: Double,
    val day: Int,
    val counts: TrendCounts = TrendCounts(),
)

/** 対局サービス1件の表示データ。 */
data class StrengthDetailService(
    val serviceId: String,
    /** 例: "将棋ウォーズ" */
    val label: String,
    /** null = アカウント名未入力。 */
    val accountName: String?,
    /** ルール別段級位（将棋ウォーズ・棋桜のみ）。lishogiは空。 */
    val rules: List<StrengthDetailServiceRule> = emptyList(),
    /** lishogiのレーティング表示（数値文字列）。null = 未入力 or ルール制サービス。 */
    val ratingText: String? = null,
)

/** サービス内の1ルール分の段級位。 */
data class StrengthDetailServiceRule(
    /** 例: "3分切れ負け" */
    val ruleLabel: String,
    /** null = 未入力。 */
    val rankLabel: String?,
)
