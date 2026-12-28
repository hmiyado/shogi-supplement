package dev.miyado.shogisupplement.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import dev.miyado.shogisupplement.ui.common.defaultIoDispatcher
import dev.miyado.shogisupplement.ui.generated.resources.*
import dev.miyado.shogisupplement.upload.UploadOrchestrator
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource

@Composable
fun StatisticsSyncDialog(sync: UploadOrchestrator, refresh: () -> Unit) {
    val scope = rememberCoroutineScope()
    val conflict = sync.statisticsConflict.collectAsState().value ?: return
    if (conflict.owner != sync.statisticsOwner) return
    fun answer(local: Boolean?) {
        scope.launch {
            withContext(defaultIoDispatcher) { sync.answerConflict(conflict, local) }
            if (local != null) refresh()
        }
    }
    AlertDialog(
        onDismissRequest = { answer(null) },
        title = { Text(stringResource(Res.string.sync_conflict)) },
        text = { Text(stringResource(Res.string.sync_conflict_body, conflict.name)) },
        dismissButton = {
            TextButton(onClick = { answer(null) }) { Text(stringResource(Res.string.sync_later)) }
            TextButton(onClick = { answer(false) }) { Text(stringResource(Res.string.sync_remote)) }
        },
        confirmButton = {
            TextButton(onClick = { answer(true) }) { Text(stringResource(Res.string.sync_local)) }
        },
    )
}
