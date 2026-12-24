package dev.miyado.shogisupplement.blunder

import kotlin.math.abs
import kotlin.math.exp

/** Kurogane の表示用。未検証の詰みは手数を信用できないため従来の勝敗ラベルに任せる。 */
object KuroganeWinProb {
    fun forMover(score: Score): Double? = when (score) {
        is Score.Cp -> 1.0 / (1.0 + exp(-score.value.toDouble() / 675.0))
        is Score.Mate -> when {
            !score.verified -> null
            score.plies == 0 -> 0.0
            else -> {
                val loss = (abs(score.plies.toDouble()) * 0.002).coerceAtMost(0.5)
                if (score.plies > 0) 1.0 - loss else loss
            }
        }
    }
}
