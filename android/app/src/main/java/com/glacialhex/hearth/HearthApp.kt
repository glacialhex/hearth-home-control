package com.glacialhex.hearth

import android.app.Activity
import android.app.Application
import android.database.sqlite.SQLiteException
import android.os.Bundle
import android.util.Log
import com.glacialhex.hearth.link.BoardConnector
import com.glacialhex.hearth.model.DoorDatabase
import com.glacialhex.hearth.model.DoorEventDao
import com.glacialhex.hearth.model.HomeStore
import com.glacialhex.hearth.support.Notifier
import com.glacialhex.hearth.support.Preferences
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

/**
 * Owns everything that must outlive a screen: the store, its link and the door log.
 * Rotating the phone or leaving the app doesn't touch the connection.
 */
class HearthApp : Application() {
    val scope = MainScope()
    lateinit var preferences: Preferences
        private set
    lateinit var notifier: Notifier
        private set
    lateinit var doorLog: DoorEventDao
        private set
    lateinit var store: HomeStore
        private set
    lateinit var connector: BoardConnector
        private set

    private var visibleActivities = 0

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(visibility)
        preferences = Preferences(this)
        notifier = Notifier(this)
        doorLog = DoorDatabase.open(this).doorEvents()
        store = HomeStore(
            scope = scope,
            settings = preferences,
            recordDoor = { event -> editDoorLog { insert(event) } },
            postAlert = { alert -> if (visibleActivities == 0) notifier.post(alert) },
        )
        connector = BoardConnector(this, scope, store, preferences)
    }

    /** Changes the door log. A full or damaged disk must not stop the app from controlling the board. */
    fun editDoorLog(change: suspend DoorEventDao.() -> Unit) {
        scope.launch {
            try {
                doorLog.change()
            } catch (e: SQLiteException) {
                Log.e("Hearth", "Door log not saved", e)
            }
        }
    }

    private val visibility = object : ActivityLifecycleCallbacks {
        override fun onActivityStarted(activity: Activity) {
            visibleActivities += 1
        }
        override fun onActivityStopped(activity: Activity) {
            visibleActivities -= 1
        }
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }
}
