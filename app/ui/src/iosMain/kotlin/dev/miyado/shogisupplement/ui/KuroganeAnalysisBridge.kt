package dev.miyado.shogisupplement.ui

/** Swift が提供する同期探索。呼び出しと解放は解析ワーカー上で行う。 */
interface KuroganeSession {
    fun search(position: String, reset: Boolean): String
    fun close()
}

object KuroganeAnalysisBridge {
    var open: (() -> KuroganeSession?)? = null
}
