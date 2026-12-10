package dev.miyado.shogisupplement.ui.common

import org.jetbrains.compose.resources.stringResource
import dev.miyado.shogisupplement.ui.generated.resources.*

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import org.jetbrains.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.miyado.shogisupplement.board.EditorPieceLocation
import dev.miyado.shogisupplement.board.Side
import dev.miyado.shogisupplement.board.PieceType
import dev.miyado.shogisupplement.board.ShogiSquare
import dev.miyado.shogisupplement.ui.theme.BoardStyle
import dev.miyado.shogisupplement.ui.theme.IbmPlexMonoFamily
import dev.miyado.shogisupplement.ui.theme.LightInk
import dev.miyado.shogisupplement.ui.theme.LocalBoardStyle
import dev.miyado.shogisupplement.ui.theme.LocalIsDarkTheme
import dev.miyado.shogisupplement.ui.theme.ShogiTheme
import dev.miyado.shogisupplement.ui.theme.shogiColors

// ─── データモデル ─────────────────────────────────────────────────────────────

/**
 * 盤面上の1コマ。
 * @param pieceChar 大文字の駒種記号 (P/L/N/S/G/B/R/K)
 * @param promoted  成り駒かどうか
 * @param isBlack   先手かどうか
 */
data class SfenPiece(
    val pieceChar: Char,
    val promoted: Boolean,
    val isBlack: Boolean,
)

/**
 * SFEN 文字列をパースした局面状態。
 *
 * @param boardPieces (file 1-9, rank 1-9) → SfenPiece のマップ
 * @param isBlackTurn 先手番かどうか
 * @param blackHand   先手の持ち駒 (大文字記号 → 枚数)
 * @param whiteHand   後手の持ち駒 (大文字記号 → 枚数)
 * @param moveNumber  手数
 */
data class SfenPosition(
    val boardPieces: Map<Pair<Int, Int>, SfenPiece>,
    val isBlackTurn: Boolean,
    val blackHand: Map<Char, Int>,
    val whiteHand: Map<Char, Int>,
    val moveNumber: Int,
) {
    companion object {

        private val PIECE_CHARS = setOf('P', 'L', 'N', 'S', 'G', 'B', 'R', 'K')

        /**
         * SFEN 文字列をパースする。
         * 例: "lnsgkgsnl/1r5b1/ppppppppp/9/9/9/PPPPPPPPP/1B5R1/LNSGKGSNL b - 1"
         */
        fun parse(sfen: String): SfenPosition {
            val parts = sfen.trim().split(" ")
            if (parts.size < 4) {
                return empty()
            }

            val boardStr = parts[0]
            val turnChar = parts[1]
            val handStr = parts[2]
            val moveNum = parts[3].toIntOrNull() ?: 1

            // ── 盤面パース ──────────────────────────────────────────────────
            val pieces = mutableMapOf<Pair<Int, Int>, SfenPiece>()
            val ranks = boardStr.split("/")
            for ((rankIdx, rankStr) in ranks.withIndex()) {
                val rank = rankIdx + 1 // rank 1..9
                var file = 9           // file 9..1 (left to right in SFEN)
                var i = 0
                while (i < rankStr.length && file >= 1) {
                    val c = rankStr[i]
                    when {
                        c == '+' -> {
                            // 成り駒: 次の文字が駒種記号
                            i++
                            if (i < rankStr.length) {
                                val nc = rankStr[i]
                                val isBlack = nc.isUpperCase()
                                val pc = nc.uppercaseChar()
                                if (pc in PIECE_CHARS) {
                                    pieces[file to rank] = SfenPiece(pc, promoted = true, isBlack = isBlack)
                                }
                                file--
                            }
                        }
                        c.isDigit() -> {
                            // 空きマス
                            file -= c.digitToInt()
                        }
                        c.uppercaseChar() in PIECE_CHARS -> {
                            val isBlack = c.isUpperCase()
                            pieces[file to rank] = SfenPiece(c.uppercaseChar(), promoted = false, isBlack = isBlack)
                            file--
                        }
                        else -> { /* 不明文字は無視 */ }
                    }
                    i++
                }
            }

            // ── 手番 ───────────────────────────────────────────────────────
            val isBlackTurn = turnChar == "b"

            // ── 持ち駒パース ───────────────────────────────────────────────
            val blackHand = mutableMapOf<Char, Int>()
            val whiteHand = mutableMapOf<Char, Int>()
            if (handStr != "-") {
                var pendingCount = 0
                for (c in handStr) {
                    when {
                        c.isDigit() -> pendingCount = pendingCount * 10 + c.digitToInt()
                        c.uppercaseChar() in PIECE_CHARS -> {
                            val cnt = if (pendingCount > 0) pendingCount else 1
                            pendingCount = 0
                            val pc = c.uppercaseChar()
                            if (c.isUpperCase()) {
                                blackHand[pc] = (blackHand[pc] ?: 0) + cnt
                            } else {
                                whiteHand[pc] = (whiteHand[pc] ?: 0) + cnt
                            }
                        }
                    }
                }
            }

            return SfenPosition(pieces, isBlackTurn, blackHand, whiteHand, moveNum)
        }

        fun empty(): SfenPosition = SfenPosition(emptyMap(), true, emptyMap(), emptyMap(), 1)
    }
}

