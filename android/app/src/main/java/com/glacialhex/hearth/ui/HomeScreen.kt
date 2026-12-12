package com.glacialhex.hearth.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glacialhex.hearth.HearthApp
import com.glacialhex.hearth.R
import com.glacialhex.hearth.link.LinkKind
import com.glacialhex.hearth.link.LinkStatus
import com.glacialhex.hearth.model.DoorEvent
import com.glacialhex.hearth.model.DoorLogbook
import com.glacialhex.hearth.model.HomeState
import com.glacialhex.hearth.model.TemperatureSample
import com.glacialhex.hearth.model.TemperatureUnit
import com.glacialhex.hearth.protocol.BoardCommand
import com.glacialhex.hearth.support.Settings
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val GAP = 14.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(app: HearthApp, state: HomeState, settings: Settings, navigator: Navigator) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection)) {
        LargeTopAppBar(
            title = { Text("Home") },
            actions = {
                IconButton(navigator.connect) { HearthIcon(R.drawable.ic_sensors, description = "Connect") }
            },
            scrollBehavior = scroll,
        )
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                app.store.refresh()
                scope.launch {
                    refreshing = true
                    delay(500)  // the reply takes about this long; there's nothing to wait for
                    refreshing = false
                }
            },
        ) {
            ReadableWidth {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(GAP),
                ) {
                    if (state.linkKind == null) {
                        WelcomeCard(findBoard = navigator.connect, tryDemo = app.connector::useDemo)
                    } else {
                        Dashboard(app, state, settings, navigator)
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.Dashboard(app: HearthApp, state: HomeState, settings: Settings, navigator: Navigator) {
    val history by app.store.history.collectAsStateWithLifecycle()
    val events by remember { app.doorLog.observeAll() }.collectAsStateWithLifecycle(emptyList())
    val store = app.store

    ConnectionPill(state)
    if (!state.isConnected) OfflineCard(app, state, navigator)
    AnimatedVisibility(state.alarm) { AlarmBanner(state, settings.unit, navigator.limit) }
    AnimatedVisibility(state.gasAlarm) { GasBanner(state) }
    TemperatureCard(state, history, settings.unit, open = { navigator.open(Screen.TEMPERATURE) }, changeLimit = navigator.limit)
    Row(horizontalArrangement = Arrangement.spacedBy(GAP)) {
        val hearth = MaterialTheme.hearth
        ApplianceTile(
            "Lamp", state.shownLamp, BoardCommand.LAMP in state.pending, state.isConnected, settings.haptics,
            R.drawable.ic_lightbulb_filled, R.drawable.ic_lightbulb, hearth.lampOn, hearth.onLamp,
            store::setLamp, Modifier.weight(1f),
        )
        ApplianceTile(
            "Plug", state.shownPlug, BoardCommand.PLUG in state.pending, state.isConnected, settings.haptics,
            R.drawable.ic_power_filled, R.drawable.ic_power, hearth.plugOn, hearth.onPlug,
            store::setPlug, Modifier.weight(1f),
        )
    }
    DoorCard(state, events, openLog = { navigator.open(Screen.DOOR_LOG) })
    if (state.hasExtras) ExtraTiles(state, settings.haptics, store::setLock)
}

// Welcome and connection trouble

@Composable
private fun WelcomeCard(findBoard: () -> Unit, tryDemo: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    HearthCard(padding = PaddingValues(24.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Image(painterResource(R.drawable.logo), null, Modifier.size(96.dp).clip(RoundedCornerShape(22.dp)))
            Text("Welcome to Hearth", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(
                "Switch your lamp and plug, watch the door and keep an eye on the room temperature, all from your phone.",
                style = MaterialTheme.typography.bodyMedium, color = muted, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(4.dp))
            Button(findBoard, Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
                HearthIcon(R.drawable.ic_sensors, size = 20.dp)
                Spacer(Modifier.width(8.dp))
                Text("Connect to your board")
            }
            FilledTonalButton(tryDemo, Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
                HearthIcon(R.drawable.ic_auto_awesome, size = 20.dp)
                Spacer(Modifier.width(8.dp))
                Text("Explore with the demo board")
            }
            Text(
                "No hardware? The demo board simulates the sensors and relays so you can try every feature.",
                style = MaterialTheme.typography.bodySmall, color = muted, textAlign = TextAlign.Center,
            )
        }
    }
}

/** Says why there are no live values, and offers the way out. */
@Composable
private fun OfflineCard(app: HearthApp, state: HomeState, navigator: Navigator) {
    val (title, detail) = when (state.status) {
        LinkStatus.BluetoothOff -> "Bluetooth is off" to "Hearth connects by itself once Bluetooth is back on."
        LinkStatus.Unauthorized -> "Bluetooth isn't allowed" to "Hearth needs the Nearby devices permission to reach the board."
        LinkStatus.Unsupported -> "No Bluetooth" to "This device has no Bluetooth. The demo board still works."
        is LinkStatus.Connecting ->
            if (state.linkKind == LinkKind.DEMO) return
            else "Waiting for the board" to "Hearth connects as soon as the board is powered and in range." +
                if (state.temperature != null) " The values shown are the last ones received." else ""
        else -> "Not connected" to "Connect to a board to see live values."
    }
    HearthCard {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            HearthIcon(R.drawable.ic_link_off, tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 22.dp)
            Text(title, style = MaterialTheme.typography.titleSmall)
        }
        Text(
            detail, Modifier.padding(top = 6.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            when (state.status) {
                LinkStatus.BluetoothOff -> EnableBluetoothButton(app.connector::retry)
                LinkStatus.Unauthorized -> AllowBluetoothButton(app.connector::retry)
                else -> Unit
            }
            TextButton(navigator.connect) { Text("Choose a board") }
        }
    }
}

// Alarms

@Composable
private fun AlarmBanner(state: HomeState, unit: TemperatureUnit, onLimit: () -> Unit) {
    val reading = state.temperature?.let { unit.format(it, withUnit = true) } ?: "—"
    val limit = state.limit?.let { unit.formatWhole(it, withUnit = true) } ?: "the limit"
    Banner(R.drawable.ic_thermostat_filled, "Too hot", "$reading is above $limit", MaterialTheme.hearth.alarmCard) {
        OutlinedButton(onLimit) { Text("Limit", color = Color.White) }
    }
}

@Composable
private fun GasBanner(state: HomeState) = Banner(
    R.drawable.ic_detector_smoke, "Gas detected",
    "Sensor at ${state.gas ?: 0} %. Air the room and check the stove.", MaterialTheme.hearth.gasCard,
)

@Composable
private fun Banner(
    @DrawableRes icon: Int, title: String, text: String, color: Color, action: @Composable () -> Unit = {},
) {
    HearthCard(tint = color, contentColor = Color.White) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            HearthIcon(icon, size = 28.dp)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(text, style = MaterialTheme.typography.bodyMedium)
            }
            action()
        }
    }
}

// Temperature

@Composable
private fun TemperatureCard(
    state: HomeState, history: List<TemperatureSample>, unit: TemperatureUnit, open: () -> Unit, changeLimit: () -> Unit,
) {
    val accent = if (state.alarm) MaterialTheme.hearth.alarm else MaterialTheme.hearth.ember
    HearthCard(Modifier.clip(MaterialTheme.shapes.large).clickable(onClickLabel = "Show the chart", onClick = open)) {
        CardHeader("Temperature", R.drawable.ic_device_thermostat, accent) {
            val limit = state.limit?.let { unit.formatWhole(it) }
            Surface(
                onClick = changeLimit,
                modifier = Modifier.semantics { stateDescription = "Alarm limit ${limit ?: "unknown"}" },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HearthIcon(R.drawable.ic_notifications, size = 18.dp)
                    Text(limit ?: "Limit", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            val color = if (state.alarm) accent else LocalContentColor.current
            Text(
                state.temperature?.let { unit.format(it).dropLast(1) } ?: "—",
                Modifier.alignByBaseline(),
                color = color, fontSize = 54.sp, lineHeight = 60.sp, fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.displayLarge.tabular,
            )
            if (state.temperature != null) {
                Text(
                    unit.symbol, Modifier.alignByBaseline().padding(start = 4.dp),
                    style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.weight(1f))
            Chevron()
        }
        Box(Modifier.fillMaxWidth().padding(top = 8.dp).height(72.dp), contentAlignment = Alignment.Center) {
            if (history.size < 2) {
                Text("Waiting for readings…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                MiniChart(history.takeLast(300), state.limit, unit, accent, Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
private fun Chevron() =
    HearthIcon(R.drawable.ic_chevron_right, tint = MaterialTheme.colorScheme.outline, size = 22.dp)

// Lamp and plug

@Composable
private fun ApplianceTile(
    title: String,
    isOn: Boolean?,
    isPending: Boolean,
    enabled: Boolean,
    haptics: Boolean,
    @DrawableRes onIcon: Int,
    @DrawableRes offIcon: Int,
    color: Color,
    onColor: Color,
    onSwitch: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val on = isOn == true
    val feedback = LocalHapticFeedback.current
    val text = when {
        isPending -> "Switching…"
        isOn == null -> "—"
        on -> "On"
        else -> "Off"
    }
    HearthCard(
        modifier
            .alpha(if (enabled) 1f else 0.55f)
            .clip(MaterialTheme.shapes.large)
            .toggleable(on, enabled = enabled, role = Role.Switch) {
                if (haptics) feedback.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                onSwitch(it)
            },
        tint = if (on) color else null,
        contentColor = if (on) onColor else MaterialTheme.colorScheme.onSurface,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).background(if (on) Color.White.copy(alpha = 0.35f) else color.copy(alpha = 0.16f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                HearthIcon(if (on) onIcon else offIcon, tint = if (on) onColor else color, size = 26.dp)
            }
            Spacer(Modifier.weight(1f))
            PowerSwitch(on, isPending)
        }
        Spacer(Modifier.height(26.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(text, Modifier.alpha(0.8f), style = MaterialTheme.typography.bodyMedium)
    }
}

/** Shows the state; the whole tile is the button. Spins while the board hasn't answered. */
@Composable
private fun PowerSwitch(on: Boolean, isPending: Boolean) {
    val track by animateColorAsState(
        if (on) Color.White.copy(alpha = 0.45f) else MaterialTheme.colorScheme.surfaceContainerHighest, label = "track",
    )
    val thumb by animateDpAsState(if (on) 18.dp else 0.dp, label = "thumb")
    Box(Modifier.size(width = 44.dp, height = 26.dp).background(track, CircleShape).padding(3.dp).clearAndSetSemantics {}) {
        Box(
            Modifier.offset { IntOffset(thumb.roundToPx(), 0) }.size(20.dp)
                .background(if (on) Color.White else MaterialTheme.colorScheme.outline, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (isPending) {
                CircularProgressIndicator(
                    Modifier.size(14.dp), strokeWidth = 2.dp,
                    color = if (on) Color(0xFF5F5A55) else MaterialTheme.colorScheme.surface,
                )
            }
        }
    }
}

// Door

@Composable
private fun DoorCard(state: HomeState, events: List<DoorEvent>, openLog: () -> Unit) {
    val open = state.doorOpen
    val hearth = MaterialTheme.hearth
    val now by rememberNow()
    val time = rememberTimeFormat()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val last = events.firstOrNull()
    val detail = when {
        open == null -> "Waiting for the board"
        last != null && last.isOpen == open -> "${if (open) "Opened" else "Closed"} at ${time.short(last.time)}"
        last == null -> "No changes logged yet"
        else -> "No change this session"
    }
    HearthCard(Modifier.clip(MaterialTheme.shapes.large).clickable(onClickLabel = "Show the door log", onClick = openLog)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBadge(
                if (open == true) R.drawable.ic_door_open_filled else R.drawable.ic_door_front_filled,
                if (open == true) hearth.doorOpen else hearth.doorClosed, size = 52.dp,
            )
            Column(Modifier.weight(1f)) {
                Text("Door", style = MaterialTheme.typography.titleSmall, color = muted)
                Text(
                    when (open) { null -> "—"; true -> "Open"; false -> "Closed" },
                    style = MaterialTheme.typography.titleLarge,
                    color = if (open == true) hearth.doorOpenText else LocalContentColor.current,
                )
                Text(detail, style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("${DoorLogbook.today(events, now).size}", style = MaterialTheme.typography.titleLarge.tabular)
                Text("events today", style = MaterialTheme.typography.labelSmall, color = muted)
            }
            Chevron()
        }
    }
}

// Extra sensors, shown only when the board reports them

@Composable
private fun ExtraTiles(state: HomeState, haptics: Boolean, setLock: (Boolean) -> Unit) {
    val hearth = MaterialTheme.hearth
    val now by rememberNow()
    val tiles = buildList<@Composable (Modifier) -> Unit> {
        state.motion?.let { motion ->
            add { modifier ->
                SensorTile(
                    "Motion", if (motion) "Detected" else "Still",
                    state.lastMotion?.let { "Last ${ago(it, now)}" } ?: "No motion yet",
                    if (motion) R.drawable.ic_directions_walk else R.drawable.ic_accessibility_new,
                    hearth.motion, modifier, highlighted = motion,
                )
            }
        }
        state.light?.let { light ->
            add { modifier ->
                SensorTile(
                    "Light", "$light %", if (light < 25) "Dark" else if (light < 60) "Dim" else "Bright",
                    if (light < 25) R.drawable.ic_dark_mode_filled else R.drawable.ic_light_mode_filled,
                    hearth.light, modifier, level = light,
                )
            }
        }
        state.gas?.let { gas ->
            add { modifier ->
                SensorTile(
                    "Gas", "$gas %", if (state.gasAlarm) "Leak alarm" else "Air is clear",
                    if (state.gasAlarm) R.drawable.ic_detector_smoke else R.drawable.ic_air,
                    hearth.gas, modifier, highlighted = state.gasAlarm, level = gas,
                )
            }
        }
        state.shownLock?.let { locked ->
            add { modifier ->
                LockTile(locked, BoardCommand.LOCK in state.pending, state.isConnected, haptics, setLock, modifier)
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(GAP)) {
        for (pair in tiles.chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(GAP)) {
                for (tile in pair) tile(Modifier.weight(1f))
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

private val TILE_HEIGHT = 158.dp

@Composable
private fun SensorTile(
    title: String, value: String, detail: String, @DrawableRes icon: Int, color: Color, modifier: Modifier,
    highlighted: Boolean = false, level: Int? = null,
) {
    HearthCard(modifier.height(TILE_HEIGHT).semantics(mergeDescendants = true) {}) {
        IconBadge(icon, color, filled = highlighted)
        Spacer(Modifier.height(10.dp))
        TileText(title, value, detail)
        if (level != null) {
            val shown by animateFloatAsState(level / 100f, label = "level")
            Spacer(Modifier.weight(1f))
            LinearProgressIndicator(
                progress = { shown },
                Modifier.fillMaxWidth().clearAndSetSemantics {},
                color = color, trackColor = color.copy(alpha = 0.18f), drawStopIndicator = {},
            )
        }
    }
}

@Composable
private fun TileText(title: String, value: String, detail: String) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Text(title, style = MaterialTheme.typography.labelMedium, color = muted)
    Text(value, style = MaterialTheme.typography.titleLarge.tabular, maxLines = 1)
    Text(detail, style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun LockTile(
    locked: Boolean, isPending: Boolean, enabled: Boolean, haptics: Boolean, setLock: (Boolean) -> Unit, modifier: Modifier,
) {
    val feedback = LocalHapticFeedback.current
    HearthCard(
        modifier
            .height(TILE_HEIGHT)
            .alpha(if (enabled) 1f else 0.55f)
            .clip(MaterialTheme.shapes.large)
            .clickable(enabled = enabled, onClickLabel = if (locked) "Unlock" else "Lock", role = Role.Button) {
                if (haptics) feedback.performHapticFeedback(HapticFeedbackType.Confirm)
                setLock(!locked)
            },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(
                if (locked) R.drawable.ic_lock_filled else R.drawable.ic_lock_open_filled,
                MaterialTheme.hearth.lock, filled = locked,
            )
            Spacer(Modifier.weight(1f))
            if (isPending) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
        Spacer(Modifier.height(10.dp))
        TileText("Door lock", if (locked) "Locked" else "Unlocked", if (locked) "Tap to unlock" else "Tap to lock")
    }
}
