package com.glacialhex.hearth.link

import com.glacialhex.hearth.FakeSettings
import com.glacialhex.hearth.model.ConsoleEntry.Direction
import com.glacialhex.hearth.model.HomeStore
import com.glacialhex.hearth.model.HomeStore.Outcome
import com.glacialhex.hearth.protocol.BoardCommand
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The serial link and the store against `tools/board_sim.py`, the repo's other model of
 * the firmware. Skipped unless HEARTH_BOARD names the simulator's port:
 *
 *     python3 tools/board_sim.py --link /tmp/hearth-board --light --gas
 *     cd android && HEARTH_BOARD=/tmp/hearth-board ./gradlew testDebugUnitTest --rerun
 */
class BoardSimTest {
    private class PortSocket(path: String) : SerialSocket {
        private val file = File(path)
        override val input by lazy { FileInputStream(file) }
        override val output by lazy { FileOutputStream(file) }
        override fun connect() {
            input
            output
        }
        override fun close() {
            output.close()
            input.close()
        }
    }

    @Test fun talksToTheSimulatedBoard() = runBlocking {
        val port = System.getenv("HEARTH_BOARD").orEmpty()
        assumeTrue("HEARTH_BOARD is not set", port.isNotEmpty())
        val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + main)
        val store = HomeStore(scope, FakeSettings())
        suspend fun perform(command: BoardCommand) = withContext(main) { store.perform(command) }
        try {
            withContext(main) {
                store.attach(StreamLink("Simulator", scope, Dispatchers.IO) { PortSocket(port) }, LinkKind.CLASSIC)
            }
            withTimeout(5_000) {
                store.state.first { it.firmware != null && it.lock != null && it.light != null && it.gas != null }
            }
            for (on in listOf(true, false)) {
                assertEquals(Outcome.CONFIRMED, perform(BoardCommand.Lamp(on)))
                assertEquals(on, store.state.value.lamp)
                assertEquals(Outcome.CONFIRMED, perform(BoardCommand.Plug(on)))
                assertEquals(on, store.state.value.plug)
            }
            assertEquals(Outcome.REFUSED, perform(BoardCommand.Limit(1000)))
            // A limit below any room temperature starts the alarm; a high one ends it.
            assertEquals(Outcome.CONFIRMED, perform(BoardCommand.Limit(-20)))
            withTimeout(3_000) { store.state.first { it.alarm } }
            assertEquals(Outcome.CONFIRMED, perform(BoardCommand.Limit(90)))
            withTimeout(3_000) { store.state.first { !it.alarm } }
            val received = store.console.value.filter { it.direction == Direction.RECEIVED }.map { it.text }
            assertTrue("$received", "ACK:EXT:1" in received && "ACK:STATUS?" in received)
        } finally {
            withContext(main) { store.detach() }
            scope.cancel()
            main.close()
        }
    }
}
