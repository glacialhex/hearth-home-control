package com.glacialhex.hearth.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glacialhex.hearth.HearthApp
import com.glacialhex.hearth.R
import com.glacialhex.hearth.model.HomeState
import com.glacialhex.hearth.model.Notice
import com.glacialhex.hearth.model.TemperatureUnit
import com.glacialhex.hearth.support.Notifier

/** The three tabs, and the two screens that open on top of them. */
enum class Screen(val tab: Screen?) {
    HOME(null), DOOR_LOG(null), SETTINGS(null),
    TEMPERATURE(HOME), CONSOLE(SETTINGS),
}

private enum class Tab(val screen: Screen, val label: String, @DrawableRes val icon: Int, @DrawableRes val selectedIcon: Int) {
    HOME(Screen.HOME, "Home", R.drawable.ic_home, R.drawable.ic_home_filled),
    DOOR_LOG(Screen.DOOR_LOG, "Door Log", R.drawable.ic_door_open, R.drawable.ic_door_open_filled),
    SETTINGS(Screen.SETTINGS, "Settings", R.drawable.ic_settings, R.drawable.ic_settings_filled),
}

private enum class Sheet { CONNECT, LIMIT }

/** What the screens can ask of the frame around them. */
class Navigator(val open: (Screen) -> Unit, val back: () -> Unit, val connect: () -> Unit, val limit: () -> Unit)

@Composable
fun RootScreen(app: HearthApp) {
    val state by app.store.state.collectAsStateWithLifecycle()
    val settings by app.preferences.settings.collectAsStateWithLifecycle()
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    var sheet by rememberSaveable { mutableStateOf<Sheet?>(null) }
    val goBack = { screen = screen.tab ?: Screen.HOME }
    val navigator = remember {
        Navigator(
            open = { screen = it },
            back = { screen = screen.tab ?: Screen.HOME },
            connect = { sheet = Sheet.CONNECT },
            limit = { sheet = Sheet.LIMIT },
        )
    }
    BackHandler(enabled = screen != Screen.HOME, onBack = goBack)
    AskForNotifications(wanted = state.linkKind != null)
    Haptics(state, enabled = settings.haptics)

    Scaffold(
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                for (tab in Tab.entries) {
                    val selected = (screen.tab ?: screen) == tab.screen
                    NavigationBarItem(
                        selected = selected,
                        onClick = { screen = tab.screen },
                        icon = { HearthIcon(if (selected) tab.selectedIcon else tab.icon) },
                        label = { Text(tab.label) },
                    )
                }
            }
        },
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            AnimatedContent(screen, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "screen") { shown ->
                when (shown) {
                    Screen.HOME -> HomeScreen(app, state, settings, navigator)
                    Screen.DOOR_LOG -> DoorLogScreen(app)
                    Screen.SETTINGS -> SettingsScreen(app, state, settings, navigator)
                    Screen.TEMPERATURE -> TemperatureScreen(app, state, settings, navigator)
                    Screen.CONSOLE -> ConsoleScreen(app, state, navigator)
                }
            }
            NoticeHost(state.notice, app.store::dismissNotice, Modifier.align(Alignment.TopCenter))
        }
    }

    when (sheet) {
        Sheet.CONNECT -> ConnectSheet(app, state, onClose = { sheet = null })
        Sheet.LIMIT -> LimitSheet(state, settings.unit, app.store::setLimit, onClose = { sheet = null })
        null -> Unit
    }

    if (state.alarmAlert != null) {
        AlarmDialog(
            state, settings.unit,
            onDismiss = app.store::dismissAlarmAlert,
            onRaise = {
                app.store.dismissAlarmAlert()
                sheet = Sheet.LIMIT
            },
        )
    }
}

@Composable
private fun NoticeHost(notice: Notice?, onDismiss: () -> Unit, modifier: Modifier) {
    // Keeps the text while the banner slides away.
    var last by remember { mutableStateOf(notice) }
    if (notice != null) last = notice
    AnimatedVisibility(
        visible = notice != null,
        modifier = modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
        enter = slideInVertically { -2 * it } + fadeIn(),
        exit = slideOutVertically { -2 * it } + fadeOut(),
    ) {
        last?.let { NoticeBanner(it, onDismiss) }
    }
}

@Composable
private fun AlarmDialog(state: HomeState, unit: TemperatureUnit, onDismiss: () -> Unit, onRaise: () -> Unit) {
    val reading = (state.temperature ?: state.alarmAlert)?.let { unit.format(it, withUnit = true) } ?: "—"
    val limit = state.limit?.let { unit.formatWhole(it, withUnit = true) } ?: "the limit"
    // The room can cool down while the alert is still on screen.
    val text =
        if (state.alarm) "The room is at $reading, above $limit."
        else "The room went above $limit. It's back at $reading now."
    AlertDialog(
        onDismissRequest = onDismiss,
        // The alarm can start mid-tap; a tap meant for the screen must not hide it unread.
        properties = DialogProperties(dismissOnClickOutside = false),
        icon = { HearthIcon(R.drawable.ic_thermostat_filled, tint = MaterialTheme.hearth.alarm) },
        title = { Text("Temperature alarm") },
        text = { Text(text) },
        confirmButton = { TextButton(onDismiss) { Text("OK") } },
        dismissButton = { TextButton(onRaise) { Text("Raise limit") } },
    )
}

/** Asks once a board is connected, when it's clear what the notifications are for. */
@Composable
private fun AskForNotifications(wanted: Boolean) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    var asked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(wanted) {
        if (wanted && !asked && !Notifier.allowed(context)) {
            asked = true
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

/** Taps for things that happen without a touch: an alarm, or the door moving. */
@Composable
private fun Haptics(state: HomeState, enabled: Boolean) {
    val haptics = LocalHapticFeedback.current
    var alarms by remember { mutableIntStateOf(state.alarmCount) }
    var doorEvents by remember { mutableIntStateOf(state.doorEventCount) }
    LaunchedEffect(state.alarmCount, state.doorEventCount) {
        if (enabled && state.alarmCount > alarms) haptics.performHapticFeedback(HapticFeedbackType.Reject)
        else if (enabled && state.doorEventCount > doorEvents) haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        alarms = state.alarmCount
        doorEvents = state.doorEventCount
    }
}
