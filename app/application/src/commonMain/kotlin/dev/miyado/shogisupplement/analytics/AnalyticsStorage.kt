package dev.miyado.shogisupplement.analytics

data class QueuedAnalyticsEvent(
    val id: Long,
    val eventName: String,
    val distinctId: String,
    val propertiesJson: String,
    val timestampIso: String,
)

/** 利用状況送信のオン/オフ・ランダムID・未送信イベントキューの永続化ポート。 */
interface AnalyticsStorage {
    fun isEnabled(): Boolean
    fun setEnabled(enabled: Boolean)
    fun disableAndClear()
    fun getDistinctId(): String?
    fun getOrCreateDistinctId(generator: () -> String): String
    fun clearDistinctId()
    fun markFirstKifuSavedIfUnrecorded(): Boolean
    fun enqueue(
        eventName: String,
        distinctId: String,
        propertiesJson: String,
        timestampIso: String,
        maxQueueSize: Int = DEFAULT_MAX_QUEUE_SIZE,
    )
    fun peekBatch(limit: Int): List<QueuedAnalyticsEvent>
    fun deleteByIds(ids: List<Long>)
    fun clearQueue()

    companion object {
        const val DEFAULT_MAX_QUEUE_SIZE = 500
    }
}
