package dev.miyado.shogisupplement.server.worker

import dev.miyado.shogisupplement.api.AnnouncementJson
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.delay
import kotlin.test.Test
import kotlin.test.assertEquals

class AnnouncementRoutesTest {
    @Test fun anonymousAndBuildAware() = testApplication {
        val recorded = mutableListOf<String>()
        application {
            install(ContentNegotiation) { json() }
            routing {
                registerAnnouncementRoutes(
                    active = { platform, build ->
                        assertEquals("ios", platform)
                        assertEquals(24, build)
                        listOf(AnnouncementJson("1", "release", "X", "https://x.com/"))
                    },
                    recordFetch = { platform -> recorded += platform },
                )
            }
        }
        val path = "/v1/announcements"
        assertEquals(HttpStatusCode.BadRequest, client.get(path).status)
        for ((os, build) in listOf("web" to "24", "ios" to "0", "android" to "1.24")) {
            assertEquals(HttpStatusCode.BadRequest, client.get(path) {
                header("X-App-Platform", os)
                header("X-App-Build", build)
            }.status)
        }
        assertEquals(emptyList(), recorded)
        val result = client.get(path) {
            header("X-App-Platform", "ios")
            header("X-App-Build", 24)
        }
        assertEquals("no-store", result.headers["Cache-Control"])
        assertEquals("""[{"id":"1","message":"release","action_label":"X","action_url":"https://x.com/"}]""", result.bodyAsText())
        assertEquals(listOf("ios"), recorded)
    }

    @Test fun recordFetchFailureDoesNotBreakResponse() = testApplication {
        application {
            install(ContentNegotiation) { json() }
            routing {
                registerAnnouncementRoutes(
                    active = { _, _ -> listOf(AnnouncementJson("1", "release", "X", "https://x.com/")) },
                    recordFetch = { error("db unavailable") },
                )
            }
        }
        val result = client.get("/v1/announcements") {
            header("X-App-Platform", "android")
            header("X-App-Build", 26)
        }
        assertEquals(HttpStatusCode.OK, result.status)
        assertEquals("""[{"id":"1","message":"release","action_label":"X","action_url":"https://x.com/"}]""", result.bodyAsText())
    }

    @Test fun recordFetchTimeoutDoesNotBlockResponse() = testApplication {
        application {
            install(ContentNegotiation) { json() }
            routing {
                registerAnnouncementRoutes(
                    active = { _, _ -> listOf(AnnouncementJson("1", "release", "X", "https://x.com/")) },
                    recordFetch = { delay(10_000) },
                    recordFetchTimeoutMs = 50L,
                )
            }
        }
        val result = client.get("/v1/announcements") {
            header("X-App-Platform", "ios")
            header("X-App-Build", 26)
        }
        assertEquals(HttpStatusCode.OK, result.status)
        assertEquals("""[{"id":"1","message":"release","action_label":"X","action_url":"https://x.com/"}]""", result.bodyAsText())
    }
}
