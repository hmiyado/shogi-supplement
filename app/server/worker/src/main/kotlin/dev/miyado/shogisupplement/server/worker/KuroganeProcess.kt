package dev.miyado.shogisupplement.server.worker

import dev.miyado.shogisupplement.api.analysis.EngineMetaJson
import dev.miyado.shogisupplement.engine.KuroganeGameAnalyzer
import java.io.File
import java.security.MessageDigest

/** 端末内解析と同じ条件で動かすKuroganeの成果物。 */
data class KuroganeConfig(val enginePath: String, val evalDir: String, val engineRev: String) {
    /** 結果には端末と共通の来歴を付けるため、違う成果物では起動させない。 */
    fun verify() {
        val expected = KuroganeGameAnalyzer.metadata
        require(engineRev == expected.engineRev) { "Kurogane revision does not match the analyzer" }
        val digest = MessageDigest.getInstance("SHA-256").digest(File(evalDir, "nn.bin").readBytes())
        require(digest.joinToString("") { "%02x".format(it) } == expected.evalSha256) {
            "Kurogane evaluation SHA-256 does not match the analyzer"
        }
    }

    companion object {
        fun fromEnv(env: (String) -> String?): KuroganeConfig? {
            val values = listOf("KUROGANE_ENGINE_PATH", "KUROGANE_EVAL_DIR", "KUROGANE_ENGINE_REV")
                .map { env(it)?.takeIf(String::isNotBlank) }
            if (values.all { it == null }) return null
            require(values.all { it != null }) { "All KUROGANE settings must be provided together" }
            return KuroganeConfig(values[0]!!, values[1]!!, values[2]!!)
        }
    }
}

/** 探索条件はiOSの KuroganeAnalysisHost と揃える。違えると同じ来歴で異なる結果になる。 */
fun openKurogane(config: KuroganeConfig): KuroganeGameAnalyzer.Session {
    val process = ProcessBuilder(config.enginePath).redirectError(ProcessBuilder.Redirect.DISCARD).start()
    val reader = process.inputStream.bufferedReader()
    val writer = process.outputStream.bufferedWriter()

    fun send(command: String) {
        writer.write(command)
        writer.newLine()
        writer.flush()
    }

    fun readUntil(token: String): List<String> {
        val lines = mutableListOf<String>()
        while (true) {
            val line = reader.readLine() ?: error("Kurogane closed before '$token'")
            lines += line
            if (line.substringBefore(' ') == token) return lines
        }
    }

    try {
        send("usi")
        readUntil("usiok")
        for (option in listOf(
            "USI_Hash value 128", "EvalType value tsuyoura_micro", "EvalDir value ${config.evalDir}",
            "FV_SCALE value 24", "Threads value 1", "OwnBook value false", "MultiPV value 2", "VerifyMate value true",
        )) send("setoption name $option")
        send("isready")
        val ready = readUntil("readyok")
        // 評価データを読めなくてもreadyokは返るため、読み込みの報告を確かめる。
        for (line in listOf(
            "info string active evaluator Tsuyoura-ou 11 micro",
            "info string loaded Tsuyoura-ou 11 micro from ${config.evalDir}",
            "info string FV_SCALE 24",
        )) check(line in ready) { "Kurogane did not report: $line" }
    } catch (e: Exception) {
        process.destroy()
        throw e
    }
    return KuroganeGameAnalyzer.Session(
        search = { position, reset ->
            if (reset) {
                send("isready")
                readUntil("readyok")
                send("usinewgame")
            }
            send(position)
            send("go nodes ${KuroganeGameAnalyzer.metadata.nodes}")
            readUntil("bestmove").joinToString("\n")
        },
        close = { process.destroy() },
    )
}

internal fun kuroganeMeta() = with(KuroganeGameAnalyzer.metadata) {
    EngineMetaJson(
        engineRev, evalSha256, nodes, threads, multiPv, usiHash, fvScale, conditionName, engineId, analysisVersion,
    )
}
