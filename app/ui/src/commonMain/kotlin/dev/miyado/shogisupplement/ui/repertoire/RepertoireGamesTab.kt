package dev.miyado.shogisupplement.ui.repertoire

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.miyado.shogisupplement.board.ShogiBoard
import dev.miyado.shogisupplement.notation.JapaneseNotation
import dev.miyado.shogisupplement.repertoire.RepertoireGameOutcome
import dev.miyado.shogisupplement.repertoire.RepertoireMatchedGame
import dev.miyado.shogisupplement.repertoire.RepertoirePositionLookupResult
import dev.miyado.shogisupplement.ui.common.formatDateTime
import dev.miyado.shogisupplement.ui.generated.resources.*
import dev.miyado.shogisupplement.ui.text.UiStrings
import dev.miyado.shogisupplement.ui.theme.IbmPlexMonoFamily
import dev.miyado.shogisupplement.ui.theme.shogiColors
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

@Composable
internal fun RepertoireGamesTab(
    currentSfen: String,
    lookup: RepertoirePositionLookupResult?,
    onSelectNextMove: (String) -> Unit,
    onOpenGame: ((gameId: Long, initialPly: Int) -> Unit)?,
    modifier: Modifier = Modifier,
    bottomInset: Dp = 0.dp,
) {
    val colors = MaterialTheme.shogiColors
    val scheme = MaterialTheme.colorScheme
    val board = remember(currentSfen) { runCatching { ShogiBoard.fromSfen(currentSfen) }.getOrNull() }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 12.dp + bottomInset),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (lookup == null) return@Column
        if (lookup.totalGames == 0) {
            Text(
                text = stringResource(Res.string.repertoire_games_empty_labelled),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.ink2,
                modifier = Modifier.padding(vertical = 12.dp),
            )
            return@Column
        }

        // 成績サマリー
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = scheme.surface,
            border = BorderStroke(1.dp, colors.line),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(Res.string.repertoire_games_summary_title),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.ink2,
                    )
                    Text(
                        text = stringResource(Res.string.repertoire_games_count, lookup.totalGames),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = IbmPlexMonoFamily,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = scheme.onSurface,
                    )
                }
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(Res.string.repertoire_games_record_title),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.ink2,
                    )
                    val decided = lookup.wins + lookup.losses
                    val recordText = if (decided > 0) {
                        val winRate = (lookup.wins * 100.0 / decided).roundToInt()
                        stringResource(Res.string.repertoire_games_record_value, lookup.wins, lookup.losses, winRate)
                    } else {
                        stringResource(Res.string.repertoire_games_record_no_decided, lookup.wins, lookup.losses)
                    }
                    Text(
                        text = recordText,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = IbmPlexMonoFamily,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = if (lookup.wins >= lookup.losses) scheme.primary else colors.loss,
                    )
                }
            }
        }

        // この局面での実戦の次の一手
        if (lookup.nextMoveStats.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = scheme.surface,
                border = BorderStroke(1.dp, colors.line),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(Res.string.repertoire_games_next_moves_title),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.ink2,
                    )
                    lookup.nextMoveStats.forEachIndexed { idx, stat ->
                        if (idx > 0) HorizontalDivider(color = colors.line.copy(alpha = 0.5f))
                        val moveText = board?.let {
                            runCatching { JapaneseNotation.format(stat.moveUsi, it) }.getOrNull()
                        } ?: stat.moveUsi
                        val decided = stat.wins + stat.losses
                        val winRatio = if (decided > 0) stat.wins.toFloat() / decided.toFloat() else 0.5f

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectNextMove(stat.moveUsi) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = moveText,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = scheme.onSurface,
                                modifier = Modifier.width(84.dp),
                            )
                            Text(
                                text = stringResource(
                                    Res.string.repertoire_games_next_move_stat,
                                    stat.count,
                                    stat.wins,
                                    stat.losses,
                                ),
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = IbmPlexMonoFamily),
                                color = colors.ink2,
                            )
                            Box(
                                modifier = Modifier
                                    .width(72.dp)
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(if (decided > 0) colors.lossSoft else colors.surface2),
                            ) {
                                if (decided > 0) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(winRatio.coerceIn(0f, 1f))
                                            .fillMaxHeight()
                                            .background(scheme.primary),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 該当する対局リスト
        Text(
            text = stringResource(Res.string.repertoire_games_list_title),
            style = MaterialTheme.typography.labelSmall,
            color = colors.ink2,
        )
        lookup.matchedGames.forEach { matched ->
            MatchedGameCard(
                matched = matched,
                board = board,
                onClick = onOpenGame?.let { open -> { open(matched.game.id, matched.reachedPly) } },
            )
        }
    }
}

@Composable
private fun MatchedGameCard(
    matched: RepertoireMatchedGame,
    board: ShogiBoard?,
    onClick: (() -> Unit)?,
) {
    val colors = MaterialTheme.shogiColors
    val scheme = MaterialTheme.colorScheme
    val game = matched.game
    val accentColor = when (matched.outcome) {
        RepertoireGameOutcome.WIN -> scheme.primary
        RepertoireGameOutcome.LOSS -> colors.loss
        RepertoireGameOutcome.UNKNOWN -> colors.line
    }
    val outcomeLabel = when (matched.outcome) {
        RepertoireGameOutcome.WIN -> stringResource(Res.string.repertoire_games_result_win)
        RepertoireGameOutcome.LOSS -> stringResource(Res.string.repertoire_games_result_loss)
        RepertoireGameOutcome.UNKNOWN -> stringResource(Res.string.repertoire_games_result_unknown)
    }
    val nextMoveText = matched.nextMoveUsi?.let { usi ->
        board?.let { runCatching { JapaneseNotation.format(usi, it) }.getOrNull() } ?: usi
    }
    val sourceLabel = UiStrings.sourcePlaceLabel(game.sourcePlace)
    val dateLabel = formatDateTime(game.analyzedAt)
    val headerMeta = listOfNotNull(dateLabel.takeIf { it.isNotBlank() }, sourceLabel).joinToString(" · ")
    val vsLine = if (!game.senteName.isNullOrBlank() || !game.goteName.isNullOrBlank()) {
        "▲${game.senteName.orEmpty().ifBlank { "?" }} vs △${game.goteName.orEmpty().ifBlank { "?" }}"
    } else {
        game.fileName
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = scheme.surface,
        border = BorderStroke(1.dp, colors.line),
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(accentColor),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 11.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = headerMeta,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFamily),
                        color = colors.ink2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = outcomeLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = when (matched.outcome) {
                            RepertoireGameOutcome.WIN -> scheme.primary
                            RepertoireGameOutcome.LOSS -> colors.loss
                            RepertoireGameOutcome.UNKNOWN -> colors.ink2
                        },
                    )
                }
                Text(
                    text = vsLine,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (nextMoveText != null) {
                            stringResource(
                                Res.string.repertoire_games_reached_ply_with_next,
                                matched.reachedPly,
                                nextMoveText,
                            )
                        } else {
                            stringResource(Res.string.repertoire_games_reached_ply, matched.reachedPly)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.ink2,
                    )
                    Text(
                        text = stringResource(Res.string.repertoire_games_total_moves, game.moveCount.toInt()),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFamily),
                        color = colors.ink2,
                    )
                }
            }
        }
    }
}
