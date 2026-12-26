@file:OptIn(ExperimentalForeignApi::class)

package dev.miyado.shogisupplement.ui

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.readBytes
import platform.Foundation.NSBundle
import platform.posix.SEEK_END
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fseek
import platform.posix.ftell
import platform.posix.rewind

/** バンドル内の PostHogConfig.properties を読む。欠落または空値なら null を返す。 */
internal object IosPostHogConfig {

    data class Config(val apiKey: String, val host: String)

    fun load(): Config? {
        val path = NSBundle.mainBundle.pathForResource("PostHogConfig", ofType = "properties")
            ?: return null
        val text = readFile(path) ?: return null
        val entries = text.lineSequence()
            .mapNotNull { line ->
                val idx = line.indexOf('=')
                if (idx <= 0) null else line.take(idx).trim() to line.drop(idx + 1).trim()
            }
            .toMap()
        val apiKey = entries["POSTHOG_API_KEY"]?.takeIf { it.isNotBlank() } ?: return null
        val host = entries["POSTHOG_HOST"]?.takeIf { it.isNotBlank() } ?: return null
        return Config(apiKey = apiKey, host = host)
    }

    private fun readFile(path: String): String? {
        val file = fopen(path, "r") ?: return null
        try {
            fseek(file, 0, SEEK_END)
            val size = ftell(file)
            rewind(file)
            if (size <= 0) return ""
            return memScoped {
                val buffer = allocArray<ByteVar>(size)
                val read = fread(buffer, 1u, size.toULong(), file)
                buffer.readBytes(read.toInt()).decodeToString()
            }
        } finally {
            fclose(file)
        }
    }
}
