package com.glacialhex.hearth.model

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DoorLogbookTest {
    private val cairo = ZoneId.of("Africa/Cairo")

    private fun event(day: Int, time: String, open: Boolean, demo: Boolean = false): DoorEvent {
        val (h, m, s) = time.split(":").map(String::toInt)
        val at = ZonedDateTime.of(2026, 12, day, h, m, s, 0, cairo).toInstant().toEpochMilli()
        return DoorEvent(id = at, time = at, isOpen = open, isDemo = demo)
    }

    /** Newest first, as the database returns them. */
    private val events = listOf(
        event(12, "09:00:10", open = false),
        event(12, "09:00:00", open = true),
        event(12, "00:01:00", open = false),
        event(11, "23:59:00", open = true),
    )

    @Test fun groupsByDayNewestFirst() {
        val days = DoorLogbook.days(events, DoorFilter.ALL, cairo)
        assertEquals(listOf(LocalDate.of(2026, 12, 12), LocalDate.of(2026, 12, 11)), days.map { it.date })
        assertEquals(listOf(3, 1), days.map { it.entries.size })
    }

    @Test fun openDurationsSurviveFilteringAndMidnight() {
        val closed = DoorLogbook.days(events, DoorFilter.CLOSED, cairo).flatMap { it.entries }
        assertEquals(listOf<Long?>(10_000, 120_000), closed.map { it.openFor })
        val opened = DoorLogbook.days(events, DoorFilter.OPENED, cairo).flatMap { it.entries }
        assertEquals(listOf(null, null), opened.map { it.openFor })
    }

    @Test fun demoAndBoardDoorsAreNotMixed() {
        val mixed = listOf(event(12, "10:00:00", open = false), event(12, "09:00:00", open = true, demo = true))
        assertNull(DoorLogbook.days(mixed, DoorFilter.ALL, cairo).single().entries.first().openFor)
    }

    @Test fun countsToday() {
        val now = event(12, "12:00:00", open = true).time
        assertEquals(3, DoorLogbook.today(events, now, cairo).size)
    }

    @Test fun exportsCsv() {
        val csv = DoorLogbook.csv(listOf(events[0], event(11, "08:05:09", open = true, demo = true)), cairo)
        assertEquals(
            "time,event,source\n2026-12-12T09:00:10+02:00,closed,board\n2026-12-11T08:05:09+02:00,opened,demo\n",
            csv,
        )
    }

    @Test fun writesDurations() {
        assertEquals("0 s", DoorLogbook.duration(400))
        assertEquals("45 s", DoorLogbook.duration(45_000))
        assertEquals("2 min 5 s", DoorLogbook.duration(125_000))
        assertEquals("1 h 20 min", DoorLogbook.duration(4_800_000))
        assertEquals("2 h", DoorLogbook.duration(7_200_000))
    }
}
