package com.glacialhex.hearth

import com.glacialhex.hearth.link.BoardLink
import com.glacialhex.hearth.link.LinkStatus
import com.glacialhex.hearth.model.AlertSettings
import com.glacialhex.hearth.model.TemperatureUnit

/** A link the test drives by hand. */
class FakeLink : BoardLink {
    override var status: LinkStatus = LinkStatus.Disconnected
        set(value) {
            field = value
            listener?.onStatus(value)
        }
    override var listener: BoardLink.Listener? = null
    val sent = mutableListOf<String>()

    override fun start() = Unit
    override fun send(line: String) {
        sent += line
    }
    override fun disconnect() {
        status = LinkStatus.Disconnected
    }

    fun connect() {
        status = LinkStatus.Connected("Test board")
    }

    /** Lines arriving from the board. */
    fun board(vararg lines: String) = lines.forEach { listener?.onLine(it) }
}

class FakeSettings(
    override var unit: TemperatureUnit = TemperatureUnit.CELSIUS,
    override var temperatureAlerts: Boolean = true,
    override var gasAlerts: Boolean = true,
    override var doorAlerts: Boolean = false,
) : AlertSettings
