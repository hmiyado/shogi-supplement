package dev.miyado.shogisupplement.ui.repertoire

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.miyado.shogisupplement.board.ShogiBoard
import dev.miyado.shogisupplement.board.ShogiMove
import dev.miyado.shogisupplement.notation.JapaneseNotation
import dev.miyado.shogisupplement.repertoire.RepertoireAddPlan
import dev.miyado.shogisupplement.repertoire.RepertoireCodec
import dev.miyado.shogisupplement.repertoire.RepertoireMergeCandidate
import dev.miyado.shogisupplement.repertoire.RepertoireRepository
import dev.miyado.shogisupplement.repertoire.RepertoireSync
import dev.miyado.shogisupplement.repertoire.addGameMoves
import dev.miyado.shogisupplement.repertoire.buildGameSfenTimeline
import dev.miyado.shogisupplement.repertoire.buildRepertoireMergeCandidates
import dev.miyado.shogisupplement.repertoire.createRepertoireFromGame
import dev.miyado.shogisupplement.repertoire.exactPositionKey
import dev.miyado.shogisupplement.repertoire.planGameAddition
import dev.miyado.shogisupplement.repertoire.reachableKeys
import dev.miyado.shogisupplement.ui.common.ShogiBoardView
import dev.miyado.shogisupplement.ui.common.defaultIoDispatcher
import dev.miyado.shogisupplement.ui.generated.resources.*
import dev.miyado.shogisupplement.ui.report.BoardTabRow
import dev.miyado.shogisupplement.ui.theme.IbmPlexMonoFamily
import dev.miyado.shogisupplement.ui.theme.shogiColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@OptIn(ExperimentalMaterial3Api::class, ExperimentalUuidApi::class)
@Composable
fun AddToRepertoireSheet(
    repository: RepertoireRepository,
    owner: String?,
    sync: RepertoireSync?,
    movesUsi: List<String>,
    initialEndPly: Int,
    suggestedName: String,
    userSide: String? = null,
    flip: Boolean,
    onDismiss: () -> Unit,
    onCompleted: (String) -> Unit,
) {
    val colors = MaterialTheme.shogiColors
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val timeline = remember(movesUsi) { buildGameSfenTimeline(movesUsi) }
    val maxPly = (timeline.size - 1).coerceAtLeast(0)
    val effectiveMoves = remember(movesUsi, maxPly) { movesUsi.take(maxPly) }

    var startPly by remember(movesUsi) { mutableIntStateOf(0) }
    var endPly by remember(movesUsi, initialEndPly) {
        mutableIntStateOf(initialEndPly.coerceIn(if (maxPly > 0) 1 else 0, maxPly))
    }
    var previewStart by remember(movesUsi) { mutableStateOf(false) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var newName by remember(suggestedName) { mutableStateOf(suggestedName.take(100)) }
    var candidates by remember { mutableStateOf<List<RepertoireMergeCandidate>>(emptyList()) }
    var reachableKeysByEntry by remember { mutableStateOf<Map<String, Set<String>>>(emptyMap()) }
    var selectedEntryId by remember { mutableStateOf<String?>(null) }
    var newStartIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var loading by remember(owner) { mutableStateOf(owner != null) }
    var saving by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(owner, effectiveMoves) {
        if (owner == null) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        try {
            try { sync?.synchronize() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* ローカル保存済みデータで続行する */ }
            val (computed, keysByEntry) = withContext(defaultIoDispatcher) {
                val built = buildRepertoireMergeCandidates(effectiveMoves, repository.entries(owner))
                built to built.associate { it.entry.id to it.document.reachableKeys() }
            }
            val opening = computed.filter { it.firstReachedPly == null }.mapTo(mutableSetOf()) { it.entry.id }
            candidates = computed
            reachableKeysByEntry = keysByEntry
            newStartIds = opening
            if (computed.isEmpty()) {
                selectedTab = 1
            } else {
                selectedEntryId = computed.firstOrNull { it.entry.id !in opening }?.entry?.id ?: computed.first().entry.id
            }
        } finally {
            loading = false
        }
    }

    val selectedCandidate = remember(candidates, selectedEntryId) {
        candidates.firstOrNull { it.entry.id == selectedEntryId }
    }
    // 定跡から辿れる局面を棋譜が通るなら、そこから足す範囲は一意に決まるので開始手数を選ばせない。
    val canEditStart = selectedTab == 1 ||
        (selectedTab == 0 && selectedEntryId?.let { it in newStartIds } == true)
    val reachedPly = if (selectedTab == 0) selectedCandidate?.firstReachedPly else null
    val minEndPly = reachedPly?.let { (it + 1).coerceAtMost(maxPly) } ?: if (maxPly > 0) 1 else 0
    // 合流点より手前で終わる範囲では何も足せないため、合流点以降を含む範囲へ寄せる。
    LaunchedEffect(minEndPly) {
        if (endPly < minEndPly) endPly = maxPly
    }
    val timelineKeys = remember(effectiveMoves) { buildGameSfenTimeline(effectiveMoves).map { exactPositionKey(it) } }
    // Why not remember(candidates, ...): シートの中身は親より先に再構成されることがあり、
    // 新しいcandidatesやselectedTabに古い計算結果が組み合わさる。
    val addPlans by remember(movesUsi, initialEndPly) {
        derivedStateOf {
            if (selectedTab != 0) emptyMap()
            else candidates.associate { candidate ->
                val start = candidate.firstReachedPly ?: startPly
                val reachable = reachableKeysByEntry[candidate.entry.id].orEmpty()
                candidate.entry.id to candidate.document.planGameAddition(timelineKeys, effectiveMoves, reachable, start, endPly)
            }
        }
    }
    val selectedPlan = selectedEntryId?.let { addPlans[it] }
    val previewPly = if (canEditStart && previewStart) startPly else endPly
    val previewSfen = timeline.getOrElse(previewPly.coerceIn(0, maxPly)) { timeline.first() }
    val previewLastMoveDest = remember(effectiveMoves, previewPly) {
        if (previewPly <= 0) null
        else effectiveMoves.getOrNull(previewPly - 1)?.let { usi ->
            runCatching { ShogiMove.fromUsi(usi).to.let { it.file to it.rank } }.getOrNull()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = scheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(Res.string.repertoire_add_from_game_title),
                style = MaterialTheme.typography.titleLarge,
            )

            if (owner == null) {
                Text(
                    text = stringResource(Res.string.repertoire_account_required),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.ink2,
                )
                return@Column
            }

            BoardTabRow(
                labels = listOf(
                    stringResource(Res.string.repertoire_add_tab_existing),
                    stringResource(Res.string.repertoire_add_tab_new),
                ),
                selected = selectedTab,
                onSelect = { selectedTab = it; errorMessage = null },
            )

            // 盤面プレビュー + 単一終了手数スライダー
            Surface(
                color = colors.surface2,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ShogiBoardView(
                        sfen = previewSfen,
                        modifier = Modifier.heightIn(max = 240.dp),
                        flip = flip,
                        lastMoveDest = previewLastMoveDest,
                    )

                    if (canEditStart) {
                        Text(
                            text = if (previewStart) {
                                stringResource(Res.string.repertoire_add_preview_start, startPly)
                            } else {
                                stringResource(Res.string.repertoire_add_preview_end, endPly)
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFamily),
                            color = colors.ink2,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CompactPlyStepper(
                                label = stringResource(Res.string.repertoire_add_start_ply, startPly),
                                active = previewStart,
                                canDec = startPly > 0,
                                canInc = startPly < endPly,
                                onSelect = { previewStart = true },
                                onDec = {
                                    startPly = (startPly - 1).coerceAtLeast(0)
                                    previewStart = true
                                },
                                onInc = {
                                    startPly = (startPly + 1).coerceAtMost(endPly)
                                    previewStart = true
                                },
                                modifier = Modifier.weight(1f),
                            )
                            CompactPlyStepper(
                                label = stringResource(Res.string.repertoire_add_end_ply, endPly),
                                active = !previewStart,
                                canDec = endPly > startPly,
                                canInc = endPly < maxPly,
                                onSelect = { previewStart = false },
                                onDec = {
                                    endPly = (endPly - 1).coerceAtLeast(startPly)
                                    previewStart = false
                                },
                                onInc = {
                                    endPly = (endPly + 1).coerceAtMost(maxPly)
                                    previewStart = false
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (maxPly > 0) {
                            RangeSlider(
                                value = startPly.toFloat()..endPly.toFloat(),
                                onValueChange = { range ->
                                    val newStart = range.start.roundToInt().coerceIn(0, maxPly)
                                    val newEnd = range.endInclusive.roundToInt().coerceIn(newStart, maxPly)
                                    if (newStart != startPly && newEnd == endPly) {
                                        previewStart = true
                                    } else if (newEnd != endPly) {
                                        previewStart = false
                                    }
                                    startPly = newStart
                                    endPly = newEnd
                                },
                                valueRange = 0f..maxPly.toFloat(),
                                modifier = Modifier.fillMaxWidth(),
                                colors = SliderDefaults.colors(
                                    thumbColor = scheme.primary,
                                    activeTrackColor = scheme.primary,
                                    inactiveTrackColor = colors.line,
                                ),
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = stringResource(Res.string.repertoire_add_range_label),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.ink2,
                            )
                            PlyStepper(
                                endPly = endPly,
                                minPly = minEndPly,
                                maxPly = maxPly,
                                onChange = { endPly = it },
                            )
                        }

                        val branchPly = if (selectedTab == 0) selectedPlan?.takeUnless { it.addsNewStart }?.firstNewPly else null
                        EndPlySlider(
                            endPly = endPly,
                            maxPly = maxPly,
                            branchPly = branchPly,
                            onValueChange = { endPly = it.coerceAtLeast(minEndPly) },
                        )
                    }
                }
            }

            errorMessage?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = colors.loss)
            }

            if (loading) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                }
            } else if (selectedTab == 0) {
                ExistingRepertoireTabContent(
                    candidates = candidates,
                    selectedCandidate = selectedCandidate,
                    timeline = timeline,
                    movesUsi = effectiveMoves,
                    startPly = startPly,
                    endPly = endPly,
                    userSide = userSide,
                    saving = saving,
                    plans = addPlans,
                    onSelect = { selectedEntryId = it.entry.id; errorMessage = null },
                    onConfirm = { candidate ->
                        saving = true
                        errorMessage = null
                        scope.launch {
                            try {
                                val merged = candidate.document.addGameMoves(effectiveMoves, candidate.firstReachedPly ?: startPly, endPly, side = userSide)
                                val ok = withContext(defaultIoDispatcher) {
                                    repository.compareAndSave(
                                        owner,
                                        candidate.entry.id,
                                        "line",
                                        candidate.entry.payload,
                                        RepertoireCodec.encode(merged),
                                    )
                                }
                                if (!ok) {
                                    errorMessage = getString(Res.string.repertoire_save_failed)
                                    saving = false
                                    return@launch
                                }
                                try { sync?.synchronize() }
                                catch (e: CancellationException) { throw e }
                                catch (_: Exception) { /* ローカル保存は完了済み */ }
                                onCompleted(getString(Res.string.repertoire_add_done_existing, candidate.document.name))
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                errorMessage = getString(Res.string.repertoire_save_failed)
                                saving = false
                            }
                        }
                    },
                )
            } else {
                NewRepertoireTabContent(
                    name = newName,
                    startPly = startPly,
                    endPly = endPly,
                    saving = saving,
                    onNameChange = { newName = it.take(100); errorMessage = null },
                    onConfirm = {
                        val trimmed = newName.trim()
                        if (trimmed.isEmpty()) return@NewRepertoireTabContent
                        saving = true
                        errorMessage = null
                        scope.launch {
                            try {
                                val doc = createRepertoireFromGame(trimmed, effectiveMoves, endPly, startPly = startPly, side = userSide)
                                withContext(defaultIoDispatcher) {
                                    repository.save(
                                        owner,
                                        Uuid.random().toString(),
                                        "line",
                                        RepertoireCodec.encode(doc),
                                    )
                                }
                                try { sync?.synchronize() }
                                catch (e: CancellationException) { throw e }
                                catch (_: Exception) { /* ローカル保存は完了済み */ }
                                onCompleted(getString(Res.string.repertoire_add_done_new, trimmed))
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                errorMessage = getString(Res.string.repertoire_save_failed)
                                saving = false
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun PlyStepper(
    endPly: Int,
    minPly: Int,
    maxPly: Int,
    onChange: (Int) -> Unit,
) {
    val colors = MaterialTheme.shogiColors
    val scheme = MaterialTheme.colorScheme
    Surface(
        color = scheme.surface,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, colors.line),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(colors.surface2)
                    .clickable(enabled = endPly > minPly) { onChange((endPly - 1).coerceAtLeast(minPly)) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "−",
                    fontWeight = FontWeight.Bold,
                    color = if (endPly > minPly) scheme.primary else colors.ink3,
                )
            }
            Text(
                text = stringResource(Res.string.repertoire_add_until_ply, endPly),
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = IbmPlexMonoFamily,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = scheme.onSurface,
            )
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(colors.surface2)
                    .clickable(enabled = endPly < maxPly) { onChange((endPly + 1).coerceAtMost(maxPly)) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "+",
                    fontWeight = FontWeight.Bold,
                    color = if (endPly < maxPly) scheme.primary else colors.ink3,
                )
            }
        }
    }
}

@Composable
private fun EndPlySlider(
    endPly: Int,
    maxPly: Int,
    branchPly: Int?,
    onValueChange: (Int) -> Unit,
) {
    val colors = MaterialTheme.shogiColors
    val scheme = MaterialTheme.colorScheme
    if (maxPly <= 0) return

    val minPly = 1
    val showBranch = branchPly != null && branchPly > 0 && branchPly <= maxPly
    val branchFraction = if (showBranch) (branchPly!!.toFloat() / maxPly.toFloat()).coerceIn(0f, 1f) else 0f
    val endFraction = (endPly.toFloat() / maxPly.toFloat()).coerceIn(0f, 1f)

    Column(modifier = Modifier.fillMaxWidth()) {
        if (showBranch) {
            val branchLabel = stringResource(Res.string.repertoire_add_branch_at, branchPly!!)
            val density = LocalDensity.current
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp),
            ) {
                val horizontalInsetPx = with(density) { 10.dp.toPx() }
                val usableWidthPx = (constraints.maxWidth - horizontalInsetPx * 2f).coerceAtLeast(1f)
                val pinCenterX = horizontalInsetPx + usableWidthPx * branchFraction
                val approxLabelWidthPx = with(density) { 86.dp.toPx() }
                val clampedLabelX = (pinCenterX - approxLabelWidthPx / 2f)
                    .coerceIn(0f, (constraints.maxWidth - approxLabelWidthPx).coerceAtLeast(0f))

                Text(
                    text = branchLabel,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = IbmPlexMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                    ),
                    color = scheme.primary,
                    maxLines = 1,
                    modifier = Modifier.offset { IntOffset(clampedLabelX.roundToInt(), 0) },
                )

                // ▼ を分岐点ティックの直上に厳密配置する
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(26.dp),
                ) {
                    val arrowHalf = 4.dp.toPx()
                    val arrowTop = 15.dp.toPx()
                    val arrowBottom = 22.dp.toPx()
                    val path = Path().apply {
                        moveTo(pinCenterX - arrowHalf, arrowTop)
                        lineTo(pinCenterX + arrowHalf, arrowTop)
                        lineTo(pinCenterX, arrowBottom)
                        close()
                    }
                    drawPath(path, color = scheme.primary)
                }
            }
        }

        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (showBranch) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(20.dp),
                ) {
                    val inset = 10.dp.toPx()
                    val trackWidth = (size.width - inset * 2f).coerceAtLeast(1f)
                    val trackY = size.height / 2f
                    val trackH = 5.dp.toPx()
                    val branchX = inset + trackWidth * branchFraction
                    val endX = inset + trackWidth * endFraction

                    drawRoundRect(
                        color = colors.line,
                        topLeft = Offset(inset, trackY - trackH / 2f),
                        size = Size(trackWidth, trackH),
                        cornerRadius = CornerRadius(trackH / 2f, trackH / 2f),
                    )
                    drawRoundRect(
                        color = scheme.primary.copy(alpha = 0.35f),
                        topLeft = Offset(inset, trackY - trackH / 2f),
                        size = Size((branchX - inset).coerceAtLeast(0f), trackH),
                        cornerRadius = CornerRadius(trackH / 2f, trackH / 2f),
                    )
                    if (endX > branchX) {
                        drawRect(
                            color = scheme.primary,
                            topLeft = Offset(branchX, trackY - trackH / 2f),
                            size = Size(endX - branchX, trackH),
                        )
                    }
                    drawLine(
                        color = scheme.primary,
                        start = Offset(branchX, trackY - 6.dp.toPx()),
                        end = Offset(branchX, trackY + 6.dp.toPx()),
                        strokeWidth = 2.dp.toPx(),
                    )
                }
            }
            Slider(
                value = endPly.toFloat(),
                onValueChange = { onValueChange(it.roundToInt().coerceIn(minPly, maxPly)) },
                valueRange = minPly.toFloat()..maxPly.toFloat(),
                modifier = Modifier.fillMaxWidth(),
                colors = SliderDefaults.colors(
                    thumbColor = scheme.primary,
                    activeTrackColor = if (showBranch) scheme.primary.copy(alpha = 0f) else scheme.primary,
                    inactiveTrackColor = if (showBranch) colors.line.copy(alpha = 0f) else colors.line,
                ),
            )
        }
    }
}

