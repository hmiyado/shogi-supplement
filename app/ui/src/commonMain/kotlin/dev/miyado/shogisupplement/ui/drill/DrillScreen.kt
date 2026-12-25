package dev.miyado.shogisupplement.ui.drill

import dev.miyado.shogisupplement.engine.AnalysisVersion

import dev.miyado.shogisupplement.ui.text.text

import dev.miyado.shogisupplement.ui.text.UiStrings

import org.jetbrains.compose.resources.stringResource
import dev.miyado.shogisupplement.ui.generated.resources.*

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import dev.miyado.shogisupplement.ui.common.rememberMovablePane
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.miyado.shogisupplement.blunder.DisplayWinProb
import dev.miyado.shogisupplement.blunder.PositionEvalDisplay
import dev.miyado.shogisupplement.board.PieceType
import dev.miyado.shogisupplement.board.ShogiBoard
import dev.miyado.shogisupplement.board.ShogiMove
import dev.miyado.shogisupplement.board.ShogiSquare
import dev.miyado.shogisupplement.db.BlunderRecord
import dev.miyado.shogisupplement.drill.DrillContestType
import dev.miyado.shogisupplement.drill.DrillJudge
import dev.miyado.shogisupplement.drill.DrillReadPvMatch
import dev.miyado.shogisupplement.notation.JapaneseNotation
import dev.miyado.shogisupplement.ui.common.PvExtState
import dev.miyado.shogisupplement.ui.common.TwoPaneBoardHeightFraction
import dev.miyado.shogisupplement.ui.common.adaptiveContentWidth
import dev.miyado.shogisupplement.ui.common.WindowWidthClass
import dev.miyado.shogisupplement.ui.common.rememberWindowWidthClass
import dev.miyado.shogisupplement.ui.common.ReportBackHandler
import dev.miyado.shogisupplement.ui.common.SfenPosition
import dev.miyado.shogisupplement.ui.common.ShogiBoardView
import dev.miyado.shogisupplement.ui.common.ShogiSecondaryButton
import dev.miyado.shogisupplement.ui.common.boardMaxHeight
import dev.miyado.shogisupplement.ui.common.formatFixed1
import dev.miyado.shogisupplement.ui.report.StudyController
import dev.miyado.shogisupplement.ui.report.StudyNavRow
import dev.miyado.shogisupplement.ui.report.StudyOrigin
import dev.miyado.shogisupplement.ui.report.StudyPanel
import dev.miyado.shogisupplement.ui.report.StudyPromoteDialog
import dev.miyado.shogisupplement.ui.report.StudyState
import dev.miyado.shogisupplement.ui.theme.IbmPlexMonoFamily
import dev.miyado.shogisupplement.ui.theme.ShipporiMinchoFamily
import dev.miyado.shogisupplement.ui.theme.ShogiTheme
import dev.miyado.shogisupplement.ui.theme.TextStyleDataMove
import dev.miyado.shogisupplement.ui.theme.shogiColors
import kotlin.math.abs
import org.jetbrains.compose.ui.tooling.preview.Preview

// トップのDrillScreenはAndroid専用ViewModelとviewModel()に依存するためandroidAppに置く。
// ここには共通の問題表示、結果表示、Previewだけを定義する。

// ─── 出題画面 ────────────────────────────────────────────────────────────────

