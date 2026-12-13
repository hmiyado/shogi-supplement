package dev.miyado.shogisupplement.repertoire

import dev.miyado.shogisupplement.board.ShogiBoard
import dev.miyado.shogisupplement.board.ShogiMove

data class ReachedPosition(val sfen: String, val startIndex: Int, val path: List<String>)

private data class GraphNode(val sfen: String, val key: String, val startIndex: Int, val path: List<String>)

/** 局面に USI の指し手を適用した後の SFEN を返す（指せない手や不正な局面は null）。 */
internal fun playUsi(sfen: String, usi: String): String? = runCatching {
    ShogiBoard.fromSfen(sfen).also { it.push(ShogiMove.fromUsi(usi)) }.toSfen()
}.getOrNull()

/** 盤面の手数を除く3フィールド（盤面・手番・持ち駒）を返し、exactPositionKey(board.toSfen()) と同じ値になる。 */
internal fun positionKey(board: ShogiBoard): String = keyOfSfen(board.toSfen())

/** toSfen の出力（末尾に手数フィールドを持つ）から盤面キーを切り出す。 */
private fun keyOfSfen(sfen: String): String = sfen.substringBeforeLast(' ')

/**
 * 指し手を適用した子局面で block を実行し、終わると盤面を元へ戻す（指せない手は block を呼ばず null）。
 * 駒のある升への打ち駒は push が上書きして pop で戻せないため、局面を作り直した別の盤面で block を実行する。
 */
private inline fun <T> ShogiBoard.withChild(usi: String, block: (ShogiBoard) -> T): T? {
    val move = runCatching { ShogiMove.fromUsi(usi) }.getOrNull() ?: return null
    if (move.dropType != null && pieceAt(move.to) != null) {
        val copy = runCatching { ShogiBoard.fromSfen(toSfen()).also { it.push(move) } }.getOrNull() ?: return null
        return block(copy)
    }
    if (!runCatching { push(move) }.isSuccess) return null
    try {
        return block(this)
    } finally {
        pop()
    }
}

/** 開始局面を正規化して盤面にする（解析できなければ null）。 */
private fun parseRoot(sfen: String): ShogiBoard? =
    runCatching { ShogiBoard.fromSfen(normalizeRepertoireSfen(sfen)) }.getOrNull()

/** 局面から登録済みの指し手を登録順に返す。 */
fun RepertoireDocument.movesAt(sfen: String): List<String> = moves[exactPositionKey(sfen)].orEmpty()

/** 局面に指し手を追加する（同じ指し手が既にあれば変更しない）。 */
fun RepertoireDocument.withMove(sfen: String, usi: String): RepertoireDocument =
    withEdgeKey(exactPositionKey(sfen), usi)

/** 開始局面から手順をたどり、各手を辺として追加する（指せない手で打ち切る）。 */
fun RepertoireDocument.withLine(startSfen: String, usis: List<String>): RepertoireDocument {
    var document = this
    var current = normalizeRepertoireSfen(startSfen)
    for (usi in usis) {
        val next = playUsi(current, usi) ?: break
        document = document.withEdgeKey(exactPositionKey(current), usi)
        current = next
    }
    return document
}

/** 局面から指し手の辺を削除し、どの開始局面からも到達しなくなった辺を取り除く。 */
fun RepertoireDocument.withoutMove(sfen: String, usi: String): RepertoireDocument =
    withoutEdgeKey(exactPositionKey(sfen), usi).pruned()

/** いずれの開始局面からも到達できない局面の辺を取り除く。 */
fun RepertoireDocument.pruned(): RepertoireDocument {
    val reachable = reachableKeys()
    return copy(moves = moves.filter { (key, usis) -> key in reachable && usis.isNotEmpty() })
}

