package com.glacialhex.hearth.support

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.glacialhex.hearth.HearthApp
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps the app running in the background while it's linked to a real board, so the door
 * log and the alarms keep working. Android only allows that with a visible notification.
 * The service holds no connection itself; the store and its link live in [HearthApp].
 */
class LinkService : Service() {
    private val scope = MainScope()
    private var watching = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as HearthApp
        if (intent?.action == ACTION_DISCONNECT) {
            app.connector.disconnect()  // stops this service too
            return START_NOT_STICKY
        }
        // Android restarted the service after ending the process: bring the link back.
        if (intent == null) app.connector.resume()
        val notification = app.notifier.linkNotification(app.store.state.value.status)
        val type =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            else 0
        try {
            ServiceCompat.startForeground(this, Notifier.LINK_ID, notification, type)
        } catch (_: IllegalStateException) {
            return giveUp()  // Android doesn't allow it from the background right now
        } catch (_: SecurityException) {
            return giveUp()  // the Bluetooth permission was taken away
        }
        if (!watching) {
            watching = true
            scope.launch {
                app.store.state.map { it.status }.distinctUntilChanged().collect(app.notifier::updateLink)
            }
        }
        return START_STICKY
    }

    /** The link still works while the app is open; only the background part is missing. */
    private fun giveUp(): Int {
        stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val ACTION_DISCONNECT = "com.glacialhex.hearth.DISCONNECT"

        fun start(context: Context) {
            try {
                context.startService(Intent(context, LinkService::class.java))
            } catch (_: IllegalStateException) {
                // The app is in the background; the service starts when it's next opened.
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, LinkService::class.java))
        }

        fun disconnectIntent(context: Context): Intent =
            Intent(context, LinkService::class.java).setAction(ACTION_DISCONNECT)
    }
}
