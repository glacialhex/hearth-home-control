package com.glacialhex.hearth.ui

import com.glacialhex.hearth.model.TemperatureSample
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/** The arithmetic behind the temperature charts, apart from the drawing so it can be tested. */
internal object ChartMath {
    const val MINUTE = 60_000L

    /** Readings come every second, so a longer pause means the link was down. */
    private const val GAP = 10_000L

    /** A limit further away than this would flatten the readings into a straight line. */
    private const val LIMIT_REACH = 30.0

    /** The values to fit in, and the limit if it's near enough to draw. */
    data class Values(val low: Double, val high: Double, val limit: Double?)

    fun values(readings: List<Double>, limit: Double?): Values {
        val low = readings.min()
        val high = readings.max()
        val near = limit?.takeIf { it in low - LIMIT_REACH..high + LIMIT_REACH }
        return Values(minOf(low, near ?: low), maxOf(high, near ?: high), near)
    }

    /**
     * The time span to show: up to [window] before the newest reading, but starting no
     * earlier than the first one, so a new connection fills the chart from the start.
     */
    fun timeRange(first: Long, last: Long, window: Long): LongRange =
        minOf(maxOf(first, last - window), last - MINUTE)..last

    /** Round numbers around low..high, about four steps apart: 20, 25, 30, 35. */
    fun ticks(low: Double, high: Double): List<Double> {
        val span = maxOf(high - low, 1.0)
        val rough = span / 4
        val power = 10.0.pow(floor(log10(rough)))
        val step = power * when {
            rough / power <= 1 -> 1.0
            rough / power <= 2 -> 2.0
            rough / power <= 5 -> 5.0
            else -> 10.0
        }
        val start = floor(low / step).toInt()
        val end = maxOf(ceil(high / step).toInt(), start + 1)
        return (start..end).map { it * step }
    }

    /** Tick label with just enough decimals for the step. */
    fun label(value: Double, ticks: List<Double>): String {
        val step = if (ticks.size > 1) ticks[1] - ticks[0] else 1.0
        return String.format(Locale.US, if (step < 1) "%.1f" else "%.0f", value)
    }

    /** Whole minutes in [range], spaced so that at most about six labels are needed. */
    fun minuteMarks(range: LongRange, window: Long): List<Long> {
        val shown = minOf(window, range.last - range.first)
        val step = when {
            shown <= 6 * MINUTE -> 1
            shown <= 15 * MINUTE -> 5
            else -> 10
        } * MINUTE
        val first = (range.first + step - 1) / step * step
        return (first..range.last step step).toList()
    }

    /** Splits the readings where the link was down. */
    fun runs(samples: List<TemperatureSample>): List<List<TemperatureSample>> {
        val runs = mutableListOf<MutableList<TemperatureSample>>()
        for (sample in samples) {
            val run = runs.lastOrNull()
            if (run == null || sample.time - run.last().time > GAP) runs += mutableListOf(sample) else run += sample
        }
        return runs
    }

    fun nearest(samples: List<TemperatureSample>, time: Long): TemperatureSample? =
        samples.minByOrNull { abs(it.time - time) }
}
