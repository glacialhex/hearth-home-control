package com.glacialhex.hearth.link

import com.glacialhex.hearth.protocol.BoardCommand
import com.glacialhex.hearth.protocol.digit
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A simulated board that speaks the same protocol as the firmware, so every feature
 * works without hardware. Its rules match `firmware/src/main.c`: TEMP every second,
 * ALARM:1 when the temperature is above the limit and ALARM:0 when it is back at the
 * limit or below, DOOR on every change, ACK for each command.
 */
class DemoBoard(
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: Random = Random.Default,
) : BoardLink {
    override var status: LinkStatus = LinkStatus.Disconnected
        private set(value) {
            if (field == value) return
            field = value
            listener?.onStatus(value)
        }
    override var listener: BoardLink.Listener? = null

    private var lamp = false
    private var plug = true
    private var doorOpen = false
    private var locked = false
    private var limit = 30
    private var alarm = false
    private var motion = false
    private var gasAlarm = false
    private var tempTenths = 246
    private var light = 58
    private var gas = 6
    private var tick = 0

    // Clock times at which the simulated events end (0 = not happening).
    private var heatUntil = 0L
    private var gasUntil = 0L
    private var motionUntil = 0L
    private var nextDoorChange = clock() + 14_000

    private var job: Job? = null

    /** Commands wait here and are answered in order, like the firmware's receive buffer. */
    private val inbox = Channel<String>(Channel.UNLIMITED)

    override fun start() {
        if (job != null) return
        status = LinkStatus.Connecting(NAME)
        job = scope.launch {
            delay(600)
            status = LinkStatus.Connected(NAME)
            launch {
                for (command in inbox) {
                    delay(random.nextLong(60, 141))
                    handle(command)
                }
            }
            while (true) {
                delay(1_000)
                step()
            }
        }
    }

    override fun send(line: String) {
        val command = line.trim().uppercase()
        if (command.isNotEmpty() && status.isConnected) inbox.trySend(command)
    }

    override fun disconnect() {
        job?.cancel()
        job = null
        status = LinkStatus.Disconnected
    }

    // Demo controls (Settings → Demo board)

    fun toggleDoor() {
        setDoor(!doorOpen)
        nextDoorChange = clock() + random.nextLong(25_000, 45_001)
    }

    fun heatRoom() {
        heatUntil = clock() + 40_000
    }

    fun triggerMotion() {
        motionUntil = clock() + 6_000
        if (!motion) {
            motion = true
            emit("MOTION:1")
        }
    }

    fun leakGas() {
        gasUntil = clock() + 15_000
    }

    // Simulation

    private fun handle(text: String) {
        val command = BoardCommand.parse(text)
        val accepted = when (command) {
            is BoardCommand.Limit -> command.celsius in -999..999
            is BoardCommand.Lock -> !(command.locked && doorOpen)  // won't lock an open door
            null -> false
            else -> true
        }
        if (!accepted) {
            emit("ERR:$text")
            return
        }
        when (command) {
            is BoardCommand.Lamp -> lamp = command.on
            is BoardCommand.Plug -> plug = command.on
            is BoardCommand.Limit -> limit = command.celsius
            is BoardCommand.Lock -> locked = command.locked
            else -> Unit
        }
        emit("ACK:$text")
        when (command) {
            BoardCommand.Status -> snapshot()
            is BoardCommand.Limit -> evaluateAlarm()
            is BoardCommand.Lock -> emit("LOCK:${locked.digit}")
            else -> Unit
        }
    }

    private fun snapshot() {
        emit("LAMP:${lamp.digit}")
        emit("PLUG:${plug.digit}")
        emit("DOOR:${if (doorOpen) "OPEN" else "CLOSED"}")
        emit("TEMP:${formatTenths(tempTenths)}")
        emit("ALARM:${alarm.digit}")
        emit("LIMIT:$limit")
        emit("MOTION:${motion.digit}")
        emit("LIGHT:$light")
        emit("GAS:$gas")
        emit("GASALARM:${gasAlarm.digit}")
        emit("LOCK:${locked.digit}")
        emit("OLED:1")
        emit("FW:demo")
    }

    private fun step() {
        tick += 1
        val now = clock()

        // Temperature: a slow drift around 24-26 °C, pushed up while the room is "heated".
        val heating = now < heatUntil
        val target = if (heating) limit * 10 + 22 else 246 + (14 * sin(tick / 40.0)).toInt()
        if (tempTenths < target) {
            tempTenths += if (heating) random.nextInt(3, 7) else random.nextInt(0, 2)
        } else if (tempTenths > target) {
            tempTenths -= if (heating) 1 else random.nextInt(0, 3)
        }
        tempTenths += random.nextInt(-1, 2)
        emit("TEMP:${formatTenths(tempTenths)}")
        evaluateAlarm()

        if (now >= nextDoorChange) {
            setDoor(!doorOpen)
            nextDoorChange = now + if (doorOpen) random.nextLong(4_000, 9_001) else random.nextLong(30_000, 60_001)
        }

        val moving = now < motionUntil || doorOpen
        if (moving != motion) {
            motion = moving
            emit("MOTION:${motion.digit}")
        }

        if (tick % 3 == 0) {
            light = (58 + (20 * sin(tick / 90.0)).toInt() + random.nextInt(-2, 3)).coerceIn(0, 100)
            emit("LIGHT:$light")
        }

        val leaking = now < gasUntil
        val gasTarget = if (leaking) 72 else 6
        gas += if (gas < gasTarget) min(9, gasTarget - gas) else -min(4, gas - gasTarget)
        if (tick % 3 == 0 || leaking) emit("GAS:$gas")
        // The alarm starts at 40 % and clears below 30 %, like the firmware.
        val gasHigh = if (gasAlarm) gas > 30 else gas >= 40
        if (gasHigh != gasAlarm) {
            gasAlarm = gasHigh
            emit("GASALARM:${gasAlarm.digit}")
        }
    }

    private fun setDoor(open: Boolean) {
        if (open == doorOpen) return
        doorOpen = open
        if (open && locked) {
            locked = false
            emit("LOCK:0")
        }
        emit("DOOR:${if (open) "OPEN" else "CLOSED"}")
    }

    private fun evaluateAlarm() {
        val above = tempTenths > limit * 10
        if (above != alarm) {
            alarm = above
            emit("ALARM:${alarm.digit}")
        }
    }

    private fun emit(line: String) {
        if (status.isConnected) listener?.onLine(line)
    }

    companion object {
        const val NAME = "Demo board"

        internal fun formatTenths(tenths: Int): String {
            val sign = if (tenths < 0) "-" else ""
            return "$sign${abs(tenths) / 10}.${abs(tenths) % 10}"
        }
    }
}
