package com.glacialhex.hearth.link

import com.glacialhex.hearth.link.UartProfile.shortUuid
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UartProfileTest {
    private fun characteristic(
        service: UUID, uuid: UUID, notify: Boolean = false, write: Boolean = false, writeNoResponse: Boolean = false,
    ) = SerialCharacteristic(service, uuid, notify, canIndicate = false, write, writeNoResponse)

    private val deviceName = characteristic(shortUuid("1800"), shortUuid("2A00"), write = true)
    private val battery = characteristic(shortUuid("180F"), shortUuid("2A19"), notify = true)

    @Test fun hm10UsesOneCharacteristicBothWays() {
        val ffe1 = characteristic(UartProfile.HM10_SERVICE, shortUuid("FFE1"), notify = true, write = true, writeNoResponse = true)
        assertEquals(SerialPair(ffe1, ffe1), UartProfile.find(listOf(deviceName, battery, ffe1)))
    }

    @Test fun clonesMaySplitReadingAndWriting() {
        val ffe1 = characteristic(UartProfile.HM10_SERVICE, shortUuid("FFE1"), notify = true)
        val ffe2 = characteristic(UartProfile.HM10_SERVICE, shortUuid("FFE2"), write = true)
        assertEquals(SerialPair(ffe1, ffe2), UartProfile.find(listOf(ffe1, ffe2)))
    }

    @Test fun nordicUartIsPickedByItsUuids() {
        val rx = characteristic(UartProfile.NUS_SERVICE, UartProfile.NUS_WRITE, write = true, writeNoResponse = true)
        val tx = characteristic(UartProfile.NUS_SERVICE, UartProfile.NUS_NOTIFY, notify = true)
        assertEquals(SerialPair(tx, rx), UartProfile.find(listOf(deviceName, rx, tx)))
    }

    @Test fun anUnknownSerialServiceStillWorks() {
        val vendor = characteristic(shortUuid("FFF0"), shortUuid("FFF1"), notify = true, writeNoResponse = true)
        assertEquals(SerialPair(vendor, vendor), UartProfile.find(listOf(battery, vendor)))
    }

    @Test fun otherDevicesAreTurnedDown() {
        assertNull(UartProfile.find(listOf(deviceName, battery)))
        assertNull(UartProfile.find(emptyList()))
    }

    @Test fun boardsAreRecognisedByNameOrService() {
        assertTrue(UartProfile.looksLikeBleBoard("Hearth Bridge", emptyList()))
        assertTrue(UartProfile.looksLikeBleBoard("HMSoft", emptyList()))
        assertTrue(UartProfile.looksLikeBleBoard("Thing", listOf(UartProfile.NUS_SERVICE)))
        assertFalse(UartProfile.looksLikeBleBoard("Living room TV", emptyList()))
        assertTrue(UartProfile.looksLikeClassicBoard("HC-05"))
        assertFalse(UartProfile.looksLikeClassicBoard("Headphones"))
    }
}
