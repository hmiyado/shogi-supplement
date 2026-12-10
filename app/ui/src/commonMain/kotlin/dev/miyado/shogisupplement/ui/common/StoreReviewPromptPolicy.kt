package dev.miyado.shogisupplement.ui.common

/**
 * アプリ内ストアレビュー依頼の当日カウント状態。
 *
 * 同じ対局のレポートを何度も開閉してもカウントが進まないよう、
 * 当日 ([dateKey]) に閉じたユニークな対局ID ([closedGameIds]) を保持する。
 */
data class StoreReviewPromptState(
    val dateKey: String,
    val closedGameIds: Set<Long>,
    val lastPromptedDateKey: String? = null,
)

/**
 * ストアレビュー依頼の発火条件を判定する純粋ロジック。
 *
 * 保存済み棋譜が [MIN_SAVED_GAMES] 件以上あり、当日に閉じたユニーク対局数が
 * [DAILY_REPORT_THRESHOLD] に達した瞬間にのみ OS 標準レビュー依頼を許可する。
 * 前回依頼から [COOLDOWN_DAYS] 日未満は再発火を抑止し、OS の年間3回上限（365日）を
 * 数日で使い切らず季節を跨いで自然に配分する。
 */
object StoreReviewPromptPolicy {
    const val DAILY_REPORT_THRESHOLD: Int = 3
    const val MIN_SAVED_GAMES: Int = 10
    const val COOLDOWN_DAYS: Long = 90L

    fun recordReportClosed(
        state: StoreReviewPromptState?,
        gameId: Long,
        todayDateKey: String,
        savedGameCount: Int,
    ): Pair<StoreReviewPromptState, Boolean> {
        val baseIds = if (state != null && state.dateKey == todayDateKey) {
            state.closedGameIds
        } else {
            emptySet()
        }
        val nextIds = baseIds + gameId
        val inCooldown = isInCooldown(state?.lastPromptedDateKey, todayDateKey)
        val shouldPrompt = !inCooldown &&
            savedGameCount >= MIN_SAVED_GAMES &&
            nextIds.size >= DAILY_REPORT_THRESHOLD
        val nextState = StoreReviewPromptState(
            dateKey = todayDateKey,
            closedGameIds = nextIds,
            lastPromptedDateKey = if (shouldPrompt) todayDateKey else state?.lastPromptedDateKey,
        )
        return nextState to shouldPrompt
    }

    private fun isInCooldown(lastPromptedDateKey: String?, todayDateKey: String): Boolean {
        if (lastPromptedDateKey == null) return false
        if (lastPromptedDateKey == todayDateKey) return true
        val lastDay = parseEpochDay(lastPromptedDateKey) ?: return false
        val today = parseEpochDay(todayDateKey) ?: return false
        return (today - lastDay) < COOLDOWN_DAYS
    }

    /** "YYYY-MM-DD" をグレゴリオ暦の通算日数（1970-01-01 = 0）へ変換する。 */
    private fun parseEpochDay(dateKey: String): Long? {
        val parts = dateKey.split("-")
        if (parts.size != 3) return null
        val year = parts[0].toLongOrNull() ?: return null
        val month = parts[1].toLongOrNull() ?: return null
        val day = parts[2].toLongOrNull() ?: return null
        if (month !in 1L..12L || day !in 1L..31L) return null
        val y = if (month <= 2L) year - 1L else year
        val era = (if (y >= 0L) y else y - 399L) / 400L
        val yoe = y - era * 400L
        val doy = (153L * (month + (if (month > 2L) -3L else 9L)) + 2L) / 5L + day - 1L
        val doe = yoe * 365L + yoe / 4L - yoe / 100L + doy
        return era * 146097L + doe - 719468L
    }
}
