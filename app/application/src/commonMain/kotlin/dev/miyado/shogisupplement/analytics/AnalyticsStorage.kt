package dev.miyado.shogisupplement.analytics

data class QueuedAnalyticsEvent(
    val id: Long,
    val eventUuid: String,
    val eventName: String,
    val distinctId: String,
    val propertiesJson: String,
    val timestampIso: String,
)

/** 利用状況の送信可否が決まった経路。 */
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
        eventUuid: String,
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

/** 利用者の操作による切り替えを反映し、確定後の状態を返す。 */
fun AnalyticsStorage.applyUserChoice(enabled: Boolean): Boolean {
    if (enabled) setEnabled(true, AnalyticsChoiceSource.USER_ON) else disableAndClear(AnalyticsChoiceSource.USER_OFF)
    return isEnabled()
}

/** 規約への同意で有効にし、確定後の状態を返す。利用者が自分で切り替えた後の再同意では、その選択を変えない。 */
fun AnalyticsStorage.applyNewConsent(): Boolean {
    when (getChoiceSource()) {
        AnalyticsChoiceSource.USER_ON, AnalyticsChoiceSource.USER_OFF -> Unit
        else -> setEnabled(true, AnalyticsChoiceSource.NEW_CONSENT)
    }
    return isEnabled()
}
