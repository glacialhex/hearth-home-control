package com.glacialhex.hearth.link

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The HC-05 link against pipes instead of Bluetooth, in real time with real threads:
 * the blocking reads and writes are the part that can go wrong.
 */
class StreamLinkTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + main)
    private val lines = CopyOnWriteArrayList<String>()
    private val statuses = CopyOnWriteArrayList<LinkStatus>()
    private val problems = CopyOnWriteArrayList<String>()
    private val sockets = CopyOnWriteArrayList<FakeSocket>()

    /** [toApp] is the board's transmit wire, [fromApp] its receive wire. */
    private class FakeSocket(private val reachable: Boolean) : SerialSocket {
        val toApp = PipedOutputStream()
        val fromApp = PipedInputStream()
        override val input: InputStream = PipedInputStream(toApp)
        override val output: OutputStream = PipedOutputStream(fromApp)

        @Volatile var closed = false

        override fun connect() {
            if (!reachable) throw IOException("read failed, socket might closed or timeout")
        }

        override fun close() {
            closed = true
            toApp.close()
            output.close()
        }

        fun board(text: String) {
            toApp.write(text.toByteArray())
            toApp.flush()
        }

        fun received(): String = String(ByteArray(fromApp.available()).also { fromApp.read(it) })
    }

    private fun link(precheck: () -> LinkStatus? = { null }, reachable: (Int) -> Boolean = { true }) =
        StreamLink("HC-05", scope, Dispatchers.IO, precheck) { FakeSocket(reachable(sockets.size)).also(sockets::add) }
            .apply {
                listener = object : BoardLink.Listener {
                    override fun onLine(line: String) { lines += line }
                    override fun onStatus(status: LinkStatus) { statuses += status }
                    override fun onProblem(text: String) { problems += text }
                }
            }

    private suspend fun until(what: String, condition: () -> Boolean) = try {
        withTimeout(8_000) { while (!condition()) delay(5) }
    } catch (_: Exception) {
        throw AssertionError("Timed out waiting until $what. Lines: $lines, statuses: $statuses")
    }

    @After fun close() {
        sockets.forEach { it.close() }
        scope.cancel()
        main.close()
    }

    @Test fun carriesLinesBothWays() = runBlocking {
        val link = link()
        withContext(main) { link.start() }
        until("connected") { link.status.isConnected }
        sockets[0].board("TEMP:2")
        sockets[0].board("5.1\r\nDOOR:OPEN\r\n")
        until("both lines arrived") { lines == listOf("TEMP:25.1", "DOOR:OPEN") }
        withContext(main) { link.send(""); link.send("LAMP:1") }
        val sent = StringBuilder()
        until("the board received the command") { sent.append(sockets[0].received()).toString() == "\nLAMP:1\n" }
        withContext(main) { link.disconnect() }
        assertEquals(LinkStatus.Disconnected, link.status)
        assertTrue(sockets[0].closed)
    }

    @Test fun reconnectsAfterTheBoardGoesAway() = runBlocking {
        val link = link()
        withContext(main) { link.start() }
        until("connected") { link.status.isConnected }
        sockets[0].board("TEMP:2")  // half a line, lost with the connection
        sockets[0].close()
        until("connected again") { sockets.size == 2 && link.status.isConnected }
        sockets[1].board("DOOR:CLOSED\n")
        until("the new line arrived alone") { lines == listOf("DOOR:CLOSED") }
        assertEquals(
            listOf(LinkStatus.Connecting("HC-05"), LinkStatus.Connected("HC-05"), LinkStatus.Connecting("HC-05"), LinkStatus.Connected("HC-05")),
            statuses,
        )
        withContext(main) { link.disconnect() }
    }

    @Test fun keepsTryingAndSaysSoOnce() = runBlocking {
        val link = link(reachable = { it >= 2 })
        withContext(main) { link.start() }
        until("connected on the third try") { link.status.isConnected }
        assertEquals(3, sockets.size)
        assertTrue(sockets[0].closed && sockets[1].closed)
        assertEquals(1, problems.size)
        withContext(main) { link.disconnect() }
    }

    @Test fun stopsWhenAskedTo() = runBlocking {
        val link = link()
        withContext(main) { link.start() }
        until("connected") { link.status.isConnected }
        withContext(main) { link.disconnect() }
        delay(1_300)  // longer than the first retry delay
        assertEquals(1, sockets.size)
        assertEquals(LinkStatus.Disconnected, link.status)
    }

    @Test fun waitsForBluetoothThenStartsAgain() = runBlocking {
        var on = false
        val link = link(precheck = { if (on) null else LinkStatus.BluetoothOff })
        withContext(main) { link.start() }
        until("it reports Bluetooth off") { link.status == LinkStatus.BluetoothOff }
        assertTrue(sockets.isEmpty())
        on = true
        withContext(main) { link.start() }
        until("connected") { link.status.isConnected }
        withContext(main) { link.disconnect() }
    }

    @Test fun retriesSlowDown() {
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 15_000L, 15_000L), (0..5).map(::retryDelayMillis))
    }
}
