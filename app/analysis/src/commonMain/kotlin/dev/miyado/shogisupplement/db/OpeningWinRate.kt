package dev.miyado.shogisupplement.db

import dev.miyado.shogisupplement.kifu.KifuSource
import dev.miyado.shogisupplement.opening.OpeningClassifier

enum class OpeningGameResult { WIN, LOSS, DRAW, UNKNOWN }

/** 自分から見た1局。戦型を判定できなかった側は null。 */
data class OpeningGame(
    val own: OpeningStats?,
    val opponent: OpeningStats?,
    val result: OpeningGameResult,
    val side: String,
    val source: String? = null,
    /** 絞り込みの値（[timeControlFilterValue]）。 */
    val timeControl: String? = null,
)

enum class OpeningPerspective {
    OWN,
    OPPONENT,
    ;

    val other: OpeningPerspective get() = if (this == OWN) OPPONENT else OWN
}

/**
 * @property style 代表の戦型。未分類は null。
 * @property winRate 決着局に占める自分の勝ちの割合（0〜1）。決着局がなければ null。
 * @property share 集計した全対局に占める割合（0〜1）。
 */
data class OpeningWinRateRow(
    val style: String?,
    val games: Int,
    val wins: Int,
    val losses: Int,
    val draws: Int,
    val unknown: Int,
    val winRate: Double?,
    val share: Double,
)

/** 指定した条件をすべて満たす対局に絞る。戦型は代表に限らず、成立したものすべてと照合する。 */
data class OpeningGameFilter(
    val ownStyles: Set<String> = emptySet(),
    val opponentStyles: Set<String> = emptySet(),
    val source: String? = null,
    val timeControl: String? = null,
    val side: String? = null,
) {
    val activeCount: Int
        get() = listOf(
            ownStyles.isNotEmpty(), opponentStyles.isNotEmpty(), source != null, timeControl != null, side != null,
        ).count { it }

    fun matches(game: OpeningGame): Boolean =
        game.tags(OpeningPerspective.OWN).containsAll(ownStyles) &&
            game.tags(OpeningPerspective.OPPONENT).containsAll(opponentStyles) &&
            (source == null || game.source == source) &&
            (timeControl == null || game.timeControl == timeControl) &&
            (side == null || game.side == side)
}

/**
 * @param byoyomiRaw KIF「秒読み」ヘッダの原文。同期する統計は秒読みを持たないため別に渡す。
 * @return 自分の先後が分からない対局は null。
 */
fun GameStats.toOpeningGame(byoyomiRaw: String?): OpeningGame? {
    val (own, opponent, opponentSide) = when (side) {
        "sente" -> Triple(black, white, "gote")
        "gote" -> Triple(white, black, "sente")
        else -> return null
    }
    return OpeningGame(
        own = own,
        opponent = opponent,
        result = when {
            draw -> OpeningGameResult.DRAW
            winner == side -> OpeningGameResult.WIN
            winner == opponentSide -> OpeningGameResult.LOSS
            else -> OpeningGameResult.UNKNOWN
        },
        side = side,
        source = source,
        timeControl = timeControlFilterValue(source, time, byoyomiRaw),
    )
}

fun List<OpeningGame>.openingWinRateRows(perspective: OpeningPerspective): List<OpeningWinRateRow> =
    groupBy { it.style(perspective) }
        .map { (style, games) ->
            val results = games.groupingBy { it.result }.eachCount()
            val wins = results[OpeningGameResult.WIN] ?: 0
            val losses = results[OpeningGameResult.LOSS] ?: 0
            val decided = wins + losses
            OpeningWinRateRow(
                style = style,
                games = games.size,
                wins = wins,
                losses = losses,
                draws = results[OpeningGameResult.DRAW] ?: 0,
                unknown = results[OpeningGameResult.UNKNOWN] ?: 0,
                winRate = if (decided > 0) wins.toDouble() / decided else null,
                share = games.size.toDouble() / size,
            )
        }
        .sortedWith(
            compareBy<OpeningWinRateRow> { it.style == null }
                .thenByDescending { it.games }
                .thenBy { it.style },
        )

fun OpeningGame.style(perspective: OpeningPerspective): String? =
    opening(perspective)?.style?.takeUnless { it == OpeningClassifier.UNCLASSIFIED }

fun List<OpeningGame>.distinctOpeningTags(perspective: OpeningPerspective): List<String> =
    flatMap { it.tags(perspective) }.inOpeningOrder()

fun List<OpeningGame>.distinctOpeningSources(): List<String> {
    val present = mapNotNull { it.source }.toSet()
    return KifuSource.entries.map { it.wireValue }.filter { it in present }
}

fun List<OpeningGame>.distinctOpeningTimeControls(): List<String> =
    mapNotNull { it.timeControl }.inTimeControlOrder()

private fun OpeningGame.opening(perspective: OpeningPerspective): OpeningStats? =
    if (perspective == OpeningPerspective.OWN) own else opponent

private fun OpeningGame.tags(perspective: OpeningPerspective): List<String> =
    opening(perspective)?.tags.orEmpty()
