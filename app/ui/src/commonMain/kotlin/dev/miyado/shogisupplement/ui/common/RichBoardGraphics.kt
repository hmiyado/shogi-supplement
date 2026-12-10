package dev.miyado.shogisupplement.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.miyado.shogisupplement.ui.theme.ShipporiMinchoFamily

// ─── 案A: 静かな本榧 盤駒描画プリミティブ ─────────────────────────────────────

internal val RichBoardFramePadding: Dp = 3.dp

/** 駒種ごとの伝統的な大きさ比率（玉を基準に歩まで段階的に小さくする）。 */
internal fun pieceSizeScale(pieceChar: Char): Float = when (pieceChar) {
    'K' -> 1.00f
    'R', 'B' -> 0.96f
    'G', 'S' -> 0.92f
    'N', 'L' -> 0.88f
    'P' -> 0.83f
    else -> 0.90f
}

/**
 * 本榧の柾目木目・9×9盤線・星4点をキャッシュ描画するModifier。
 * サイズ・テーマ変更時のみ木目パスを再構築するため、手数送り時の再描画負荷が小さい。
 */
internal fun Modifier.drawRichBoardSurface(darkTheme: Boolean): Modifier = drawWithCache {
    val w = size.width
    val h = size.height
    val c0 = if (darkTheme) Color(0xFFC8A96B) else Color(0xFFF1D499)
    val c1 = if (darkTheme) Color(0xFFB59457) else Color(0xFFE6C27D)
    val c2 = if (darkTheme) Color(0xFF9E7F45) else Color(0xFFD9B166)
    val grainBase = if (darkTheme) Color(0xFF412D12) else Color(0xFF805820)
    val lineColor = if (darkTheme) Color(0xC722180A) else Color(0xC22A1E0E)

    val baseBrush = Brush.linearGradient(
        0.0f to c0,
        0.55f to c1,
        1.0f to c2,
        start = Offset.Zero,
        end = Offset(w, h),
    )

    // 決定論的な擬似乱数（VRTで完全再現させるため固定シード）
    var seed = 17L
    fun nextRand(): Float {
        seed = (seed * 16807L) % 2147483647L
        return (seed - 1L).toFloat() / 2147483646f
    }

    data class GrainBand(val x: Float, val width: Float, val alpha: Float)
    data class GrainLine(val path: Path, val width: Float, val alpha: Float)

    val bands = List(24) {
        GrainBand(
            x = nextRand() * w,
            width = (6f + nextRand() * 16f) * (w / 324f),
            alpha = 0.036f * (0.5f + nextRand()),
        )
    }

    val stepPx = (2.4f * (w / 324f)).coerceAtLeast(1.5f)
    val lines = buildList {
        var x = 0f
        while (x < w) {
            val alpha = 0.048f * nextRand()
            val strokeW = (0.6f + nextRand() * 0.85f) * (w / 324f)
            val drift = (nextRand() - 0.5f) * 4f * (w / 324f)
            val path = Path().apply {
                moveTo(x, 0f)
                cubicTo(x + drift, h * 0.33f, x - drift * 0.7f, h * 0.66f, x + drift * 0.4f, h)
            }
            add(GrainLine(path, strokeW, alpha))
            x += stepPx
        }
    }

    val vignetteBrush = Brush.radialGradient(
        0.0f to Color(0x1AFFFAEB),
        1.0f to Color(0x1A37220A),
        center = Offset(w * 0.38f, h * 0.32f),
        radius = (w * 0.78f).coerceAtLeast(1f),
    )

    val cellW = w / 9f
    val cellH = h / 9f
    val innerStrokePx = 0.85.dp.toPx()
    val outerStrokePx = 1.5.dp.toPx()
    val starRadiusPx = 2.2.dp.toPx()

    onDrawBehind {
        drawRect(brush = baseBrush)
        for (band in bands) {
            drawRect(
                color = grainBase.copy(alpha = band.alpha),
                topLeft = Offset(band.x, 0f),
                size = Size(band.width, h),
            )
        }
        for (line in lines) {
            drawPath(
                path = line.path,
                color = grainBase.copy(alpha = line.alpha),
                style = Stroke(width = line.width),
            )
        }
        drawRect(brush = vignetteBrush)

        // 9x9 内側盤線
        for (i in 1..8) {
            val gx = i * cellW
            drawLine(lineColor, Offset(gx, 0f), Offset(gx, h), strokeWidth = innerStrokePx)
            val gy = i * cellH
            drawLine(lineColor, Offset(0f, gy), Offset(w, gy), strokeWidth = innerStrokePx)
        }
        // 外枠線
        drawRect(
            color = lineColor,
            topLeft = Offset(outerStrokePx / 2f, outerStrokePx / 2f),
            size = Size(w - outerStrokePx, h - outerStrokePx),
            style = Stroke(width = outerStrokePx),
        )
        // 星（4点）
        val starCoords = arrayOf(3 to 3, 6 to 3, 3 to 6, 6 to 6)
        for ((sx, sy) in starCoords) {
            drawCircle(
                color = lineColor,
                radius = starRadiusPx,
                center = Offset(sx * cellW, sy * cellH),
            )
        }
    }
}

