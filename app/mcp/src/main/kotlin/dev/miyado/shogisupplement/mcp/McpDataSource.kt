package dev.miyado.shogisupplement.mcp

import dev.miyado.shogisupplement.api.transfer.TransferRequest
import dev.miyado.shogisupplement.api.transfer.TransferSessionJson
import dev.miyado.shogisupplement.crypto.PrivateEncCodec
import dev.miyado.shogisupplement.crypto.TransferCode
import dev.miyado.shogisupplement.crypto.TransferSecretKeys
import dev.miyado.shogisupplement.kifu.PrivateKifuFields
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

data class McpBlunder(
    val ply: Long,
    val side: String,
    val moveUsi: String,
    val bestUsi: String?,
    val lossWp: Double,
    val category: String,
    val verdict: String,
    val note: String,
    val problemType: String,
    val priority: Double,
)

data class McpGame(
    val id: String,
    val contentHash: String,
    val movesUsi: List<String>,
    val moveTimes: List<Int?>,
    val headers: Map<String, String>,
    val result: String?,
    val sourcePlace: String?,
    val userSide: String?,
    val moveCount: Int,
    val startedAt: String?,
    val createdAt: String?,
    val estimatedRating: Int?,
    val blunders: List<McpBlunder>,
    val privateFields: PrivateKifuFields?,
)

data class McpRatingDeclaration(
    val ratingService: String,
    val ratingRaw: Int?,
    val ratingRule: String,
    val declaredAt: String,
)

data class McpDrillAttempt(
    val attemptedAt: String,
    val userMoveUsi: String,
    val isCorrect: Boolean,
    val lossWp: Double?,
)

data class McpRepertoire(
    val id: String,
    val kind: String,
    val version: String,
    val payloadJson: String,
)

interface McpDataSource {
    suspend fun fetchGames(): List<McpGame>
    suspend fun fetchGameByHash(contentHash: String): McpGame?
    suspend fun fetchRatingDeclarations(): List<McpRatingDeclaration>
    suspend fun fetchDrillAttempts(): List<McpDrillAttempt>
    suspend fun fetchRepertoires(): List<McpRepertoire>
    /** ツール利用回数をベストエフォートで記録する（失敗してもツール応答を落とさない）。 */
    suspend fun recordToolUsage(toolName: String) {}
    fun close() {}
}

/**
 * 引き継ぎコードから `K_auth` / `K_enc` を導出し、`POST /v1/mcp/session` で取得した
 * Supabase セッションを使って RLS 保護された自分のデータだけを取得・ローカル復号する実装。
 * `K_enc` は外部へ一切送信しない。
 */
