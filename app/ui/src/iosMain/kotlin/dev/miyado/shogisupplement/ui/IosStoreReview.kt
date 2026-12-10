package dev.miyado.shogisupplement.ui

import dev.miyado.shogisupplement.ui.common.StoreReviewPromptPolicy
import dev.miyado.shogisupplement.ui.common.StoreReviewPromptState
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.NSUserDefaults
import platform.Foundation.localeWithLocaleIdentifier
import platform.StoreKit.SKStoreReviewController
import platform.UIKit.UIApplication
import platform.UIKit.UISceneActivationStateForegroundActive
import platform.UIKit.UIWindowScene

// Apple HIG に従い、設定画面からの手動タップでは requestReview ではなく
// App Store のレビュー記入画面を直接開く（requestReview は手動押下時に無反応になることがあるため）。
internal const val IOS_STORE_REVIEW_URL =
    "https://apps.apple.com/jp/app/id6792424283?action=write-review"

private const val KEY_DATE = "store_review_prompt_date"
private const val KEY_GAME_IDS = "store_review_prompt_game_ids"
private const val KEY_LAST_PROMPTED_DATE = "store_review_prompt_last_date"

/**
 * レポート画面を閉じたタイミングで呼び出し、保存済み棋譜が10件以上かつ
 * 当日のユニーク対局数が3局目に達したら OS 標準のストアレビュー依頼シートを要求する。
 */
internal fun onIosReportClosed(gameId: Long, savedGameCount: Int) {
    val defaults = NSUserDefaults.standardUserDefaults
    val today = currentLocalDateKey()
    val currentState = loadPromptState(defaults)
    val (nextState, shouldPrompt) = StoreReviewPromptPolicy.recordReportClosed(
        state = currentState,
        gameId = gameId,
        todayDateKey = today,
        savedGameCount = savedGameCount,
    )
    savePromptState(defaults, nextState)
    if (shouldPrompt) {
        requestIosStoreReview()
    }
}

private fun loadPromptState(defaults: NSUserDefaults): StoreReviewPromptState? {
    val dateKey = defaults.stringForKey(KEY_DATE) ?: return null
    val rawIds = defaults.stringForKey(KEY_GAME_IDS).orEmpty()
    val ids = rawIds
        .split(",")
        .mapNotNull { it.trim().toLongOrNull() }
        .toSet()
    val lastPrompted = defaults.stringForKey(KEY_LAST_PROMPTED_DATE)
    return StoreReviewPromptState(
        dateKey = dateKey,
        closedGameIds = ids,
        lastPromptedDateKey = lastPrompted,
    )
}

private fun savePromptState(defaults: NSUserDefaults, state: StoreReviewPromptState) {
    defaults.setObject(state.dateKey, forKey = KEY_DATE)
    defaults.setObject(state.closedGameIds.sorted().joinToString(","), forKey = KEY_GAME_IDS)
    if (state.lastPromptedDateKey != null) {
        defaults.setObject(state.lastPromptedDateKey, forKey = KEY_LAST_PROMPTED_DATE)
    }
}

private fun currentLocalDateKey(): String {
    val formatter = NSDateFormatter().apply {
        dateFormat = "yyyy-MM-dd"
        locale = NSLocale.localeWithLocaleIdentifier("en_US_POSIX")
    }
    return formatter.stringFromDate(NSDate())
}

private fun requestIosStoreReview() {
    val scenes = UIApplication.sharedApplication.connectedScenes
        .asSequence()
        .filterIsInstance<UIWindowScene>()
        .toList()
    val activeScene = scenes.firstOrNull {
        it.activationState == UISceneActivationStateForegroundActive
    } ?: scenes.firstOrNull() ?: return
    SKStoreReviewController.requestReviewInScene(activeScene)
}
