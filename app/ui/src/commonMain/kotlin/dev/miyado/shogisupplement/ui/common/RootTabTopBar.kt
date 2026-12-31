package dev.miyado.shogisupplement.ui.common

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.miyado.shogisupplement.ui.navigation.rootTabsOverlayContent

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RootTabTopBar(
    title: @Composable () -> Unit,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        expandedHeight = 64.dp,
        windowInsets = topAppBarInsets(),
        title = { ProvideTextStyle(MaterialTheme.typography.headlineMedium, title) },
        navigationIcon = navigationIcon,
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = if (rootTabsOverlayContent) Color.Transparent else MaterialTheme.colorScheme.surface,
        ),
    )
}
