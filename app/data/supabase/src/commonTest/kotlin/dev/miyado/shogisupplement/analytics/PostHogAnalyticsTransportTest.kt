package dev.miyado.shogisupplement.analytics

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PostHogAnalyticsTransportTest {

    @Test
    fun sendsBatchWithPrivacyFlagsAndMetadata() = runTest {
        withContext(Dispatchers.Default) {
            var capturedUrl: String? = null
            var capturedBody: String? = null
            val engine = MockEngine { request ->
                capturedUrl = request.url.toString()
                capturedBody = request.body.toByteArray().decodeToString()
                respond(
                    content = """{"status":"Ok"}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            }
            val transport = PostHogAnalyticsTransport(
                apiKey = "phc_test_key",
                host = "https://us.i.posthog.com/",
                platform = "ios",
                appVersion = "1.26",
                client = HttpClient(engine),
            )

            val ok = transport.sendBatch(
                listOf(
                    QueuedAnalyticsEvent(
                        id = 1L,
                        eventUuid = "event-uuid",
                        eventName = "\$screen",
                        distinctId = "random-id-1",
                        propertiesJson = """{"${'$'}screen_name":"home"}""",
                        timestampIso = "2026-12-26T00:00:00Z",
                    ),
                ),
            )

            assertTrue(ok)
            assertEquals("https://us.i.posthog.com/batch/", capturedUrl)
            val root = Json.parseToJsonElement(requireNotNull(capturedBody)).jsonObject
            assertEquals("phc_test_key", root["api_key"]?.jsonPrimitive?.content)
            val event = root["batch"]!!.jsonArray.single().jsonObject
            assertEquals("event-uuid", event["uuid"]?.jsonPrimitive?.content)
            assertEquals("\$screen", event["event"]?.jsonPrimitive?.content)
            assertEquals("random-id-1", event["distinct_id"]?.jsonPrimitive?.content)
            val props = event["properties"]!!.jsonObject
            assertEquals("home", props["\$screen_name"]?.jsonPrimitive?.content)
            assertFalse(props["\$process_person_profile"]!!.jsonPrimitive.boolean)
            assertTrue(props["\$geoip_disable"]!!.jsonPrimitive.boolean)
            assertEquals("ios", props["platform"]?.jsonPrimitive?.content)
            assertEquals("1.26", props["app_version"]?.jsonPrimitive?.content)
        }
    }

    @Test
    fun returnsFalseOnHttpError() = runTest {
        withContext(Dispatchers.Default) {
            val engine = MockEngine {
                respond(
                    content = "error",
                    status = HttpStatusCode.InternalServerError,
                )
            }
            val transport = PostHogAnalyticsTransport(
                apiKey = "phc_test_key",
                host = "https://us.i.posthog.com",
                platform = "ios",
                appVersion = "1.26",
                client = HttpClient(engine),
            )

            val ok = transport.sendBatch(
                listOf(
                    QueuedAnalyticsEvent(
                        id = 1L,
                        eventUuid = "event-uuid",
                        eventName = "app_opened",
                        distinctId = "random-id-1",
                        propertiesJson = "{}",
                        timestampIso = "2026-12-26T00:00:00Z",
                    ),
                ),
            )

            assertFalse(ok)
        }
    }
}
