package dev.miyado.shogisupplement.engine

import dev.miyado.shogisupplement.blunder.BlunderJudge
import dev.miyado.shogisupplement.blunder.BlunderType
import dev.miyado.shogisupplement.blunder.Score
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue

class KuroganeGameAnalyzerTest {
    @Test
    fun onlyOrdinarySwingsUseTheNewThresholds() {
        fun judge(before: Int, after: Int) =
            BlunderJudge.judge(Score.Cp(before), Score.Cp(after), version = AnalysisVersion.KUROGANE_V2).type
        assertEquals(null, judge(0, 374))
        assertEquals(BlunderType.EVAL_SWING, judge(0, 375))
        assertEquals(BlunderType.EVAL_SWING, judge(950, 1))
        assertEquals(null, judge(951, 1))
        assertEquals(BlunderType.EVAL_SWING, judge(-950, 1325))
        assertEquals(null, judge(-951, 1326))
        assertEquals(null, judge(500, 0))
        assertEquals(null, BlunderJudge.judge(Score.Cp(0), Score.Cp(375)).type)
        val version = AnalysisVersion.KUROGANE_V2
        assertEquals(null, BlunderJudge.judge(Score.Cp(0), Score.Cp(600), "7g7f", "7g7f", version).type)
        assertEquals(BlunderType.MATE_MISS, BlunderJudge.judge(Score.Mate(3), Score.Cp(0), version = version).type)
        assertEquals(BlunderType.SUDDEN_DEATH, BlunderJudge.judge(Score.Cp(0), Score.Mate(5), version = version).type)
    }

    @Test
    fun rejectsInconsistentSearchAndReleasesSession() {
        for (output in listOf("", "info depth 1 score cp 0 nodes 1 pv 7g7f\nbestmove 2g2f",
            "info depth 1 score cp 0 nodes 1 pv 3c3d\nbestmove 3c3d")) {
            var closed = false
            val analyzer = KuroganeGameAnalyzer { KuroganeGameAnalyzer.Session({ output }, { closed = true }) }
            assertFails { runBlocking { analyzer.analyzeGame(emptyList()) } }
            assertTrue(closed)
        }
    }

    @Test
    fun mateRequiresVerificationMarker() = runBlocking {
        val analyzer = KuroganeGameAnalyzer {
            KuroganeGameAnalyzer.Session({
                "info depth 5 multipv 1 score mate 3 mateverified nodes 33 pv 7g7f\n" +
                    "info depth 5 multipv 2 score mate 7 nodes 33 pv 2g2f\nbestmove 7g7f"
            }, {})
        }
        assertEquals(listOf(Score.Mate(3), Score.Mate(7, false)),
            analyzer.analyzeGame(emptyList()).positions.single().map { it.score })
    }
}
