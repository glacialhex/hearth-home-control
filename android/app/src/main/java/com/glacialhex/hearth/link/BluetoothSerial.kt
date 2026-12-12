package com.glacialhex.hearth.link

import android.annotation.SuppressLint
import android.bluetooth.BluetoothSocket
import android.content.Context
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/**
 * The HC-05's side of the app: a Bluetooth Classic serial port (SPP). iPhones can't open
 * one, so the iOS app has no counterpart to this file. The module itself talks to the
 * board at 9600 baud; over the air there is nothing to configure.
 */
object BluetoothSerial {
    /** The standard Serial Port Profile service, which the HC-05 and HC-06 offer. */
    val SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

    fun link(context: Context, scope: CoroutineScope, address: String, name: String): StreamLink {
        val app = context.applicationContext
        return StreamLink(name, scope, Dispatchers.IO, precheck = { BluetoothAccess.problem(app) }) { failures ->
            open(app, address, secure = failures % 2 == 0)
        }
    }

    /**
     * A secure socket asks Android to pair first (the HC-05's PIN is usually 1234). Some
     * HC-06 and clone firmware only accepts an insecure one, so every other try uses that.
     */
    @SuppressLint("MissingPermission")  // checked by the link's precheck just before
    private fun open(context: Context, address: String, secure: Boolean): SerialSocket {
        val adapter = checkNotNull(BluetoothAccess.adapter(context))
        // Searching for devices slows a connection down so much that it can fail.
        if (BluetoothAccess.canScan(context)) adapter.cancelDiscovery()
        val device = adapter.getRemoteDevice(address)
        return Socket(
            if (secure) device.createRfcommSocketToServiceRecord(SPP)
            else device.createInsecureRfcommSocketToServiceRecord(SPP),
        )
    }

    private class Socket(private val socket: BluetoothSocket) : SerialSocket {
        override val input: InputStream get() = socket.inputStream
        override val output: OutputStream get() = socket.outputStream

        @SuppressLint("MissingPermission")
        override fun connect() = socket.connect()
        override fun close() = socket.close()
    }
}
