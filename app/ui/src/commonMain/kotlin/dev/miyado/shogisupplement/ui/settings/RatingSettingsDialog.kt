package dev.miyado.shogisupplement.ui.settings


import org.jetbrains.compose.resources.vectorResource

import dev.miyado.shogisupplement.ui.text.UiStrings

import org.jetbrains.compose.resources.stringResource
import dev.miyado.shogisupplement.ui.generated.resources.*

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.miyado.shogisupplement.rating.RankScale
import dev.miyado.shogisupplement.rating.ShogiRank
import dev.miyado.shogisupplement.ui.theme.TextStyleData


private val WARS_RULES: List<Pair<String, String>> @Composable get() = UiStrings.warsRules
private val KIOU_RULES: List<Pair<String, String>> @Composable get() = UiStrings.kiouRules

// ─── 将棋ウォーズ/棋桜 段級位ヘルパー ──────────────────────────────────────

/**
 * 段級位ピッカーの初期表示インデックス（どちらも最低級=目盛りの先頭）。
 * 1級寄りだと、未申告のまま誤操作で確定したときに「対局サービスでの最高段級位」
 * （推定棋力詳細画面）の算出を実態より高く見せかねないため、最低級を既定にする。
 */
private val WARS_RANK_DEFAULT_INDEX = 0
private val KIOU_RANK_DEFAULT_INDEX = 0

/** レーティング制サービスの初期表示値。 */
private const val DEFAULT_RATING_TEXT = "1750"

/**
 * 棋力設定ダイアログ。UI順: サービス選択 → アカウント名 → ルール別段級位/レート（任意）。
 * サービス/ルール/段級位は申告のみで相応判定には使わない。アカウント名は先後自動選択の
 * 判定材料になる。savedServiceRanks はサービス→ルール→rankRaw（ルールごとに段級位が違うためネスト）。
 */
