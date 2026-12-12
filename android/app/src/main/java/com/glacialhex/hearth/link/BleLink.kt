package com.glacialhex.hearth.link

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.glacialhex.hearth.protocol.LineFramer
import kotlin.math.min

/**
 * Bluetooth LE link to the board through a BLE serial module (see [UartProfile]).
 *
 * Android allows one GATT operation at a time, so writes wait in a queue and each one
 * is sent when the one before it finished. Callbacks arrive on a Binder thread and are
 * moved to the main thread before they touch anything.
 */
@SuppressLint("MissingPermission")  // open() checks, and every other call needs an open link
class BleLink(
    context: Context,
    private val address: String,
    private val name: String,
) : BoardLink {
    private val context = context.applicationContext
    private val main = Handler(Looper.getMainLooper())

    override var status: LinkStatus = LinkStatus.Disconnected
        private set(value) {
            if (field == value) return
            field = value
            listener?.onStatus(value)
        }
    override var listener: BoardLink.Listener? = null

    private var wanted = false
    private var failures = 0
    private var gatt: BluetoothGatt? = null
    private var serial: Serial? = null
    private val framer = LineFramer()
    private val outbox = ArrayDeque<ByteArray>()
    private var writing = false

    private class Serial(val notify: BluetoothGattCharacteristic, val write: BluetoothGattCharacteristic)

    private val retry = Runnable { open(autoConnect = true) }
    private val setupTimeout = Runnable { lost() }
    private val readSignal = object : Runnable {
        override fun run() {
            gatt?.readRemoteRssi()
            main.postDelayed(this, SIGNAL_INTERVAL)
        }
    }

    /** Starts connecting, or tries again after Bluetooth came back on. */
    override fun start() {
        wanted = true
        if (gatt == null) open(autoConnect = false)
    }

    override fun send(line: String) {
        if (!status.isConnected) return
        val bytes = "$line\n".toByteArray()
        for (start in bytes.indices step PACKET) {
            outbox += bytes.copyOfRange(start, min(start + PACKET, bytes.size))
        }
        writeNext()
    }

    override fun disconnect() {
        wanted = false
        close()
        status = LinkStatus.Disconnected
    }

    /** The phone's Bluetooth was turned off; [start] picks up again when it's back. */
    fun bluetoothOff() = lost()

    /**
     * @param autoConnect false connects right away and gives up after about 30 s; true
     *   waits in the background until the board is in range, however long that takes.
     */
    private fun open(autoConnect: Boolean) {
        close()
        if (!wanted) return
        BluetoothAccess.problem(context)?.let {
            status = it  // start() is called again once this is sorted out
            return
        }
        status = LinkStatus.Connecting(name)
        val device = checkNotNull(BluetoothAccess.adapter(context)).getRemoteDevice(address)
        gatt = device.connectGatt(context, autoConnect, callback, BluetoothDevice.TRANSPORT_LE)
        if (gatt == null) lost()
    }

    /** The connection failed or dropped: clean up and try again a little later. */
    private fun lost() {
        close()
        if (!wanted) return
        status = BluetoothAccess.problem(context) ?: LinkStatus.Connecting(name)
        if (status is LinkStatus.Connecting) main.postDelayed(retry, retryDelayMillis(failures++))
    }

    private fun close() {
        main.removeCallbacks(retry)
        main.removeCallbacks(setupTimeout)
        main.removeCallbacks(readSignal)
        serial = null
        outbox.clear()
        writing = false
        framer.reset()
        // Without close(), Android keeps the connection slot and soon runs out of them.
        gatt?.let {
            it.disconnect()
            it.close()
        }
        gatt = null
    }

    // Setting the connection up: services, then notifications, then ready

    private fun connected(gatt: BluetoothGatt) {
        main.postDelayed(setupTimeout, SETUP_TIMEOUT)
        if (!gatt.discoverServices()) lost()
    }

    private fun servicesFound(gatt: BluetoothGatt) {
        val characteristics = gatt.services.flatMap { it.characteristics }
        val found = UartProfile.find(characteristics.map(::describe))
        if (found == null) {
            // Not a serial module: give up on it rather than retrying forever.
            disconnect()
            listener?.onProblem("$name isn't a serial module Hearth can use.")
            return
        }
        fun find(wanted: SerialCharacteristic) =
            characteristics.first { it.uuid == wanted.uuid && it.service.uuid == wanted.service }
        val notify = find(found.notify)
        serial = Serial(notify, find(found.write))
        if (!gatt.setCharacteristicNotification(notify, true)) return lost()

        // The line above only tells Android; the module starts sending after this write.
        val config = notify.getDescriptor(UartProfile.CCCD) ?: return ready()  // a few clones lack it
        val enable =
            if (found.notify.canNotify) BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        if (!write(gatt, config, enable)) lost()
    }

    private fun ready() {
        main.removeCallbacks(setupTimeout)
        failures = 0
        status = LinkStatus.Connected(name)
        main.post(readSignal)
    }

    private fun describe(c: BluetoothGattCharacteristic) = SerialCharacteristic(
        service = c.service.uuid,
        uuid = c.uuid,
        canNotify = c.has(BluetoothGattCharacteristic.PROPERTY_NOTIFY),
        canIndicate = c.has(BluetoothGattCharacteristic.PROPERTY_INDICATE),
        canWrite = c.has(BluetoothGattCharacteristic.PROPERTY_WRITE),
        canWriteWithoutResponse = c.has(BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE),
    )

    private fun BluetoothGattCharacteristic.has(property: Int) = properties and property != 0

    // Writing

    private fun writeNext() {
        val gatt = gatt ?: return
        val target = serial?.write ?: return
        if (writing) return
        val packet = outbox.firstOrNull() ?: return
        if (write(gatt, target, packet)) {
            writing = true
            outbox.removeFirst()
        } else {
            // Another operation is still running; try again in a moment.
            main.postDelayed({ if (this.gatt === gatt) writeNext() }, WRITE_RETRY)
        }
    }

    private fun write(gatt: BluetoothGatt, target: BluetoothGattCharacteristic, value: ByteArray): Boolean {
        val type =
            if (target.has(BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)) {
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            } else {
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return gatt.writeCharacteristic(target, value, type) == BluetoothStatusCodes.SUCCESS
        }
        @Suppress("DEPRECATION")
        return with(target) {
            writeType = type
            setValue(value)
            gatt.writeCharacteristic(this)
        }
    }

    private fun write(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, value: ByteArray): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return gatt.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
        }
        @Suppress("DEPRECATION")
        return descriptor.setValue(value) && gatt.writeDescriptor(descriptor)
    }

    // Callbacks

    private val callback = object : BluetoothGattCallback() {
        /** Runs [block] on the main thread, unless this connection was closed meanwhile. */
        private fun onMain(source: BluetoothGatt, block: () -> Unit) {
            main.post { if (source === gatt) block() }
        }

        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) = onMain(gatt) {
            if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                connected(gatt)
            } else if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
                lost()
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) = onMain(gatt) {
            if (status == BluetoothGatt.GATT_SUCCESS) servicesFound(gatt) else lost()
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) =
            onMain(gatt) {
                if (status == BluetoothGatt.GATT_SUCCESS) ready() else lost()
            }

        override fun onCharacteristicWrite(gatt: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) =
            onMain(gatt) {
                writing = false
                writeNext()
            }

        /** Android 13 and later. */
        override fun onCharacteristicChanged(gatt: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) =
            received(gatt, c, value)

        /** Android 12 and earlier, where the value is a shared buffer, so copy it at once. */
        @Deprecated("Replaced in Android 13")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, c: BluetoothGattCharacteristic) {
            received(gatt, c, c.value?.copyOf() ?: return)
        }

        private fun received(gatt: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) = onMain(gatt) {
            if (c.uuid == serial?.notify?.uuid) {
                for (line in framer.append(value)) listener?.onLine(line)
            }
        }

        override fun onReadRemoteRssi(gatt: BluetoothGatt, rssi: Int, status: Int) = onMain(gatt) {
            if (status == BluetoothGatt.GATT_SUCCESS) listener?.onSignal(rssi)
        }
    }

    private companion object {
        /** Every module accepts 20 bytes, the payload of BLE's smallest packet. Commands fit in one. */
        const val PACKET = 20
        const val SETUP_TIMEOUT = 15_000L
        const val SIGNAL_INTERVAL = 3_000L
        const val WRITE_RETRY = 40L
    }
}
