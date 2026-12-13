package dev.miyado.shogisupplement.repertoire

import dev.miyado.shogisupplement.board.ShogiBoard
import dev.miyado.shogisupplement.board.ShogiMove
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RepertoireGraphTest {

    private val hirate = ShogiBoard().toSfen()

    private fun sfenAfter(moves: List<String>): String {
        val board = ShogiBoard()
        moves.forEach { board.push(ShogiMove.fromUsi(it)) }
        return board.toSfen()
    }

    @Test
    fun sharedPositionReachedFromTwoStartsSharesNextMoves() {
        val afterPawn = sfenAfter(listOf("7g7f"))
        val shared = sfenAfter(listOf("7g7f", "3c3d"))
        val doc = RepertoireDocument("s", listOf(RepertoireStart(hirate), RepertoireStart(afterPawn)))
            .withLine(hirate, listOf("7g7f", "3c3d", "2g2f"))
            .withLine(afterPawn, listOf("3c3d", "6g6f"))

        assertEquals(listOf("2g2f", "6g6f"), doc.movesAt(shared))
        assertEquals(listOf("2g2f", "6g6f"), doc.expandTree(1).single().children.map { it.move })
    }

    @Test
    fun removingMoveAtSharedPositionDisappearsFromEveryStart() {
        val afterPawn = sfenAfter(listOf("7g7f"))
        val shared = sfenAfter(listOf("7g7f", "3c3d"))
        val doc = RepertoireDocument("s", listOf(RepertoireStart(hirate), RepertoireStart(afterPawn)))
            .withLine(hirate, listOf("7g7f", "3c3d", "2g2f"))
            .withLine(afterPawn, listOf("3c3d", "6g6f"))

        val before = doc.expandTree(0)
        assertEquals(listOf("7g7f"), before.map { it.move })
        val after = listOf(RepertoireLine("7g7f", listOf(RepertoireLine("3c3d", listOf(RepertoireLine("2g2f"))))))
        val edited = doc.applyTreeEdit(0, before, after)

        assertEquals(listOf("2g2f"), edited.movesAt(shared))
        assertEquals(listOf("2g2f"), edited.expandTree(1).single().children.map { it.move })
    }

    @Test
    fun withoutStartKeepsEdgesStillReachableFromRemainingStarts() {
        val afterPawn = sfenAfter(listOf("7g7f"))
        val afterFirst = sfenAfter(listOf("2g2f"))
        val shared = sfenAfter(listOf("7g7f", "3c3d"))
        val doc = RepertoireDocument("s", listOf(RepertoireStart(hirate), RepertoireStart(afterPawn)))
            .withLine(hirate, listOf("7g7f", "3c3d", "2g2f"))
            .withLine(hirate, listOf("2g2f", "8c8d"))

        val reduced = doc.withoutStart(0)

        assertEquals(listOf(RepertoireStart(afterPawn)), reduced.starts)
        assertEquals(emptyList(), reduced.movesAt(hirate))
        assertEquals(emptyList(), reduced.movesAt(afterFirst))
        assertEquals(listOf("3c3d"), reduced.movesAt(afterPawn))
        assertEquals(listOf("2g2f"), reduced.movesAt(shared))
    }

    @Test
    fun cycleAddedByLineSurvivesCodecAndTerminatesTraversal() {
        val cycle = listOf("5i4h", "5a4b", "4h5i", "4b5a")
        val doc = RepertoireDocument("loop", listOf(RepertoireStart(hirate))).withLine(hirate, cycle)

        val restored = RepertoireCodec.document(RepertoireCodec.encode(doc))

        assertEquals(doc, restored)
        assertEquals(4, restored.reachablePositions().size)
        val leaf = restored.expandTree(0).single().children.single().children.single()
        assertEquals("4h5i", leaf.move)
        assertTrue(leaf.children.isEmpty())
    }

    @Test
    fun applyTreeEditAddingMoveCreatesEdge() {
        val doc = RepertoireDocument("e", listOf(RepertoireStart(hirate))).withMove(hirate, "7g7f")
        val before = doc.expandTree(0)
        val after = before + RepertoireLine("2g2f")

        val edited = doc.applyTreeEdit(0, before, after)

        assertEquals(listOf("7g7f", "2g2f"), edited.movesAt(hirate))
    }

    @Test
    fun resolvePathKeepsMovesThatExistInTree() {
        val tree = RepertoireDocument("s", listOf(RepertoireStart(hirate))).withLine(hirate, listOf("7g7f", "3c3d")).expandTree(0)

        assertEquals(listOf("7g7f", "3c3d"), tree.resolvePath(hirate, listOf("7g7f", "3c3d")))
    }

    @Test
    fun resolvePathReturnsShallowestSamePositionWhenCycleWasCut() {
        val cycle = listOf("5i4h", "5a4b", "4h5i", "4b5a")
        val tree = RepertoireDocument("s", listOf(RepertoireStart(hirate))).withLine(hirate, cycle).expandTree(0)

        assertEquals(emptyList(), tree.resolvePath(hirate, cycle))
    }

    @Test
    fun resolvePathFallsBackToLongestPrefix() {
        val tree = RepertoireDocument("s", listOf(RepertoireStart(hirate))).withLine(hirate, listOf("7g7f")).expandTree(0)

        assertEquals(listOf("7g7f"), tree.resolvePath(hirate, listOf("7g7f", "3c3d")))
    }
}
