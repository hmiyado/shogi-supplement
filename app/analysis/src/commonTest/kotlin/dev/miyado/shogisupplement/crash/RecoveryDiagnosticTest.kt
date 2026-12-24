package dev.miyado.shogisupplement.crash

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RecoveryDiagnosticTest {

    @Test
    fun `元の例外メッセージや識別子を除外し操作名と例外型と許可フレームだけ残す`() {
        val secretKif = "先手：テスト太郎 開始日時：2026/12/08"
        val secretUid = "00000000-0000-4000-8000-000000000001"
        val secretToken = "Bearer sbp_secret_token_12345"
        val exception = IllegalStateException("No piece at 5e | $secretKif | $secretUid | $secretToken")

        val diagnostic = sanitizeRecoveryDiagnostic("home.statistics", exception)
        val extras = diagnostic.toExtras()
        val combined = listOf(
            diagnostic.operation,
            diagnostic.exceptionType,
            diagnostic.frames.joinToString("\n"),
            extras.values.joinToString("\n"),
            SanitizedRecoveryException(diagnostic).message.orEmpty(),
        ).joinToString("\n")

        assertEquals("home.statistics", diagnostic.operation)
        assertEquals("IllegalStateException", diagnostic.exceptionType)
        assertFalse(combined.contains(secretKif))
        assertFalse(combined.contains(secretUid))
        assertFalse(combined.contains(secretToken))
        assertFalse(combined.contains("No piece at 5e"))
        assertTrue(diagnostic.frames.all { frame ->
            frame.startsWith("dev.miyado.shogisupplement.") ||
                frame.startsWith("kotlinx.") ||
                frame.startsWith("kotlin.") ||
                frame.startsWith("androidx.compose.") ||
                frame.startsWith("org.jetbrains.skiko.") ||
                frame.startsWith("org.jetbrains.skia.") ||
                frame.startsWith("app.cash.sqldelight.") ||
                frame.startsWith("io.ktor.") ||
                frame.startsWith("io.github.jan.supabase.")
        })
    }
}
