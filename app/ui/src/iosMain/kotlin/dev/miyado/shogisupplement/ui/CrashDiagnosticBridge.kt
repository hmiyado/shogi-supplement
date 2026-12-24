package dev.miyado.shogisupplement.ui

import dev.miyado.shogisupplement.crash.RecoveryDiagnostic
import dev.miyado.shogisupplement.crash.sanitizeRecoveryDiagnostic
import kotlin.experimental.ExperimentalNativeApi

/**
 * 回復境界・未捕捉例外から抽出した秘匿済み診断情報をSwift側へ渡す橋渡し。
 * 未登録時は破棄する。
 */
object CrashDiagnosticBridge {
    private const val UNHANDLED_MAX_FRAMES = 20

    var handler: ((operation: String, exceptionType: String, frames: String) -> Unit)? = null

    var unhandledExceptionHandler: ((exceptionType: String, frames: String) -> Unit)? = null

    fun report(diagnostic: RecoveryDiagnostic) {
        handler?.invoke(
            diagnostic.operation,
            diagnostic.exceptionType,
            diagnostic.frames.joinToString("\n"),
        )
    }

    /**
     * Kotlin/Nativeの未捕捉例外を捕捉し、秘匿済みスタックを通知してから標準終了へ渡す。
     * Why not 例外メッセージをそのまま送る: 棋譜やパス等の秘匿情報が混入し得るため。
     */
    @OptIn(ExperimentalNativeApi::class)
    fun installUnhandledExceptionHook() {
        setUnhandledExceptionHook { throwable ->
            try {
                val diagnostic = sanitizeRecoveryDiagnostic(
                    operation = "kotlin.unhandled",
                    throwable = throwable,
                    maxFrames = UNHANDLED_MAX_FRAMES,
                )
                unhandledExceptionHandler?.invoke(
                    diagnostic.exceptionType,
                    diagnostic.frames.joinToString("\n"),
                )
            } catch (_: Throwable) {
                // 報告処理の失敗で本来のクラッシュ終了を妨げない。
            }
            terminateWithUnhandledException(throwable)
        }
    }
}
