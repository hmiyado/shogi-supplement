package dev.miyado.shogisupplement.analytics

import dev.miyado.shogisupplement.kifu.KifOrigin
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AnalyticsManagerTest {

    private class InMemoryAnalyticsStorage : AnalyticsStorage {
        private var enabled: Boolean = true
        private var choiceSource: AnalyticsChoiceSource? = null
        private var distinctId: String? = null
        private var firstKifuRecorded: Boolean = false
        private var nextId: Long = 1L
        val queue = mutableListOf<QueuedAnalyticsEvent>()

        override fun isEnabled(): Boolean = enabled
        override fun getChoiceSource(): AnalyticsChoiceSource? = choiceSource
        override fun setEnabled(enabled: Boolean, source: AnalyticsChoiceSource) {
            this.enabled = enabled
            this.choiceSource = source
        }

        override fun disableAndClear(source: AnalyticsChoiceSource) {
            enabled = false
            choiceSource = source
            distinctId = null
            queue.clear()
        }

        override fun getDistinctId(): String? = distinctId
        override fun getOrCreateDistinctId(generator: () -> String): String =
            distinctId ?: generator().also { distinctId = it }

        override fun clearDistinctId() {
            this.distinctId = null
        }

        override fun markFirstKifuSavedIfUnrecorded(): Boolean {
            if (firstKifuRecorded) return false
            firstKifuRecorded = true
            return true
        }

        override fun enqueue(
            eventName: String,
            distinctId: String,
            propertiesJson: String,
            timestampIso: String,
            maxQueueSize: Int,
        ) {
            queue += QueuedAnalyticsEvent(
                id = nextId++,
                eventName = eventName,
                distinctId = distinctId,
                propertiesJson = propertiesJson,
                timestampIso = timestampIso,
            )
            while (queue.size > maxQueueSize) {
                queue.removeAt(0)
            }
        }

        override fun peekBatch(limit: Int): List<QueuedAnalyticsEvent> = queue.take(limit)

        override fun deleteByIds(ids: List<Long>) {
            val idSet = ids.toSet()
            queue.removeAll { it.id in idSet }
        }

        override fun clearQueue() {
            queue.clear()
        }
    }

    private class FakeTransport(var shouldSucceed: Boolean = true) : AnalyticsTransport {
        val sentBatches = mutableListOf<List<QueuedAnalyticsEvent>>()
        var throwError: Boolean = false

        override suspend fun sendBatch(events: List<QueuedAnalyticsEvent>): Boolean {
            if (throwError) error("network failure")
            sentBatches += events
            return shouldSucceed
        }
    }

    @Test
    fun doesNotTrackBeforeConsent() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val storage = InMemoryAnalyticsStorage()
        val transport = FakeTransport()
        var consented = false
        val manager = AnalyticsManager(
            storage = storage,
            transport = transport,
            scope = this,
            isConsentGranted = { consented },
            ioDispatcher = dispatcher,
            uuidGenerator = { "uuid-1" },
            timestampProvider = { "2026-12-26T00:00:00Z" },
        )

        manager.track(AnalyticsEvent.AppOpened)
        advanceUntilIdle()

        assertTrue(transport.sentBatches.isEmpty())
        assertTrue(storage.queue.isEmpty())
        assertNull(storage.getDistinctId())

        consented = true
        manager.track(AnalyticsEvent.TermsAccepted(withAccount = true))
        advanceUntilIdle()

        assertEquals(1, transport.sentBatches.size)
        assertEquals("terms_accepted", transport.sentBatches.single().single().eventName)
        assertEquals("uuid-1", transport.sentBatches.single().single().distinctId)
    }

    @Test
    fun queuesOfflineAndRetriesOnNextFlush() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val storage = InMemoryAnalyticsStorage()
        val transport = FakeTransport(shouldSucceed = false)
        val manager = AnalyticsManager(
            storage = storage,
            transport = transport,
            scope = this,
            isConsentGranted = { true },
            ioDispatcher = dispatcher,
            uuidGenerator = { "uuid-offline" },
            timestampProvider = { "2026-12-26T00:00:00Z" },
        )

        manager.track(AnalyticsEvent.ScreenViewed("home"))
        manager.track(AnalyticsEvent.TabSelected("report", "blunders"))
        advanceUntilIdle()

        assertEquals(2, storage.queue.size)

        transport.shouldSucceed = true
        manager.flush()
        advanceUntilIdle()

        assertTrue(storage.queue.isEmpty())
        val lastBatch = transport.sentBatches.last()
        assertEquals(listOf("\$screen", "tab_selected"), lastBatch.map { it.eventName })
    }

    @Test
    fun disablingClearsDistinctIdAndQueueAndRegeneratesIdOnReenable() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val storage = InMemoryAnalyticsStorage()
        val transport = FakeTransport(shouldSucceed = false)
        var counter = 0
        val manager = AnalyticsManager(
            storage = storage,
            transport = transport,
            scope = this,
            isConsentGranted = { true },
            ioDispatcher = dispatcher,
            uuidGenerator = { "uuid-${++counter}" },
            timestampProvider = { "2026-12-26T00:00:00Z" },
        )

        manager.track(AnalyticsEvent.KifuImportStarted(KifOrigin.CLIPBOARD))
        advanceUntilIdle()
        assertEquals("uuid-1", storage.getDistinctId())
        assertEquals(1, storage.queue.size)

        manager.setEnabled(false)
        advanceUntilIdle()
        assertFalse(storage.isEnabled())
        assertNull(storage.getDistinctId())
        assertTrue(storage.queue.isEmpty())

        manager.track(AnalyticsEvent.KifuSaved(KifOrigin.CLIPBOARD, isFirstKifu = true))
        advanceUntilIdle()
        assertTrue(storage.queue.isEmpty())

        transport.shouldSucceed = true
        manager.setEnabled(true)
        manager.track(AnalyticsEvent.ActionPerformed(action = "open_add_kifu", screenName = "home"))
        advanceUntilIdle()

        assertEquals("uuid-2", storage.getDistinctId())
        assertNotEquals("uuid-1", storage.getDistinctId())
        assertEquals("ui_action", transport.sentBatches.last().single().eventName)
    }

    @Test
    fun swallowsTransportExceptions() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val storage = InMemoryAnalyticsStorage()
        val transport = FakeTransport().apply { throwError = true }
        val manager = AnalyticsManager(
            storage = storage,
            transport = transport,
            scope = this,
            isConsentGranted = { true },
            ioDispatcher = dispatcher,
            uuidGenerator = { "uuid-err" },
            timestampProvider = { "2026-12-26T00:00:00Z" },
        )

        manager.track(AnalyticsEvent.AppOpened)
        advanceUntilIdle()

        assertEquals(1, storage.queue.size)
    }

    @Test
    fun generatesValidIsoUtcTimestamp() {
        assertEquals("1970-01-01T00:00:00Z", currentIsoUtcTimestamp(0L))
        assertEquals("2026-12-26T01:09:44Z", currentIsoUtcTimestamp(1798247384L))
    }

    @Test
    fun generatesUuidV4Format() {
        val uuid = generateRandomUuidV4()
        assertTrue(
            Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$").matches(uuid),
            "Unexpected UUID format: $uuid",
        )
    }
}
