package dev.miyado.shogisupplement.ui

import dev.miyado.shogisupplement.engine.KuroganeStudyEngine
import dev.miyado.shogisupplement.ui.report.LiveStudy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO

/** Swift が提供する同期探索。呼び出しと解放は解析ワーカー上で行う。 */
interface KuroganeSession {
    fun search(position: String, reset: Boolean): String

    /** 出力を1行ずつ [onLine] へ渡し、falseが返るか [stop] されるか [nodes] を読み終えるまで戻らない。 */
    fun study(position: String, nodes: Long, multiPv: Int, onLine: (String) -> Boolean)

    /** 別スレッドから呼べる唯一の操作。 */
    fun stop()
    fun close()
}

object KuroganeAnalysisBridge {
    var open: (() -> KuroganeSession?)? = null

    /** Kurogane を同梱していないビルドではnull。 */
    internal fun liveStudy(): LiveStudy? {
        val open = open ?: return null
        return LiveStudy(Dispatchers.Main) {
            KuroganeStudyEngine(Dispatchers.IO) {
                val session = checkNotNull(open())
                KuroganeStudyEngine.Session(session::study, session::stop, session::close)
            }
        }
    }
}
