package dev.miyado.shogisupplement.engine

import dev.miyado.shogisupplement.blunder.KuroganeWinProb
import dev.miyado.shogisupplement.blunder.Score
import dev.miyado.shogisupplement.board.ShogiBoard
import dev.miyado.shogisupplement.board.ShogiMove
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Kurogane で局面を読み続ける検討用エンジン。
 * [dispatcher] のスレッドを読んでいる間ずっと占有するため、待ってよいものを渡す。
 */
class KuroganeStudyEngine(
    private val dispatcher: CoroutineDispatcher,
    private val open: () -> Session,
) : LiveStudyEngine {
    /**
     * @param search 探索が終わるまで戻らない。出力を1行ずつ渡し、falseが返ったら打ち切る。
     * @param stop 別スレッドから呼べる打ち切り。探索していなければ何もしない。
     */
    class Session(
        val search: (position: String, nodes: Long, multiPv: Int, onLine: (String) -> Boolean) -> Unit,
        val stop: () -> Unit,
        val close: () -> Unit,
    )

    private val lock = Mutex()

    @Volatile
    private var session: Session? = null

    @Volatile
    private var quitted = false

    override fun analyze(sfen: String, moves: List<String>, multiPv: Int): Flow<StudySnapshot> = callbackFlow {
        launch(dispatcher) {
            lock.withLock {
                check(!quitted)
                val board = ShogiBoard.fromSfen(sfen)
                moves.forEach { board.push(ShogiMove.fromUsi(it)) }
                val legal = board.legalMoves().map { it.toUsiString() }.toSet()
                if (legal.isEmpty()) {
                    trySend(StudySnapshot(0, emptyList()))
                    return@withLock
                }
                val position = "position sfen $sfen" + if (moves.isEmpty()) "" else moves.joinToString(" ", " moves ")
                val active = session ?: open().also { session = it }

                /** @return [onSnapshot] がfalseを返して打ち切ったときはnull。 */
                fun read(nodes: Long, onSnapshot: (StudySnapshot) -> Boolean): StudySnapshot? {
                    ensureActive()
                    val output = KuroganeStudyOutput(legal, multiPv)
                    var cut = false
                    active.search(position, nodes, multiPv) { line ->
                        val snapshot = output.accept(line)
                        if (!cut && snapshot != null && !onSnapshot(snapshot)) cut = true
                        isActive && !quitted && !cut
                    }
                    ensureActive()
                    check(!quitted)
                    return if (cut) null else output.finish()
                }

                // 浅い読みは最善手が激しく入れ替わるため、棋譜の解析と同じ量を読むまでは届けない。
                val first = checkNotNull(read(SETTLED_NODES) { true })
                trySend(first)
                if (first.isProvenMate) return@withLock
                // Why not 1回の探索で読み続ける: 詰みの検証は探索を読み終えたときにしか走らない。
                val untilMate = read(UNLIMITED_NODES) { snapshot ->
                    (snapshot.candidates.first().score !is Score.Mate).also { if (it) trySend(snapshot) }
                }
                if (untilMate != null) {
                    trySend(untilMate)
                    return@withLock
                }
                val mate = checkNotNull(read(SETTLED_NODES) { true })
                trySend(mate)
                if (mate.isProvenMate) return@withLock
                read(UNLIMITED_NODES) { trySend(it); true }?.let { trySend(it) }
            }
            close()
        }
        awaitClose { session?.stop?.invoke() }
    }.conflate()

    override fun displayWinProbability(score: Score): Double? = KuroganeWinProb.forMover(score)

    /** 探索中に解放しないよう、打ち切って戻るのを待ってから閉じる。 */
    override fun quit() {
        quitted = true
        session?.stop?.invoke()
        CoroutineScope(dispatcher).launch {
            lock.withLock {
                session?.close?.invoke()
                session = null
            }
        }
    }

    private companion object {
        const val SETTLED_NODES = 200_000L
        const val UNLIMITED_NODES = 1_000_000_000_000L
    }
}