@Composable
fun RatingSettingsDialog(
    savedService: String = "lishogi",
    savedRatingRaw: Int? = null,
    savedRatingRule: String? = null,
    savedServiceAccounts: Map<String, String> = emptyMap(),
    savedServiceRanks: Map<String, Map<String, Int>> = emptyMap(),
    onConfirm: (service: String?, ratingRaw: Int?, ratingRule: String?, serviceAccountsNew: Map<String, String>, ranks: Map<String, Map<String, Int>>) -> Unit,
    onDismiss: () -> Unit,
) {
    val labelStrengthDetailLishogiRatingLabel = stringResource(Res.string.strength_detail_lishogi_rating_label)

    var service by remember { mutableStateOf(savedService) }
    // レーティング制サービス（lishogi・将棋クエスト）ごとの入力値。単一のstateにすると
    // サービス切替時に前のサービスの値が残ったまま別サービスとして保存されてしまうため分ける。
    val repository = dev.miyado.shogisupplement.ui.walkthrough.LocalWalkthroughRepository.current
    val serviceRatingTexts = remember {
        mutableStateMapOf<String, String>().also { map ->
            if (savedRatingRaw != null) map[savedService] = savedRatingRaw.toString()
            repository?.selectedServices()?.forEach { (id, rating) -> map[id] = rating?.toString().orEmpty() }
        }
    }
    // サービスごとのアカウント名（state-aware map）
    val serviceAccountNames = remember {
        mutableStateMapOf<String, String>().also { map ->
            savedServiceAccounts.forEach { (svc, name) -> map[svc] = name }
        }
    }
    // ルール別 rankIdx（Compose state-aware map で再描画を保証）
    val warsRankIndices = remember {
        mutableStateMapOf<String, Int>().also { map ->
            savedServiceRanks["shogi_wars"]?.forEach { (rule, raw) ->
                val rank = ShogiRank.fromRaw(raw) ?: return@forEach
                map[rule] = RankScale.WARS.toIndex(rank)
            }
        }
    }
    val kiouRankIndices = remember {
        mutableStateMapOf<String, Int>().also { map ->
            savedServiceRanks["kiou"]?.forEach { (rule, raw) ->
                val rank = ShogiRank.fromRaw(raw) ?: return@forEach
                map[rule] = RankScale.KIOU.toIndex(rank)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.rating_dialog_title)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                // ── 1. サービス選択（任意）────────────────────────────────────
                Text(stringResource(Res.string.rating_field_service), style = MaterialTheme.typography.labelMedium)
                UiStrings.serviceOptions.forEach { (value, label) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { service = value },
                    ) {
                        RadioButton(selected = service == value, onClick = { service = value })
                        Text(label)
                    }
                }

                Spacer(Modifier.height(8.dp))

                // ── 2. アカウント名（サービスごと、先後自動選択に使用）──────────
                // 現在選択中のサービスのアカウント名を入力する（段級位と同じタブ内）
                val currentAccountName = serviceAccountNames[service] ?: ""
                OutlinedTextField(
                    value = currentAccountName,
                    onValueChange = { serviceAccountNames[service] = it },
                    label = { Text(stringResource(Res.string.rating_field_account_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(8.dp))

                // ── 3. ルール別段級位/レート入力 ────────────────────────────
                when (service) {
                    "lishogi", "shogi_quest" -> {
                        // レーティング制サービス: レーティング数値1行
                        Text(stringResource(Res.string.rating_field_rating), style = MaterialTheme.typography.labelMedium)
                        val currentRatingText = serviceRatingTexts[service] ?: DEFAULT_RATING_TEXT
                        OutlinedTextField(
                            value = currentRatingText,
                            onValueChange = { serviceRatingTexts[service] = it },
                            label = { Text(labelStrengthDetailLishogiRatingLabel) },
                            textStyle = TextStyleData,
                            singleLine = true,
                        )
                    }
                    "shogi_wars" -> {
                        Text(stringResource(Res.string.rating_field_rank), style = MaterialTheme.typography.labelMedium)
                        WARS_RULES.forEach { (ruleId, ruleLabel) ->
                            ServiceRuleRankRow(
                                ruleLabel = ruleLabel,
                                scale = RankScale.WARS,
                                currentIdx = warsRankIndices[ruleId] ?: WARS_RANK_DEFAULT_INDEX,
                                onIdxChange = { warsRankIndices[ruleId] = it },
                            )
                        }
                    }
                    "kiou" -> {
                        Text(stringResource(Res.string.rating_field_rank), style = MaterialTheme.typography.labelMedium)
                        KIOU_RULES.forEach { (ruleId, ruleLabel) ->
                            ServiceRuleRankRow(
                                ruleLabel = ruleLabel,
                                scale = RankScale.KIOU,
                                currentIdx = kiouRankIndices[ruleId] ?: KIOU_RANK_DEFAULT_INDEX,
                                onIdxChange = { kiouRankIndices[ruleId] = it },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                // ルール別 rankRaw を収集して serviceRanks Map を作る
                val builtServiceRanks = buildMap<String, Map<String, Int>> {
                    val warsMap = warsRankIndices.mapValues { (_, idx) -> RankScale.WARS.fromIndex(idx).toRaw() }
                    if (warsMap.isNotEmpty()) put("shogi_wars", warsMap)
                    val kiouMap = kiouRankIndices.mapValues { (_, idx) -> RankScale.KIOU.fromIndex(idx).toRaw() }
                    if (kiouMap.isNotEmpty()) put("kiou", kiouMap)
                }
                // レーティング制サービスのレートは savedRatingRaw/serviceRatingTexts で扱う
                // （ルール別ではなく単一値。保存できるのは選択中サービス1件分のみ）。
                val ratingRaw = when (service) {
                    "shogi_wars", "kiou" -> null // ルール別に保存するため単一値は使わない
                    else -> (serviceRatingTexts[service] ?: DEFAULT_RATING_TEXT).toIntOrNull()
                }
                // 空でないアカウント名だけを保存する
                val builtAccounts = serviceAccountNames
                    .filterValues { it.isNotBlank() }
                    .mapValues { (_, v) -> v.trim() }
                onConfirm(
                    service.ifEmpty { null },
                    ratingRaw,
                    null, // ルール別に保存するため selectedRule は使わない
                    builtAccounts,
                    builtServiceRanks,
                )
            }) {
                Text(stringResource(Res.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.cancel))
            }
        },
    )
}

/**
 * ルール別段級位ピッカー行。currentIdx は解決済みの値（保存済み値 ?: サービス別初期値）として渡す。
 * ユーザーが操作しない限り onIdxChange は呼ばれないため、未保存のまま確定した場合は保存されない。
 */
@Composable
private fun ServiceRuleRankRow(
    ruleLabel: String,
    scale: RankScale,
    currentIdx: Int,
    onIdxChange: (Int) -> Unit,
) {
    val labelRatingDecrease = stringResource(Res.string.rating_decrease)
    val labelRatingIncrease = stringResource(Res.string.rating_increase)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
    ) {
        Text(
            ruleLabel,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
        )
        TextButton(
            onClick = { if (currentIdx > 0) onIdxChange(currentIdx - 1) },
            enabled = currentIdx > 0,
        ) { Icon(vectorResource(Res.drawable.ic_auto_mirrored_filled_keyboard_arrow_left), contentDescription = labelRatingDecrease) }
        Text(
            scale.labels[currentIdx],
            modifier = Modifier.width(56.dp),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodySmall,
        )
        TextButton(
            onClick = { if (currentIdx < scale.labels.lastIndex) onIdxChange(currentIdx + 1) },
            enabled = currentIdx < scale.labels.lastIndex,
        ) { Icon(vectorResource(Res.drawable.ic_auto_mirrored_filled_keyboard_arrow_right), contentDescription = labelRatingIncrease) }
    }
}
