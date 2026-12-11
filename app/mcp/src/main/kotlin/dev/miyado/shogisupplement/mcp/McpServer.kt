package dev.miyado.shogisupplement.mcp

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.io.PrintWriter

/**
 * MCP over stdio（改行区切り JSON-RPC 2.0）サーバ。
 * stdout はプロトコル応答専用とし、診断メッセージは stderr のみに出す。
 */
class McpServer(
    private val tools: McpTools,
    private val serverVersion: String = "1.0.0",
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun run(input: InputStream, output: OutputStream) {
        val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8))
        val writer = PrintWriter(OutputStreamWriter(output, Charsets.UTF_8), true)
        while (true) {
            val line = reader.readLine() ?: break
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            val response = handleLine(trimmed)
            if (response != null) {
                writer.println(response)
            }
        }
    }

    internal suspend fun handleLine(line: String): String? {
        val request = runCatching { json.parseToJsonElement(line).jsonObject }.getOrElse {
            return json.encodeToString(errorResponse(null, -32700, "Parse error: ${it.message}"))
        }
        val id = request["id"]
        val method = request["method"]?.jsonPrimitive?.content
        if (method == null) {
            return if (id != null) {
                json.encodeToString(errorResponse(id, -32600, "Invalid Request: missing method"))
            } else {
                null
            }
        }
        val params = request["params"] as? JsonObject ?: buildJsonObject {}

        // 通知（id なし）には JSON-RPC 規約どおり応答を返さない。
        if (id == null) {
            return null
        }

        val responseObj = when (method) {
            "initialize" -> successResponse(id, buildInitializeResult(params))
            "ping" -> successResponse(id, buildJsonObject {})
            "tools/list" -> successResponse(id, buildJsonObject {
                put("tools", tools.toolDefinitions())
            })
            "tools/call" -> handleToolCall(id, params)
            else -> errorResponse(id, -32601, "Method not found: $method")
        }
        return json.encodeToString(responseObj)
    }

    private fun buildInitializeResult(params: JsonObject): JsonObject {
        val requestedVersion = params["protocolVersion"]?.jsonPrimitive?.content ?: "2025-03-26"
        return buildJsonObject {
            put("protocolVersion", requestedVersion)
            put("capabilities", buildJsonObject {
                put("tools", buildJsonObject {
                    put("listChanged", false)
                })
            })
            put("serverInfo", buildJsonObject {
                put("name", "shogi-supplement-mcp")
                put("version", serverVersion)
            })
        }
    }

    private suspend fun handleToolCall(id: JsonElement, params: JsonObject): JsonObject {
        val name = params["name"]?.jsonPrimitive?.content
            ?: return errorResponse(id, -32602, "Missing tool name")
        val arguments = params["arguments"] as? JsonObject ?: buildJsonObject {}
        return try {
            val resultText = tools.call(name, arguments)
            successResponse(id, buildJsonObject {
                put("content", buildJsonArray {
                    add(buildJsonObject {
                        put("type", "text")
                        put("text", resultText)
                    })
                })
                put("isError", false)
            })
        } catch (e: IllegalArgumentException) {
            successResponse(id, toolErrorResult(e.message ?: "Invalid arguments"))
        } catch (e: Exception) {
            successResponse(id, toolErrorResult(e.message ?: "Tool execution failed"))
        }
    }

    private fun toolErrorResult(message: String): JsonObject = buildJsonObject {
        put("content", buildJsonArray {
            add(buildJsonObject {
                put("type", "text")
                put("text", message)
            })
        })
        put("isError", true)
    }

    private fun successResponse(id: JsonElement, result: JsonElement): JsonObject = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id)
        put("result", result)
    }

    private fun errorResponse(id: JsonElement?, code: Int, message: String): JsonObject = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id ?: JsonPrimitive(null as String?))
        put("error", buildJsonObject {
            put("code", code)
            put("message", message)
        })
    }
}
