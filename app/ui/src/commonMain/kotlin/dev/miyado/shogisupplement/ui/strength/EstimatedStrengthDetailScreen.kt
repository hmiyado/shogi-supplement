package dev.miyado.shogisupplement.ui.strength

import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import org.jetbrains.compose.resources.vectorResource

import dev.miyado.shogisupplement.ui.text.UiStrings

import org.jetbrains.compose.resources.stringResource
import dev.miyado.shogisupplement.ui.generated.resources.*

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.miyado.shogisupplement.ui.common.adaptiveContentWidth
import dev.miyado.shogisupplement.ui.common.scaffoldContentInsets
import dev.miyado.shogisupplement.ui.theme.TextStyleData
import dev.miyado.shogisupplement.ui.theme.TextStyleDataLarge
import dev.miyado.shogisupplement.ui.theme.shogiColors
import dev.miyado.shogisupplement.strength.formatStrengthDecimal
import kotlin.math.roundToInt

/**
 * 推定棋力詳細画面。現在の推定棋力（対局サービスでの最高段級位を併記）／推定棋力の推移／対局サービスの3カード構成。
 * 対局サービスの編集ダイアログ自体は持たず、[onEditAccounts] で呼び出し元にホイストする。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EstimatedStrengthDetailScreen(
    data: StrengthDetailData,
    onBack: () -> Unit,
    onEditAccounts: () -> Unit,
    onShare: () -> Unit = {},
) {
    Scaffold(
        contentWindowInsets = scaffoldContentInsets(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(Res.string.strength_detail_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = vectorResource(Res.drawable.ic_auto_mirrored_filled_arrow_back),
                            contentDescription = stringResource(Res.string.back),
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onShare) {
                        Icon(vectorResource(Res.drawable.ic_outlined_share), contentDescription = stringResource(Res.string.share_screen))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).adaptiveContentWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { OverviewCard(data) }
            if (data.trend.isNotEmpty()) {
                item { TrendCard(data) }
            }
            item { MateStatisticsCard(data.mateStatistics) }
            item { AccountsCard(data.services, onEditAccounts) }
        }
    }
}

// ─── 現在の推定棋力 ─────────────────────────────────────────────────────────────

@Composable
private fun OverviewCard(data: StrengthDetailData) {
    val shogiColors = MaterialTheme.shogiColors
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(
                    stringResource(Res.string.strength_detail_eyebrow),
                    style = MaterialTheme.typography.labelMedium,
                    color = shogiColors.ink2,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = formatStrengthDecimal(data.deviation),
                    style = TextStyleDataLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    UiStrings.strengthDetailRange(data.rangeLow, data.rangeHigh),
                    style = TextStyleData,
                    color = shogiColors.ink2,
                )
            }
            if (data.bestRank != null) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        stringResource(Res.string.strength_detail_best_rank_caption),
                        style = MaterialTheme.typography.labelMedium,
                        color = shogiColors.ink2,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        data.bestRank.label,
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        data.bestRank.ruleLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = shogiColors.ink2,
                    )
                }
            }
        }
    }
}

// ─── 推定棋力の推移 ─────────────────────────────────────────────────────────────

private const val TREND_CHART_HEIGHT_DP = 160

@Composable
private fun TrendCard(data: StrengthDetailData) {
    var average by rememberSaveable { mutableStateOf(true) }
    var periodName by rememberSaveable { mutableStateOf(TrendPeriod.MONTH.name) }
    val period = TrendPeriod.valueOf(periodName)
    val games = remember(data, period) { data.trend.inPeriod(period) }
    val averages = remember(data, period) { data.movingAverage.inPeriod(period) }
    val daily = average && averages.isNotEmpty()
    val trend = if (daily) averages else games
    val bounds = remember(data, period) { games + averages }
    val shogiColors = MaterialTheme.shogiColors
    var selectedIndex by remember(trend) { mutableStateOf(trend.lastIndex) }
    val selected = trend[selectedIndex]

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp, 16.dp, 16.dp, 12.dp)) {
            androidx.compose.foundation.layout.FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(Res.string.strength_detail_trend_title),
                    style = MaterialTheme.typography.titleMedium)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TrendSelector(period, TrendPeriod.entries, { option ->
                        stringResource(when (option) {
                            TrendPeriod.WEEK -> Res.string.strength_period_week
                            TrendPeriod.MONTH -> Res.string.strength_period_month
                            TrendPeriod.QUARTER -> Res.string.strength_period_quarter
                            TrendPeriod.YEAR -> Res.string.strength_period_year
                            TrendPeriod.ALL -> Res.string.text_game_list_filter_period_all
                        })
                    }) { periodName = it.name }
                    if (averages.isNotEmpty()) {
                        TrendSelector(daily, listOf(true, false), {
                            stringResource(if (it) Res.string.strength_trend_average else Res.string.strength_trend_games)
                        }) { average = it }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))

            val minY = remember(bounds) { bounds.minOf { it.deviation - it.deviationWidth } - 3 }
            val maxY = remember(bounds) { bounds.maxOf { it.deviation + it.deviationWidth } + 3 }
            Row(Modifier.fillMaxWidth().height(TREND_CHART_HEIGHT_DP.dp)) {
                Column(
                    modifier = Modifier.width(48.dp).fillMaxHeight().padding(vertical = 2.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(formatStrengthDecimal(maxY), style = TextStyleData, color = shogiColors.ink3)
                    Text(formatStrengthDecimal((minY + maxY) / 2), style = TextStyleData, color = shogiColors.ink3)
                    Text(formatStrengthDecimal(minY), style = TextStyleData, color = shogiColors.ink3)
                }
                Spacer(Modifier.width(4.dp))
                TrendChart(
                    trend = trend,
                    minY = minY,
                    maxY = maxY,
                    selectedIndex = selectedIndex,
                    onSelect = { selectedIndex = it },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
            TrendDateLabels(trend, games.size, selectedIndex)

            Spacer(Modifier.height(8.dp))
            SelectedGameRow(selected)
            Spacer(Modifier.height(10.dp))
            Text(
                stringResource(Res.string.strength_detail_trend_caption),
                style = MaterialTheme.typography.labelSmall,
                color = shogiColors.ink2,
            )
        }
    }
}

@Composable
private fun TrendDateLabels(points: List<StrengthTrendPoint>, games: Int, selectedIndex: Int) {
    val colors = MaterialTheme.shogiColors
    val positions = remember(points) { trendPositions(points) }
    val crossesYear = trendYear(points.first().day) != trendYear(points.last().day)
    val labels = remember(points, selectedIndex) {
        val step = (points.size / 12).coerceAtLeast(1)
        val ticks = if (points.first().gameId == null) (points.indices step step).toList() else emptyList()
        (ticks + listOf(0, selectedIndex, points.lastIndex)).distinct().sorted()
    }
    androidx.compose.ui.layout.Layout(
        modifier = Modifier.fillMaxWidth().padding(start = 52.dp, top = 4.dp),
        content = {
            Text(UiStrings.strengthDetailTrendLabel(games),
                style = MaterialTheme.typography.labelMedium, color = colors.ink2)
            labels.forEach { index ->
                val point = points[index]
                val label = if (crossesYear) stringResource(Res.string.strength_period_date,
                    trendYear(point.day).toString(), point.dateLabel) else point.dateLabel
                Text(label, style = TextStyleData,
                    color = if (index == selectedIndex) MaterialTheme.colorScheme.primary else colors.ink3)
            }
        },
    ) { children, constraints ->
        val items = children.map { it.measure(constraints.copy(minWidth = 0)) }
        val width = constraints.maxWidth
        val gap = 6.dp.roundToPx()
        layout(width, items.maxOf { it.height }) {
            val occupied = mutableListOf<IntRange>()
            fun place(item: Int, fraction: Float) {
                val box = items[item]
                val x = (fraction * width - box.width / 2f).roundToInt().coerceIn(0, width - box.width)
                if (occupied.any { x < it.last + gap && x + box.width + gap > it.first }) return
                box.place(x, 0)
                occupied += x..(x + box.width)
            }
            place(1, positions.first())
            if (labels.size > 1) place(labels.size, positions.last())
            place(0, if (labels.size == 1) 1f else 0.5f)
            for (i in 1 until labels.lastIndex) place(i + 1, positions[labels[i]])
        }
    }
}

@Composable
private fun <T> TrendSelector(value: T, options: List<T>, label: @Composable (T) -> String, select: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val colors = MaterialTheme.shogiColors
    val primary = MaterialTheme.colorScheme.primary
    Box {
        Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button) { expanded = true },
            contentAlignment = Alignment.Center) {
            Row(
                Modifier.heightIn(min = 28.dp)
                    .border(1.dp, if (expanded) primary else colors.line, RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label(value), style = MaterialTheme.typography.labelMedium, color = primary)
                Icon(vectorResource(Res.drawable.ic_filled_keyboard_arrow_down), null, tint = primary)
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { mode ->
                val active = value == mode
                DropdownMenuItem(
                    modifier = Modifier.semantics { selected = active }
                        .then(if (active) Modifier.background(colors.primarySoft) else Modifier),
                    text = { Text(label(mode)) },
                    leadingIcon = { if (active) Text(stringResource(Res.string.strength_trend_check), color = primary) },
                    onClick = { select(mode); expanded = false },
                )
            }
        }
    }
}

@Composable
private fun TrendChart(
    trend: List<StrengthTrendPoint>,
    minY: Double,
    maxY: Double,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shogiColors = MaterialTheme.shogiColors
    val gridColor = shogiColors.line
    val lineColor = MaterialTheme.colorScheme.primary
    val confidenceColor = shogiColors.primarySoft
    val dotStroke = MaterialTheme.colorScheme.surface
    val positions = remember(trend) { trendPositions(trend) }
    val yRange = (maxY - minY).coerceAtLeast(1.0)

    Canvas(
        modifier = modifier.testTag("strengthTrend").pointerInput(trend) {
            detectTapGestures { offset ->
                onSelect(if (trend.first().gameId != null) nearestPointIndex(offset.x, size.width, trend.size)
                    else closestDay(positions, offset.x / size.width.coerceAtLeast(1)))
            }
        },
    ) {
        val w = size.width
        val h = size.height
        fun xOf(i: Int): Float = w * positions[i]
        fun yOf(v: Double): Float = h - h * ((v - minY) / yRange).toFloat()

        listOf(0f, 0.5f, 1f).forEach { frac ->
            val y = h * frac
            drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1.dp.toPx())
        }

        if (trend.size >= 2) {
            val upper = trend.mapIndexed { i, p -> Offset(xOf(i), yOf(p.deviation + p.deviationWidth)) }
            val lower = trend.mapIndexed { i, p -> Offset(xOf(i), yOf(p.deviation - p.deviationWidth)) }
            val band = Path().apply {
                moveTo(upper.first().x, upper.first().y)
                upper.drop(1).forEach { lineTo(it.x, it.y) }
                lower.reversed().forEach { lineTo(it.x, it.y) }
                close()
            }
            drawPath(band, color = confidenceColor)

            for (i in 0 until trend.size - 1) {
                drawLine(
                    color = lineColor,
                    start = Offset(xOf(i), yOf(trend[i].deviation)),
                    end = Offset(xOf(i + 1), yOf(trend[i + 1].deviation)),
                    strokeWidth = 2.5.dp.toPx(),
                )
            }
        }

        if (trend.size == 1) {
            val point = trend.first()
            val top = yOf(point.deviation + point.deviationWidth)
            val bottom = yOf(point.deviation - point.deviationWidth)
            val width = 24.dp.toPx().coerceAtMost(w)
            drawRect(confidenceColor, Offset((w - width) / 2, top),
                androidx.compose.ui.geometry.Size(width, bottom - top))
        }
        trend.forEachIndexed { i, p ->
            drawCircle(lineColor, radius = 3.dp.toPx(), center = Offset(xOf(i), yOf(p.deviation)))
        }
        val center = Offset(xOf(selectedIndex), yOf(trend[selectedIndex].deviation))
        drawCircle(dotStroke, radius = 7.dp.toPx(), center = center)
        drawCircle(lineColor, radius = 6.dp.toPx(), center = center)
    }
}

/** タップ位置のxから最も近い点のインデックスを返す。 */
internal fun nearestPointIndex(x: Float, widthPx: Int, pointCount: Int): Int {
    if (pointCount <= 1 || widthPx <= 0) return 0
    val step = widthPx.toFloat() / (pointCount - 1)
    return (x / step).roundToInt().coerceIn(0, pointCount - 1)
}

