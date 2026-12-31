package dev.miyado.shogisupplement.ui.report


import dev.miyado.shogisupplement.ui.common.thinTopBarScaffoldInsets
import dev.miyado.shogisupplement.ui.text.UiStrings

import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import dev.miyado.shogisupplement.ui.generated.resources.*

import androidx.compose.material3.Text

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.VerticalDivider
import dev.miyado.shogisupplement.ui.common.rememberMovablePane
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import dev.miyado.shogisupplement.board.PieceType
import dev.miyado.shogisupplement.board.ShogiBoard
import dev.miyado.shogisupplement.board.ShogiMove
import dev.miyado.shogisupplement.board.ShogiSquare
import dev.miyado.shogisupplement.db.BlunderRecord
import dev.miyado.shogisupplement.db.GameRecord
import dev.miyado.shogisupplement.kifu.KifParser
import dev.miyado.shogisupplement.db.PositionEvalRow
import dev.miyado.shogisupplement.gameshare.GameShareService
import dev.miyado.shogisupplement.ui.common.TwoPaneBoardHeightFraction
import dev.miyado.shogisupplement.ui.common.WindowWidthClass
import dev.miyado.shogisupplement.ui.common.adaptiveContentWidth
import dev.miyado.shogisupplement.ui.common.boardMaxHeight
import dev.miyado.shogisupplement.ui.common.rememberWindowWidthClass
import dev.miyado.shogisupplement.ui.common.appendPlayerRating
import dev.miyado.shogisupplement.ui.common.DeleteGameConfirmDialog
import dev.miyado.shogisupplement.ui.common.PvExtState
import dev.miyado.shogisupplement.ui.common.ReportBackHandler
import dev.miyado.shogisupplement.ui.common.SfenPosition
import dev.miyado.shogisupplement.ui.common.scaffoldTopAndSides
import dev.miyado.shogisupplement.ui.theme.shogiColors
import dev.miyado.shogisupplement.upload.DeleteGameOutcome
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** 盤と棋譜操作を備えたレポート画面。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportScreen(
    game: GameRecord,
    reports: List<BlunderRecord>,
    flip: Boolean = false,
    strengthDisplayText: String? = null,
    evalDisplay: String = "cp",
    positionEvals: List<PositionEvalRow> = emptyList(),
    matchRateDisplayText: String? = null,
    blunderRateDisplayText: String? = null,
    analysisPending: Boolean = false,
    onAnalyze: () -> Unit = {},
    onReanalyze: (() -> Unit)? = null,
    hasUnsavedStudy: (() -> Boolean)? = null,
    canDelete: Boolean = true,
    /** 対局者名編集の可否。Web版はローカル保存を持たないためfalseで渡す。 */
    canEdit: Boolean = true,
    onUpdatePlayers: (senteName: String?, goteName: String?) -> Unit = { _, _ -> },
    onBack: () -> Unit,
    pvExtState: Map<Long, PvExtState> = emptyMap(),
    pvExtensionEnabled: Boolean = true,
    onExtendBestPv: (blunderId: Long, sfenAtLineEnd: String, currentPvStr: String?) -> Unit = { _, _, _ -> },
    studyState: StudyState? = null,
    onStartStudy: ((
        baseSfen: String,
        flip: Boolean,
        originIsBestPv: Boolean,
        originPlyIndex: Int,
        originSelectedIdx: Int?,
        originAbsolutePly: Int,
        origin: StudyOrigin,
        tappedSquare: ShogiSquare?,
        tappedHandPieceType: PieceType?,
        // nullは検討を持たないホスト（Web版マイページ）。タブもそこから無効にする。
    ) -> Unit)? = null,
    onStudySquareTapped: (ShogiSquare) -> Unit = {},
    onStudyHandPieceTapped: (PieceType) -> Unit = {},
    onStudyPromoteDecision: (Boolean) -> Unit = {},
    onStudyStepBack: () -> Unit = {},
    onStudyResetToStart: () -> Unit = {},
    onStudyEnd: () -> Unit = {},
    onSaveStudy: (((Boolean) -> Unit) -> Unit)? = null,
    onDeleteStudyBranch: ((String, List<String>, Long?) -> Boolean)? = null,
    onStudyChipTapped: (Int) -> Unit = {},
    onStudyBranchChipTapped: (Int) -> Unit = {},
    onStudyBranchPopupDismiss: () -> Unit = {},
    onStudyBranchOptionSelected: (depth: Int, nodeId: Long) -> Unit = { _, _ -> },
    onStudyAutoAnalyze: () -> Unit = {},
    onStudyPanelVisibilityChanged: (Boolean) -> Unit = {},
    onStudyAnalyze: () -> Unit = {},
    onStudyCandidateSelected: (String) -> Unit = {},
    onCopyKif: (String) -> Unit = {},
    onShare: (() -> Unit)? = {},
    gameShareService: GameShareService? = null,
    onShareGameUrl: ((String) -> Unit)? = null,
    onDeleteGame: (
        deleteServer: Boolean,
        onResult: (DeleteGameOutcome) -> Unit,
    ) -> Unit = { _, onResult -> onResult(DeleteGameOutcome.Success) },
    initialSelectedIndex: Int? = null,
    initialViewerModeBestPv: Boolean = false,
    initialPlyIndex: Int = 0,
    initialShowGameInfoDialog: Boolean = false,
    initialBodyModeList: Boolean = false,
    justCompleted: Boolean = false,
    studyAnalysisAvailability: (() -> StudyAnalysisAvailability)? = null,
    repertoireRepository: dev.miyado.shogisupplement.repertoire.RepertoireRepository? = null,
    repertoireOwner: String? = null,
    repertoireSync: dev.miyado.shogisupplement.repertoire.RepertoireSync? = null,
) {
    val labelGameResultLoss = stringResource(Res.string.game_result_loss)

    var pendingDiscard by remember(game.id) { mutableStateOf<(() -> Unit)?>(null) }
    fun guarded(action: () -> Unit) {
        if (hasUnsavedStudy?.invoke() == true) pendingDiscard = action else action()
    }
    val guardedBack: () -> Unit = { guarded(onBack) }
    ReportBackHandler(enabled = hasUnsavedStudy != null && studyState == null) { guardedBack() }
    if (pendingDiscard != null) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingDiscard = null },
            title = { Text(stringResource(Res.string.study_discard_title)) },
            text = { Text(stringResource(Res.string.study_discard_body)) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    val action = pendingDiscard
                    pendingDiscard = null
                    action?.invoke()
                }) { Text(stringResource(Res.string.manual_kifu_discard), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { pendingDiscard = null }) { Text(stringResource(Res.string.cancel)) }
            },
        )
    }
    var viewerMode by remember {
        mutableStateOf(if (initialViewerModeBestPv) ViewerMode.BEST_PV else ViewerMode.MAINLINE)
    }
    var plyIndex by remember { mutableIntStateOf(initialPlyIndex) }
    var selectedIdx by remember { mutableStateOf(initialSelectedIndex) }
    var openingStudy by remember { mutableStateOf(false) }
    var bodyMode by remember {
        mutableStateOf(
            if (initialBodyModeList || initialSelectedIndex != null) ReportBodyMode.LIST else ReportBodyMode.SUMMARY,
        )
    }
    var showMoveList by remember { mutableStateOf(false) }
    var showAddToRepertoire by remember { mutableStateOf(false) }
    var pendingExtendAdvance by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val gameShareOwnerId = gameShareService?.currentOwner?.collectAsState()?.value?.id
    val gameShareViewModel = key(gameShareService, game.id, game.contentHash, gameShareOwnerId) {
        if (gameShareService != null && gameShareOwnerId != null) {
            val sharingScope = rememberCoroutineScope()
            remember {
                GameShareViewModel(
                    scope = sharingScope,
                    service = gameShareService,
                )
            }
        } else {
            null
        }
    }
    val gameShareState = gameShareViewModel?.state?.collectAsState()?.value
    var showGameShareDialog by remember(gameShareViewModel) { mutableStateOf(false) }
    var sharingUrl by remember(gameShareViewModel) { mutableStateOf<String?>(null) }

    // 完了バナーはこの画面内で一度だけ消費する。
    var showCompletionBanner by remember { mutableStateOf(justCompleted) }
    LaunchedEffect(justCompleted) {
        if (justCompleted) {
            delay(2500)
            showCompletionBanner = false
        }
    }

    val selectedBlunder = selectedIdx?.let { reports.getOrNull(it) }
    val hasBestPv = selectedBlunder?.bestPv != null

    val evalGraphPoints = remember(positionEvals, game.userSide) {
        buildEvalGraphPoints(positionEvals, userIsGote = game.userSide == "gote")
    }
    val blunderPlies = remember(reports) { reports.map { it.ply.toInt() }.toSet() }
    val timeGraphData = remember(game.kifText, game.sourcePlace, game.timeControlRaw, game.timeControlByoyomiRaw, game.userSide) {
        game.kifText?.let { text ->
            runCatching {
                val moveTimes = KifParser().parse(text).timesSeconds
                buildTimeGraphData(
                    sourcePlace = game.sourcePlace,
                    timeControlRaw = game.timeControlRaw,
                    timeControlByoyomiRaw = game.timeControlByoyomiRaw,
                    moveTimesSeconds = moveTimes,
                    userSide = game.userSide,
                )
            }.getOrNull()
        }
    }

    val exitStudy: () -> Unit = exit@{
        val s = studyState ?: return@exit
        onStudyEnd()
        viewerMode = if (s.originIsBestPv) ViewerMode.BEST_PV else ViewerMode.MAINLINE
        plyIndex = s.originPlyIndex
        selectedIdx = s.originSelectedIdx
    }
    ReportBackHandler(enabled = studyState != null) { exitStudy() }

    val (movesInMode, startSfen) = remember(viewerMode, selectedBlunder) {
        when (viewerMode) {
            ViewerMode.MAINLINE -> game.movesUsi to null
            ViewerMode.BEST_PV -> {
                val pv = selectedBlunder?.bestPv
                    ?.split(" ")?.filter { it.isNotBlank() } ?: emptyList()
                pv to selectedBlunder?.sfenBefore
            }
        }
    }

    val maxPly = movesInMode.size
    val clampedPly = plyIndex.coerceIn(0, maxPly)

    val currentSfen = remember(viewerMode, clampedPly, selectedBlunder) {
        computeSfenAtStep(startSfen, movesInMode, clampedPly)
    }

    val prevSfen = remember(viewerMode, clampedPly, selectedBlunder) {
        if (clampedPly == 0) null
        else computeSfenAtStep(startSfen, movesInMode, clampedPly - 1)
    }

    val lastMoveDest = remember(viewerMode, clampedPly, selectedBlunder) {
        if (clampedPly <= 0) null
        else {
            movesInMode.getOrNull(clampedPly - 1)?.let { usiStr ->
                runCatching {
                    val move = ShogiMove.fromUsi(usiStr)
                    move.to.file to move.to.rank
                }.getOrNull()
            }
        }
    }

    val senteSuffix = if (game.userSide == "sente") stringResource(Res.string.player_you) else ""
    val goteSuffix = if (game.userSide == "gote") stringResource(Res.string.player_you) else ""
    val playersLine = buildAnnotatedString {
        append("▲")
        append(game.senteName ?: stringResource(Res.string.player_unknown))
        appendPlayerRating(game.senteRating)
        append(senteSuffix)
        append("　△")
        append(game.goteName ?: stringResource(Res.string.player_unknown))
        appendPlayerRating(game.goteRating)
        append(goteSuffix)
    }
    var showGameInfoDialog by remember { mutableStateOf(initialShowGameInfoDialog) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showEditPlayersDialog by remember { mutableStateOf(false) }

    val navInfo = rememberReportNavInfo(
        viewerMode = viewerMode,
        clampedPly = clampedPly,
        maxPly = maxPly,
        movesInMode = movesInMode,
        prevSfen = prevSfen,
        reports = reports,
        selectedBlunder = selectedBlunder,
        positionEvals = positionEvals,
        evalDisplay = evalDisplay,
        game = game,
        pvExtState = pvExtState,
        pvExtensionEnabled = pvExtensionEnabled,
    )

    val gameShareDraft = GameShareDraftFactory.from(game, clampedPly, studyState, flip)
    val canShareGame = gameShareViewModel != null && gameShareDraft != null

    // Why not ダイアログのボタンで直接共有: 表示中の画面を撮るため、ダイアログ自体が画像に写り込む。
    LaunchedEffect(sharingUrl) {
        val url = sharingUrl ?: return@LaunchedEffect
        repeat(2) { withFrameNanos { } }
        onShareGameUrl?.invoke(url)
        sharingUrl = null
    }

    if (showGameShareDialog && gameShareState != null && gameShareViewModel != null) {
        GameShareDialog(
            state = gameShareState,
            includesScreen = onShare != null,
            onCreate = { gameShareDraft?.let(gameShareViewModel::create) },
            onShare = { url ->
                if (onShare == null) {
                    onShareGameUrl?.invoke(url)
                } else {
                    showGameShareDialog = false
                    sharingUrl = url
                }
            },
            onDismiss = { showGameShareDialog = false },
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val screenHeight = maxHeight
        val twoPane = rememberWindowWidthClass(maxWidth) == WindowWidthClass.EXPANDED
        val twoPaneBoardMaxHeight = maxHeight * TwoPaneBoardHeightFraction

        // シートは盤を隠し切らない高さに制限する。
        MoveListBottomSheet(
            show = showMoveList,
            onDismiss = { showMoveList = false },
            sheetMaxHeight = screenHeight * 0.55f - 56.dp,
            moves = game.movesUsi,
            currentPly = plyIndex.coerceIn(0, game.movesUsi.size),
            positionEvals = positionEvals,
            evalDisplay = evalDisplay,
            userIsGote = game.userSide == "gote",
            onSelectPly = { ply ->
                viewerMode = ViewerMode.MAINLINE
                plyIndex = ply
                showMoveList = false
            },
        )

        if (showAddToRepertoire && repertoireRepository != null && game.movesUsi.isNotEmpty()) {
            val defaultEnd = if (plyIndex > 0) plyIndex else minOf(20, game.movesUsi.size)
            val suggested = game.openingTags?.split("|")?.firstOrNull { it.isNotBlank() }
                ?: game.openingStyle
                ?: ""
            dev.miyado.shogisupplement.ui.repertoire.AddToRepertoireSheet(
                repository = repertoireRepository,
                owner = repertoireOwner,
                sync = repertoireSync,
                movesUsi = game.movesUsi,
                initialEndPly = defaultEnd,
                suggestedName = suggested,
                userSide = game.userSide,
                flip = flip,
                onDismiss = { showAddToRepertoire = false },
                onCompleted = { msg ->
                    showAddToRepertoire = false
                    scope.launch { snackbarHostState.showSnackbar(msg) }
                },
            )
        }

        Scaffold(
            contentWindowInsets = thinTopBarScaffoldInsets(),
            snackbarHost = { SnackbarHost(snackbarHostState) },
        ) { padding ->
            val bottomContentPadding = padding.calculateBottomPadding()
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .scaffoldTopAndSides(padding),
            ) {

                ReportTopBar(
                    title = UiStrings.sourcePlaceLabel(game.sourcePlace) ?: game.fileName,
                    onBack = guardedBack,
                    onInfoClick = { showGameInfoDialog = true },
                    kifText = game.kifText,
                    onCopyKifClick = {
                        val kifText = game.kifText
                        if (kifText != null) {
                            onCopyKif(kifText)
                            scope.launch {
                                snackbarHostState.showSnackbar(getString(Res.string.kif_copied_message))
                            }
                        }
                    },
                    onAddToRepertoireClick = if (repertoireRepository != null && game.movesUsi.isNotEmpty()) {
                        { showAddToRepertoire = true }
                    } else {
                        null
                    },
                    onDeleteClick = if (canDelete) { { showDeleteDialog = true } } else null,
                    onShareClick = onShare,
                    onShareGameClick = if (canShareGame) {
                        { gameShareViewModel?.reset(); showGameShareDialog = true }
                    } else {
                        null
                    },
                )

                val studyCurrentSfen = remember(studyState) {
                    studyState?.let { computeSfenAtStep(it.baseSfen, it.moves, it.moves.size) }
                }
                val studyLastMoveDest = remember(studyState) {
                    val s = studyState ?: return@remember null
                    if (s.moves.isEmpty()) null
                    else s.moves.lastOrNull()?.let { usiStr ->
                        runCatching { ShogiMove.fromUsi(usiStr).to.file to ShogiMove.fromUsi(usiStr).to.rank }
                            .getOrNull()
                    }
                }

                val studySenteToMove = remember(studyCurrentSfen, currentSfen) {
                    SfenPosition.parse(studyCurrentSfen ?: currentSfen).isBlackTurn
                }

                val noBlundersMessage = when {
                    game.userSide != null && game.gameWinner != null ->
                        if (game.gameWinner == game.userSide) {
                            stringResource(Res.string.no_blunders_win)
                        } else {
                            UiStrings.noBlundersLoss(game.endReason ?: labelGameResultLoss)
                        }
                    else -> stringResource(Res.string.no_blunders_unknown)
                }

                val selectBlunderAndShowList: (Int) -> Unit = { idx ->
                    if (studyState == null) {
                        selectedIdx = idx
                        viewerMode = ViewerMode.MAINLINE
                        plyIndex = (reports[idx].ply - 1).toInt()
                        bodyMode = ReportBodyMode.LIST
                    }
                }

                val boardPane = rememberMovablePane {
                    ReportBoardArea(
                        studyState = studyState,
                        currentSfen = currentSfen,
                        studyCurrentSfen = studyCurrentSfen,
                        flip = flip,
                        lastMoveDest = lastMoveDest,
                        studyLastMoveDest = studyLastMoveDest,
                        clampedPly = clampedPly,
                        maxPly = maxPly,
                        viewerMode = viewerMode,
                        selectedIdx = selectedIdx,
                        studyOriginAbsolutePly = navInfo.studyOriginAbsolutePly,
                        studyOrigin = navInfo.studyOrigin,
                        onStartStudy = onStartStudy ?: { _, _, _, _, _, _, _, _, _ -> },
                        onStudySquareTapped = onStudySquareTapped,
                        onStudyHandPieceTapped = onStudyHandPieceTapped,
                        onPlyIndexChange = { plyIndex = it },
                        evalGraphPoints = if (analysisPending) emptyList() else evalGraphPoints,
                        evalGraphMaxPly = game.movesUsi.size,
                        blunderPlies = blunderPlies,
                        onEvalGraphPlyTapped = { ply ->
                            viewerMode = ViewerMode.MAINLINE
                            plyIndex = ply
                        },
                        onEvalGraphPlyDragged = { ply ->
                            viewerMode = ViewerMode.MAINLINE
                            plyIndex = ply
                        },
                        modifier = if (twoPane) {
                            Modifier.fillMaxWidth().heightIn(max = twoPaneBoardMaxHeight)
                        } else {
                            Modifier.adaptiveContentWidth().heightIn(max = boardMaxHeight())
                        },
                    )

                    StudyPromoteDialog(
                        show = studyState?.showPromoteDialog == true,
                        onDecision = onStudyPromoteDecision,
                    )

                    Box(modifier = Modifier.adaptiveContentWidth()) {
                        // 排他的な固定高スロットで検討モード切替時のY座標を保つ。
                        if (showCompletionBanner) {
                            ReportNavBannerRow(
                                text = stringResource(Res.string.analysis_completed_banner),
                                textColor = MaterialTheme.colorScheme.primary,
                                backgroundColor = MaterialTheme.shogiColors.primarySoft,
                            )
                        } else {
                            ReportNavRow(
                                studyState = studyState,
                                studySenteToMove = studySenteToMove,
                                onStudyStepBack = onStudyStepBack,
                                onStudyStepForward = {
                                    studyState?.let { onStudyChipTapped(it.moves.size + 1) }
                                },
                                // 終了はタブで行う（サマリー/悪手一覧を選べば検討から出る）。
                                onStudyExit = null,
                                navLabelAnnotated = navInfo.navLabelAnnotated,
                                onLabelClick = { showMoveList = true },
                                canGoFirst = clampedPly > 0,
                                onFirst = { plyIndex = 0 },
                                canGoPrev = clampedPly > 0,
                                onPrev = { plyIndex = (clampedPly - 1).coerceAtLeast(0) },
                                canGoNext = clampedPly < maxPly || navInfo.canTriggerExtend,
                                onNext = {
                                    if (clampedPly < maxPly) {
                                        plyIndex = clampedPly + 1
                                    } else if (navInfo.canTriggerExtend) {
                                        selectedBlunder?.let { blunder ->
                                            val sfenAtEnd = computeSfenAtStep(
                                                blunder.sfenBefore,
                                                movesInMode,
                                                movesInMode.size,
                                            )
                                            pendingExtendAdvance = true
                                            onExtendBestPv(blunder.id, sfenAtEnd, blunder.bestPv)
                                        }
                                    }
                                },
                                showExtendIndicator = navInfo.showExtendIndicator,
                                canTriggerExtend = navInfo.canTriggerExtend,
                                canGoLast = clampedPly < maxPly,
                                onLast = { plyIndex = maxPly },
                            )
                        }
                    }

                    if (studyState == null) {
                        LaunchedEffect(maxPly) {
                            if (pendingExtendAdvance) {
                                plyIndex = clampedPly + 1
                                pendingExtendAdvance = false
                            }
                        }
                        LaunchedEffect(selectedBlunder?.let { pvExtState[it.id] }) {
                            if (pendingExtendAdvance &&
                                selectedBlunder != null &&
                                pvExtState[selectedBlunder.id] is PvExtState.Error
                            ) {
                                pendingExtendAdvance = false
                            }
                        }
                    }
                }

                // 検討中かどうかは studyState が持つため、タブの実効状態はそこから導く。
                val activeTab = if (studyState != null || openingStudy) ReportBodyMode.STUDY else bodyMode
                val currentStudyState by rememberUpdatedState(studyState)
                val startStudyHere by rememberUpdatedState {
                    onStartStudy?.invoke(
                        currentSfen, flip, viewerMode == ViewerMode.BEST_PV,
                        clampedPly, selectedIdx,
                        navInfo.studyOriginAbsolutePly, navInfo.studyOrigin, null, null,
                    )
                    onStudyAutoAnalyze()
                }
                LaunchedEffect(openingStudy) {
                    if (!openingStudy) return@LaunchedEffect
                    // 切り替わったタブが画面に出てから準備を始める。1フレーム目はまだ描画の途中にある。
                    repeat(2) { withFrameNanos { } }
                    if (currentStudyState == null) startStudyHere()
                    // 始められなかったときに準備中のまま残さない。
                    withTimeoutOrNull(1_000) { snapshotFlow { currentStudyState }.first { it != null } }
                    openingStudy = false
                }
                val analytics = dev.miyado.shogisupplement.ui.common.LocalAnalyticsTracker.current
                val selectTab: (ReportBodyMode) -> Unit = { mode ->
                    if (mode != activeTab) {
                        analytics.track(
                            dev.miyado.shogisupplement.analytics.AnalyticsEvent.TabSelected(
                                screenName = "report",
                                tabName = mode.name.lowercase(),
                            ),
                        )
                    }
                    if (mode != ReportBodyMode.STUDY) {
                        openingStudy = false
                        if (studyState != null) exitStudy()
                    }
                    when (mode) {
                        ReportBodyMode.SUMMARY -> {
                            bodyMode = ReportBodyMode.SUMMARY
                            viewerMode = ViewerMode.MAINLINE
                        }
                        ReportBodyMode.LIST -> if (reports.isNotEmpty()) bodyMode = ReportBodyMode.LIST
                        ReportBodyMode.STUDY -> if (studyState == null && onStartStudy != null) openingStudy = true
                    }
                }

                val tabRow: @Composable () -> Unit = {
                    ReportTabRow(
                        active = activeTab,
                        onSelect = selectTab,
                        // 悪手が無いときに一覧を開けると、未解析でも「悪手は見つかりませんでした」と
                        // 出て解析済みの結果に見える。
                        isEnabled = { mode ->
                            when (mode) {
                                ReportBodyMode.LIST -> reports.isNotEmpty()
                                ReportBodyMode.STUDY -> onStartStudy != null
                                ReportBodyMode.SUMMARY -> true
                            }
                        },
                    )
                    // カード同士の間隔（上下4dpずつ）に合わせ、タブと本文の間も8dpにする。
                    Spacer(Modifier.height(4.dp))
                }

                val bodyPane = rememberMovablePane {
                    Box(modifier = Modifier.adaptiveContentWidth()) {
                        val studyPanelModifier = Modifier
                            .fillMaxSize()
                            .padding(start = 8.dp, top = 4.dp, end = 8.dp, bottom = 4.dp + bottomContentPadding)
                        if (studyState != null) {
                            StudyPanel(
                                studyState = studyState,
                                onChipTapped = onStudyChipTapped,
                                onBranchChipTapped = onStudyBranchChipTapped,
                                onBranchPopupDismiss = onStudyBranchPopupDismiss,
                                onBranchOptionSelected = onStudyBranchOptionSelected,
                                onAnalyze = onStudyAnalyze,
                                onCandidateTapped = onStudyCandidateSelected,
                                onVisibilityChanged = onStudyPanelVisibilityChanged,
                                onSave = onSaveStudy,
                                onDeleteBranch = onDeleteStudyBranch,
                                analysisAvailability = studyAnalysisAvailability,
                                modifier = studyPanelModifier,
                            )
                        } else if (openingStudy) {
                            StudyPanelOpening(studyPanelModifier)
                        } else {
                            when (bodyMode) {
                                ReportBodyMode.SUMMARY -> {
                                    ReportSummaryBody(
                                        evalGraphPoints = evalGraphPoints,
                                        maxPly = game.movesUsi.size,
                                        blunderPlies = blunderPlies,
                                        timeGraphData = timeGraphData,
                                        currentPly = clampedPly,
                                        onPlyTapped = { ply ->
                                            viewerMode = ViewerMode.MAINLINE
                                            plyIndex = ply
                                            val idx = reports.indexOfFirst { it.ply.toInt() == ply }
                                            if (idx >= 0) {
                                                selectedIdx = idx
                                                bodyMode = ReportBodyMode.LIST
                                            }
                                        },
                                        onPlyDragged = { ply ->
                                            viewerMode = ViewerMode.MAINLINE
                                            plyIndex = ply
                                        },
                                        reports = reports,
                                        noBlundersMessage = noBlundersMessage,
                                        strengthDisplayText = strengthDisplayText,
                                        matchRateDisplayText = matchRateDisplayText,
                                        blunderRateDisplayText = blunderRateDisplayText,
                                        analysisPending = analysisPending,
                                        onAnalyze = onAnalyze,
                                        onReanalyze = onReanalyze?.let { action -> { guarded(action) } },
                                        bottomContentPadding = bottomContentPadding,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                ReportBodyMode.LIST -> {
                                    ReportBlunderListBody(
                                        viewerMode = viewerMode,
                                        hasBestPv = hasBestPv,
                                        onSelectMainlineTab = {
                                            viewerMode = ViewerMode.MAINLINE
                                            plyIndex = clampedPly.coerceAtMost(game.movesUsi.size)
                                        },
                                        onSelectBestPvTab = {
                                            viewerMode = ViewerMode.BEST_PV
                                            plyIndex = 0
                                        },
                                        reports = reports,
                                        noBlundersMessage = noBlundersMessage,
                                        selectedIdx = selectedIdx,
                                        evalDisplay = evalDisplay,
                                        onSelectBlunder = selectBlunderAndShowList,
                                        bottomContentPadding = bottomContentPadding,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                ReportBodyMode.STUDY -> Unit
                            }
                        } // else (studyState == null)
                    }
                }

                // Why not 画面の底へ置く: edge-to-edgeでは底にsafe areaぶんの帯が残り、
                // タブと画面の縁が離れて座りが悪い。
                val bodyWithTabs: @Composable ColumnScope.() -> Unit = {
                    tabRow()
                    Box(modifier = Modifier.weight(1f)) { bodyPane() }
                }

                if (twoPane) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        Column(modifier = Modifier.weight(1f).fillMaxHeight()) { boardPane() }
                        VerticalDivider(
                            color = MaterialTheme.shogiColors.line,
                            modifier = Modifier.testTag("report_divider"),
                        )
                        Column(modifier = Modifier.weight(1f).fillMaxHeight()) { bodyWithTabs() }
                    }
                } else {
                    boardPane()
                    HorizontalDivider(
                        color = MaterialTheme.shogiColors.line,
                        modifier = Modifier.testTag("report_divider"),
                    )
                    bodyWithTabs()
                }
            } // Column
        } // Scaffold content lambda

        GameInfoDialog(
            show = showGameInfoDialog,
            onDismiss = { showGameInfoDialog = false },
            game = game,
            playersLine = playersLine,
            // pending中はKIF再解析完了時にKIFヘッダの対局者名で上書きされるため、
            // 解析完了後まで編集を持ち越させない。
            onEditPlayers = if (canEdit && !analysisPending) {
                { showGameInfoDialog = false; showEditPlayersDialog = true }
            } else {
                null
            },
        )
        EditPlayersDialog(
            show = showEditPlayersDialog,
            senteName = game.senteName,
            goteName = game.goteName,
            onConfirm = { senteName, goteName ->
                onUpdatePlayers(senteName, goteName)
                showEditPlayersDialog = false
            },
            onDismiss = { showEditPlayersDialog = false },
        )
        DeleteGameConfirmDialog(
            show = showDeleteDialog,
            canDeleteServer = game.uploadedAt != null,
            onConfirm = { deleteServer, onResult ->
                onDeleteGame(deleteServer, onResult)
            },
            onDismiss = { showDeleteDialog = false },
        )
    } // BoxWithConstraints
} // ReportScreen

fun computeSfenAtStep(startSfen: String?, moves: List<String>, steps: Int): String {
    val board = if (startSfen != null) {
        runCatching { ShogiBoard.fromSfen(startSfen) }.getOrElse { ShogiBoard() }
    } else {
        ShogiBoard()
    }
    val limit = steps.coerceAtMost(moves.size)
    for (i in 0 until limit) {
        runCatching { board.push(ShogiMove.fromUsi(moves[i])) }.onFailure { break }
    }
    return board.toSfen()
}
