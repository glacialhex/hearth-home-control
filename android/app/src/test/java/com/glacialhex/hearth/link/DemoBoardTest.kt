package com.glacialhex.hearth.link

import com.glacialhex.hearth.FakeSettings
import com.glacialhex.hearth.model.DoorEvent
import com.glacialhex.hearth.model.HomeStore
import com.glacialhex.hearth.protocol.BoardMessage
import kotlin.random.Random
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DemoBoardTest {
    private val lines = mutableListOf<String>()

    /** A started, connected demo board on virtual time. */
    private fun demoTest(test: suspend TestScope.(DemoBoard) -> Unit) = runTest {
        val demo = DemoBoard(backgroundScope, clock = { currentTime }, random = Random(1))
        demo.listener = object : BoardLink.Listener {
            override fun onLine(line: String) { lines += line }
            override fun onStatus(status: LinkStatus) = Unit
        }
        demo.start()
        advanceTimeBy(601)
        assertTrue(demo.status.isConnected)
        test(demo)
    }

    @Test fun answersStatusLikeTheFirmware() = demoTest { demo ->
        demo.send("status?")
        advanceTimeBy(200)
        assertEquals(
            listOf("ACK", "LAMP", "PLUG", "DOOR", "TEMP", "ALARM", "LIMIT", "MOTION", "LIGHT", "GAS", "GASALARM", "LOCK", "OLED", "FW"),
            lines.map { it.substringBefore(':') },
        )
        assertTrue("LIMIT:30" in lines)
        assertTrue(lines.none { BoardMessage.parse(it) is BoardMessage.Unknown })
    }

    @Test fun answersInTheOrderAsked() = demoTest { demo ->
        repeat(5) { demo.send("LAMP:1"); demo.send("LAMP:0") }
        advanceTimeBy(1_500)
        assertEquals(List(5) { listOf("ACK:LAMP:1", "ACK:LAMP:0") }.flatten(), lines.filter { it.startsWith("ACK") })
    }

    @Test fun refusesWhatTheFirmwareRefuses() = demoTest { demo ->
        demo.toggleDoor()  // open
        listOf("LOCK:1", "LAMP:2", "LIMIT:1000", "HELLO").forEach(demo::send)
        advanceTimeBy(800)
        assertEquals(listOf("ERR:LOCK:1", "ERR:LAMP:2", "ERR:LIMIT:1000", "ERR:HELLO"), lines.filter { it.startsWith("ERR") })
    }

    @Test fun openingTheDoorReleasesTheLatch() = demoTest { demo ->
        demo.send("LOCK:1")
        advanceTimeBy(200)
        lines.clear()
        demo.toggleDoor()
        assertEquals(listOf("LOCK:0", "DOOR:OPEN"), lines)
    }

    @Test fun heatingTheRoomRaisesAndClearsTheAlarm() = demoTest { demo ->
        demo.heatRoom()
        advanceTimeBy(30_000)
        assertTrue("ALARM:1" in lines)
        assertFalse("ALARM:0" in lines)
        advanceTimeBy(120_000)
        assertTrue("ALARM:0" in lines)
    }

    @Test fun aGasLeakRaisesAndClearsTheAlarm() = demoTest { demo ->
        demo.leakGas()
        advanceTimeBy(60_000)
        assertEquals(listOf("GASALARM:1", "GASALARM:0"), lines.filter { it.startsWith("GASALARM") })
    }

    @Test fun reportsTemperatureEverySecond() = demoTest {
        advanceTimeBy(10_000)
        assertEquals(10, lines.count { it.startsWith("TEMP:") })
    }

    @Test fun formatsNegativeTenths() {
        assertEquals("-0.5", DemoBoard.formatTenths(-5))
        assertEquals("24.6", DemoBoard.formatTenths(246))
    }

    /** The whole app model against the demo board: no unconfirmed commands, real door events. */
    @Test fun theStoreWorksWithTheDemoBoard() = runTest {
        val events = mutableListOf<DoorEvent>()
        val store = HomeStore(backgroundScope, FakeSettings(), events::add, clock = { currentTime })
        store.attach(DemoBoard(backgroundScope, clock = { currentTime }, random = Random(2)), LinkKind.DEMO)
        advanceTimeBy(2_000)
        assertEquals(true, store.state.value.plug)
        store.setPlug(false)
        advanceTimeBy(500)
        assertEquals(false, store.state.value.plug)
        assertTrue(store.state.value.pending.isEmpty())
        assertTrue(store.state.value.hasExtras)
        advanceTimeBy(60_000)
        assertTrue(events.isNotEmpty() && events.first().isOpen && events.all { it.isDemo })
    }
}