/** 開始局面を末尾に追加する（同じ局面の開始局面が既にあれば変更しない）。 */
fun RepertoireDocument.withStart(start: RepertoireStart): RepertoireDocument {
    val key = exactPositionKey(start.sfen)
    if (starts.any { exactPositionKey(it.sfen) == key }) return this
    return copy(starts = starts + start)
}

/** 指定インデックスの開始局面を削除し、残りの開始局面から到達できなくなった辺を取り除く。 */
fun RepertoireDocument.withoutStart(index: Int): RepertoireDocument =
    copy(starts = starts.filterIndexed { i, _ -> i != index }).pruned()

/** 指定インデックスの開始局面の局面を差し替え（視点は維持）、到達不能になった辺を取り除く。 */
fun RepertoireDocument.withStartReplaced(index: Int, sfen: String): RepertoireDocument =
    copy(starts = starts.mapIndexed { i, start -> if (i == index) start.copy(sfen = sfen) else start }).pruned()

/** 全開始局面から幅優先で到達できる局面を、各局面一度だけ返す。 */
fun RepertoireDocument.reachablePositions(): List<ReachedPosition> =
    reachableNodes().map { ReachedPosition(it.sfen, it.startIndex, it.path) }

/** 開始局面から展開した手順木を返す（経路上で既出の局面は子に含めず、maxNodes個で打ち切る）。 */
fun RepertoireDocument.expandTree(startIndex: Int, maxNodes: Int = 3000): List<RepertoireLine> {
    val start = starts.getOrNull(startIndex) ?: return emptyList()
    val root = parseRoot(start.sfen) ?: return emptyList()
    var budget = maxNodes
    val onPath = hashSetOf(positionKey(root))
    fun expand(board: ShogiBoard, key: String): List<RepertoireLine> {
        val lines = mutableListOf<RepertoireLine>()
        for (usi in moves[key].orEmpty()) {
            if (budget <= 0) break
            val line = board.withChild(usi) { child ->
                val childKey = positionKey(child)
                if (childKey in onPath) {
                    null
                } else {
                    budget--
                    onPath.add(childKey)
                    RepertoireLine(usi, expand(child, childKey)).also { onPath.remove(childKey) }
                }
            } ?: continue
            lines += line
        }
        return lines
    }
    return expand(root, positionKey(root))
}

/** 展開木 before から after への編集を辺の追加・削除へ変換して適用し、到達不能な辺を取り除く。 */
fun RepertoireDocument.applyTreeEdit(
    startIndex: Int,
    before: List<RepertoireLine>,
    after: List<RepertoireLine>,
): RepertoireDocument {
    val start = starts.getOrNull(startIndex) ?: return this
    val removals = mutableListOf<Pair<String, String>>()
    val additions = mutableListOf<Pair<String, String>>()
    val rootSfen = normalizeRepertoireSfen(start.sfen)
    val rootBoard = runCatching { ShogiBoard.fromSfen(rootSfen) }.getOrNull()
    val unparsedRootKey = if (rootBoard == null) exactPositionKey(rootSfen) else ""
    fun walk(board: ShogiBoard?, beforeLines: List<RepertoireLine>, afterLines: List<RepertoireLine>) {
        val beforeMoves = beforeLines.map { it.move }.toSet()
        val afterMoves = afterLines.map { it.move }.toSet()
        // 辺が変わらない局面ではキーを計算しない（toSfen が走査の大半を占めるため）。
        val key = if (beforeMoves == afterMoves) "" else board?.let { positionKey(it) } ?: unparsedRootKey
        beforeMoves.filterNot { it in afterMoves }.forEach { removals += key to it }
        for (line in afterLines) {
            board?.withChild(line.move) { child ->
                if (line.move !in beforeMoves) additions += key to line.move
                walk(child, beforeLines.firstOrNull { it.move == line.move }?.children.orEmpty(), line.children)
            }
        }
    }
    walk(rootBoard, before, after)
    var document = this
    removals.forEach { (key, usi) -> document = document.withoutEdgeKey(key, usi) }
    additions.forEach { (key, usi) -> document = document.withEdgeKey(key, usi) }
    return document.pruned()
}

