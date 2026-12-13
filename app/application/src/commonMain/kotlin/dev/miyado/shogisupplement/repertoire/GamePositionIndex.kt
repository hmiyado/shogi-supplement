package dev.miyado.shogisupplement.repertoire

import dev.miyado.shogisupplement.board.ShogiBoard
import dev.miyado.shogisupplement.board.ShogiMove
import dev.miyado.shogisupplement.db.GameRecord

/** 対局の全局面を局面指紋で事前索引化し、指定局面を通過した対局を二分探索で引く。 */
class GamePositionIndex private constructor(
    private val games: List<GameRecord>,
    private val keys: LongArray,
    private val gameIndices: IntArray,
    private val plies: IntArray,
    private val labelKeys: Array<LongArray>,
) {
    /** 指定局面を通過した対局と次の一手を集計する（盤面・手番・持ち駒一致、各対局は初出の手数のみ採用）。gameMask が与えられた場合は true の対局だけを対象にする。 */
    fun lookup(targetSfen: String, gameMask: BooleanArray? = null): RepertoirePositionLookupResult {
        val key = runCatching { PositionFingerprint.of(targetSfen) }.getOrNull()
            ?: return aggregateLookup(emptyList())
        val matched = ArrayList<RepertoireMatchedGame>()
        var i = lowerBound(key)
        while (i < keys.size && keys[i] == key) {
            val gameIndex = gameIndices[i]
            if (gameMask == null || gameMask[gameIndex]) {
                val game = games[gameIndex]
                val reachedPly = plies[i]
                matched.add(
                    RepertoireMatchedGame(
                        game = game,
                        reachedPly = reachedPly,
                        nextMoveUsi = game.movesUsi.getOrNull(reachedPly),
                        outcome = outcomeOf(game),
                    ),
                )
            }
            i++
        }
        return aggregateLookup(matched)
    }

    /** いずれかの局面ラベル指紋を通過した対局を true にした配列（games と同じ並び）を返す。 */
    fun labelledGameMask(labelFingerprints: Set<Long>): BooleanArray = BooleanArray(games.size) { g ->
        val gameKeys = labelKeys[g]
        if (gameKeys.size <= labelFingerprints.size) {
            gameKeys.any { it in labelFingerprints }
        } else {
            labelFingerprints.any { gameKeys.containsSorted(it) }
        }
    }

    private fun lowerBound(key: Long): Int {
        var lo = 0
        var hi = keys.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (keys[mid] < key) lo = mid + 1 else hi = mid
        }
        return lo
    }

    companion object {
        /** 対局一覧から索引を作る。手順が空の対局は除外し、不正手以降は打ち切る。 */
        fun build(games: List<GameRecord>): GamePositionIndex {
            val entries = ArrayList<IndexEntry>()
            val labelKeys = Array(games.size) { LongArray(0) }
            games.forEachIndexed { gameIndex, game ->
                if (game.movesUsi.isEmpty()) return@forEachIndexed
                val board = ShogiBoard()
                val seen = HashSet<Long>()
                val labels = HashSet<Long>()
                fun record(ply: Int) {
                    val key = PositionFingerprint.of(board)
                    if (seen.add(key)) entries.add(IndexEntry(key, gameIndex, ply))
                    for (scope in PositionLabelScope.entries) labels.add(PositionFingerprint.ofLabelScope(board, scope))
                }
                record(0)
                for ((i, usi) in game.movesUsi.withIndex()) {
                    val move = runCatching { ShogiMove.fromUsi(usi) }.getOrNull() ?: break
                    runCatching { board.push(move) }.onFailure { break }
                    record(i + 1)
                }
                labelKeys[gameIndex] = labels.toLongArray().also { it.sort() }
            }
            val sorted = entries.sortedWith(compareBy<IndexEntry> { it.key }.thenBy { it.gameIndex })
            return GamePositionIndex(
                games = games,
                keys = LongArray(sorted.size) { sorted[it].key },
                gameIndices = IntArray(sorted.size) { sorted[it].gameIndex },
                plies = IntArray(sorted.size) { sorted[it].ply },
                labelKeys = labelKeys,
            )
        }

        val EMPTY: GamePositionIndex = GamePositionIndex(emptyList(), LongArray(0), IntArray(0), IntArray(0), emptyArray())
    }
}

private class IndexEntry(val key: Long, val gameIndex: Int, val ply: Int)

private fun LongArray.containsSorted(key: Long): Boolean {
    var lo = 0
    var hi = size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (this[mid] < key) lo = mid + 1 else hi = mid
    }
    return lo < size && this[lo] == key
}

private fun outcomeOf(game: GameRecord): RepertoireGameOutcome = when {
    game.userSide == null || game.gameWinner == null -> RepertoireGameOutcome.UNKNOWN
    game.userSide == game.gameWinner -> RepertoireGameOutcome.WIN
    else -> RepertoireGameOutcome.LOSS
}

private fun aggregateLookup(matched: List<RepertoireMatchedGame>): RepertoirePositionLookupResult {
    val sorted = matched.sortedByDescending { it.game.analyzedAt }
    val wins = sorted.count { it.outcome == RepertoireGameOutcome.WIN }
    val losses = sorted.count { it.outcome == RepertoireGameOutcome.LOSS }
    val unknowns = sorted.size - wins - losses

    val nextMoveStats = sorted
        .filter { it.nextMoveUsi != null }
        .groupBy { it.nextMoveUsi!! }
        .map { (moveUsi, list) ->
            RepertoireNextMoveStat(
                moveUsi = moveUsi,
                count = list.size,
                wins = list.count { it.outcome == RepertoireGameOutcome.WIN },
                losses = list.count { it.outcome == RepertoireGameOutcome.LOSS },
            )
        }
        .sortedWith(
            compareByDescending<RepertoireNextMoveStat> { it.count }
                .thenByDescending { it.wins }
                .thenBy { it.moveUsi },
        )

    return RepertoirePositionLookupResult(
        totalGames = sorted.size,
        wins = wins,
        losses = losses,
        unknowns = unknowns,
        nextMoveStats = nextMoveStats,
        matchedGames = sorted,
    )
}

/** 定跡画面で保持するための軽量コピー（棋譜本文・検討・エンジン情報を落とす）。 */
fun GameRecord.forRepertoire(): GameRecord = copy(kifText = null, studyKif = null, engineMetaJson = null)
