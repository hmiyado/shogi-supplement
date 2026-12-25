package dev.miyado.shogisupplement.db

import dev.miyado.shogisupplement.opening.OpeningClassifier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OpeningWinRateTest {
    @Test
    fun determinesOwnStyleAndResultForBothSides() {
        val games = listOf(
            GameStats(side = "sente", winner = "sente", black = opening("A"), white = opening("B")),
            GameStats(side = "sente", winner = "gote", black = opening("A"), white = opening("B")),
            GameStats(side = "gote", winner = "gote", black = opening("C"), white = opening("A")),
            GameStats(side = "gote", winner = "sente", black = opening("B"), white = opening("D")),
        ).games()

        assertEquals(
            listOf(
                OpeningWinRateRow("A", 3, 2, 1, 0, 0, 2.0 / 3, 0.75),
                OpeningWinRateRow("D", 1, 0, 1, 0, 0, 0.0, 0.25),
            ),
            games.openingWinRateRows(OpeningPerspective.OWN),
        )
        assertEquals(
            listOf(
                OpeningWinRateRow("B", 3, 1, 2, 0, 0, 1.0 / 3, 0.75),
                OpeningWinRateRow("C", 1, 1, 0, 0, 0, 1.0, 0.25),
            ),
            games.openingWinRateRows(OpeningPerspective.OPPONENT),
        )
    }

    @Test
    fun countsDrawsAndUnknownResultsWithoutIncludingThemInWinRate() {
        val game = GameStats(side = "sente", black = opening("A"), white = opening("B"))
        val games = listOf(
            game.copy(winner = "sente"),
            game.copy(winner = "sente", draw = true),
            game,
            game.copy(black = opening("C"), draw = true),
        ).games()

        assertEquals(
            listOf(
                OpeningWinRateRow("A", 3, 1, 0, 1, 1, 1.0, 0.75),
                OpeningWinRateRow("C", 1, 0, 0, 1, 0, null, 0.25),
            ),
            games.openingWinRateRows(OpeningPerspective.OWN),
        )
    }

    @Test
    fun groupsMissingAndExplicitlyUnclassifiedOpeningsTogether() {
        val games = listOf(
            GameStats(side = "sente", winner = "sente", black = opening(OpeningClassifier.UNCLASSIFIED)),
            GameStats(side = "sente", winner = "gote"),
        ).games()

        assertEquals(
            listOf(OpeningWinRateRow(null, 2, 1, 1, 0, 0, 0.5, 1.0)),
            games.openingWinRateRows(OpeningPerspective.OWN),
        )
    }

    @Test
    fun excludesGamesWithoutAKnownSide() {
        assertNull(GameStats(winner = "sente").toOpeningGame(null))
        assertNull(GameStats(side = "unknown").toOpeningGame(null))
        assertTrue(emptyList<OpeningGame>().openingWinRateRows(OpeningPerspective.OWN).isEmpty())
    }

    @Test
    fun sortsRowsByCountThenByStyleWithUnclassifiedLast() {
        val games = listOf("矢倉", null, "Z", null, "A", null, "Z").map {
            GameStats(side = "sente", black = it?.let { style -> opening(style) })
        }.games()

        for (input in listOf(games, games.reversed())) {
            assertEquals(
                listOf("Z", "A", "矢倉", null),
                input.openingWinRateRows(OpeningPerspective.OWN).map { it.style },
            )
        }
    }

    @Test
    fun matchesGamesHavingEverySelectedStyleOnEachSide() {
        val bougin = game(own = listOf("角換わり", "棒銀"), opponent = listOf("角換わり"))
        val koshikake = game(own = listOf("角換わり", "腰掛け銀"), opponent = listOf("角換わり", "腰掛け銀"))
        val games = listOf(bougin, koshikake)

        fun filtered(filter: OpeningGameFilter) = games.filter(filter::matches)
        assertEquals(games, filtered(OpeningGameFilter()))
        assertEquals(games, filtered(OpeningGameFilter(ownStyles = setOf("角換わり"))))
        assertEquals(listOf(koshikake), filtered(OpeningGameFilter(ownStyles = setOf("角換わり", "腰掛け銀"))))
        assertEquals(emptyList(), filtered(OpeningGameFilter(ownStyles = setOf("棒銀", "腰掛け銀"))))
        assertEquals(
            emptyList(),
            filtered(OpeningGameFilter(ownStyles = setOf("棒銀"), opponentStyles = setOf("腰掛け銀"))),
        )
    }

    @Test
    fun combinesSourceTimeControlAndSideAndCountsActiveAxes() {
        val game = game().copy(source = "wars", timeControl = "3分切れ負け", side = "gote")
        val filter = OpeningGameFilter(source = "wars", timeControl = "3分切れ負け", side = "gote")

        assertTrue(filter.matches(game))
        assertEquals(false, filter.matches(game.copy(source = "kiou")))
        assertEquals(false, filter.matches(game.copy(timeControl = null)))
        assertEquals(false, filter.matches(game.copy(side = "sente")))
        assertEquals(0, OpeningGameFilter().activeCount)
        assertEquals(4, filter.copy(ownStyles = setOf("棒銀", "矢倉")).activeCount)
    }

    @Test
    fun resolvesByoyomiOnlyWhenItsHeaderIsAvailable() {
        val stats = GameStats(side = "sente", time = "0分")

        assertEquals("1手30秒", stats.toOpeningGame("30秒")?.timeControl)
        assertEquals(TIME_CONTROL_OTHER, stats.toOpeningGame(null)?.timeControl)
        assertNull(stats.copy(time = null).toOpeningGame(null)?.timeControl)
    }

    @Test
    fun listsOnlyExistingFilterValuesInFixedOrder() {
        val games = listOf(
            game(own = listOf("棒銀", "矢倉")).copy(timeControl = TIME_CONTROL_OTHER),
            game(own = listOf("横歩取り", "棒銀")).copy(timeControl = "3分切れ負け"),
        )

        assertEquals(listOf("横歩取り", "矢倉", "棒銀"), games.distinctOpeningTags(OpeningPerspective.OWN))
        assertEquals(emptyList(), games.distinctOpeningTags(OpeningPerspective.OPPONENT))
        assertEquals(listOf("3分切れ負け", TIME_CONTROL_OTHER), games.distinctOpeningTimeControls())
    }

    private fun List<GameStats>.games() = mapNotNull { it.toOpeningGame(null) }

    private fun opening(style: String, tags: List<String> = emptyList()) = OpeningStats(style, castle = "", tags = tags)

    private fun game(own: List<String> = emptyList(), opponent: List<String> = emptyList()) = OpeningGame(
        own = opening("", own), opponent = opening("", opponent), result = OpeningGameResult.WIN, side = "sente",
    )
}
