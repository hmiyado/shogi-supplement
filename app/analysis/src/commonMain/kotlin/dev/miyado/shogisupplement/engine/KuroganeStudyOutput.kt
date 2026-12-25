package dev.miyado.shogisupplement.engine

import dev.miyado.shogisupplement.blunder.Score

/** Kurogane の1回の探索出力を、検討用の候補へ直す。棋譜全体の解析には使わない。 */
class KuroganeStudyOutput(private val legal: Set<String>, multiPv: Int = Engine.STUDY_MULTI_PV) {
    private val count = minOf(legal.size, multiPv)
    private val iterations = mutableMapOf<Int, MutableMap<Int, PvInfo>>()
    private var bestMove: String? = null

    /** 1行を取り込む。その行で同じ深さの候補が出そろったときだけ途中経過を返す。 */
    fun accept(line: String): StudySnapshot? {
        val words = line.trim().split(' ')
        if (words.first() == "bestmove") bestMove = words.getOrNull(1)
        if (words.first() != "info" || "upperbound" in words || "lowerbound" in words) return null
        fun value(key: String): String? = words.indexOf(key).takeIf { it >= 0 }?.let { words.getOrNull(it + 1) }
        val depth = value("depth")?.toIntOrNull() ?: return null
        val rank = if ("multipv" in words) value("multipv")?.toIntOrNull() ?: return null else 1
        val move = value("pv")?.takeIf { it in legal } ?: return null
        val score = when (value("score")) {
            "cp" -> Score.Cp(value("cp")?.toIntOrNull() ?: return null)
            "mate" -> Score.Mate(value("mate")?.toIntOrNull() ?: return null, verified = "mateverified" in words)
            else -> return null
        }
        // 終局後まで続く読み筋があるため、検討に必要な合法な初手だけを渡す。
        iterations.getOrPut(depth) { mutableMapOf() }[rank] =
            PvInfo(rank, score, listOf(move), value("nodes")?.toLongOrNull() ?: return null)
        return if (rank == count) rows(depth).takeIf { it.size == count }?.let { StudySnapshot(depth, it) } else null
    }

    /** 終わった探索の結論。最善手と一致する第1候補がなければ失敗させる。 */
    fun finish(): StudySnapshot {
        val best = requireNotNull(bestMove).also { require(it in legal) }
        var partial: StudySnapshot? = null
        for (depth in iterations.keys.sortedDescending()) {
            if (iterations.getValue(depth)[1]?.pv?.first() != best) continue
            val snapshot = StudySnapshot(depth, rows(depth))
            // 固定ノードで中断すると、最善手が変わった深さで第1候補しか確定しないことがある。
            if (partial == null) {
                partial = snapshot
                if (snapshot.isProvenMate) return snapshot
            }
            if (snapshot.candidates.size == count) return snapshot
        }
        return partial ?: error("No legal Kurogane evaluation matching bestmove")
    }

    private fun rows(depth: Int): List<PvInfo> =
        iterations.getValue(depth).let { rows -> (1..count).mapNotNull { rows[it] }.distinctBy { it.pv.first() } }
}
