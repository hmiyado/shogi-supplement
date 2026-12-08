package dev.miyado.shogisupplement.ui

import dev.miyado.shogisupplement.crash.RecoveryDiagnostic

/**
 * 回復境界で抽出した秘匿済み診断情報をSwift側へ渡す橋渡し。
 * 未登録時は破棄する。
 */
object CrashDiagnosticBridge {
    var handler: ((operation: String, exceptionType: String, frames: String) -> Unit)? = null

    fun report(diagnostic: RecoveryDiagnostic) {
        handler?.invoke(
            diagnostic.operation,
            diagnostic.exceptionType,
            diagnostic.frames.joinToString("\n"),
        )
    }
}