// ─── 駒表示ヘルパー ──────────────────────────────────────────────────────────

/** 駒種記号と成りフラグから表示用漢字を返す。ノーマル表示では先手を「玉」・後手を「王」に区別する。 */
private fun pieceKanji(
    pieceChar: Char,
    promoted: Boolean,
    isBlack: Boolean = true,
    distinguishKing: Boolean = false,
): String = when {
    pieceChar == 'K' -> if (distinguishKing && isBlack) "玉" else "王"
    promoted -> when (pieceChar) {
        'R' -> "龍"
        'B' -> "馬"
        'G' -> "金" // 金は成りなし（念のため）
        'S' -> "全"
        'N' -> "圭"
        'L' -> "杏"
        'P' -> "と"
        else -> "?"
    }
    else -> when (pieceChar) {
        'R' -> "飛"
        'B' -> "角"
        'G' -> "金"
        'S' -> "銀"
        'N' -> "桂"
        'L' -> "香"
        'P' -> "歩"
        else -> "?"
    }
}

/** SFEN 駒文字（大文字）→ PieceType（持ち駒タップ用）。 */
private fun charToPieceType(c: Char): PieceType? = when (c) {
    'P' -> PieceType.PAWN
    'L' -> PieceType.LANCE
    'N' -> PieceType.KNIGHT
    'S' -> PieceType.SILVER
    'G' -> PieceType.GOLD
    'B' -> PieceType.BISHOP
    'R' -> PieceType.ROOK
    else -> null
}

// ─── 共通ヘルパ ───────────────────────────────────────────────────────────────

// 座標ラベル（1-9・一〜九）と盤の間の余白を2dpに詰める。ラベル帯は cellSize に依存しない
// 固定トラック幅（CoordinateLabelTrack）を確保し、盤との間に CoordinateLabelGap だけ空ける。
val CoordinateLabelTrack = 18.dp
val CoordinateLabelGap = 2.dp

/**
 * 盤の大きさの基準にする高さ。アプリのルート（safe areaを引いた後・Scaffoldより外）で与える。
 * 画面ごとの残り高さを基準にすると、トップバーの厚みの差だけ盤の大きさが画面間でずれる。
 */
val LocalBoardBaseHeight = staticCompositionLocalOf<Dp?> { null }

/**
 * 盤に割り当てる高さの上限。下部safe areaはスクロール本文へ開放するため、そのぶん盤側へ還元する。
 */
@Composable
fun boardMaxHeight(): Dp {
    val density = LocalDensity.current
    val base = LocalBoardBaseHeight.current ?: with(density) {
        LocalWindowInfo.current.containerSize.height.toDp()
    }
    val bottomInset = with(density) { scaffoldContentInsets().getBottom(density).toDp() }
    return base * BoardHeightFraction + bottomInset
}

private const val BoardHeightFraction = 0.46f

/** reportとdrillで共有する盤サイズを、座標ラベル帯・盤・持ち駒行から計算する。 */
fun computeBoardCellSize(maxWidth: Dp, maxHeight: Dp): Dp {
    val labelBudget = CoordinateLabelTrack + CoordinateLabelGap
    val fromWidth = ((maxWidth - labelBudget) / 9).coerceAtMost(44.dp)
    val fromHeight: Dp = if (maxHeight < 2000.dp) {
        (maxHeight - 8.dp - labelBudget) / 11
    } else {
        fromWidth
    }
    return minOf(fromWidth, fromHeight)
}

// ─── Composable ──────────────────────────────────────────────────────────────

data class BoardEditorActions(
    val selectedHandSide: Side?,
    val onHandSelected: (Side, PieceType) -> Unit,
    val onHandRegionTapped: (Side) -> Unit,
)

