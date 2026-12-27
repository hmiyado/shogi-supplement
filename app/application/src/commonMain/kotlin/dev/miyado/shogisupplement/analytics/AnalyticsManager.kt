package dev.miyado.shogisupplement.analytics

import dev.miyado.shogisupplement.util.currentEpochSeconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.random.Random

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
    private val timestampProvider: () -> String = ::currentIsoUtcTimestamp,
) : AnalyticsTracker {

    private val operationMutex = Mutex()
    private val json = Json

    override fun track(event: AnalyticsEvent) {
        scope.launch {
            runSafe {
                operationMutex.withLock {
                    withContext(ioDispatcher) {
                        if (!storage.isEnabled() || !isConsentGranted()) return@withContext
                        val distinctId = storage.getOrCreateDistinctId(uuidGenerator)
                        val propsJson = json.encodeToString(event.properties())
                        storage.enqueue(
                            eventName = event.eventName,
                            distinctId = distinctId,
                            propertiesJson = propsJson,
                            timestampIso = timestampProvider(),
                            maxQueueSize = maxQueueSize,
                        )
                    }
                    flushLocked()
                }
            }
        }
    }

    override fun setEnabled(enabled: Boolean) {
        scope.launch {
            runSafe { updateEnabled(enabled) }
        }
    }

    /** 有効/無効を直列化して永続化し、確定後の状態を返す。 */
    suspend fun updateEnabled(
        enabled: Boolean,
        source: AnalyticsChoiceSource = if (enabled) AnalyticsChoiceSource.USER_ON else AnalyticsChoiceSource.USER_OFF,
    ): Boolean = operationMutex.withLock {
        withContext(ioDispatcher) {
            if (enabled) {
                storage.setEnabled(true, source)
            } else {
                // オフにした時点で保持していたランダムIDと未送信キューも単一トランザクションで破棄する。
                storage.disableAndClear(source)
            }
            storage.isEnabled()
        }
    }

    override fun flush() {
        scope.launch {
            runSafe {
                operationMutex.withLock {
                    flushLocked()
                }
            }
        }
    }

    private suspend fun flushLocked() {
        while (true) {
            val batch = withContext(ioDispatcher) {
                if (!storage.isEnabled() || !isConsentGranted()) return@withContext emptyList()
                storage.peekBatch(batchSize)
            }
            if (batch.isEmpty()) return
            val sent = transport.sendBatch(batch)
            if (!sent) return
            withContext(ioDispatcher) {
                storage.deleteByIds(batch.map { it.id })
            }
            if (batch.size < batchSize) return
        }
    }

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

internal fun currentIsoUtcTimestamp(epochSeconds: Long = currentEpochSeconds()): String {
    val days = floorDiv(epochSeconds, 86_400L)
    val secOfDay = (epochSeconds - days * 86_400L).toInt()
    val hour = secOfDay / 3600
    val minute = (secOfDay % 3600) / 60
    val second = secOfDay % 60
    val (year, month, day) = civilFromDays(days)
    return "${pad4(year)}-${pad2(month)}-${pad2(day)}T${pad2(hour)}:${pad2(minute)}:${pad2(second)}Z"
}

private fun floorDiv(a: Long, b: Long): Long {
    var q = a / b
    if ((a xor b) < 0 && q * b != a) q--
    return q
}

// Howard Hinnant のアルゴリズムで 1970-01-01 起算の日数から UTC 年月日を算出する。
private fun civilFromDays(z: Long): Triple<Int, Int, Int> {
    val zz = z + 719_468L
    val era = (if (zz >= 0) zz else zz - 146_096L) / 146_097L
    val doe = (zz - era * 146_097L).toInt()
    val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146_096) / 365
    val y = yoe + era * 400L
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    val d = doy - (153 * mp + 2) / 5 + 1
    val m = mp + (if (mp < 10) 3 else -9)
    val year = (y + if (m <= 2) 1 else 0).toInt()
    return Triple(year, m, d)
}

private fun pad2(v: Int): String = if (v < 10) "0$v" else "$v"

private fun pad4(v: Int): String = when {
    v < 10 -> "000$v"
    v < 100 -> "00$v"
    v < 1000 -> "0$v"
    else -> "$v"
}
