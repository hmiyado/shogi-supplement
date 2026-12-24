package dev.miyado.shogisupplement.blunder

import dev.miyado.shogisupplement.engine.AnalysisVersion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class VersionedWinProbTest {
    private val version = AnalysisVersion.read("""{"engine_id":"kurogane","analysis_version":2}""")

    @Test
    fun missingVersionKeepsExistingScaleAndUnknownVersionsAreNotGuessed() {
        assertEquals(AnalysisVersion.LEGACY, AnalysisVersion.read(null))
        assertEquals(AnalysisVersion.LEGACY, AnalysisVersion.read("""{"engine_rev":"c5d8d76"}"""))
        assertEquals(AnalysisVersion.KUROGANE_V2, version)
        for (raw in listOf("bad", """{"engine_id":"kurogane"}""", """{"engine_id":"kurogane","analysis_version":3}""")) {
            val unknown = AnalysisVersion.read(raw)
            assertEquals(AnalysisVersion.UNSUPPORTED, unknown)
            assertNull(PositionEvalDisplay.format(500, null, false, "wp", version = unknown))
        }
    }

    @Test
    fun savedScoresAreSenteRelativeAndTerminalUsesTurn() {
        fun pct(value: Int) = PositionEvalDisplay.EvalText.WinProbability(value)
        fun display(cp: Int?, mate: Int?, flip: Boolean, ply: Int = 0, verified: Boolean = true) =
            PositionEvalDisplay.format(cp, mate, flip, "wp", ply, verified, version)?.value
        assertEquals(pct(60), PositionEvalDisplay.format(500, null, false, "wp")?.value)
        assertEquals(pct(68), display(500, null, false))
        assertEquals(pct(32), display(500, null, true))
        assertEquals(pct(99), display(null, -5, true))
        assertEquals(pct(1), display(null, -5, false))
        assertEquals(pct(100), display(null, 0, false, 1))
        assertEquals(pct(0), display(null, 0, false, 0))
        assertEquals(PositionEvalDisplay.EvalText.Win(-5), display(null, -5, false, verified = false))
    }
}
