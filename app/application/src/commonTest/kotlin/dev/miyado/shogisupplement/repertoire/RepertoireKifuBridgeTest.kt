package dev.miyado.shogisupplement.repertoire

import dev.miyado.shogisupplement.board.ShogiBoard
import dev.miyado.shogisupplement.board.ShogiMove
import dev.miyado.shogisupplement.db.GameRecord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RepertoireKifuBridgeTest {

    private fun sfenAfter(moves: List<String>): String {
        val board = ShogiBoard()
        moves.forEach { board.push(ShogiMove.fromUsi(it)) }
        return board.toSfen()
    }

    private fun entry(id: String, doc: RepertoireDocument): RepertoireEntry =
        RepertoireEntry(id, "line", RepertoireCodec.encode(doc), 1L, null, false)

    private fun labelEntry(id: String, sfen: String, scope: PositionLabelScope, label: String): RepertoireEntry {
        val key = positionLabelKey(sfen, scope)
        return RepertoireEntry(id, "labels", RepertoireCodec.encode(PositionLabels(key, listOf(label))), 1L, null, false)
    }

    private fun game(
        id: Long,
        moves: List<String>,
        userSide: String? = "sente",
        winner: String? = "sente",
        analyzedAt: Long = id * 1000L,
    ): GameRecord = GameRecord(
        id = id,
        fileName = "g$id.kif",
        contentHash = "h$id",
        moveCount = moves.size.toLong(),
        senteName = "sente",
        goteName = "gote",
        analyzedAt = analyzedAt,
        rating = 1700L,
        coefVersion = "v1",
        movesUsi = moves,
        userSide = userSide,
        gameWinner = winner,
    )

    @Test
    fun buildCandidates_prioritizesLabelMatch_andReportsDeepestReachedPly() {
        // 定跡A: 7g7f -> 3c3d -> 2g2f -> 8c8d（4手目にラベル「基本形」）
        val repAMoves = listOf("7g7f", "3c3d", "2g2f", "8c8d")
        val docA = createRepertoireFromGame("定跡A", repAMoves, 4)
        // 定跡B: 7g7f -> 8c8d（ラベルなし）
        val docB = createRepertoireFromGame("定跡B", listOf("7g7f", "8c8d"), 2)

        val entries = listOf(
            entry("a", docA),
            entry("b", docB),
            labelEntry("l1", sfenAfter(repAMoves), PositionLabelScope.ALL, "基本形"),
        )

        // 棋譜は手順前後（2g2f -> 8c8d -> 7g7f -> 3c3d）で同じ4手目局面に到達し、5手目で 2f2e と進む
        val gameMoves = listOf("2g2f", "8c8d", "7g7f", "3c3d", "2f2e", "8d8e")
        val candidates = buildRepertoireMergeCandidates(gameMoves, entries)

        assertEquals(listOf("定跡A", "定跡B"), candidates.map { it.document.name })
        assertEquals(listOf("基本形"), candidates[0].matchingLabels)
        assertEquals(4, candidates[0].deepestReachedPly)
        assertEquals(0, candidates[1].deepestReachedPly)

        val merged = candidates[0].document.addGameMoves(gameMoves, 4, 6, null)
        assertEquals(listOf("2f2e"), merged.movesAt(sfenAfter(gameMoves.take(4))))
        assertEquals(listOf("8d8e"), merged.movesAt(sfenAfter(gameMoves.take(5))))
    }

    @Test
    fun addGameMoves_appendsOnlyNewBranchesAndIsIdempotent() {
        val base = createRepertoireFromGame("居飛車", listOf("7g7f", "3c3d", "2g2f"), 3)
        val gameMoves = listOf("7g7f", "3c3d", "6g6f", "8c8d")

        val mergedOnce = base.addGameMoves(gameMoves, 2, 4, null)

        assertEquals(listOf("2g2f", "6g6f"), mergedOnce.movesAt(sfenAfter(listOf("7g7f", "3c3d"))))
        assertEquals(listOf("8c8d"), mergedOnce.movesAt(sfenAfter(listOf("7g7f", "3c3d", "6g6f"))))
        assertEquals(mergedOnce, mergedOnce.addGameMoves(gameMoves, 2, 4, null))
    }

    @Test
    fun addGameMoves_endNotPastStart_leavesDocumentUnchanged() {
        val base = createRepertoireFromGame("定跡", listOf("7g7f", "3c3d", "2g2f"), 3)
        val gameMoves = listOf("7g7f", "3c3d", "6g6f")
        assertEquals(base, base.addGameMoves(gameMoves, 2, 2, null))
        assertEquals(0, base.planGameAddition(gameMoves, 2, 2).newMoveCount)
    }

    @Test
    fun lookupGamesForPosition_handlesTransposition_andAggregatesStats() {
        val targetSfen = sfenAfter(listOf("7g7f", "3c3d", "2g2f", "8c8d"))
        val g1 = game(1, listOf("7g7f", "3c3d", "2g2f", "8c8d", "2f2e"), userSide = "sente", winner = "sente", analyzedAt = 100L)
        // 手順前後で同じ局面に到達（4手目）し、次は 6g6f、負け
        val g2 = game(2, listOf("2g2f", "8c8d", "7g7f", "3c3d", "6g6f"), userSide = "sente", winner = "gote", analyzedAt = 300L)
        // 別の手順で到達しない対局
        val g3 = game(3, listOf("5g5f", "3c3d"), userSide = "sente", winner = "sente", analyzedAt = 200L)
        // 同じ 2f2e を指して勝ち
        val g4 = game(4, listOf("7g7f", "3c3d", "2g2f", "8c8d", "2f2e"), userSide = "sente", winner = "sente", analyzedAt = 400L)

        val result = lookupGamesForPosition(targetSfen, listOf(g1, g2, g3, g4))

        assertEquals(3, result.totalGames)
        assertEquals(2, result.wins)
        assertEquals(1, result.losses)
        assertEquals(0, result.unknowns)
        // 新しい順（analyzedAt 降順）
        assertEquals(listOf(4L, 2L, 1L), result.matchedGames.map { it.game.id })
        assertEquals(listOf(4, 4, 4), result.matchedGames.map { it.reachedPly })
        // 次の一手集計（件数降順）
        assertEquals(2, result.nextMoveStats.size)
        assertEquals("2f2e", result.nextMoveStats[0].moveUsi)
        assertEquals(2, result.nextMoveStats[0].count)
        assertEquals(2, result.nextMoveStats[0].wins)
        assertEquals("6g6f", result.nextMoveStats[1].moveUsi)
        assertEquals(1, result.nextMoveStats[1].count)
        assertEquals(1, result.nextMoveStats[1].losses)
        assertFalse(result.matchedGames.any { it.game.id == 3L })
    }

    @Test
    fun normalizeRepertoireSfen_handlesStartposAndSfenPrefix() {
        val canonical = exactPositionKey(ShogiBoard().toSfen())
        assertEquals(canonical, exactPositionKey("startpos"))
        assertEquals(canonical, exactPositionKey("sfen ${ShogiBoard().toSfen()}"))
    }

    @Test
    fun planGameAddition_fullyRegisteredRange_needsNoNewMoves() {
        val moves = listOf("7g7f", "3c3d", "2g2f", "8c8d")
        val doc = createRepertoireFromGame("定跡", moves, 4)
        assertEquals(RepertoireAddPlan(addsNewStart = false, newStartNumber = null, firstNewPly = null, newMoveCount = 0),
            doc.planGameAddition(moves, 0, 4))
    }

    @Test
    fun planGameAddition_partiallyRegisteredRange_reportsFirstMissingPlyAndCount() {
        val moves = listOf("7g7f", "3c3d", "2g2f", "8c8d")
        val doc = createRepertoireFromGame("定跡", moves, 2)
        assertEquals(RepertoireAddPlan(addsNewStart = false, newStartNumber = null, firstNewPly = 2, newMoveCount = 2),
            doc.planGameAddition(moves, 0, 4))
        val added = doc.addGameMoves(moves, 0, 4, null)
        assertEquals(RepertoireAddPlan(addsNewStart = false, newStartNumber = null, firstNewPly = null, newMoveCount = 0),
            added.planGameAddition(moves, 0, 4))
    }

    @Test
    fun planGameAddition_unreachableStart_addsNewStartWithNextNumber() {
        val moves = listOf("5g5f", "3c3d", "2g2f", "8c8d")
        val doc = createRepertoireFromGame("定跡", listOf("7g7f", "3c3d"), 2)
        val plan = doc.planGameAddition(moves, 2, 4)
        assertEquals(RepertoireAddPlan(addsNewStart = true, newStartNumber = 2, firstNewPly = 2, newMoveCount = 2), plan)

        val added = doc.addGameMoves(moves, 2, 4, "gote")
        assertEquals(2, added.starts.size)
        assertEquals(RepertoireStart(sfenAfter(listOf("5g5f", "3c3d")), "gote"), added.starts[1])
        assertEquals(listOf("2g2f"), added.movesAt(added.starts[1].sfen))
        assertEquals(listOf("8c8d"), added.movesAt(sfenAfter(listOf("5g5f", "3c3d", "2g2f"))))
        assertEquals(RepertoireAddPlan(addsNewStart = false, newStartNumber = null, firstNewPly = null, newMoveCount = 0),
            added.planGameAddition(moves, 2, 4))
    }

    @Test
    fun addGameMoves_unreachableStartBecomesNewStart_andLaterGameMergesIntoIt() {
        val midSfen = sfenAfter(listOf("5g5f", "3c3d"))
        val doc = RepertoireDocument("左玉", listOf(RepertoireStart(midSfen))).withMove(midSfen, "5f5e")

        // 相手の形が違う実戦（7g7f -> 8c8d -> 2g2f -> 8d8e）を、2手目〜4手目の新しい開始局面として追加
        val game1 = listOf("7g7f", "8c8d", "2g2f", "8d8e")
        val updated = doc.addGameMoves(game1, 2, 4, null)
        assertEquals(2, updated.starts.size)
        assertEquals(sfenAfter(listOf("7g7f", "8c8d")), updated.starts[1].sfen)
        assertEquals(listOf("2g2f"), updated.movesAt(updated.starts[1].sfen))

        // さらに次の実戦は新しい開始局面の途中局面を通過して 2f2e へ進む → 既存の開始局面へ合流し、4手目で到達
        val game2 = listOf("7g7f", "8c8d", "2g2f", "8d8e", "2f2e")
        val candidates = buildRepertoireMergeCandidates(game2, listOf(entry("e1", updated)))
        assertEquals(4, candidates.single().deepestReachedPly)
        val merged = updated.addGameMoves(game2, 4, 5, null)
        assertEquals(listOf("2f2e"), merged.movesAt(sfenAfter(game2.take(4))))
    }

    @Test
    fun buildCandidates_reportsFirstReachedPlyForMidgameStart() {
        val midgame = sfenAfter(listOf("7g7f", "3c3d"))
        val doc = RepertoireDocument("途中から", listOf(RepertoireStart(midgame))).withLine(midgame, listOf("2g2f"))
        val gameMoves = listOf("7g7f", "3c3d", "2g2f", "8c8d")

        val candidate = buildRepertoireMergeCandidates(gameMoves, listOf(entry("m", doc))).single()

        assertEquals(2, candidate.firstReachedPly)
        val plan = doc.planGameAddition(gameMoves, candidate.firstReachedPly!!, 4)
        assertEquals(false, plan.addsNewStart)
        assertEquals(3, plan.firstNewPly)
        assertEquals(1, plan.newMoveCount)
    }
}
