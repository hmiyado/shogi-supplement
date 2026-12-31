package dev.miyado.shogisupplement.db

import dev.miyado.shogisupplement.analytics.AnalyticsChoiceSource
import dev.miyado.shogisupplement.analytics.AnalyticsStorage
import dev.miyado.shogisupplement.analytics.QueuedAnalyticsEvent

class SqlDelightAnalyticsStorage(
    private val database: ShogiSupplementDatabase,
) : AnalyticsStorage {

    private val queries get() = database.analyticsQueries

    override fun isEnabled(): Boolean {
        val row = queries.getAnalyticsState().executeAsOneOrNull() ?: return false
        return row.enabled != 0L
    }

    override fun getChoiceSource(): AnalyticsChoiceSource? =
        AnalyticsChoiceSource.fromWireValue(queries.getAnalyticsState().executeAsOneOrNull()?.choice_source)

    override fun setEnabled(enabled: Boolean, source: AnalyticsChoiceSource) {
        database.transaction {
            queries.insertOrIgnoreAnalyticsState()
            queries.updateAnalyticsEnabled(if (enabled) 1L else 0L, source.wireValue)
        }
    }

    override fun disableAndClear(source: AnalyticsChoiceSource) {
        database.transaction {
            queries.insertOrIgnoreAnalyticsState()
            queries.updateAnalyticsEnabled(0L, source.wireValue)
            queries.updateAnalyticsDistinctId(null)
            queries.clearAnalyticsEventQueue()
        }
    }

    override fun getDistinctId(): String? =
        queries.getAnalyticsState().executeAsOneOrNull()?.distinct_id

    override fun getOrCreateDistinctId(generator: () -> String): String =
        database.transactionWithResult {
            queries.insertOrIgnoreAnalyticsState()
            val existing = queries.getAnalyticsState().executeAsOneOrNull()?.distinct_id
            if (existing != null) {
                existing
            } else {
                val created = generator()
                queries.updateAnalyticsDistinctId(created)
                created
            }
        }

    override fun clearDistinctId() {
        database.transaction {
            queries.insertOrIgnoreAnalyticsState()
            queries.updateAnalyticsDistinctId(null)
        }
    }

    override fun markFirstKifuSavedIfUnrecorded(): Boolean =
        database.transactionWithResult {
            queries.insertOrIgnoreAnalyticsState()
            val alreadyRecorded = (queries.getAnalyticsState().executeAsOneOrNull()?.first_kifu_recorded ?: 0L) != 0L
            if (alreadyRecorded) {
                false
            } else {
                queries.updateFirstKifuRecorded()
                // Why not 記録の有無だけで決める: 計測の導入前や引き継ぎで棋譜を持つ端末では、記録がなくても初回ではない。
                queries.savedGameCount().executeAsOne() <= 1L
            }
        }

    override fun enqueue(
        eventUuid: String,
        eventName: String,
        distinctId: String,
        propertiesJson: String,
        timestampIso: String,
        maxQueueSize: Int,
    ) {
        database.transaction {
            queries.enqueueAnalyticsEvent(
                event_uuid = eventUuid,
                event_name = eventName,
                distinct_id = distinctId,
                properties_json = propertiesJson,
                timestamp_iso = timestampIso,
            )
            if (maxQueueSize > 0) {
                queries.trimAnalyticsEventQueue(maxQueueSize.toLong())
            }
        }
    }

    override fun peekBatch(limit: Int): List<QueuedAnalyticsEvent> {
        if (limit <= 0) return emptyList()
        return queries.peekAnalyticsEvents(limit.toLong()).executeAsList().map { row ->
            QueuedAnalyticsEvent(
                id = row.id,
                eventUuid = row.event_uuid,
                eventName = row.event_name,
                distinctId = row.distinct_id,
                propertiesJson = row.properties_json,
                timestampIso = row.timestamp_iso,
            )
        }
    }

    override fun deleteByIds(ids: List<Long>) {
        if (ids.isEmpty()) return
        queries.deleteAnalyticsEventsByIds(ids)
    }

    override fun clearQueue() {
        queries.clearAnalyticsEventQueue()
    }
}
