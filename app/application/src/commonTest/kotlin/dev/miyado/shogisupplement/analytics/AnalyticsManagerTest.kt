package dev.miyado.shogisupplement.analytics

import dev.miyado.shogisupplement.kifu.KifOrigin
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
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
            eventUuid: String,
            eventName: String,
            distinctId: String,
            propertiesJson: String,
            timestampIso: String,
            maxQueueSize: Int,
        ) {
            queue += QueuedAnalyticsEvent(
                id = nextId++,
                eventUuid = eventUuid,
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
        var beforeReply: suspend () -> Unit = {}

        override suspend fun sendBatch(events: List<QueuedAnalyticsEvent>): Boolean {
            if (throwError) error("network failure")
            sentBatches += events
            beforeReply()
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
        val firstId = storage.getDistinctId()
        assertTrue(firstId != null)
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

        assertTrue(storage.getDistinctId() != null)
        assertNotEquals(firstId, storage.getDistinctId())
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

    private fun TestScope.manager(
        storage: AnalyticsStorage,
        transport: AnalyticsTransport,
        batchSize: Int = AnalyticsManager.DEFAULT_BATCH_SIZE,
        timestampProvider: () -> String = { "2026-12-26T00:00:00Z" },
    ) = AnalyticsManager(
        storage = storage,
        transport = transport,
        scope = this,
        isConsentGranted = { true },
        ioDispatcher = StandardTestDispatcher(testScheduler),
        batchSize = batchSize,
        timestampProvider = timestampProvider,
    )

    @Test
    fun disablingDuringSendTakesEffectImmediatelyAndStopsRemainingBatches() = runTest {
        val storage = InMemoryAnalyticsStorage()
        repeat(4) { storage.enqueue("uuid-$it", "event-$it", "id", "{}", "2026-12-26T00:00:00Z", 500) }
        val reply = CompletableDeferred<Unit>()
        val transport = FakeTransport().apply { beforeReply = { reply.await() } }
        val manager = manager(storage, transport, batchSize = 2)

        manager.flush()
        advanceUntilIdle()
        assertEquals(1, transport.sentBatches.size)

        manager.updateEnabled(false)
        assertFalse(manager.enabled.value)
        assertTrue(storage.queue.isEmpty())
        assertNull(storage.getDistinctId())

        reply.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, transport.sentBatches.size)
    }

    @Test
    fun eventsDuringSendArePersistedWithOccurrenceTimeAndSentAfterwards() = runTest {
        val storage = InMemoryAnalyticsStorage()
        val reply = CompletableDeferred<Unit>()
        val transport = FakeTransport().apply { beforeReply = { reply.await() } }
        var now = "t1"
        val manager = manager(storage, transport, timestampProvider = { now })

        manager.track(AnalyticsEvent.AppOpened)
        advanceUntilIdle()
        now = "t2"
        manager.track(AnalyticsEvent.ScreenViewed("home"))
        now = "t3"
        advanceUntilIdle()
        assertEquals(listOf("t1", "t2"), storage.queue.map { it.timestampIso })

        reply.complete(Unit)
        advanceUntilIdle()
        assertTrue(storage.queue.isEmpty())
        assertEquals(listOf("app_opened", "\$screen"), transport.sentBatches.flatten().map { it.eventName })
    }

    @Test
    fun retriesKeepTheSameEventUuid() = runTest {
        val storage = InMemoryAnalyticsStorage()
        val transport = FakeTransport(shouldSucceed = false)
        val manager = manager(storage, transport)

        manager.track(AnalyticsEvent.AppOpened)
        advanceUntilIdle()
        transport.shouldSucceed = true
        manager.flush()
        advanceUntilIdle()

        assertEquals(2, transport.sentBatches.size)
        assertEquals(1, transport.sentBatches.flatten().map { it.eventUuid }.distinct().size)
    }

    @Test
    fun newConsentEnablesUndecidedStateButKeepsUserChoice() = runTest {
        val storage = InMemoryAnalyticsStorage().apply { disableAndClear(AnalyticsChoiceSource.NEW_CONSENT) }
        val transport = FakeTransport().apply { beforeReply = { awaitCancellation() } }
        val manager = manager(storage, transport)

        manager.enableForNewConsent(AnalyticsEvent.TermsAccepted(withAccount = true))
        assertTrue(manager.enabled.value)
        assertEquals(listOf("terms_accepted"), storage.queue.map { it.eventName })
        assertEquals(AnalyticsChoiceSource.NEW_CONSENT, storage.getChoiceSource())

        manager.updateEnabled(false)
        manager.enableForNewConsent(AnalyticsEvent.TermsAccepted(withAccount = true))
        assertFalse(manager.enabled.value)
        assertTrue(storage.queue.isEmpty())
        assertEquals(AnalyticsChoiceSource.USER_OFF, storage.getChoiceSource())
        advanceUntilIdle()
        coroutineContext.cancelChildren()
    }

    @Test
    fun neverSendsWhileShownAsDisabledAfterInitialReadFailure() = runTest {
        val delegate = InMemoryAnalyticsStorage()
        var failures = 2
        val storage = object : AnalyticsStorage by delegate {
            override fun isEnabled(): Boolean {
                if (failures-- > 0) error("read failure")
                return delegate.isEnabled()
            }
        }
        val transport = FakeTransport()
        val manager = manager(storage, transport)
        val shownWhenSent = mutableListOf<Boolean>()
        transport.beforeReply = { shownWhenSent += manager.enabled.value }

        manager.track(AnalyticsEvent.AppOpened)
        advanceUntilIdle()
        assertFalse(manager.enabled.value)
        assertTrue(transport.sentBatches.isEmpty())

        manager.track(AnalyticsEvent.ScreenViewed("home"))
        advanceUntilIdle()
        assertEquals(listOf(true), shownWhenSent)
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
