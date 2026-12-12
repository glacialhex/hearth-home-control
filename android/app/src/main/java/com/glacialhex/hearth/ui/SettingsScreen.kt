package com.glacialhex.hearth.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glacialhex.hearth.BuildConfig
import com.glacialhex.hearth.HearthApp
import com.glacialhex.hearth.R
import com.glacialhex.hearth.link.DemoBoard
import com.glacialhex.hearth.link.LinkKind
import com.glacialhex.hearth.model.HomeState
import com.glacialhex.hearth.model.TemperatureUnit
import com.glacialhex.hearth.support.Settings

private const val REPOSITORY = "https://github.com/glacialhex/hearth-home-control"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(app: HearthApp, state: HomeState, settings: Settings, navigator: Navigator) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection)) {
        LargeTopAppBar(title = { Text("Settings") }, scrollBehavior = scroll)
        ReadableWidth {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                BoardSection(app, state, navigator)
                app.connector.demo?.takeIf { state.linkKind == LinkKind.DEMO }?.let { DemoSection(it, state.isConnected) }
                SectionCard("Temperature") {
                    UnitRow(settings.unit) { unit -> app.preferences.update { it.copy(unit = unit) } }
                    SettingRow("Alarm limit", enabled = state.isConnected, onClick = navigator.limit) {
                        RowValue(state.limit?.let { settings.unit.formatWhole(it, withUnit = true) } ?: "—")
                    }
                }
                SectionCard("Alerts", footer = "Notifications arrive while Hearth is in the background and connected to the board.") {
                    val update = app.preferences::update
                    SwitchRow("Temperature alarm", settings.temperatureAlerts) { on -> update { it.copy(temperatureAlerts = on) } }
                    SwitchRow("Gas alarm", settings.gasAlerts) { on -> update { it.copy(gasAlerts = on) } }
                    SwitchRow("Door opened", settings.doorAlerts) { on -> update { it.copy(doorAlerts = on) } }
                    SwitchRow("Haptics", settings.haptics) { on -> update { it.copy(haptics = on) } }
                }
                SectionCard("Tools") {
                    SettingRow("Console", icon = R.drawable.ic_terminal, onClick = { navigator.open(Screen.CONSOLE) }) {
                        HearthIcon(R.drawable.ic_chevron_right, tint = MaterialTheme.colorScheme.outline)
                    }
                    SettingRow(
                        "Ask the board for its status", icon = R.drawable.ic_refresh,
                        enabled = state.isConnected, onClick = app.store::refresh,
                    )
                }
                SectionCard(
                    "About",
                    footer = "Hearth is the companion app for a TM4C123 LaunchPad home-appliance controller built for " +
                        "CSE322, Introduction to Embedded Systems, Ain Shams University.",
                ) {
                    SettingRow("Version") { RowValue("${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})") }
                    SettingRow("Source code and wiring guide", icon = R.drawable.ic_code, onClick = {
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, REPOSITORY.toUri()))
                        } catch (_: ActivityNotFoundException) {
                            // No browser installed.
                        }
                    })
                }
            }
        }
    }
}

@Composable
private fun BoardSection(app: HearthApp, state: HomeState, navigator: Navigator) {
    val board by app.preferences.board.collectAsStateWithLifecycle()
    var confirmForget by remember { mutableStateOf(false) }
    val isBluetooth = state.linkKind == LinkKind.BLE || state.linkKind == LinkKind.CLASSIC
    val danger = MaterialTheme.colorScheme.error

    SectionCard("Board") {
        SettingRow("Status") { ConnectionPill(state) }
        if (isBluetooth) {
            SettingRow("Link") { RowValue(if (state.linkKind == LinkKind.CLASSIC) "Bluetooth Classic" else "Bluetooth LE") }
        }
        state.firmware?.let { SettingRow("Firmware") { RowValue(it) } }
        if (state.isConnected) SettingRow("Status display") { RowValue(if (state.hasDisplay) "Connected" else "Not fitted") }
        SettingRow(
            if (isBluetooth) "Choose another board" else "Connect to a board",
            icon = R.drawable.ic_sensors, onClick = navigator.connect,
        )
        if (state.linkKind != LinkKind.DEMO) {
            SettingRow("Use the demo board", icon = R.drawable.ic_auto_awesome, onClick = app.connector::useDemo)
        }
        if (state.linkKind != null) {
            SettingRow(
                if (state.linkKind == LinkKind.DEMO) "Stop the demo" else "Disconnect",
                icon = R.drawable.ic_cancel, color = danger, onClick = app.connector::disconnect,
            )
        }
        if (board != null && state.linkKind != LinkKind.DEMO) {
            SettingRow("Forget ${board?.name}", icon = R.drawable.ic_delete, color = danger, onClick = { confirmForget = true })
        }
    }
    if (confirmForget) {
        AlertDialog(
            onDismissRequest = { confirmForget = false },
            title = { Text("Forget this board?") },
            text = { Text("Hearth stops reconnecting to it. You can choose it again from Connect.") },
            confirmButton = {
                TextButton({
                    confirmForget = false
                    app.connector.forget()
                }) { Text("Forget board", color = danger) }
            },
            dismissButton = { TextButton({ confirmForget = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun DemoSection(demo: DemoBoard, enabled: Boolean) = SectionCard(
    "Demo board",
    footer = "The demo board follows the same protocol as the real firmware. Door events it creates are marked DEMO in the log.",
) {
    SettingRow("Open or close the door", icon = R.drawable.ic_door_open, enabled = enabled, onClick = demo::toggleDoor)
    SettingRow("Heat the room past the limit", icon = R.drawable.ic_device_thermostat, enabled = enabled, onClick = demo::heatRoom)
    SettingRow("Walk past the motion sensor", icon = R.drawable.ic_directions_walk, enabled = enabled, onClick = demo::triggerMotion)
    SettingRow("Simulate a gas leak", icon = R.drawable.ic_detector_smoke, enabled = enabled, onClick = demo::leakGas)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UnitRow(unit: TemperatureUnit, onChange: (TemperatureUnit) -> Unit) {
    SettingRow("Unit") {
        SingleChoiceSegmentedButtonRow {
            TemperatureUnit.entries.forEachIndexed { index, choice ->
                SegmentedButton(
                    selected = unit == choice,
                    onClick = { onChange(choice) },
                    shape = SegmentedButtonDefaults.itemShape(index, TemperatureUnit.entries.size),
                    icon = {},
                ) { Text(choice.symbol) }
            }
        }
    }
}

@Composable
private fun SwitchRow(title: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.toggleable(on, role = Role.Switch, onValueChange = onChange)) {
        SettingRow(title) { Switch(on, onCheckedChange = null) }
    }
}
