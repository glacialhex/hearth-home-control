package com.glacialhex.hearth.support

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.glacialhex.hearth.HearthApp
import com.glacialhex.hearth.MainActivity
import com.glacialhex.hearth.model.HomeState
import com.glacialhex.hearth.protocol.BoardCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Quick settings tiles that switch the lamp and the plug without opening the app. */
class LampTile : ApplianceTile({ it.shownLamp }, BoardCommand::Lamp)

class PlugTile : ApplianceTile({ it.shownPlug }, BoardCommand::Plug)

abstract class ApplianceTile(
    private val isOn: (HomeState) -> Boolean?,
    private val command: (Boolean) -> BoardCommand,
) : TileService() {
    private val app get() = application as HearthApp
    private var watching: CoroutineScope? = null

    override fun onStartListening() {
        app.connector.resume()
        watching?.cancel()
        watching = MainScope().also { scope -> scope.launch { app.store.state.collect(::show) } }
    }

    override fun onStopListening() {
        watching?.cancel()
        watching = null
    }

    override fun onClick() {
        val state = app.store.state.value
        val on = isOn(state)
        if (state.isConnected && on != null) app.store.send(command(!on)) else openApp()
    }

    private fun show(state: HomeState) {
        val tile = qsTile ?: return
        val on = isOn(state)
        tile.state = when {
            !state.isConnected || on == null -> Tile.STATE_INACTIVE
            on -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (!state.isConnected || on == null) "Not connected" else if (on) "On" else "Off"
        }
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")  // the new form only exists on Android 14
    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
