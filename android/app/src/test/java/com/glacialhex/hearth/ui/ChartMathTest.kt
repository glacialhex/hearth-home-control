package com.glacialhex.hearth.ui

import com.glacialhex.hearth.model.TemperatureSample
import com.glacialhex.hearth.ui.ChartMath.MINUTE
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartMathTest {
    @Test fun ticksAreRoundAndCoverTheReadings() {
        assertEquals(listOf(24.0, 26.0, 28.0, 30.0), ChartMath.ticks(24.6, 30.0))
        assertEquals(listOf(20.0, 25.0, 30.0, 35.0), ChartMath.ticks(20.0, 34.0))
        for ((low, high) in listOf(25.0 to 25.0, 24.95 to 25.05, -12.3 to 4.0, 0.0 to 95.0)) {
            val ticks = ChartMath.ticks(low, high)
            assertTrue("$ticks for $low..$high", ticks.size in 2..7 && ticks.first() <= low && ticks.last() >= high)
        }
    }

    @Test fun labelsShowDecimalsOnlyWhenTheStepNeedsThem() {
        assertEquals("25", ChartMath.label(25.0, listOf(20.0, 25.0)))
        assertEquals("24.5", ChartMath.label(24.5, listOf(24.0, 24.5)))
    }

    @Test fun aFarAwayLimitDoesNotFlattenTheChart() {
        assertEquals(ChartMath.Values(24.0, 30.0, 30.0), ChartMath.values(listOf(24.0, 25.0), 30.0))
        val far = ChartMath.values(listOf(24.0, 25.0), 900.0)
        assertNull(far.limit)
        assertEquals(25.0, far.high, 0.0)
    }

    @Test fun timeStartsAtTheFirstReadingThenSlides() {
        val window = 5 * MINUTE
        assertEquals(0L..MINUTE, ChartMath.timeRange(first = 30_000, last = MINUTE, window).let { it.first..it.last })
        assertEquals(0L..3 * MINUTE, ChartMath.timeRange(first = 0, last = 3 * MINUTE, window))
        assertEquals(4 * MINUTE..9 * MINUTE, ChartMath.timeRange(first = 0, last = 9 * MINUTE, window))
    }

    @Test fun minuteMarksStayFew() {
        assertEquals(listOf(MINUTE, 2 * MINUTE), ChartMath.minuteMarks(1L..2 * MINUTE + 5, 5 * MINUTE))
        for (window in listOf(5L, 15L, 30L)) {
            val marks = ChartMath.minuteMarks(7L..window * MINUTE + 7, window * MINUTE)
            assertTrue("$window min: ${marks.size} marks", marks.size in 3..6)
        }
    }

    @Test fun aPauseInTheReadingsLeavesAGap() {
        val samples = listOf(0L, 1_000L, 2_000L, 40_000L, 41_000L).map { TemperatureSample(it, 25.0) }
        assertEquals(listOf(3, 2), ChartMath.runs(samples).map { it.size })
    }

    @Test fun findsTheReadingUnderTheFinger() {
        val samples = listOf(0L, 1_000L, 2_000L).map { TemperatureSample(it, it / 1_000.0) }
        assertEquals(1.0, ChartMath.nearest(samples, 1_400)!!.celsius, 0.0)
        assertNull(ChartMath.nearest(emptyList(), 0))
    }

    @Test fun writesAgesAndDays() {
        assertEquals("just now", ago(1_000, 1_500))
        assertEquals("45 s ago", ago(0, 45_000))
        assertEquals("3 min ago", ago(0, 200_000))
        assertEquals("2 days ago", ago(0, 180_000_000))
        val today = LocalDate.of(2026, 12, 12)
        assertEquals("Today", dayTitle(today, today))
        assertEquals("Yesterday", dayTitle(today.minusDays(1), today))
        assertEquals("Thursday, 10 December", dayTitle(today.minusDays(2), today))
    }
}
