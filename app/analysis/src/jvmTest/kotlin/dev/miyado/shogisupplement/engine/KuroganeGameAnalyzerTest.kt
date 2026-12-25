package dev.miyado.shogisupplement.engine

import dev.miyado.shogisupplement.blunder.BlunderJudge
import dev.miyado.shogisupplement.blunder.BlunderType
import dev.miyado.shogisupplement.blunder.Score
import kotlinx.coroutines.runBlocking
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue

class KuroganeGameAnalyzerTest {
    @Test
    fun onlyOrdinarySwingsUseTheNewThresholds() {
        fun judge(before: Int, after: Int) =
            BlunderJudge.judge(Score.Cp(before), Score.Cp(after), version = AnalysisVersion.KUROGANE_V2).type
        assertEquals(null, judge(0, 374))
        assertEquals(BlunderType.EVAL_SWING, judge(0, 375))
        assertEquals(BlunderType.EVAL_SWING, judge(950, 1))
        assertEquals(null, judge(951, 1))
        assertEquals(BlunderType.EVAL_SWING, judge(-950, 1325))
        assertEquals(null, judge(-951, 1326))
        assertEquals(null, judge(500, 0))
        assertEquals(null, BlunderJudge.judge(Score.Cp(0), Score.Cp(375)).type)
        val version = AnalysisVersion.KUROGANE_V2
        assertEquals(null, BlunderJudge.judge(Score.Cp(0), Score.Cp(600), "7g7f", "7g7f", version).type)
        assertEquals(BlunderType.MATE_MISS, BlunderJudge.judge(Score.Mate(3), Score.Cp(0), version = version).type)
        assertEquals(BlunderType.SUDDEN_DEATH, BlunderJudge.judge(Score.Cp(0), Score.Mate(5), version = version).type)
    }

    @Test
    fun rejectsInconsistentSearchAndReleasesSession() {
        for (output in listOf("", "info depth 1 score cp 0 nodes 1 pv 7g7f\nbestmove 2g2f",
            "info depth 1 score cp 0 nodes 1 pv 3c3d\nbestmove 3c3d")) {
            var closed = false
            val analyzer = KuroganeGameAnalyzer { KuroganeGameAnalyzer.Session({ _, _ -> output }, { closed = true }) }
            assertFails { runBlocking { analyzer.analyzeGame(emptyList()) } }
            assertTrue(closed)
        }
    }

    @Test
    fun mateRequiresVerificationMarker() = runBlocking {
        val analyzer = KuroganeGameAnalyzer {
            KuroganeGameAnalyzer.Session({ _, _ ->
                "info depth 5 multipv 1 score mate 3 mateverified nodes 33 pv 7g7f\n" +
                    "info depth 5 multipv 2 score mate 7 nodes 33 pv 2g2f\nbestmove 7g7f"
            }, {})
        }
        assertEquals(listOf(Score.Mate(3), Score.Mate(7, false)),
            analyzer.analyzeGame(emptyList()).positions.single().map { it.score })
    }

    @Test
    fun blocksRunFromTheOpeningAndSearchBackwardsWithSharedHistory() = runBlocking {
        val opened = AtomicInteger()
        val closed = AtomicInteger()
        val bothOpen = CountDownLatch(2)
        val inCallback = AtomicInteger()
        val searches = Collections.synchronizedList(mutableListOf<Triple<Int, Int, Boolean>>())
        val revealed = mutableListOf<Int>()
        val progress = mutableListOf<Int>()
        val analyzer = KuroganeGameAnalyzer(workers = 2) {
            val session = opened.incrementAndGet()
            KuroganeGameAnalyzer.Session({ position, reset ->
                bothOpen.countDown()
                assertTrue(bothOpen.await(10, TimeUnit.SECONDS))
                val ply = plyOf(position)
                searches += Triple(session, ply, reset)
                "info depth 1 score cp $ply nodes 1 pv ${SHUFFLE[ply % 4]}\nbestmove ${SHUFFLE[ply % 4]}"
            }, { closed.incrementAndGet() })
        }
        val result = analyzer.analyzeGame(List(18) { SHUFFLE[it % 4] }, onPositionResult = { ply, _ ->
            assertEquals(1, inCallback.incrementAndGet())
            Thread.sleep(2)
            revealed += ply
            inCallback.decrementAndGet()
        }, onProgress = { done, _ -> progress += done })
        assertEquals((0..18).map { Score.Cp(it) }, result.positions.map { it.single().score })
        assertEquals((0..18).toList(), revealed.sorted())
        assertEquals((1..19).toList(), progress)
        val blocks = searches.groupBy { it.second / 8 }
        assertEquals(listOf((7 downTo 0).toList(), (15 downTo 8).toList(), (18 downTo 16).toList()),
            (0..2).map { block -> blocks.getValue(block).map { it.second } })
        assertTrue(blocks.values.all { block -> block.map { it.first }.distinct().size == 1 })
        assertEquals(setOf(7, 15, 18), searches.filter { it.third }.map { it.second }.toSet())
        assertEquals(listOf(2, 2), listOf(opened.get(), closed.get()))
    }

    @Test
    fun oneFailedWorkerReleasesEverySession() {
        val opened = AtomicInteger()
        val closed = AtomicInteger()
        val analyzer = KuroganeGameAnalyzer(workers = 2) {
            opened.incrementAndGet()
            KuroganeGameAnalyzer.Session({ position, _ ->
                if (position == "position startpos") "" else
                    "info depth 1 score cp 0 nodes 1 pv 3c3d\nbestmove 3c3d"
            }, { closed.incrementAndGet() })
        }
        assertFails { runBlocking { analyzer.analyzeGame(listOf("7g7f")) } }
        assertEquals(opened.get(), closed.get())
    }

    private fun plyOf(position: String) = position.substringAfter(" moves ", "").split(' ').count { it.isNotEmpty() }

    private companion object {
        val SHUFFLE = listOf("2h3h", "8b7b", "3h2h", "7b8b")
    }
}
