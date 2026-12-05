package dev.miyado.shogisupplement.ui.strength

import dev.miyado.shogisupplement.strength.StrengthEstimator
import dev.miyado.shogisupplement.strength.StrengthNorm
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.minus
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant
import kotlin.math.abs

internal fun analysisDay(seconds: Long, zone: TimeZone): Int =
    Instant.fromEpochSeconds(seconds).toLocalDateTime(zone).date.toEpochDays().toInt()

internal data class TrendSample(val day: Int, val rating: Int, val moves: Int, val counts: TrendCounts = TrendCounts())

data class TrendCounts(val blunders: Int = 0, val matched: Int = 0, val sampled: Int = 0)

internal enum class TrendPeriod {
    WEEK, MONTH, QUARTER, YEAR, ALL;

    fun firstDay(lastDay: Int): Int = when (this) {
        WEEK -> lastDay - 6
        MONTH -> lastDay - 29
        QUARTER -> lastDay - 89
        YEAR -> LocalDate.fromEpochDays(lastDay.toLong()).minus(1, DateTimeUnit.YEAR).toEpochDays().toInt() + 1
        ALL -> Int.MIN_VALUE
    }
}

internal fun trendYear(day: Int): Int = LocalDate.fromEpochDays(day.toLong()).year

internal fun List<StrengthTrendPoint>.inPeriod(period: TrendPeriod): List<StrengthTrendPoint> {
    if (isEmpty() || period == TrendPeriod.ALL) return this
    val start = period.firstDay(last().day)
    return takeLastWhile { it.day >= start }
}

private fun dayLabel(day: Int): String {
    val date = LocalDate.fromEpochDays(day.toLong())
    return "${date.month.ordinal + 1}/${date.day}"
}

internal fun movingAverage(samples: List<TrendSample>, firstDay: Int): List<StrengthTrendPoint> {
    val byDay = samples.groupBy { it.day }
    return byDay.keys.filter { it >= firstDay }.sorted().map { day ->
        val start = day - 6
        val window = (start..day).flatMap { byDay[it].orEmpty() }
        val moves = window.sumOf { it.moves }
        val estimate = StrengthEstimator.aggregate(window.map { it.rating }, moves)
        StrengthTrendPoint(
            gameId = null,
            dateLabel = dayLabel(day),
            deviation = window.sumOf { StrengthNorm.deviationScore(it.rating) } / window.size,
            deviationWidth = StrengthNorm.deviationWidth(estimate.errorMargin),
            day = day,
            counts = TrendCounts(
                blunders = window.sumOf { it.counts.blunders },
                matched = window.sumOf { it.counts.matched },
                sampled = window.sumOf { it.counts.sampled },
            ),
        )
    }
}

internal fun trendPositions(trend: List<StrengthTrendPoint>): List<Float> {
    if (trend.size <= 1) return trend.map { 0.5f }
    val days = trend.mapIndexed { index, point -> if (point.gameId == null) point.day else index }
    return days.map { (it - days.first()).toFloat() / (days.last() - days.first()) }
}

internal fun closestDay(positions: List<Float>, fraction: Float): Int =
    positions.indices.minBy { abs(positions[it] - fraction) }
