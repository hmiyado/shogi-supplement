package dev.miyado.shogisupplement.repertoire

import dev.miyado.shogisupplement.board.ShogiBoard
import dev.miyado.shogisupplement.board.ShogiMove
import dev.miyado.shogisupplement.db.GameRecord

/** SFEN文字列の接頭辞揺れ（"startpos" / "sfen "）を吸収し、標準SFENへ正規化する。 */
fun normalizeRepertoireSfen(sfen: String): String {
    val trimmed = sfen.trim()
    if (trimmed == "startpos" || trimmed.startsWith("startpos ")) {
        return ShogiBoard().toSfen()
    }
    val withoutPrefix = if (trimmed.startsWith("sfen ")) trimmed.removePrefix("sfen ").trim() else trimmed
    return runCatching { ShogiBoard.fromSfen(withoutPrefix).toSfen() }.getOrDefault(withoutPrefix)
}

/** 盤面・手番・持ち駒のみを抽出した正規化キー（手数フィールドを除外）。 */
fun exactPositionKey(sfen: String): String {
    val normalized = normalizeRepertoireSfen(sfen)
    val parts = normalized.split(' ')
    return if (parts.size >= 3) "${parts[0]} ${parts[1]} ${parts[2]}" else normalized
}

/** 棋譜に対して追加先候補の定跡一覧を作成し、ラベル一致・到達手数順で並べる。 */
data class RepertoireMergeCandidate(
    val entry: RepertoireEntry,
    val document: RepertoireDocument,
    val matchingLabels: List<String>,
    val deepestReachedPly: Int?,
    /** 棋譜の局面が初めて定跡から辿れる手数（null なら棋譜のどの局面も辿れない）。 */
    val firstReachedPly: Int? = null,
) {
    val hasLabelMatch: Boolean get() = matchingLabels.isNotEmpty()
}

/** 棋譜の USI 手順から各手数の SFEN 列を生成する（不正手以降は打ち切る）。 */
fun buildGameSfenTimeline(
    movesUsi: List<String>,
    initialSfen: String? = null,
): List<String> {
    val board = if (initialSfen == null) ShogiBoard() else ShogiBoard.fromSfen(normalizeRepertoireSfen(initialSfen))
    val sfens = ArrayList<String>(movesUsi.size + 1)
    sfens.add(board.toSfen())
    for (usi in movesUsi) {
        val move = runCatching { ShogiMove.fromUsi(usi) }.getOrNull() ?: break
        runCatching { board.push(move) }.onFailure { break }
        sfens.add(board.toSfen())
    }
    return sfens
}

/** 棋譜を定跡へ追加できる候補を、ラベル一致・到達手数の順で並べる。 */
fun buildRepertoireMergeCandidates(
    movesUsi: List<String>,
    allEntries: List<RepertoireEntry>,
): List<RepertoireMergeCandidate> {
    val sfens = buildGameSfenTimeline(movesUsi)
    val gameExactKeys = sfens.map { exactPositionKey(it) }
    val gameLabelKeys = sfens.flatMapTo(HashSet()) { sfen ->
        val board = ShogiBoard.fromSfen(sfen)
        PositionLabelScope.entries.map { positionLabelKey(board, it) }
    }

    val lineEntries = allEntries.filter { it.kind == "line" }
        .mapNotNull { entry ->
            val doc = runCatching { RepertoireCodec.document(entry.payload) }.getOrNull() ?: return@mapNotNull null
            if (doc.deleted) null else entry to doc
        }

    return lineEntries.map { (entry, doc) ->
        val reachableKeys = doc.reachableKeys()
        val matchingLabels = doc.labelEntries(allEntries)
            .mapNotNull { runCatching { RepertoireCodec.labels(it.payload) }.getOrNull() }
            .filter { it.positionKey in gameLabelKeys }
            .flatMap { it.displayLabels() }
            .distinct()
        RepertoireMergeCandidate(
            entry = entry,
            document = doc,
            matchingLabels = matchingLabels,
            deepestReachedPly = gameExactKeys.indices.lastOrNull { gameExactKeys[it] in reachableKeys },
            firstReachedPly = gameExactKeys.indices.firstOrNull { gameExactKeys[it] in reachableKeys },
        )
    }.sortedWith(
        compareByDescending<RepertoireMergeCandidate> { it.hasLabelMatch }
            .thenByDescending { it.matchingLabels.size }
            .thenByDescending { it.deepestReachedPly ?: -1 }
            .thenBy { it.document.name },
    )
}

