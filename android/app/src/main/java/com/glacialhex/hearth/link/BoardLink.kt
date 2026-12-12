package com.glacialhex.hearth.link

/** Where the app is in reaching a board. */
sealed interface LinkStatus {
    data object Disconnected : LinkStatus
    data object BluetoothOff : LinkStatus

    /** The Bluetooth permission is missing. */
    data object Unauthorized : LinkStatus

    /** The phone has no Bluetooth. */
    data object Unsupported : LinkStatus
    data class Connecting(val name: String) : LinkStatus
    data class Connected(val name: String) : LinkStatus

    val isConnected: Boolean get() = this is Connected

    val deviceName: String?
        get() = when (this) {
            is Connecting -> name
            is Connected -> name
            else -> null
        }
}

enum class LinkKind {
    /** Bluetooth LE: HM-10 and clones, or a Nordic UART device such as the ESP32 bridge. */
    BLE,

    /** Bluetooth Classic serial port: the course's HC-05. */
    CLASSIC,

    /** The simulated board inside the app. */
    DEMO,
}

/**
 * A two-way text link to a board. Links report everything on the main thread, so the
 * store and the UI never need locks.
 */
interface BoardLink {
    val status: LinkStatus
    var listener: Listener?

    fun start()

    /** Sends one line; the link adds the newline. Ignored unless connected. */
    fun send(line: String)

    /** Closes the link for good. A closed link is not reused. */
    fun disconnect()

    interface Listener {
        fun onLine(line: String)
        fun onStatus(status: LinkStatus)

        /** Signal strength in dBm, for links that can measure it. */
        fun onSignal(dbm: Int) {}

        /** Something the person should know, in a full sentence. */
        fun onProblem(text: String) {}
    }
}

/** Waits a little longer after each failed try: 1, 2, 4, 8, then 15 seconds. */
internal fun retryDelayMillis(failures: Int): Long =
    if (failures >= 4) 15_000 else 1_000L shl failures.coerceAtLeast(0)
