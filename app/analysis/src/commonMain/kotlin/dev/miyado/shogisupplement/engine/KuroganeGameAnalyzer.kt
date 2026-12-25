package dev.miyado.shogisupplement.engine

import dev.miyado.shogisupplement.blunder.Score
import dev.miyado.shogisupplement.board.ShogiBoard
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 棋譜を短い区間に切り、[workers]個のエンジンで初手側の区間から順に解析する。
 * 区間の中は終局側から探索し、先の局面の探索結果を手前の局面へ引き継ぐ。
 * 区間ごとに探索履歴を初期化するため、結果は並列数に依存しない。
 *
 * Why not 1局を通して終局側から探索: 初手の結果が最後に届き、途中経過を初手から示せない。
 */
class KuroganeGameAnalyzer(private val workers: Int = 2, private val open: () -> Session) : GameAnalyzer {
    /** @param search 局面と、探索履歴を先に初期化するかを受け取り、エンジンの出力を返す。 */
    class Session(val search: (position: String, reset: Boolean) -> String, val close: () -> Unit)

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
            val replay = ShogiBoard()
            val line = moves.map { usi ->
                replay.legalMoves().first { it.toUsiString() == usi }.also(replay::push)
            }
            val positions = arrayOfNulls<List<PvInfo>>(moves.size + 1)
            val blocks = positions.indices.chunked(BLOCK_SIZE)
            val queue = Mutex()
            val results = Mutex()
            var next = 0
            var done = 0
            coroutineScope {
                repeat(minOf(workers, blocks.size)) {
                    launch(analysisIoDispatcher) {
                        val session = open()
                        try {
                            val board = ShogiBoard()
                            var pushed = 0
                            while (true) {
                                val block = blocks.getOrNull(queue.withLock { next++ }) ?: break
                                var reset = true
                                for (ply in block.asReversed()) {
                                    while (pushed < ply) board.push(line[pushed++])
                                    while (pushed > ply) {
                                        board.pop()
                                        pushed--
                                    }
                                    val rows = if (board.legalMoves().isEmpty()) {
                                        listOf(PvInfo(1, Score.Mate(0), emptyList(), 0L))
                                    } else {
                                        parse(session.search(position(moves, ply), reset), board).also { reset = false }
                                    }
                                    // 受け取り側は画面状態を読んで書き戻すため、通知を重ねない。
                                    results.withLock {
                                        ensureActive()
                                        positions[ply] = rows
                                        onPositionResult?.invoke(ply, rows)
                                        onProgress?.invoke(++done, positions.size)
                                    }
                                }
                            }
                        } finally {
                            session.close()
                        }
                    }
                }
            }
            GameAnalysisResult(positions.map { checkNotNull(it) }, metadata)
        }
    }

    private fun position(moves: List<String>, ply: Int) =
        if (ply == 0) "position startpos" else moves.subList(0, ply).joinToString(" ", "position startpos moves ")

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

    companion object {
        private const val BLOCK_SIZE = 8
        private val lock = Mutex()

        /** この実装が結果に付ける来歴。 */
        val metadata = AnalysisEngineMeta(
            engineRev = "8dfc88ba722fb81bdb8b2c86459f746a50c17884",
            evalSha256 = "7f9545dbf73b87acf312146daabf59c4f17d0845c87d587fa19caed51707dddb",
            nodes = 200_000, threads = 1, multiPv = 2, usiHash = 128, fvScale = 24,
            conditionName = "kurogane-micro-24", engineId = "kurogane", analysisVersion = 2,
        )
    }
}
