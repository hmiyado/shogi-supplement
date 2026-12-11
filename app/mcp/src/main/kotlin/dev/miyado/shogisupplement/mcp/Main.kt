package dev.miyado.shogisupplement.mcp

import kotlinx.coroutines.runBlocking
import kotlin.system.exitProcess

fun main() {
    val config = try {
        McpConfig.load()
    } catch (e: Exception) {
        System.err.println("shogi-supplement-mcp: ${e.message}")
        exitProcess(1)
    }

    val dataSource = SupabaseMcpDataSource(config)
    val server = McpServer(McpTools(dataSource))
    try {
        runBlocking {
            server.run(System.`in`, System.out)
        }
    } finally {
        dataSource.close()
    }
}
