package com.glacialhex.hearth.protocol

/**
 * One line sent by the board, parsed.
 *
 * The course protocol defines `TEMP`, `DOOR`, `ALARM` and `ACK`. The rest are this
 * project's extensions; the board sends them on the BLE link and over USB, and on the
 * HC-05 link only after the app asks for them with `EXT:1`.
 */
sealed interface BoardMessage {
    /** `TEMP:27.5` (°C) */
    data class Temperature(val celsius: Double) : BoardMessage

    /** `DOOR:OPEN` or `DOOR:CLOSED` */
    data class Door(val open: Boolean) : BoardMessage

    /** `ALARM:1` or `ALARM:0` */
    data class Alarm(val on: Boolean) : BoardMessage

    /** `ACK:<command as received>` */
    data class Ack(val command: String) : BoardMessage

    /** `ERR:<command>` */
    data class Refused(val command: String) : BoardMessage

    /** `LAMP:1` (status reply, or SW1 on the board) */
    data class Lamp(val on: Boolean) : BoardMessage

    /** `PLUG:1` (status reply, or SW2 on the board) */
    data class Plug(val on: Boolean) : BoardMessage

    /** `LIMIT:30` (status reply) */
    data class Limit(val celsius: Int) : BoardMessage

    /** `MOTION:1`, PIR sensor */
    data class Motion(val detected: Boolean) : BoardMessage

    /** `LIGHT:64`, ambient light, 0-100 % */
    data class Light(val percent: Int) : BoardMessage

    /** `GAS:12`, gas or smoke level, 0-100 % */
    data class Gas(val percent: Int) : BoardMessage

    /** `GASALARM:1` */
    data class GasAlarm(val on: Boolean) : BoardMessage

    /** `LOCK:1`, servo latch locked */
    data class Lock(val locked: Boolean) : BoardMessage

    /** `OLED:1`, status screen found on I²C */
    data class Display(val present: Boolean) : BoardMessage

    /** `FW:1.1.0` */
    data class Firmware(val version: String) : BoardMessage

    /** `# free text` (USB console only) */
    data class Diagnostic(val text: String) : BoardMessage

    data class Unknown(val line: String) : BoardMessage

    companion object {
        fun parse(raw: String): BoardMessage {
            val line = raw.trim()
            if (line.startsWith("#")) return Diagnostic(line.drop(1).trim())
            val colon = line.indexOf(':')
            if (colon < 0) return Unknown(line)
            val value = line.substring(colon + 1).trim()

            val message = when (line.substring(0, colon).uppercase()) {
                "TEMP" -> decimal(value)?.let(::Temperature)
                "DOOR" -> when (value.uppercase()) {
                    "OPEN" -> Door(open = true)
                    "CLOSED", "CLOSE" -> Door(open = false)
                    else -> null
                }
                "ACK" -> Ack(value.uppercase())
                "ERR" -> Refused(value)
                "ALARM" -> flag(value)?.let(::Alarm)
                "LAMP" -> flag(value)?.let(::Lamp)
                "PLUG" -> flag(value)?.let(::Plug)
                "MOTION" -> flag(value)?.let(::Motion)
                "GASALARM" -> flag(value)?.let(::GasAlarm)
                "LOCK" -> flag(value)?.let(::Lock)
                "OLED" -> flag(value)?.let(::Display)
                "LIMIT" -> integer(value)?.let(::Limit)
                "LIGHT" -> integer(value)?.let { Light(it.coerceIn(0, 100)) }
                "GAS" -> integer(value)?.let { Gas(it.coerceIn(0, 100)) }
                "FW" -> Firmware(value)
                else -> null
            }
            return message ?: Unknown(line)
        }
    }
}

internal fun flag(value: String): Boolean? = when (value) {
    "1" -> true
    "0" -> false
    else -> null
}

private val INTEGER = Regex("[+-]?[0-9]+")
private val DECIMAL = Regex("[+-]?[0-9]+(\\.[0-9]+)?")

/** Plain ASCII digits only: `toIntOrNull` alone would also take other scripts' digits. */
internal fun integer(value: String): Int? =
    if (INTEGER.matches(value)) value.toIntOrNull() else null

/** Checks the shape first: `toDoubleOrNull` alone would also take `NaN`, `1e9` and `27.5f`. */
internal fun decimal(value: String): Double? =
    if (DECIMAL.matches(value)) value.toDoubleOrNull()?.takeIf(Double::isFinite) else null
