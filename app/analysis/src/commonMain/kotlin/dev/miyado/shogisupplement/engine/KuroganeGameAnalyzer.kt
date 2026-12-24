package dev.miyado.shogisupplement.engine

import dev.miyado.shogisupplement.blunder.Score
import dev.miyado.shogisupplement.board.ShogiBoard
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 1局ごとにエンジンを開き、局面ごとに探索履歴を初期化する。 */
class KuroganeGameAnalyzer(private val open: () -> Session) : GameAnalyzer {
    class Session(val search: (String) -> String, val close: () -> Unit)

    override val analysisVersion = AnalysisVersion.KUROGANE_V2

    override suspend fun analyzeGame(
        moves: List<String>,
        forceReanalysis: Boolean,
        requestId: String?,
        onPositionResult: ((Int, List<PvInfo>) -> Unit)?,
        onProgress: ((Int, Int) -> Unit)?,
    ): GameAnalysisResult = withContext(analysisIoDispatcher) {
        // 再開時は前の同期探索が戻ってハッシュ領域を解放するまで待つ。
        lock.withLock {
            val session = open()
            try {
                val board = ShogiBoard()
                val position = StringBuilder("position startpos")
                val positions = (0..moves.size).map { ply ->
                    ensureActive()
                    val legal = board.legalMoves()
                    val rows = if (legal.isEmpty()) {
                        require(ply == moves.size)
                        listOf(PvInfo(1, Score.Mate(0), emptyList(), 0L))
                    } else {
                        parse(session.search(position.toString()), board)
                    }
                    ensureActive()
                    if (ply < moves.size) {
                        board.push(legal.first { it.toUsiString() == moves[ply] })
                        if (ply == 0) position.append(" moves")
                        position.append(' ').append(moves[ply])
                    }
                    onPositionResult?.invoke(ply, rows)
                    onProgress?.invoke(ply + 1, moves.size + 1)
                    rows
                }
                GameAnalysisResult(positions, metadata)
            } finally {
                session.close()
            }
        }
    }

    private fun parse(output: String, board: ShogiBoard): List<PvInfo> {
        val lines = output.trimEnd().lines()
        val best = lines.last().split(' ')
        require(best.first() == "bestmove" && best.size >= 2)
        val latest = mutableMapOf<Int, PvInfo>()
        for (line in lines) {
            if (!line.startsWith("info depth ")) continue
            val words = line.split(' ')
            if ("upperbound" in words || "lowerbound" in words || "pv" !in words) continue
            fun value(key: String) = words[words.indexOf(key) + 1]
            val rank = if ("multipv" in words) value("multipv").toInt() else 1
            require(rank in 1..2)
            val score = when (value("score")) {
                "cp" -> Score.Cp(value("cp").toInt())
                "mate" -> Score.Mate(value("mate").toInt(), verified = "mateverified" in words)
                else -> error("Invalid Kurogane score")
            }
            latest[rank] = PvInfo(rank, score, words.drop(words.indexOf("pv") + 1), value("nodes").toLong())
        }
        val rows = (1..2).mapNotNull { latest[it] }.distinctBy { it.pv.first() }.map { row ->
            // 終局後に続く読み筋は保存しない。
            val pv = mutableListOf<String>()
            for (usi in row.pv) {
                val move = board.legalMoves().firstOrNull { it.toUsiString() == usi } ?: break
                board.push(move)
                pv.add(usi)
            }
            repeat(pv.size) { board.pop() }
            require(pv.isNotEmpty())
            row.copy(pv = pv)
        }
        require(rows.first().multipv == 1 && rows.first().pv.first() == best[1])
        return rows
    }

    private companion object {
        val lock = Mutex()
        val metadata = AnalysisEngineMeta(
            engineRev = "c5d8d769cb49bfff76ca82ec71de6a0c36be5c0c",
            evalSha256 = "7f9545dbf73b87acf312146daabf59c4f17d0845c87d587fa19caed51707dddb",
            nodes = 400_000, threads = 1, multiPv = 2, usiHash = 128, fvScale = 24,
            conditionName = "kurogane-micro-24", engineId = "kurogane", analysisVersion = 2,
        )
    }
}
