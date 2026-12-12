package com.glacialhex.hearth.ui

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

/** Clock times in the phone's 12- or 24-hour style. */
class TimeFormat(use24Hour: Boolean, private val zone: ZoneId = ZoneId.systemDefault()) {
    private val short = DateTimeFormatter.ofPattern(if (use24Hour) "HH:mm" else "h:mm a", Locale.US)
    private val long = DateTimeFormatter.ofPattern(if (use24Hour) "HH:mm:ss" else "h:mm:ss a", Locale.US)
    private val axis = DateTimeFormatter.ofPattern(if (use24Hour) "HH:mm" else "h:mm", Locale.US)
    private val stamp = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)

    fun short(time: Long): String = short.format(at(time))
    fun withSeconds(time: Long): String = long.format(at(time))
    fun axis(time: Long): String = axis.format(at(time))

    /** For the console: always 24-hour, so the columns line up. */
    fun stamp(time: Long): String = stamp.format(at(time))

    private fun at(time: Long) = Instant.ofEpochMilli(time).atZone(zone)
}

@Composable
fun rememberTimeFormat(): TimeFormat {
    val context = LocalContext.current
    return remember(context) { TimeFormat(DateFormat.is24HourFormat(context)) }
}

/** The current time, refreshed every second while on screen. */
@Composable
fun rememberNow(): State<Long> = produceState(System.currentTimeMillis()) {
    while (true) {
        delay(1_000)
        value = System.currentTimeMillis()
    }
}

/** "just now", "12 s ago", "5 min ago", "3 h ago", "2 days ago". */
fun ago(time: Long, now: Long): String {
    val seconds = ((now - time) / 1_000).coerceAtLeast(0)
    return when {
        seconds < 2 -> "just now"
        seconds < 60 -> "$seconds s ago"
        seconds < 3_600 -> "${seconds / 60} min ago"
        seconds < 86_400 -> "${seconds / 3_600} h ago"
        seconds < 172_800 -> "1 day ago"
        else -> "${seconds / 86_400} days ago"
    }
}

/** "Today", "Yesterday", or "Friday, 11 December". */
fun dayTitle(day: LocalDate, today: LocalDate): String = when (day) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    else -> DAY.format(day)
}

private val DAY = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.US)