@Composable
fun DrillQuestionContent(
    state: DrillUiState.Question,
    onSquareTapped: (ShogiSquare) -> Unit,
    onHandPieceTapped: (PieceType) -> Unit,
    onPromoteDecision: (Boolean) -> Unit,
    onSurrender: () -> Unit,
    onUndoMove: () -> Unit,
    onResetMoves: () -> Unit,
    onSubmitAnswer: () -> Unit,
    bottomContentPadding: Dp = 0.dp,
) {
    // 成り選択ダイアログ
    if (state.showPromoteDialog) {
        AlertDialog(
            onDismissRequest = { onPromoteDecision(false) },
            title = { Text(stringResource(Res.string.drill_promote_title)) },
            confirmButton = {
                TextButton(onClick = { onPromoteDecision(true) }) { Text(stringResource(Res.string.drill_promote_yes)) }
            },
            dismissButton = {
                TextButton(onClick = { onPromoteDecision(false) }) { Text(stringResource(Res.string.drill_promote_no)) }
            },
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val twoPane = rememberWindowWidthClass(maxWidth) == WindowWidthClass.EXPANDED

        val boardPane = rememberMovablePane {
            // インタラクティブ盤面。レポートビューアと同等の高さ制約を適用して盤サイズを統一する。
            ShogiBoardView(
                sfen = state.sfenCurrent,
                selectedFrom = state.selectedFrom,
                selectedDropType = state.selectedDropType,
                legalDestinations = state.legalDestinations,
                onSquareTapped = onSquareTapped,
                onHandPieceTapped = onHandPieceTapped,
                flip = state.flip,
                modifier = if (twoPane) Modifier else Modifier.heightIn(max = boardMaxHeight()),
            )
        }

        val bodyPane = rememberMovablePane {
            Box(modifier = Modifier.adaptiveContentWidth()) {
                Column(
                    modifier = Modifier
                        .then(
                            if (twoPane) {
                                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                            } else {
                                Modifier.fillMaxWidth()
                            },
                        )
                        .padding(horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(Res.string.drill_question_prompt),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontFamily = ShipporiMinchoFamily,
                                fontWeight = FontWeight.Bold,
                            ),
                        )
                        DrillElapsedTimerBadge(elapsedMs = state.elapsedMs)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(Res.string.drill_question_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.shogiColors.ink2,
                        textAlign = TextAlign.Start,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))

                    DrillYourLineCard(
                        sfenAtQuestion = state.blunder.sfenBefore,
                        moves = state.moves,
                        onUndoMove = onUndoMove,
                        onResetMoves = onResetMoves,
                    )
                    Spacer(Modifier.height(8.dp))

                    // 周回情報
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = UiStrings.drillAttemptCount(state.attemptCount),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Spacer(Modifier.width(16.dp))
                        Text(
                            text = UiStrings.drillTotalCount(state.totalCandidates),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ShogiSecondaryButton(
                            onClick = onSurrender,
                            enabled = !state.isJudging,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(Res.string.drill_give_up))
                        }
                        Button(
                            onClick = onSubmitAnswer,
                            enabled = state.moves.isNotEmpty() && !state.isJudging,
                            modifier = Modifier.weight(1f),
                        ) {
                            // ラベルと入れ替えるとボタンの幅が変わる。文字は残したまま重ねる。
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    stringResource(Res.string.drill_submit_answer),
                                    modifier = Modifier.alpha(if (state.isJudging) 0f else 1f),
                                )
                                if (state.isJudging) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(JUDGING_INDICATOR_SIZE_DP.dp),
                                        strokeWidth = JUDGING_INDICATOR_STROKE_DP.dp,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp + bottomContentPadding))
                }
            }
        }

        if (twoPane) {
            Row(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) { boardPane() }
                VerticalDivider(color = MaterialTheme.shogiColors.line)
                Column(modifier = Modifier.weight(1f).fillMaxHeight()) { bodyPane() }
            }
        } else {
            Column(
                // 水平paddingをColumn全体から外している。盤はレポートと同じ全幅（=同じ駒サイズ）にし、
                // スクロール領域側にのみ水平paddingを適用する。
                // 縦長/コンパクト端末でも画面中央からのスワイプで下部ボタンへ届くよう、1ペイン時は全体をスクロール可能にする。
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                boardPane()
                bodyPane()
            }
        }
    }
}

