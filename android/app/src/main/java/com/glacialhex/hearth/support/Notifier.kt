package com.glacialhex.hearth.support

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.glacialhex.hearth.MainActivity
import com.glacialhex.hearth.R
import com.glacialhex.hearth.link.LinkStatus
import com.glacialhex.hearth.model.HomeAlert

/**
 * Notifications for alarms that happen while the app is in the background. On screen,
 * the app shows its own alert instead.
 */
class Notifier(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    init {
        fun channel(id: String, importance: Int, name: String, description: String) =
            NotificationChannelCompat.Builder(id, importance).setName(name).setDescription(description).build()
        manager.createNotificationChannelsCompat(
            listOf(
                channel(ALARMS, NotificationManagerCompat.IMPORTANCE_HIGH, "Alarms", "Temperature above the limit, and gas"),
                channel(DOOR, NotificationManagerCompat.IMPORTANCE_DEFAULT, "Door", "The door was opened"),
                channel(LINK, NotificationManagerCompat.IMPORTANCE_LOW, "Connection", "Shown while Hearth is linked to the board"),
            ),
        )
    }

    @SuppressLint("MissingPermission")  // allowed() is that check
    fun post(alert: HomeAlert) {
        if (!allowed(context)) return
        val isAlarm = alert.kind != HomeAlert.Kind.DOOR
        val notification = NotificationCompat.Builder(context, if (isAlarm) ALARMS else DOOR)
            .setSmallIcon(R.drawable.ic_home_filled)
            .setColor(ContextCompat.getColor(context, R.color.ember))
            .setContentTitle(alert.title)
            .setContentText(alert.text)
            .setCategory(if (isAlarm) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_EVENT)
            .setPriority(if (isAlarm) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .build()
        manager.notify(alert.kind.name, ALERT_ID, notification)
    }

    /** The permanent notification of [LinkService]. */
    fun linkNotification(status: LinkStatus): Notification {
        val disconnect = PendingIntent.getService(
            context, 0, LinkService.disconnectIntent(context), PendingIntent.FLAG_IMMUTABLE,
        )
        val title = when (status) {
            is LinkStatus.Connected -> "Connected to ${status.name}"
            is LinkStatus.Connecting -> "Waiting for ${status.name}"
            LinkStatus.BluetoothOff -> "Bluetooth is off"
            else -> "Not connected"
        }
        val text = when (status) {
            is LinkStatus.Connected -> "Watching the door and the alarms"
            LinkStatus.BluetoothOff -> "Hearth reconnects when it's back on"
            else -> "Hearth reconnects when the board is powered and in range"
        }
        return NotificationCompat.Builder(context, LINK)
            .setSmallIcon(R.drawable.ic_home_filled)
            .setColor(ContextCompat.getColor(context, R.color.ember))
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openApp())
            .addAction(0, "Disconnect", disconnect)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    @SuppressLint("MissingPermission")
    fun updateLink(status: LinkStatus) {
        if (allowed(context)) manager.notify(LINK_ID, linkNotification(status))
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        context, 0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val LINK_ID = 1
        private const val ALERT_ID = 2
        private const val ALARMS = "alarms"
        private const val DOOR = "door"
        private const val LINK = "link"

        /** Android 13 added a runtime permission for notifications. */
        fun allowed(context: Context): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
    }
}
