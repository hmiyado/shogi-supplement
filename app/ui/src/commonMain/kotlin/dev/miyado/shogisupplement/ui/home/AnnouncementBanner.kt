package dev.miyado.shogisupplement.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import dev.miyado.shogisupplement.announcement.Announcement
import dev.miyado.shogisupplement.ui.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.vectorResource

@Composable
internal fun AnnouncementBanner(item: Announcement, dismiss: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val uriHandler = LocalUriHandler.current
    var failed by remember(item) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(colors.primaryContainer, RoundedCornerShape(8.dp))) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                item.message, Modifier.weight(1f).padding(vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurface,
            )
            TextButton(
                onClick = {
                    failed = try {
                        uriHandler.openUri(item.actionUrl)
                        false
                    } catch (_: Exception) {
                        true
                    }
                },
                modifier = Modifier.widthIn(max = 128.dp),
                contentPadding = PaddingValues(horizontal = 6.dp),
            ) {
                Text(item.actionLabel, Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(4.dp))
                Icon(vectorResource(Res.drawable.ic_announcement_external), null, Modifier.size(14.dp))
            }
            IconButton(onClick = { dismiss(item.id) }) {
                Icon(
                    vectorResource(Res.drawable.ic_outlined_close), stringResource(Res.string.close),
                    Modifier.size(20.dp), tint = colors.onSurfaceVariant,
                )
            }
        }
        if (failed) {
            Text(stringResource(Res.string.announcement_open_failed), Modifier.padding(12.dp), color = colors.error)
        }
    }
}
