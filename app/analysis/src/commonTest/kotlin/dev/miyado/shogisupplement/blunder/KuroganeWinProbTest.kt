package dev.miyado.shogisupplement.blunder

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class KuroganeWinProbTest {
    @Test
    fun numericScoresUseTheStudyScale() {
        assertEquals(0.5, KuroganeWinProb.forMover(Score.Cp(0)))
        assertEquals(0.67716, KuroganeWinProb.forMover(Score.Cp(500))!!, 0.0001)
        assertEquals(0.32284, KuroganeWinProb.forMover(Score.Cp(-500))!!, 0.0001)
    }

    @Test
    fun onlyVerifiedDistancesBecomeProbabilities() {
        assertEquals(0.0, KuroganeWinProb.forMover(Score.Mate(0)))
        assertEquals(0.998, KuroganeWinProb.forMover(Score.Mate(1)))
        assertEquals(0.97, KuroganeWinProb.forMover(Score.Mate(15)))
        assertEquals(0.012, KuroganeWinProb.forMover(Score.Mate(-6)))
        assertNull(KuroganeWinProb.forMover(Score.Mate(5, verified = false)))
    }
}
