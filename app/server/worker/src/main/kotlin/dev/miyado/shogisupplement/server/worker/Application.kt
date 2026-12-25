package dev.miyado.shogisupplement.server.worker

import dev.miyado.shogisupplement.api.ApiHeaders
import dev.miyado.shogisupplement.api.analysis.EngineMetaJson
import dev.miyado.shogisupplement.api.analysis.engineConditionName
import dev.miyado.shogisupplement.engine.EngineInvariants
import dev.miyado.shogisupplement.engine.IsolatedEngine
import dev.miyado.shogisupplement.engine.UsiEngineSubprocess
import dev.miyado.shogisupplement.server.worker.auth.FirebaseAppCheckVerifier
import dev.miyado.shogisupplement.server.worker.auth.GoTrueTransferSessionIssuer
import dev.miyado.shogisupplement.server.worker.auth.RemoteJwkSetProvider
import dev.miyado.shogisupplement.server.worker.auth.SupabaseJwtAuthVerifier
import dev.miyado.shogisupplement.server.worker.ratelimit.InMemoryIpRateLimiter
import dev.miyado.shogisupplement.server.worker.repo.SupabaseAnalysisJobRepository
import dev.miyado.shogisupplement.server.worker.repo.SupabaseAppUsageRepository
import dev.miyado.shogisupplement.server.worker.repo.SupabaseAppPolicyGate
import dev.miyado.shogisupplement.server.worker.repo.SupabaseBanRepository
import dev.miyado.shogisupplement.server.worker.repo.SupabaseStaticGameShareRepository
import dev.miyado.shogisupplement.server.worker.repo.SupabaseQuotaLimitRepository
import dev.miyado.shogisupplement.server.worker.repo.SupabaseTransferSecretRepository
import dev.miyado.shogisupplement.server.worker.repo.supabaseJson
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation as ClientContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.http.HttpHeaders
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpMethod
import io.ktor.server.plugins.cors.CORSConfig
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.response.respond
import io.ktor.server.routing.routing
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory

private val engineLog = LoggerFactory.getLogger(UsiEngineSubprocess::class.java)
private val applicationLog = LoggerFactory.getLogger("dev.miyado.shogisupplement.server.worker.Application")

fun main(args: Array<String>) {
    if (args.contentEquals(arrayOf("--backfill-stats-openings"))) {
        runStatsOpeningBackfill()
        return
    }
    if (args.contentEquals(arrayOf("--cleanup-game-shares"))) {
        runGameShareCleanup()
        return
    }
    val config = WorkerConfig.fromEnv()
    embeddedServer(Netty, port = config.port, host = "0.0.0.0") {
        module(config)
    }.start(wait = true)
}

// Why not ローカルのポートを固定する: 確認のたびに配信ポートが変わり、固定すると
// ポート違いのプリフライトが403になって原因がCORSだと分かりにくい。
/** Web版（docs/mypage.html）からのfetchを通すCORS設定。 */
fun CORSConfig.configureWebOrigins(allowLocalhost: Boolean) {
    allowHost("shogi-supplement.miyado.dev", schemes = listOf("https"))
    if (allowLocalhost) {
        allowOrigins { origin -> origin == "http://localhost" || origin.startsWith("http://localhost:") }
    }
    allowMethod(HttpMethod.Post)
    allowHeader(HttpHeaders.ContentType)
    allowHeader(HttpHeaders.Authorization)
    allowHeader(ApiHeaders.APP_CHECK)
    allowHeader(ApiHeaders.APP_PLATFORM)
    allowHeader(ApiHeaders.APP_BUILD)
}

