package dev.miyado.shogisupplement.ui.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class StrengthGaugeRangeTest {
    @Test
    fun parsesStandardScoreAndMargin() {
        val range = assertNotNull(parseStrengthGaugeRange("51 ±25"))
        assertEquals(0.525f, range.centerFraction, 0.001f)
        assertEquals(0.0f, range.lowFraction, 0.001f)
        assertEquals(1.0f, range.highFraction, 0.001f)
    }

    @Test
    fun clampsUpperOverflowWithPlusSuffix() {
        val range = assertNotNull(parseStrengthGaugeRange("77+ ±22"))
        assertEquals(1.0f, range.centerFraction, 0.001f)
        assertEquals(0.625f, range.lowFraction, 0.001f)
        assertEquals(1.0f, range.highFraction, 0.001f)
    }

    @Test
    fun mapsBelowMinimumSuffixToLeftEdge() {
        val range = assertNotNull(parseStrengthGaugeRange("30未満 ±27"))
        assertEquals(0.0f, range.centerFraction, 0.001f)
        assertEquals(0.0f, range.lowFraction, 0.001f)
        assertEquals(0.675f, range.highFraction, 0.001f)
    }

    @Test
    fun parsesScoreWithoutMargin() {
        val range = assertNotNull(parseStrengthGaugeRange("50"))
        assertEquals(0.5f, range.centerFraction, 0.001f)
        assertEquals(0.5f, range.lowFraction, 0.001f)
        assertEquals(0.5f, range.highFraction, 0.001f)
    }

    @Test
    fun returnsNullForNonNumericPlaceholder() {
        assertNull(parseStrengthGaugeRange("データ不足"))
    }
}
