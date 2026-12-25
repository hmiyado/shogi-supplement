package dev.miyado.shogisupplement.announcement

import dev.miyado.shogisupplement.api.AnnouncementJson
import dev.miyado.shogisupplement.api.ApiHeaders
import dev.miyado.shogisupplement.policy.currentBuildNumber
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json

class AnnouncementApi(
    private val baseUrl: String,
    private val platform: String,
    private val client: HttpClient,
    private val build: Int = currentBuildNumber(),
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun fetch(): List<Announcement> {
        require(build in 1 until Int.MAX_VALUE)
        val body = withTimeoutOrNull(5_000) {
            val response = client.get("${baseUrl.trimEnd('/')}/v1/announcements") {
                header(ApiHeaders.APP_PLATFORM, platform)
                header(ApiHeaders.APP_BUILD, build.toString())
            }
            check(response.status == HttpStatusCode.OK)
            response.bodyAsText()
        } ?: error("Announcement timeout")
        return json.decodeFromString<List<AnnouncementJson>>(body).map {
            require(it.id.isNotBlank() && it.message.isNotBlank() && it.actionLabel.isNotBlank())
            require(Regex("""https://[A-Za-z0-9.-]+([/?#][^\s]*)?""").matches(it.actionUrl))
            Announcement(it.id, it.message, it.actionLabel, it.actionUrl)
        }
    }
}
