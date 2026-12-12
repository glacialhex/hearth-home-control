package com.glacialhex.hearth.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glacialhex.hearth.HearthApp
import com.glacialhex.hearth.R
import com.glacialhex.hearth.model.HomeState
import com.glacialhex.hearth.support.Settings
import java.util.Locale

private enum class Window(val minutes: Int) {
    FIVE(5), FIFTEEN(15), THIRTY(30);

    val millis get() = minutes * ChartMath.MINUTE
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TemperatureScreen(app: HearthApp, state: HomeState, settings: Settings, navigator: Navigator) {
    val history by app.store.history.collectAsStateWithLifecycle()
    var window by rememberSaveable { mutableStateOf(Window.FIVE) }
    val unit = settings.unit
    val newest = history.lastOrNull()?.time ?: 0
    val samples = history.filter { it.time >= newest - window.millis }
    val values = samples.map { unit.convert(it.celsius) }
    val hearth = MaterialTheme.hearth

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Temperature") },
            navigationIcon = {
                IconButton(navigator.back) { HearthIcon(R.drawable.ic_arrow_back, description = "Back") }
            },
        )
        ReadableWidth {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                HearthCard {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        Window.entries.forEachIndexed { index, choice ->
                            SegmentedButton(
                                selected = window == choice,
                                onClick = { window = choice },
                                shape = SegmentedButtonDefaults.itemShape(index, Window.entries.size),
                                icon = {},
                            ) { Text("${choice.minutes} min") }
                        }
                    }
                    Box(Modifier.fillMaxWidth().padding(vertical = 16.dp).height(250.dp), contentAlignment = Alignment.Center) {
                        if (samples.size < 2) {
                            EmptyState(R.drawable.ic_show_chart, "No readings yet", "Readings appear here once a second while connected.")
                        } else {
                            TemperatureChart(
                                samples, window.millis, state.limit, unit,
                                color = if (state.alarm) hearth.alarm else hearth.ember,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    Row(Modifier.height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                        val stat = Modifier.weight(1f)
                        Stat("Now", state.temperature?.let(unit::convert), stat)
                        VerticalDivider()
                        Stat("Low", values.minOrNull(), stat)
                        VerticalDivider()
                        Stat("Average", values.takeIf { it.isNotEmpty() }?.average(), stat)
                        VerticalDivider()
                        Stat("High", values.maxOrNull(), stat)
                    }
                }
                SectionCard(
                    title = null,
                    footer = "The LM35 sensor is read 10 times a second and averaged; the board reports once a second. " +
                        "Readings are kept for 30 minutes while the app is connected.",
                ) {
                    SettingRow("Alarm limit", onClick = navigator.limit) {
                        RowValue(state.limit?.let { unit.formatWhole(it, withUnit = true) } ?: "—")
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    SettingRow("Alarm") {
                        if (state.alarm) RowValue("Above limit", hearth.alarm) else RowValue("Normal")
                    }
                }
            }
        }
    }
}

/** [value] is already in the chosen unit. */
@Composable
private fun Stat(title: String, value: Double?, modifier: Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value?.let { "%.1f°".format(Locale.US, it) } ?: "—", style = MaterialTheme.typography.titleMedium.tabular)
    }
}