@OptIn(ExperimentalEncodingApi::class)
class SupabaseMcpDataSource(
    private val config: McpConfig,
    private val httpClient: HttpClient = HttpClient(CIO) {
        install(ContentNegotiation) {
            json(defaultJson)
        }
    },
) : McpDataSource {

    private var cachedSession: AuthSession? = null
    private var cachedKeys: DerivedKeys? = null

    private data class AuthSession(val accessToken: String, val userId: String)
    private data class DerivedKeys(val kAuthBase64: String, val kEnc: ByteArray)

    private suspend fun derivedKeys(): DerivedKeys {
        cachedKeys?.let { return it }
        val secrets = TransferCode.decodeSecrets(config.transferCode)
            ?: throw IllegalStateException("引き継ぎコードの形式またはチェックサムが不正です")
        val kAuth = TransferSecretKeys.deriveAuthKey(secrets.authSecret)
        val kEnc = TransferSecretKeys.deriveEncKey(secrets.encSecret)
        return DerivedKeys(Base64.encode(kAuth), kEnc).also { cachedKeys = it }
    }

    private suspend fun authenticate(forceRefresh: Boolean = false): AuthSession {
        if (!forceRefresh) cachedSession?.let { return it }
        val keys = derivedKeys()
        val response = httpClient.post("${config.apiBaseUrl}/v1/mcp/session") {
            contentType(ContentType.Application.Json)
            setBody(TransferRequest(kAuth = keys.kAuthBase64))
        }
        if (response.status != HttpStatusCode.OK) {
            throw IllegalStateException("MCPセッション取得に失敗しました (HTTP ${response.status.value})")
        }
        val sessionJson = response.body<TransferSessionJson>()
        val userId = extractJwtSub(sessionJson.accessToken)
            ?: throw IllegalStateException("アクセストークンからユーザーIDを取得できませんでした")
        return AuthSession(sessionJson.accessToken, userId).also { cachedSession = it }
    }

    private suspend fun <T> withAuthRetry(block: suspend (AuthSession) -> HttpResponse): String {
        val first = block(authenticate(forceRefresh = false))
        val response = if (first.status == HttpStatusCode.Unauthorized) {
            block(authenticate(forceRefresh = true))
        } else {
            first
        }
        if (response.status.value !in 200..299) {
            throw IllegalStateException("Supabase 読み取りエラー (HTTP ${response.status.value})")
        }
        return response.bodyAsText()
    }

    private suspend fun postgrestSelect(
        table: String,
        params: Map<String, String> = emptyMap(),
        rangeStart: Long? = null,
        rangeEnd: Long? = null,
    ): String = withAuthRetry<String> { session ->
        httpClient.get("${config.supabaseUrl}/rest/v1/$table") {
            header("apikey", config.supabaseAnonKey)
            header(HttpHeaders.Authorization, "Bearer ${session.accessToken}")
            header(HttpHeaders.Accept, "application/json")
            if (rangeStart != null && rangeEnd != null) {
                header("Range", "$rangeStart-$rangeEnd")
                header("Range-Unit", "items")
            }
            params.forEach { (k, v) -> parameter(k, v) }
        }
    }

    override suspend fun fetchGames(): List<McpGame> {
        val keys = derivedKeys()
        val rows = mutableListOf<RemoteGameRow>()
        var offset = 0L
        val pageSize = 200L
        while (true) {
            val body = postgrestSelect(
                table = "uploaded_games_current",
                params = mapOf(
                    "select" to "*",
                    "order" to "started_at.desc.nullslast,created_at.desc",
                ),
                rangeStart = offset,
                rangeEnd = offset + pageSize - 1,
            )
            val page = defaultJson.decodeFromString<List<RemoteGameRow>>(body)
            rows += page
            if (page.size < pageSize) break
            offset += pageSize
        }
        return rows.map { it.toMcpGame(keys.kEnc) }
    }

    override suspend fun fetchGameByHash(contentHash: String): McpGame? {
        val keys = derivedKeys()
        val body = postgrestSelect(
            table = "uploaded_games_current",
            params = mapOf(
                "select" to "*",
                "content_hash" to "eq.$contentHash",
                "limit" to "1",
            ),
        )
        val rows = defaultJson.decodeFromString<List<RemoteGameRow>>(body)
        return rows.firstOrNull()?.toMcpGame(keys.kEnc)
    }

    override suspend fun fetchRatingDeclarations(): List<McpRatingDeclaration> {
        val body = postgrestSelect(
            table = "rating_declarations",
            params = mapOf(
                "select" to "rating_service,rating_raw,rating_rule,declared_at",
                "order" to "declared_at.desc",
                "limit" to "100",
            ),
        )
        return defaultJson.decodeFromString<List<RemoteRatingRow>>(body).map {
            McpRatingDeclaration(
                ratingService = it.ratingService,
                ratingRaw = it.ratingRaw,
                ratingRule = it.ratingRule.orEmpty(),
                declaredAt = it.declaredAt,
            )
        }
    }

    override suspend fun fetchDrillAttempts(): List<McpDrillAttempt> {
        val rows = mutableListOf<RemoteDrillAttemptRow>()
        var offset = 0L
        val pageSize = 500L
        while (true) {
            val body = postgrestSelect(
                table = "drill_attempts",
                params = mapOf(
                    "select" to "attempted_at,user_move_usi,is_correct,loss_wp",
                    "order" to "attempted_at.desc",
                ),
                rangeStart = offset,
                rangeEnd = offset + pageSize - 1,
            )
            val page = defaultJson.decodeFromString<List<RemoteDrillAttemptRow>>(body)
            rows += page
            if (page.size < pageSize) break
            offset += pageSize
        }
        return rows.map {
            McpDrillAttempt(
                attemptedAt = it.attemptedAt,
                userMoveUsi = it.userMoveUsi,
                isCorrect = it.isCorrect,
                lossWp = it.lossWp,
            )
        }
    }

    override suspend fun fetchRepertoires(): List<McpRepertoire> {
        val session = authenticate()
        val keys = derivedKeys()
        val rows = mutableListOf<RemoteRepertoireRow>()
        var offset = 0L
        val pageSize = 500L
        while (true) {
            val body = postgrestSelect(
                table = "repertoire_entries",
                params = mapOf(
                    "select" to "id,kind,version,payload_enc",
                    "order" to "id.asc",
                ),
                rangeStart = offset,
                rangeEnd = offset + pageSize - 1,
            )
            val page = defaultJson.decodeFromString<List<RemoteRepertoireRow>>(body)
            rows += page
            if (page.size < pageSize) break
            offset += pageSize
        }
        return rows.mapNotNull { row ->
            val aad = "repertoire:v1:${session.userId}:${row.kind}:${row.id}".encodeToByteArray()
            val plaintext = runCatching {
                PrivateEncCodec.decryptBytes(keys.kEnc, Base64.decode(row.payloadEnc), aad).decodeToString()
            }.getOrNull() ?: return@mapNotNull null
            McpRepertoire(
                id = row.id,
                kind = row.kind,
                version = row.version,
                payloadJson = plaintext,
            )
        }
    }

    override suspend fun recordToolUsage(toolName: String) {
        runCatching {
            val session = authenticate(forceRefresh = false)
            httpClient.post("${config.supabaseUrl}/rest/v1/rpc/record_mcp_tool_usage") {
                header("apikey", config.supabaseAnonKey)
                header(HttpHeaders.Authorization, "Bearer ${session.accessToken}")
                contentType(ContentType.Application.Json)
                setBody(RecordMcpToolUsageRequest(toolName = toolName))
            }
        }
    }

    override fun close() {
        httpClient.close()
    }

    private suspend fun RemoteGameRow.toMcpGame(kEnc: ByteArray): McpGame {
        val privateFields = privateEnc?.let { enc ->
            runCatching {
                PrivateEncCodec.decrypt(kEnc, Base64.decode(enc), contentHash.encodeToByteArray())
            }.getOrNull()
        }
        return McpGame(
            id = id,
            contentHash = contentHash,
            movesUsi = movesUsi,
            moveTimes = moveTimes.orEmpty(),
            headers = headers.orEmpty(),
            result = result,
            sourcePlace = sourcePlace,
            userSide = side,
            moveCount = moveCount ?: movesUsi.size,
            startedAt = startedAt,
            createdAt = createdAt,
            estimatedRating = estimatedRating,
            blunders = analysisJson.orEmpty().map {
                McpBlunder(
                    ply = it.ply,
                    side = it.side,
                    moveUsi = it.moveUsi,
                    bestUsi = it.bestUsi,
                    lossWp = it.lossWp,
                    category = it.category,
                    verdict = it.verdict,
                    note = it.note,
                    problemType = it.problemType,
                    priority = it.priority,
                )
            },
            privateFields = privateFields,
        )
    }

    companion object {
        internal val defaultJson = Json { ignoreUnknownKeys = true }

        internal fun extractJwtSub(jwt: String): String? {
            val parts = jwt.split(".")
            if (parts.size < 2) return null
            val payloadPart = parts[1].replace('-', '+').replace('_', '/')
            val padded = payloadPart + "=".repeat((4 - payloadPart.length % 4) % 4)
            return runCatching {
                val decoded = Base64.decode(padded).decodeToString()
                defaultJson.parseToJsonElement(decoded).jsonObject["sub"]?.jsonPrimitive?.content
            }.getOrNull()
        }
    }
}

