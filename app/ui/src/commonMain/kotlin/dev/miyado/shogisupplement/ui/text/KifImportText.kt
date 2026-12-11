package dev.miyado.shogisupplement.ui.text

import androidx.compose.runtime.Composable
import dev.miyado.shogisupplement.kifu.KifImportController
import dev.miyado.shogisupplement.kifu.KifOrigin
import dev.miyado.shogisupplement.kifu.InvalidKifReason
import dev.miyado.shogisupplement.ui.generated.resources.*
import org.jetbrains.compose.resources.stringResource

val KifImportController.Step.Failed.message: String
    @Composable get() = stringResource(when (reason) {
        InvalidKifReason.EMPTY -> when (origin) {
            KifOrigin.CLIPBOARD -> Res.string.kif_clipboard_empty
            KifOrigin.SHARE -> Res.string.kif_share_empty
            else -> Res.string.kif_file_empty
        }
        InvalidKifReason.INVALID -> when (origin) {
            KifOrigin.CLIPBOARD -> Res.string.kif_clipboard_invalid
            KifOrigin.SHARE -> Res.string.kif_share_invalid
            else -> Res.string.kif_file_invalid
        }
    })
