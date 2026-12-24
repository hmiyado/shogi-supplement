package dev.miyado.shogisupplement.engine

import dev.miyado.shogisupplement.blunder.Score
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails

class KuroganeStudyOutputTest {
    private val legal = setOf("7g7f", "2g2f", "5i6h")
    private val complete = """
        info depth 9 multipv 1 score cp 30 nodes 100 pv 7g7f
        info depth 9 multipv 2 score cp 20 nodes 100 pv 2g2f
        info depth 9 multipv 3 score cp 10 nodes 100 pv 5i6h
    """.trimIndent()

    @Test
    fun newBestMoveCanStandAloneAtTheNodeLimit() {
        val result = KuroganeStudyOutput.candidates(
            "$complete\ninfo depth 10 multipv 1 score cp 42 nodes 200 pv 2g2f\nbestmove 2g2f\n", legal,
        )
        assertEquals(Score.Cp(42), result.single().score)
    }

    @Test
    fun finalProofOverridesAnOlderCompleteIteration() {
        val result = KuroganeStudyOutput.candidates(
            "$complete\ninfo depth 10 multipv 1 score mate 5 mateverified nodes 200 pv 7g7f\nbestmove 7g7f", legal,
        )
        assertEquals(Score.Mate(5, verified = true), result.single().score)
    }

    @Test
    fun incompleteResultsStillRequireExactLegalRoot() {
        for (line in listOf("1 score cp 42 lowerbound", "2 score cp 42", "1 score cp 42 upperbound")) {
            assertFails {
                KuroganeStudyOutput.candidates("info depth 10 multipv $line nodes 200 pv 2g2f\nbestmove 2g2f", legal)
            }
        }
        assertFails { KuroganeStudyOutput.candidates("$complete\nbestmove 3c3d", legal) }
        val row = "info depth 9 multipv 1 score mate -4 nodes 200 pv 2g2f"
        val score = KuroganeStudyOutput.candidates("$row\nbestmove 2g2f", legal).single().score
        assertEquals(Score.Mate(-4, verified = false), score)
    }
}