private fun RepertoireDocument.withEdgeKey(key: String, usi: String): RepertoireDocument =
    updateMoves(key) { if (usi in it) it else it + usi }

private fun RepertoireDocument.withoutEdgeKey(key: String, usi: String): RepertoireDocument =
    updateMoves(key) { usis -> usis.filterNot { it == usi } }

private fun RepertoireDocument.updateMoves(key: String, transform: (List<String>) -> List<String>): RepertoireDocument {
    val next = transform(moves[key].orEmpty())
    return copy(moves = if (next.isEmpty()) moves - key else moves + (key to next))
}

private fun RepertoireDocument.reachableNodes(): List<GraphNode> {
    val seen = HashSet<String>()
    val queue = ArrayDeque<GraphNode>()
    starts.forEachIndexed { index, start ->
        val sfen = normalizeRepertoireSfen(start.sfen)
        val key = exactPositionKey(sfen)
        if (seen.add(key)) queue.add(GraphNode(sfen, key, index, emptyList()))
    }
    val result = mutableListOf<GraphNode>()
    while (queue.isNotEmpty()) {
        val node = queue.removeFirst()
        result += node
        val usis = moves[node.key].orEmpty()
        if (usis.isEmpty()) continue
        val board = runCatching { ShogiBoard.fromSfen(node.sfen) }.getOrNull() ?: continue
        for (usi in usis) {
            board.withChild(usi) { child ->
                val childSfen = child.toSfen()
                val childKey = keyOfSfen(childSfen)
                if (seen.add(childKey)) queue.add(GraphNode(childSfen, childKey, node.startIndex, node.path + usi))
            }
        }
    }
    return result
}

/** 全開始局面から到達できる局面の盤面キー（positionKey と同じ形式）の集合を返す。 */
fun RepertoireDocument.reachableKeys(): Set<String> {
    val seen = HashSet<String>()
    fun visit(board: ShogiBoard, key: String) {
        for (usi in moves[key].orEmpty()) {
            board.withChild(usi) { child ->
                val childKey = positionKey(child)
                if (seen.add(childKey)) visit(child, childKey)
            }
        }
    }
    for (start in starts) {
        val board = parseRoot(start.sfen)
        if (board == null) {
            seen.add(exactPositionKey(normalizeRepertoireSfen(start.sfen)))
            continue
        }
        val key = positionKey(board)
        if (seen.add(key)) visit(board, key)
    }
    return seen
}

/** 展開木の中で moves の終端局面へ至る手順を返す（moves がそのまま木にあればそれ、なければ同じ局面の最も浅い手順、それも無ければ木に残る最長の接頭辞）。 */
fun List<RepertoireLine>.resolvePath(startSfen: String, moves: List<String>): List<String> {
    var children = this
    val prefix = mutableListOf<String>()
    for (usi in moves) {
        val node = children.firstOrNull { it.move == usi } ?: break
        prefix += usi
        children = node.children
    }
    if (prefix.size == moves.size) return moves
    val target = parseRoot(startSfen) ?: return prefix
    for (usi in moves) {
        if (!runCatching { target.push(ShogiMove.fromUsi(usi)) }.isSuccess) return prefix
    }
    val targetKey = positionKey(target)
    val root = parseRoot(startSfen) ?: return prefix
    if (positionKey(root) == targetKey) return emptyList()
    var best: List<String>? = null
    val path = mutableListOf<String>()
    fun search(board: ShogiBoard, lines: List<RepertoireLine>) {
        for (line in lines) {
            val found = best
            if (found != null && found.size <= path.size + 1) continue
            board.withChild(line.move) { child ->
                path += line.move
                if (positionKey(child) == targetKey) best = path.toList() else search(child, line.children)
                path.removeAt(path.lastIndex)
            }
        }
    }
    search(root, this)
    return best ?: prefix
}