data class RepertoireAddPlan(
    val addsNewStart: Boolean,
    val newStartNumber: Int?,
    val firstNewPly: Int?,
    val newMoveCount: Int,
)

/** 棋譜の [startPly, endPly) を定跡へ追加したときの差分（新規開始局面・未登録の手数）を計算する。 */
fun RepertoireDocument.planGameAddition(movesUsi: List<String>, startPly: Int, endPly: Int): RepertoireAddPlan {
    val timelineKeys = buildGameSfenTimeline(movesUsi).map { exactPositionKey(it) }
    return planGameAddition(timelineKeys, movesUsi, reachableKeys(), startPly, endPly)
}

/** [planGameAddition] の事前計算版。timelineKeys は棋譜の各手数の exactPositionKey、reachableKeys は [reachableKeys] の結果。 */
fun RepertoireDocument.planGameAddition(
    timelineKeys: List<String>,
    movesUsi: List<String>,
    reachableKeys: Set<String>,
    startPly: Int,
    endPly: Int,
): RepertoireAddPlan {
    val (clampedStart, clampedEnd) = clampPlyRange(timelineKeys.size, startPly, endPly)
    val addsNewStart = timelineKeys[clampedStart] !in reachableKeys
    val missingPlies = (clampedStart until clampedEnd).filter { ply -> movesUsi[ply] !in moves[timelineKeys[ply]].orEmpty() }
    return RepertoireAddPlan(
        addsNewStart = addsNewStart,
        newStartNumber = if (addsNewStart) starts.size + 1 else null,
        firstNewPly = missingPlies.firstOrNull(),
        newMoveCount = missingPlies.size,
    )
}

/** 棋譜の [startPly, endPly) を定跡へ追加する。開始局面が未登録なら視点付きの新しい開始局面として登録する。 */
fun RepertoireDocument.addGameMoves(
    movesUsi: List<String>,
    startPly: Int,
    endPly: Int,
    side: String?,
): RepertoireDocument {
    val timeline = buildGameSfenTimeline(movesUsi)
    val (clampedStart, clampedEnd) = clampPlyRange(timeline.size, startPly, endPly)
    val startSfen = timeline[clampedStart]
    val reachableKeys = reachablePositions().mapTo(HashSet()) { exactPositionKey(it.sfen) }
    val base = if (exactPositionKey(startSfen) in reachableKeys) this else withStart(RepertoireStart(startSfen, side))
    return base.withLine(startSfen, movesUsi.subList(clampedStart, clampedEnd))
}

/** 棋譜の [startPly, endPly) から新規定跡ドキュメントを作成する。 */
fun createRepertoireFromGame(
    name: String,
    movesUsi: List<String>,
    endPly: Int,
    startPly: Int = 0,
    side: String? = null,
): RepertoireDocument =
    RepertoireDocument(name = name.trim(), starts = emptyList())
        .addGameMoves(movesUsi, startPly, endPly, side)

private fun clampPlyRange(sfenCount: Int, startPly: Int, endPly: Int): Pair<Int, Int> {
    val maxPly = (sfenCount - 1).coerceAtLeast(0)
    val clampedStart = startPly.coerceIn(0, maxPly)
    return clampedStart to endPly.coerceIn(clampedStart, maxPly)
}

enum class RepertoireGameOutcome {
    WIN, LOSS, UNKNOWN,
}

data class RepertoireMatchedGame(
    val game: GameRecord,
    /** 該当局面に到達した棋譜上の手数。 */
    val reachedPly: Int,
    /** その局面で実戦にて指された次の一手（終局局面なら null）。 */
    val nextMoveUsi: String?,
    val outcome: RepertoireGameOutcome,
)

data class RepertoireNextMoveStat(
    val moveUsi: String,
    val count: Int,
    val wins: Int,
    val losses: Int,
)

data class RepertoirePositionLookupResult(
    val totalGames: Int,
    val wins: Int,
    val losses: Int,
    val unknowns: Int,
    val nextMoveStats: List<RepertoireNextMoveStat>,
    val matchedGames: List<RepertoireMatchedGame>,
)

/** 指定局面（盤面・手番・持ち駒一致）を通過した対局と、実戦の次の一手を集計する。 */
fun lookupGamesForPosition(
    targetSfen: String,
    games: List<GameRecord>,
): RepertoirePositionLookupResult = GamePositionIndex.build(games).lookup(targetSfen)
