package dev.miyado.shogisupplement.ui.home

import dev.miyado.shogisupplement.ui.text.LocalizedStrings
import dev.miyado.shogisupplement.drill.DrillMode

import dev.miyado.shogisupplement.crash.RecoveryDiagnostic
import dev.miyado.shogisupplement.crash.sanitizeRecoveryDiagnostic
import dev.miyado.shogisupplement.db.DrillRepository
import dev.miyado.shogisupplement.ui.drillrecord.DRILL_RECORD_WINDOW_DAYS
import dev.miyado.shogisupplement.db.GameRecord
import dev.miyado.shogisupplement.db.GameRepository
import dev.miyado.shogisupplement.db.RatingSettings
import dev.miyado.shogisupplement.db.SettingsRepository
import dev.miyado.shogisupplement.rating.ShogiRank
import dev.miyado.shogisupplement.strength.StrengthEstimator
import dev.miyado.shogisupplement.strength.toDisplayString
import dev.miyado.shogisupplement.ui.common.defaultIoDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/** 段級位ではなくレーティング数値を単一値で申告するサービス。 */
private val RATING_SERVICES = setOf("lishogi", "shogi_quest")

/** 学習の記録カードの移動窓（直近30日）。ストリークのような単一日数指標にせず、1日抜けても
 *  大きく動かない指標にすることで、猶予のない一発リセット的な体験を避ける。 */

/** ホームのゲーム一覧、推定棋力カード、今日の問題に必要な表示データを計算する。 */
class HomeViewModel(
    private val gameRepository: GameRepository,
    private val drillRepository: DrillRepository,
    private val settingsRepository: SettingsRepository,
    private val ioDispatcher: CoroutineDispatcher = defaultIoDispatcher,
    private val statisticsOwner: () -> String? = { null },
    private val onDiagnostic: (RecoveryDiagnostic) -> Unit = {},
) {

    data class HomeResult(
        val games: List<GameRecord>,
        val strengthCard: StrengthCardData?,
        val todaysDrillHint: TodaysDrillHint?,
        val drillRecordCard: DrillRecordCardData?,
    )

    /** ホーム画面（過去の解析一覧）表示用データをロードする。 */
    suspend fun loadHomeData(): HomeResult = withContext(ioDispatcher) {
        val recentGames = gameRepository.getRecentGames(HOME_RECENT_GAME_LIMIT)
        val sc = try {
            computeStrengthCard(gameRepository.statistics(statisticsOwner()).filter { it.stats.hasRating })
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            onDiagnostic(sanitizeRecoveryDiagnostic("home.statistics", e))
            null
        }
        val hint = try {
            drillRepository.getFirstDrillCandidate()?.let { blunder ->
                if (gameRepository.getGameById(blunder.gameId) != null) {
                    TodaysDrillHint(blunder.ply, drillRepository.hasDrillCandidates(DrillMode.MATE))
                } else {
                    null
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            onDiagnostic(sanitizeRecoveryDiagnostic("home.drillHint", e))
            null
        }
        val record = try {
            computeDrillRecordCard()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            onDiagnostic(sanitizeRecoveryDiagnostic("home.drillRecord", e))
            null
        }
        HomeResult(recentGames, sc, hint, record)
    }

    /** 一度も解いていなければカード自体を出さない（データが無い状態を数字の0で見せない方針）。 */
    private fun computeDrillRecordCard(): DrillRecordCardData? {
        val totalAttempts = drillRepository.getDrillAttemptCountTotal()
        if (totalAttempts == 0) return null
        val activeDays = drillRepository.getDrillAttemptActiveDayCount(DRILL_RECORD_WINDOW_DAYS)
        val weekStreakCount = drillRepository.getDrillAttemptWeekStreakCount()
        return DrillRecordCardData(
            activeDaysInWindow = activeDays,
            windowDays = DRILL_RECORD_WINDOW_DAYS,
            totalAttempts = totalAttempts,
            weekStreakCount = weekStreakCount,
        )
    }

    /** user_side設定済みゲームから強さ指標カードを計算する。Why not悪手を再集計しない: 推定器v2は局単位の予測を平均するため。 */
    private suspend fun computeStrengthCard(games: List<dev.miyado.shogisupplement.db.LocalStats>): StrengthCardData? {
        val settings = settingsRepository.getRatingSettings()
        if (games.isEmpty()) return null
        val totalMoves = games.sumOf { it.stats.moves }
        val ratings = games.map { requireNotNull(it.stats.rating) }
        val estimate = StrengthEstimator.aggregate(ratings, totalMoves)
        // ルール別申告棋力の整形（service_rank テーブル + lishogi 単一値）
        val declaredRankLine = buildDeclaredRankLine(settings)
        return StrengthCardData(
            displayText = estimate.toDisplayString(),
            detailText = LocalizedStrings.strengthDetail(games.size),
            savedService = settings.service,
            savedRatingRaw = settings.ratingRaw,
            savedRatingRule = settings.ratingRule,
            declaredRankLine = declaredRankLine,
        )
    }

    private suspend fun buildDeclaredRankLine(settings: RatingSettings): String? {
        val serviceRanks = settingsRepository.getAllServiceRanks()
        val entries = mutableListOf<String>()
        // ルール別（ウォーズ・棋桜）
        for ((svc, rules) in serviceRanks) {
            val shortName = LocalizedStrings.serviceShortName(svc)
            for ((ruleId, raw) in rules) {
                val rankLabel = ShogiRank.fromRaw(raw)?.toDisplayString() ?: continue
                val ruleLabel = LocalizedStrings.ruleLabel(svc, ruleId)
                entries += "$shortName$ruleLabel $rankLabel"
            }
        }
        // レーティング制サービス（lishogi・将棋クエスト）は単一レート（明示的に保存済みの場合のみ表示）。
        // レート欄を空のまま保存すると0が入るため、0は未申告として扱う。
        if (settings.service in RATING_SERVICES && settings.ratingRaw > 0 && settingsRepository.hasUserSavedRatingSettings()) {
            entries += "${LocalizedStrings.serviceShortName(settings.service)} ${settings.ratingRaw}"
        }
        return if (entries.isEmpty()) null
        else LocalizedStrings.strengthDeclaredLine(entries.joinToString(" ／ "))
    }


    private companion object {
        const val HOME_RECENT_GAME_LIMIT = 3
    }
}
