package com.glacialhex.hearth.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.glacialhex.hearth.model.TemperatureSample
import com.glacialhex.hearth.model.TemperatureUnit

/** The small chart on the Home screen: the shape of the last minutes, without axes. */
@Composable
fun MiniChart(
    samples: List<TemperatureSample>,
    limit: Int?,
    unit: TemperatureUnit,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val limitColor = MaterialTheme.hearth.alarm
    Canvas(modifier) {
        val last = samples.lastOrNull() ?: return@Canvas
        val values = ChartMath.values(samples.map { unit.convert(it.celsius) }, limit?.let { unit.convert(it.toDouble()) })
        val plot = Plot(
            Rect(0f, 2.dp.toPx(), size.width, size.height),
            ChartMath.timeRange(samples.first().time, last.time, window = 5 * ChartMath.MINUTE),
            values.low - 1..values.high + 1,
        )
        drawReadings(plot, samples, unit, color, width = 2.2f)
        if (values.limit != null) drawLimit(plot, values.limit, limitColor.copy(alpha = 0.75f))
    }
}

/** The chart on the Temperature screen. Touch or drag across it to read a value. */
@Composable
fun TemperatureChart(
    samples: List<TemperatureSample>,
    window: Long,
    limit: Int?,
    unit: TemperatureUnit,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val time = rememberTimeFormat()
    val limitColor = MaterialTheme.hearth.alarm
    val ink = MaterialTheme.colorScheme.onSurface
    val mutedInk = MaterialTheme.colorScheme.onSurfaceVariant
    val grid = MaterialTheme.colorScheme.outlineVariant
    val bubble = MaterialTheme.colorScheme.surfaceContainerHighest
    val labels = MaterialTheme.typography.labelSmall.tabular
    var touched by remember { mutableStateOf<Float?>(null) }
    var plotted by remember { mutableStateOf<Plot?>(null) }
    val current by rememberUpdatedState(samples)

    val gestures = Modifier
        .pointerInput(Unit) {
            detectTapGestures(onPress = { at ->
                touched = at.x
                tryAwaitRelease()
                touched = null
            })
        }
        .pointerInput(Unit) {
            detectHorizontalDragGestures(
                onDragStart = { touched = it.x },
                onDragEnd = { touched = null },
                onDragCancel = { touched = null },
            ) { change, _ -> touched = change.position.x }
        }

    Canvas(modifier.then(gestures).clearAndSetSemantics { contentDescription = "Temperature chart" }) {
        val last = samples.lastOrNull() ?: return@Canvas
        val values = ChartMath.values(samples.map { unit.convert(it.celsius) }, limit?.let { unit.convert(it.toDouble()) })
        val ticks = ChartMath.ticks(values.low, values.high)
        val tickLabels = ticks.map { measurer.measure(ChartMath.label(it, ticks), labels.copy(color = mutedInk)) }
        val rightEdge = size.width - tickLabels.maxOf { it.size.width } - 8.dp.toPx()
        val plot = Plot(
            Rect(0f, 8.dp.toPx(), rightEdge, size.height - 24.dp.toPx()),
            ChartMath.timeRange(samples.first().time, last.time, window),
            ticks.first()..ticks.last(),
        )
        plotted = plot

        // Grid: solid lines for the values, labels outside the plot.
        ticks.forEachIndexed { i, value ->
            val y = plot.y(value)
            drawLine(grid, Offset(0f, y), Offset(rightEdge, y), 1.dp.toPx())
            val text = tickLabels[i]
            drawText(text, topLeft = Offset(size.width - text.size.width, y - text.size.height / 2f))
        }
        for (minute in ChartMath.minuteMarks(plot.time, window)) {
            val text = measurer.measure(time.axis(minute), labels.copy(color = mutedInk))
            val x = plot.x(minute)
            if (x - text.size.width / 2f < 0 || x + text.size.width / 2f > size.width) continue
            drawLine(grid, Offset(x, plot.area.bottom), Offset(x, plot.area.bottom + 4.dp.toPx()), 1.dp.toPx())
            drawText(text, topLeft = Offset(x - text.size.width / 2f, plot.area.bottom + 6.dp.toPx()))
        }

        drawReadings(plot, samples, unit, color, width = 2.4f)
        if (values.limit != null) {
            drawLimit(plot, values.limit, limitColor)
            val text = measurer.measure("Limit", labels.copy(color = limitColor, fontWeight = FontWeight.SemiBold))
            drawText(text, topLeft = Offset(0f, plot.y(values.limit) - text.size.height - 2.dp.toPx()))
        }

        touched?.let { x ->
            val sample = ChartMath.nearest(current, plot.timeAt(x)) ?: return@let
            val label = "${unit.format(sample.celsius, withUnit = true)}  ${time.withSeconds(sample.time)}"
            drawReadout(plot, sample, unit, color, ink, bubble, label, measurer, labels)
        }
    }
}

