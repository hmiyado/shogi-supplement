package dev.miyado.shogisupplement.engine

import dev.miyado.shogisupplement.blunder.Score

/** Kurogane の検討用出力。棋譜全体の解析には使わない。 */
object KuroganeStudyOutput {
    fun candidates(output: String, legal: Set<String>): List<PvInfo> {
        val lines = output.trimEnd().lines()
        val best = lines.last().split(' ')
        require(best.first() == "bestmove" && best.getOrNull(1) in legal)
        val iterations = mutableMapOf<Int, MutableMap<Int, PvInfo>>()
        for (line in lines) {
            if (!line.startsWith("info depth ")) continue
            val words = line.split(' ')
            if ("upperbound" in words || "lowerbound" in words) continue
            fun value(key: String): String? = words.indexOf(key).takeIf { it >= 0 }?.let { words.getOrNull(it + 1) }
            val depth = value("depth")?.toIntOrNull() ?: continue
            val rank = if ("multipv" in words) value("multipv")?.toIntOrNull() ?: continue else 1
            val move = value("pv")?.takeIf { it in legal } ?: continue
            val score = when (value("score")) {
                "cp" -> Score.Cp(value("cp")?.toIntOrNull() ?: continue)
                "mate" -> Score.Mate(value("mate")?.toIntOrNull() ?: continue, verified = "mateverified" in words)
                else -> continue
            }
            // 終局後まで続く読み筋があるため、検討に必要な合法な初手だけを渡す。
            iterations.getOrPut(depth) { mutableMapOf() }[rank] =
                PvInfo(rank, score, listOf(move), value("nodes")?.toLongOrNull() ?: continue)
        }
        val count = minOf(legal.size, Engine.STUDY_MULTI_PV)
        var partial: List<PvInfo>? = null
        for (depth in iterations.keys.sortedDescending()) {
            val iteration = iterations.getValue(depth)
            val first = iteration[1] ?: continue
            if (first.pv.first() != best[1]) continue
            val rows = (1..count).mapNotNull { iteration[it] }.distinctBy { it.pv.first() }
            // 固定ノードで中断すると、最善手が変わった深さで第1候補しか確定しないことがある。
            if (partial == null) {
                partial = rows
                if ((first.score as? Score.Mate)?.verified == true) return rows
            }
            if (rows.size == count) return rows
        }
        return partial ?: error("No legal Kurogane evaluation matching bestmove")
    }
}
