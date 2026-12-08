package dev.miyado.shogisupplement.ui.walkthrough

import androidx.compose.foundation.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.animation.core.tween
import dev.miyado.shogisupplement.ui.common.CompactSelector
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.miyado.shogisupplement.db.*
import dev.miyado.shogisupplement.rating.RankScale
import dev.miyado.shogisupplement.ui.common.ReportBackHandler
import dev.miyado.shogisupplement.ui.generated.resources.*
import dev.miyado.shogisupplement.ui.text.UiStrings
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

internal val LocalWalkthroughRepository = staticCompositionLocalOf<SettingsRepository?> { null }
internal val LocalGuideDismiss = compositionLocalOf<(() -> Unit)?> { null }

@Composable
fun WalkthroughGate(repository: SettingsRepository, content: @Composable () -> Unit) {
    var stage by remember(repository) { mutableStateOf(repository.walkthroughStage()) }
    if (stage == WalkthroughStage.INTRO) {
        WalkthroughScreen { declarations ->
            repository.completeWalkthrough(declarations)
            stage = repository.walkthroughStage()
        }
    } else {
        val dismiss: (() -> Unit)? = if (stage == WalkthroughStage.HOME_GUIDE) ({
            runCatching { repository.dismissHomeGuide() }
            stage = WalkthroughStage.COMPLETE
        }) else null
        CompositionLocalProvider(LocalWalkthroughRepository provides repository, LocalGuideDismiss provides dismiss, content = content)
    }
}

private val serviceOrder = listOf("shogi_wars", "kiou", "shogi_quest", "lishogi")
private val titles = listOf(Res.string.wt_title0, Res.string.wt_title1, Res.string.wt_title2, Res.string.wt_title3, Res.string.wt_title4)
private val bodies = listOf(Res.string.app_title, Res.string.wt_body1, Res.string.wt_body2, Res.string.wt_body3, Res.string.wt_body4, Res.string.wt_body5)
private val images = listOf(Res.drawable.wt_icon, Res.drawable.wt_strength, Res.drawable.wt_mistake, Res.drawable.wt_drill)

private class Input(val service: String, val rules: List<Pair<String, String>>) {
    val scale = if (service == "kiou") RankScale.KIOU else RankScale.WARS
    var ranks by mutableStateOf(List(rules.size) { -1 })
    var text by mutableStateOf("")
    var detailed by mutableStateOf(false)
    var deferred by mutableStateOf(false)
    val invalid get() = text.isNotEmpty() && (text.toIntOrNull() ?: 0) <= 0
    fun declaration(): ServiceDeclaration {
        if (deferred) return ServiceDeclaration(service)
        val values = rules.mapIndexedNotNull { i, rule ->
            ranks[i].takeIf { it >= 0 }?.let { rule.first to scale.fromIndex(it).toRaw() }
        }.toMap()
        return ServiceDeclaration(service, text.toIntOrNull(), values)
    }
}