@Serializable
private data class RemoteGameRow(
    val id: String,
    @SerialName("content_hash") val contentHash: String,
    @SerialName("moves_usi") val movesUsi: List<String> = emptyList(),
    @SerialName("move_times") val moveTimes: List<Int?>? = null,
    val headers: Map<String, String>? = null,
    val result: String? = null,
    @SerialName("source_place") val sourcePlace: String? = null,
    val side: String? = null,
    @SerialName("private_enc") val privateEnc: String? = null,
    @SerialName("move_count") val moveCount: Int? = null,
    @SerialName("started_at") val startedAt: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("estimated_rating") val estimatedRating: Int? = null,
    @SerialName("analysis_json") val analysisJson: List<RemoteBlunderRow>? = null,
)

@Serializable
private data class RemoteBlunderRow(
    val ply: Long,
    val side: String,
    @SerialName("move_usi") val moveUsi: String,
    @SerialName("best_usi") val bestUsi: String? = null,
    @SerialName("loss_wp") val lossWp: Double,
    val category: String,
    val verdict: String,
    val note: String,
    @SerialName("problem_type") val problemType: String,
    val priority: Double,
)

@Serializable
private data class RemoteRatingRow(
    @SerialName("rating_service") val ratingService: String,
    @SerialName("rating_raw") val ratingRaw: Int? = null,
    @SerialName("rating_rule") val ratingRule: String? = null,
    @SerialName("declared_at") val declaredAt: String,
)

@Serializable
private data class RemoteDrillAttemptRow(
    @SerialName("attempted_at") val attemptedAt: String,
    @SerialName("user_move_usi") val userMoveUsi: String,
    @SerialName("is_correct") val isCorrect: Boolean,
    @SerialName("loss_wp") val lossWp: Double? = null,
)

@Serializable
private data class RemoteRepertoireRow(
    val id: String,
    val kind: String,
    val version: String,
    @SerialName("payload_enc") val payloadEnc: String,
)

@Serializable
private data class RecordMcpToolUsageRequest(
    @SerialName("p_tool_name") val toolName: String,
)
