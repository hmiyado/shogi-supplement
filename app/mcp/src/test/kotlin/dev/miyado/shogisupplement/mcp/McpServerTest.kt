package dev.miyado.shogisupplement.mcp

import dev.miyado.shogisupplement.kifu.PrivateKifuFields
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class McpServerTest {

    private val json = Json { ignoreUnknownKeys = true }

    private val recordedToolCalls = mutableListOf<String>()

    private fun fakeDataSource(): McpDataSource = object : McpDataSource {
        private val games = listOf(
            McpGame(
                id = "g1",
                contentHash = "hash-1",
                movesUsi = listOf("7g7f", "3c3d", "2g2f", "8c8d"),
                moveTimes = listOf(2, 3, 1, 2),
                headers = mapOf("棋戦" to "将棋ウォーズ"),
                result = "sente_win",
                sourcePlace = "将棋ウォーズ",
                userSide = "black",
                moveCount = 4,
                startedAt = "2026-12-10T10:00:00Z",
                createdAt = "2026-12-10T10:05:00Z",
                estimatedRating = 55,
                blunders = listOf(
                    McpBlunder(
                        ply = 3,
                        side = "black",
                        moveUsi = "2g2f",
                        bestUsi = "8h2b+",
                        lossWp = 0.18,
                        category = "tactical",
                        verdict = "blunder",
                        note = "角交換を逃した",
                        problemType = "next_move",
                        priority = 0.8,
                    ),
                ),
                privateFields = PrivateKifuFields(
                    senteName = "miyado",
                    goteName = "opponent",
                    extraHeaders = emptyMap(),
                    comments = listOf("序盤の検討メモ"),
                ),
            ),
            McpGame(
                id = "g2",
                contentHash = "hash-2",
                movesUsi = listOf("7g7f", "3c3d"),
                moveTimes = listOf(1, 1),
                headers = emptyMap(),
                result = "sente_win",
                sourcePlace = "lishogi",
                userSide = "white",
                moveCount = 2,
                startedAt = "2026-12-09T10:00:00Z",
                createdAt = "2026-12-09T10:05:00Z",
                estimatedRating = 49,
                blunders = emptyList(),
                privateFields = null,
            ),
        )

        override suspend fun fetchGames(): List<McpGame> = games
        override suspend fun fetchGameByHash(contentHash: String): McpGame? =
            games.firstOrNull { it.contentHash == contentHash }

        override suspend fun fetchRatingDeclarations(): List<McpRatingDeclaration> = listOf(
            McpRatingDeclaration("shogiwars", 1, "10m", "2026-12-01T00:00:00Z"),
        )

        override suspend fun fetchDrillAttempts(): List<McpDrillAttempt> = (0L..8L).map { dayOffset ->
            val day = LocalDate.of(2026, 12, 1).plusDays(dayOffset)
            McpDrillAttempt(
                attemptedAt = "${day}T12:00:00Z",
                userMoveUsi = "7g7f",
                isCorrect = true,
                lossWp = 0.0,
            )
        }

        override suspend fun fetchRepertoires(): List<McpRepertoire> = listOf(
            McpRepertoire(
                id = "rep-1",
                kind = "repertoire",
                version = "v1",
                payloadJson = """{"title":"角換わり早繰り銀","side":"black"}""",
            ),
        )

        override suspend fun recordToolUsage(toolName: String) {
            recordedToolCalls += toolName
        }
    }

    private fun server(): McpServer = McpServer(
        tools = McpTools(
            dataSource = fakeDataSource(),
            todayProvider = { LocalDate.of(2026, 12, 10) },
        ),
    )

    @Test
    fun initializeAndListTools() = runTest {
        val srv = server()
        val initResp = assertNotNull(
            srv.handleLine("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26"}}"""),
        )
        val initObj = json.parseToJsonElement(initResp).jsonObject
        assertEquals("shogi-supplement-mcp", initObj["result"]!!.jsonObject["serverInfo"]!!.jsonObject["name"]!!.jsonPrimitive.content)

        // notifications/initialized は id なしなので応答なし
        assertNull(srv.handleLine("""{"jsonrpc":"2.0","method":"notifications/initialized"}"""))

        val listResp = assertNotNull(srv.handleLine("""{"jsonrpc":"2.0","id":2,"method":"tools/list"}"""))
        val tools = json.parseToJsonElement(listResp).jsonObject["result"]!!.jsonObject["tools"]!!.jsonArray
        assertEquals(6, tools.size)
    }

    @Test
    fun listGamesAndGetGameReturnDecryptedDataAndJapaneseNotation() = runTest {
        val srv = server()
        val listResp = assertNotNull(
            srv.handleLine("""{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"list_games","arguments":{"result":"win"}}}"""),
        )
        val listText = extractToolText(listResp)
        val listPayload = json.parseToJsonElement(listText).jsonObject
        assertEquals(2, listPayload["total_saved_games"]!!.jsonPrimitive.int)
        assertEquals(1, listPayload["returned_count"]!!.jsonPrimitive.int)
        assertEquals("miyado", listPayload["games"]!!.jsonArray[0].jsonObject["sente_name"]!!.jsonPrimitive.content)

        val detailResp = assertNotNull(
            srv.handleLine("""{"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"get_game","arguments":{"content_hash":"hash-1"}}}"""),
        )
        val detailPayload = json.parseToJsonElement(extractToolText(detailResp)).jsonObject
        val firstMoveJa = detailPayload["moves"]!!.jsonArray[0].jsonObject["ja"]!!.jsonPrimitive.content
        assertTrue(firstMoveJa.contains("７六歩"), "unexpected ja move: $firstMoveJa")
        assertEquals(1, detailPayload["blunders"]!!.jsonArray.size)
        assertEquals("序盤の検討メモ", detailPayload["comments"]!!.jsonArray[0].jsonPrimitive.content)
    }

    @Test
    fun strengthDrillAndRepertoireToolsWork() = runTest {
        val srv = server()

        val strengthResp = assertNotNull(
            srv.handleLine("""{"jsonrpc":"2.0","id":5,"method":"tools/call","params":{"name":"get_strength_summary","arguments":{}}}"""),
        )
        val strength = json.parseToJsonElement(extractToolText(strengthResp)).jsonObject
        assertEquals(2, strength["analyzed_games_count"]!!.jsonPrimitive.int)
        assertEquals(1, strength["wins"]!!.jsonPrimitive.int)
        assertEquals(1, strength["losses"]!!.jsonPrimitive.int)
        assertEquals(55, strength["latest_estimated_rating"]!!.jsonPrimitive.int)

        val drillResp = assertNotNull(
            srv.handleLine("""{"jsonrpc":"2.0","id":6,"method":"tools/call","params":{"name":"get_drill_summary","arguments":{}}}"""),
        )
        val drill = json.parseToJsonElement(extractToolText(drillResp)).jsonObject
        assertEquals(9, drill["active_days_in_window"]!!.jsonPrimitive.int)
        assertEquals(1, drill["seven_day_streak_count"]!!.jsonPrimitive.int)

        val repListResp = assertNotNull(
            srv.handleLine("""{"jsonrpc":"2.0","id":7,"method":"tools/call","params":{"name":"list_repertoires","arguments":{"query":"角換わり"}}}"""),
        )
        val repList = json.parseToJsonElement(extractToolText(repListResp)).jsonObject
        assertEquals(1, repList["count"]!!.jsonPrimitive.int)

        val repDetailResp = assertNotNull(
            srv.handleLine("""{"jsonrpc":"2.0","id":8,"method":"tools/call","params":{"name":"get_repertoire","arguments":{"id":"rep-1"}}}"""),
        )
        val repDetail = json.parseToJsonElement(extractToolText(repDetailResp)).jsonObject
        assertEquals("角換わり早繰り銀", repDetail["payload"]!!.jsonObject["title"]!!.jsonPrimitive.content)
    }

    @Test
    fun invalidToolReturnsIsErrorTrue() = runTest {
        recordedToolCalls.clear()
        val srv = server()
        val resp = assertNotNull(
            srv.handleLine("""{"jsonrpc":"2.0","id":9,"method":"tools/call","params":{"name":"unknown_tool","arguments":{}}}"""),
        )
        val result = json.parseToJsonElement(resp).jsonObject["result"]!!.jsonObject
        assertTrue(result["isError"]!!.jsonPrimitive.boolean)
        assertTrue(recordedToolCalls.isEmpty())
    }

    @Test
    fun recordsToolUsageOnSuccessfulToolCalls() = runTest {
        recordedToolCalls.clear()
        val srv = server()
        assertNotNull(
            srv.handleLine("""{"jsonrpc":"2.0","id":10,"method":"tools/call","params":{"name":"list_games","arguments":{}}}"""),
        )
        assertNotNull(
            srv.handleLine("""{"jsonrpc":"2.0","id":11,"method":"tools/call","params":{"name":"get_drill_summary","arguments":{}}}"""),
        )
        assertEquals(listOf("list_games", "get_drill_summary"), recordedToolCalls)
    }

    @Test
    fun resolvesKifEndReasonOutcomeSortsByStartedAtAndFormatsDeclaredRatings() = runTest {
        val unsortedGames = listOf(
            // 古い対局（先手・83手奇数で切れ負け → 後手が時間切れ → 先手勝ち = win）
            McpGame(
                id = "older",
                contentHash = "hash-older",
                movesUsi = emptyList(),
                moveTimes = emptyList(),
                headers = emptyMap(),
                result = "切れ負け",
                sourcePlace = "将棋ウォーズ",
                userSide = "sente",
                moveCount = 83,
                startedAt = "2026-09-20T10:00:00+00:00",
                createdAt = "2026-09-28T10:00:00+00:00",
                estimatedRating = 1700,
                blunders = emptyList(),
                privateFields = null,
            ),
            // 新しい対局（先手・90手偶数で投了 → 先手が投了 → 後手勝ち = loss）
            McpGame(
                id = "newer",
                contentHash = "hash-newer",
                movesUsi = emptyList(),
                moveTimes = emptyList(),
                headers = emptyMap(),
                result = "投了",
                sourcePlace = "将棋ウォーズ",
                userSide = "sente",
                moveCount = 90,
                startedAt = "2026-09-28T14:28:00+00:00",
                createdAt = "2026-09-28T14:29:00+00:00",
                estimatedRating = 1850,
                blunders = emptyList(),
                privateFields = null,
            ),
            // 千日手 → unknown
            McpGame(
                id = "draw",
                contentHash = "hash-draw",
                movesUsi = emptyList(),
                moveTimes = emptyList(),
                headers = emptyMap(),
                result = "千日手",
                sourcePlace = "将棋ウォーズ",
                userSide = "gote",
                moveCount = 70,
                startedAt = "2026-09-25T10:00:00+00:00",
                createdAt = "2026-09-25T10:05:00+00:00",
                estimatedRating = 1780,
                blunders = emptyList(),
                privateFields = null,
            ),
        )
        val ds = object : McpDataSource {
            override suspend fun fetchGames(): List<McpGame> = unsortedGames
            override suspend fun fetchGameByHash(contentHash: String): McpGame? =
                unsortedGames.firstOrNull { it.contentHash == contentHash }
            override suspend fun fetchRatingDeclarations(): List<McpRatingDeclaration> = listOf(
                McpRatingDeclaration("shogiwars", -2, "3m", "2026-09-28T00:00:00Z"),
                McpRatingDeclaration("lishogi", 1800, "", "2026-09-27T00:00:00Z"),
                McpRatingDeclaration("shogiwars", null, "10m", "2026-09-26T00:00:00Z"),
            )
            override suspend fun fetchDrillAttempts(): List<McpDrillAttempt> = emptyList()
            override suspend fun fetchRepertoires(): List<McpRepertoire> = emptyList()
            override suspend fun recordToolUsage(toolName: String) {}
        }
        val srv = McpServer(McpTools(ds, todayProvider = { LocalDate.of(2026, 9, 28) }))

        // started_at 降順になっていること
        val listResp = assertNotNull(
            srv.handleLine("""{"jsonrpc":"2.0","id":20,"method":"tools/call","params":{"name":"list_games","arguments":{"limit":10}}}"""),
        )
        val listed = json.parseToJsonElement(extractToolText(listResp)).jsonObject["games"]!!.jsonArray
        assertEquals(listOf("newer", "draw", "older"), listed.map { it.jsonObject["id"]!!.jsonPrimitive.content })
        assertEquals(listOf("loss", "unknown", "win"), listed.map { it.jsonObject["user_outcome"]!!.jsonPrimitive.content })

        // result=loss で絞り込めること
        val lossResp = assertNotNull(
            srv.handleLine("""{"jsonrpc":"2.0","id":21,"method":"tools/call","params":{"name":"list_games","arguments":{"result":"loss"}}}"""),
        )
        val lossGames = json.parseToJsonElement(extractToolText(lossResp)).jsonObject["games"]!!.jsonArray
        assertEquals(listOf("newer"), lossGames.map { it.jsonObject["id"]!!.jsonPrimitive.content })

        // get_strength_summary の勝敗集計・最新レート・申告棋力 display
        val summaryResp = assertNotNull(
            srv.handleLine("""{"jsonrpc":"2.0","id":22,"method":"tools/call","params":{"name":"get_strength_summary","arguments":{}}}"""),
        )
        val summary = json.parseToJsonElement(extractToolText(summaryResp)).jsonObject
        assertEquals(1, summary["wins"]!!.jsonPrimitive.int)
        assertEquals(1, summary["losses"]!!.jsonPrimitive.int)
        assertEquals(1850, summary["latest_estimated_rating"]!!.jsonPrimitive.int)
        val declared = summary["declared_ratings"]!!.jsonArray
        assertEquals(2, declared.size)
        assertEquals("2級", declared[0].jsonObject["display"]!!.jsonPrimitive.content)
        assertEquals("1800", declared[1].jsonObject["display"]!!.jsonPrimitive.content)
    }

    private fun extractToolText(rawJsonRpc: String): String {
        val result = json.parseToJsonElement(rawJsonRpc).jsonObject["result"]!!.jsonObject
        assertFalse(result["isError"]!!.jsonPrimitive.boolean)
        return result["content"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content
    }
}
