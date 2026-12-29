package dev.miyado.shogisupplement.supabase

import dev.miyado.shogisupplement.api.ApiHeaders
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.postgrest
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest

class AppVersionHeadersTest {
    @Test
    fun rpcCarriesPlatformAndBuildAlongsideTheSupabaseKey() = runTest {
        var sent: HttpRequestData? = null
        val client = createSupabaseClient("https://example.supabase.co", "key") {
            httpEngine = MockEngine { request ->
                sent = request
                respond("")
            }
            install(Postgrest)
            sendAppVersion("ios-dev", build = 28)
        }

        client.postgrest.rpc("save_stat_game")

        val headers = checkNotNull(sent).headers
        assertEquals(listOf("ios-dev"), headers.getAll(ApiHeaders.APP_PLATFORM))
        assertEquals(listOf("28"), headers.getAll(ApiHeaders.APP_BUILD))
        assertEquals("key", headers["apikey"])
        assertEquals("Bearer key", headers["Authorization"])
    }
}