@Composable
fun WalkthroughScreen(initialPage: Int = 0, onComplete: (List<ServiceDeclaration>) -> Unit) {
    var selected by rememberSaveable { mutableStateOf(listOf<String>()) }
    var none by rememberSaveable { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val names = UiStrings.serviceOptions.toMap()
    val rules = mapOf("shogi_wars" to UiStrings.warsRules, "kiou" to UiStrings.kiouRules)
    val inputs = serviceOrder.associateWith { id ->
        val serviceRules = rules[id].orEmpty()
        val saver = androidx.compose.runtime.saveable.listSaver<Input, Any>(
            save = { listOf(it.text, it.detailed, it.deferred) + it.ranks },
            restore = { list -> Input(id, serviceRules).apply {
                text = list[0] as String
                detailed = list[1] as Boolean
                deferred = list[2] as Boolean
                ranks = list.drop(3).map { it as Int }
            } },
        )
        rememberSaveable(id, saver = saver) { Input(id, serviceRules) }
    }
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(initialPage = initialPage) {
        val blocked = selected.indexOfFirst { inputs.getValue(it).run { invalid && !deferred } }
        5 + if (blocked < 0) selected.size else blocked + 1
    }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val page = pager.settledPage
    LaunchedEffect(page) { failed = false }
    fun moveTo(target: Int) {
        scope.launch {
            if (kotlin.math.abs(target - page) > 1) pager.scrollToPage(target)
            else pager.animateScrollToPage(target, animationSpec = tween(200))
        }
    }
    val current = selected.getOrNull(page - 5)?.let(inputs::getValue)
    val total = if (none) 5 else 5 + selected.size.coerceAtLeast(1)
    fun advance(skip: Boolean) {
        failed = false
        if (pager.isScrollInProgress) return
        focus.clearFocus()
        current?.deferred = skip
        when {
            skip && page < 4 -> moveTo(4)
            page == total - 1 || skip && page == 4 -> {
                val entries = if (page == 4) emptyList() else selected.map { inputs.getValue(it).declaration() }
                failed = runCatching { onComplete(entries) }.isFailure
            }
            skip && current?.invalid == true -> pager.requestScrollToPage(page + 1)
            else -> moveTo(page + 1)
        }
    }
    fun back() { if (!pager.isScrollInProgress && page > 0) moveTo(page - 1) }
    val canAdvance = (page != 4 || none || selected.isNotEmpty()) && current?.invalid != true
    ReportBackHandler(page > 0, ::back)
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.Center) {
        val artHeight = minOf(310.dp, maxHeight * 0.36f)
        val side = if (maxWidth < 400.dp) 16.dp else 24.dp
        Column(Modifier.widthIn(max = 440.dp).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = side).heightIn(min = 48.dp)) {
                if (page > 0) TextButton(onClick = ::back) { Text(stringResource(Res.string.back)) }
                Spacer(Modifier.weight(1f))
                if (page != 3 && !(page == 4 && none)) TextButton(onClick = { advance(true) }) {
                    Text(stringResource(when {
                        page < 4 -> Res.string.wt_skip
                        page == 4 -> Res.string.wt_later
                        else -> Res.string.wt_defer
                    }))
                }
            }
            HorizontalPager(
                state = pager,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                pageSpacing = 16.dp,
                key = { index -> selected.getOrNull(index - 5) ?: "intro-$index" },
            ) { index ->
                val entry = selected.getOrNull(index - 5)?.let(inputs::getValue)
                if (index >= 5 && entry == null) return@HorizontalPager
                val intro = index < 4
                val align = if (intro) TextAlign.Center else TextAlign.Start
                Column(
                    Modifier.fillMaxSize().padding(horizontal = side).verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
                    verticalArrangement = if (intro) Arrangement.Center else Arrangement.Top,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (intro) {
                        val imageModifier = if (index == 0) Modifier.size(minOf(168.dp, artHeight))
                            else Modifier.widthIn(max = 340.dp).fillMaxWidth().height(artHeight)
                        Image(painterResource(images[index]), null, imageModifier.clip(RoundedCornerShape(if (index == 0) 36.dp else 12.dp)))
                        Spacer(Modifier.height(24.dp))
                    }
                    if (index == 0) Text(stringResource(Res.string.app_title))
                    Text(
                        if (entry == null) stringResource(titles[index])
                        else stringResource(Res.string.wt_service, names.getValue(entry.service)),
                        Modifier.fillMaxWidth().semantics { heading() },
                        style = if (index == 0) MaterialTheme.typography.displayMedium else MaterialTheme.typography.headlineSmall,
                        textAlign = align,
                    )
                    if (index > 0) Text(stringResource(bodies[index.coerceAtMost(5)]),
                        Modifier.fillMaxWidth().padding(vertical = 16.dp), textAlign = align,
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                    if (index == 4) {
                        Column(Modifier.widthIn(max = 324.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            serviceOrder.chunked(2).forEach { pair ->
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    pair.forEach { id ->
                                        Choice(names.getValue(id), id in selected, Modifier.weight(1f).aspectRatio(1f)) { checked ->
                                            none = false
                                            selected = serviceOrder.filter { if (it == id) checked else it in selected }
                                        }
                                    }
                                }
                            }
                            Choice(stringResource(Res.string.wt_none), none, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                none = it
                                selected = emptyList()
                            }
                        }
                    }
                    if (entry != null) ServiceInput(entry)
                }
            }
            if (failed) Text(stringResource(Res.string.wt_error), color = colors.error)
            val progress = stringResource(Res.string.wt_progress, total.toString(), (page + 1).toString())
            Row(Modifier.align(Alignment.CenterHorizontally).padding(vertical = 16.dp)
                .semantics { contentDescription = progress; liveRegion = LiveRegionMode.Polite },
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(total) { i ->
                    Spacer(Modifier.size(if (i == pager.currentPage) 20.dp else 7.dp, 7.dp)
                        .background(if (i == pager.currentPage) colors.primary else colors.outlineVariant, RoundedCornerShape(4.dp)))
                }
            }
            Button(onClick = { advance(false) }, modifier = Modifier.fillMaxWidth().padding(start = side, end = side, bottom = 16.dp).heightIn(min = 48.dp),
                enabled = canAdvance) {
                Text(stringResource(when {
                    page == total - 1 -> Res.string.wt_start
                    page == 4 -> Res.string.wt_input
                    else -> Res.string.wt_next
                }))
            }
        }
    }
}

@Composable
private fun Choice(name: String, checked: Boolean, modifier: Modifier, toggle: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Box(modifier.clip(shape).background(if (checked) colors.primaryContainer else colors.surface)
        .border(1.dp, if (checked) colors.primary else colors.outlineVariant, shape)
        .toggleable(checked, role = Role.Checkbox, onValueChange = toggle), contentAlignment = Alignment.Center) {
        Text(name, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
        Checkbox(checked, null, Modifier.align(Alignment.TopEnd).padding(8.dp))
    }
}

@Composable
private fun ServiceInput(input: Input) {
    if (input.rules.isEmpty()) {
        OutlinedTextField(input.text, { input.deferred = false; input.text = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(Res.string.wt_rating)) },
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = dev.miyado.shogisupplement.ui.theme.IbmPlexMonoFamily),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), isError = input.invalid)
        if (input.invalid) Text(stringResource(Res.string.wt_invalid), color = MaterialTheme.colorScheme.error)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        RankChoice(stringResource(Res.string.wt_rank), input.scale, input.ranks.distinct().singleOrNull()) { value ->
            input.deferred = false
            input.ranks = List(input.rules.size) { value }
        }
        Text(stringResource(Res.string.wt_all), style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = { input.detailed = !input.detailed }) { Text(stringResource(Res.string.wt_detail)) }
        if (input.detailed) input.rules.forEachIndexed { i, rule ->
            RankChoice(rule.second, input.scale, input.ranks[i]) { value ->
                input.deferred = false
                input.ranks = input.ranks.toMutableList().apply { this[i] = value }
            }
        }
    }
}

@Composable
private fun RankChoice(label: String, scale: RankScale, index: Int?, change: (Int) -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f))
            CompactSelector(
                value = index ?: -2,
                options = listOf(-1) + scale.labels.indices.reversed(),
                label = { value ->
                    when (value) {
                        -2 -> stringResource(Res.string.wt_mixed)
                        -1 -> stringResource(Res.string.strength_detail_rule_unset)
                        else -> scale.labels[value]
                    }
                },
                select = change,
            )
        }
    }
}
