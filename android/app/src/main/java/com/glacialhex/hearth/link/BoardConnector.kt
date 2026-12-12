package com.glacialhex.hearth.link

import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.glacialhex.hearth.model.HomeStore
import com.glacialhex.hearth.support.LinkService
import com.glacialhex.hearth.support.Preferences
import com.glacialhex.hearth.support.RememberedBoard
import kotlinx.coroutines.CoroutineScope

/**
 * Chooses which link the store uses: opens and closes links, remembers the last board,
 * and brings it back at launch or when Bluetooth returns. Main thread only.
 */
class BoardConnector(
    context: Context,
    private val scope: CoroutineScope,
    private val store: HomeStore,
    private val preferences: Preferences,
) {
    private val context = context.applicationContext
    val scanner = BoardScanner(context)

    /** The demo board while it is in use, for its controls in Settings. */
    var demo: DemoBoard? = null
        private set

    private var bluetoothLink: BoardLink? = null

    init {
        val changes = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
        ContextCompat.registerReceiver(this.context, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                    BluetoothAdapter.STATE_ON -> {
                        retry()
                        scanner.bluetoothChanged()
                    }
                    BluetoothAdapter.STATE_OFF -> {
                        // Not every phone tells an open GATT connection that it's gone.
                        (bluetoothLink as? BleLink)?.bluetoothOff()
                        scanner.bluetoothChanged()
                    }
                }
            }
        }, changes, ContextCompat.RECEIVER_EXPORTED)
    }

    /** Reconnects to whatever the app used last time. */
    fun resume() {
        if (store.state.value.linkKind != null) return
        when (preferences.lastLink) {
            LinkKind.DEMO -> useDemo()
            LinkKind.BLE, LinkKind.CLASSIC -> preferences.board.value?.let(::open)
            null -> Unit
        }
    }

    fun connect(device: FoundDevice) {
        scanner.stop()
        val board = RememberedBoard(device.kind, device.address, device.name)
        preferences.remember(board)
        open(board)
    }

    fun useDemo() {
        if (demo != null) return
        val board = DemoBoard(scope)
        attach(board, LinkKind.DEMO)
        demo = board
    }

    /** Closes the link. The app won't reconnect by itself until a board is chosen again. */
    fun disconnect() {
        preferences.lastLink = null
        demo = null
        bluetoothLink = null
        store.detach()
        LinkService.stop(context)
    }

    /** Disconnects and forgets the Bluetooth board. */
    fun forget() {
        preferences.remember(null)
        disconnect()
    }

    /** Tries again after the person granted the permission or turned Bluetooth on. */
    fun retry() {
        val link = bluetoothLink ?: return
        if (!link.status.isConnected) link.start()
        startServiceIfAllowed()
    }

    private fun open(board: RememberedBoard) {
        val link = when (board.kind) {
            LinkKind.CLASSIC -> BluetoothSerial.link(context, scope, board.address, board.name)
            else -> BleLink(context, board.address, board.name)
        }
        attach(link, board.kind)
        bluetoothLink = link
        startServiceIfAllowed()
    }

    private fun attach(link: BoardLink, kind: LinkKind) {
        demo = null
        bluetoothLink = null
        if (kind == LinkKind.DEMO) LinkService.stop(context)
        preferences.lastLink = kind
        store.attach(link, kind)
    }

    /** Keeps the app alive in the background while it's linked to a real board. */
    private fun startServiceIfAllowed() {
        if (BluetoothAccess.problem(context) == null) LinkService.start(context)
    }
}
