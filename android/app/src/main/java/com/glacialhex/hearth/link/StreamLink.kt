package com.glacialhex.hearth.link

import com.glacialhex.hearth.protocol.LineFramer
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A serial connection that isn't open yet. Closing it also ends a blocked [connect] or read. */
interface SerialSocket : Closeable {
    /** Blocks until connected; throws [IOException] when the other end can't be reached. */
    @Throws(IOException::class)
    fun connect()
    val input: InputStream
    val output: OutputStream
}

/**
 * Link over a serial byte stream, with reconnecting. The HC-05 uses it through
 * [BluetoothSerial]; keeping it free of Android types lets the tests drive it with
 * plain pipes.
 *
 * @param scope runs on the main thread; blocking calls go to [io].
 * @param precheck says why connecting is pointless right now (Bluetooth off, permission
 *   missing), or null to go ahead.
 * @param openSocket makes the socket for a try; the argument counts failed tries so far.
 */
class StreamLink(
    private val name: String,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val precheck: () -> LinkStatus? = { null },
    private val openSocket: (failures: Int) -> SerialSocket,
) : BoardLink {
    override var status: LinkStatus = LinkStatus.Disconnected
        private set(value) {
            if (field == value) return
            field = value
            listener?.onStatus(value)
        }
    override var listener: BoardLink.Listener? = null

    private var job: Job? = null
    private var outbox: Channel<ByteArray>? = null

    @Volatile
    private var socket: SerialSocket? = null

    /** Starts connecting, or tries again after Bluetooth came back on. */
    override fun start() {
        if (job?.isActive == true) return
        job = scope.launch { run() }
    }

    override fun send(line: String) {
        if (status.isConnected) outbox?.trySend("$line\n".toByteArray())
    }

    override fun disconnect() {
        job?.cancel()
        job = null
        // Cancelling can't interrupt a blocked connect or read; closing the socket does.
        closeQuietly(socket)
        socket = null
        status = LinkStatus.Disconnected
    }

    private suspend fun run() {
        var failures = 0
        while (true) {
            precheck()?.let {
                status = it
                return
            }
            status = LinkStatus.Connecting(name)
            val open = connect(failures)
            if (open != null) {
                failures = 0
                talk(open)
                status = LinkStatus.Connecting(name)
            } else {
                failures += 1
                if (failures == FAILURES_BEFORE_HINT) {
                    listener?.onProblem("Can't reach $name yet. Check that it's powered and nearby.")
                }
            }
            delay(retryDelayMillis(failures))
        }
    }

    private suspend fun connect(failures: Int): SerialSocket? = withContext(io) {
        ensureActive()
        var candidate: SerialSocket? = null
        try {
            candidate = openSocket(failures)
            socket = candidate
            candidate.connect()
            if (!isActive) closeQuietly(candidate)
            candidate
        } catch (e: CancellationException) {
            closeQuietly(candidate)
            throw e
        } catch (_: IOException) {
            closeQuietly(candidate)
            null
        } catch (_: SecurityException) {
            // The permission was taken away between the check and the call.
            closeQuietly(candidate)
            null
        }
    }

    /** Runs one connection; returns when the other end goes away. */
    private suspend fun talk(open: SerialSocket) = coroutineScope {
        val lines = LineFramer()
        val queue = Channel<ByteArray>(Channel.UNLIMITED)
        outbox = queue
        val writer = launch(io) {
            try {
                for (data in queue) {
                    open.output.write(data)
                    open.output.flush()
                }
            } catch (_: IOException) {
                closeQuietly(open)  // ends the blocked read below
            }
        }
        try {
            status = LinkStatus.Connected(name)
            val buffer = ByteArray(256)
            while (true) {
                val count = withContext(io) {
                    try {
                        open.input.read(buffer)
                    } catch (_: IOException) {
                        -1
                    }
                }
                if (count < 0) break
                for (line in lines.append(buffer, count)) listener?.onLine(line)
            }
        } finally {
            outbox = null
            writer.cancel()
            closeQuietly(open)
        }
    }

    private fun closeQuietly(target: Closeable?) {
        try {
            target?.close()
        } catch (_: IOException) {
            // Already closed, or never opened.
        }
    }

    private companion object {
        const val FAILURES_BEFORE_HINT = 2
    }
}
