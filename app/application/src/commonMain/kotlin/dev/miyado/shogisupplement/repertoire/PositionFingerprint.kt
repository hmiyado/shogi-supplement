package dev.miyado.shogisupplement.repertoire

import dev.miyado.shogisupplement.board.PieceType
import dev.miyado.shogisupplement.board.ShogiBoard
import dev.miyado.shogisupplement.board.ShogiSquare
import dev.miyado.shogisupplement.board.Side

/** 盤面・手番・持ち駒から作る Zobrist 型の局面指紋（同一局面は手数によらず同じ値になる）。 */
object PositionFingerprint {
    private const val MAX_HAND_COUNT = 18
    private const val SQUARE_COUNT = 81
    private val random = SplitMix64(0x53686F6769000001UL.toLong())
    private val pieceKeys = Array(2) { Array(PieceType.entries.size) { LongArray(SQUARE_COUNT) { random.next() } } }
    private val handKeys = Array(2) { Array(PieceType.entries.size) { LongArray(MAX_HAND_COUNT + 1) { random.next() } } }
    private val turnKey = random.next()

    /** 盤面全体の指紋。先後両方の盤上駒・持ち駒と、後手番かどうかを含む。 */
    fun of(board: ShogiBoard): Long {
        var key = ofSide(board, Side.BLACK) xor ofSide(board, Side.WHITE)
        if (board.turn == Side.WHITE) key = key xor turnKey
        return key
    }

    /** [positionLabelKey] の scope ごとの一致と同値になる指紋（ハッシュ衝突を除く）。 */
    fun ofLabelScope(board: ShogiBoard, scope: PositionLabelScope): Long = when (scope) {
        PositionLabelScope.ALL -> ofSide(board, Side.BLACK) xor ofSide(board, Side.WHITE)
        PositionLabelScope.BLACK -> ofSide(board, Side.BLACK)
        PositionLabelScope.WHITE -> ofSide(board, Side.WHITE)
    }

    /** 指定した手番側の盤上駒と持ち駒のみを対象にした指紋。 */
    fun ofSide(board: ShogiBoard, side: Side): Long {
        var key = 0L
        val sideIndex = side.ordinal
        for (file in 1..9) {
            for (rank in 1..9) {
                val piece = board.pieceAt(ShogiSquare(file, rank)) ?: continue
                if (piece.side != side) continue
                key = key xor pieceKeys[sideIndex][piece.type.ordinal][(rank - 1) * 9 + (file - 1)]
            }
        }
        for ((type, count) in board.getHand(side)) {
            if (count > 0) key = key xor handKeys[sideIndex][type.ordinal][count]
        }
        return key
    }

    /** SFEN（"startpos" や "sfen " 接頭辞を含む）から局面指紋を求める。 */
    fun of(sfen: String): Long = of(ShogiBoard.fromSfen(normalizeRepertoireSfen(sfen)))
}

private class SplitMix64(private var state: Long) {
    fun next(): Long {
        state += GOLDEN_GAMMA
        var z = state
        z = (z xor (z ushr 30)) * MIX_MULTIPLIER_1
        z = (z xor (z ushr 27)) * MIX_MULTIPLIER_2
        return z xor (z ushr 31)
    }

    private companion object {
        val GOLDEN_GAMMA = 0x9E3779B97F4A7C15UL.toLong()
        val MIX_MULTIPLIER_1 = 0xBF58476D1CE4E5B9UL.toLong()
        val MIX_MULTIPLIER_2 = 0x94D049BB133111EBUL.toLong()
    }
}
