package com.glacialhex.hearth.ui

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glacialhex.hearth.HearthApp
import com.glacialhex.hearth.R
import com.glacialhex.hearth.model.ConsoleEntry
import com.glacialhex.hearth.model.HomeState
import kotlinx.coroutines.launch

private val QUICK = listOf("STATUS?", "LAMP:1", "LAMP:0", "PLUG:1", "PLUG:0", "LIMIT:30")

/** Every line sent and received, for checking the protocol by hand. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConsoleScreen(app: HearthApp, state: HomeState, navigator: Navigator) {
    val entries by app.store.console.collectAsStateWithLifecycle()
    val list = rememberLazyListState()
    val time = rememberTimeFormat()
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var draft by rememberSaveable { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }

    // Follow new lines, unless the person scrolled up to read older ones. The list is
    // drawn upside down, so the newest line is item 0. Only a finished scroll changes
    // this: a STATUS? reply adds a dozen lines at once and must not look like scrolling.
    var follow by remember { mutableStateOf(true) }
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress }.collect { scrolling ->
            if (!scrolling) follow = list.firstVisibleItemIndex <= 2
        }
    }
    LaunchedEffect(entries.lastOrNull()?.id) {
        if (follow && !list.isScrollInProgress) list.scrollToItem(0)
    }
    fun send(command: String) {
        follow = true  // show the reply
        app.store.sendRaw(command)
    }
    fun sendDraft() {
        if (draft.isBlank() || !state.isConnected) return
        send(draft)
        draft = ""
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        TopAppBar(
            title = { Text("Console") },
            navigationIcon = {
                IconButton(navigator.back) { HearthIcon(R.drawable.ic_arrow_back, description = "Back") }
            },
            actions = {
                IconButton({ menu = true }) { HearthIcon(R.drawable.ic_more_vert, description = "More") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Copy all") },
                        leadingIcon = { HearthIcon(R.drawable.ic_content_copy) },
                        onClick = {
                            menu = false
                            val text = entries.joinToString("\n") { "${time.stamp(it.time)} ${it.direction.arrow} ${it.text}" }
                            scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Hearth console", text))) }
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Clear") },
                        leadingIcon = { HearthIcon(R.drawable.ic_delete) },
                        onClick = {
                            menu = false
                            app.store.clearConsole()
                        },
                    )
                }
            },
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (entries.isEmpty()) {
                EmptyState(R.drawable.ic_terminal, "Nothing yet", "Lines to and from the board appear here.", Modifier.align(Alignment.Center))
            }
            SelectionContainer {
                LazyColumn(
                    Modifier.fillMaxSize(), list, reverseLayout = true,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    items(entries.asReversed(), key = { it.id }) { ConsoleLine(it, time) }
                }
            }
        }
        Column(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (command in QUICK) {
                    SuggestionChip({ send(command) }, { Text(command, fontFamily = FontFamily.Monospace) })
                }
            }
            Row(
                Modifier.padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    draft, { draft = it }, Modifier.weight(1f),
                    placeholder = { Text("Command, e.g. LIMIT:28") },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                    singleLine = true,
                    shape = CircleShape,
                    keyboardOptions = KeyboardOptions(
                        KeyboardCapitalization.Characters, autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Send,
                    ),
                    keyboardActions = KeyboardActions(onSend = { sendDraft() }),
                )
                FilledIconButton(::sendDraft, enabled = draft.isNotBlank() && state.isConnected) {
                    HearthIcon(R.drawable.ic_arrow_upward, description = "Send")
                }
            }
        }
    }
}

@Composable
private fun ConsoleLine(entry: ConsoleEntry, time: TimeFormat) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val arrow = when (entry.direction) {
        ConsoleEntry.Direction.SENT -> MaterialTheme.hearth.ember
        ConsoleEntry.Direction.RECEIVED -> MaterialTheme.hearth.good
        ConsoleEntry.Direction.NOTE -> muted
    }
    val style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)
    Row(Modifier.padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(time.stamp(entry.time), color = muted, style = style)
        Text(entry.direction.arrow, color = arrow, style = style)
        Text(
            entry.text, style = style,
            color = if (entry.direction == ConsoleEntry.Direction.NOTE) muted else MaterialTheme.colorScheme.onSurface,
        )
    }
}
