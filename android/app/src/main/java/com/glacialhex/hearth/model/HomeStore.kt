package com.glacialhex.hearth.model

import com.glacialhex.hearth.link.BoardLink
import com.glacialhex.hearth.link.LinkKind
import com.glacialhex.hearth.link.LinkStatus
import com.glacialhex.hearth.model.ConsoleEntry.Direction
import com.glacialhex.hearth.protocol.BoardCommand
import com.glacialhex.hearth.protocol.BoardMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The app's single source of truth: link state, the board's last reported state, and
 * the commands waiting for an ACK. It has no Android types, so the unit tests run it
 * on the JVM with a hand-driven link and virtual time.
 *
 * Used from the main thread only.
 *
 * @param recordDoor saves a door change to the log on the phone.
 * @param postAlert shows a notification when the app isn't on screen.
 */
class HomeStore(
    private val scope: CoroutineScope,
    private val settings: AlertSettings,
    private val recordDoor: (DoorEvent) -> Unit = {},
    private val postAlert: (HomeAlert) -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis,
) : BoardLink.Listener {
    private val _state = MutableStateFlow(HomeState())
    val state: StateFlow<HomeState> = _state.asStateFlow()

    /** Temperature readings of the last 30 minutes, oldest first. */
    private val _history = MutableStateFlow<List<TemperatureSample>>(emptyList())
    val history: StateFlow<List<TemperatureSample>> = _history.asStateFlow()

    /** Every line sent and received, oldest first. */
    private val _console = MutableStateFlow<List<ConsoleEntry>>(emptyList())
    val console: StateFlow<List<ConsoleEntry>> = _console.asStateFlow()

    private var link: BoardLink? = null

    /** Door state as first seen on this connection; only a later change is logged. */
    private var sessionDoor: Boolean? = null
    private val timeouts = mutableMapOf<String, Job>()
    private var noticeJob: Job? = null
    private var nextId = 0L

    /** Callers of [perform] waiting for the board to answer. */
    private class Waiter(val command: BoardCommand, val outcome: CompletableDeferred<Outcome>)

    private val waiters = mutableListOf<Waiter>()

    // Link

    /** Switches to another link and starts it. */
    fun attach(newLink: BoardLink, kind: LinkKind) {
        detach()
        link = newLink
        _state.update { it.copy(linkKind = kind) }
        newLink.listener = this
        onStatus(newLink.status)
        newLink.start()
    }

    /** Closes the link and forgets the board's values. */
    fun detach() {
        link?.disconnect()  // still listening, so this ends pending commands too
        link?.listener = null
        link = null
        sessionDoor = null
        _history.value = emptyList()
        _state.update { HomeState(notice = it.notice, alarmCount = it.alarmCount, doorEventCount = it.doorEventCount) }
    }

    override fun onStatus(status: LinkStatus) {
        val wasConnected = _state.value.isConnected
        _state.update { it.copy(status = status, signal = if (status.isConnected) it.signal else null) }
        if (status.isConnected && !wasConnected) {
            sessionDoor = null
            note("Connected to ${status.deviceName}")
            // A bare newline ends any partial line in the board's buffer; EXT:1 turns on
            // the extra sensor lines; STATUS? fills in everything else.
            link?.send("")
            send(BoardCommand.Extended(true))
            send(BoardCommand.Status)
        } else if (!status.isConnected && wasConnected) {
            note("Disconnected")
            sessionDoor = null
            timeouts.values.forEach(Job::cancel)
            timeouts.clear()
            _state.update { it.copy(pending = emptyMap()) }
            finishAll(Outcome.NOT_CONNECTED)
        }
    }

    override fun onSignal(dbm: Int) = _state.update { it.copy(signal = dbm) }

    override fun onProblem(text: String) = show(Notice.Kind.ERROR, text)

    // Commands

    fun setLamp(on: Boolean) = send(BoardCommand.Lamp(on))
    fun setPlug(on: Boolean) = send(BoardCommand.Plug(on))
    fun setLimit(celsius: Int) = send(BoardCommand.Limit(celsius))
    fun refresh() = send(BoardCommand.Status)

    fun setLock(locked: Boolean) {
        if (locked && _state.value.doorOpen == true) {
            show(Notice.Kind.WARNING, "Close the door before locking it.")
        } else {
            send(BoardCommand.Lock(locked))
        }
    }

    /** Sends whatever was typed in the console. Known commands are tracked like any other. */
    fun sendRaw(text: String) {
        val line = text.trim()
        if (line.isEmpty()) return
        val command = BoardCommand.parse(line)
        when {
            command != null -> send(command)
            _state.value.isConnected -> transmit(line)
            else -> show(Notice.Kind.WARNING, NOT_CONNECTED)
        }
    }

    fun send(command: BoardCommand) {
        if (!_state.value.isConnected) {
            show(Notice.Kind.WARNING, NOT_CONNECTED)
            return
        }
        when (command) {
            is BoardCommand.Lamp, is BoardCommand.Plug, is BoardCommand.Limit, is BoardCommand.Lock -> {
                val key = command.key
                _state.update { it.copy(pending = it.pending + (key to command)) }
                timeouts[key]?.cancel()
                timeouts[key] = scope.launch {
                    delay(ACK_TIMEOUT)
                    timedOut(command)
                }
            }
            BoardCommand.Status, is BoardCommand.Extended -> Unit
        }
        transmit(command.text)
    }

    private fun transmit(line: String) {
        log(Direction.SENT, line)
        link?.send(line)
    }

    private fun timedOut(command: BoardCommand) {
        finish(command, Outcome.TIMED_OUT)
        if (settle(command)) show(Notice.Kind.ERROR, "The board didn't confirm ${command.text}.")
    }

    /** Takes a command off the pending list. False when a newer one has replaced it. */
    private fun settle(command: BoardCommand): Boolean {
        val key = command.key
        if (_state.value.pending[key] != command) return false
        _state.update { it.copy(pending = it.pending - key) }
        timeouts.remove(key)?.cancel()
        return true
    }

    /**
     * ACKs are broadcast to every link, so an ACK can also report a change made by
     * another phone (or the USB console). Either way it states the board's new value.
     */
    private fun confirm(text: String) {
        val command = BoardCommand.parse(text) ?: return
        settle(command)
        _state.update {
            when (command) {
                is BoardCommand.Lamp -> it.copy(lamp = command.on)
                is BoardCommand.Plug -> it.copy(plug = command.on)
                is BoardCommand.Limit -> it.copy(limit = command.celsius)
                is BoardCommand.Lock -> it.copy(lock = command.locked)
                BoardCommand.Status, is BoardCommand.Extended -> it
            }
        }
        finish(command, Outcome.CONFIRMED)
    }

    private fun refused(text: String) {
        val command = BoardCommand.parse(text) ?: return
        if (command is BoardCommand.Extended) return  // firmware 1.0 doesn't know EXT; harmless
        finish(command, Outcome.REFUSED)
        if (!settle(command)) return
        if (command == BoardCommand.Lock(true)) {
            show(Notice.Kind.WARNING, "The board won't lock while the door is open.")
        } else {
            show(Notice.Kind.ERROR, "The board refused ${command.text}.")
        }
    }

    // Waiting for an answer (quick settings tiles and shortcuts)

    enum class Outcome { CONFIRMED, REFUSED, TIMED_OUT, NOT_CONNECTED }

    /**
     * Sends a command and waits until the board confirms it, refuses it, or stays quiet.
     * Only for commands the board tracks with an ACK (lamp, plug, limit, lock).
     */
    suspend fun perform(command: BoardCommand): Outcome {
        if (!_state.value.isConnected) return Outcome.NOT_CONNECTED
        val waiter = Waiter(command, CompletableDeferred())
        waiters += waiter
        send(command)
        // A later command for the same setting cancels this one's ACK timer, so this
        // wait has a limit of its own.
        try {
            return withTimeoutOrNull(ACK_TIMEOUT + 500) { waiter.outcome.await() } ?: Outcome.TIMED_OUT
        } finally {
            waiters -= waiter
        }
    }

    /** Waits until the board is connected and [ready] holds, for at most [timeout] ms. */
    suspend fun awaitBoard(timeout: Long = 10_000, ready: (HomeState) -> Boolean = { true }): Boolean =
        withTimeoutOrNull(timeout) { _state.first { it.isConnected && ready(it) } } != null

    private fun finish(command: BoardCommand, outcome: Outcome) =
        waiters.filter { it.command == command }.forEach { it.outcome.complete(outcome) }

    private fun finishAll(outcome: Outcome) = waiters.forEach { it.outcome.complete(outcome) }

    // Incoming

    override fun onLine(line: String) {
        log(Direction.RECEIVED, line)
        val now = clock()
        when (val message = BoardMessage.parse(line)) {
            is BoardMessage.Temperature -> {
                _state.update { it.copy(temperature = message.celsius) }
                _history.update { samples ->
                    samples.dropWhile { now - it.time > HISTORY_WINDOW } + TemperatureSample(now, message.celsius)
                }
            }
            is BoardMessage.Door -> door(message.open, now)
            is BoardMessage.Alarm -> alarm(message.on)
            is BoardMessage.Ack -> confirm(message.command)
            is BoardMessage.Refused -> refused(message.command)
            // While a command is pending, the board may still be reporting the old value.
            is BoardMessage.Lamp -> unlessPending(BoardCommand.LAMP) { it.copy(lamp = message.on) }
            is BoardMessage.Plug -> unlessPending(BoardCommand.PLUG) { it.copy(plug = message.on) }
            is BoardMessage.Limit -> unlessPending(BoardCommand.LIMIT) { it.copy(limit = message.celsius) }
            is BoardMessage.Lock -> unlessPending(BoardCommand.LOCK) { it.copy(lock = message.locked) }
            is BoardMessage.Motion -> _state.update {
                it.copy(motion = message.detected, lastMotion = if (message.detected) now else it.lastMotion)
            }
            is BoardMessage.Light -> _state.update { it.copy(light = message.percent) }
            is BoardMessage.Gas -> _state.update { it.copy(gas = message.percent) }
            is BoardMessage.GasAlarm -> gasAlarm(message.on)
            is BoardMessage.Display -> _state.update { it.copy(hasDisplay = message.present) }
            is BoardMessage.Firmware -> _state.update { it.copy(firmware = message.version) }
            is BoardMessage.Diagnostic, is BoardMessage.Unknown -> Unit
        }
    }

    private fun unlessPending(key: String, change: (HomeState) -> HomeState) =
        _state.update { if (key in it.pending) it else change(it) }

    /**
     * Logs a door event only when the state changes during this connection. The first
     * report after connecting is just the current state: if the door moved while the
     * phone was away, the time is unknown, so nothing is logged.
     */
    private fun door(open: Boolean, now: Long) {
        val previous = sessionDoor
        sessionDoor = open
        _state.update { it.copy(doorOpen = open) }
        if (previous == null || previous == open) return
        _state.update { it.copy(doorEventCount = it.doorEventCount + 1) }
        recordDoor(DoorEvent(time = now, isOpen = open, isDemo = _state.value.linkKind == LinkKind.DEMO))
        if (open && settings.doorAlerts) {
            postAlert(HomeAlert(HomeAlert.Kind.DOOR, "Door opened", "The door was just opened."))
        }
    }

    private fun alarm(on: Boolean) {
        val before = _state.value
        val starts = on && !before.alarm
        _state.update {
            it.copy(
                alarm = on,
                alarmCount = if (starts) it.alarmCount + 1 else it.alarmCount,
                alarmAlert = if (starts) it.temperature ?: it.limit?.toDouble() ?: 0.0 else it.alarmAlert,
            )
        }
        if (starts && settings.temperatureAlerts) {
            val unit = settings.unit
            val reading = before.temperature?.let { unit.format(it, withUnit = true) } ?: "above the limit"
            val limit = before.limit?.let { " (limit ${unit.formatWhole(it, withUnit = true)})" }.orEmpty()
            postAlert(HomeAlert(HomeAlert.Kind.TEMPERATURE, "Temperature alarm", "The room is at $reading$limit."))
        }
    }

    private fun gasAlarm(on: Boolean) {
        val before = _state.value
        _state.update { it.copy(gasAlarm = on) }
        if (on && !before.gasAlarm && settings.gasAlerts) {
            val reading = before.gas?.let { "The gas sensor reads $it %. " }.orEmpty()
            postAlert(HomeAlert(HomeAlert.Kind.GAS, "Gas detected", "${reading}Air the room."))
        }
    }

    // Console and notices

    private fun log(direction: Direction, text: String) {
        val entry = ConsoleEntry(nextId++, clock(), direction, text)
        _console.update { (if (it.size >= CONSOLE_LINES) it.drop(it.size - CONSOLE_LINES + 1) else it) + entry }
    }

    private fun note(text: String) = log(Direction.NOTE, text)

    fun clearConsole() {
        _console.value = emptyList()
    }

    fun show(kind: Notice.Kind, text: String) {
        _state.update { it.copy(notice = Notice(nextId++, kind, text)) }
        noticeJob?.cancel()
        noticeJob = scope.launch {
            delay(NOTICE_TIME)
            dismissNotice()
        }
    }

    fun dismissNotice() = _state.update { it.copy(notice = null) }

    fun dismissAlarmAlert() = _state.update { it.copy(alarmAlert = null) }

    companion object {
        /** How long to wait for an ACK before calling a command lost, in milliseconds. */
        const val ACK_TIMEOUT = 3_000L
        const val HISTORY_WINDOW = 30 * 60 * 1_000L
        private const val NOTICE_TIME = 3_500L
        private const val CONSOLE_LINES = 500
        private const val NOT_CONNECTED = "Not connected to a board."
    }
}
