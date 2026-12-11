package dev.miyado.shogisupplement.mcp

import dev.miyado.shogisupplement.board.ShogiBoard
import dev.miyado.shogisupplement.board.ShogiMove
import dev.miyado.shogisupplement.board.ShogiSquare
import dev.miyado.shogisupplement.board.Side
import dev.miyado.shogisupplement.kifu.kifuWinner
import dev.miyado.shogisupplement.notation.JapaneseNotation
import dev.miyado.shogisupplement.opening.OpeningClassifier
import dev.miyado.shogisupplement.rating.ShogiRank
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * 将棋サプリの読み取り専用 MCP ツール群（6ツール）。
 */
class McpTools(
    private val dataSource: McpDataSource,
    private val todayProvider: () -> LocalDate = { LocalDate.now(ZoneId.systemDefault()) },
) {
    private val prettyJson = Json { prettyPrint = true }

    fun toolDefinitions(): JsonArray = buildJsonArray {
        add(toolSchema(
            name = "list_games",
            description = "保存済みの対局一覧を取得します。出典・勝敗・戦型・件数で絞り込めます。",
            properties = buildJsonObject {
                put("source_place", prop("string", "出典で部分一致絞り込み（例: 将棋ウォーズ, lishogi, 将棋クエスト）"))
                put("result", prop("string", "自分の勝敗で絞り込み: win または loss"))
                put("opening", prop("string", "戦型・囲いで部分一致絞り込み（例: 角換わり, 四間飛車, 美濃）"))
                put("limit", prop("integer", "最大取得件数（既定 20、上限 100）"))
            },
        ))
        add(toolSchema(
            name = "get_game",
            description = "指定した対局の詳細（対局者名・棋譜の日本語/USI表記・消費時間・悪手一覧・検討メモ）を取得します。",
            properties = buildJsonObject {
                put("content_hash", prop("string", "list_games で取得した content_hash"))
                put("include_moves", prop("boolean", "全手順の日本語・USI表記を含めるか（既定 true）"))
            },
            required = listOf("content_hash"),
        ))
        add(toolSchema(
            name = "get_strength_summary",
            description = "推定棋力・申告棋力・勝敗数・悪手カテゴリ別傾向・戦型別成績のサマリーを取得します。",
            properties = buildJsonObject {
                put("limit", prop("integer", "集計対象の直近対局数（省略時は全対局）"))
            },
        ))
        add(toolSchema(
            name = "get_drill_summary",
            description = "学習の記録（直近30日の取組日数・累計解答数・7日間連続達成回数・直近取組日）を取得します。",
            properties = buildJsonObject {},
        ))
        add(toolSchema(
            name = "list_repertoires",
            description = "登録済みの定跡・局面ラベル一覧をローカル復号して取得します。",
            properties = buildJsonObject {
                put("kind", prop("string", "種別で絞り込み（任意）"))
                put("query", prop("string", "内容の部分一致検索（任意）"))
            },
        ))
        add(toolSchema(
            name = "get_repertoire",
            description = "指定した定跡エントリの復号済み詳細を取得します。",
            properties = buildJsonObject {
                put("id", prop("string", "list_repertoires で取得したエントリID"))
            },
            required = listOf("id"),
        ))
    }

    suspend fun call(name: String, arguments: JsonObject): String {
        val result = when (name) {
            "list_games" -> listGames(arguments)
            "get_game" -> getGame(arguments)
            "get_strength_summary" -> getStrengthSummary(arguments)
            "get_drill_summary" -> getDrillSummary()
            "list_repertoires" -> listRepertoires(arguments)
            "get_repertoire" -> getRepertoire(arguments)
            else -> throw IllegalArgumentException("Unknown tool: $name")
        }
        dataSource.recordToolUsage(name)
        return result
    }

    private suspend fun listGames(args: JsonObject): String {
        val sourceFilter = args["source_place"]?.jsonPrimitive?.content?.trim()?.takeIf { it.isNotEmpty() }
        val resultFilter = args["result"]?.jsonPrimitive?.content?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val openingFilter = args["opening"]?.jsonPrimitive?.content?.trim()?.takeIf { it.isNotEmpty() }
        val limit = (args["limit"]?.jsonPrimitive?.intOrNull ?: 20).coerceIn(1, 100)

        val games = sortGamesNewestFirst(dataSource.fetchGames())
        val filtered = games.asSequence()
            .map { game -> game to classifyGameOpening(game) }
            .filter { (game, _) ->
                sourceFilter == null || (game.sourcePlace ?: "").contains(sourceFilter, ignoreCase = true)
            }
            .filter { (game, _) ->
                resultFilter == null || userOutcome(game) == resultFilter
            }
            .filter { (_, opening) ->
                openingFilter == null || opening.matches(openingFilter)
            }
            .take(limit)
            .toList()

        val payload = buildJsonObject {
            put("total_saved_games", games.size)
            put("returned_count", filtered.size)
            put("games", buildJsonArray {
                filtered.forEach { (game, opening) ->
                    add(buildJsonObject {
                        put("id", game.id)
                        put("content_hash", game.contentHash)
                        put("started_at", game.startedAt ?: game.createdAt ?: "")
                        put("source_place", game.sourcePlace ?: "")
                        put("user_side", game.userSide ?: "")
                        put("user_outcome", userOutcome(game) ?: "unknown")
                        put("move_count", game.moveCount)
                        put("estimated_rating", game.estimatedRating)
                        put("blunder_count", game.blunders.size)
                        put("opening_style", opening.style)
                        put("opening_castle", opening.castle)
                        put("sente_name", game.privateFields?.senteName ?: "")
                        put("gote_name", game.privateFields?.goteName ?: "")
                    })
                }
            })
        }
        return prettyJson.encodeToString(payload)
    }

    private suspend fun getGame(args: JsonObject): String {
        val contentHash = args["content_hash"]?.jsonPrimitive?.content?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: throw IllegalArgumentException("content_hash を指定してください")
        val includeMoves = args["include_moves"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: true

        val game = dataSource.fetchGameByHash(contentHash)
            ?: throw IllegalArgumentException("指定された content_hash の対局が見つかりません: $contentHash")
        val opening = classifyGameOpening(game)

        val payload = buildJsonObject {
            put("id", game.id)
            put("content_hash", game.contentHash)
            put("started_at", game.startedAt ?: game.createdAt ?: "")
            put("source_place", game.sourcePlace ?: "")
            put("user_side", game.userSide ?: "")
            put("result", game.result ?: "")
            put("user_outcome", userOutcome(game) ?: "unknown")
            put("move_count", game.moveCount)
            put("estimated_rating", game.estimatedRating)
            put("opening_style", opening.style)
            put("opening_castle", opening.castle)
            put("opening_tags", buildJsonArray { opening.tags.sorted().forEach { add(JsonPrimitiveString(it)) } })
            put("sente_name", game.privateFields?.senteName ?: "")
            put("gote_name", game.privateFields?.goteName ?: "")
            if (game.headers.isNotEmpty()) {
                put("headers", buildJsonObject {
                    game.headers.forEach { (k, v) -> put(k, v) }
                })
            }
            put("blunders", buildJsonArray {
                game.blunders.sortedBy { it.ply }.forEach { b ->
                    add(buildJsonObject {
                        put("ply", b.ply)
                        put("side", b.side)
                        put("move_usi", b.moveUsi)
                        put("best_usi", b.bestUsi ?: "")
                        put("loss_wp", b.lossWp)
                        put("category", b.category)
                        put("verdict", b.verdict)
                        put("note", b.note)
                        put("problem_type", b.problemType)
                    })
                }
            })
            if (includeMoves) {
                put("moves", formatMovesJson(game.movesUsi, game.moveTimes))
            }
            game.privateFields?.studyKif?.let { put("study_kif", it) }
            val comments = game.privateFields?.comments.orEmpty()
            if (comments.isNotEmpty()) {
                put("comments", buildJsonArray {
                    comments.forEach { add(JsonPrimitiveString(it)) }
                })
            }
        }
        return prettyJson.encodeToString(payload)
    }

    private suspend fun getStrengthSummary(args: JsonObject): String {
        val limit = args["limit"]?.jsonPrimitive?.intOrNull?.coerceAtLeast(1)
        val allGames = sortGamesNewestFirst(dataSource.fetchGames())
        val games = if (limit != null) allGames.take(limit) else allGames
        val ratings = games.mapNotNull { it.estimatedRating }
        val declared = dataSource.fetchRatingDeclarations()

        var wins = 0
        var losses = 0
        val blunderByCategory = linkedMapOf<String, Int>()
        val openingStats = linkedMapOf<String, Pair<Int, Int>>() // style -> (wins, total)

        for (game in games) {
            val outcome = userOutcome(game)
            if (outcome == "win") wins++
            else if (outcome == "loss") losses++

            val opening = classifyGameOpening(game)
            if (opening.style.isNotEmpty() && opening.style != OpeningClassifier.UNCLASSIFIED) {
                val (w, t) = openingStats[opening.style] ?: (0 to 0)
                openingStats[opening.style] = (w + if (outcome == "win") 1 else 0) to (t + 1)
            }
            for (b in game.blunders) {
                blunderByCategory[b.category] = (blunderByCategory[b.category] ?: 0) + 1
            }
        }

        val payload = buildJsonObject {
            put("analyzed_games_count", games.size)
            put("wins", wins)
            put("losses", losses)
            if (ratings.isNotEmpty()) {
                put("latest_estimated_rating", ratings.first())
                put("average_estimated_rating", (ratings.average() * 10.0).toInt() / 10.0)
                put("min_estimated_rating", ratings.min())
                put("max_estimated_rating", ratings.max())
            }
            put("blunder_categories", buildJsonObject {
                blunderByCategory.entries.sortedByDescending { it.value }.forEach { (cat, count) ->
                    put(cat, count)
                }
            })
            put("openings", buildJsonArray {
                openingStats.entries.sortedByDescending { it.value.second }.forEach { (style, wt) ->
                    add(buildJsonObject {
                        put("style", style)
                        put("games", wt.second)
                        put("wins", wt.first)
                    })
                }
            })
            put("declared_ratings", buildJsonArray {
                declared.filter { it.ratingRaw != null && it.ratingRaw != 0 }.take(10).forEach { d ->
                    val raw = d.ratingRaw!!
                    val display = ShogiRank.fromRaw(raw)?.toDisplayString() ?: raw.toString()
                    add(buildJsonObject {
                        put("service", d.ratingService)
                        put("rule", d.ratingRule)
                        put("raw", raw)
                        put("display", display)
                        put("declared_at", d.declaredAt)
                    })
                }
            })
        }
        return prettyJson.encodeToString(payload)
    }

    private suspend fun getDrillSummary(): String {
        val attempts = dataSource.fetchDrillAttempts()
        val zone = ZoneId.systemDefault()
        val today = todayProvider()
        val windowStart = today.minusDays(29)

        val activeDates = attempts.mapNotNull { attempt ->
            runCatching { Instant.parse(attempt.attemptedAt).atZone(zone).toLocalDate() }.getOrNull()
        }.toSortedSet()

        val activeDaysIn30 = activeDates.count { !it.isBefore(windowStart) && !it.isAfter(today) }
        val weekStreakCount = countCompletedSevenDayStreaks(activeDates)

        val payload = buildJsonObject {
            put("window_days", 30)
            put("active_days_in_window", activeDaysIn30)
            put("total_attempts", attempts.size)
            put("seven_day_streak_count", weekStreakCount)
            put("recent_active_dates", buildJsonArray {
                activeDates.reversed().take(30).forEach { date ->
                    add(JsonPrimitiveString(date.toString()))
                }
            })
        }
        return prettyJson.encodeToString(payload)
    }

    private suspend fun listRepertoires(args: JsonObject): String {
        val kindFilter = args["kind"]?.jsonPrimitive?.content?.trim()?.takeIf { it.isNotEmpty() }
        val query = args["query"]?.jsonPrimitive?.content?.trim()?.takeIf { it.isNotEmpty() }

        val entries = dataSource.fetchRepertoires()
            .filter { kindFilter == null || it.kind.equals(kindFilter, ignoreCase = true) }
            .filter { query == null || it.payloadJson.contains(query, ignoreCase = true) || it.id.contains(query, ignoreCase = true) }

        val payload = buildJsonObject {
            put("count", entries.size)
            put("entries", buildJsonArray {
                entries.forEach { entry ->
                    add(buildJsonObject {
                        put("id", entry.id)
                        put("kind", entry.kind)
                        put("version", entry.version)
                        put("preview", entry.payloadJson.take(240))
                    })
                }
            })
        }
        return prettyJson.encodeToString(payload)
    }

    private suspend fun getRepertoire(args: JsonObject): String {
        val id = args["id"]?.jsonPrimitive?.content?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw IllegalArgumentException("id を指定してください")
        val entry = dataSource.fetchRepertoires().firstOrNull { it.id == id }
            ?: throw IllegalArgumentException("指定された id の定跡が見つかりません: $id")

        val parsedPayload = runCatching { SupabaseMcpDataSource.defaultJson.parseToJsonElement(entry.payloadJson) }.getOrNull()
        val payload = buildJsonObject {
            put("id", entry.id)
            put("kind", entry.kind)
            put("version", entry.version)
            if (parsedPayload != null) {
                put("payload", parsedPayload)
            } else {
                put("payload_text", entry.payloadJson)
            }
        }
        return prettyJson.encodeToString(payload)
    }

    private data class GameOpeningInfo(val style: String, val castle: String, val tags: Set<String>) {
        fun matches(query: String): Boolean =
            style.contains(query, ignoreCase = true) ||
                castle.contains(query, ignoreCase = true) ||
                tags.any { it.contains(query, ignoreCase = true) }
    }

    private fun classifyGameOpening(game: McpGame): GameOpeningInfo {
        if (game.movesUsi.isEmpty()) return GameOpeningInfo("", "", emptySet())
        val result = runCatching { OpeningClassifier.classify(game.movesUsi) }.getOrNull()
            ?: return GameOpeningInfo("", "", emptySet())
        val side = when (game.userSide?.lowercase()) {
            "white", "gote", "w" -> Side.WHITE
            else -> Side.BLACK
        }
        val sideOpening = result.of(side)
        return GameOpeningInfo(sideOpening.style, sideOpening.castle, sideOpening.tags)
    }

    private fun sortGamesNewestFirst(games: List<McpGame>): List<McpGame> =
        games.sortedByDescending { game ->
            parseGameInstant(game.startedAt) ?: parseGameInstant(game.createdAt) ?: Instant.EPOCH
        }

    private fun parseGameInstant(value: String?): Instant? {
        val raw = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching { OffsetDateTime.parse(raw).toInstant() }
            .recoverCatching { Instant.parse(raw) }
            .getOrNull()
    }

    private fun userOutcome(game: McpGame): String? {
        val side = game.userSide?.lowercase() ?: return null
        val userIsSente = side == "black" || side == "sente" || side == "b"
        val userIsGote = side == "white" || side == "gote" || side == "w"
        if (!userIsSente && !userIsGote) return null

        val winner = kifuWinner(game.result?.trim(), game.moveCount)
        if (winner == "sente") return if (userIsSente) "win" else "loss"
        if (winner == "gote") return if (userIsGote) "win" else "loss"

        val res = game.result?.lowercase() ?: return null
        return when {
            res.contains("sente") || res.contains("black") || res.contains("先手勝") ->
                if (userIsSente) "win" else "loss"
            res.contains("gote") || res.contains("white") || res.contains("後手勝") ->
                if (userIsGote) "win" else "loss"
            else -> null
        }
    }

    private fun formatMovesJson(movesUsi: List<String>, moveTimes: List<Int?>): JsonArray {
        val board = ShogiBoard.fromSfen("lnsgkgsnl/1r5b1/ppppppppp/9/9/9/PPPPPPPPP/1B5R1/LNSGKGSNL b - 1")
        var prevTo: ShogiSquare? = null
        return buildJsonArray {
            movesUsi.forEachIndexed { idx, usi ->
                val ja = runCatching {
                    val move = ShogiMove.fromUsi(usi)
                    val text = JapaneseNotation.format(move, board, prevTo)
                    board.push(move)
                    prevTo = move.to
                    text
                }.getOrElse { usi }
                add(buildJsonObject {
                    put("ply", idx + 1)
                    put("usi", usi)
                    put("ja", ja)
                    moveTimes.getOrNull(idx)?.let { put("time_sec", it) }
                })
            }
        }
    }

    private fun countCompletedSevenDayStreaks(sortedDates: Set<LocalDate>): Int {
        var totalWeeks = 0
        var runLength = 0
        var prev: LocalDate? = null
        for (date in sortedDates) {
            if (prev != null && ChronoUnit.DAYS.between(prev, date) == 1L) {
                runLength += 1
            } else {
                totalWeeks += runLength / 7
                runLength = 1
            }
            prev = date
        }
        totalWeeks += runLength / 7
        return totalWeeks
    }

    private fun toolSchema(
        name: String,
        description: String,
        properties: JsonObject,
        required: List<String> = emptyList(),
    ): JsonObject = buildJsonObject {
        put("name", name)
        put("description", description)
        put("inputSchema", buildJsonObject {
            put("type", "object")
            put("properties", properties)
            if (required.isNotEmpty()) {
                put("required", buildJsonArray { required.forEach { add(JsonPrimitiveString(it)) } })
            }
        })
    }

    private fun prop(type: String, description: String): JsonObject = buildJsonObject {
        put("type", type)
        put("description", description)
    }

    private fun JsonPrimitiveString(value: String): JsonElement =
        kotlinx.serialization.json.JsonPrimitive(value)
}
