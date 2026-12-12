package com.glacialhex.hearth.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glacialhex.hearth.R
import com.glacialhex.hearth.model.HomeState
import com.glacialhex.hearth.model.TemperatureUnit
import kotlinx.coroutines.launch

private val RANGE = -40..125
private val PRESETS = listOf(25, 28, 30, 35, 40)

/** Sets the temperature limit. The protocol takes whole degrees Celsius, so this does too. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LimitSheet(state: HomeState, unit: TemperatureUnit, setLimit: (Int) -> Unit, onClose: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var chosen by rememberSaveable { mutableStateOf<Int?>(null) }
    val value = chosen ?: state.limit ?: 30
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    ModalBottomSheet(onClose, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Temperature limit", style = MaterialTheme.typography.titleLarge)
                Text("Alert me when the room is warmer than", style = MaterialTheme.typography.bodyMedium, color = muted)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalIconButton({ chosen = (value - 1).coerceIn(RANGE) }, Modifier.size(56.dp)) {
                    HearthIcon(R.drawable.ic_remove, description = "Decrease limit")
                }
                Column(Modifier.widthIn(min = 150.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "$value°", fontSize = 64.sp, lineHeight = 72.sp, fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.displayLarge.tabular,
                    )
                    Text(
                        if (unit == TemperatureUnit.CELSIUS) "Celsius" else "Celsius · ${unit.formatWhole(value, withUnit = true)}",
                        style = MaterialTheme.typography.bodySmall, color = muted, textAlign = TextAlign.Center,
                    )
                }
                FilledTonalIconButton({ chosen = (value + 1).coerceIn(RANGE) }, Modifier.size(56.dp)) {
                    HearthIcon(R.drawable.ic_add, description = "Increase limit")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (preset in PRESETS) {
                    FilterChip(selected = preset == value, onClick = { chosen = preset }, label = { Text("$preset°") })
                }
            }
            Button(
                onClick = {
                    setLimit(value)
                    scope.launch { sheet.hide() }.invokeOnCompletion { onClose() }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = state.isConnected && value != state.limit,
                contentPadding = PaddingValues(14.dp),
            ) { Text("Set limit") }
        }
    }
}
