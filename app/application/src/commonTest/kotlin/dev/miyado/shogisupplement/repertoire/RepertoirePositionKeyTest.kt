package dev.miyado.shogisupplement.repertoire

import dev.miyado.shogisupplement.board.ShogiBoard
import dev.miyado.shogisupplement.board.ShogiMove
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RepertoirePositionKeyTest {

    @Test
    fun positionKeyEqualsExactPositionKeyOfSfen() {
        val boards = listOf(
            ShogiBoard(),
            ShogiBoard().also { it.push(ShogiMove.fromUsi("7g7f")) },
            ShogiBoard.fromSfen("4k4/9/9/9/9/9/9/9/4K4 w 2G3p 1"),
            ShogiBoard.fromSfen("lnsgkgsnl/1r5b1/ppppppppp/9/9/9/PPPPPPPPP/1B5R1/LNSGKGSNL w - 1"),
        )
        boards.forEach { board ->
            assertEquals(exactPositionKey(board.toSfen()), positionKey(board))
        }
    }

    @Test
    fun positionKeyAfterCapturesKeepsHandsAndPopRestoresStartKey() {
        val board = ShogiBoard()
        val startKey = positionKey(board)
        val usis = listOf("7g7f", "3c3d", "8h2b+", "3a2b")
        usis.forEach { board.push(ShogiMove.fromUsi(it)) }
        assertEquals(exactPositionKey(board.toSfen()), positionKey(board))
        assertTrue(positionKey(board).split(' ')[2] != "-")
        repeat(usis.size) { board.pop() }
        assertEquals(startKey, positionKey(board))
    }
}