/** 出題画面の経過時間バッジ（IBM Plex Mono・tabular-nums で桁変化時の横ブレを防ぐ）。 */
@Composable
private fun DrillElapsedTimerBadge(elapsedMs: Long) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.shogiColors.line),
        shape = RoundedCornerShape(6.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape),
            )
            Text(
                text = formatDrillElapsedTime(elapsedMs),
                style = MaterialTheme.typography.labelLarge.copy(
                    fontFamily = IbmPlexMonoFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                ),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/** 出題画面の「あなたの読み筋」カード。予測手と、続けて入力した読み筋をチップ列で並べる。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DrillYourLineCard(
    sfenAtQuestion: String,
    moves: List<String>,
    onUndoMove: () -> Unit,
    onResetMoves: () -> Unit,
) {
    val notations = remember(sfenAtQuestion, moves) {
        buildDrillMoveNotations(sfenAtQuestion, moves)
    }
    Surface(
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.shogiColors.line),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = stringResource(Res.string.drill_your_line_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.shogiColors.ink3,
            )
            Spacer(Modifier.height(6.dp))
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(88.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                notations.forEach { notation ->
                    Surface(
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                        shape = RoundedCornerShape(4.dp),
                    ) {
                        Text(
                            text = notation,
                            style = TextStyleDataMove,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onUndoMove, enabled = moves.isNotEmpty()) { Text(stringResource(Res.string.drill_undo_move)) }
                TextButton(onClick = onResetMoves, enabled = moves.isNotEmpty()) { Text(stringResource(Res.string.drill_reset_moves)) }
            }
        }
    }
}

/** sfenAtQuestionを起点に、moves各手の日本語棋譜表記を先頭から順に返す。 */
private fun buildDrillMoveNotations(sfenAtQuestion: String, moves: List<String>): List<String> =
    moves.indices.map { depth ->
        val prevSfen = computeSfenAtStepKifuViewer(sfenAtQuestion, moves, depth)
        val board = runCatching { ShogiBoard.fromSfen(prevSfen) }.getOrNull()
        if (board != null) {
            runCatching { JapaneseNotation.format(moves[depth], board) }.getOrElse { moves[depth] }
        } else {
            moves[depth]
        }
    }

// ─── 結果画面 ─────────────────────────────────────────────────────────────────

@Composable
fun DrillResultContent(
    result: DrillJudge.DrillResult,
    blunder: BlunderRecord,
    sfenBefore: String = blunder.sfenBefore,
    flip: Boolean = false,
    /** 予測手のあとにユーザーが続けて入力した読み筋（USI手列をスペース区切り）。未入力ならnull。 */
    readPv: String? = null,
    /** 形勢の表示単位（"cp" or "wp"）。 */
    evalDisplay: String = "cp",
    /** VRT用: 初期表示手数（ReportScreen の initialPlyIndex と同じ用途）。 */
    initialPlyIndex: Int = 0,
    /** VRT用: 初期表示タブ（0=あなたの手・1=最善。本番呼び出しでは常に未指定＝0）。 */
    initialActiveLineIdx: Int = 0,
    /** 読み筋オンデマンド延長の状態 Map（blunderId → PvExtState）。DrillViewModel.pvExtState を渡す。 */
    pvExtState: Map<Long, PvExtState> = emptyMap(),
    /** 読み筋延長コールバック（最善タブ末尾局面の SFEN を渡す）。DrillViewModel::extendBestPv 相当。 */
    onExtendBestPv: (sfenAtLineEnd: String) -> Unit = {},
    /** ユーザーのラインの末尾からエンジンに続きを出させる。DrillViewModel::extendUserLine 相当。 */
    onExtendUserLine: (sfenAtLineEnd: String) -> Unit = {},
    /** ユーザーのラインへ足された、エンジンが返した続き。 */
    userLineExtension: List<String> = emptyList(),
    /** 検討の状態。nullなら通常の閲覧表示。 */
    studyState: StudyState? = null,
    /** 検討の操作先。nullなら盤をタップしても検討に入らない。Why not 操作ごとのコールバックに開く: 素通しのラムダが12本増えるだけになる。 */
    study: StudyController? = null,
    onNext: () -> Unit,
    onBack: () -> Unit,
    bottomContentPadding: Dp = 0.dp,
    /** 解答までにかかった時間（ミリ秒）。未計測時はnullで非表示。 */
    elapsedMs: Long? = null,
) {

    // ── KifuLineViewer 用ライン構築 ──────────────────────────────
    val yourMoves = remember(result, blunder) {
        when (result.reason) {
            DrillJudge.Reason.MATCH_BEST ->
                blunder.bestPv?.split(" ")?.filter { it.isNotBlank() }
                    ?: listOf(result.userMoveUsi)
            DrillJudge.Reason.MATCH_ACTUAL_BLUNDER -> {
                val punish = blunder.punishPv?.split(" ")?.filter { it.isNotBlank() } ?: emptyList()
                listOf(blunder.moveUsi) + punish
            }
            DrillJudge.Reason.ENGINE_EVAL -> {
                if (result.userMoveUsi == "[降参]") emptyList()
                else {
                    val pv = result.pv?.split(" ")?.filter { it.isNotBlank() } ?: emptyList()
                    listOf(result.userMoveUsi) + pv
                }
            }
            // 一次判定（pv1/pv2境界の下界のみで確定した判定）は継続読み筋を取得していないため
            // 指し手そのものだけを表示する（ENGINE_EVAL の result.pv が無いケースと同じ扱い）。
            DrillJudge.Reason.PRIMARY_MATCH_SECOND, DrillJudge.Reason.PRIMARY_OUT_OF_TOP2 ->
                listOf(result.userMoveUsi)
        }
    }
    val bestMoves = remember(blunder) {
        blunder.bestPv?.split(" ")?.filter { it.isNotBlank() }
            ?: blunder.bestUsi?.let { listOf(it) }
            ?: emptyList()
    }
    val kifuLines = listOf(
        KifuLine(stringResource(Res.string.drill_viewer_tab_your), yourMoves + userLineExtension),
        KifuLine(stringResource(Res.string.drill_viewer_tab_best), bestMoves),
    )
    var activeLineIdx by remember { mutableIntStateOf(initialActiveLineIdx) }
    var plyIndex by remember { mutableIntStateOf(initialPlyIndex) }
    // ▶+で読み筋延長をトリガーした後、延長成功で自動的に1手進めるためのフラグ
    // （ReportScreen の pendingExtendAdvance と同じUX）。
    var pendingExtendAdvance by remember { mutableStateOf(false) }

    // 元局面の評価を既存ナビラベルへ連結する。別行を増やさず、手送りでも高さを保つ。
    val textBlunderLossMate = stringResource(Res.string.blunder_loss_mate)
    val textBlunderAfterMated = stringResource(Res.string.blunder_after_mated)
    val textViewerStartPosition = stringResource(Res.string.viewer_start_position)
    val bestPvEvalLabel = remember(blunder, evalDisplay, flip) {
        val moverIsGote = blunder.side == "gote"
        val userIsGote = flip
        val cpBeforeValue = blunder.cpBefore?.toInt()
        if (cpBeforeValue != null) {
            val senteCp = if (moverIsGote) -cpBeforeValue else cpBeforeValue
            val userCp = if (userIsGote) -senteCp else senteCp
            // 詰み絡み（|cp| >= 29_000）は生数字ではなく悪手カードと同じ規約表示。
            when {
                userCp >= 29_000 -> PositionEvalDisplay.EvalLabel(
                    text = textBlunderLossMate,
                    sign = 1,
                )
                userCp <= -29_000 -> PositionEvalDisplay.EvalLabel(
                    text = textBlunderAfterMated,
                    sign = -1,
                )
                else -> PositionEvalDisplay.format(
                    version = blunder.analysisVersion,
                    scoreCp = senteCp,
                    mateIn = null,
                    userIsGote = userIsGote,
                    evalDisplay = evalDisplay,
                )
            }
        } else {
            val missedMateInValue = blunder.missedMateIn?.toInt()
            if (missedMateInValue != null) {
                PositionEvalDisplay.format(
                    version = blunder.analysisVersion,
                    scoreCp = null,
                    mateIn = if (moverIsGote) -missedMateInValue else missedMateInValue,
                    userIsGote = userIsGote,
                    evalDisplay = evalDisplay,
                )
            } else {
                null
            }
        }
    }
    val evalSuffixText = bestPvEvalLabel?.let { UiStrings.evalSuffix(it.text) }
    val evalSuffixSign = bestPvEvalLabel?.sign ?: 0

    // ナビ行の基底ラベル「N手目 ▲notation」（開始局面は VIEWER_START_POSITION）。
    // MainActivity.kt の buildCurrentMoveLabel / studyNavLabel と同じ組み立て方。
    val activeMoves = kifuLines.getOrNull(activeLineIdx)?.moves ?: emptyList()
    val navClampedPly = plyIndex.coerceIn(0, activeMoves.size)
    val navLabelBase = run {
        if (navClampedPly == 0) {
            textViewerStartPosition
        } else {
            val prevBoard = runCatching { ShogiBoard.fromSfen(sfenBefore) }.getOrNull()
            if (prevBoard != null) {
                for (i in 0 until navClampedPly - 1) {
                    runCatching { prevBoard.push(ShogiMove.fromUsi(activeMoves[i])) }
                }
            }
            val notation = if (prevBoard != null) {
                runCatching { JapaneseNotation.format(activeMoves[navClampedPly - 1], prevBoard) }
                    .getOrElse { activeMoves[navClampedPly - 1] }
            } else {
                activeMoves[navClampedPly - 1]
            }
            "${UiStrings.viewerPlyLabel(navClampedPly)} $notation"
        }
    }

    val extState = pvExtState[blunder.id] ?: PvExtState.Idle

    // 分岐元の形勢が判るのは出題局面だけ。手を進めた先の局面は評価を持たないので伏せる。
    val originUserCp = if (navClampedPly != 0) {
        null
    } else {
        blunder.cpBefore?.toInt()?.let { cp ->
            val senteCp = if (blunder.side == "gote") -cp else cp
            if (flip) -senteCp else senteCp
        }
    }
    val startStudyAt: (String, ShogiSquare?, PieceType?) -> Unit = { baseSfen, square, handPiece ->
        study?.startStudy(
            baseSfen = baseSfen,
            flip = flip,
            originIsBestPv = activeLineIdx == 1,
            originPlyIndex = plyIndex,
            originSelectedIdx = null,
            originAbsolutePly = blunder.ply.toInt() - 1 + navClampedPly,
            origin = StudyOrigin(
                label = navLabelBase + if (originUserCp != null && evalSuffixText != null) {
                    " $evalSuffixText"
                } else {
                    ""
                },
                userCp = originUserCp,
            ),
            tappedSquare = square,
            tappedHandPieceType = handPiece,
        )
    }
    // 検討を抜けたら、始めたときに開いていたタブと手数へ戻す。
    val exitStudy: () -> Unit = exit@{
        val s = studyState ?: return@exit
        study?.endStudy()
        activeLineIdx = if (s.originIsBestPv) 1 else 0
        plyIndex = s.originPlyIndex
    }
    ReportBackHandler(enabled = studyState != null) { exitStudy() }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val twoPane = rememberWindowWidthClass(maxWidth) == WindowWidthClass.EXPANDED

        val boardPane = rememberMovablePane {
            // ── 固定エリア（KifuLineViewer: 盤 + タブ + ナビ）────────────────────
            KifuLineViewer(
                startSfen = sfenBefore,
                lines = kifuLines,
                activeLineIdx = activeLineIdx,
                plyIndex = plyIndex,
                flip = flip,
                boardMaxHeight = if (twoPane) maxHeight * TwoPaneBoardHeightFraction else boardMaxHeight(),
                onLineSelected = { idx ->
                    activeLineIdx = idx
                    plyIndex = 0
                },
                onNavigate = { ply ->
                    val maxPly = kifuLines.getOrNull(activeLineIdx)?.moves?.size ?: 0
                    plyIndex = ply.coerceIn(0, maxPly)
                },
                currentMoveLabel = navLabelBase,
                evalSuffixText = evalSuffixText,
                evalSuffixSign = evalSuffixSign,
                // 開いているタブを延ばす。降参は自分の手が無いので、あなたの手タブは延ばせない。
                extendableLineIdx = if (yourMoves.isEmpty()) 1 else activeLineIdx,
                extendState = extState,
                onExtendRequested = { sfenAtLineEnd ->
                    pendingExtendAdvance = true
                    if (activeLineIdx == 0) onExtendUserLine(sfenAtLineEnd)
                    else onExtendBestPv(sfenAtLineEnd)
                },
                // Why not 検討へ入るボタンを置く: 盤の操作で入れるなら、レポート画面と同じ入り方になる。
                onPieceTapped = study?.let { { sfen, sq -> startStudyAt(sfen, sq, null) } },
                onHandPieceTapped = study?.let { { sfen, pt -> startStudyAt(sfen, null, pt) } },
            )

            // ▶+で延長トリガー後、延長成功（最善タブの手列が伸びる）で自動的に1手進める
            // （ReportScreen と同じUX）。
            LaunchedEffect(bestMoves.size) {
                if (pendingExtendAdvance) {
                    plyIndex = navClampedPly + 1
                    pendingExtendAdvance = false
                }
            }
            // 延長エラー時はフラグを下ろす（▶+での再試行を妨げないため）。
            LaunchedEffect(extState) {
                if (pendingExtendAdvance && extState is PvExtState.Error) {
                    pendingExtendAdvance = false
                }
            }
        }

        val bodyPane = rememberMovablePane {
            Box(modifier = Modifier.adaptiveContentWidth()) {
                // ── スクロールエリア（結果バナー・解説・ナビゲーション）────────────────
                Column(
                    modifier = Modifier
                        .then(
                            if (twoPane) {
                                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                            } else {
                                Modifier.fillMaxWidth()
                            },
                        )
                        .padding(horizontal = 8.dp),
                ) {
                    Spacer(Modifier.height(12.dp))

                    // 正誤バナー（静かなスタイル: 背景は淡い面色、テキストに色を乗せる）
                    val isCorrect = result.isCorrect
                    val shogiColors = MaterialTheme.shogiColors
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (isCorrect) shogiColors.primarySoft else shogiColors.lossSoft,
                            )
                            .padding(vertical = 12.dp, horizontal = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (elapsedMs != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = if (isCorrect) stringResource(Res.string.drill_correct) else stringResource(Res.string.drill_incorrect),
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = if (isCorrect) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.error,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = stringResource(Res.string.drill_elapsed_time_label),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = shogiColors.ink2,
                                    )
                                    Text(
                                        text = formatDrillElapsedTime(elapsedMs),
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontFamily = IbmPlexMonoFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = if (isCorrect) stringResource(Res.string.drill_correct) else stringResource(Res.string.drill_incorrect),
                                style = MaterialTheme.typography.headlineMedium,
                                color = if (isCorrect) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.error,
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    // あなたの手（和式表記）
                    val boardForNotation = runCatching { ShogiBoard.fromSfen(blunder.sfenBefore) }.getOrNull()
                    val userMoveDisplay = if (boardForNotation != null && result.userMoveUsi != "[降参]") {
                        runCatching { JapaneseNotation.format(result.userMoveUsi, boardForNotation) }
                            .getOrElse { result.userMoveUsi }
                    } else {
                        result.userMoveUsi
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            stringResource(Res.string.drill_your_move),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.shogiColors.ink3,
                        )
                        Text(
                            userMoveDisplay,
                            style = TextStyleDataMove,
                            color = if (isCorrect) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.error,
                        )
                    }
                    Spacer(Modifier.height(4.dp))

                    // 最善手（和式表記）
                    val bestMoveUsi = result.bestMoveUsi
                    if (bestMoveUsi != null) {
                        val bestDisplay = if (boardForNotation != null) {
                            runCatching { JapaneseNotation.format(bestMoveUsi, boardForNotation) }
                                .getOrElse { bestMoveUsi }
                        } else {
                            bestMoveUsi
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                stringResource(Res.string.drill_best_move),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.shogiColors.ink3,
                            )
                            Text(
                                bestDisplay,
                                style = TextStyleDataMove,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                    }

                    // 損失表示（cp モード or 勝率モード）
                    run {
                        val cpBefore = blunder.cpBefore
                        val cpAfter = blunder.cpAfter
                        val lossText: String? = when {
                            evalDisplay == "cp" && cpBefore != null && cpAfter != null -> {
                                val isMate = abs(cpBefore) >= 29_000 || abs(cpAfter) >= 29_000
                                if (isMate) {
                                    textBlunderLossMate
                                } else {
                                    // blunderLossCp は無条件で「−」を前置する契約（DESIGN.md の
                                    // 符号規約）なので、渡す値は損失の絶対値でなければならない。
                                    // (cpBefore + cpAfter) は理論上まれに負（技術的な改善方向）に
                                    // 振れることがあり、abs() を外すと「−」の後に符号付き負数が続き
                                    // 「−-150」（二重マイナス）になる。
                                    val cpLoss = abs((cpBefore + cpAfter).toInt())
                                    UiStrings.blunderLossCp(cpLoss)
                                }
                            }
                            evalDisplay == "wp" && blunder.analysisVersion != AnalysisVersion.UNSUPPORTED && cpBefore != null && cpAfter != null -> {
                                val displayLoss = DisplayWinProb.winProb(cpBefore.toInt(), blunder.analysisVersion) -
                                    DisplayWinProb.winProb(-cpAfter.toInt(), blunder.analysisVersion)
                                "−${formatFixed1(displayLoss * 100)}%"
                            }
                            !result.lossWp.isNaN() && result.lossWp > 0.0 -> {
                                // 旧レコード（cp未保存）: 保存済み loss_wp にフォールバック
                                val pct = formatFixed1(result.lossWp * 100)
                                UiStrings.drillLossPct(pct)
                            }
                            else -> null
                        }
                        if (lossText != null) {
                            Text(
                                lossText,
                                style = dev.miyado.shogisupplement.ui.theme.TextStyleData,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // 不正解時: 実戦の悪手情報
                    if (!isCorrect) {
                        val actualMoveDisplay = if (boardForNotation != null) {
                            runCatching { JapaneseNotation.format(blunder.moveUsi, boardForNotation) }
                                .getOrElse { blunder.moveUsi }
                        } else {
                            blunder.moveUsi
                        }
                        Text(UiStrings.drillActualMove(actualMoveDisplay), style = MaterialTheme.typography.bodyMedium)
                    }

                    // 読み筋を入力していた場合のみ、あなたの読み筋と実際の進行を並べて示す。
                    if (readPv != null && result.userMoveUsi != "[降参]") {
                        Spacer(Modifier.height(16.dp))
                        val sfenAfterUserMove = remember(blunder, result) {
                            runCatching {
                                val board = ShogiBoard.fromSfen(blunder.sfenBefore)
                                board.push(ShogiMove.fromUsi(result.userMoveUsi))
                                board.toSfen()
                            }.getOrNull()
                        }
                        val userContinuation = remember(readPv) {
                            readPv.split(" ").filter { it.isNotBlank() }
                        }
                        val actualContinuation = remember(yourMoves) { yourMoves.drop(1) }
                        // 一次判定のみで確定した判定（PRIMARY_MATCH_SECOND/PRIMARY_OUT_OF_TOP2）は
                        // 継続読み筋を取得していないため、比較対象が無い状態で空の照合を出さない。
                        if (sfenAfterUserMove != null && actualContinuation.isNotEmpty()) {
                            val isCloseContest = remember(blunder) {
                                DrillContestType.isCloseContest(blunder.cpBefore, blunder.secondCp, blunder.missedMateIn)
                            }
                            DrillReadPvCompareBlock(
                                sfenAfterUserMove = sfenAfterUserMove,
                                userContinuation = userContinuation,
                                actualContinuation = actualContinuation,
                                isCloseContest = isCloseContest,
                            )
                        }
                    }

                    Spacer(Modifier.height(24.dp))

                    // ナビゲーションボタン
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ShogiSecondaryButton(onClick = onBack, modifier = Modifier.weight(1f)) {
                            Text(stringResource(Res.string.drill_go_home))
                        }
                        Button(onClick = onNext, modifier = Modifier.weight(1f)) {
                            Text(stringResource(Res.string.drill_next))
                        }
                    }
                    Spacer(Modifier.height(8.dp + bottomContentPadding))
                }
            }
        }

        if (studyState != null) {
            DrillStudyArea(
                studyState = studyState,
                study = study,
                onExitStudy = exitStudy,
                twoPane = twoPane,
                twoPaneBoardMaxHeight = maxHeight * TwoPaneBoardHeightFraction,
            )
        } else if (twoPane) {
            Row(modifier = Modifier.fillMaxSize()) {
                Column(modifier = Modifier.weight(1f).fillMaxHeight()) { boardPane() }
                VerticalDivider(color = MaterialTheme.shogiColors.line)
                Column(modifier = Modifier.weight(1f).fillMaxHeight()) { bodyPane() }
            }
        } else {
            Column(
                // 盤は全幅にし、水平paddingは下の結果スクロール領域にのみ適用する。
                // 1ペイン時は盤ごとスクロール可能にし、縦が狭い端末でも下部ボタンへ確実に届くようにする。
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
            ) {
                boardPane()
                bodyPane()
            }
        }
    }
}

/**
 * 結果画面の検討モード。盤・ナビ行・検討パネルはレポート画面と同じものを使う。
 */
@Composable
private fun DrillStudyArea(
    studyState: StudyState,
    study: StudyController?,
    onExitStudy: () -> Unit,
    twoPane: Boolean,
    twoPaneBoardMaxHeight: Dp,
) {
    val studyCurrentSfen = remember(studyState.baseSfen, studyState.moves) {
        computeSfenAtStepKifuViewer(studyState.baseSfen, studyState.moves, studyState.moves.size)
    }
    val lastMoveDest = remember(studyState.moves) {
        studyState.moves.lastOrNull()?.let { usi ->
            runCatching { ShogiMove.fromUsi(usi).to.let { it.file to it.rank } }.getOrNull()
        }
    }
    val boardPane = rememberMovablePane {
        ShogiBoardView(
            sfen = studyCurrentSfen,
            flip = studyState.flip,
            lastMoveDest = lastMoveDest,
            selectedFrom = studyState.selectedFrom,
            selectedDropType = studyState.selectedDropType,
            legalDestinations = studyState.legalDestinations,
            onSquareTapped = { study?.onStudySquareTapped(it) },
            onHandPieceTapped = { study?.onStudyHandPieceTapped(it) },
            modifier = if (twoPane) {
                Modifier.fillMaxWidth().heightIn(max = twoPaneBoardMaxHeight)
            } else {
                Modifier.adaptiveContentWidth().heightIn(max = boardMaxHeight())
            },
        )
        StudyPromoteDialog(
            show = studyState.showPromoteDialog,
            onDecision = { study?.onStudyPromoteDecision(it) },
        )
        Box(modifier = Modifier.adaptiveContentWidth()) {
            StudyNavRow(
                studyState = studyState,
                studySenteToMove = remember(studyCurrentSfen) {
                    SfenPosition.parse(studyCurrentSfen).isBlackTurn
                },
                onStudyStepBack = { study?.studyStepBack() },
                onStudyStepForward = { study?.onChipTapped(studyState.moves.size + 1) },
                onStudyExit = onExitStudy,
            )
        }
    }
    val panelPane = rememberMovablePane {
        Box(modifier = Modifier.adaptiveContentWidth()) {
            StudyPanel(
                studyState = studyState,
                onChipTapped = { study?.onChipTapped(it) },
                onBranchChipTapped = { study?.onBranchChipTapped(it) },
                onBranchPopupDismiss = { study?.onBranchPopupDismiss() },
                onBranchOptionSelected = { depth, moveUsi -> study?.onBranchNodeSelected(depth, moveUsi) },
                onAnalyze = { study?.analyzeCurrentPosition() },
                onCandidateTapped = { moveUsi -> study?.onCandidateSelected(moveUsi) },
                onVisibilityChanged = { study?.setPanelVisible(it) },
                modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
    if (twoPane) {
        Row(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.weight(1f).fillMaxHeight()) { boardPane() }
            VerticalDivider(color = MaterialTheme.shogiColors.line)
            Column(modifier = Modifier.weight(1f).fillMaxHeight()) { panelPane() }
        }
    } else {
        Column(modifier = Modifier.fillMaxSize()) {
            boardPane()
            panelPane()
        }
    }
}

/**
 * 結果画面の読み筋比較ブロック。あなたの読み筋と実際の進行を2行で並べ、色だけで一致/分岐を示す。
 * @param isCloseContest 有力な代替手が複数ある拮抗局面かどうか。真なら食い違いを不一致（朱）として
 * 扱わない（[DrillContestType]参照）。
 */
@Composable
private fun DrillReadPvCompareBlock(
    sfenAfterUserMove: String,
    userContinuation: List<String>,
    actualContinuation: List<String>,
    isCloseContest: Boolean,
) {
    val userNotations = remember(sfenAfterUserMove, userContinuation) {
        buildDrillMoveNotations(sfenAfterUserMove, userContinuation)
    }
    val actualNotations = remember(sfenAfterUserMove, actualContinuation) {
        buildDrillMoveNotations(sfenAfterUserMove, actualContinuation)
    }
    val matchLen = remember(userContinuation, actualContinuation) {
        DrillReadPvMatch.matchLength(userContinuation, actualContinuation)
    }

    Column {
        if (isCloseContest) {
            Text(
                text = stringResource(Res.string.drill_close_contest_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.shogiColors.ink2,
            )
            Spacer(Modifier.height(6.dp))
        }
        Text(
            text = stringResource(Res.string.drill_your_line_label),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.shogiColors.ink3,
        )
        Spacer(Modifier.height(4.dp))
        DrillReadPvChipRow(
            notations = userNotations,
            matchLen = matchLen,
            otherLength = actualContinuation.size,
            isCloseContest = isCloseContest,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(Res.string.drill_analysis_line_label),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.shogiColors.ink3,
        )
        Spacer(Modifier.height(4.dp))
        DrillReadPvChipRow(
            notations = actualNotations,
            matchLen = matchLen,
            otherLength = userContinuation.size,
            isCloseContest = isCloseContest,
        )
    }
}

/**
 * 一致した手は紺青、両方に手がありながら食い違った手は朱で示す。
 * 片方の読みがそこで尽きているだけ（比較対象が無い）手は不一致ではないので半透明にとどめる。
 * 拮抗局面（[DrillContestType]）では食い違いも朱にせず半透明にとどめ、悪手として扱わない。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DrillReadPvChipRow(notations: List<String>, matchLen: Int, otherLength: Int, isCloseContest: Boolean) {
    val shogiColors = MaterialTheme.shogiColors
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        notations.forEachIndexed { index, notation ->
            val color = when {
                index < matchLen -> MaterialTheme.colorScheme.primary
                index < otherLength && !isCloseContest -> shogiColors.loss
                else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
            }
            Surface(
                border = BorderStroke(1.dp, color),
                shape = RoundedCornerShape(4.dp),
            ) {
                Text(
                    text = notation,
                    style = TextStyleDataMove,
                    color = color,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }
        }
    }
}

// ─── Preview ─────────────────────────────────────────────────────────────────

@Preview
@Composable
private fun PreviewDrillQuestion() {
    ShogiTheme {
        Surface {
            DrillQuestionContent(
                state = DrillUiState.Question(
                    blunder = sampleBlunderRecord(),
                    sfenCurrent = "ln2g3l/2ks1s3/1pppppnr1/p7p/5gpp1/P1P4RP/1PSPPSP2/1KGG5/LN5NL b BPbp 41",
                ),
                onSquareTapped = {},
                onHandPieceTapped = {},
                onPromoteDecision = {},
                onSurrender = {},
                onUndoMove = {},
                onResetMoves = {},
                onSubmitAnswer = {},
            )
        }
    }
}

@Preview
@Composable
private fun PreviewDrillResultCorrect() {
    ShogiTheme {
        Surface {
            DrillResultContent(
                result = DrillJudge.DrillResult(
                    isCorrect = true,
                    lossWp = 0.0,
                    userMoveUsi = "2f6f",
                    bestMoveUsi = "2f6f",
                    reason = DrillJudge.Reason.MATCH_BEST,
                ),
                blunder = sampleBlunderRecord(),
                sfenBefore = sampleBlunderRecord().sfenBefore,
                onNext = {},
                onBack = {},
            )
        }
    }
}

@Preview
@Composable
private fun PreviewDrillResultIncorrect() {
    ShogiTheme {
        Surface {
            DrillResultContent(
                result = DrillJudge.DrillResult(
                    isCorrect = false,
                    lossWp = 0.225,
                    userMoveUsi = "B*3d",
                    bestMoveUsi = "2f6f",
                    reason = DrillJudge.Reason.MATCH_ACTUAL_BLUNDER,
                ),
                blunder = sampleBlunderRecord(),
                sfenBefore = sampleBlunderRecord().sfenBefore,
                onNext = {},
                onBack = {},
            )
        }
    }
}

private fun sampleBlunderRecord() = BlunderRecord(
    id = 1L,
    gameId = 1L,
    ply = 41L,
    side = "sente",
    moveUsi = "B*3d",
    bestUsi = "2f6f",
    lossWp = 0.225,
    sfenBefore = "ln2g3l/2ks1s3/1pppppnr1/p7p/5gpp1/P1P4RP/1PSPPSP2/1KGG5/LN5NL b BPbp 41",
    category = "駒損（タクティクス）",
    diffMaterial = -11L,
    punishChecks = 0L,
    tookMovedPiece = false,
    missedMateIn = null,
    verdict = "○ 出題対象",
    note = "自帯6.3件/1000手 (上帯5.2件)。帯として典型的なミス",
    problemType = "手筋 (両取り・素抜き) の問題",
    priority = 2.9978349024480666,
)

/** 「答える」ボタンの中に収まる大きさ。ボタンの高さを押し上げない。 */
private const val JUDGING_INDICATOR_SIZE_DP = 20
private const val JUDGING_INDICATOR_STROKE_DP = 2