@Composable
fun ShogiBoardView(
    sfen: String,
    modifier: Modifier = Modifier,
    flip: Boolean = false,
    lastMoveDest: Pair<Int, Int>? = null,
    selectedFrom: ShogiSquare? = null,
    selectedDropType: PieceType? = null,
    legalDestinations: Set<ShogiSquare> = emptySet(),
    onSquareTapped: ((ShogiSquare) -> Unit)? = null,
    onHandPieceTapped: ((PieceType) -> Unit)? = null,
    editorActions: BoardEditorActions? = null,
    leadingSideSlot: (@Composable (boardGridHeight: Dp, availableWidth: Dp) -> Unit)? = null,
) {
    val position = remember(sfen) { SfenPosition.parse(sfen) }
    ShogiBoardContent(
        position = position,
        modifier = modifier,
        flip = flip,
        lastMoveDest = lastMoveDest,
        selectedFrom = selectedFrom,
        selectedDropType = selectedDropType,
        legalDestinations = legalDestinations,
        onSquareTapped = onSquareTapped,
        onHandPieceTapped = onHandPieceTapped,
        editorActions = editorActions,
        leadingSideSlot = leadingSideSlot,
    )
}

@Composable
private fun ShogiBoardContent(
    position: SfenPosition,
    modifier: Modifier = Modifier,
    flip: Boolean = false,
    lastMoveDest: Pair<Int, Int>? = null,
    selectedFrom: ShogiSquare? = null,
    selectedDropType: PieceType? = null,
    legalDestinations: Set<ShogiSquare> = emptySet(),
    onSquareTapped: ((ShogiSquare) -> Unit)? = null,
    onHandPieceTapped: ((PieceType) -> Unit)? = null,
    editorActions: BoardEditorActions? = null,
    leadingSideSlot: (@Composable (boardGridHeight: Dp, availableWidth: Dp) -> Unit)? = null,
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        TopBottomBoardLayout(
                position = position,
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                flip = flip,
                lastMoveDest = lastMoveDest,
                selectedFrom = selectedFrom,
                selectedDropType = selectedDropType,
                legalDestinations = legalDestinations,
                onSquareTapped = onSquareTapped,
                onHandPieceTapped = onHandPieceTapped,
                editorActions = editorActions,
                leadingSideSlot = leadingSideSlot,
        )
    }
}

