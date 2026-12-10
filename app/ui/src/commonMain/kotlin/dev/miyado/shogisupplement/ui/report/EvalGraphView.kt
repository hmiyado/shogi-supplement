package dev.miyado.shogisupplement.ui.report


import org.jetbrains.compose.resources.stringResource
import dev.miyado.shogisupplement.ui.generated.resources.*

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.miyado.shogisupplement.blunder.BlunderJudge
import dev.miyado.shogisupplement.blunder.Score
import dev.miyado.shogisupplement.db.PositionEvalRow
import dev.miyado.shogisupplement.pipeline.PositionEval
import dev.miyado.shogisupplement.ui.theme.shogiColors
import kotlin.math.roundToInt

/** 自分視点・クランプ済みの評価値。 */
data class EvalGraphPoint(val ply: Int, val clampedCp: Int)

/** 1手ごとの消費時間。nullはKIFに時間が記録されていない手を表す（0秒とは別）。 */
data class MoveTimeGraphPoint(val ply: Int, val seconds: Int?, val side: ClockSide? = null)

enum class ClockSide { SENTE, GOTE }

data class RemainingTimeGraphPoint(val ply: Int, val seconds: Int?, val side: ClockSide)

data class TimeGraphData(
    val remainingPoints: List<RemainingTimeGraphPoint>,
    val byoyomiPoints: List<MoveTimeGraphPoint>,
    val mainTimeMaxSeconds: Int,
    val byoyomiMaxSeconds: Int?,
)

private sealed interface TimeControlGraphSpec {
    val mainTimeSeconds: Int

    data class SuddenDeath(override val mainTimeSeconds: Int) : TimeControlGraphSpec
    data class Fischer(override val mainTimeSeconds: Int, val incrementSeconds: Int) : TimeControlGraphSpec
    data class Byoyomi(override val mainTimeSeconds: Int, val byoyomiSeconds: Int) : TimeControlGraphSpec
}

fun buildMoveTimeGraphPoints(moveTimesSeconds: List<Int?>, maxPly: Int): List<MoveTimeGraphPoint> =
    (1..maxPly.coerceAtLeast(0)).map { ply ->
        MoveTimeGraphPoint(ply, moveTimesSeconds.getOrNull(ply - 1))
    }

fun formatMoveTime(seconds: Int?, unknown: String): String = seconds?.let { "${it / 60}:${(it % 60).toString().padStart(2, '0')}" } ?: unknown

private val MINUTES_ONLY = Regex("""^(\d+)分$""")
private val SUDDEN_DEATH = Regex("""^(\d+)分切れ負け$""")
private val MINUTES_PLUS_SECONDS = Regex("""^(\d+)分\+(\d+)秒(?:追加)?$""")
private val BYOYOMI_SECONDS = Regex("""^(\d+)秒$""")

private fun parseSeconds(raw: String?, pattern: Regex): Int? =
    raw?.trim()?.let { pattern.matchEntire(it)?.groupValues?.getOrNull(1)?.toIntOrNull() }

private fun parseTimeControlGraphSpec(
    sourcePlace: String?,
    timeControlRaw: String?,
    timeControlByoyomiRaw: String?,
): TimeControlGraphSpec? {
    val main = timeControlRaw?.trim() ?: return null
    val byoyomiSeconds = parseSeconds(timeControlByoyomiRaw, BYOYOMI_SECONDS)
    val suddenDeathMinutes = parseSeconds(main, SUDDEN_DEATH)
    if (suddenDeathMinutes != null) return TimeControlGraphSpec.SuddenDeath(suddenDeathMinutes * 60)

    val minutes = parseSeconds(main, MINUTES_ONLY)
    if (minutes != null && byoyomiSeconds != null) {
        return TimeControlGraphSpec.Byoyomi(minutes * 60, byoyomiSeconds)
    }

    val plus = MINUTES_PLUS_SECONDS.matchEntire(main)
    if (plus != null) {
        val mainSeconds = plus.groupValues[1].toIntOrNull()?.times(60) ?: return null
        val extraSeconds = plus.groupValues[2].toIntOrNull() ?: return null
        return when {
            sourcePlace == "kiou" && main == "5分+5秒追加" ->
                TimeControlGraphSpec.Fischer(mainSeconds, extraSeconds)
            sourcePlace == "lishogi" ->
                TimeControlGraphSpec.Byoyomi(mainSeconds, extraSeconds)
            // 棋桜の10分+30秒はカジュアル/真剣の区別がKIFだけではつかない。
            // 秒読みと断定せず、主時間の推移だけを表示する。
            sourcePlace == "kiou" && main == "10分+30秒" ->
                TimeControlGraphSpec.SuddenDeath(mainSeconds)
            else -> null
        }
    }

    return minutes?.let { TimeControlGraphSpec.SuddenDeath(it * 60) }
}

