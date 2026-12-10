package dev.miyado.shogisupplement.ui.common


import dev.miyado.shogisupplement.ui.text.UiStrings

import org.jetbrains.compose.resources.stringResource
import dev.miyado.shogisupplement.ui.generated.resources.*

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import dev.miyado.shogisupplement.db.GameAnalysisStatus
import dev.miyado.shogisupplement.db.GameRecord
import dev.miyado.shogisupplement.db.openingTagList
import dev.miyado.shogisupplement.pipeline.InProgressAnalysis
import dev.miyado.shogisupplement.ui.theme.TextStyleData
import dev.miyado.shogisupplement.ui.theme.shogiColors

// HomeScreen・GameListScreen・ErrorScreen（KIF取り込みフローの重複局面ダイアログ）から共用。
// 日付表示は java.text.SimpleDateFormat が commonMain で使えないため、
// ReportPlatform.kt の formatDateTime（expect/actual）を使う。

private const val MAX_OPENING_STYLES_ON_CARD = 2

@Composable
fun GameCard(
    game: GameRecord,
    onClick: () -> Unit,
    selectable: Boolean = false,
    selected: Boolean = false,
) {
    val labelPlayerSentePrefix = stringResource(Res.string.player_sente_prefix)
    val labelPlayerGotePrefix = stringResource(Res.string.player_gote_prefix)

    // sourcePlace をタイトルとして優先表示（正規化コードのまま出さず表示ラベルへ変換する。
    // ReportScreenのトップバーと同じ変換で、ホームとレポートの表記を一致させる）
    val sourcePlaceLabel = UiStrings.sourcePlaceLabel(game.sourcePlace)
    val timeControlLine = buildTimeControlLine(game.sourcePlace, game.timeControlRaw, game.timeControlByoyomiRaw)
    val displayTitle = buildAnnotatedString {
        append(sourcePlaceLabel ?: game.fileName)
        if (timeControlLine != null) {
            append(" - ")
            append(timeControlLine)
        }
    }
    // 勝敗バッジ（userSide & gameWinner が揃っている場合のみ）
    val resultLabel: String? = when {
        game.userSide != null && game.gameWinner != null ->
            if (game.gameWinner == game.userSide) stringResource(Res.string.game_result_win)
            else stringResource(Res.string.game_result_loss)
        else -> null
    }
    val shogiColors = MaterialTheme.shogiColors
    val accentColor = if (
        game.analysisStatus != GameAnalysisStatus.PENDING &&
        game.userSide != null &&
        game.gameWinner != null
    ) {
        if (game.gameWinner == game.userSide) MaterialTheme.colorScheme.primary else shogiColors.loss
    } else {
        null
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (accentColor != null) {
                        Modifier.drawWithContent {
                            drawContent()
                            drawRect(
                                color = accentColor,
                                size = Size(4.dp.toPx(), size.height),
                            )
                        }
                    } else {
                        Modifier
                    },
                )
                .padding(
                    start = if (accentColor != null) 16.dp else 12.dp,
                    top = 12.dp,
                    end = 12.dp,
                    bottom = 12.dp,
                ),
            verticalAlignment = Alignment.Top,
        ) {
            if (selectable) {
                Checkbox(
                    checked = selected,
                    onCheckedChange = { onClick() },
                    modifier = Modifier.testTag("game_card_checkbox_${game.id}"),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        displayTitle,
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    val badgeLabel = if (game.analysisStatus == GameAnalysisStatus.PENDING) {
                        stringResource(Res.string.pending_analysis_badge)
                    } else {
                        resultLabel
                    }
                    if (badgeLabel != null) {
                        Spacer(Modifier.width(8.dp))
                        val isLoss = badgeLabel == stringResource(Res.string.game_result_loss)
                        Box(
                            modifier = Modifier
                                .background(
                                    if (isLoss) shogiColors.lossSoft else shogiColors.primarySoft,
                                    RoundedCornerShape(4.dp),
                                )
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = badgeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isLoss) shogiColors.loss else MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row {
                    Text(
                        UiStrings.gameMoveCount(game.moveCount),
                        style = TextStyleData,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        formatDateTime(game.analyzedAt),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (game.senteName != null || game.goteName != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        buildAnnotatedString {
                            append(labelPlayerSentePrefix)
                            append(game.senteName ?: stringResource(Res.string.player_unknown))
                            appendPlayerRating(game.senteRating)
                            append(labelPlayerGotePrefix)
                            append(game.goteName ?: stringResource(Res.string.player_unknown))
                            appendPlayerRating(game.goteRating)
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                // 戦型を無制限に並べない: 狭い画面幅では行が伸びてカードの他の情報が
                // 読みにくくなる（全部は対局情報ダイアログで見せる）。囲いは判定上も
                // 発展形の1つへ絞られるため、この制限をかけずとも代表のみで足りる。
                val openingStyles = game.openingTagList().ifEmpty { listOfNotNull(game.openingStyle) }
                    .take(MAX_OPENING_STYLES_ON_CARD)
                val openingLine = listOfNotNull(
                    openingStyles.takeIf { it.isNotEmpty() }
                        ?.let { "${stringResource(Res.string.game_info_opening_style)}：${it.joinToString("・")}" },
                    game.openingCastle?.let { "${stringResource(Res.string.game_info_opening_castle)}：$it" },
                ).joinToString("　")
                if (openingLine.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        openingLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = shogiColors.ink2,
                    )
                }
                if (game.positionLabels.isNotEmpty()) {
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        game.positionLabels.sorted().forEach { label ->
                            androidx.compose.material3.Surface(shape = MaterialTheme.shapes.small,
                                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                                Text(label, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                // sourcePlace をタイトルに使った場合は fileName をサブテキストで表示
                if (sourcePlaceLabel != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        game.fileName,
                        style = MaterialTheme.typography.bodySmall,
                        color = shogiColors.ink3,
                    )
                }
            }
        }
    }
}

/** DB保存前の未確定情報を出さず、ファイル名と進捗だけを表示する。 */
@Composable
fun AnalyzingGameCard(
    session: InProgressAnalysis,
    onClick: () -> Unit,
) {
    val shogiColors = MaterialTheme.shogiColors
    val currentMove = (session.progressive.confirmedThrough - 1).coerceAtLeast(0)
    val totalMoves = session.progressive.moves.size

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    session.fileName,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                // DESIGN.mdの意味色: 卵黄(highlight)は面専用で文字色に使用禁止・
                // 悪手/勝敗色ではない中立のバッジは「info=primary-soft面＋ink」に従う。
                Box(
                    modifier = Modifier
                        .background(shogiColors.primarySoft, RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = stringResource(Res.string.analyzing_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                UiStrings.analyzingProgress(currentMove, totalMoves),
                style = TextStyleData,
            )
        }
    }
}
