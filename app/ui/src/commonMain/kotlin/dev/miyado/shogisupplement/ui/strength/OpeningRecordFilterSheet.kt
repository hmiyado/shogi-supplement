package dev.miyado.shogisupplement.ui.strength

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import dev.miyado.shogisupplement.db.OpeningGame
import dev.miyado.shogisupplement.db.OpeningGameFilter
import dev.miyado.shogisupplement.db.OpeningPerspective
import dev.miyado.shogisupplement.db.TIME_CONTROL_OTHER
import dev.miyado.shogisupplement.db.distinctOpeningSources
import dev.miyado.shogisupplement.db.distinctOpeningTags
import dev.miyado.shogisupplement.db.distinctOpeningTimeControls
import dev.miyado.shogisupplement.ui.common.exposeTestTags
import dev.miyado.shogisupplement.ui.common.withMonoNumbers
import dev.miyado.shogisupplement.ui.gamelist.FilterAxisRow
import dev.miyado.shogisupplement.ui.gamelist.FilterChipItem
import dev.miyado.shogisupplement.ui.generated.resources.*
import dev.miyado.shogisupplement.ui.text.UiStrings
import org.jetbrains.compose.resources.stringResource

private const val AXES_MAX_HEIGHT_FRACTION = 0.6f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OpeningRecordFilterSheet(
    games: List<OpeningGame>,
    filter: OpeningGameFilter,
    onFilterChange: (OpeningGameFilter) -> Unit,
    onApply: () -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    val maxAxesHeight = with(LocalDensity.current) {
        LocalWindowInfo.current.containerSize.height.toDp() * AXES_MAX_HEIGHT_FRACTION
    }
    ModalBottomSheet(
        modifier = Modifier.exposeTestTags(),
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(Res.string.game_list_filter_sheet_title), style = MaterialTheme.typography.titleLarge)
            OpeningRecordFilterAxes(
                games = games,
                filter = filter,
                onFilterChange = onFilterChange,
                modifier = Modifier.heightIn(max = maxAxesHeight).verticalScroll(rememberScrollState()),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onClear, modifier = Modifier.weight(1f).testTag("filter_clear_button")) {
                    Text(stringResource(Res.string.game_list_filter_clear))
                }
                Button(onClick = onApply, modifier = Modifier.weight(1f).testTag("filter_apply_button")) {
                    Text(stringResource(Res.string.game_list_filter_apply))
                }
            }
        }
    }
}

@Composable
fun OpeningRecordFilterAxes(
    games: List<OpeningGame>,
    filter: OpeningGameFilter,
    onFilterChange: (OpeningGameFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    /** 選ぶと0局になる値は選べない。選択中の値はいつでも外せる。 */
    @Composable
    fun Axis(
        label: String,
        tag: String,
        values: List<String>,
        isSelected: (String) -> Boolean,
        toggled: (String) -> OpeningGameFilter,
        chipLabel: @Composable (String) -> AnnotatedString = { AnnotatedString(it) },
    ) {
        if (values.isEmpty()) return
        FilterAxisRow(label) {
            values.forEach { value ->
                val next = toggled(value)
                FilterChipItem(
                    label = chipLabel(value),
                    selected = isSelected(value),
                    testTag = "opening_filter_${tag}_$value",
                    enabled = isSelected(value) || games.any(next::matches),
                    onClick = { onFilterChange(next) },
                )
            }
        }
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Axis(
            stringResource(Res.string.opening_record_filter_styles, stringResource(Res.string.opening_record_own_styles)),
            tag = "own",
            values = games.distinctOpeningTags(OpeningPerspective.OWN),
            isSelected = { it in filter.ownStyles },
            toggled = { filter.copy(ownStyles = filter.ownStyles.toggle(it)) },
        )
        Axis(
            stringResource(Res.string.opening_record_filter_styles, stringResource(Res.string.opening_record_opponent_styles)),
            tag = "opponent",
            values = games.distinctOpeningTags(OpeningPerspective.OPPONENT),
            isSelected = { it in filter.opponentStyles },
            toggled = { filter.copy(opponentStyles = filter.opponentStyles.toggle(it)) },
        )
        Axis(
            stringResource(Res.string.game_list_filter_source),
            tag = "source",
            values = games.distinctOpeningSources(),
            isSelected = { it == filter.source },
            toggled = { value -> filter.copy(source = value.takeUnless { it == filter.source }) },
            chipLabel = { AnnotatedString(UiStrings.sourceFilterLabel(it)) },
        )
        Axis(
            stringResource(Res.string.game_list_filter_time_control),
            tag = "time_control",
            values = games.distinctOpeningTimeControls(),
            isSelected = { it == filter.timeControl },
            toggled = { value -> filter.copy(timeControl = value.takeUnless { it == filter.timeControl }) },
            chipLabel = {
                if (it == TIME_CONTROL_OTHER) {
                    AnnotatedString(stringResource(Res.string.game_list_filter_other))
                } else {
                    withMonoNumbers(it)
                }
            },
        )
        Axis(
            stringResource(Res.string.game_list_filter_side),
            tag = "side",
            values = listOf("sente", "gote"),
            isSelected = { it == filter.side },
            toggled = { value -> filter.copy(side = value.takeUnless { it == filter.side }) },
            chipLabel = {
                AnnotatedString(
                    stringResource(if (it == "sente") Res.string.player_side_sente else Res.string.player_side_gote),
                )
            },
        )
    }
}

private fun Set<String>.toggle(value: String): Set<String> = if (value in this) this - value else this + value