/** 盤を包む本榧調の細い外枠と控えめな接地影。 */
@Composable
internal fun RichBoardFrame(
    darkTheme: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val frameShape = RoundedCornerShape(5.dp)
    val frameBrush = if (darkTheme) {
        Brush.linearGradient(
            0.0f to Color(0xFF7C6238),
            0.55f to Color(0xFF5F4927),
            1.0f to Color(0xFF4B391D),
        )
    } else {
        Brush.linearGradient(
            0.0f to Color(0xFFB8935A),
            0.55f to Color(0xFF96723E),
            1.0f to Color(0xFF7D5D30),
        )
    }
    Box(
        modifier = modifier
            .shadow(elevation = 4.dp, shape = frameShape, clip = false)
            .clip(frameShape)
            .background(frameBrush)
            .padding(RichBoardFramePadding),
    ) {
        content()
    }
}

/**
 * 黄楊（つげ）の五角形立体駒。
 * 落ち影は常に右下方向へ落とし、駒本体と文字だけを必要に応じて180度回転させる。
 */
@Composable
internal fun RichShogiPiece(
    kanji: String,
    pieceChar: Char,
    promoted: Boolean,
    rotated: Boolean,
    cellSize: Dp,
    darkTheme: Boolean,
    isSelected: Boolean = false,
    isMini: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val scale = if (isMini) 0.92f else pieceSizeScale(pieceChar)
    val pieceWidth = cellSize * 0.90f * scale
    val pieceHeight = cellSize * 0.96f * scale

    val topColor = if (darkTheme) Color(0xFFF3DFB4) else Color(0xFFFDF2D6)
    val midColor = if (darkTheme) Color(0xFFDFC289) else Color(0xFFF2DAA6)
    val botColor = if (darkTheme) Color(0xFFC7A668) else Color(0xFFDFC080)
    val edgeColor = if (darkTheme) Color(0xFF9B7C44) else Color(0xFFB99352)
    val strokeColor = if (darkTheme) Color(0xFF70582E) else Color(0xFF96743D)
    val shadowColor = Color(0xFF1A1105).copy(alpha = if (darkTheme) 0.38f else 0.24f)
    val textColor = if (promoted) Color(0xFFB82E2A) else Color(0xFF1E1A16)

    Box(
        modifier = modifier
            .size(width = pieceWidth, height = pieceHeight)
            .graphicsLayer {
                if (isSelected) {
                    scaleX = 1.07f
                    scaleY = 1.07f
                    translationY = -2.dp.toPx()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            fun buildPentagonPath(): Path = Path().apply {
                moveTo(w * 0.50f, h * 0.04f)
                lineTo(w * 0.86f, h * 0.19f)
                lineTo(w * 0.94f, h * 0.93f)
                lineTo(w * 0.06f, h * 0.93f)
                lineTo(w * 0.14f, h * 0.19f)
                close()
            }

            fun buildInnerHighlightPath(): Path = Path().apply {
                moveTo(w * 0.50f, h * 0.08f)
                lineTo(w * 0.82f, h * 0.22f)
                lineTo(w * 0.89f, h * 0.89f)
                lineTo(w * 0.11f, h * 0.89f)
                lineTo(w * 0.18f, h * 0.22f)
                close()
            }

            fun buildBottomBevelPath(): Path = Path().apply {
                moveTo(w * 0.06f, h * 0.93f)
                lineTo(w * 0.94f, h * 0.93f)
                lineTo(w * 0.92f, h * 0.99f)
                lineTo(w * 0.08f, h * 0.99f)
                close()
            }

            val mainPath = buildPentagonPath()
            val innerPath = buildInnerHighlightPath()
            val bevelPath = buildBottomBevelPath()

            // 落ち影（左上光源→右下へオフセット。相手駒でも影の向きは固定）
            val shadowDx = (if (isSelected) 2.2f else 1.3f).dp.toPx()
            val shadowDy = (if (isSelected) 3.4f else 2.0f).dp.toPx()
            withTransform({
                translate(left = shadowDx, top = shadowDy)
                if (rotated) rotate(degrees = 180f, pivot = Offset(w / 2f, h / 2f))
            }) {
                drawPath(path = mainPath, color = shadowColor)
            }

            // 駒本体（必要に応じて180度回転）
            val bodyBrush = Brush.linearGradient(
                0.0f to topColor,
                0.52f to midColor,
                1.0f to botColor,
                start = Offset(w * 0.15f, h * 0.05f),
                end = Offset(w * 0.88f, h * 0.95f),
            )
            val outlinePx = 0.85.dp.toPx()
            val highlightPx = 0.8.dp.toPx()

            withTransform({
                if (rotated) rotate(degrees = 180f, pivot = Offset(w / 2f, h / 2f))
            }) {
                drawPath(path = bevelPath, color = edgeColor)
                drawPath(
                    path = bevelPath,
                    color = strokeColor,
                    style = Stroke(width = outlinePx * 0.8f, join = StrokeJoin.Round),
                )
                drawPath(path = mainPath, brush = bodyBrush)
                drawPath(
                    path = mainPath,
                    color = strokeColor,
                    style = Stroke(width = outlinePx, join = StrokeJoin.Round),
                )
                drawPath(
                    path = innerPath,
                    color = Color.White.copy(alpha = if (darkTheme) 0.28f else 0.48f),
                    style = Stroke(width = highlightPx, join = StrokeJoin.Round),
                )
                // 繊細な駒の木目
                drawLine(
                    color = Color(0x1778521C),
                    start = Offset(w * 0.34f, h * 0.14f),
                    end = Offset(w * 0.31f, h * 0.90f),
                    strokeWidth = 0.7.dp.toPx(),
                )
                drawLine(
                    color = Color(0x1478521C),
                    start = Offset(w * 0.64f, h * 0.13f),
                    end = Offset(w * 0.67f, h * 0.90f),
                    strokeWidth = 0.6.dp.toPx(),
                )
            }
        }

        // 駒文字（Shippori Mincho Bold・一字駒）
        val fontSizeSp = (pieceHeight.value * if (pieceChar == 'P') 0.50f else 0.52f).sp
        Text(
            text = kanji,
            fontFamily = ShipporiMinchoFamily,
            fontSize = fontSizeSp,
            fontWeight = FontWeight.Bold,
            color = textColor,
            textAlign = TextAlign.Center,
            lineHeight = fontSizeSp,
            modifier = if (rotated) {
                Modifier.rotate(180f).padding(top = pieceHeight * 0.06f)
            } else {
                Modifier.padding(top = pieceHeight * 0.06f)
            },
        )
    }
}

/** 設定ダイアログ用の 2×2 ミニ盤駒プレビュー。 */
@Composable
internal fun MiniBoardStylePreview(
    isNormal: Boolean,
    darkTheme: Boolean,
    modifier: Modifier = Modifier,
) {
    val previewSize = 54.dp
    val cellSize = 25.dp
    if (isNormal) {
        val frameColor = if (darkTheme) Color(0xFF6B532D) else Color(0xFF8E6A38)
        val boardBrush = if (darkTheme) {
            Brush.linearGradient(listOf(Color(0xFFC8A96B), Color(0xFF9E7F45)))
        } else {
            Brush.linearGradient(listOf(Color(0xFFF0D295), Color(0xFFD9B166)))
        }
        val lineColor = Color(0x702A1E0E)
        Box(
            modifier = modifier
                .size(previewSize)
                .clip(RoundedCornerShape(5.dp))
                .background(boardBrush)
                .border(2.dp, frameColor, RoundedCornerShape(5.dp)),
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawLine(lineColor, Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), 0.7.dp.toPx())
                drawLine(lineColor, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), 0.7.dp.toPx())
            }
            Box(Modifier.size(cellSize).align(Alignment.TopStart), contentAlignment = Alignment.Center) {
                RichShogiPiece("飛", 'R', promoted = false, rotated = false, cellSize = cellSize, darkTheme = darkTheme, isMini = true)
            }
            Box(Modifier.size(cellSize).align(Alignment.BottomEnd), contentAlignment = Alignment.Center) {
                RichShogiPiece("玉", 'K', promoted = false, rotated = false, cellSize = cellSize, darkTheme = darkTheme, isMini = true)
            }
        }
    } else {
        val boardColor = if (darkTheme) Color(0xFFB69A62) else Color(0xFFE9C98E)
        val lineColor = if (darkTheme) Color(0xFF8A7040) else Color(0xFFA98B54)
        Box(
            modifier = modifier
                .size(previewSize)
                .clip(RoundedCornerShape(5.dp))
                .background(boardColor)
                .border(1.dp, lineColor, RoundedCornerShape(5.dp)),
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawLine(lineColor, Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), 0.7.dp.toPx())
                drawLine(lineColor, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), 0.7.dp.toPx())
            }
            Box(Modifier.size(cellSize).align(Alignment.TopStart), contentAlignment = Alignment.Center) {
                Text("飛", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color(0xFF211E1A))
            }
            Box(Modifier.size(cellSize).align(Alignment.BottomEnd), contentAlignment = Alignment.Center) {
                Text("王", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color(0xFF211E1A))
            }
        }
    }
}
