package dev.miyado.shogisupplement.db

import dev.miyado.shogisupplement.opening.OpeningClassifier

/** @property style 未分類は null。 */
data class OpeningStyleOption(val style: String?, val games: Int)

/**
 * @property opponentStyle 未分類は null。
 * @property winRate 決着局に占める自分の勝ちの割合（0〜1）。決着局がなければ null。
 */
data class OpeningWinRateRow(
    val opponentStyle: String?,
    val games: Int,
    val wins: Int,
    val losses: Int,
    val draws: Int,
    val unknown: Int,
    val winRate: Double?,
)

fun openingStyleOptions(stats: List<GameStats>): List<OpeningStyleOption> =
    stats.asSequence()
        .mapNotNull { it.toOpeningMatchup() }
        .groupingBy { it.style }
        .eachCount()
        .map { (style, games) -> OpeningStyleOption(style, games) }
        .sortedWith(
            compareByDescending<OpeningStyleOption> { it.games }
                .thenBy { it.style ?: OpeningClassifier.UNCLASSIFIED },
        )

/** @param selectedStyle null は未分類を選択する。 */
fun openingWinRateRows(stats: List<GameStats>, selectedStyle: String?): List<OpeningWinRateRow> =
    stats.asSequence()
        .mapNotNull { it.toOpeningMatchup() }
        .filter { it.style == selectedStyle }
        .groupBy { it.opponentStyle }
        .map { (opponentStyle, games) ->
            val results = games.groupingBy { it.result }.eachCount()
            val wins = results[Result.WIN] ?: 0
            val losses = results[Result.LOSS] ?: 0
            val decided = wins + losses
            OpeningWinRateRow(
                opponentStyle = opponentStyle,
                games = games.size,
                wins = wins,
                losses = losses,
                draws = results[Result.DRAW] ?: 0,
                unknown = results[Result.UNKNOWN] ?: 0,
                winRate = if (decided > 0) wins.toDouble() / decided else null,
            )
        }
        .sortedWith(
            compareByDescending<OpeningWinRateRow> { it.games }
                .thenBy { it.opponentStyle ?: OpeningClassifier.UNCLASSIFIED },
        )

private enum class Result { WIN, LOSS, DRAW, UNKNOWN }

private data class OpeningMatchup(val style: String?, val opponentStyle: String?, val result: Result)

private fun GameStats.toOpeningMatchup(): OpeningMatchup? {
    val (ownOpening, opponentOpening, opponentSide) = when (side) {
        "sente" -> Triple(black, white, "gote")
        "gote" -> Triple(white, black, "sente")
        else -> return null
    }
    val result = when {
        draw -> Result.DRAW
        winner == side -> Result.WIN
        winner == opponentSide -> Result.LOSS
        else -> Result.UNKNOWN
    }
    return OpeningMatchup(ownOpening.styleKey(), opponentOpening.styleKey(), result)
}

private fun OpeningStats?.styleKey(): String? =
    this?.style?.takeUnless { it == OpeningClassifier.UNCLASSIFIED }
