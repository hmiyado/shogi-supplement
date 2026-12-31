package dev.miyado.shogisupplement.ui.common

import androidx.compose.runtime.staticCompositionLocalOf
import dev.miyado.shogisupplement.analytics.AnalyticsTracker
import dev.miyado.shogisupplement.analytics.NoopAnalyticsTracker

/** UI層から利用状況イベントを記録するための CompositionLocal。未供給時は no-op。 */
val LocalAnalyticsTracker = staticCompositionLocalOf<AnalyticsTracker> { NoopAnalyticsTracker }
