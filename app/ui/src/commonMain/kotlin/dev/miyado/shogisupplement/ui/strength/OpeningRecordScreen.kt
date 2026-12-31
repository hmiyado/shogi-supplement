package dev.miyado.shogisupplement.ui.strength

import dev.miyado.shogisupplement.ui.common.topAppBarInsets
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.miyado.shogisupplement.db.OpeningGame
import dev.miyado.shogisupplement.db.OpeningGameFilter
import dev.miyado.shogisupplement.db.OpeningPerspective
import dev.miyado.shogisupplement.db.OpeningWinRateRow
import dev.miyado.shogisupplement.db.openingWinRateRows
import dev.miyado.shogisupplement.db.style
import dev.miyado.shogisupplement.ui.common.adaptiveContentWidth
import dev.miyado.shogisupplement.ui.common.scaffoldContentInsets
import dev.miyado.shogisupplement.ui.gamelist.GameListCountText
import dev.miyado.shogisupplement.ui.gamelist.GameListFilterButton
import dev.miyado.shogisupplement.ui.generated.resources.*
import dev.miyado.shogisupplement.analytics.AnalyticsEvent
import dev.miyado.shogisupplement.ui.common.LocalAnalyticsTracker
import dev.miyado.shogisupplement.ui.report.BoardTabRow
import dev.miyado.shogisupplement.ui.theme.TextStyleData
import dev.miyado.shogisupplement.ui.theme.TextStyleDataLarge
import dev.miyado.shogisupplement.ui.theme.shogiColors
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.vectorResource

private val WinRateBarHeight = 10.dp
private val WinRateBarGap = 2.dp
private val BreakdownRecordWidth = 120.dp
private val BreakdownRateWidth = 52.dp

private val OpeningGameFilterSaver = listSaver<OpeningGameFilter, Any?>(
    save = { listOf(it.ownStyles.toList(), it.opponentStyles.toList(), it.source, it.timeControl, it.side) },
    restore = { saved ->
        fun styles(index: Int) = (saved[index] as List<*>).filterIsInstance<String>().toSet()
        OpeningGameFilter(styles(0), styles(1), saved[2] as String?, saved[3] as String?, saved[4] as String?)
    },
)