@Composable
private fun TopBottomBoardLayout(
    position: SfenPosition,
    maxWidth: Dp,
    maxHeight: Dp,
    flip: Boolean,
    lastMoveDest: Pair<Int, Int>?,
    selectedFrom: ShogiSquare?,
    selectedDropType: PieceType?,
    legalDestinations: Set<ShogiSquare>,
    onSquareTapped: ((ShogiSquare) -> Unit)?,
    onHandPieceTapped: ((PieceType) -> Unit)?,
    editorActions: BoardEditorActions?,
    leadingSideSlot: (@Composable (boardGridHeight: Dp, availableWidth: Dp) -> Unit)? = null,
) {
    val isRich = LocalBoardStyle.current != BoardStyle.SIMPLE
    val frameExtra = if (isRich) RichBoardFramePadding * 2 else 0.dp
    // ノーマル時は盤外枠＋上下駒台のパディング分を高さ予算から差し引き、boardMaxHeight内に収める。
    val richVerticalExtra = if (isRich) frameExtra + 10.dp else 0.dp
    val showLeadingSlot = leadingSideSlot != null && maxWidth >= 280.dp
    val leadingSlotWidth = 28.dp
    val leadingReserve = if (showLeadingSlot) leadingSlotWidth + 18.dp else 0.dp
    val cellSize: Dp = computeBoardCellSize(maxWidth - frameExtra - leadingReserve, maxHeight - richVerticalExtra)
    val boardWidth = cellSize * 9 + frameExtra + CoordinateLabelTrack + CoordinateLabelGap
    val boardGridHeight = cellSize * 9 + frameExtra
    val topHandHeight = if (isRich) richHandSlotHeight(cellSize) + 6.dp else cellSize + 4.dp
    val slotTopOffset = topHandHeight + CoordinateLabelTrack + CoordinateLabelGap

    @Composable
    fun BoardColumn() {
        Column(
            modifier = Modifier.width(boardWidth),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 上部: flip=false → 後手持駒、flip=true → 先手持駒
            HandRow(
                hand = if (flip) position.blackHand else position.whiteHand,
                isBlack = flip,
                isCurrentTurn = editorActions != null || if (flip) position.isBlackTurn else !position.isBlackTurn,
                selectedDropType = if (editorActions != null) {
                    selectedDropType.takeIf { editorActions.selectedHandSide == if (flip) Side.BLACK else Side.WHITE }
                } else if ((if (flip) position.isBlackTurn else !position.isBlackTurn)) selectedDropType else null,
                cellSize = cellSize,
                onHandPieceTapped = editorActions?.let { actions ->
                    { type -> actions.onHandSelected(if (flip) Side.BLACK else Side.WHITE, type) }
                } ?: onHandPieceTapped,
                onRegionTapped = editorActions?.let { actions ->
                    { actions.onHandRegionTapped(if (flip) Side.BLACK else Side.WHITE) }
                },
            )

            // ── 盤面 ─────────────────────────────────────────────────────
            BoardGrid(
                pieces = position.boardPieces,
                cellSize = cellSize,
                flip = flip,
                lastMoveDest = lastMoveDest,
                selectedFrom = selectedFrom,
                legalDestinations = legalDestinations,
                onSquareTapped = onSquareTapped,
            )

            // 下部: flip=false → 先手持駒、flip=true → 後手持駒
            HandRow(
                hand = if (flip) position.whiteHand else position.blackHand,
                isBlack = !flip,
                isCurrentTurn = editorActions != null || if (flip) !position.isBlackTurn else position.isBlackTurn,
                selectedDropType = if (editorActions != null) {
                    selectedDropType.takeIf { editorActions.selectedHandSide == if (!flip) Side.BLACK else Side.WHITE }
                } else if ((if (flip) !position.isBlackTurn else position.isBlackTurn)) selectedDropType else null,
                cellSize = cellSize,
                onHandPieceTapped = editorActions?.let { actions ->
                    { type -> actions.onHandSelected(if (!flip) Side.BLACK else Side.WHITE, type) }
                } ?: onHandPieceTapped,
                onRegionTapped = editorActions?.let { actions ->
                    { actions.onHandRegionTapped(if (!flip) Side.BLACK else Side.WHITE) }
                },
            )
        }
    }

    if (showLeadingSlot) {
        val slotWidth = leadingSlotWidth
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = 6.dp),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .padding(top = slotTopOffset)
                    .width(slotWidth)
                    .height(boardGridHeight),
            ) {
                leadingSideSlot(boardGridHeight, slotWidth)
            }
            Spacer(Modifier.width(6.dp))
            BoardColumn()
        }
    } else {
        // 盤を水平中央に寄せる
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            BoardColumn()
        }
    }
}

