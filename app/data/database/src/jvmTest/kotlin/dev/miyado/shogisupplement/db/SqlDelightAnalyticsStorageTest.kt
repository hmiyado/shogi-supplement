package dev.miyado.shogisupplement.db

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.miyado.shogisupplement.analytics.AnalyticsChoiceSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SqlDelightAnalyticsStorageTest {

    private fun createStorage(): SqlDelightAnalyticsStorage {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        ShogiSupplementDatabase.Schema.create(driver)
        return SqlDelightAnalyticsStorage(ShogiSupplementDatabase(driver))
    }

    @Test
    fun defaultsToDisabledWithNoChoiceSourceOrDistinctId() {
        val storage = createStorage()
        assertFalse(storage.isEnabled())
        assertNull(storage.getChoiceSource())
        assertNull(storage.getDistinctId())
    }

    @Test
    fun distinguishesNewConsentUserOnAndUserOffChoiceSources() {
        val storage = createStorage()
        storage.setEnabled(true, AnalyticsChoiceSource.NEW_CONSENT)
        assertTrue(storage.isEnabled())
        assertEquals(AnalyticsChoiceSource.NEW_CONSENT, storage.getChoiceSource())

        assertEquals("test-uuid-1", storage.getOrCreateDistinctId { "test-uuid-1" })
        assertEquals("test-uuid-1", storage.getOrCreateDistinctId { "test-uuid-2" })
        storage.enqueue("uuid-app_opened", "app_opened", "test-uuid-1", "{}", "2026-12-26T00:00:00Z")

        storage.disableAndClear(AnalyticsChoiceSource.USER_OFF)
        assertFalse(storage.isEnabled())
        assertEquals(AnalyticsChoiceSource.USER_OFF, storage.getChoiceSource())
        assertNull(storage.getDistinctId())
        assertTrue(storage.peekBatch(10).isEmpty())

        storage.setEnabled(true, AnalyticsChoiceSource.USER_ON)
        assertTrue(storage.isEnabled())
        assertEquals(AnalyticsChoiceSource.USER_ON, storage.getChoiceSource())
    }

    @Test
    fun marksFirstKifuSavedOnlyOnce() {
        val storage = createStorage()
        assertTrue(storage.markFirstKifuSavedIfUnrecorded())
        assertFalse(storage.markFirstKifuSavedIfUnrecorded())
    }

    @Test
    fun existingGamesPreventLaterSaveFromCountingAsFirst() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        ShogiSupplementDatabase.Schema.create(driver)
        val database = ShogiSupplementDatabase(driver)
        val games = SqlDelightGameRepository(database)
        listOf("restored", "new").forEach { hash ->
            games.saveAnalysis(
                fileName = "$hash.kif", contentHash = hash, moves = listOf("7g7f"),
                headers = emptyMap(), reports = emptyList(), rating = 1750, coefVersion = "hao_v1",
            )
        }
        val storage = SqlDelightAnalyticsStorage(database)
        assertFalse(storage.markFirstKifuSavedIfUnrecorded())
        assertFalse(storage.markFirstKifuSavedIfUnrecorded())
    }

    @Test
    fun enqueuesPeeksTrimsAndDeletesEvents() {
        val storage = createStorage()
        storage.enqueue("uuid-e1", "e1", "id1", """{"a":"1"}""", "2026-12-26T00:00:01Z", maxQueueSize = 2)
        storage.enqueue("uuid-e2", "e2", "id1", """{"a":"2"}""", "2026-12-26T00:00:02Z", maxQueueSize = 2)
        storage.enqueue("uuid-e3", "e3", "id1", """{"a":"3"}""", "2026-12-26T00:00:03Z", maxQueueSize = 2)

        val batch = storage.peekBatch(10)
        assertEquals(listOf("e2", "e3"), batch.map { it.eventName })
        assertEquals(listOf("uuid-e2", "uuid-e3"), batch.map { it.eventUuid })

        storage.deleteByIds(listOf(batch.first().id))
        assertEquals(listOf("e3"), storage.peekBatch(10).map { it.eventName })

        storage.clearQueue()
        assertTrue(storage.peekBatch(10).isEmpty())
    }
}