/** @param owner 対局の持ち主。表示条件は持ち主ごとに保存し、別のアカウントへ引き継がない。 */
@Composable
fun OpeningRecordScreen(
    games: List<OpeningGame>,
    onBack: () -> Unit,
    onShare: () -> Unit = {},
    owner: String? = null,
) {
    key(owner) { OpeningRecordContent(games, onBack, onShare) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OpeningRecordContent(games: List<OpeningGame>, onBack: () -> Unit, onShare: () -> Unit) {
    var perspective by rememberSaveable { mutableStateOf(OpeningPerspective.OWN) }
    var filter by rememberSaveable(stateSaver = OpeningGameFilterSaver) { mutableStateOf(OpeningGameFilter()) }
    var draft by rememberSaveable(stateSaver = OpeningGameFilterSaver) { mutableStateOf(OpeningGameFilter()) }
    var showFilter by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable(perspective) { mutableStateOf(emptyList<String>()) }
    val shown = remember(games, filter) { games.filter(filter::matches) }
    val rows = remember(shown, perspective) { shown.openingWinRateRows(perspective) }

    Scaffold(
        contentWindowInsets = scaffoldContentInsets(),
        topBar = {
            TopAppBar(
                windowInsets = topAppBarInsets(),
                title = { Text(stringResource(Res.string.opening_record_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            vectorResource(Res.drawable.ic_auto_mirrored_filled_arrow_back),
                            contentDescription = stringResource(Res.string.back),
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onShare) {
                        Icon(
                            vectorResource(Res.drawable.ic_outlined_share),
                            contentDescription = stringResource(Res.string.share_screen),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).adaptiveContentWidth()) {
            val analytics = LocalAnalyticsTracker.current
            BoardTabRow(
                labels = listOf(
                    stringResource(Res.string.opening_record_tab_own),
                    stringResource(Res.string.opening_record_tab_opponent),
                ),
                selected = perspective.ordinal,
                onSelect = {
                    val next = OpeningPerspective.entries[it]
                    if (next != perspective) {
                        perspective = next
                        analytics.track(AnalyticsEvent.TabSelected("opening_record", next.name.lowercase()))
                    }
                },
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GameListFilterButton(activeCount = filter.activeCount, onClick = {
                    draft = filter
                    showFilter = true
                })
                GameListCountText(shownCount = shown.size, totalCount = games.size)
            }
            if (rows.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(Res.string.opening_record_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.shogiColors.ink2,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(rows, key = { it.key }) { row ->
                        OpeningRecordCard(
                            row = row,
                            perspective = perspective,
                            breakdown = if (row.key in expanded) {
                                shown.filter { it.style(perspective) == row.style }.openingWinRateRows(perspective.other)
                            } else {
                                null
                            },
                            onToggle = {
                                expanded = if (row.key in expanded) expanded - row.key else expanded + row.key
                            },
                        )
                    }
                }
            }
        }
    }

    if (showFilter) {
        OpeningRecordFilterSheet(
            games = games,
            filter = draft,
            onFilterChange = { draft = it },
            onApply = {
                filter = draft
                showFilter = false
            },
            onClear = {
                filter = OpeningGameFilter()
                showFilter = false
            },
            onDismiss = { showFilter = false },
        )
    }
}

private val OpeningWinRateRow.key: String get() = style.orEmpty()

@Composable
private fun OpeningRecordCard(
    row: OpeningWinRateRow,
    perspective: OpeningPerspective,
    breakdown: List<OpeningWinRateRow>?,
    onToggle: () -> Unit,
) {
    val colors = MaterialTheme.shogiColors
    val own = perspective == OpeningPerspective.OWN
    Card(
        onClick = onToggle,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("opening_record_${row.key}")
            .semantics {
                if (breakdown == null) expand { onToggle(); true } else collapse { onToggle(); true }
            },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val name = openingStyleLabel(row.style)
                Text(
                    if (own) name else stringResource(Res.string.opening_record_versus, name),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    stringResource(if (own) Res.string.opening_record_usage else Res.string.opening_record_encounter),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.ink2,
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    stringResource(Res.string.opening_record_share, oneDecimalPercent(row.share)),
                    style = TextStyleData,
                    color = colors.ink2,
                )
            }
            Text(winRateText(row), style = TextStyleDataLarge.copy(fontSize = MaterialTheme.typography.titleLarge.fontSize))
            Spacer(Modifier.height(4.dp))
            WinRateBar(row)
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth()) {
                Text(
                    stringResource(Res.string.opening_record_wins, row.wins),
                    style = TextStyleData,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                if (row.draws > 0) {
                    Text(
                        stringResource(Res.string.opening_record_draws, row.draws),
                        style = TextStyleData,
                        color = colors.ink2,
                    )
                }
                Text(
                    stringResource(Res.string.opening_record_losses, row.losses),
                    style = TextStyleData,
                    color = colors.loss,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1f),
                )
            }
            if (breakdown != null) {
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = colors.line)
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(
                        if (own) Res.string.opening_record_opponent_styles else Res.string.opening_record_own_styles,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.ink2,
                )
                breakdown.forEach { BreakdownRow(it) }
            }
        }
    }
}

@Composable
private fun WinRateBar(row: OpeningWinRateRow) {
    val colors = MaterialTheme.shogiColors
    val decided = row.wins + row.losses
    Row(
        Modifier
            .fillMaxWidth()
            .height(WinRateBarHeight)
            .clip(RoundedCornerShape(2.dp))
            .then(if (decided == 0) Modifier.background(colors.line) else Modifier),
        horizontalArrangement = Arrangement.spacedBy(WinRateBarGap),
    ) {
        if (row.wins > 0) {
            Box(Modifier.weight(row.wins.toFloat()).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
        }
        if (row.losses > 0) {
            Box(Modifier.weight(row.losses.toFloat()).fillMaxHeight().background(colors.loss))
        }
    }
}

@Composable
private fun BreakdownRow(row: OpeningWinRateRow) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(openingStyleLabel(row.style), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(
            winsAndLossesText(row),
            style = TextStyleData,
            textAlign = TextAlign.End,
            modifier = Modifier.width(BreakdownRecordWidth),
        )
        Text(
            winRateText(row),
            style = TextStyleData,
            textAlign = TextAlign.End,
            modifier = Modifier.width(BreakdownRateWidth),
        )
    }
}

/** 最も多く指した自分の戦型の成績。 */
@Composable
internal fun OpeningRecordEntryCard(games: List<OpeningGame>, onClick: () -> Unit) {
    val top = remember(games) { games.openingWinRateRows(OpeningPerspective.OWN).firstOrNull() }
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().testTag("opening_record_entry"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(Res.string.opening_record_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    vectorResource(Res.drawable.ic_auto_mirrored_filled_keyboard_arrow_right),
                    contentDescription = null,
                    tint = MaterialTheme.shogiColors.ink3,
                )
            }
            Spacer(Modifier.height(4.dp))
            if (top == null) {
                Text(
                    stringResource(Res.string.opening_record_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.shogiColors.ink2,
                )
            } else {
                BreakdownRow(top)
            }
        }
    }
}

@Composable
private fun openingStyleLabel(style: String?): String = style ?: stringResource(Res.string.opening_record_unclassified)

@Composable
private fun winsAndLossesText(row: OpeningWinRateRow): String =
    stringResource(Res.string.repertoire_games_record_no_decided, row.wins, row.losses)

@Composable
private fun winRateText(row: OpeningWinRateRow): String = row.winRate
    ?.let { stringResource(Res.string.mate_statistics_percent, (it * 100).roundToInt()) }
    ?: stringResource(Res.string.mate_statistics_missing)

private fun oneDecimalPercent(ratio: Double): String {
    val tenths = (ratio * 1000).roundToInt()
    return "${tenths / 10}.${tenths % 10}"
}
