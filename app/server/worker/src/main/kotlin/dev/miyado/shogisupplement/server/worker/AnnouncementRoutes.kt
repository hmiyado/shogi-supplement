package dev.miyado.shogisupplement.server.worker

import dev.miyado.shogisupplement.api.AnnouncementJson
import dev.miyado.shogisupplement.api.ApiHeaders
import dev.miyado.shogisupplement.server.worker.repo.restUrl
import dev.miyado.shogisupplement.server.worker.repo.supabaseServiceRoleHeaders
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.server.application.call
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Routing
import io.ktor.server.routing.get
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

internal class AnnouncementRepository(
    private val client: HttpClient,
    private val url: String,
    private val key: String,
) {
    suspend fun active(platform: String, build: Int): List<AnnouncementJson> {
        val response = client.get(restUrl(url, "rpc/active_home_announcements")) {
            supabaseServiceRoleHeaders(key)
            parameter("p_platform", platform)
            parameter("p_build", build)
        }
        check(response.status == HttpStatusCode.OK)
        return response.body()
    }

    suspend fun recordFetch(platform: String) {
        val response = client.post(restUrl(url, "rpc/record_home_announcement_fetch")) {
            supabaseServiceRoleHeaders(key)
            contentType(ContentType.Application.Json)
            setBody(mapOf("p_platform" to platform))
        }
        check(response.status.isSuccess())
    }
}

internal fun Routing.registerAnnouncementRoutes(
    active: suspend (String, Int) -> List<AnnouncementJson>,
    recordFetch: suspend (String) -> Unit = {},
    recordFetchTimeoutMs: Long = 1_500L,
) {
    get("/v1/announcements") {
        call.response.header(HttpHeaders.CacheControl, "no-store")
        val platform = call.request.headers[ApiHeaders.APP_PLATFORM]
        val build = call.request.headers[ApiHeaders.APP_BUILD]?.toIntOrNull()
        if ((platform != "ios" && platform != "android") || build == null || build <= 0) {
            return@get call.respond(HttpStatusCode.BadRequest)
        }
        val items = active(platform, build)
        try {
            withTimeoutOrNull(recordFetchTimeoutMs) {
                recordFetch(platform)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 集計記録の失敗や遅延でお知らせ取得自体を落とさない。
        }
        call.respond(items)
    }
}
