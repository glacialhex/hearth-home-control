package com.glacialhex.hearth.link

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.location.LocationManagerCompat
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** A board or other Bluetooth device the person could connect to. */
data class FoundDevice(
    val address: String,
    val name: String,
    /** [LinkKind.BLE] or [LinkKind.CLASSIC]. */
    val kind: LinkKind,
    /** Signal in dBm; null for a paired device that hasn't been seen yet. */
    val rssi: Int?,
    val isPaired: Boolean,
    val isLikelyBoard: Boolean,
)

data class ScanState(
    val isScanning: Boolean = false,
    val devices: List<FoundDevice> = emptyList(),
    val problem: Problem? = null,
) {
    enum class Problem { NO_BLUETOOTH, NOT_ALLOWED, BLUETOOTH_OFF, LOCATION_OFF, FAILED }
}

/**
 * Looks for boards on both kinds of Bluetooth: BLE modules by scanning, and the HC-05
 * among the paired devices and by Bluetooth Classic discovery. Main thread only.
 */
@SuppressLint("MissingPermission")  // start() checks before anything else
class BoardScanner(context: Context) {
    private val context = context.applicationContext
    private val _state = MutableStateFlow(ScanState())
    val state: StateFlow<ScanState> = _state.asStateFlow()

    /** Set while a search is running. */
    private var adapter: BluetoothAdapter? = null
    /** Someone wants results, even if a [ScanState.problem] is in the way right now. */
    private var isWanted = false

    fun start() {
        stop()
        isWanted = true
        val adapter = BluetoothAccess.adapter(context)
        val problem = when {
            adapter == null -> ScanState.Problem.NO_BLUETOOTH
            !BluetoothAccess.canScan(context) -> ScanState.Problem.NOT_ALLOWED
            !adapter.isEnabled -> ScanState.Problem.BLUETOOTH_OFF
            !locationReady() -> ScanState.Problem.LOCATION_OFF
            else -> null
        }
        _state.value = ScanState(problem = problem)
        if (adapter == null || problem != null) return
        this.adapter = adapter
        _state.update { it.copy(isScanning = true) }

        // An HC-05 that was paired before can be used straight away, even if this search
        // doesn't see it.
        adapter.bondedDevices.orEmpty()
            .filter { it.type != BluetoothDevice.DEVICE_TYPE_LE }
            .forEach { addClassic(it, rssi = null) }

        val filter = IntentFilter(BluetoothDevice.ACTION_FOUND).apply {
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
        }
        ContextCompat.registerReceiver(context, classicResults, filter, ContextCompat.RECEIVER_EXPORTED)
        adapter.startDiscovery()

        // No service filter: several clones don't put FFE0 in their advertisement.
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        adapter.bluetoothLeScanner?.startScan(null, settings, bleResults)
    }

    /** Bluetooth was switched on or off: show that, or start searching again. */
    fun bluetoothChanged() {
        if (isWanted) start()
    }

    fun stop() {
        isWanted = false
        val adapter = adapter ?: return
        this.adapter = null
        context.unregisterReceiver(classicResults)
        _state.update { it.copy(isScanning = false) }
        if (!BluetoothAccess.canScan(context) || !adapter.isEnabled) return
        adapter.cancelDiscovery()
        adapter.bluetoothLeScanner?.stopScan(bleResults)
    }

    /** Before Android 12, scans return nothing while the phone's location is off. */
    private fun locationReady(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return true
        val manager = context.getSystemService(LocationManager::class.java) ?: return true
        return LocationManagerCompat.isLocationEnabled(manager)
    }

    private val bleResults = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val name = result.scanRecord?.deviceName ?: result.device.name
            if (name.isNullOrBlank()) return
            val services: List<UUID> = result.scanRecord?.serviceUuids.orEmpty().map { it.uuid }
            add(
                FoundDevice(
                    address = result.device.address,
                    name = name,
                    kind = LinkKind.BLE,
                    rssi = result.rssi,
                    isPaired = false,
                    isLikelyBoard = UartProfile.looksLikeBleBoard(name, services),
                ),
            )
        }

        override fun onScanFailed(errorCode: Int) {
            _state.update { it.copy(problem = ScanState.Problem.FAILED) }
        }
    }

    private val classicResults = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothDevice.ACTION_FOUND -> {
                    val device = IntentCompat.getParcelableExtra(
                        intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java,
                    ) ?: return
                    if (device.type == BluetoothDevice.DEVICE_TYPE_LE) return
                    val rssi = intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE)
                    addClassic(device, rssi.toInt().takeIf { it != Short.MIN_VALUE.toInt() })
                }
                // One search lasts about 12 s; keep going while the sheet is open.
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> adapter?.startDiscovery()
            }
        }
    }

    private fun addClassic(device: BluetoothDevice, rssi: Int?) {
        val name = device.name
        if (name.isNullOrBlank()) return
        add(
            FoundDevice(
                address = device.address,
                name = name,
                kind = LinkKind.CLASSIC,
                rssi = rssi,
                isPaired = device.bondState == BluetoothDevice.BOND_BONDED,
                isLikelyBoard = UartProfile.looksLikeClassicBoard(name),
            ),
        )
    }

    /** Adds a device or updates it in place, so rows don't jump around while scanning. */
    private fun add(device: FoundDevice) = _state.update { state ->
        val index = state.devices.indexOfFirst { it.address == device.address && it.kind == device.kind }
        val devices = state.devices.toMutableList()
        if (index >= 0) devices[index] = device else devices += device
        state.copy(devices = devices)
    }
}
