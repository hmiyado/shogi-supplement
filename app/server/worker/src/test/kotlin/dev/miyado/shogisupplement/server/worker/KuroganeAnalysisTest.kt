package dev.miyado.shogisupplement.server.worker

import dev.miyado.shogisupplement.api.analysis.AnalysisRequest
import dev.miyado.shogisupplement.api.analysis.AnalysisResultJson
import dev.miyado.shogisupplement.api.analysis.EngineMetaJson
import dev.miyado.shogisupplement.engine.KuroganeGameAnalyzer
import dev.miyado.shogisupplement.server.worker.fakes.FakeAnalysisJobRepository
import dev.miyado.shogisupplement.server.worker.fakes.FakeAuthVerifier
import dev.miyado.shogisupplement.server.worker.fakes.FakeBanRepository
import dev.miyado.shogisupplement.server.worker.fakes.FakeEngine
import dev.miyado.shogisupplement.server.worker.fakes.FakeQuotaLimitRepository
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull

class KuroganeAnalysisTest {
    private val legacy = FakeEngine()
    private val legacyMeta = EngineMetaJson("baseline", "b".repeat(64), 400_000, 1, 2, 128, 20)
    private val searches = AtomicInteger()
    private val request = AnalysisRequest(movesUsi = listOf("7g7f"), engineId = "kurogane")

    private fun session() = KuroganeGameAnalyzer.Session(
        search = { position, _ ->
            searches.incrementAndGet()
            val move = if ("moves" in position) "3c3d" else "7g7f"
            "info depth 1 multipv 1 score cp 10 nodes 5 pv $move\nbestmove $move"
        },
        close = {},
    )

    private fun service(open: (() -> KuroganeGameAnalyzer.Session)? = ::session) = AnalysisService(
        authVerifier = FakeAuthVerifier(mapOf("token" to "user")),
        banRepository = FakeBanRepository(),
        quotaLimitRepository = FakeQuotaLimitRepository(),
        analysisJobRepository = FakeAnalysisJobRepository(),
        engineFactory = { legacy },
        engineMetaProvider = { legacyMeta },
        cacheKeyPrefix = "baseline",
        openKurogane = open,
    )

    private suspend fun AnalysisService.result(request: AnalysisRequest): AnalysisResultJson {
        val lines = mutableListOf<String>()
        assertIs<AnalysisRequestOutcome.Stream>(handle("Bearer token", request)).emit { lines += it }
        return Json.decodeFromString(lines.last())
    }

    @Test
    fun `同じ棋譜でも指定したエンジンの結果だけを返す`() = runTest {
        val service = service()

        assertEquals(legacyMeta, service.result(request.copy(engineId = null)).engineMeta)
        val legacyCalls = legacy.analyzeCallCount
        val first = service.result(request)

        assertEquals("kurogane", first.engineMeta.engineId)
        assertEquals(2, first.engineMeta.analysisVersion)
        assertEquals(2, first.result.size)
        assertEquals(legacyCalls, legacy.analyzeCallCount)

        assertEquals(first, service.result(request))
        assertEquals(2, searches.get())
        assertEquals(legacyMeta, service.result(request.copy(engineId = null)).engineMeta)
    }

    @Test
    fun `用意のないエンジンの要求を従来のエンジンで代用しない`() = runTest {
        assertIs<AnalysisRequestOutcome.BadRequest>(service(open = null).handle("Bearer token", request))
        assertIs<AnalysisRequestOutcome.BadRequest>(service().handle("Bearer token", request.copy(engineId = "other")))
        assertEquals(0, legacy.analyzeCallCount)
    }

    @Test
    fun `設定は一式そろったときだけ有効になる`() {
        assertNull(KuroganeConfig.fromEnv { null })
        assertFailsWith<IllegalArgumentException> {
            KuroganeConfig.fromEnv(mapOf("KUROGANE_ENGINE_PATH" to "/kurogane")::get)
        }
    }

    @Test
    fun `来歴と違う成果物では起動しない`() {
        val directory = Files.createTempDirectory("kurogane-eval").toFile()
        directory.resolve("nn.bin").writeText("other")
        val rev = KuroganeGameAnalyzer.metadata.engineRev
        assertFailsWith<IllegalArgumentException> { KuroganeConfig("/kurogane", directory.path, "other").verify() }
        assertFailsWith<IllegalArgumentException> { KuroganeConfig("/kurogane", directory.path, rev).verify() }
        directory.deleteRecursively()
    }
}
