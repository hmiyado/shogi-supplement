package dev.miyado.shogisupplement.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import platform.UIKit.UIApplication

/** 端末内解析の間だけ自動ロックを止める。ロックするとアプリごと停止し、解析が進まない。 */
internal object AnalysisScreenAwake {
    // キャンセルした解析の終了は次の解析の開始より遅れることがあるため、真偽値ではなく数で持つ。
    private var holders = 0

    suspend fun <T> hold(block: suspend () -> T): T {
        var held = false
        try {
            withContext(Dispatchers.Main) {
                held = true
                change(1)
            }
            return block()
        } finally {
            withContext(NonCancellable + Dispatchers.Main) { if (held) change(-1) }
        }
    }

    private fun change(delta: Int) {
        holders += delta
        UIApplication.sharedApplication.idleTimerDisabled = holders > 0
    }
}
