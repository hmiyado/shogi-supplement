package dev.miyado.shogisupplement.ui.common

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf

// Why not 各Scaffoldに既定のまま任せる: 背景を画面の端まで通す環境（iOS）はノッチを含む
// insetを全画面へ同じ値で配る必要がある。引く箇所は1つに保つ——2箇所で引くと
// CMP 1.11.1のiOSはキーボードを開いたときに上が二重に空く。
/** Scaffoldに渡すinsets。未提供ならMaterial3の既定。 */
val LocalScaffoldContentInsets = compositionLocalOf<WindowInsets?> { null }

@Composable
fun scaffoldContentInsets(): WindowInsets =
    LocalScaffoldContentInsets.current ?: ScaffoldDefaults.contentWindowInsets

/** 左上に重なるウィンドウ操作ボタンが占める範囲。[height]はボタンを避けるためにsafe areaの上端へ足された分。 */
data class WindowControlsArea(val width: Dp, val height: Dp)

val LocalWindowControlsArea = compositionLocalOf { WindowControlsArea(0.dp, 0.dp) }

/** [ShogiThinTopBar]を先頭に置く画面のinsets。タイトル行がボタンの横に並ぶため、ボタンの高さは空けない。 */
@Composable
fun thinTopBarScaffoldInsets(): WindowInsets =
    scaffoldContentInsets().exclude(WindowInsets(top = LocalWindowControlsArea.current.height))

/** TopAppBarのinsets。ウィンドウ操作ボタンの下ではなく横に並べる。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun topAppBarInsets(): WindowInsets {
    val controls = LocalWindowControlsArea.current
    return TopAppBarDefaults.windowInsets
        .exclude(WindowInsets(top = controls.height))
        .add(WindowInsets(left = controls.width))
}

/** 下端はリストのcontentPaddingに含めるため、ここでは上端と左右だけを適用する。 */
@Composable
fun Modifier.scaffoldTopAndSides(padding: PaddingValues): Modifier {
    val direction = LocalLayoutDirection.current
    return padding(
        start = padding.calculateStartPadding(direction),
        top = padding.calculateTopPadding(),
        end = padding.calculateEndPadding(direction),
    )
}
