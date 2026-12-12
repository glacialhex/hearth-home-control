package com.glacialhex.hearth.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glacialhex.hearth.HearthApp
import com.glacialhex.hearth.R
import com.glacialhex.hearth.link.BluetoothAccess
import com.glacialhex.hearth.link.FoundDevice
import com.glacialhex.hearth.link.LinkKind
import com.glacialhex.hearth.link.LinkStatus
import com.glacialhex.hearth.link.ScanState.Problem
import com.glacialhex.hearth.model.HomeState

/** Lists boards in range, over both kinds of Bluetooth, and connects to the one tapped. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectSheet(app: HearthApp, state: HomeState, onClose: () -> Unit) {
    val context = LocalContext.current
    val scanner = app.connector.scanner
    val scan by scanner.state.collectAsStateWithLifecycle()
    val board by app.preferences.board.collectAsStateWithLifecycle()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showOthers by rememberSaveable { mutableStateOf(false) }
    var picked by remember { mutableStateOf<FoundDevice?>(null) }
    val askPermission = rememberBluetoothPermission(onGranted = scanner::start)

    LaunchedEffect(Unit) { if (!BluetoothAccess.canScan(context)) askPermission() }
    // Scanning drains the battery, so it runs only while this sheet is on screen.
    LifecycleStartEffect(Unit) {
        scanner.start()
        onStopOrDispose { scanner.stop() }
    }
    // Close once the board that was tapped is connected.
    LaunchedEffect(state.status) {
        if (picked != null && state.isConnected && state.linkKind == picked?.kind) {
            sheet.hide()
            onClose()
        }
    }

    val (boards, others) = scan.devices.sortedByDescending { it.rssi ?: -200 }.partition { it.isLikelyBoard }
    val connect = { device: FoundDevice ->
        picked = device
        app.connector.connect(device)
    }
    @Composable
    fun Device(device: FoundDevice) {
        val isCurrent = state.linkKind == device.kind && board?.address == device.address
        DeviceRow(device, state.status.takeIf { isCurrent }) { connect(device) }
    }

    ModalBottomSheet(onClose, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text("Connect", Modifier.padding(start = 16.dp), style = MaterialTheme.typography.headlineSmall)

            when (scan.problem) {
                null -> SectionCard(
                    "Boards nearby",
                    footer = "Power the board and keep the phone within a few metres. An HC-05 that isn't listed " +
                        "may need pairing first, in Bluetooth settings. Its PIN is usually 1234.",
                ) {
                    for (device in boards) Device(device)
                    if (boards.isEmpty()) Searching()
                    SettingRow("Pair in Bluetooth settings", icon = R.drawable.ic_bluetooth, onClick = { openBluetoothSettings(context) })
                }
                else -> ScanProblem(scan.problem!!, askAgain = scanner::start)
            }

            if (others.isNotEmpty()) {
                SectionCard(title = null) {
                    SettingRow("Other Bluetooth devices", onClick = { showOthers = !showOthers }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RowValue("${others.size}")
                            HearthIcon(R.drawable.ic_chevron_right, Modifier.rotate(if (showOthers) 90f else 0f))
                        }
                    }
                    AnimatedVisibility(showOthers) { Column { for (device in others) Device(device) } }
                }
            }

            SectionCard(title = null, footer = "The demo board simulates the sensors and relays inside the app.") {
                SettingRow("Use the demo board", icon = R.drawable.ic_auto_awesome, onClick = {
                    app.connector.useDemo()
                    onClose()
                })
            }
        }
    }
}

@Composable
private fun Searching() {
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
        Text(
            "Looking for an HC-05, HM-10 or Hearth Bridge…",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DeviceRow(device: FoundDevice, status: LinkStatus?, onClick: () -> Unit) {
    val hearth = MaterialTheme.hearth
    val details = listOfNotNull(
        if (device.kind == LinkKind.CLASSIC) "Bluetooth Classic" else "Bluetooth LE",
        if (device.isPaired) "paired" else null,
        device.rssi?.let { "$it dBm" },
    ).joinToString(" · ")
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = "Connect", onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(
            if (device.isLikelyBoard) R.drawable.ic_memory_filled else R.drawable.ic_bluetooth,
            if (device.isLikelyBoard) hearth.ember else MaterialTheme.colorScheme.outline, filled = device.isLikelyBoard,
        )
        Column(Modifier.weight(1f)) {
            Text(device.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(details, style = MaterialTheme.typography.bodySmall.tabular, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        when {
            status is LinkStatus.Connecting -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
            status is LinkStatus.Connected -> HearthIcon(R.drawable.ic_check_circle_filled, tint = hearth.good, description = "Connected")
            device.rssi != null -> SignalBars(device.rssi)
        }
    }
}

@Composable
private fun ScanProblem(problem: Problem, askAgain: () -> Unit) {
    val (title, text) = when (problem) {
        Problem.NO_BLUETOOTH -> "No Bluetooth" to "This device has no Bluetooth. You can still use the demo board."
        Problem.NOT_ALLOWED -> "Bluetooth isn't allowed" to "Hearth uses Bluetooth only to find your board and talk to it."
        Problem.BLUETOOTH_OFF -> "Bluetooth is off" to "Turn it on to look for your board."
        Problem.LOCATION_OFF -> "Location is off" to "This Android version only lists Bluetooth devices while location is on. Hearth doesn't use your location."
        Problem.FAILED -> "The search didn't start" to "Android limits how often an app can search. Wait half a minute and open this again."
    }
    HearthCard {
        Column(
            Modifier.fillMaxWidth().padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HearthIcon(R.drawable.ic_bluetooth_disabled, tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 40.dp)
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            when (problem) {
                Problem.NOT_ALLOWED -> AllowBluetoothButton(askAgain)
                Problem.BLUETOOTH_OFF -> EnableBluetoothButton(askAgain)
                Problem.LOCATION_OFF -> LocationSettingsButton()
                Problem.NO_BLUETOOTH, Problem.FAILED -> Unit
            }
        }
    }
}