fun Application.module(config: WorkerConfig) {
    install(ContentNegotiation) {
        json(Json { ignoreUnknownKeys = true })
    }
    // Web版（docs/mypage.html）からのfetchはブラウザのプリフライトで弾かれるため必須。
    install(CORS) { configureWebOrigins(allowLocalhost = config.allowLocalhostCors) }
    install(CallLogging)
    install(StatusPages) {
        exception<Throwable> { call, cause ->
            call.respond(HttpStatusCode.InternalServerError, maskedError(applicationLog, "unhandled exception", cause))
        }
    }

    // service_roleキーでのPostgRESTアクセス専用クライアント。
    val restClient = HttpClient(CIO) {
        install(ClientContentNegotiation) {
            json(supabaseJson)
        }
    }

    val banRepository = SupabaseBanRepository(restClient, config.supabaseUrl, config.supabaseServiceRoleKey)
    val quotaLimitRepository =
        SupabaseQuotaLimitRepository(restClient, config.supabaseUrl, config.supabaseServiceRoleKey)
    val analysisJobRepository =
        SupabaseAnalysisJobRepository(restClient, config.supabaseUrl, config.supabaseServiceRoleKey)
    val appPolicyGate = SupabaseAppPolicyGate(restClient, config.supabaseUrl, config.supabaseServiceRoleKey)
    val appUsageRepository =
        SupabaseAppUsageRepository(restClient, config.supabaseUrl, config.supabaseServiceRoleKey)

    val jwkSetProvider = RemoteJwkSetProvider(config.supabaseJwksUrl)
    val authVerifier = SupabaseJwtAuthVerifier(jwkSetProvider, issuer = config.supabaseJwtIssuer)

    // 空文字列（未設定）ならnull＝検証自体を無効化する（段階導入。WorkerConfig.firebaseProjectNumber参照）。
    val appCheckVerifier = config.firebaseProjectNumber.takeIf { it.isNotBlank() }?.let { projectNumber ->
        val appCheckJwkSetProvider = RemoteJwkSetProvider(FirebaseAppCheckVerifier.JWKS_URL)
        FirebaseAppCheckVerifier(appCheckJwkSetProvider, projectNumber = projectNumber)
    }

    val service = AnalysisService(
        authVerifier = authVerifier,
        appCheckVerifier = appCheckVerifier,
        banRepository = banRepository,
        quotaLimitRepository = quotaLimitRepository,
        analysisJobRepository = analysisJobRepository,
        appPolicyGate = appPolicyGate,
        appUsageRepository = appUsageRepository,
        engineFactory = {
            val engine = UsiEngineSubprocess.create(
                enginePath = config.enginePath,
                evalDir = config.engineEvalDir,
                logLifecycle = engineLog::info,
                logIo = engineLog::debug,
            )
            if (config.isolatePositions) IsolatedEngine(engine) else engine
        },
        engineMetaProvider = { multiPv ->
            EngineMetaJson(
                engineRev = config.engineRev,
                evalSha256 = config.evalSha256,
                nodes = EngineInvariants.NODES,
                threads = EngineInvariants.THREADS,
                multiPv = multiPv,
                usiHash = EngineInvariants.USI_HASH_MB,
                fvScale = EngineInvariants.FV_SCALE,
                conditionName = engineConditionName(
                    engineRev = config.engineRev,
                    evalSha256 = config.evalSha256,
                    nodes = EngineInvariants.NODES,
                    threads = EngineInvariants.THREADS,
                    multiPv = multiPv,
                    usiHash = EngineInvariants.USI_HASH_MB,
                    fvScale = EngineInvariants.FV_SCALE,
                ),
            )
        },
        // エンジン成果物だけでなく、結果を変えうる実行条件もキーへ含める。
        // nodes等が異なる条件の結果を、同じrev/evalの結果として返さないため。
        cacheKeyPrefix = buildString {
            append(config.engineRev)
            append('|').append(config.evalSha256)
            append("|nodes=").append(EngineInvariants.NODES)
            append("|threads=").append(EngineInvariants.THREADS)
            append("|multi_pv=").append(EngineInvariants.MULTI_PV)
            append("|usi_hash=").append(EngineInvariants.USI_HASH_MB)
            append("|fv_scale=").append(EngineInvariants.FV_SCALE)
        },
        legacyCacheKeyPrefixes = listOf(
            "${config.engineRev}|${config.evalSha256}",
            "",
        ),
        studyEngineProfile = config.studyEngine?.let { studyConfig ->
            studyConfig.verifyEvaluation()
            StudyEngineProfile(studyConfig) { selected ->
                val engine = UsiEngineSubprocess.create(
                    enginePath = selected.enginePath,
                    evalDir = selected.evalDir,
                    fvScale = selected.fvScale,
                    logLifecycle = engineLog::info,
                    logIo = engineLog::debug,
                )
                if (config.isolatePositions) IsolatedEngine(engine) else engine
            }
        },
        openKurogane = config.kurogane?.let { kurogane ->
            kurogane.verify();
            { openKurogane(kurogane) }
        },
        analysisWorkers = config.analysisWorkers,
        positionDailyLimit = config.analysisPositionDailyLimit,
        staleRunningTimeoutMs = config.staleRunningTimeoutMs,
    )

    val transferSecretRepository =
        SupabaseTransferSecretRepository(restClient, config.supabaseUrl, config.supabaseServiceRoleKey)
    // Postgrest（restClient）とは別の、GoTrue Admin API専用クライアント。
    // ContentNegotiationは同じsupabaseJson（encodeDefaults=trueでGoTrueへの既定値
    // フィールド欠落を防ぐ。TransferSessionIssuer参照）で揃える。
    val authClient = HttpClient(CIO) {
        install(ClientContentNegotiation) {
            json(supabaseJson)
        }
    }
    val transferSessionIssuer =
        GoTrueTransferSessionIssuer(authClient, config.supabaseUrl, config.supabaseServiceRoleKey)
    val transferRateLimiter = InMemoryIpRateLimiter(
        limit = config.transferRateLimitPerMinute,
        windowMs = 60_000,
    )
    val transferService = TransferService(
        transferSecretRepository = transferSecretRepository,
        sessionIssuer = transferSessionIssuer,
        rateLimiter = transferRateLimiter,
        appCheckVerifier = appCheckVerifier,
        appPolicyGate = appPolicyGate,
    )
    // PC上のローカルMCPサーバ向け（App Checkなし・レート制限上限5回/分）
    val mcpSessionRateLimiter = InMemoryIpRateLimiter(
        limit = config.transferRateLimitPerMinute.coerceAtMost(5),
        windowMs = 60_000,
    )
    val mcpSessionService = TransferService(
        transferSecretRepository = transferSecretRepository,
        sessionIssuer = transferSessionIssuer,
        rateLimiter = mcpSessionRateLimiter,
        appCheckVerifier = null,
        onSessionIssued = { userId -> appUsageRepository.record(userId, platform = "mcp", build = 1) },
    )

    val gameShareRepository =
        SupabaseStaticGameShareRepository(
            HttpClient(CIO) {
                install(ClientContentNegotiation) { json(supabaseJson) }
                install(io.ktor.client.plugins.HttpTimeout) { requestTimeoutMillis = 30_000 }
            },
            config.supabaseUrl, config.supabaseServiceRoleKey,
        )
    val gameShareService = GameShareService(
        repository = gameShareRepository,
        authVerifier = authVerifier,
        appCheckVerifier = appCheckVerifier,
        appPolicyGate = appPolicyGate,
    )

    routing {
        val announcementRepository = AnnouncementRepository(restClient, config.supabaseUrl, config.supabaseServiceRoleKey)
        registerAnnouncementRoutes(announcementRepository::active, announcementRepository::recordFetch)
        registerAnalysisRoutes(service)
        registerTransferRoutes(transferService)
        registerTransferRoutes(mcpSessionService, path = "/v1/mcp/session")
        registerGameShareRoutes(gameShareService)
    }
}
