package dev.miyado.shogisupplement.board

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LegalOriginsTest {
    @Test
    fun originsMatchTheFullListOfLegalMovesThroughoutRealGames() {
        var compared = 0
        for (name in listOf("kiou_game1", "kiou_game2", "miyado_game1", "miyado_game2")) {
            val moves = checkNotNull(javaClass.getResource("/${name}_expected_usi.txt")).readText()
                .split(Regex("\\s+")).filter { it.isNotEmpty() }
            val board = ShogiBoard()
            for (usi in moves) {
                val legal = board.legalMoves()
                val byTarget = legal.filter { it.from != null }
                    .groupBy({ checkNotNull(board.pieceAt(it.from!!)).type to it.to }, { it.from!! })
                for (type in PieceType.entries) for (to in legal.map { it.to }.toSet()) {
                    assertEquals(byTarget[type to to].orEmpty().toSet(), board.legalOrigins(type, to).toSet())
                    compared++
                }
                board.push(ShogiMove.fromUsi(usi))
            }
        }
        assertTrue(compared > 10_000)
    }

    @Test
    fun pinnedPieceIsNotAnOrigin() {
        val board = ShogiBoard.fromSfen("4r3k/9/9/9/9/9/4G4/9/4K4 b - 1")
        assertEquals(emptyList(), board.legalOrigins(PieceType.GOLD, ShogiSquare(4, 7)))
        assertEquals(listOf(ShogiSquare(5, 7)), board.legalOrigins(PieceType.GOLD, ShogiSquare(5, 6)))
    }
}
