package dev.miyado.shogisupplement.analytics

import io.ktor.client.HttpClient
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.content.TextContent
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * PostHog の `/batch/` API へ匿名イベントを送信する [AnalyticsTransport] 実装。
 * すべてのイベントに Person Profile 無効化と GeoIP 無効化フラグを付与する。
 */
class PostHogAnalyticsTransport(
    private val apiKey: String,
    private val host: String,
    private val platform: String,
    private val appVersion: String,
    private val client: HttpClient,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
) : AnalyticsTransport {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun sendBatch(events: List<QueuedAnalyticsEvent>): Boolean {
        if (events.isEmpty()) return true
        val payload = buildBatchPayload(events)
        return try {
            val response = withTimeoutOrNull(timeoutMs) {
                client.post("${host.trimEnd('/')}/batch/") {
                    setBody(TextContent(payload, ContentType.Application.Json))
                }
            }
            response?.status?.isSuccess() == true
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            false
        }
    }

    internal fun buildBatchPayload(events: List<QueuedAnalyticsEvent>): String {
        val root = buildJsonObject {
            put("api_key", apiKey)
            put(
                "batch",
                buildJsonArray {
                    events.forEach { event ->
                        val customProps = runCatching {
                            json.decodeFromString<Map<String, String>>(event.propertiesJson)
                        }.getOrElse { emptyMap() }
                        add(
                            buildJsonObject {
                                // 応答を失って再送しても、受信側が同じIDの重複を除ける。
                                put("uuid", event.eventUuid)
                                put("event", event.eventName)
                                put("distinct_id", event.distinctId)
                                put("timestamp", event.timestampIso)
                                put(
                                    "properties",
                                    JsonObject(
                                        buildMap {
                                            customProps.forEach { (k, v) -> put(k, JsonPrimitive(v)) }
                                            put("\$process_person_profile", JsonPrimitive(false))
                                            put("\$geoip_disable", JsonPrimitive(true))
                                            put("platform", JsonPrimitive(platform))
                                            put("app_version", JsonPrimitive(appVersion))
                                        },
                                    ),
                                )
                            },
                        )
                    }
                },
            )
        }
        return json.encodeToString(JsonObject.serializer(), root)
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 5_000L
    }
}
