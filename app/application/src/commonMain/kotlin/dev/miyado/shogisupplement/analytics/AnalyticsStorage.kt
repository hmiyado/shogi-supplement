package dev.miyado.shogisupplement.analytics

data class QueuedAnalyticsEvent(
    val id: Long,
    val eventName: String,
    val distinctId: String,
    val propertiesJson: String,
    val timestampIso: String,
)

/** 利用状況の送信可否が決まった経路。将来の既定値切替で手動オフを尊重するために保存する。 */
enum class AnalyticsChoiceSource(val wireValue: String) {
    NEW_CONSENT("new_consent"),
    USER_ON("user_on"),
    USER_OFF("user_off");

    companion object {
        fun fromWireValue(value: String?): AnalyticsChoiceSource? =
            entries.firstOrNull { it.wireValue == value }
    }
}

/** 利用状況送信のオン/オフ・ランダムID・未送信イベントキューの永続化ポート。 */
interface AnalyticsStorage {
    fun isEnabled(): Boolean
    fun getChoiceSource(): AnalyticsChoiceSource?
    fun setEnabled(enabled: Boolean, source: AnalyticsChoiceSource = if (enabled) AnalyticsChoiceSource.USER_ON else AnalyticsChoiceSource.USER_OFF)
    fun disableAndClear(source: AnalyticsChoiceSource = AnalyticsChoiceSource.USER_OFF)
    fun getDistinctId(): String?
    fun getOrCreateDistinctId(generator: () -> String): String
    fun clearDistinctId()
    /** 棋譜の保存後に呼ぶ。保存済みの棋譜がその1局だけで、過去に記録がないときだけ true。 */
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
