package dev.miyado.shogisupplement.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.miyado.shogisupplement.ui.generated.resources.*
import dev.miyado.shogisupplement.ui.theme.shogiColors
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.vectorResource

@Composable
internal fun <T> CompactSelector(value: T, options: List<T>, label: @Composable (T) -> String, select: (T) -> Unit) {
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
