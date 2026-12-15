package dev.miyado.shogisupplement.db

import dev.miyado.shogisupplement.opening.OpeningClassifier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OpeningWinRateTest {
    @Test
    fun selectsOwnStyleAndDeterminesWinsAndLossesForBothSides() {
        val stats = listOf(
            GameStats(side = "sente", winner = "sente", black = opening("A"), white = opening("B")),
            GameStats(side = "sente", winner = "gote", black = opening("A"), white = opening("B")),
            GameStats(side = "gote", winner = "gote", black = opening("C"), white = opening("A")),
            GameStats(side = "gote", winner = "sente", black = opening("D"), white = opening("A")),
            GameStats(side = "gote", winner = "gote", black = opening("A"), white = opening("B")),
        )

        assertEquals(listOf(OpeningStyleOption("A", 4), OpeningStyleOption("B", 1)), openingStyleOptions(stats))
        assertEquals(
            listOf(
                OpeningWinRateRow("B", 2, 1, 1, 0, 0, 0.5),
                OpeningWinRateRow("C", 1, 1, 0, 0, 0, 1.0),
                OpeningWinRateRow("D", 1, 0, 1, 0, 0, 0.0),
            ),
            openingWinRateRows(stats, "A"),
        )
    }

    @Test
    fun countsDrawsAndUnknownResultsWithoutIncludingThemInWinRate() {
        val game = GameStats(side = "sente", black = opening("A"), white = opening("B"))
        val stats = listOf(
            game.copy(winner = "sente"),
            game.copy(winner = "sente", draw = true),
            game,
            game.copy(winner = "unknown"),
            game.copy(white = opening("C"), draw = true),
        )

        assertEquals(
            listOf(
                OpeningWinRateRow("B", 4, 1, 0, 1, 2, 1.0),
                OpeningWinRateRow("C", 1, 0, 0, 1, 0, null),
            ),
            openingWinRateRows(stats, "A"),
        )
    }

    @Test
    fun groupsMissingAndExplicitlyUnclassifiedOpeningsUnderNullKeys() {
        val unclassified = opening(OpeningClassifier.UNCLASSIFIED)
        val stats = listOf(
            GameStats(side = "sente", winner = "sente", white = unclassified),
            GameStats(side = "gote", winner = "sente", white = unclassified),
            GameStats(side = "gote", winner = "gote", black = opening("B")),
        )

        assertEquals(listOf(OpeningStyleOption(null, 3)), openingStyleOptions(stats))
        assertEquals(
            listOf(
                OpeningWinRateRow(null, 2, 1, 1, 0, 0, 0.5),
                OpeningWinRateRow("B", 1, 1, 0, 0, 0, 1.0),
            ),
            openingWinRateRows(stats, null),
        )
    }

    @Test
    fun excludesGamesWithoutAKnownSide() {
        val game = GameStats(winner = "sente", black = opening("A"), white = opening("A"))
        val stats = listOf(game, game.copy(side = "unknown"), game.copy(side = "sente"))

        assertEquals(listOf(OpeningStyleOption("A", 1)), openingStyleOptions(stats))
        assertEquals(listOf(OpeningWinRateRow("A", 1, 1, 0, 0, 0, 1.0)), openingWinRateRows(stats, "A"))
    }

    @Test
    fun returnsEmptyListsForEmptyInputOrNoMatchingSelection() {
        assertTrue(openingStyleOptions(emptyList()).isEmpty())
        assertTrue(openingWinRateRows(emptyList(), null).isEmpty())
        val stats = listOf(GameStats(side = "sente", black = opening("A")))
        assertTrue(openingWinRateRows(stats, null).isEmpty())
        assertTrue(openingWinRateRows(stats, "B").isEmpty())
    }

    @Test
    fun sortsBothListsByCountThenByStyleRegardlessOfInputOrder() {
        val opponentPriority = GameStats(side = "sente", black = opening("Z"), white = opening("相掛かり"))
        val stats = listOf(
            opponentPriority,
            GameStats(side = "sente", black = opening("Z"), white = opening("矢倉")),
            GameStats(side = "sente", black = opening("Z")),
            GameStats(side = "sente", black = opening("Z"), white = opening("A")),
            opponentPriority,
            GameStats(side = "sente", black = opening("矢倉")),
            GameStats(side = "sente"),
            GameStats(side = "sente", black = opening("A")),
        )

        for (input in listOf(stats, stats.reversed())) {
            assertEquals(
                listOf(
                    OpeningStyleOption("Z", 5),
                    OpeningStyleOption("A", 1),
                    OpeningStyleOption(null, 1),
                    OpeningStyleOption("矢倉", 1),
                ),
                openingStyleOptions(input),
            )
            assertEquals(
                listOf("相掛かり", "A", null, "矢倉"),
                openingWinRateRows(input, "Z").map { it.opponentStyle },
            )
        }
    }

    private fun opening(style: String) = OpeningStats(style, castle = "", tags = emptyList())
}
