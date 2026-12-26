package dev.miyado.shogisupplement.analytics

/** 計測イベントのバッチ送信ポート。分析サービスの差し替えはこの実装だけを交換する。 */
interface AnalyticsTransport {
    /** 送信成功時は true、失敗（リトライ対象）は false を返す。 */
    suspend fun sendBatch(events: List<QueuedAnalyticsEvent>): Boolean
}

object NoopAnalyticsTransport : AnalyticsTransport {
    /** 送信未実行のためキューを削除させないよう false を返す。 */
    override suspend fun sendBatch(events: List<QueuedAnalyticsEvent>): Boolean = false
}