@Composable
private fun SidesHandColumn(
    hand: Map<Char, Int>,
    isBlack: Boolean,
    isCurrentTurn: Boolean,
    selectedDropType: PieceType?,
    cellSize: Dp,
    columnWidth: Dp,
    stackFromBottom: Boolean,
    onHandPieceTapped: ((PieceType) -> Unit)?,
) {
    val handOrder = listOf('R', 'B', 'G', 'S', 'N', 'L', 'P')
    val handItems = handOrder.mapNotNull { pc -> (hand[pc] ?: 0).takeIf { it > 0 }?.let { pc to it } }
    val shogiColors = MaterialTheme.shogiColors

    Column(
        modifier = Modifier
            .width(columnWidth)
            .wrapContentHeight(),
        verticalArrangement = if (stackFromBottom) {
            androidx.compose.foundation.layout.Arrangement.Bottom
        } else {
            androidx.compose.foundation.layout.Arrangement.Top
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 枚数バッジ・縦書き対局者ラベル用のオプションslot（今のところ未使用。将来拡張用）。
        for ((pc, cnt) in handItems) {
            val pt = charToPieceType(pc)
            val kanji = pieceKanji(pc, promoted = false)
            val label = if (cnt > 1) "$kanji×$cnt" else kanji
            val isSelectedPiece = pt != null && selectedDropType == pt && isCurrentTurn
            Box(
                modifier = Modifier
                    .padding(vertical = 1.dp)
                    .widthIn(min = cellSize * 0.9f)
                    .height(cellSize * 0.7f)
                    .border(
                        if (isSelectedPiece) 1.dp else 0.5.dp,
                        if (isSelectedPiece) shogiColors.highlight else shogiColors.line,
                    )
                    .background(if (isSelectedPiece) shogiColors.highlightSoft else Color.Transparent)
                    .then(
                        if (pt != null && isCurrentTurn && onHandPieceTapped != null) {
                            Modifier.clickable { onHandPieceTapped(pt) }
                        } else {
                            Modifier
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    fontSize = (cellSize.value * 0.4).sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
            }
        }
        if (handItems.isEmpty()) {
            Box(modifier = Modifier.height(cellSize * 0.7f), contentAlignment = Alignment.Center) {
                Text("−", style = MaterialTheme.typography.labelSmall, color = shogiColors.ink3)
            }
        }
    }
}

@Composable
private fun BoardGrid(
    pieces: Map<Pair<Int, Int>, SfenPiece>,
    cellSize: Dp,
    flip: Boolean = false,
    lastMoveDest: Pair<Int, Int>? = null,
    selectedFrom: ShogiSquare? = null,
    legalDestinations: Set<ShogiSquare> = emptySet(),
    onSquareTapped: ((ShogiSquare) -> Unit)? = null,
) {
    val labelShogiBoardViewText1 = stringResource(Res.string.shogi_board_view_text_1)
    val labelShogiBoardViewText2 = stringResource(Res.string.shogi_board_view_text_2)
    val labelShogiBoardViewText3 = stringResource(Res.string.shogi_board_view_text_3)
    val labelShogiBoardViewText4 = stringResource(Res.string.shogi_board_view_text_4)
    val labelShogiBoardViewText5 = stringResource(Res.string.shogi_board_view_text_5)
    val labelShogiBoardViewText6 = stringResource(Res.string.shogi_board_view_text_6)
    val labelShogiBoardViewText7 = stringResource(Res.string.shogi_board_view_text_7)
    val labelShogiBoardViewText8 = stringResource(Res.string.shogi_board_view_text_8)
    val labelShogiBoardViewText9 = stringResource(Res.string.shogi_board_view_text_9)

    val ranks = if (flip) (9 downTo 1).toList() else (1..9).toList()
    val files = if (flip) (1..9).toList() else (9 downTo 1).toList()

    // 筋ラベル（上辺）: 先手=9→1（左→右）、後手=1→9（左→右）
    val fileLabels = files.map { it.toString() }

    // 段ラベル（右辺）: 先手=一〜九（上→下）、後手=九〜一（上→下）
    val rankKanji = listOf(labelShogiBoardViewText1, labelShogiBoardViewText2, labelShogiBoardViewText3, labelShogiBoardViewText4, labelShogiBoardViewText5, labelShogiBoardViewText6, labelShogiBoardViewText7, labelShogiBoardViewText8, labelShogiBoardViewText9)
    val rankLabels = if (flip) rankKanji.reversed() else rankKanji

    val shogiColors = MaterialTheme.shogiColors
    val isRich = LocalBoardStyle.current != BoardStyle.SIMPLE
    val darkTheme = LocalIsDarkTheme.current
    // ラベル帯は cellSize に依存しない固定トラック幅なので、フォントサイズも
    // そのトラックに収まる固定比率で決める（report/drill 版と同一）。
    val labelFontSize = (CoordinateLabelTrack.value * 0.62f).sp
    val labelColor = shogiColors.ink2

    // 選択マス・直前手=卵黄（ノーマル時は直前手と選択マスを視覚的に区別）、移動先候補=紺青
    val highlightColor = shogiColors.highlight
    val primaryColor = MaterialTheme.colorScheme.primary
    val legalDestOverlay = primaryColor.copy(alpha = 0.25f)
    val legalDestDot = primaryColor.copy(alpha = 0.7f)

    @Composable
    fun GridCells() {
        Column(
            modifier = if (isRich) {
                Modifier.drawRichBoardSurface(darkTheme)
            } else {
                Modifier
                    .background(shogiColors.board)
                    .border(1.dp, shogiColors.boardLine)
            },
        ) {
            for (rank in ranks) {
                Row {
                    for (file in files) {
                        val sq = ShogiSquare(file, rank)
                        val piece = pieces[file to rank]
                        val isSelected = selectedFrom?.let { it.file == file && it.rank == rank } == true
                        val isLegalDest = sq in legalDestinations
                        val isLastMove = lastMoveDest?.let { it.first == file && it.second == rank } == true

                        val cellModifier = Modifier
                            .size(cellSize)
                            .then(
                                if (isRich) {
                                    when {
                                        isSelected -> Modifier
                                            .background(highlightColor.copy(alpha = 0.78f))
                                            .border(2.dp, primaryColor)
                                        isLastMove -> Modifier
                                            .background(highlightColor.copy(alpha = 0.46f))
                                            .border(1.5.dp, Color(0xBFB98A24))
                                        else -> Modifier
                                    }
                                } else {
                                    Modifier
                                        .border(0.5.dp, shogiColors.boardLine)
                                        .background(
                                            when {
                                                isSelected -> highlightColor
                                                isLegalDest -> legalDestOverlay
                                                isLastMove -> highlightColor
                                                else -> Color.Transparent
                                            },
                                        )
                                },
                            )
                            .then(
                                if (onSquareTapped != null) {
                                    Modifier.clickable { onSquareTapped(sq) }
                                } else {
                                    Modifier
                                },
                            )
                            // interactionテスト用のタグ（board_sq_<file>_<rank>）。
                            .testTag("board_sq_${file}_$rank")
                            .editorDropTarget(EditorDropTarget.Square(sq))
                            .editorDragSource(EditorPieceLocation.Board(sq), piece != null)

                        Box(
                            modifier = cellModifier,
                            contentAlignment = Alignment.Center,
                        ) {
                            if (piece != null) {
                                val kanji = pieceKanji(
                                    pieceChar = piece.pieceChar,
                                    promoted = piece.promoted,
                                    isBlack = piece.isBlack,
                                    distinguishKing = isRich,
                                )
                                val shouldRotate = if (flip) piece.isBlack else !piece.isBlack
                                if (isRich) {
                                    RichShogiPiece(
                                        kanji = kanji,
                                        pieceChar = piece.pieceChar,
                                        promoted = piece.promoted,
                                        rotated = shouldRotate,
                                        cellSize = cellSize,
                                        darkTheme = darkTheme,
                                        isSelected = isSelected,
                                    )
                                } else {
                                    // 盤は Light/Dark とも榧色のため、駒文字は常に濃墨
                                    val color = if (piece.promoted) shogiColors.loss else LightInk
                                    Text(
                                        text = kanji,
                                        fontSize = (cellSize.value * 0.55).sp,
                                        fontWeight = FontWeight.Bold,
                                        color = color,
                                        textAlign = TextAlign.Center,
                                        modifier = if (shouldRotate) Modifier.rotate(180f) else Modifier,
                                    )
                                }
                            }
                            // 合法目的マスのドット（紺青・駒が無い場合のみ）
                            if (isLegalDest && piece == null) {
                                Box(
                                    modifier = Modifier
                                        .size(cellSize * 0.32f)
                                        .background(legalDestDot, CircleShape),
                                )
                            }
                            // ノーマル時: 駒を取れる合法マスを紺青の角丸枠で明示
                            if (isRich && isLegalDest && piece != null) {
                                Box(
                                    modifier = Modifier
                                        .size(cellSize - 4.dp)
                                        .background(primaryColor.copy(alpha = 0.14f), RoundedCornerShape(4.dp))
                                        .border(2.dp, primaryColor.copy(alpha = 0.8f), RoundedCornerShape(4.dp)),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    Column {
        // ── 筋ラベル行（上辺）。ラベル帯を圧縮し、盤との間に2dpだけ空ける ──
        Row(modifier = Modifier.height(CoordinateLabelTrack)) {
            if (isRich) Spacer(Modifier.width(RichBoardFramePadding))
            for (label in fileLabels) {
                Box(
                    modifier = Modifier
                        .width(cellSize)
                        .height(CoordinateLabelTrack),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, fontSize = labelFontSize, color = labelColor, textAlign = TextAlign.Center)
                }
            }
            if (isRich) Spacer(Modifier.width(RichBoardFramePadding))
            // 右端コーナー（段ラベル列との幅合わせ）
            Box(
                Modifier.size(
                    width = CoordinateLabelTrack + CoordinateLabelGap,
                    height = CoordinateLabelTrack,
                ),
            )
        }
        Spacer(Modifier.height(CoordinateLabelGap))

        // ── 盤面 + 段ラベル ───────────────────────────────────────────────
        Row {
            if (isRich) {
                RichBoardFrame(darkTheme = darkTheme) {
                    GridCells()
                }
            } else {
                GridCells()
            }
            // 段ラベル列（右辺）。固定トラック幅 + 2dpギャップに圧縮。
            Spacer(Modifier.width(CoordinateLabelGap))
            Column {
                if (isRich) Spacer(Modifier.height(RichBoardFramePadding))
                for (label in rankLabels) {
                    Box(
                        modifier = Modifier
                            .width(CoordinateLabelTrack)
                            .height(cellSize),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, fontSize = labelFontSize, color = labelColor, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

private fun richHandSlotHeight(cellSize: Dp): Dp = cellSize * 0.90f

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HandRow(
    hand: Map<Char, Int>,
    isBlack: Boolean,
    cellSize: Dp,
    isCurrentTurn: Boolean = false,
    selectedDropType: PieceType? = null,
    onHandPieceTapped: ((PieceType) -> Unit)? = null,
    onRegionTapped: (() -> Unit)? = null,
) {
    val labelHandEmpty = stringResource(Res.string.hand_empty)

    // 持ち駒の表示順: 飛,角,金,銀,桂,香,歩
    val handOrder = listOf('R', 'B', 'G', 'S', 'N', 'L', 'P')
    val handItems = handOrder.mapNotNull { pc ->
        val cnt = hand[pc] ?: 0
        if (cnt > 0) pc to cnt else null
    }
    val shogiColors = MaterialTheme.shogiColors
    val isRich = LocalBoardStyle.current != BoardStyle.SIMPLE
    val darkTheme = LocalIsDarkTheme.current

    if (isRich) {
        // 持ち駒の有無で駒台の高さが変わりレイアウトシフトするのを防ぐため固定高とする。
        val handSlotHeight = richHandSlotHeight(cellSize)
        val trayShape = RoundedCornerShape(8.dp)
        val trayBrush = if (darkTheme) {
            Brush.verticalGradient(listOf(Color(0xFF302A20), Color(0xFF262119)))
        } else {
            Brush.verticalGradient(listOf(Color(0xFFE8DFC8), Color(0xFFDFD3B6)))
        }
        val baseBorder = if (darkTheme) Color(0xFF483E2E) else Color(0xFFC9B996)
        val borderColor = if (isCurrentTurn) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f) else baseBorder
        val trayTextColor = if (darkTheme) Color(0xFFD2C7B4) else Color(0xFF3C3224)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 1.5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .testTag("hand_region_${if (isBlack) "sente" else "gote"}")
                    .editorDropTarget(EditorDropTarget.Hand(if (isBlack) Side.BLACK else Side.WHITE))
                    .clip(trayShape)
                    .background(trayBrush)
                    .border(1.dp, borderColor, trayShape)
                    .then(if (onRegionTapped != null) Modifier.clickable(onClick = onRegionTapped) else Modifier)
                    .padding(horizontal = 8.dp, vertical = 1.5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 手番ドット + サイドラベル
                Row(
                    modifier = Modifier.height(handSlotHeight),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(
                                if (isCurrentTurn) MaterialTheme.colorScheme.primary else Color.Transparent,
                                CircleShape,
                            ),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = handRowLabelText(isBlack),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = trayTextColor,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.width(8.dp))
                if (handItems.isEmpty()) {
                    Text(
                        text = labelHandEmpty,
                        style = MaterialTheme.typography.bodySmall,
                        color = trayTextColor.copy(alpha = 0.65f),
                        maxLines = 1,
                    )
                } else {
                    FlowRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp),
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(2.dp),
                    ) {
                        for ((pc, cnt) in handItems) {
                            val pt = charToPieceType(pc)
                            val kanji = pieceKanji(pc, promoted = false)
                            val isSelectedPiece = pt != null && selectedDropType == pt && isCurrentTurn
                            Box(
                                modifier = Modifier
                                    .testTag("hand_piece_${if (isBlack) "sente" else "gote"}_$pc")
                                    .then(
                                        if (pt != null) {
                                            Modifier.editorDragSource(
                                                EditorPieceLocation.Hand(if (isBlack) Side.BLACK else Side.WHITE, pt),
                                            )
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .size(width = cellSize * 0.92f, height = handSlotHeight)
                                    .then(
                                        if (isSelectedPiece) {
                                            Modifier
                                                .background(shogiColors.highlight.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
                                                .border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(4.dp))
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .then(
                                        if (pt != null && isCurrentTurn && onHandPieceTapped != null) {
                                            Modifier.clickable { onHandPieceTapped(pt) }
                                        } else {
                                            Modifier
                                        },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                RichShogiPiece(
                                    kanji = kanji,
                                    pieceChar = pc,
                                    promoted = false,
                                    rotated = false,
                                    cellSize = handSlotHeight * 0.95f,
                                    darkTheme = darkTheme,
                                    isSelected = isSelectedPiece,
                                    isMini = true,
                                )
                                if (cnt > 1) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .size(16.dp)
                                            .background(Color(0xFF211E1A), CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = cnt.toString(),
                                            fontFamily = IbmPlexMonoFamily,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color(0xFFFFFDF7),
                                            lineHeight = 10.sp,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            // 段ラベル列分のスペーサー（盤と幅を合わせる）
            Spacer(Modifier.width(CoordinateLabelTrack + CoordinateLabelGap))
        }
        return
    }

    // FlowRow で折返し可能にし「×N」が見切れない構造にする。
    // height固定をやめ wrapContentHeight で複数行に対応する。
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("hand_region_${if (isBlack) "sente" else "gote"}")
            .editorDropTarget(EditorDropTarget.Hand(if (isBlack) Side.BLACK else Side.WHITE))
            .then(if (onRegionTapped != null) Modifier.clickable(onClick = onRegionTapped) else Modifier)
            .wrapContentHeight()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier.height(cellSize),
            contentAlignment = Alignment.CenterStart,
        ) {
            HandRowLabel(isBlack = isBlack)
        }
        Spacer(Modifier.width(6.dp))
        if (handItems.isEmpty()) {
            Box(
                modifier = Modifier.height(cellSize),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = labelHandEmpty,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                )
            }
        } else {
            FlowRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(2.dp),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(2.dp),
            ) {
                for ((pc, cnt) in handItems) {
                    val pt = charToPieceType(pc)
                    val kanji = pieceKanji(pc, promoted = false)
                    val label = if (cnt > 1) "$kanji×$cnt" else kanji
                    val isSelectedPiece = pt != null && selectedDropType == pt && isCurrentTurn
                    // FlowRow 内で折返し。widthIn(min) で最小幅確保。
                    // testTag は視覚に影響しないためRoborazziのゴールデンには無関係（テスト用の識別子）。
                    Box(
                        modifier = Modifier
                            .testTag("hand_piece_${if (isBlack) "sente" else "gote"}_$pc")
                            .then(if (pt != null) Modifier.editorDragSource(EditorPieceLocation.Hand(if (isBlack) Side.BLACK else Side.WHITE, pt)) else Modifier)
                            .height(cellSize)
                            .widthIn(min = cellSize * 0.75f)
                            .border(
                                if (isSelectedPiece) 1.dp else 0.5.dp,
                                if (isSelectedPiece) shogiColors.highlight else shogiColors.line,
                            )
                            .background(if (isSelectedPiece) shogiColors.highlightSoft else Color.Transparent)
                            .padding(horizontal = 2.dp, vertical = 1.dp)
                            .then(
                                if (pt != null && isCurrentTurn && onHandPieceTapped != null) {
                                    Modifier.clickable { onHandPieceTapped(pt) }
                                } else {
                                    Modifier
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        // 持駒の文字は常に正立表示にする（flip 時も回転しない）。盤上の駒は
                        // 手番側に応じて180度回転させるが、持駒は読みやすさのため向きを固定する。
                        Text(
                            text = label,
                            fontSize = (cellSize.value * 0.45).sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
        // 段ラベル列分のスペーサー（盤と幅を合わせる）
        Spacer(Modifier.width(CoordinateLabelTrack + CoordinateLabelGap))
    }
}

/**
 * 持駒行のサイドラベル。「☗持駒」「☖持駒」形式で1行に収める。
 */
@Composable
fun HandRowLabel(isBlack: Boolean) {
    Text(
        text = handRowLabelText(isBlack),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.shogiColors.ink2,
        maxLines = 1,
    )
}

/** wasmJsでは☗/☖が欠落するため、フォントにある▲/△へ置換する。 */
@Composable
internal expect fun handRowLabelText(isBlack: Boolean): String

// ─── Preview ─────────────────────────────────────────────────────────────────

@Preview
@Composable
private fun PreviewInitialPosition() {
    ShogiTheme {
        Surface {
            ShogiBoardView(
                sfen = "lnsgkgsnl/1r5b1/ppppppppp/9/9/9/PPPPPPPPP/1B5R1/LNSGKGSNL b - 1",
            )
        }
    }
}

@Preview
@Composable
private fun PreviewMidgamePosition() {
    ShogiTheme {
        Surface {
            // miyado_game1.kif の41手目直前（仕様書指定）
            ShogiBoardView(
                sfen = "ln2g3l/2ks1s3/1pppppnr1/p7p/5gpp1/P1P4RP/1PSPPSP2/1KGG5/LN5NL b BPbp 41",
                lastMoveDest = 3 to 4, // 最新手ハイライトサンプル
            )
        }
    }
}

@Preview
@Composable
private fun PreviewFlippedPosition() {
    ShogiTheme {
        Surface {
            ShogiBoardView(
                sfen = "lnsgkgsnl/1r5b1/ppppppppp/9/9/9/PPPPPPPPP/1B5R1/LNSGKGSNL b - 1",
                flip = true,
            )
        }
    }
}
