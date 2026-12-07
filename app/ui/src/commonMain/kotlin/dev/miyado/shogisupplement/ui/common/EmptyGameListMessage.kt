package dev.miyado.shogisupplement.ui.common

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.miyado.shogisupplement.ui.generated.resources.Res
import dev.miyado.shogisupplement.ui.generated.resources.home_no_games
import dev.miyado.shogisupplement.ui.generated.resources.home_no_games_plus
import dev.miyado.shogisupplement.ui.navigation.rootTabsOverlayContent
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun EmptyGameListMessage(modifier: Modifier = Modifier) {
    Text(
        stringResource(if (rootTabsOverlayContent) Res.string.home_no_games_plus else Res.string.home_no_games),
        modifier = modifier,
        style = MaterialTheme.typography.bodyMedium,
    )
}
