package com.glacialhex.hearth.model

import java.util.Locale

enum class TemperatureUnit(val symbol: String, val label: String) {
    CELSIUS("°C", "Celsius"),
    FAHRENHEIT("°F", "Fahrenheit");

    fun convert(celsius: Double): Double = if (this == CELSIUS) celsius else celsius * 9 / 5 + 32

    /** "27.5°", or "27.5 °C" with the unit. One decimal, like the board sends. */
    fun format(celsius: Double, withUnit: Boolean = false): String = text(celsius, decimals = 1, withUnit)

    /** "30°", or "30 °C" with the unit. For limits, which are whole degrees. */
    fun formatWhole(celsius: Int, withUnit: Boolean = false): String = text(celsius.toDouble(), decimals = 0, withUnit)

    private fun text(celsius: Double, decimals: Int, withUnit: Boolean): String {
        // The app's text is English, so its digits are too, whatever the phone's language.
        val number = String.format(Locale.US, "%.${decimals}f", convert(celsius))
        return if (withUnit) "$number $symbol" else "$number°"
    }
}