/** Maps times and values to points on the canvas. */
private class Plot(val area: Rect, val time: LongRange, val value: ClosedFloatingPointRange<Double>) {
    fun x(at: Long): Float = area.left + area.width * ((at - time.first).toFloat() / (time.last - time.first))
    fun y(at: Double): Float =
        area.bottom - area.height * ((at - value.start) / (value.endInclusive - value.start)).toFloat()
    fun timeAt(x: Float): Long =
        time.first + ((x - area.left) / area.width * (time.last - time.first)).toLong()
}

/** The readings as a line over a fading fill. A pause in the readings leaves a gap. */
private fun DrawScope.drawReadings(
    plot: Plot, samples: List<TemperatureSample>, unit: TemperatureUnit, color: Color, width: Float,
) {
    val fill = Brush.verticalGradient(
        listOf(color.copy(alpha = 0.30f), color.copy(alpha = 0f)), startY = plot.area.top, endY = plot.area.bottom,
    )
    for (run in ChartMath.runs(samples)) {
        val line = Path()
        run.forEachIndexed { i, sample ->
            val x = plot.x(sample.time)
            val y = plot.y(unit.convert(sample.celsius))
            if (i == 0) line.moveTo(x, y) else line.lineTo(x, y)
        }
        val shade = Path().apply {
            addPath(line)
            lineTo(plot.x(run.last().time), plot.area.bottom)
            lineTo(plot.x(run.first().time), plot.area.bottom)
            close()
        }
        drawPath(shade, fill)
        drawPath(line, color, style = Stroke(width.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

private fun DrawScope.drawLimit(plot: Plot, limit: Double, color: Color) {
    val y = plot.y(limit)
    val dashes = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
    drawLine(color, Offset(plot.area.left, y), Offset(plot.area.right, y), 1.4.dp.toPx(), pathEffect = dashes)
}

private fun DrawScope.drawReadout(
    plot: Plot, sample: TemperatureSample, unit: TemperatureUnit, color: Color, ink: Color, bubble: Color,
    label: String, measurer: TextMeasurer, style: TextStyle,
) {
    val x = plot.x(sample.time)
    val y = plot.y(unit.convert(sample.celsius))
    drawLine(ink.copy(alpha = 0.5f), Offset(x, plot.area.top), Offset(x, plot.area.bottom), 1.dp.toPx())
    drawCircle(bubble, 7.dp.toPx(), Offset(x, y))
    drawCircle(color, 5.dp.toPx(), Offset(x, y))
    val text = measurer.measure(label, style.copy(color = ink, fontWeight = FontWeight.SemiBold))
    val box = Size(text.size.width + 16.dp.toPx(), text.size.height + 10.dp.toPx())
    val left = (x - box.width / 2).coerceIn(plot.area.left, maxOf(plot.area.left, plot.area.right - box.width))
    drawRoundRect(bubble, Offset(left, 0f), box, CornerRadius(8.dp.toPx()))
    drawText(text, topLeft = Offset(left + 8.dp.toPx(), 5.dp.toPx()))
}
