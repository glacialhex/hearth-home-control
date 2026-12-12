package com.glacialhex.hearth.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class DoorFilter(val label: String) {
    ALL("All"), OPENED("Opened"), CLOSED("Closed");

    fun accepts(event: DoorEvent) = when (this) {
        ALL -> true
        OPENED -> event.isOpen
        CLOSED -> !event.isOpen
    }
}

/** One line of the log. [openFor] is how long the door had been open, for a "closed" event. */
data class DoorEntry(val event: DoorEvent, val openFor: Long?)

data class DoorDay(val date: LocalDate, val entries: List<DoorEntry>)

/** Turns the stored door events into what the log screen shows. Events come newest first. */
object DoorLogbook {
    fun days(events: List<DoorEvent>, filter: DoorFilter, zone: ZoneId = ZoneId.systemDefault()): List<DoorDay> =
        events.mapIndexed { index, event ->
            // The event before this one in time, from the full list: the filter must not
            // change how long the door was open.
            DoorEntry(event, openDuration(event, previous = events.getOrNull(index + 1)))
        }
            .filter { filter.accepts(it.event) }
            .groupBy { dateOf(it.event.time, zone) }
            .map { (date, entries) -> DoorDay(date, entries) }

    private fun openDuration(event: DoorEvent, previous: DoorEvent?): Long? {
        if (event.isOpen || previous == null || !previous.isOpen) return null
        if (previous.isDemo != event.isDemo) return null  // two different doors
        return (event.time - previous.time).takeIf { it >= 0 }
    }

    fun today(events: List<DoorEvent>, now: Long, zone: ZoneId = ZoneId.systemDefault()): List<DoorEvent> {
        val today = dateOf(now, zone)
        return events.filter { dateOf(it.time, zone) == today }
    }

    /** The log as CSV, with ISO 8601 times that carry their UTC offset. */
    fun csv(events: List<DoorEvent>, zone: ZoneId = ZoneId.systemDefault()): String = buildString {
        append("time,event,source\n")
        for (event in events) {
            append(CSV_TIME.format(Instant.ofEpochMilli(event.time).atZone(zone)))
            append(if (event.isOpen) ",opened" else ",closed")
            append(if (event.isDemo) ",demo\n" else ",board\n")
        }
    }

    /** "45 s", "2 min 5 s", "1 h 20 min". */
    fun duration(millis: Long): String {
        val seconds = millis / 1_000
        val (h, m, s) = Triple(seconds / 3_600, seconds / 60 % 60, seconds % 60)
        return when {
            h > 0 -> if (m > 0) "$h h $m min" else "$h h"
            m > 0 -> if (s > 0) "$m min $s s" else "$m min"
            else -> "$s s"
        }
    }

    private fun dateOf(time: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()

    private val CSV_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.ROOT)
}
