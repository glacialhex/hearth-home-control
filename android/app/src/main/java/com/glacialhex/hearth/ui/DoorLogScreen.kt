package com.glacialhex.hearth.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glacialhex.hearth.HearthApp
import com.glacialhex.hearth.R
import com.glacialhex.hearth.model.DoorEntry
import com.glacialhex.hearth.model.DoorEvent
import com.glacialhex.hearth.model.DoorFilter
import com.glacialhex.hearth.model.DoorLogbook
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DoorLogScreen(app: HearthApp) {
    val events by remember { app.doorLog.observeAll() }.collectAsStateWithLifecycle(null)
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var confirmClear by remember { mutableStateOf(false) }
    val shown = events ?: return  // still loading; a flash of "no events" would be wrong

    Column(Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection)) {
        LargeTopAppBar(
            title = { Text("Door Log") },
            actions = {
                if (shown.isNotEmpty()) {
                    LogMenu(
                        hasDemo = shown.any { it.isDemo },
                        onExport = { scope.launch { shareCsv(app, shown) } },
                        onDeleteDemo = { app.editDoorLog { deleteDemo() } },
                        onClear = { confirmClear = true },
                    )
                }
            },
            scrollBehavior = scroll,
        )
        Box(Modifier.fillMaxSize()) {
            if (shown.isEmpty()) {
                EmptyState(
                    R.drawable.ic_door_front, "No door events yet",
                    "Every time the door opens or closes, Hearth saves the time here, even while it's in the background.",
                    Modifier.align(Alignment.Center),
                )
            } else {
                ReadableWidth {
                    EventList(shown) { event ->
                        app.editDoorLog { delete(event.id) }
                        scope.launch {
                            snackbar.currentSnackbarData?.dismiss()
                            val result = snackbar.showSnackbar("Event deleted", "Undo", duration = SnackbarDuration.Long)
                            // Restore it under a new id. With the old one, the list would also restore
                            // the row's swiped-away state, and the row would delete itself again.
                            if (result == SnackbarResult.ActionPerformed) app.editDoorLog { insert(event.copy(id = 0)) }
                        }
                    }
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Delete all ${shown.size} door events?") },
            text = { Text("This can't be undone. Export the log first if you need it.") },
            confirmButton = {
                TextButton({
                    confirmClear = false
                    app.editDoorLog { deleteAll() }
                }) { Text("Delete all", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton({ confirmClear = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun LogMenu(hasDemo: Boolean, onExport: () -> Unit, onDeleteDemo: () -> Unit, onClear: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    @Composable
    fun Item(text: String, icon: Int, onClick: () -> Unit) = DropdownMenuItem(
        text = { Text(text) },
        leadingIcon = { HearthIcon(icon) },
        onClick = {
            open = false
            onClick()
        },
    )
    IconButton({ open = true }) { HearthIcon(R.drawable.ic_more_vert, description = "More") }
    DropdownMenu(open, { open = false }) {
        Item("Export as CSV", R.drawable.ic_share, onExport)
        if (hasDemo) Item("Delete demo events", R.drawable.ic_auto_awesome, onDeleteDemo)
        Item("Clear log", R.drawable.ic_delete, onClear)
    }
}

@Composable
private fun EventList(events: List<DoorEvent>, onDelete: (DoorEvent) -> Unit) {
    var filter by rememberSaveable { mutableStateOf(DoorFilter.ALL) }
    val days = remember(events, filter) { DoorLogbook.days(events, filter) }
    val time = rememberTimeFormat()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
        item(key = "summary") { Summary(events) }
        item(key = "filter") {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
                DoorFilter.entries.forEachIndexed { index, choice ->
                    SegmentedButton(
                        selected = filter == choice,
                        onClick = { filter = choice },
                        shape = SegmentedButtonDefaults.itemShape(index, DoorFilter.entries.size),
                        icon = {},
                    ) { Text(choice.label) }
                }
            }
        }
        for (day in days) {
            item(key = "day-${day.date}") {
                SectionTitle(dayTitle(day.date, LocalDate.now()), Modifier.padding(top = 6.dp).animateItem())
            }
            itemsIndexed(day.entries, key = { _, entry -> entry.event.id }) { index, entry ->
                EventRow(
                    entry, time.withSeconds(entry.event.time),
                    isFirst = index == 0, isLast = index == day.entries.lastIndex,
                    onDelete = { onDelete(entry.event) }, modifier = Modifier.animateItem(),
                )
            }
            item(key = "end-${day.date}") { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun Summary(events: List<DoorEvent>) {
    val now by rememberNow()
    HearthCard {
        Row(Modifier.height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            val item = Modifier.weight(1f)
            SummaryItem("${DoorLogbook.today(events, now).count { it.isOpen }}", "openings today", item)
            VerticalDivider()
            SummaryItem("${events.size}", "events saved", item)
            VerticalDivider()
            SummaryItem(ago(events.first().time, now), "last event", item)
        }
    }
}

@Composable
private fun SummaryItem(value: String, label: String, modifier: Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium.tabular, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** One event; swipe it to the left to delete it. The rows of a day form one card. */
@Composable
private fun EventRow(
    entry: DoorEntry, time: String, isFirst: Boolean, isLast: Boolean, onDelete: () -> Unit, modifier: Modifier,
) {
    val hearth = MaterialTheme.hearth
    val event = entry.event
    val corner = 24.dp
    val shape = when {
        isFirst && isLast -> RoundedCornerShape(corner)
        isFirst -> RoundedCornerShape(topStart = corner, topEnd = corner)
        isLast -> RoundedCornerShape(bottomStart = corner, bottomEnd = corner)
        else -> RectangleShape
    }
    val swipe = rememberSwipeToDismissBoxState()
    SwipeToDismissBox(
        state = swipe,
        backgroundContent = {
            Box(
                Modifier.fillMaxSize().background(hearth.alarmCard).padding(horizontal = 20.dp),
                contentAlignment = Alignment.CenterEnd,
            ) { HearthIcon(R.drawable.ic_delete, tint = Color.White) }
        },
        modifier = modifier.clip(shape).semantics {
            customActions = listOf(CustomAccessibilityAction("Delete") { onDelete(); true })
        },
        enableDismissFromStartToEnd = false,
        onDismiss = { if (it == SwipeToDismissBoxValue.EndToStart) onDelete() },
    ) {
        Column(Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow)) {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 12.dp).semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                IconBadge(
                    if (event.isOpen) R.drawable.ic_door_open_filled else R.drawable.ic_door_front_filled,
                    if (event.isOpen) hearth.doorOpen else hearth.doorClosed,
                )
                Column(Modifier.weight(1f)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (event.isOpen) "Opened" else "Closed", style = MaterialTheme.typography.titleMedium)
                        if (event.isDemo) DemoTag()
                    }
                    if (entry.openFor != null) {
                        Text(
                            "Was open for ${DoorLogbook.duration(entry.openFor)}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(time, style = MaterialTheme.typography.bodyMedium.tabular, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!isLast) HorizontalDivider(Modifier.padding(start = 66.dp, end = 16.dp))
        }
    }
}

@Composable
private fun DemoTag() {
    val color = MaterialTheme.hearth.demo
    Text(
        "DEMO",
        Modifier.background(color.copy(alpha = 0.14f), CircleShape).padding(horizontal = 7.dp, vertical = 1.dp),
        color = color, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
    )
}

/** Writes the log to a file and opens the share sheet with it. */
private fun shareCsv(context: Context, events: List<DoorEvent>) {
    val file = File(context.cacheDir, "exports/Door log.csv")
    file.parentFile?.mkdirs()
    file.writeText(DoorLogbook.csv(events))
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val share = Intent(Intent.ACTION_SEND).apply {
        type = "text/csv"
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newRawUri("Door log", uri)  // lets the share sheet show a preview
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(share, "Export door log").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
