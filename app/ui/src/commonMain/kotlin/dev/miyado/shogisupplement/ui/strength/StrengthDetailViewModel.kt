package dev.miyado.shogisupplement.ui.strength

import dev.miyado.shogisupplement.ui.text.LocalizedStrings

import dev.miyado.shogisupplement.db.LocalStats
import dev.miyado.shogisupplement.db.GameRepository
import dev.miyado.shogisupplement.db.RatingSettings
import dev.miyado.shogisupplement.db.SettingsRepository
import dev.miyado.shogisupplement.db.toOpeningGame
import dev.miyado.shogisupplement.rating.ShogiRank
import dev.miyado.shogisupplement.rating.bestServiceRank
import dev.miyado.shogisupplement.strength.MateOpportunities
import dev.miyado.shogisupplement.strength.MateStatistics
import dev.miyado.shogisupplement.strength.StrengthEstimator
import dev.miyado.shogisupplement.strength.StrengthNorm
import dev.miyado.shogisupplement.ui.common.defaultIoDispatcher
import dev.miyado.shogisupplement.ui.common.formatShortDate
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * 棋力統計画面のロードを担う協力オブジェクト（[dev.miyado.shogisupplement.ui.home.HomeViewModel]と同じ方針）。
 *
 * ホーム画面の推定棋力カードと同じ集計（[StrengthEstimator.aggregate]）を使うため、
 * 全体の偏差値・推定範囲はホーム画面と必ず一致する。
 */