fun buildTimeGraphData(
    sourcePlace: String?,
    timeControlRaw: String?,
    timeControlByoyomiRaw: String?,
    moveTimesSeconds: List<Int?>,
    userSide: String? = null,
): TimeGraphData? {
    val spec = parseTimeControlGraphSpec(sourcePlace, timeControlRaw, timeControlByoyomiRaw) ?: return null
    if (moveTimesSeconds.isEmpty()) return null

    val mainRemaining = intArrayOf(spec.mainTimeSeconds, spec.mainTimeSeconds)
    val inByoyomi = booleanArrayOf(
        spec is TimeControlGraphSpec.Byoyomi && spec.mainTimeSeconds == 0,
        spec is TimeControlGraphSpec.Byoyomi && spec.mainTimeSeconds == 0,
    )
    val remaining = mutableListOf<RemainingTimeGraphPoint>()
    val byoyomi = mutableListOf<MoveTimeGraphPoint>()

    moveTimesSeconds.forEachIndexed { index, consumed ->
        val ply = index + 1
        val side = if (index % 2 == 0) ClockSide.SENTE else ClockSide.GOTE
        val sideIndex = if (side == ClockSide.SENTE) 0 else 1
        when (spec) {
            is TimeControlGraphSpec.Byoyomi -> {
                if (inByoyomi[sideIndex]) {
                    byoyomi += MoveTimeGraphPoint(ply, consumed, side)
                } else if (consumed == null) {
                    remaining += RemainingTimeGraphPoint(ply, null, side)
                } else {
                    val before = mainRemaining[sideIndex]
                    val after = (before - consumed).coerceAtLeast(0)
                    mainRemaining[sideIndex] = after
                    remaining += RemainingTimeGraphPoint(ply, after, side)
                    if (after == 0) {
                        inByoyomi[sideIndex] = true
                        // 主時間を使い切った手だけ、秒読みへはみ出した分を表示する。
                        val byoyomiUsed = (consumed - before).coerceAtLeast(0)
                        if (byoyomiUsed > 0) byoyomi += MoveTimeGraphPoint(ply, byoyomiUsed, side)
                    }
                }
            }
            is TimeControlGraphSpec.Fischer -> {
                if (consumed == null) {
                    remaining += RemainingTimeGraphPoint(ply, null, side)
                } else {
                    mainRemaining[sideIndex] = (mainRemaining[sideIndex] - consumed + spec.incrementSeconds).coerceAtLeast(0)
                    remaining += RemainingTimeGraphPoint(ply, mainRemaining[sideIndex], side)
                }
            }
            is TimeControlGraphSpec.SuddenDeath -> {
                if (consumed == null) {
                    remaining += RemainingTimeGraphPoint(ply, null, side)
                } else {
                    mainRemaining[sideIndex] = (mainRemaining[sideIndex] - consumed).coerceAtLeast(0)
                    remaining += RemainingTimeGraphPoint(ply, mainRemaining[sideIndex], side)
                }
            }
        }
    }

    val selectedSide = when (userSide) {
        "sente" -> ClockSide.SENTE
        "gote" -> ClockSide.GOTE
        else -> null
    }
    val selectedRemaining = selectedSide?.let { side -> remaining.filter { it.side == side } } ?: remaining
    val selectedByoyomi = selectedSide?.let { side -> byoyomi.filter { it.side == side } } ?: byoyomi
    return TimeGraphData(
        remainingPoints = selectedRemaining,
        byoyomiPoints = selectedByoyomi,
        mainTimeMaxSeconds = maxOf(spec.mainTimeSeconds, selectedRemaining.mapNotNull { it.seconds }.maxOrNull() ?: 0, 1),
        byoyomiMaxSeconds = if (spec is TimeControlGraphSpec.Byoyomi) {
            maxOf(spec.byoyomiSeconds, selectedByoyomi.mapNotNull { it.seconds }.maxOrNull() ?: 0, 1)
        } else {
            null
        },
    )
}

/** 詰み評価もこの上下限へ丸める。 */
const val EVAL_GRAPH_CLAMP_CP = 2000

