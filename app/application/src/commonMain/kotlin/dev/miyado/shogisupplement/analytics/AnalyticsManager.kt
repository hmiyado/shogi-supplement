package dev.miyado.shogisupplement.analytics

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.random.Random
import kotlin.time.Clock

/**
 * 同意状態・オプトアウト・オフライン再送を一元管理する [AnalyticsTracker] 実装。
 * 送信や永続化に失敗しても例外を外へ出さず、アプリの通常操作へ影響させない。
 */
class AnalyticsManager(
    private val storage: AnalyticsStorage,
    private val transport: AnalyticsTransport,
    private val scope: CoroutineScope,
    private val isConsentGranted: () -> Boolean,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val batchSize: Int = DEFAULT_BATCH_SIZE,
    private val maxQueueSize: Int = AnalyticsStorage.DEFAULT_MAX_QUEUE_SIZE,
    private val uuidGenerator: () -> String = ::generateRandomUuidV4,
    private val timestampProvider: () -> String = { Clock.System.now().toString() },
) : AnalyticsTracker {

    // Why not 1つのロック: 通信の間も保持すると、オフの操作が送信の完了まで反映されない。
    private val storageMutex = Mutex()
    private val sendMutex = Mutex()
    private val json = Json

    // Why not 表示側で別に読む: 片方の読み取りだけが失敗すると、オフと表示したまま送信しうる。
    private val _enabled = MutableStateFlow(runCatching { storage.isEnabled() }.getOrDefault(false))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    override fun track(event: AnalyticsEvent) {
        val occurredAt = timestampProvider()
        scope.launch {
            runSafe {
                withStorage { enqueueIfAllowed(event, occurredAt) }
                sendPending()
            }
        }
    }

    override fun setEnabled(enabled: Boolean) {
        scope.launch {
            runSafe { updateEnabled(enabled) }
        }
    }

    /** 送信中の通信の完了は待たない。 */
    suspend fun updateEnabled(enabled: Boolean) = withStorage { _enabled.value = storage.applyUserChoice(enabled) }

    /** [event] の保存までを終えてから戻る。送信の完了は待たない。 */
    suspend fun enableForNewConsent(event: AnalyticsEvent) {
        val occurredAt = timestampProvider()
        withStorage {
            _enabled.value = storage.applyNewConsent()
            enqueueIfAllowed(event, occurredAt)
        }
        flush()
    }

    override fun flush() {
        scope.launch {
            runSafe { sendPending() }
        }
    }

    private suspend fun sendPending(): Unit = sendMutex.withLock {
        while (true) {
            val batch = withStorage { if (canSend()) storage.peekBatch(batchSize) else emptyList() }
            if (batch.isEmpty()) return
            if (!transport.sendBatch(batch)) return
            withStorage { storage.deleteByIds(batch.map { it.id }) }
            if (batch.size < batchSize) return
        }
    }

    private fun enqueueIfAllowed(event: AnalyticsEvent, occurredAt: String) {
        if (!canSend()) return
        storage.enqueue(
            eventUuid = uuidGenerator(),
            eventName = event.eventName,
            distinctId = storage.getOrCreateDistinctId(uuidGenerator),
            propertiesJson = json.encodeToString(event.properties()),
            timestampIso = occurredAt,
            maxQueueSize = maxQueueSize,
        )
    }

    private fun canSend(): Boolean {
        _enabled.value = storage.isEnabled()
        return _enabled.value && isConsentGranted()
    }

    private suspend fun <T> withStorage(block: () -> T): T =
        storageMutex.withLock { withContext(ioDispatcher) { block() } }

    private suspend inline fun runSafe(block: () -> Unit) {
        try {
            block()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            // 計測の失敗はアプリ本体の操作を止めない。
        }
    }

    companion object {
        const val DEFAULT_BATCH_SIZE = 20
    }
}

internal fun generateRandomUuidV4(random: Random = Random.Default): String {
    val bytes = random.nextBytes(16)
    bytes[6] = ((bytes[6].toInt() and 0x0F) or 0x40).toByte()
    bytes[8] = ((bytes[8].toInt() and 0x3F) or 0x80).toByte()
    val hex = "0123456789abcdef"
    val sb = StringBuilder(36)
    for (i in 0 until 16) {
        if (i == 4 || i == 6 || i == 8 || i == 10) sb.append('-')
        val v = bytes[i].toInt() and 0xFF
        sb.append(hex[v ushr 4])
        sb.append(hex[v and 0x0F])
    }
    return sb.toString()
}
