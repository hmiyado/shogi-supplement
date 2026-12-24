package dev.miyado.shogisupplement.crash

/**
 * 回復境界で捕捉した例外から、入力データや識別子を除いた診断情報だけを抽出する。
 * 例外メッセージには棋譜やパスが混入し得るため含めない。
 */
data class RecoveryDiagnostic(
    val operation: String,
    val exceptionType: String,
    val frames: List<String>,
) {
    fun toExtras(): Map<String, String> = buildMap {
        put("operation", operation)
        put("exception_type", exceptionType)
        if (frames.isNotEmpty()) put("frames", frames.joinToString("\n"))
    }
}

/** Sentryへ送る際に元の例外メッセージを渡さないためのラッパー例外。 */
class SanitizedRecoveryException(
    val diagnostic: RecoveryDiagnostic,
) : RuntimeException("[${diagnostic.operation}] ${diagnostic.exceptionType}")

private val ALLOWED_FRAME_PREFIXES = listOf(
    "dev.miyado.shogisupplement.",
    "kotlinx.",
    "kotlin.",
    "androidx.compose.",
    "org.jetbrains.skiko.",
    "org.jetbrains.skia.",
    "app.cash.sqldelight.",
    "io.ktor.",
    "io.github.jan.supabase.",
)

private val FRAME_SYMBOL_REGEX = Regex("""(?:kfun:)?([A-Za-z0-9_$.]+(?:#[A-Za-z0-9_$<>]+)?)""")
private val FRAME_LOCATION_REGEX = Regex("""\(([A-Za-z0-9_.]+\.kt:\d+)\)""")

fun sanitizeRecoveryDiagnostic(
    operation: String,
    throwable: Throwable,
    maxFrames: Int = 8,
): RecoveryDiagnostic {
    val type = throwable::class.simpleName ?: "Throwable"
    val sanitizedFrames = buildList {
        for (line in throwable.stackTraceToString().lineSequence().drop(1)) {
            if (size >= maxFrames) break
            val symbol = FRAME_SYMBOL_REGEX.findAll(line)
                .map { it.groupValues[1] }
                .firstOrNull { candidate -> ALLOWED_FRAME_PREFIXES.any { candidate.startsWith(it) } }
                ?: continue
            val location = FRAME_LOCATION_REGEX.find(line)?.groupValues?.get(1)
            add(if (location != null) "$symbol ($location)" else symbol)
        }
    }
    return RecoveryDiagnostic(
        operation = operation,
        exceptionType = type,
        frames = sanitizedFrames,
    )
}
