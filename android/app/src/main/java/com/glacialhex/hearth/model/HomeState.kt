package com.glacialhex.hearth.model

import com.glacialhex.hearth.link.LinkKind
import com.glacialhex.hearth.link.LinkStatus
import com.glacialhex.hearth.protocol.BoardCommand

/** Everything the screens show: the link, the board's last report, and what's pending. */
data class HomeState(
    val linkKind: LinkKind? = null,
    val status: LinkStatus = LinkStatus.Disconnected,
    /** Bluetooth signal strength in dBm, when the link can measure it. */
    val signal: Int? = null,

    // The board's last reported values; null until it reports them.
    val lamp: Boolean? = null,
    val plug: Boolean? = null,
    val doorOpen: Boolean? = null,
    val temperature: Double? = null,
    val alarm: Boolean = false,
    val limit: Int? = null,
    val motion: Boolean? = null,
    val lastMotion: Long? = null,
    val light: Int? = null,
    val gas: Int? = null,
    val gasAlarm: Boolean = false,
    val lock: Boolean? = null,
    val hasDisplay: Boolean = false,
    val firmware: String? = null,

    /** Commands sent and not yet confirmed, by setting (LAMP, PLUG, LIMIT, LOCK). */
    val pending: Map<String, BoardCommand> = emptyMap(),

    val notice: Notice? = null,
    /** The reading that started an alarm, for the alert; the screen clears it. */
    val alarmAlert: Double? = null,
    val alarmCount: Int = 0,
    val doorEventCount: Int = 0,
) {
    val isConnected: Boolean get() = status.isConnected

    // Shown values: a pending command wins, so switches respond at once.
    val shownLamp: Boolean? get() = (pending[BoardCommand.LAMP] as? BoardCommand.Lamp)?.on ?: lamp
    val shownPlug: Boolean? get() = (pending[BoardCommand.PLUG] as? BoardCommand.Plug)?.on ?: plug
    val shownLock: Boolean? get() = (pending[BoardCommand.LOCK] as? BoardCommand.Lock)?.locked ?: lock

    /** True once the board has reported any extra sensor. */
    val hasExtras: Boolean get() = motion != null || light != null || gas != null || lock != null
}

data class TemperatureSample(val time: Long, val celsius: Double)

data class ConsoleEntry(val id: Long, val time: Long, val direction: Direction, val text: String) {
    enum class Direction(val arrow: String) { SENT("→"), RECEIVED("←"), NOTE("•") }
}

/** A short message shown at the top of the screen. */
data class Notice(val id: Long, val kind: Kind, val text: String) {
    enum class Kind { INFO, WARNING, ERROR }
}

/** Something worth a notification while the app is in the background. */
data class HomeAlert(val kind: Kind, val title: String, val text: String) {
    enum class Kind { TEMPERATURE, GAS, DOOR }
}

/** The settings [HomeStore] needs; the app backs them with SharedPreferences. */
interface AlertSettings {
    val unit: TemperatureUnit
    val temperatureAlerts: Boolean
    val gasAlerts: Boolean
    val doorAlerts: Boolean
}
