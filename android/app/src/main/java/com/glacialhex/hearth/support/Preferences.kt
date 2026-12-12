package com.glacialhex.hearth.support

import android.content.Context
import androidx.core.content.edit
import com.glacialhex.hearth.link.LinkKind
import com.glacialhex.hearth.model.AlertSettings
import com.glacialhex.hearth.model.TemperatureUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The choices on the Settings screen. */
data class Settings(
    override val unit: TemperatureUnit = TemperatureUnit.CELSIUS,
    override val temperatureAlerts: Boolean = true,
    override val gasAlerts: Boolean = true,
    override val doorAlerts: Boolean = false,
    val haptics: Boolean = true,
) : AlertSettings

/** The last board connected over Bluetooth, for reconnecting. */
data class RememberedBoard(val kind: LinkKind, val address: String, val name: String)

/** Settings and the last board, kept in SharedPreferences. */
class Preferences(context: Context) : AlertSettings {
    private val store = context.getSharedPreferences("hearth", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    private val _board = MutableStateFlow(loadBoard())
    val board: StateFlow<RememberedBoard?> = _board.asStateFlow()

    override val unit get() = _settings.value.unit
    override val temperatureAlerts get() = _settings.value.temperatureAlerts
    override val gasAlerts get() = _settings.value.gasAlerts
    override val doorAlerts get() = _settings.value.doorAlerts

    fun update(change: (Settings) -> Settings) {
        val new = change(_settings.value)
        _settings.value = new
        store.edit {
            putString(UNIT, new.unit.name)
            putBoolean(TEMPERATURE_ALERTS, new.temperatureAlerts)
            putBoolean(GAS_ALERTS, new.gasAlerts)
            putBoolean(DOOR_ALERTS, new.doorAlerts)
            putBoolean(HAPTICS, new.haptics)
        }
    }

    fun remember(board: RememberedBoard?) {
        _board.value = board
        store.edit {
            putString(BOARD_KIND, board?.kind?.name)
            putString(BOARD_ADDRESS, board?.address)
            putString(BOARD_NAME, board?.name)
        }
    }

    /** The link to bring back at the next launch; null after "Disconnect". */
    var lastLink: LinkKind?
        get() = kind(LAST_LINK)
        set(value) = store.edit { putString(LAST_LINK, value?.name) }

    private fun load(): Settings {
        val defaults = Settings()
        return Settings(
            unit = TemperatureUnit.entries.firstOrNull { it.name == store.getString(UNIT, null) } ?: defaults.unit,
            temperatureAlerts = store.getBoolean(TEMPERATURE_ALERTS, defaults.temperatureAlerts),
            gasAlerts = store.getBoolean(GAS_ALERTS, defaults.gasAlerts),
            doorAlerts = store.getBoolean(DOOR_ALERTS, defaults.doorAlerts),
            haptics = store.getBoolean(HAPTICS, defaults.haptics),
        )
    }

    private fun loadBoard(): RememberedBoard? {
        val kind = kind(BOARD_KIND) ?: return null
        val address = store.getString(BOARD_ADDRESS, null) ?: return null
        return RememberedBoard(kind, address, store.getString(BOARD_NAME, null) ?: "Board")
    }

    private fun kind(key: String) = LinkKind.entries.firstOrNull { it.name == store.getString(key, null) }

    private companion object {
        const val UNIT = "unit"
        const val TEMPERATURE_ALERTS = "alerts.temperature"
        const val GAS_ALERTS = "alerts.gas"
        const val DOOR_ALERTS = "alerts.door"
        const val HAPTICS = "haptics"
        const val LAST_LINK = "link.last"
        const val BOARD_KIND = "board.kind"
        const val BOARD_ADDRESS = "board.address"
        const val BOARD_NAME = "board.name"
    }
}
