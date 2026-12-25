package dev.miyado.shogisupplement.engine

import dev.miyado.shogisupplement.blunder.Score
import dev.miyado.shogisupplement.board.ShogiBoard
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

class KuroganeStudyEngineTest {
    private val sfen = ShogiBoard().toSfen()

    private fun row(depth: Int, score: String, move: String = "7g7f") = "info depth $depth score $score nodes 1 pv $move"

    /** 探索ごとに台本を1つ使う。台本を出し終えても打ち切られなければ [endless] の間は戻らない。 */
    private class Script(private val searches: List<List<String>>, private val endless: Int = -1) {
        val nodes = mutableListOf<Long>()
        val positions = mutableListOf<String>()
        val reading = CountDownLatch(1)
        val closed = CountDownLatch(1)
        val searching = AtomicBoolean()
        val closedWhileSearching = AtomicBoolean()

        fun session() = KuroganeStudyEngine.Session(
            search = { position, limit, _, onLine ->
                searching.set(true)
                val index = nodes.size
                nodes += limit
                positions += position
                var last = ""
                for (line in searches[index]) {
                    last = line.substringAfter(" pv ")
                    if (!onLine(line)) break
                }
                if (index == endless) {
                    reading.countDown()
                    while (onLine("info string reading")) Thread.sleep(1)
                }
                onLine("bestmove $last")
                searching.set(false)
            },
            stop = {},
            close = { closedWhileSearching.set(searching.get()); closed.countDown() },
        )
    }

    private fun read(script: Script, moves: List<String> = emptyList()) = runBlocking {
        withTimeout(10_000) { KuroganeStudyEngine(Dispatchers.IO, script::session).analyze(sfen, moves, 1).toList() }
    }

    @Test
    fun stopsReadingOnceTheMateIsProven() {
        val script = Script(listOf(listOf(row(8, "mate 3 mateverified"))))
        assertEquals(Score.Mate(3), read(script).single().candidates.single().score)
        assertEquals(1, script.nodes.size)
    }

    @Test
    fun mateFoundWhileReadingIsVerifiedByAFinishedSearch() {
        val script = Script(listOf(
            listOf(row(8, "cp 900")),
            listOf(row(9, "cp 950"), row(10, "mate 7"), row(11, "mate 7")),
            listOf(row(9, "mate 7 mateverified")),
        ))
        val last = read(script).last()
        assertTrue(last.isProvenMate)
        assertEquals(3, script.nodes.size)
        assertEquals(script.nodes[0], script.nodes[2])
        assertTrue(script.nodes[1] > script.nodes[0])
    }

    @Test
    fun unprovenMateDoesNotStopTheReading() {
        val script = Script(listOf(
            listOf(row(8, "cp 900")),
            listOf(row(10, "mate 7")),
            listOf(row(9, "mate 7")),
            listOf(row(12, "mate 9")),
        ))
        assertEquals(12, read(script).last().depth)
        assertEquals(4, script.nodes.size)
    }

    @Test
    fun leavingThePositionEndsTheSearchBeforeTheNextOneStarts() = runBlocking {
        val next = listOf(row(8, "cp 30", "3c3d"))
        val script = Script(listOf(listOf(row(8, "cp 10")), listOf(row(9, "cp 20")), next, next), endless = 1)
        val engine = KuroganeStudyEngine(Dispatchers.IO, script::session)
        val job = launch(Dispatchers.Default) { engine.analyze(sfen, emptyList(), 1).collect {} }
        assertTrue(script.reading.await(10, TimeUnit.SECONDS))
        withTimeout(10_000) {
            job.cancel()
            job.join()
            assertFalse(script.searching.get())
            assertEquals("3c3d", engine.analyze(sfen, listOf("7g7f"), 1).first().candidates.single().pv.single())
        }
        assertEquals("position sfen $sfen moves 7g7f", script.positions.last())
    }

    @Test
    fun quittingWhileReadingReleasesTheEngineAfterTheSearchReturns() = runBlocking {
        val script = Script(listOf(listOf(row(8, "cp 10")), listOf(row(9, "cp 20"))), endless = 1)
        val engine = KuroganeStudyEngine(Dispatchers.IO, script::session)
        val job = launch(Dispatchers.Default) { runCatching { engine.analyze(sfen, emptyList(), 1).collect {} } }
        assertTrue(script.reading.await(10, TimeUnit.SECONDS))
        engine.quit()
        assertTrue(script.closed.await(10, TimeUnit.SECONDS))
        assertFalse(script.closedWhileSearching.get())
        job.join()
        assertFails { engine.analyze(sfen, emptyList(), 1).toList() }
        Unit
    }

    @Test
    fun finishedGameHasNoCandidatesAndNeedsNoSearch() {
        val mated = "4k4/4G4/4P4/9/9/9/9/9/4K4 w 2r2b3g4s4n4l17p 1"
        val script = Script(emptyList())
        val snapshots = runBlocking { KuroganeStudyEngine(Dispatchers.IO, script::session).analyze(mated, emptyList(), 1).toList() }
        assertEquals(listOf(StudySnapshot(0, emptyList())), snapshots)
    }
}
