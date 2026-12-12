package dev.miyado.shogisupplement.db

import dev.miyado.shogisupplement.opening.OpeningClassifier
import dev.miyado.shogisupplement.opening.SideOpening
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
data class OpeningStats(val style: String, val castle: String, val tags: List<String>)

@Serializable
data class GameStats(
    val side: String? = null,
    val winner: String? = null,
    val draw: Boolean = false,
    val played: Long? = null,
    val analyzed: Long? = null,
    val rating: Int? = null,
    val coef: String? = null,
    val source: String? = null,
    val time: String? = null,
    val moves: Int = 0,
    val black: OpeningStats? = null,
    val white: OpeningStats? = null,
    val classifier: Int = 0,
    val method: Int = 0,
    val sampled: Int? = null,
    val matched: Int? = null,
    val blunders: Int? = null,
) {
    val hasRating get() = side in listOf("sente", "gote") && rating != null
}

@Serializable
data class StatsChange(val hash: String, val revision: Long, val generation: String?, val payload: GameStats?)

@Serializable
data class StatsPage(val latest: Long, val rows: List<StatsChange>)

data class LocalStats(
    val hash: String, val id: Long, val stats: GameStats,
    val generation: String? = null, val base: String? = null, val pending: Boolean = false,
    val expectedRevision: Long? = null,
)

fun mergeStatistics(local: List<LocalStats>, remote: List<StatsChange>): List<LocalStats> {
    val result = local.associateBy { it.hash }.toMutableMap()
    for (row in remote) {
        val existing = result.remove(row.hash)
        val payload = row.payload ?: continue
        val pending = existing?.pending == true && existing.base != null && existing.base == row.generation &&
            (existing.expectedRevision == null || existing.expectedRevision == row.revision)
        val original = existing != null && existing.generation != null &&
            existing.generation == row.generation && existing.stats.side == payload.side && payload.method == 0 && existing.stats.hasRating
        result[row.hash] = if (pending || original) requireNotNull(existing)
            else LocalStats(row.hash, existing?.id ?: -row.revision, payload, row.generation)
    }
    return result.values.toList()
}

private val startPattern = Regex("""^開始日時[：:]\s*(\d{4})/(\d{1,2})/(\d{1,2})\s+(\d{1,2}):(\d{2})(?::(\d{2}))?""", RegexOption.MULTILINE)
private val handicap = Regex("""^手合割[：:]\s*([^\r\n]+)""", RegexOption.MULTILINE)

private fun playedAt(kif: String): Long? {
    val parts = startPattern.find(kif)?.groupValues ?: return null
    fun n(i: Int) = parts[i].padStart(2, '0')
    return runCatching {
        Instant.parse("${n(1)}-${n(2)}-${n(3)}T${n(4)}:${n(5)}:${n(6)}+09:00").epochSeconds
    }.getOrNull()
}

fun classifyStatsOpening(moves: List<String>, standard: Boolean): Pair<OpeningStats?, OpeningStats?> {
    if (!standard || moves.isEmpty()) return null to null
    val result = try {
        OpeningClassifier.classify(moves)
    } catch (_: IllegalArgumentException) {
        return null to null
    } catch (_: IllegalStateException) {
        return null to null
    } catch (_: IndexOutOfBoundsException) {
        return null to null
    }
    fun SideOpening.stats() = OpeningStats(style, castle, tags.sorted())
    return result.black.stats() to result.white.stats()
}

fun gameStatistics(game: GameRecord, evals: List<PositionEvalRow>, blunders: Int): GameStats {
    val kif = game.kifText.orEmpty()
    val standard = handicap.find(kif)?.groupValues?.get(1)?.trim().let { it == null || it == "平手" }
    val (black, white) = classifyStatsOpening(game.movesUsi, standard)
    val complete = game.analysisStatus == GameAnalysisStatus.COMPLETED
    val match = if (complete) EngineMatchRate.compute(game.movesUsi, evals, game.userSide) else null
    val moves = ((game.moveCount + if (game.userSide == "sente") 1 else 0) / 2).toInt()
    val valid = match?.takeIf { it.sampleMoves <= moves && blunders <= it.sampleMoves }
    return GameStats(
        side = game.userSide, winner = game.gameWinner,
        draw = game.endReason in listOf("千日手", "持将棋", "引き分け"),
        played = playedAt(kif), analyzed = game.analyzedAt.takeIf { complete },
        rating = game.rating.toInt().takeIf { complete }, coef = game.coefVersion,
        source = game.sourcePlace, time = game.timeControlRaw, moves = moves,
        black = black, white = white, classifier = 1, method = 1,
        sampled = valid?.sampleMoves, matched = valid?.matched, blunders = valid?.let { blunders },
    )
}
