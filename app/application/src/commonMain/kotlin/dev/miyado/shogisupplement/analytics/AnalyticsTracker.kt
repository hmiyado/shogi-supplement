package dev.miyado.shogisupplement.analytics

/** 画面・アクション・取り込み結果を記録する共通の入口。送信先の詳細は実装に隠す。 */
interface AnalyticsTracker {
    fun track(event: AnalyticsEvent)
    fun setEnabled(enabled: Boolean)
    fun flush()
}

object NoopAnalyticsTracker : AnalyticsTracker {
    override fun track(event: AnalyticsEvent) = Unit
    override fun setEnabled(enabled: Boolean) = Unit
    override fun flush() = Unit
}
