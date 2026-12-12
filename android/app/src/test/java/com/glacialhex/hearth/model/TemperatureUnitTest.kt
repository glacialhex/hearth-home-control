package com.glacialhex.hearth.model

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class TemperatureUnitTest {
    @Test fun formatsBothUnits() {
        assertEquals("27.5°", TemperatureUnit.CELSIUS.format(27.5))
        assertEquals("81.5 °F", TemperatureUnit.FAHRENHEIT.format(27.5, withUnit = true))
        assertEquals("86°", TemperatureUnit.FAHRENHEIT.formatWhole(30))
        assertEquals("-5 °C", TemperatureUnit.CELSIUS.formatWhole(-5, withUnit = true))
    }

    @Test fun digitsDoNotFollowThePhonesLanguage() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG-u-nu-arab"))
            assertEquals("27.5 °C", TemperatureUnit.CELSIUS.format(27.5, withUnit = true))
        } finally {
            Locale.setDefault(before)
        }
    }
}
