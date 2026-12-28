package dev.miyado.shogisupplement.ui.navigation

import dev.miyado.shogisupplement.ui.common.WindowControlsArea
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.ComposeUIViewController
import dev.miyado.shogisupplement.navigation.RootTab
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGPoint
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSProcessInfo
import platform.UIKit.*
import platform.darwin.NSObject

internal const val RootTabActionWidthPoints = 72

/**
 * ウィンドウ操作ボタンの範囲（pt）を測る。実装はSwift側に置く。
 * UIViewLayoutRegionはiOS 26以降のクラスで、Kotlin/Nativeから参照すると強参照になり、
 * それより古いiOSではアプリが起動できない。
 */
interface WindowControlsMeter {
    fun width(view: UIView): Double
    fun height(view: UIView): Double
}

internal val LocalNativeRootTabs = staticCompositionLocalOf<NativeRootTabs> {
    error("Native root tab host is required")
}

@OptIn(ExperimentalForeignApi::class)
internal class NativeRootTabs {
    var onSelect: ((RootTab) -> Unit)? = null
    var windowControls by mutableStateOf(WindowControlsArea(0.dp, 0.dp))
        internal set
    private val delegate = object : NSObject(), UITabBarControllerDelegateProtocol {
        override fun tabBarController(tabBarController: UITabBarController, didSelectViewController: UIViewController) {
            RootTab.entries.getOrNull(tabBarController.selectedIndex.toInt())?.let { onSelect?.invoke(it) }
        }
    }
    val controller = UITabBarController().apply {
        view.backgroundColor = UIColor.clearColor
        view.hidden = true
        this.delegate = this@NativeRootTabs.delegate
    }

    fun setVisible(visible: Boolean) {
        controller.view.hidden = !visible
        controller.parentViewController?.view?.setNeedsLayout()
    }

    fun update(selected: RootTab, titles: List<String>, tint: Color, onSelect: (RootTab) -> Unit) {
        this.onSelect = onSelect
        if (controller.viewControllers.isNullOrEmpty()) {
            controller.viewControllers = RootTab.entries.map { tab ->
                UIViewController().apply {
                    view.backgroundColor = UIColor.clearColor
                    view.userInteractionEnabled = false
                    val symbol = when (tab) {
                        RootTab.HOME -> "house"
                        RootTab.GAMES -> "list.bullet.rectangle"
                        RootTab.REPERTOIRE -> "book"
                    }
                    tabBarItem = UITabBarItem(title = titles[tab.ordinal], image = UIImage.systemImageNamed(symbol), tag = tab.ordinal.toLong())
                }
            }
        }
        controller.viewControllers?.filterIsInstance<UIViewController>()?.forEachIndexed { index, child ->
            child.tabBarItem.title = titles[index]
        }
        controller.selectedIndex = selected.ordinal.toULong()
        val tintColor = UIColor(red = tint.red.toDouble(), green = tint.green.toDouble(), blue = tint.blue.toDouble(), alpha = 1.0)
        controller.tabBar.tintColor = tintColor
        // iPadの上部タブはtabBarの色を引き継がない。
        controller.view.tintColor = tintColor
        controller.parentViewController?.view?.setNeedsLayout()
    }
}

@OptIn(ExperimentalForeignApi::class)
internal fun rootTabHostController(
    windowControlsMeter: WindowControlsMeter,
    content: @Composable () -> Unit,
): UIViewController {
    val tabs = NativeRootTabs()
    val compose = ComposeUIViewController {
        CompositionLocalProvider(LocalNativeRootTabs provides tabs) { content() }
    }
    return RootTabHostController(compose, tabs, windowControlsMeter)
}

@OptIn(ExperimentalForeignApi::class)
private class NativeTabTouchView : UIView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0)) {
    override fun hitTest(point: CValue<CGPoint>, withEvent: UIEvent?): UIView? {
        val target = super.hitTest(point, withEvent) ?: return null
        var ancestor: UIView? = target
        while (ancestor != null && ancestor !== this) {
            // iPadの上部タブの項目はUIControlではなくセルで組まれている。
            if (ancestor is UIControl || ancestor is UICollectionViewCell) return target
            ancestor = ancestor.superview
        }
        return null
    }
}

@OptIn(ExperimentalForeignApi::class)
private class RootTabHostController(
    private val compose: UIViewController,
    private val host: NativeRootTabs,
    private val windowControlsMeter: WindowControlsMeter,
) : UIViewController(nibName = null, bundle = null) {
    private val tabs = host.controller
    private val tabTouchView = NativeTabTouchView()
    private var appliedInsets: HorizontalInsets? = null

    override fun viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = UIColor.clearColor
        addChildViewController(compose)
        view.addSubview(compose.view)
        compose.didMoveToParentViewController(this)
        addChildViewController(tabs)
        tabTouchView.backgroundColor = UIColor.clearColor
        view.addSubview(tabTouchView)
        tabTouchView.addSubview(tabs.view)
        tabs.didMoveToParentViewController(this)
    }

    override fun viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        compose.view.setFrame(view.bounds)
        host.windowControls = WindowControlsArea(windowControlsMeter.width(view).dp, windowControlsMeter.height(view).dp)
        // Duoの縦型バーは96ptを超えるため、ネイティブコンテナを下端だけに閉じ込めない。
        view.bounds.useContents {
            val actionWidth = if (showsTabsAtTop()) 0 else RootTabActionWidthPoints
            tabTouchView.setFrame(CGRectMake(0.0, 0.0, (size.width - actionWidth).coerceAtLeast(0.0), size.height))
        }
        tabs.view.setFrame(tabTouchView.bounds)
        tabs.view.layoutIfNeeded()
        updateComposeInsets()
    }

    /** 上部タブは右下の追加ボタンと重ならないため、全幅の中央に置ける。 */
    private fun showsTabsAtTop(): Boolean =
        traitCollection.userInterfaceIdiom == UIUserInterfaceIdiomPad &&
            traitCollection.horizontalSizeClass == UIUserInterfaceSizeClassRegular &&
            NSProcessInfo.processInfo.operatingSystemVersion.useContents { majorVersion >= 18 }

    private fun updateComposeInsets() {
        val insets = if (tabs.view.hidden || tabs.viewControllers.isNullOrEmpty()) {
            HorizontalInsets(0.0, 0.0)
        } else {
            val contentFrame = if (NSProcessInfo.processInfo.operatingSystemVersion.useContents { majorVersion >= 26 }) {
                tabs.contentLayoutGuide.layoutFrame
            } else {
                tabs.selectedViewController?.view?.safeAreaLayoutGuide?.layoutFrame ?: tabs.view.bounds
            }
            // システムの安全領域は既にComposeにも届くため、バーが追加した横幅だけを足す。
            val boundsWidth = tabs.view.bounds.useContents { size.width }
            val nativeInsets = tabs.view.safeAreaInsets
            contentFrame.useContents {
                HorizontalInsets(
                    (origin.x - nativeInsets.useContents { left }).coerceAtLeast(0.0),
                    (boundsWidth - origin.x - size.width - nativeInsets.useContents { right }).coerceAtLeast(0.0),
                )
            }
        }
        if (insets != appliedInsets) {
            appliedInsets = insets
            compose.setAdditionalSafeAreaInsets(UIEdgeInsetsMake(0.0, insets.left, 0.0, insets.right))
        }
    }

    private data class HorizontalInsets(val left: Double, val right: Double)

}