/** mateIn=0だけは符号がないため、手番から勝敗を復元する。 */
fun buildEvalGraphPoints(positionEvals: List<PositionEvalRow>, userIsGote: Boolean = false): List<EvalGraphPoint> =
    positionEvals
        .sortedBy { it.ply }
        .mapNotNull { row ->
            val mateIn = row.mateIn
            val scoreCp = row.scoreCp
            val senteCp = when {
                mateIn == 0 -> {
                    val isSenteToMove = row.ply % 2 == 0
                    if (isSenteToMove) -EVAL_GRAPH_CLAMP_CP else EVAL_GRAPH_CLAMP_CP
                }
                mateIn != null -> if (mateIn > 0) EVAL_GRAPH_CLAMP_CP else -EVAL_GRAPH_CLAMP_CP
                scoreCp != null -> scoreCp.coerceIn(-EVAL_GRAPH_CLAMP_CP, EVAL_GRAPH_CLAMP_CP)
                else -> return@mapNotNull null
            }
            val cp = if (userIsGote) -senteCp else senteCp
            EvalGraphPoint(ply = row.ply, clampedCp = cp)
        }

/** 手番側視点の進捗評価を先手視点、自分視点の順に変換する。 */
fun buildProgressiveEvalGraphPoints(evals: List<PositionEval>, userIsGote: Boolean = false): List<EvalGraphPoint> =
    evals.mapIndexedNotNull { ply, eval ->
        val score = eval.score ?: return@mapIndexedNotNull null
        val moverCp = when (score) {
            is Score.Mate -> if (score.plies > 0) EVAL_GRAPH_CLAMP_CP else -EVAL_GRAPH_CLAMP_CP
            is Score.Cp -> BlunderJudge.toCp(score).coerceIn(-EVAL_GRAPH_CLAMP_CP, EVAL_GRAPH_CLAMP_CP)
        }
        val moverIsGote = ply % 2 == 1
        val senteCp = if (moverIsGote) -moverCp else moverCp
        val userCp = if (userIsGote) -senteCp else senteCp
        EvalGraphPoint(ply = ply, clampedCp = userCp)
    }

/** 幅が0以下なら0を返す。 */
fun plyFromX(x: Float, widthPx: Int, effectiveMaxPly: Int): Int {
    if (widthPx <= 0) return 0
    val ratio = (x / widthPx).coerceIn(0f, 1f)
    return (ratio * effectiveMaxPly).roundToInt().coerceIn(0, effectiveMaxPly)
}

/** 縦形勢グラフ用: Y座標から手数（上=初手、下=最終手）を返す。 */
fun plyFromY(y: Float, heightPx: Int, effectiveMaxPly: Int): Int {
    if (heightPx <= 0) return 0
    val ratio = (y / heightPx).coerceIn(0f, 1f)
    return (ratio * effectiveMaxPly).roundToInt().coerceIn(0, effectiveMaxPly)
}

/**
 * 盤の左余白に置く枠なし・凡例なしの簡易縦形勢グラフ。
 * 上が初手、下が最終手。右=自分有利（紺青）、左=相手有利（朱）。
 */
