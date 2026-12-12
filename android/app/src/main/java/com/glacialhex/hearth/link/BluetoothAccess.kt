package com.glacialhex.hearth.link

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * What the app may do with Bluetooth right now. Android 12 split Bluetooth into its own
 * runtime permissions; before that, connecting needed none and scanning needed location.
 */
object BluetoothAccess {
    /** Runtime permissions to ask for before scanning. */
    val scanPermissions: Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    fun canScan(context: Context): Boolean = scanPermissions.all { granted(context, it) }

    fun canConnect(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || granted(context, Manifest.permission.BLUETOOTH_CONNECT)

    /** Null on a device without Bluetooth. */
    fun adapter(context: Context): BluetoothAdapter? =
        context.getSystemService(BluetoothManager::class.java)?.adapter

    /** Why connecting can't work right now, or null when it can. */
    fun problem(context: Context): LinkStatus? {
        val adapter = adapter(context) ?: return LinkStatus.Unsupported
        return when {
            !canConnect(context) -> LinkStatus.Unauthorized
            !adapter.isEnabled -> LinkStatus.BluetoothOff
            else -> null
        }
    }

    private fun granted(context: Context, permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
