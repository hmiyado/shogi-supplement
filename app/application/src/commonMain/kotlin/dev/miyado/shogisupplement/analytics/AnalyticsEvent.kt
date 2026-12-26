package dev.miyado.shogisupplement.analytics

import dev.miyado.shogisupplement.kifu.KifOrigin

/**
 * 利用状況の計測で送信できるイベントの型定義。
 * 棋譜の内容・対局者名・ファイル名・アカウントIDなど個人特定につながる情報は型に含めない。
 */
sealed interface AnalyticsEvent {
    val eventName: String

    fun properties(): Map<String, String>

    data object AppOpened : AnalyticsEvent {
        override val eventName: String = "app_opened"
        override fun properties(): Map<String, String> = emptyMap()
    }

    data class TermsAccepted(val withAccount: Boolean) : AnalyticsEvent {
        override val eventName: String = "terms_accepted"
        override fun properties(): Map<String, String> = mapOf(
            "with_account" to withAccount.toString(),
        )
    }

    data class ScreenViewed(val screenName: String) : AnalyticsEvent {
        override val eventName: String = "\$screen"
        override fun properties(): Map<String, String> = mapOf(
            "\$screen_name" to screenName,
        )
    }

    data class TabSelected(
        val screenName: String,
        val tabName: String,
    ) : AnalyticsEvent {
        override val eventName: String = "tab_selected"
        override fun properties(): Map<String, String> = mapOf(
            "screen" to screenName,
            "tab" to tabName,
        )
    }

    data class ActionPerformed(
        val action: String,
        val screenName: String? = null,
        val target: String? = null,
    ) : AnalyticsEvent {
        override val eventName: String = "ui_action"
        override fun properties(): Map<String, String> = buildMap {
            put("action", action)
            if (screenName != null) put("screen", screenName)
            if (target != null) put("target", target)
        }
    }

    data class KifuImportStarted(val origin: KifOrigin) : AnalyticsEvent {
        override val eventName: String = "kifu_import_started"
        override fun properties(): Map<String, String> = mapOf(
            "source" to origin.analyticsValue,
        )
    }

    data class KifuImportFailed(
        val origin: KifOrigin,
        val reason: String,
    ) : AnalyticsEvent {
        override val eventName: String = "kifu_import_failed"
        override fun properties(): Map<String, String> = mapOf(
            "source" to origin.analyticsValue,
            "reason" to reason,
        )
    }

    data class KifuSaved(
        val origin: KifOrigin,
        val isFirstKifu: Boolean,
    ) : AnalyticsEvent {
        override val eventName: String = "kifu_saved"
        override fun properties(): Map<String, String> = mapOf(
            "source" to origin.analyticsValue,
            "is_first_kifu" to isFirstKifu.toString(),
        )
    }
}

private val KifOrigin.analyticsValue: String
    get() = when (this) {
        KifOrigin.FILE -> "file"
        KifOrigin.CLIPBOARD -> "clipboard"
        KifOrigin.MANUAL -> "manual"
        KifOrigin.SHARE -> "share"
    }
