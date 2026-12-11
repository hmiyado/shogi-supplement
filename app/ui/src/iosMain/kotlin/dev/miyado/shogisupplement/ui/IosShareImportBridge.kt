package dev.miyado.shogisupplement.ui

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * iOS Share Extension から受け取った共有棋譜を Kotlin 側へ受け渡すブリッジ。
 *
 * Why StateFlow (not SharedFlow): コールドスタート時は画面の組み立て（同意・ウォークスルー通過）
 * より先に Swift が共有データを読むため、消費されるまで1件保持して取りこぼしを防ぐ。
 */
object IosShareImportBridge {

    data class SharedPayload(val fileName: String?, val text: String?)

    private val _pending = MutableStateFlow<SharedPayload?>(null)
    val pending: StateFlow<SharedPayload?> = _pending.asStateFlow()

    fun deliverSharedKif(fileName: String?, text: String?) {
        _pending.value = SharedPayload(fileName = fileName, text = text)
    }

    fun consume(expected: SharedPayload): Boolean = _pending.compareAndSet(expected, null)
}