class StrengthDetailViewModel(
    private val gameRepository: GameRepository,
    private val settingsRepository: SettingsRepository,
    private val ioDispatcher: CoroutineDispatcher = defaultIoDispatcher,
    private val statisticsOwner: () -> String? = { null },
) {

    /** @return 解析済みでuser_sideが分かっている対局が1局も無ければ null。 */
    suspend fun loadStrengthDetail(): StrengthDetailData? = withContext(ioDispatcher) {
        val owner = statisticsOwner()
        val statistics = gameRepository.statistics(owner)
        val records = statistics.filter { it.stats.hasRating }
        if (records.isEmpty()) return@withContext null
        val ratings = records.map { requireNotNull(it.stats.rating) }
        val totalMoves = records.sumOf { it.stats.moves }

        val estimate = StrengthEstimator.aggregate(ratings, totalMoves)
        val deviation = StrengthNorm.deviationScore(estimate.rating)
        val width = StrengthNorm.deviationWidth(estimate.errorMargin)

        val dated = records.filter { it.stats.analyzed != null }
            .sortedWith(compareBy({ it.stats.analyzed }, { it.hash }))
        val zone = kotlinx.datetime.TimeZone.currentSystemDefault()
        val samples = dated.map { row ->
            val stats = row.stats
            val day = analysisDay(requireNotNull(stats.analyzed), zone)
            val counts = if (stats.method == 1 && stats.blunders != null &&
                stats.matched != null && stats.sampled != null) {
                TrendCounts(requireNotNull(stats.blunders), requireNotNull(stats.matched), requireNotNull(stats.sampled))
            } else TrendCounts()
            TrendSample(day, requireNotNull(stats.rating), stats.moves, counts)
        }
        val trend = dated.zip(samples, ::buildTrendPoint)
        val averages = movingAverage(samples, samples.firstOrNull()?.day ?: 0)
        val localIds = records.mapTo(hashSetOf()) { it.id }
        val analyzedGames = gameRepository.getGamesWithUserSide()
        val analyzedById = analyzedGames.associateBy { it.id }
        val openingGames = statistics.filter { it.stats.side != null }.mapNotNull { row ->
            // 端末に棋譜がない統計のidは負。
            val game = analyzedById[row.id] ?: if (row.id > 0) gameRepository.getGameById(row.id) else null
            row.stats.toOpeningGame(game?.timeControlByoyomiRaw)
        }
        val games = analyzedGames.filter { it.id in localIds }
        val evaluations = games.associate { it.id to gameRepository.getPositionEvals(it.id) }
        val mateStatistics = MateStatistics.aggregate(
            opportunities = games.flatMap { game ->
                MateOpportunities.compute(
                    moves = game.movesUsi,
                    evaluations = evaluations[game.id].orEmpty(),
                    userSide = game.userSide,
                    gameWinner = game.gameWinner,
                    endReason = game.endReason,
                )
            },
            analyzedGames = games.size,
            verifiedGames = evaluations.values.count { rows ->
                rows.any { it.mateVerified && it.mateIn != null }
            },
        )

        val serviceRanks = settingsRepository.getAllServiceRanks()
        val serviceAccounts = settingsRepository.getAllServiceAccounts()
        val ratingSettings = settingsRepository.getRatingSettings()
        val hasSavedRating = settingsRepository.hasUserSavedRatingSettings()

        if (owner != statisticsOwner()) return@withContext null
        StrengthDetailData(
            deviation = deviation,
            rangeLow = deviation - width,
            rangeHigh = deviation + width,
            bestRank = buildBestRank(serviceRanks),
            trend = trend,
            movingAverage = averages,
            services = buildServices(serviceRanks, serviceAccounts, ratingSettings, hasSavedRating),
            mateStatistics = mateStatistics,
            openingGames = openingGames,
            owner = owner,
        )
    }

    private fun buildTrendPoint(game: LocalStats, sample: TrendSample): StrengthTrendPoint {
        val estimate = StrengthEstimator.aggregate(listOf(sample.rating), sample.moves)
        return StrengthTrendPoint(
            gameId = game.id,
            day = sample.day,
            counts = sample.counts,
            dateLabel = formatShortDate(requireNotNull(game.stats.analyzed)),
            deviation = StrengthNorm.deviationScore(estimate.rating),
            deviationWidth = StrengthNorm.deviationWidth(estimate.errorMargin),
        )
    }

    private suspend fun buildBestRank(serviceRanks: Map<String, Map<String, Int>>): StrengthDetailBestRank? {
        val best = bestServiceRank(serviceRanks) ?: return null
        val rankLabel = ShogiRank.fromRaw(best.raw)?.toDisplayString() ?: return null
        return StrengthDetailBestRank(
            label = LocalizedStrings.strengthDetailBestRankValue(LocalizedStrings.serviceLabel(best.service), rankLabel),
            ruleLabel = LocalizedStrings.ruleLabel(best.service, best.ruleId),
        )
    }

    /** 何も入力していないサービスは含めない（対局サービスカードには出さない）。 */
    private suspend fun buildServices(
        serviceRanks: Map<String, Map<String, Int>>,
        serviceAccounts: Map<String, String>,
        ratingSettings: RatingSettings,
        hasSavedRating: Boolean,
    ): List<StrengthDetailService> {
        val result = mutableListOf<StrengthDetailService>()

        val selected = settingsRepository.selectedServices()
        val warsAccount = serviceAccounts["shogi_wars"]
        val warsRanks = serviceRanks["shogi_wars"].orEmpty()
        if ("shogi_wars" in selected || warsAccount != null || warsRanks.isNotEmpty()) {
            result += StrengthDetailService(
                serviceId = "shogi_wars",
                label = LocalizedStrings.serviceLabel("shogi_wars"),
                accountName = warsAccount,
                rules = LocalizedStrings.warsRules().map { (ruleId, ruleLabel) ->
                    StrengthDetailServiceRule(
                        ruleLabel = ruleLabel,
                        rankLabel = warsRanks[ruleId]?.let { ShogiRank.fromRaw(it)?.toDisplayString() },
                    )
                },
            )
        }

        val lishogiAccount = serviceAccounts["lishogi"]
        val lishogiRating = selected["lishogi"] ?: if (ratingSettings.service == "lishogi" && hasSavedRating && ratingSettings.ratingRaw > 0) {
            ratingSettings.ratingRaw
        } else {
            null
        }
        if ("lishogi" in selected || lishogiAccount != null || lishogiRating != null) {
            result += StrengthDetailService(
                serviceId = "lishogi",
                label = LocalizedStrings.serviceLabel("lishogi"),
                accountName = lishogiAccount,
                ratingText = lishogiRating?.toString(),
            )
        }

        val questAccount = serviceAccounts["shogi_quest"]
        val questRating = selected["shogi_quest"] ?: if (ratingSettings.service == "shogi_quest" && hasSavedRating && ratingSettings.ratingRaw > 0) {
            ratingSettings.ratingRaw
        } else {
            null
        }
        if ("shogi_quest" in selected || questAccount != null || questRating != null) {
            result += StrengthDetailService(
                serviceId = "shogi_quest",
                label = LocalizedStrings.serviceLabel("shogi_quest"),
                accountName = questAccount,
                ratingText = questRating?.toString(),
            )
        }

        val kiouAccount = serviceAccounts["kiou"]
        val kiouRanks = serviceRanks["kiou"].orEmpty()
        if ("kiou" in selected || kiouAccount != null || kiouRanks.isNotEmpty()) {
            result += StrengthDetailService(
                serviceId = "kiou",
                label = LocalizedStrings.serviceLabel("kiou"),
                accountName = kiouAccount,
                rules = LocalizedStrings.kiouRules().map { (ruleId, ruleLabel) ->
                    StrengthDetailServiceRule(
                        ruleLabel = ruleLabel,
                        rankLabel = kiouRanks[ruleId]?.let { ShogiRank.fromRaw(it)?.toDisplayString() },
                    )
                },
            )
        }

        return result
    }

}
