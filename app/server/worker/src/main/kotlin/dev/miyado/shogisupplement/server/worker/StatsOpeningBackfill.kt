package dev.miyado.shogisupplement.server.worker

import dev.miyado.shogisupplement.db.classifyStatsOpening
import dev.miyado.shogisupplement.opening.OpeningClassifier
import dev.miyado.shogisupplement.server.worker.repo.restUrl
import dev.miyado.shogisupplement.server.worker.repo.supabaseJson
import dev.miyado.shogisupplement.server.worker.repo.supabaseServiceRoleHeaders
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

@Serializable
private data class PendingOpening(
    val owner: String, val hash: String, val revision: Long, val moves: JsonElement, val handicap: String?,
)

fun runStatsOpeningBackfill() = runBlocking {
    val base = requireNotNull(System.getenv("SUPABASE_URL"))
    val key = requireNotNull(System.getenv("SUPABASE_SERVICE_ROLE_KEY"))
    HttpClient(CIO) {
        install(HttpTimeout) { requestTimeoutMillis = 30_000 }
    }.use { client ->
        suspend fun rpc(name: String, args: JsonObject): String {
            val response = client.post(restUrl(base, "rpc/$name")) {
                supabaseServiceRoleHeaders(key)
                contentType(ContentType.Application.Json)
                setBody(args.toString())
            }
            check(response.status.value in 200..299) { "$name failed: ${response.status.value}" }
            return response.bodyAsText()
        }
        var updated = 0
        for (batch in 1..100) {
            val rows = supabaseJson.decodeFromString<List<PendingOpening>>(rpc("pending_stats_openings", buildJsonObject {
                put("p_classifier", OpeningClassifier.VERSION)
            }))
            if (rows.isEmpty()) break
            for (row in rows) {
                val moves = (row.moves as? JsonArray)?.map { (it as? JsonPrimitive)?.content.orEmpty() }.orEmpty()
                val (black, white) = classifyStatsOpening(moves, row.handicap == null || row.handicap == "平手")
                val saved = rpc("save_stats_opening", buildJsonObject {
                    put("p_owner", row.owner)
                    put("p_hash", row.hash)
                    put("p_revision", row.revision)
                    put("p_classifier", OpeningClassifier.VERSION)
                    put("p_black", supabaseJson.encodeToJsonElement(black))
                    put("p_white", supabaseJson.encodeToJsonElement(white))
                })
                if (saved.trim() == "true") updated++
            }
        }
        println("Opening records updated: $updated")
    }
}
