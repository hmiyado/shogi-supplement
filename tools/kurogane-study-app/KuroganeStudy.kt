package dev.miyado.shogisupplement.ui

import dev.miyado.shogisupplement.blunder.Score
import dev.miyado.shogisupplement.blunder.KuroganeWinProb
import dev.miyado.shogisupplement.board.ShogiBoard
import dev.miyado.shogisupplement.engine.Engine
import dev.miyado.shogisupplement.engine.PvInfo
import dev.miyado.shogisupplement.engine.KuroganeStudyOutput
import dev.miyado.shogisupplement.engine.StudyEngine
import dev.miyado.shogisupplement.ui.common.defaultIoDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

object KuroganeStudy {
    var search: ((String) -> String)? = null
    private val lock = Mutex()

    internal fun create(): StudyEngine = object : StudyEngine {
        override fun displayWinProbability(score: Score) = KuroganeWinProb.forMover(score)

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
            KuroganeStudyOutput.candidates(output, legal)
        }

        override fun quit() = Unit
    }
}