@Composable
fun VerticalEvalGraph(
    points: List<EvalGraphPoint>,
    maxPly: Int,
    blunderPlies: Set<Int>,
    currentPly: Int?,
    modifier: Modifier = Modifier,
    onPlyTapped: (Int) -> Unit = {},
    onPlyDragged: (Int) -> Unit = {},
    enabled: Boolean = true,
) {
    if (points.size < 2) return
    val shogiColors = MaterialTheme.shogiColors
    val primaryColor = MaterialTheme.colorScheme.primary
    val lossColor = shogiColors.loss
    val zeroLineColor = shogiColors.ink3.copy(alpha = 0.5f)
    val cursorColor = shogiColors.ink2.copy(alpha = 0.65f)
    val haloColor = MaterialTheme.colorScheme.background
    val effectiveMaxPly = maxOf(maxPly, points.maxOfOrNull { it.ply } ?: 0, 1)

    Canvas(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.38f)
            .testTag("vertical_eval_graph_canvas")
            .then(
                if (enabled) {
                    Modifier
                        .pointerInput(effectiveMaxPly) {
                            detectTapGestures { offset ->
                                onPlyTapped(plyFromY(offset.y, size.height, effectiveMaxPly))
                            }
                        }
                        .pointerInput(effectiveMaxPly) {
                            var lastReportedPly: Int? = null
                            detectDragGestures(
                                onDragStart = { offset ->
                                    val ply = plyFromY(offset.y, size.height, effectiveMaxPly)
                                    lastReportedPly = ply
                                    onPlyDragged(ply)
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val ply = plyFromY(change.position.y, size.height, effectiveMaxPly)
                                    if (ply != lastReportedPly) {
                                        lastReportedPly = ply
                                        onPlyDragged(ply)
                                    }
                                },
                            )
                        }
                } else {
                    Modifier
                },
            ),
    ) {
        val w = size.width
        val h = size.height
        val xMid = w / 2f
        val padX = 3.dp.toPx()
        val padY = 4.dp.toPx()
        val plotH = (h - padY * 2f).coerceAtLeast(1f)
        val cursorDash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx()), 0f)
        fun xOf(cp: Int): Float = xMid + (xMid - padX) * (cp.toFloat() / EVAL_GRAPH_CLAMP_CP)
        fun yOf(ply: Int): Float = padY + plotH * (ply.toFloat() / effectiveMaxPly)

        // 中央基準線（互角）
        drawLine(zeroLineColor, Offset(xMid, padY), Offset(xMid, h - padY), 1.dp.toPx())

        val offsets = points.map { Offset(xOf(it.clampedCp), yOf(it.ply)) }
        val linePath = Path().apply {
            moveTo(offsets[0].x, offsets[0].y)
            for (i in 1 until offsets.size) {
                lineTo(offsets[i].x, offsets[i].y)
            }
        }
        val strokeStyle = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)

        // 右=自分有利（紺青）、左=相手有利（朱）
        clipRect(left = xMid, top = 0f, right = w, bottom = h) {
            drawPath(path = linePath, color = primaryColor, style = strokeStyle)
        }
        clipRect(left = 0f, top = 0f, right = xMid, bottom = h) {
            drawPath(path = linePath, color = lossColor, style = strokeStyle)
        }

        // 悪手ドット
        val byPly = points.associateBy { it.ply }
        for (ply in blunderPlies) {
            val p = byPly[ply] ?: continue
            val c = Offset(xOf(p.clampedCp), yOf(p.ply))
            drawCircle(haloColor, radius = 3.5.dp.toPx(), center = c)
            drawCircle(lossColor, radius = 3.5.dp.toPx(), center = c, style = Stroke(width = 1.6.dp.toPx()))
        }

        // 現在手カーソル
        if (currentPly != null) {
            val clamped = currentPly.coerceIn(0, effectiveMaxPly)
            val y = yOf(clamped)
            drawLine(cursorColor, Offset(0f, y), Offset(w, y), 1.dp.toPx(), pathEffect = cursorDash)
            byPly[clamped]?.let { p ->
                val c = Offset(xOf(p.clampedCp), y)
                val dotColor = if (p.clampedCp >= 0) primaryColor else lossColor
                drawCircle(dotColor, radius = 3.2.dp.toPx(), center = c)
                drawCircle(haloColor, radius = 3.2.dp.toPx(), center = c, style = Stroke(width = 1.3.dp.toPx()))
            }
        }
    }
}

/** 評価値・時間グラフで共有する、手数位置のタップ／ドラッグ入力。 */
private fun Modifier.graphGestures(
    effectiveMaxPly: Int,
    interactive: Boolean,
    enabled: Boolean,
    onPlyTapped: (Int) -> Unit,
    onPlyDragged: (Int) -> Unit,
): Modifier = then(
    if (interactive && enabled) {
        Modifier
            .pointerInput(effectiveMaxPly) {
                detectTapGestures { offset: Offset ->
                    onPlyTapped(plyFromX(offset.x, size.width, effectiveMaxPly))
                }
            }
            .pointerInput(effectiveMaxPly) {
                // plyが変わらないポインタ更新では再描画しない。
                var lastReportedPly: Int? = null
                detectDragGestures(
                    onDragStart = { offset ->
                        val ply = plyFromX(offset.x, size.width, effectiveMaxPly)
                        lastReportedPly = ply
                        onPlyDragged(ply)
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val ply = plyFromX(change.position.x, size.width, effectiveMaxPly)
                        if (ply != lastReportedPly) {
                            lastReportedPly = ply
                            onPlyDragged(ply)
                        }
                    },
                )
            }
    } else {
        Modifier
    },
)

