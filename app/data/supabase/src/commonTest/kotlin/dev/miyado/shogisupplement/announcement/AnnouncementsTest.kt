package dev.miyado.shogisupplement.announcement

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AnnouncementsTest {
    @Test fun persistDismissalsAndPruneOnlyOnCompleteSuccess() = runTest {
        val first = Announcement("1", "a", "X", "https://x.com/")
        val second = first.copy(id = "2")
        var saved = setOf("old")
        var rows = listOf(first, second)
        var failed = false
        fun launch() = Announcements({ check(!failed); rows }, { saved }, { saved = it })
        val feed = launch()
        feed.refresh()
        assertEquals(emptySet(), saved)
        assertEquals(first, feed.visible.value)
        feed.dismiss("1")
        assertEquals(second, feed.visible.value)
        feed.dismiss("1")
        assertEquals(setOf("1"), saved)
        val next = launch()
        failed = true
        next.refresh()
        assertEquals(setOf("1"), saved)
        failed = false
        next.refresh()
        assertEquals(second, next.visible.value)
        next.dismiss("2")
        assertNull(next.visible.value)
        rows = listOf(second)
        next.refresh()
        assertEquals(setOf("2"), saved)
        rows = emptyList()
        next.refresh()
        assertEquals(emptySet(), saved)
    }

    @Test fun anonymousRequestAndInvalidResponses() = runTest {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            var status = HttpStatusCode.OK
            var body = """[{"id":"1","message":"news","action_label":"X","action_url":"https://x.com/"}]"""
            val client = HttpClient(MockEngine { req ->
                assertEquals("/v1/announcements", req.url.encodedPath)
                assertEquals("android", req.headers["X-App-Platform"])
                assertEquals("24", req.headers["X-App-Build"])
                assertNull(req.headers["Authorization"])
                respond(body, status)
            })
            val api = AnnouncementApi("https://example.org/", "android", client, 24)
            assertEquals("news", api.fetch().single().message)
            body = body.replace("https:", "javascript:")
            kotlin.test.assertFails { api.fetch() }
            status = HttpStatusCode.ServiceUnavailable
            body = "[]"
            kotlin.test.assertFails { api.fetch() }
            client.close()
        }
    }
}