@Composable
private fun CompactPlyStepper(
    label: String,
    active: Boolean,
    canDec: Boolean,
    canInc: Boolean,
    onSelect: () -> Unit,
    onDec: () -> Unit,
    onInc: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.shogiColors
    val scheme = MaterialTheme.colorScheme
    Surface(
        color = if (active) colors.primarySoft else scheme.surface,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, if (active) scheme.primary else colors.line),
        modifier = modifier.clickable(onClick = onSelect),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(colors.surface2)
                    .clickable(enabled = canDec, onClick = onDec),
                contentAlignment = Alignment.Center,
            ) {
                Text("−", fontWeight = FontWeight.Bold, color = if (canDec) scheme.primary else colors.ink3)
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = IbmPlexMonoFamily,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                ),
                color = if (active) scheme.primary else scheme.onSurface,
                maxLines = 1,
            )
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(colors.surface2)
                    .clickable(enabled = canInc, onClick = onInc),
                contentAlignment = Alignment.Center,
            ) {
                Text("+", fontWeight = FontWeight.Bold, color = if (canInc) scheme.primary else colors.ink3)
            }
        }
    }
}

@Composable
private fun ExistingRepertoireTabContent(
    candidates: List<RepertoireMergeCandidate>,
    selectedCandidate: RepertoireMergeCandidate?,
    timeline: List<String>,
    movesUsi: List<String>,
    startPly: Int,
    endPly: Int,
    userSide: String?,
    saving: Boolean,
    plans: Map<String, RepertoireAddPlan>,
    onSelect: (RepertoireMergeCandidate) -> Unit,
    onConfirm: (RepertoireMergeCandidate) -> Unit,
) {
    val colors = MaterialTheme.shogiColors
    val scheme = MaterialTheme.colorScheme
    if (candidates.isEmpty()) {
        Text(
            text = stringResource(Res.string.repertoire_add_empty_existing),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.ink2,
        )
        return
    }

    Text(
        text = stringResource(Res.string.repertoire_add_target_section),
        style = MaterialTheme.typography.labelMedium,
        color = colors.ink2,
    )

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        candidates.forEach { candidate ->
            val selected = candidate.entry.id == selectedCandidate?.entry?.id
            val plan = plans.getValue(candidate.entry.id)
            val firstNewPly = plan.firstNewPly
            val branchMoveLabel = firstNewPly?.let { formatMoveAtPly(timeline, movesUsi, it) }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (selected) colors.primarySoft else scheme.surface,
                border = BorderStroke(1.dp, if (selected) scheme.primary else colors.line),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(candidate) },
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = candidate.document.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (candidate.hasLabelMatch) {
                            Spacer(Modifier.width(8.dp))
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = scheme.surface,
                                border = BorderStroke(1.dp, scheme.primary),
                            ) {
                                Text(
                                    text = stringResource(Res.string.repertoire_add_label_match_badge),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.primary,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }

                    val detailParts = buildList {
                        if (candidate.matchingLabels.isNotEmpty()) {
                            add(
                                stringResource(
                                    Res.string.repertoire_add_label_match_detail,
                                    candidate.matchingLabels.take(2).joinToString("・"),
                                ),
                            )
                        }
                        if (plan.addsNewStart) {
                            add(stringResource(Res.string.repertoire_add_as_new_root_detail))
                        } else if (firstNewPly != null && branchMoveLabel != null) {
                            add(
                                stringResource(
                                    Res.string.repertoire_add_branch_move_detail,
                                    firstNewPly + 1,
                                    branchMoveLabel,
                                ),
                            )
                        } else {
                            add(stringResource(Res.string.repertoire_add_already_included))
                        }
                    }
                    if (detailParts.isNotEmpty()) {
                        Text(
                            text = detailParts.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.ink2,
                        )
                    }
                }
            }
        }
    }

    if (selectedCandidate != null) {
        val plan = plans.getValue(selectedCandidate.entry.id)
        val firstNewPly = plan.firstNewPly
        val branchMoveLabel = firstNewPly?.let { formatMoveAtPly(timeline, movesUsi, it) }

        val sideLabel = when (userSide) {
            "sente" -> stringResource(Res.string.repertoire_root_side_sente)
            "gote" -> stringResource(Res.string.repertoire_root_side_gote)
            else -> null
        }
        val newStartNumber = plan.newStartNumber ?: (selectedCandidate.document.starts.size + 1)
        val previewText = when {
            plan.newMoveCount <= 0 || firstNewPly == null -> stringResource(Res.string.repertoire_add_already_included)
            plan.addsNewStart && sideLabel != null -> stringResource(
                Res.string.repertoire_add_preview_new_root_with_side,
                selectedCandidate.document.name,
                newStartNumber,
                sideLabel,
                startPly,
                endPly,
            )
            plan.addsNewStart -> stringResource(
                Res.string.repertoire_add_preview_new_root,
                selectedCandidate.document.name,
                newStartNumber,
                startPly,
                endPly,
            )
            firstNewPly == 0 -> stringResource(Res.string.repertoire_add_preview_from_start, endPly)
            else -> stringResource(
                Res.string.repertoire_add_preview_summary,
                firstNewPly,
                firstNewPly + 1,
                branchMoveLabel ?: "",
                plan.newMoveCount,
            )
        }

        Surface(
            shape = RoundedCornerShape(8.dp),
            color = colors.highlightSoft,
            border = BorderStroke(1.dp, colors.line),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = previewText,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurface,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            )
        }

        val canConfirm = plan.newMoveCount > 0
        Button(
            onClick = { onConfirm(selectedCandidate) },
            enabled = !saving && canConfirm,
            shape = RoundedCornerShape(8.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(Res.string.repertoire_add_existing_button, selectedCandidate.document.name))
        }
    }
}

@Composable
private fun NewRepertoireTabContent(
    name: String,
    startPly: Int,
    endPly: Int,
    saving: Boolean,
    onNameChange: (String) -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = MaterialTheme.shogiColors
    OutlinedTextField(
        value = name,
        onValueChange = onNameChange,
        label = { Text(stringResource(Res.string.repertoire_name)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    Text(
        text = stringResource(Res.string.repertoire_add_new_description, startPly, endPly),
        style = MaterialTheme.typography.bodySmall,
        color = colors.ink2,
    )
    Button(
        onClick = onConfirm,
        enabled = !saving && name.isNotBlank() && endPly >= startPly,
        shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(Res.string.repertoire_add_new_button))
    }
}

private fun formatMoveAtPly(timeline: List<String>, movesUsi: List<String>, ply: Int): String? {
    val sfen = timeline.getOrNull(ply) ?: return null
    val usi = movesUsi.getOrNull(ply) ?: return null
    return runCatching { JapaneseNotation.format(usi, ShogiBoard.fromSfen(sfen)) }.getOrNull() ?: usi
}
