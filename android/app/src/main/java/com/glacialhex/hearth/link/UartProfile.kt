package com.glacialhex.hearth.link

import java.util.UUID

/** What a GATT characteristic can do; only the parts that matter for a serial link. */
data class SerialCharacteristic(
    val service: UUID,
    val uuid: UUID,
    val canNotify: Boolean,
    val canIndicate: Boolean,
    val canWrite: Boolean,
    val canWriteWithoutResponse: Boolean,
)

/** The characteristic to listen to and the one to write to. They may be the same one. */
data class SerialPair(val notify: SerialCharacteristic, val write: SerialCharacteristic)

/**
 * Finds the serial port among a Bluetooth LE device's characteristics.
 *
 * Two families of module are supported:
 *  - HM-10 and its clones (AT-09, MLT-BT05, JDY-08, HC-08...): service FFE0.
 *  - Nordic UART Service (nRF, this repo's ESP32 bridge, Adafruit Bluefruit): 6E400001...
 *
 * Clones differ in which characteristic notifies and which accepts writes, so they are
 * picked by what they can do rather than by fixed UUIDs.
 */
object UartProfile {
    val HM10_SERVICE: UUID = shortUuid("FFE0")
    val NUS_SERVICE: UUID = UUID.fromString("6E400001-B5A3-F393-E0A9-E50E24DCCA9E")
    val NUS_WRITE: UUID = UUID.fromString("6E400002-B5A3-F393-E0A9-E50E24DCCA9E")
    val NUS_NOTIFY: UUID = UUID.fromString("6E400003-B5A3-F393-E0A9-E50E24DCCA9E")

    /** Client Characteristic Configuration: writing it turns notifications on. */
    val CCCD: UUID = shortUuid("2902")

    /** Services every device may have; never a serial port. */
    private val STANDARD = setOf("1800", "1801", "180A", "180F").map(::shortUuid).toSet()

    private val BLE_NAME_HINTS =
        listOf("HM", "BT05", "BT-05", "JDY", "AT-09", "HC-08", "CC41", "HEARTH", "MLT", "BLE")
    private val CLASSIC_NAME_HINTS = listOf("HC-05", "HC05", "HC-06", "HC06", "LINVOR", "HEARTH", "SPP")

    /** A 16-bit Bluetooth SIG UUID in its full form. */
    fun shortUuid(hex: String): UUID = UUID.fromString("0000$hex-0000-1000-8000-00805F9B34FB")

    /** The serial port, or null when the device doesn't have one. */
    fun find(characteristics: List<SerialCharacteristic>): SerialPair? {
        fun pick(service: UUID): SerialPair? {
            val pool = characteristics.filter { it.service == service }
            val notify = pool.firstOrNull { it.uuid == NUS_NOTIFY }
                ?: pool.firstOrNull { it.canNotify || it.canIndicate }
            val write = pool.firstOrNull { it.uuid == NUS_WRITE }
                ?: pool.firstOrNull { it.canWriteWithoutResponse }
                ?: pool.firstOrNull { it.canWrite }
            return if (notify != null && write != null) SerialPair(notify, write) else null
        }
        val others = characteristics.map { it.service }.distinct() - STANDARD
        return pick(NUS_SERVICE) ?: pick(HM10_SERVICE) ?: others.firstNotNullOfOrNull(::pick)
    }

    /** Guesses from the advertisement whether a BLE device is a board, to list it first. */
    fun looksLikeBleBoard(name: String, services: List<UUID>): Boolean =
        HM10_SERVICE in services || NUS_SERVICE in services || BLE_NAME_HINTS.any { name.uppercase().contains(it) }

    /** Same for Bluetooth Classic, where only the name is known before connecting. */
    fun looksLikeClassicBoard(name: String): Boolean =
        CLASSIC_NAME_HINTS.any { name.uppercase().contains(it) }
}
