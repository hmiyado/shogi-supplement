package dev.miyado.shogisupplement.repertoire

import dev.miyado.shogisupplement.board.ShogiBoard
import dev.miyado.shogisupplement.board.ShogiMove
import dev.miyado.shogisupplement.board.Side
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class PositionFingerprintTest {

    private val initialSfen = "lnsgkgsnl/1r5b1/ppppppppp/9/9/9/PPPPPPPPP/1B5R1/LNSGKGSNL b - 1"

    private fun boardAfter(moves: List<String>): ShogiBoard {
        val board = ShogiBoard()
        moves.forEach { board.push(ShogiMove.fromUsi(it)) }
        return board
    }

    @Test
    fun `手順順が違っても同一局面なら同じ指紋になる`() {
        val a = boardAfter(listOf("7g7f", "3c3d", "2g2f"))
        val b = boardAfter(listOf("2g2f", "3c3d", "7g7f"))
        assertEquals(PositionFingerprint.of(a), PositionFingerprint.of(b))
    }

    @Test
    fun `盤面が同じでも手番が違えば指紋が異なる`() {
        val black = ShogiBoard.fromSfen(initialSfen)
        val white = ShogiBoard.fromSfen(initialSfen.replace(" b ", " w "))
        assertNotEquals(PositionFingerprint.of(black), PositionFingerprint.of(white))
    }

    @Test
    fun `持ち駒の枚数が違えば指紋が異なる`() {
        val one = PositionFingerprint.of(initialSfen.replace(" b - 1", " b P 1"))
        val two = PositionFingerprint.of(initialSfen.replace(" b - 1", " b 2P 1"))
        assertNotEquals(one, two)
    }

    @Test
    fun `後手の駒だけが違う場合は先手側の指紋は同じで後手側の指紋は異なる`() {
        val base = ShogiBoard.fromSfen(initialSfen)
        val whiteChanged = ShogiBoard.fromSfen(
            initialSfen.replace("/ppppppppp/", "/1pppppppp/"),
        )
        assertEquals(
            PositionFingerprint.ofSide(base, Side.BLACK),
            PositionFingerprint.ofSide(whiteChanged, Side.BLACK),
        )
        assertNotEquals(
            PositionFingerprint.ofSide(base, Side.WHITE),
            PositionFingerprint.ofSide(whiteChanged, Side.WHITE),
        )
    }

    @Test
    fun `startposとsfen接頭辞付きのSFENは平手初期局面と同じ指紋になる`() {
        val expected = PositionFingerprint.of(ShogiBoard())
        assertEquals(expected, PositionFingerprint.of("startpos"))
        assertEquals(expected, PositionFingerprint.of("sfen $initialSfen"))
    }

    @Test
    fun `ALLスコープの指紋は手番が違っても同じになる`() {
        val black = ShogiBoard.fromSfen(initialSfen)
        val white = ShogiBoard.fromSfen(initialSfen.replace(" b ", " w "))
        assertEquals(
            PositionFingerprint.ofLabelScope(black, PositionLabelScope.ALL),
            PositionFingerprint.ofLabelScope(white, PositionLabelScope.ALL),
        )
    }

    @Test
    fun `後手の駒だけが違う場合は先手スコープの指紋だけ同じになる`() {
        val base = ShogiBoard.fromSfen(initialSfen)
        val whiteChanged = ShogiBoard.fromSfen(initialSfen.replace("/ppppppppp/", "/1pppppppp/"))
        assertEquals(
            PositionFingerprint.ofLabelScope(base, PositionLabelScope.BLACK),
            PositionFingerprint.ofLabelScope(whiteChanged, PositionLabelScope.BLACK),
        )
        assertNotEquals(
            PositionFingerprint.ofLabelScope(base, PositionLabelScope.WHITE),
            PositionFingerprint.ofLabelScope(whiteChanged, PositionLabelScope.WHITE),
        )
        assertNotEquals(
            PositionFingerprint.ofLabelScope(base, PositionLabelScope.ALL),
            PositionFingerprint.ofLabelScope(whiteChanged, PositionLabelScope.ALL),
        )
    }
}