/** 座標列を滑らかな3次ベジェ曲線Pathへ変換する（上下限を超えないよう制御点をクランプ）。 */
private fun buildSmoothGraphPath(points: List<Offset>, minY: Float, maxY: Float): Path {
    val path = Path()
    if (points.isEmpty()) return path
    path.moveTo(points[0].x, points[0].y)
    if (points.size == 2) {
        path.lineTo(points[1].x, points[1].y)
        return path
    }
    for (i in 0 until points.size - 1) {
        val p0 = points[maxOf(0, i - 1)]
        val p1 = points[i]
        val p2 = points[i + 1]
        val p3 = points[minOf(points.size - 1, i + 2)]
        val cp1x = p1.x + (p2.x - p0.x) / 6f
        val cp1y = (p1.y + (p2.y - p0.y) / 6f).coerceIn(minY, maxY)
        val cp2x = p2.x - (p3.x - p1.x) / 6f
        val cp2y = (p2.y - (p3.y - p1.y) / 6f).coerceIn(minY, maxY)
        path.cubicTo(cp1x, cp1y, cp2x, cp2y, p2.x, p2.y)
    }
    return path
}

/** 案1（計器盤エディトリアル）の形勢・持ち時間グラフカード。 */
@Composable
fun EvalGraphCard(
    points: List<EvalGraphPoint>,
    maxPly: Int,
    blunderPlies: Set<Int>,
    currentPly: Int? = null,
    modifier: Modifier = Modifier,
    onPlyTapped: (Int) -> Unit = {},
    onPlyDragged: (Int) -> Unit = {},
    analyzingThroughPly: Int? = null,
    interactive: Boolean = true,
    enabled: Boolean = true,
    timeGraphData: TimeGraphData? = null,
) {
    // 解析中と無効状態は、点がなくてもカードの領域を保つ。
    if (points.isEmpty() && timeGraphData == null && analyzingThroughPly == null && enabled) return
    val shogiColors = MaterialTheme.shogiColors
    val primaryColor = MaterialTheme.colorScheme.primary
    val zeroLineColor = shogiColors.ink3.copy(alpha = 0.55f)
    val gridLineColor = shogiColors.line
    val markerColor = shogiColors.loss
    val markerHaloColor = MaterialTheme.colorScheme.surface
    val currentPlyLineColor = shogiColors.ink2.copy(alpha = 0.65f)
    val neutralBarColor = shogiColors.ink2.copy(alpha = 0.72f)
    val hatchColor = shogiColors.ink3
    val frontierColor = shogiColors.highlight
    val effectiveMaxPly = maxOf(maxPly, points.maxOfOrNull { it.ply } ?: 0, 1)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.38f)
            .testTag("eval_graph_card")
            .semantics { if (!enabled) disabled() },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                stringResource(Res.string.eval_graph_title),
                style = MaterialTheme.typography.labelMedium,
                color = shogiColors.ink2,
            )
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp)
                    .padding(top = 8.dp)
                    .testTag("eval_graph_canvas")
                    .graphGestures(
                        effectiveMaxPly = effectiveMaxPly,
                        interactive = interactive,
                        enabled = enabled,
                        onPlyTapped = onPlyTapped,
                        onPlyDragged = onPlyDragged,
                    ),
            ) {
                val w = size.width
                val h = size.height
                val yMid = h / 2f
                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()), 0f)
                val cursorDash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx()), 0f)
                fun xOf(ply: Int): Float = if (effectiveMaxPly == 0) 0f else w * ply / effectiveMaxPly
                fun yOf(cp: Int): Float = yMid - (yMid - 4.dp.toPx()) * (cp.toFloat() / EVAL_GRAPH_CLAMP_CP)

                // 上下補助グリッド（破線）＋中央基準線（実線）
                drawLine(gridLineColor, Offset(0f, h * 0.25f), Offset(w, h * 0.25f), 0.75.dp.toPx(), pathEffect = dashEffect)
                drawLine(gridLineColor, Offset(0f, h * 0.75f), Offset(w, h * 0.75f), 0.75.dp.toPx(), pathEffect = dashEffect)
                drawLine(zeroLineColor, Offset(0f, yMid), Offset(w, yMid), 1.dp.toPx())

                // 未反映区間のハッチング（斜線）
                if (analyzingThroughPly != null && analyzingThroughPly < effectiveMaxPly) {
                    val hatchStartX = xOf(analyzingThroughPly.coerceAtLeast(0))
                    clipRect(left = hatchStartX, top = 0f, right = w, bottom = h) {
                        val step = 10.dp.toPx()
                        var x = hatchStartX - h
                        while (x < w) {
                            drawLine(
                                color = hatchColor.copy(alpha = 0.35f),
                                start = Offset(x, h),
                                end = Offset(x + h, 0f),
                                strokeWidth = 1.dp.toPx(),
                            )
                            x += step
                        }
                    }
                }

                if (points.size >= 2) {
                    val offsets = points.map { Offset(xOf(it.ply), yOf(it.clampedCp)) }
                    val linePath = buildSmoothGraphPath(offsets, minY = 2.dp.toPx(), maxY = h - 2.dp.toPx())
                    val areaPath = Path().apply {
                        addPath(linePath)
                        lineTo(offsets.last().x, yMid)
                        lineTo(offsets.first().x, yMid)
                        close()
                    }
                    val strokeStyle = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)

                    // 中央より上（自分有利）= 紺青グラデーション面塗り＋紺青線
                    clipRect(left = 0f, top = 0f, right = w, bottom = yMid) {
                        drawPath(
                            path = areaPath,
                            brush = Brush.verticalGradient(
                                0f to primaryColor.copy(alpha = 0.24f),
                                1f to primaryColor.copy(alpha = 0.03f),
                                startY = 0f,
                                endY = yMid,
                            ),
                        )
                        drawPath(path = linePath, color = primaryColor, style = strokeStyle)
                    }
                    // 中央より下（相手有利）= 朱グラデーション面塗り＋朱線
                    clipRect(left = 0f, top = yMid, right = w, bottom = h) {
                        drawPath(
                            path = areaPath,
                            brush = Brush.verticalGradient(
                                0f to markerColor.copy(alpha = 0.03f),
                                1f to markerColor.copy(alpha = 0.20f),
                                startY = yMid,
                                endY = h,
                            ),
                        )
                        drawPath(path = linePath, color = markerColor, style = strokeStyle)
                    }
                }

                // 悪手マーカー（縦ガイド破線＋白縁朱リング）
                val byPly = points.associateBy { it.ply }
                for (ply in blunderPlies) {
                    val p = byPly[ply] ?: continue
                    val center = Offset(xOf(p.ply), yOf(p.clampedCp))
                    drawLine(
                        color = markerColor.copy(alpha = 0.22f),
                        start = Offset(center.x, 0f),
                        end = Offset(center.x, h),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = dashEffect,
                    )
                    drawCircle(color = markerHaloColor, radius = 4.5.dp.toPx(), center = center)
                    drawCircle(color = markerColor, radius = 4.5.dp.toPx(), center = center, style = Stroke(width = 2.dp.toPx()))
                }

                // 反映先端（watermark直前のply）の卵黄ドット
                if (analyzingThroughPly != null) {
                    byPly[analyzingThroughPly - 1]?.let { p ->
                        val center = Offset(xOf(p.ply), yOf(p.clampedCp))
                        drawCircle(color = markerHaloColor, radius = 5.dp.toPx(), center = center)
                        drawCircle(color = frontierColor, radius = 3.5.dp.toPx(), center = center)
                    }
                }

                // 現在手カーソル（破線ガイド＋ハロー付きアクティブドット）
                if (currentPly != null) {
                    val clampedCurrent = currentPly.coerceIn(0, effectiveMaxPly)
                    val x = xOf(clampedCurrent)
                    drawLine(
                        color = currentPlyLineColor,
                        start = Offset(x, 0f),
                        end = Offset(x, h),
                        strokeWidth = 1.1.dp.toPx(),
                        pathEffect = cursorDash,
                    )
                    byPly[clampedCurrent]?.let { p ->
                        val center = Offset(x, yOf(p.clampedCp))
                        val dotColor = if (p.clampedCp >= 0) primaryColor else markerColor
                        drawCircle(color = dotColor.copy(alpha = 0.18f), radius = 7.dp.toPx(), center = center)
                        drawCircle(color = dotColor, radius = 3.8.dp.toPx(), center = center)
                        drawCircle(color = markerHaloColor, radius = 3.8.dp.toPx(), center = center, style = Stroke(width = 1.5.dp.toPx()))
                    }
                }
            }
            if (timeGraphData != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        stringResource(Res.string.eval_graph_remaining_time_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = shogiColors.ink2,
                    )
                    if (timeGraphData.byoyomiPoints.isNotEmpty()) {
                        Text(
                            stringResource(Res.string.eval_graph_byoyomi_time_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = shogiColors.ink2,
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        formatMoveTime(timeGraphData.mainTimeMaxSeconds, stringResource(Res.string.eval_graph_time_unknown)),
                        style = MaterialTheme.typography.bodySmall,
                        color = shogiColors.ink3,
                    )
                    timeGraphData.byoyomiMaxSeconds?.let { maxSeconds ->
                        Text(
                            stringResource(Res.string.duration_seconds, maxSeconds),
                            style = MaterialTheme.typography.bodySmall,
                            color = shogiColors.ink3,
                        )
                    }
                }
                if (timeGraphData.remainingPoints.any { it.seconds != null } || timeGraphData.byoyomiPoints.isNotEmpty()) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(68.dp)
                            .padding(top = 4.dp)
                            .testTag("remaining_time_graph_canvas")
                            .graphGestures(
                                effectiveMaxPly = effectiveMaxPly,
                                interactive = interactive,
                                enabled = enabled,
                                onPlyTapped = onPlyTapped,
                                onPlyDragged = onPlyDragged,
                            ),
                    ) {
                        val w = size.width
                        val h = size.height
                        val baseline = h - 8.dp.toPx()
                        val mainMaxSeconds = timeGraphData.mainTimeMaxSeconds
                        val byoyomiMaxSeconds = timeGraphData.byoyomiMaxSeconds ?: 1
                        val byoyomiStartPly = timeGraphData.byoyomiPoints.minOfOrNull { it.ply }
                        val dashEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()), 0f)
                        val cursorDash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx()), 0f)
                        fun xOf(ply: Int): Float = w * ply / effectiveMaxPly
                        fun remainingY(seconds: Int): Float = (baseline - 4.dp.toPx()) *
                            (1f - seconds.toFloat() / mainMaxSeconds) + 4.dp.toPx()

                        // 秒読みゾーン背景（淡い卵黄面＋繊細な斜線ハッチング＋境界破線）
                        byoyomiStartPly?.let { startPly ->
                            val startX = xOf(startPly)
                            drawRect(
                                color = shogiColors.highlightSoft.copy(alpha = 0.55f),
                                topLeft = Offset(startX, 0f),
                                size = Size(w - startX, baseline),
                            )
                            clipRect(left = startX, top = 0f, right = w, bottom = baseline) {
                                val step = 8.dp.toPx()
                                var hx = startX - baseline
                                while (hx < w) {
                                    drawLine(
                                        color = shogiColors.highlight.copy(alpha = 0.28f),
                                        start = Offset(hx, baseline),
                                        end = Offset(hx + baseline, 0f),
                                        strokeWidth = 1.5.dp.toPx(),
                                    )
                                    hx += step
                                }
                            }
                            drawLine(
                                color = shogiColors.ink3.copy(alpha = 0.75f),
                                start = Offset(startX, 0f),
                                end = Offset(startX, baseline),
                                strokeWidth = 1.dp.toPx(),
                                pathEffect = cursorDash,
                            )
                        }

                        // 中間補助破線＋ベースライン
                        drawLine(gridLineColor, Offset(0f, baseline * 0.5f), Offset(w, baseline * 0.5f), 0.75.dp.toPx(), pathEffect = dashEffect)
                        drawLine(zeroLineColor, Offset(0f, baseline), Offset(w, baseline), 1.dp.toPx())

                        // 持ち時間（面塗り＋滑らか曲線）
                        val distinctSides = timeGraphData.remainingPoints.map { it.side }.distinct()
                        listOf(ClockSide.SENTE, ClockSide.GOTE).forEach { side ->
                            val sidePoints = timeGraphData.remainingPoints.filter { it.side == side }
                            val isPrimaryCurve = distinctSides.size == 1 || side == ClockSide.SENTE
                            val strokeColor = if (isPrimaryCurve) primaryColor else shogiColors.ink2

                            // 連続する有効点ごとにセグメント化して曲線＋面塗り
                            val segments = mutableListOf<MutableList<RemainingTimeGraphPoint>>()
                            for (pt in sidePoints) {
                                if (pt.seconds == null) {
                                    if (segments.isNotEmpty() && segments.last().isNotEmpty()) segments += mutableListOf<RemainingTimeGraphPoint>()
                                } else {
                                    val current = segments.lastOrNull()
                                    if (current == null || (current.isNotEmpty() && pt.ply - current.last().ply != 2)) {
                                        segments += mutableListOf(pt)
                                    } else {
                                        current += pt
                                    }
                                }
                            }
                            for (seg in segments) {
                                if (seg.size >= 2) {
                                    val pts = seg.map { Offset(xOf(it.ply), remainingY(it.seconds!!)) }
                                    val path = buildSmoothGraphPath(pts, minY = 2.dp.toPx(), maxY = baseline)
                                    if (isPrimaryCurve) {
                                        val area = Path().apply {
                                            addPath(path)
                                            lineTo(pts.last().x, baseline)
                                            lineTo(pts.first().x, baseline)
                                            close()
                                        }
                                        drawPath(
                                            path = area,
                                            brush = Brush.verticalGradient(
                                                0f to strokeColor.copy(alpha = 0.18f),
                                                1f to strokeColor.copy(alpha = 0.02f),
                                                startY = 0f,
                                                endY = baseline,
                                            ),
                                        )
                                    }
                                    drawPath(
                                        path = path,
                                        color = strokeColor,
                                        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                                    )
                                } else if (seg.size == 1) {
                                    val p = seg.first()
                                    drawCircle(strokeColor, radius = 2.5.dp.toPx(), center = Offset(xOf(p.ply), remainingY(p.seconds!!)))
                                }
                            }
                            // 持ち時間中の悪手点に白縁朱リング
                            sidePoints.forEach { pt ->
                                if (pt.seconds != null && pt.ply in blunderPlies) {
                                    val c = Offset(xOf(pt.ply), remainingY(pt.seconds))
                                    drawCircle(markerHaloColor, radius = 3.8.dp.toPx(), center = c)
                                    drawCircle(markerColor, radius = 3.8.dp.toPx(), center = c, style = Stroke(width = 1.8.dp.toPx()))
                                }
                            }
                        }

                        // 秒読み消費秒数（角丸バー・悪手は朱）
                        val barWidth = 5.dp.toPx()
                        val corner = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                        for (point in timeGraphData.byoyomiPoints) {
                            val x = xOf(point.ply)
                            val seconds = point.seconds
                            val isBlunder = point.ply in blunderPlies
                            val barColor = when {
                                isBlunder -> markerColor.copy(alpha = 0.92f)
                                distinctSides.size > 1 && point.side == ClockSide.GOTE -> primaryColor.copy(alpha = 0.72f)
                                else -> neutralBarColor
                            }
                            if (seconds == null) {
                                drawLine(hatchColor, Offset(x - 3.dp.toPx(), baseline - 8.dp.toPx()), Offset(x + 3.dp.toPx(), baseline - 2.dp.toPx()), 1.dp.toPx())
                                drawLine(hatchColor, Offset(x - 3.dp.toPx(), baseline - 2.dp.toPx()), Offset(x + 3.dp.toPx(), baseline - 8.dp.toPx()), 1.dp.toPx())
                            } else if (seconds == 0) {
                                drawCircle(barColor, radius = 2.5.dp.toPx(), center = Offset(x, baseline))
                            } else {
                                val barHeight = ((baseline - 8.dp.toPx()) * seconds / byoyomiMaxSeconds).coerceAtLeast(3.dp.toPx())
                                drawRoundRect(
                                    color = barColor,
                                    topLeft = Offset(x - barWidth / 2f, baseline - barHeight),
                                    size = Size(barWidth, barHeight),
                                    cornerRadius = corner,
                                )
                            }
                        }

                        currentPly?.let { ply ->
                            val x = xOf(ply.coerceIn(0, effectiveMaxPly))
                            drawLine(currentPlyLineColor, Offset(x, 0f), Offset(x, h), 1.1.dp.toPx(), pathEffect = cursorDash)
                        }
                    }
                    Text(
                        if (timeGraphData.remainingPoints.map { it.side }.distinct().size == 1) {
                            stringResource(Res.string.eval_graph_remaining_time_self_legend)
                        } else {
                            stringResource(Res.string.eval_graph_remaining_time_legend)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = shogiColors.ink3,
                    )
                    if (timeGraphData.byoyomiPoints.isNotEmpty()) {
                        Text(
                            stringResource(Res.string.eval_graph_byoyomi_time_legend),
                            style = MaterialTheme.typography.bodySmall,
                            color = shogiColors.ink3,
                        )
                    }
                } else {
                    Text(stringResource(Res.string.eval_graph_time_none), style = MaterialTheme.typography.bodySmall, color = shogiColors.ink3)
                }
            }
        }
    }
}