@Composable
private fun SelectedGameRow(point: StrengthTrendPoint) {
    val shogiColors = MaterialTheme.shogiColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(shogiColors.surface2, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val (blunders, matched, sampled) = point.counts
        fun percent(n: Int) = (n.toDouble() / sampled * 100).roundToInt()
        val unset = stringResource(Res.string.strength_detail_rule_unset)
        val meta = UiStrings.strengthDetailSelectedMeta(
            if (sampled > 0) UiStrings.blunderRateValue(percent(blunders), blunders, sampled) else unset,
            if (sampled > 0) UiStrings.matchRateValue(percent(matched), matched, sampled) else unset,
        )
        Text(meta, modifier = Modifier.weight(1f).padding(end = 6.dp), style = MaterialTheme.typography.labelMedium, color = shogiColors.ink2)
        Text(
            formatStrengthDecimal(point.deviation),
            style = TextStyleData.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

// ─── 対局サービス ───────────────────────────────────────────────────────────────

@Composable
private fun AccountsCard(services: List<StrengthDetailService>, onEdit: () -> Unit) {
    val shogiColors = MaterialTheme.shogiColors
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(Res.string.strength_detail_accounts_title), style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = onEdit) {
                    Text(stringResource(Res.string.strength_detail_accounts_edit), style = MaterialTheme.typography.labelMedium)
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                stringResource(Res.string.strength_detail_accounts_lede),
                style = MaterialTheme.typography.labelMedium,
                color = shogiColors.ink2,
            )
            if (services.isEmpty()) {
                Spacer(Modifier.height(14.dp))
                Text(
                    stringResource(Res.string.strength_detail_accounts_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = shogiColors.ink3,
                )
            } else {
                services.forEachIndexed { index, service ->
                    if (index > 0) {
                        Spacer(Modifier.height(14.dp))
                        HorizontalDivider(color = shogiColors.line)
                    }
                    ServiceBlock(service, isFirst = index == 0)
                }
            }
        }
    }
}

@Composable
private fun ServiceBlock(service: StrengthDetailService, isFirst: Boolean) {
    val shogiColors = MaterialTheme.shogiColors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = if (isFirst) 12.dp else 14.dp),
    ) {
        Text(service.label, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(3.dp))
        Text(
            service.accountName ?: stringResource(Res.string.strength_detail_account_name_unset),
            style = MaterialTheme.typography.labelMedium,
            color = if (service.accountName == null) shogiColors.ink3 else shogiColors.ink2,
        )
        if (service.rules.isNotEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                service.rules.forEach { rule -> ServiceRuleRow(rule) }
            }
        } else if (service.ratingText != null) {
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(Res.string.strength_detail_lishogi_rating_label), style = MaterialTheme.typography.bodyMedium)
                Text(service.ratingText, style = TextStyleData.copy(fontSize = 13.sp))
            }
        }
    }
}

@Composable
private fun ServiceRuleRow(rule: StrengthDetailServiceRule) {
    val shogiColors = MaterialTheme.shogiColors
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(rule.ruleLabel, style = MaterialTheme.typography.bodyMedium)
        if (rule.rankLabel != null) {
            Text(rule.rankLabel, style = TextStyleData.copy(fontSize = 13.sp))
        } else {
            Text(
                stringResource(Res.string.strength_detail_rule_unset),
                style = MaterialTheme.typography.bodyMedium,
                color = shogiColors.ink3,
            )
        }
    }
}
