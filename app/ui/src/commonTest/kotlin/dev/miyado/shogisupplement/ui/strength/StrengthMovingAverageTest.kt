package dev.miyado.shogisupplement.ui.strength

import dev.miyado.shogisupplement.strength.StrengthNorm
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals

class StrengthMovingAverageTest {
    @Test
    fun includesSixPreviousDaysBeforeDisplayAndWeightsEachGameEqually() {
        val points = movingAverage(listOf(
            TrendSample(-7, 1000, 80),
            TrendSample(-6, 1200, 100, TrendCounts(2, 10, 20)),
            TrendSample(0, 1800, 100),
            TrendSample(0, 1800, 101, TrendCounts(1, 30, 50)),
            TrendSample(1, 1600, 99),
        ), 0)
        assertEquals(2, points.size)
        val first = points.first()
        assertEquals(TrendCounts(3, 40, 70), first.counts)
        assertEquals((StrengthNorm.deviationScore(1200) + 2 * StrengthNorm.deviationScore(1800)) / 3,
            first.deviation, 1e-8)
        assertEquals(StrengthNorm.deviationWidth(280), first.deviationWidth)
        assertEquals(StrengthNorm.deviationWidth(290), points.last().deviationWidth)
    }

    @Test
    fun gapsPreserveSpacingAndTapTargetsWithoutAddingSamples() {
        val points = movingAverage(listOf(12, 0, 3).map { TrendSample(it, 1500, 50, TrendCounts(1, 20, 50)) }, 0)
        val positions = trendPositions(points)
        assertEquals(listOf(0f, 0.25f, 1f), positions)
        assertEquals(1, closestDay(positions, 0.18f))
        assertEquals(2, closestDay(positions, 0.7f))
        assertEquals(50, points.last().counts.sampled)
        assertEquals(listOf(0.5f), trendPositions(points.take(1)))
        assertEquals(emptyList(), movingAverage(emptyList(), 0))
    }

    @Test
    fun localMidnightChangesDay() {
        val zone = TimeZone.of("+09:00")
        assertEquals(0, analysisDay(53999, zone))
        assertEquals(1, analysisDay(54000, zone))
    }

    @Test
    fun periodFiltersCompleteWindowsAndIncludesLatestDay() {
        val days = listOf(-400, -90, -89, -30, -29, -7, -6, 0)
        val points = movingAverage(days.map { TrendSample(it, 1500 + it, 50) }, -400)
        for ((period, size) in TrendPeriod.entries.zip(listOf(2, 4, 6, 7, 8))) {
            assertEquals(points.takeLast(size), points.inPeriod(period))
        }
        assertEquals(1969, trendYear(-1))
        assertEquals(1970, trendYear(0))
        val leapDay = kotlinx.datetime.LocalDate(2024, 2, 29).toEpochDays().toInt()
        assertEquals(kotlinx.datetime.LocalDate(2023, 3, 1).toEpochDays().toInt(),
            TrendPeriod.YEAR.firstDay(leapDay))
    }
}
