package com.glacialhex.hearth.model

import com.glacialhex.hearth.FakeLink
import com.glacialhex.hearth.FakeSettings
import com.glacialhex.hearth.link.LinkKind
import com.glacialhex.hearth.link.LinkStatus
import com.glacialhex.hearth.model.HomeStore.Outcome
import com.glacialhex.hearth.protocol.BoardCommand
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeStoreTest {
    private val link = FakeLink()
    private val settings = FakeSettings()
    private val doorEvents = mutableListOf<DoorEvent>()
    private val alerts = mutableListOf<HomeAlert>()

    /** A store connected to the hand-driven link, on virtual time. */
    private fun storeTest(kind: LinkKind = LinkKind.BLE, test: suspend TestScope.(HomeStore) -> Unit) = runTest {
        val store = HomeStore(backgroundScope, settings, doorEvents::add, alerts::add, clock = { currentTime })
        store.attach(link, kind)
        link.connect()
        test(store)
    }

    private val HomeStore.now get() = state.value

    // Connecting

    @Test fun startsTheConversationOnConnect() = storeTest {
        assertEquals(listOf("", "EXT:1", "STATUS?"), link.sent)
    }

    @Test fun switchingLinksForgetsTheOldBoard() = storeTest { store ->
        link.board("TEMP:25.0", "LAMP:1", "MOTION:1")
        val other = FakeLink()
        store.attach(other, LinkKind.CLASSIC)
        assertNull(store.now.lamp)
        assertNull(store.now.temperature)
        assertFalse(store.now.hasExtras)
        assertTrue(store.history.value.isEmpty())
        link.board("LAMP:1")  // the old link is no longer listened to
        assertNull(store.now.lamp)
    }

    @Test fun commandsNeedAConnection() = storeTest { store ->
        link.status = LinkStatus.Disconnected
        link.sent.clear()
        store.setLamp(true)
        store.sendRaw("HELLO")
        assertTrue(link.sent.isEmpty())
        assertTrue(store.now.pending.isEmpty())
        assertNotNull(store.now.notice)
    }

    // Door log

    @Test fun logsOnlyRealDoorChanges() = storeTest { store ->
        link.board("ACK:STATUS?", "DOOR:CLOSED")  // first state: not an event
        link.board("DOOR:CLOSED")                 // same state again: not an event
        link.board("DOOR:OPEN", "DOOR:CLOSED")    // two real changes
        assertEquals(listOf(true, false), doorEvents.map { it.isOpen })
        assertEquals(false, store.now.doorOpen)
        assertEquals(2, store.now.doorEventCount)
        assertTrue(doorEvents.none { it.isDemo })
    }

    @Test fun reconnectingDoesNotLogTheStatusReply() = storeTest {
        link.board("DOOR:CLOSED")
        link.status = LinkStatus.Connecting("Test board")
        link.connect()
        link.board("ACK:STATUS?", "DOOR:OPEN")    // changed while away: time unknown
        assertTrue(doorEvents.isEmpty())
        link.board("DOOR:CLOSED")                 // a real change after that
        assertEquals(listOf(false), doorEvents.map { it.isOpen })
    }

    @Test fun demoEventsAreMarked() = storeTest(LinkKind.DEMO) {
        link.board("DOOR:CLOSED", "DOOR:OPEN")
        assertTrue(doorEvents.single().isDemo)
    }

    @Test fun doorAlertsAreOffUntilAskedFor() = storeTest {
        link.board("DOOR:CLOSED", "DOOR:OPEN", "DOOR:CLOSED")
        assertTrue(alerts.isEmpty())
        settings.doorAlerts = true
        link.board("DOOR:OPEN", "DOOR:CLOSED")
        assertEquals(listOf(HomeAlert.Kind.DOOR), alerts.map { it.kind })
    }

    // Commands and ACKs

    @Test fun commandsWaitForTheirAck() = storeTest { store ->
        link.board("LAMP:0")
        store.setLamp(true)
        assertEquals("LAMP:1", link.sent.last())
        assertEquals(true, store.now.shownLamp)   // shown at once
        assertEquals(false, store.now.lamp)       // not confirmed yet
        link.board("ACK:LAMP:1")
        assertEquals(true, store.now.lamp)
        assertTrue(store.now.pending.isEmpty())
        advanceTimeBy(HomeStore.ACK_TIMEOUT + 1)
        assertNull(store.now.notice)              // the timer went away with the ACK
    }

    @Test fun aLostCommandIsReportedAfterThreeSeconds() = storeTest { store ->
        link.board("LAMP:0")
        store.setLamp(true)
        advanceTimeBy(HomeStore.ACK_TIMEOUT - 1)
        assertEquals(true, store.now.shownLamp)
        assertNull(store.now.notice)
        advanceTimeBy(2)
        assertEquals(false, store.now.shownLamp)  // back to what the board last said
        assertEquals("The board didn't confirm LAMP:1.", store.now.notice?.text)
        advanceTimeBy(4_000)
        assertNull(store.now.notice)              // notices clear themselves
    }

    @Test fun aNewerCommandReplacesAnOlderOne() = storeTest { store ->
        store.setLamp(true)
        store.setLamp(false)
        link.board("ACK:LAMP:1")
        assertEquals(false, store.now.shownLamp)  // still waiting for LAMP:0
        link.board("ACK:LAMP:0")
        assertEquals(false, store.now.lamp)
        assertTrue(store.now.pending.isEmpty())
    }

    @Test fun anOldReportDoesNotUndoAPendingSwitch() = storeTest { store ->
        store.setPlug(true)
        link.board("PLUG:0")                      // sent before the board read the command
        assertEquals(true, store.now.shownPlug)
        link.board("ACK:PLUG:1")
        assertEquals(true, store.now.plug)
    }

    @Test fun ackFromAnotherPhoneUpdatesState() = storeTest { store ->
        link.board("PLUG:0")
        link.board("ACK:PLUG:1")                  // someone else switched it
        assertEquals(true, store.now.plug)
        assertTrue(store.now.pending.isEmpty())
    }

    @Test fun refusedLockClearsPending() = storeTest { store ->
        store.setLock(true)
        link.board("ERR:LOCK:1")
        assertTrue(store.now.pending.isEmpty())
        assertNotNull(store.now.notice)
    }

    @Test fun lockingAnOpenDoorIsNotEvenSent() = storeTest { store ->
        link.board("DOOR:OPEN")
        store.setLock(true)
        assertFalse("LOCK:1" in link.sent)
        assertNotNull(store.now.notice)
    }

    @Test fun oldFirmwareRefusingExtIsHarmless() = storeTest { store ->
        link.board("ERR:EXT:1")
        assertNull(store.now.notice)
    }

    @Test fun disconnectingDropsPendingCommands() = storeTest { store ->
        store.setLamp(true)
        link.status = LinkStatus.Connecting("Test board")
        assertTrue(store.now.pending.isEmpty())
        advanceTimeBy(HomeStore.ACK_TIMEOUT + 1)
        assertNull(store.now.notice)
    }

    @Test fun consoleCommandsAreTrackedAndUnknownOnesPassThrough() = storeTest { store ->
        store.sendRaw(" limit:28 ")
        assertEquals("LIMIT:28", link.sent.last())
        assertTrue(BoardCommand.LIMIT in store.now.pending)
        store.sendRaw("hello")
        assertEquals("hello", link.sent.last())
        link.board("ERR:HELLO")
        assertEquals(listOf("LIMIT:28", "hello", "ERR:HELLO"), store.console.value.takeLast(3).map { it.text })
    }

    // Alarms

    @Test fun alarmRaisesAlertOnceAndTracksState() = storeTest { store ->
        link.board("LIMIT:30", "TEMP:30.0", "ALARM:0")
        assertFalse(store.now.alarm)
        link.board("TEMP:30.1", "ALARM:1", "TEMP:30.4", "ALARM:1")
        assertTrue(store.now.alarm)
        assertEquals(1, store.now.alarmCount)
        assertEquals(30.1, store.now.alarmAlert!!, 0.0)
        assertEquals("The room is at 30.1 °C (limit 30 °C).", alerts.single().text)
        link.board("TEMP:30.0", "ALARM:0")
        assertFalse(store.now.alarm)
        assertEquals(4, store.history.value.size)
    }

    @Test fun alertsUseTheChosenUnitAndCanBeTurnedOff() = storeTest {
        settings.unit = TemperatureUnit.FAHRENHEIT
        link.board("LIMIT:30", "TEMP:31.0", "ALARM:1", "ALARM:0")
        assertEquals("The room is at 87.8 °F (limit 86 °F).", alerts.single().text)
        settings.temperatureAlerts = false
        link.board("ALARM:1")
        assertEquals(1, alerts.size)
    }

    @Test fun gasAlarmAlertsOnce() = storeTest { store ->
        link.board("GAS:44", "GASALARM:1", "GAS:60", "GASALARM:1")
        assertTrue(store.now.gasAlarm)
        assertEquals("The gas sensor reads 44 %. Air the room.", alerts.single().text)
    }

    // Readings

    @Test fun extrasAppearOnlyWhenReported() = storeTest { store ->
        link.board("TEMP:25.0", "DOOR:CLOSED", "LAMP:0")
        assertFalse(store.now.hasExtras)
        link.board("MOTION:0")
        assertTrue(store.now.hasExtras)
    }

    @Test fun historyKeepsThirtyMinutes() = storeTest { store ->
        link.board("TEMP:20.0")
        advanceTimeBy(HomeStore.HISTORY_WINDOW)
        link.board("TEMP:21.0")
        assertEquals(2, store.history.value.size)
        advanceTimeBy(1_000)
        link.board("TEMP:22.0")
        assertEquals(listOf(21.0, 22.0), store.history.value.map { it.celsius })
    }

    // perform(): send, then wait for ACK or ERR

    @Test fun ackConfirms() = storeTest { store ->
        val result = async { store.perform(BoardCommand.Lamp(true)) }
        runCurrent()
        link.board("ACK:LAMP:1")
        assertEquals(Outcome.CONFIRMED, result.await())
        assertEquals(true, store.now.lamp)
    }

    @Test fun errRefuses() = storeTest { store ->
        link.board("DOOR:OPEN")
        val result = async { store.perform(BoardCommand.Lock(true)) }
        runCurrent()
        link.board("ERR:LOCK:1")
        assertEquals(Outcome.REFUSED, result.await())
    }

    @Test fun ackForAnotherValueDoesNotConfirm() = storeTest { store ->
        val result = async { store.perform(BoardCommand.Plug(true)) }
        runCurrent()
        link.board("ACK:PLUG:0")                  // another phone switched it off
        runCurrent()
        assertFalse(result.isCompleted)
        link.board("ACK:PLUG:1")
        assertEquals(Outcome.CONFIRMED, result.await())
        assertEquals(true, store.now.plug)
    }

    @Test fun disconnectEndsTheWait() = storeTest { store ->
        val result = async { store.perform(BoardCommand.Limit(30)) }
        runCurrent()
        link.status = LinkStatus.Disconnected
        assertEquals(Outcome.NOT_CONNECTED, result.await())
    }

    @Test fun notConnectedReturnsAtOnce() = storeTest { store ->
        link.status = LinkStatus.Disconnected
        assertEquals(Outcome.NOT_CONNECTED, store.perform(BoardCommand.Lamp(true)))
        assertFalse("LAMP:1" in link.sent)
    }

    @Test fun silenceTimesOut() = storeTest { store ->
        assertEquals(Outcome.TIMED_OUT, store.perform(BoardCommand.Lamp(false)))
        assertEquals(HomeStore.ACK_TIMEOUT, currentTime)
    }
}
