package dev.miyado.shogisupplement.repertoire

import dev.miyado.shogisupplement.board.ShogiBoard
import dev.miyado.shogisupplement.board.ShogiMove
import dev.miyado.shogisupplement.db.GameRecord
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class GamePositionIndexTest {

    private fun game(
        id: Long,
        moves: List<String>,
        winner: String,
        analyzedAt: Long,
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
        userSide = "sente",
        gameWinner = winner,
    )

    @Test
    fun `同一局面に複数回到達した対局は初出の手数で一度だけ集計される`() {
        val target = ShogiBoard().apply {
            listOf("7g7f", "3c3d", "2g2f", "8c8d").forEach { push(ShogiMove.fromUsi(it)) }
        }.toSfen()
        val games = listOf(
            game(1, listOf("7g7f", "3c3d", "2g2f", "8c8d", "2f2e"), winner = "sente", analyzedAt = 100L),
            game(2, listOf("2g2f", "8c8d", "7g7f", "3c3d", "6g6f"), winner = "gote", analyzedAt = 300L),
            game(
                3,
                listOf("7g7f", "3c3d", "2g2f", "8c8d", "5i4h", "5a4b", "4h5i", "4b5a"),
                winner = "sente",
                analyzedAt = 200L,
            ),
        )

        val result = GamePositionIndex.build(games).lookup(target)

        assertEquals(3, result.totalGames)
        assertEquals(2, result.wins)
        assertEquals(1, result.losses)
        assertEquals(0, result.unknowns)
        assertEquals(listOf(2L, 3L, 1L), result.matchedGames.map { it.game.id })
        val reachedTwice = result.matchedGames.single { it.game.id == 3L }
        assertEquals(4, reachedTwice.reachedPly)
        assertEquals("5i4h", reachedTwice.nextMoveUsi)
        assertEquals(listOf("2f2e", "5i4h", "6g6f"), result.nextMoveStats.map { it.moveUsi }.sorted())
        assertEquals(1, result.nextMoveStats.single { it.moveUsi == "2f2e" }.count)
    }

    private val hirate = ShogiBoard().toSfen()

    private fun sfenAfter(vararg moves: String): String =
        ShogiBoard().apply { moves.forEach { push(ShogiMove.fromUsi(it)) } }.toSfen()

    private fun labelEntry(sfen: String, scope: PositionLabelScope): RepertoireEntry {
        val key = positionLabelKey(sfen, scope)
        return RepertoireEntry(
            id = "labels-${scope.name}",
            kind = "labels",
            payload = RepertoireCodec.encode(PositionLabels(key, listOf("ラベル"))),
            revision = 1L,
            remoteVersion = null,
            dirty = false,
        )
    }

    @Test
    fun `ラベル局面を通る対局だけがマスクで残り手順が違っても同一局面なら含まれる`() {
        val doc = RepertoireDocument("定跡", listOf(RepertoireStart(hirate)))
            .withLine(hirate, listOf("7g7f", "3c3d", "2g2f"))
        val labels = listOf(labelEntry(sfenAfter("7g7f", "3c3d"), PositionLabelScope.ALL))
        val games = listOf(
            game(1, listOf("7g7f", "3c3d", "2g2f"), winner = "sente", analyzedAt = 100L),
            game(2, listOf("2g2f", "8c8d", "2f2e", "8d8e"), winner = "gote", analyzedAt = 200L),
            game(
                3,
                listOf("5i4h", "5a4b", "4h5i", "4b5a", "7g7f", "3c3d"),
                winner = "sente",
                analyzedAt = 300L,
            ),
        )
        val index = GamePositionIndex.build(games)

        val mask = index.labelledGameMask(doc.labelFingerprints(labels))

        assertContentEquals(booleanArrayOf(true, false, true), mask)
        assertEquals(3, index.lookup(hirate).totalGames)
        val masked = index.lookup(hirate, mask)
        assertEquals(listOf(1L, 3L), masked.matchedGames.map { it.game.id }.sorted())
        assertEquals(2, masked.totalGames)
    }

    @Test
    fun `先手スコープのラベルは後手の駒が違う対局も先手の駒形が一致すれば含める`() {
        val doc = RepertoireDocument("定跡", listOf(RepertoireStart(hirate)))
            .withLine(hirate, listOf("7g7f"))
        val labels = listOf(labelEntry(sfenAfter("7g7f"), PositionLabelScope.BLACK))
        val games = listOf(
            game(1, listOf("7g7f", "8c8d", "2g2f"), winner = "sente", analyzedAt = 100L),
            game(2, listOf("2g2f", "8c8d"), winner = "gote", analyzedAt = 200L),
        )
        val index = GamePositionIndex.build(games)

        val masked = index.lookup(hirate, index.labelledGameMask(doc.labelFingerprints(labels)))

        assertEquals(listOf(1L), masked.matchedGames.map { it.game.id })
    }
}
