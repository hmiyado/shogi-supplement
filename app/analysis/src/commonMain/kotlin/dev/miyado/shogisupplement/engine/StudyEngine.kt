package dev.miyado.shogisupplement.engine

import dev.miyado.shogisupplement.blunder.Score
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

// Why not Engineをsuspend化: 解析まるごと・ドリル・読み筋延長が同期契約に依存している。
// 検討だけが必要とする操作を別の契約として切り出す。
interface StudyEngine {
    /** 手番側の表示勝率。nullなら既存の評価表示を維持する。 */
    fun displayWinProbability(score: Score): Double? = null

    suspend fun analyzeSfen(
        sfen: String,
        additionalMoves: List<String> = emptyList(),
        nodes: Int = Engine.DEFAULT_NODES,
        multiPv: Int = Engine.MULTI_PV,
    ): List<PvInfo>

    fun quit()
}

// Why not どこからでも呼べる形: 同期のanalyzeSfenを待つため、ブロックしてよい
// dispatcherが要る。ブラウザのメインスレッドは同期待ちできない。
class BlockingStudyEngine(
    private val engine: Engine,
    private val dispatcher: CoroutineDispatcher,
) : StudyEngine {
    override suspend fun analyzeSfen(
        sfen: String,
        additionalMoves: List<String>,
        nodes: Int,
        multiPv: Int,
    ): List<PvInfo> = withContext(dispatcher) { engine.analyzeSfen(sfen, additionalMoves, nodes, multiPv) }

    override fun quit() = engine.quit()
}
