package dev.miyado.shogisupplement.ui

import dev.miyado.shogisupplement.blunder.Score
import dev.miyado.shogisupplement.board.ShogiBoard
import dev.miyado.shogisupplement.engine.Engine
import dev.miyado.shogisupplement.engine.PvInfo
import dev.miyado.shogisupplement.engine.StudyEngine
import dev.miyado.shogisupplement.ui.common.defaultIoDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

object KuroganeStudy {
    var search: ((String) -> String)? = null
    private val lock = Mutex()

    internal fun create(): StudyEngine = object : StudyEngine {
        override suspend fun analyzeSfen(
            sfen: String,
            additionalMoves: List<String>,
            nodes: Int,
            multiPv: Int,
        ): List<PvInfo> = withContext(defaultIoDispatcher) {
            require(nodes == Engine.DEFAULT_NODES && multiPv == Engine.STUDY_MULTI_PV)
            val board = ShogiBoard.fromSfen(sfen)
            for (move in additionalMoves) {
                board.push(board.legalMoves().first { it.toUsiString() == move })
            }
            val legal = board.legalMoves().map { it.toUsiString() }.toSet()
            if (legal.isEmpty()) return@withContext emptyList()
            val position = buildString {
                append("position sfen ").append(sfen)
                if (additionalMoves.isNotEmpty()) append(" moves ").append(additionalMoves.joinToString(" "))
            }
            require(position.none { it.isISOControl() })
            val output = lock.withLock { checkNotNull(search)(position) }
            candidates(output, legal)
        }

        override fun quit() = Unit
    }

    internal fun candidates(output: String, legal: Set<String>): List<PvInfo> {
        val lines = output.lines()
        val best = lines.last().split(' ')
        require(best.first() == "bestmove" && best.getOrNull(1) in legal)
        val iterations = mutableMapOf<Int, MutableMap<Int, PvInfo>>()
        for (line in lines) {
            if (!line.startsWith("info depth ")) continue
            val words = line.split(' ')
            if ("upperbound" in words || "lowerbound" in words) continue
            fun value(key: String): String? = words.indexOf(key).takeIf { it >= 0 }?.let { words.getOrNull(it + 1) }
            val depth = value("depth")?.toIntOrNull() ?: continue
            val rank = value("multipv")?.toIntOrNull() ?: 1
            val move = value("pv")?.takeIf { it in legal } ?: continue
            val score = when (value("score")) {
                "cp" -> Score.Cp(value("cp")?.toIntOrNull() ?: continue)
                "mate" -> Score.Mate(value("mate")?.toIntOrNull() ?: continue, verified = false)
                else -> continue
            }
            // Only the legal root move is needed by StudyController. Continuations can extend past game end.
            iterations.getOrPut(depth) { mutableMapOf() }[rank] =
                PvInfo(rank, score, listOf(move), value("nodes")?.toLongOrNull() ?: continue)
        }
        val count = minOf(legal.size, Engine.STUDY_MULTI_PV)
        for (depth in iterations.keys.sortedDescending()) {
            val rows = (1..count).mapNotNull { iterations[depth]?.get(it) }
            if (rows.map { it.pv.first() }.distinct().size == count && rows.first().pv.first() == best[1]) {
                return rows
            }
        }
        error("No complete Kurogane iteration")
    }
}
