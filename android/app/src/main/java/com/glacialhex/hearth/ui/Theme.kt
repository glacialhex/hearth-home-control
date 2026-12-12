package com.glacialhex.hearth.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Colours with a fixed meaning in Hearth, the same ones as in the iOS app. */
@Immutable
data class HearthColors(
    val ember: Color,
    val alarm: Color,
    val lampOn: Color = Color(0xFFFFB333),
    val onLamp: Color = Color(0xFF2E1A00),
    val plugOn: Color = Color(0xFF33C78C),
    val onPlug: Color = Color(0xFF00281A),
    val doorOpen: Color = Color(0xFFFF8C33),
    val doorClosed: Color = Color(0xFF40B873),
    /** "Door open" as text needs more contrast than the badge colour has on white. */
    val doorOpenText: Color,
    val alarmCard: Color = Color(0xFFD93A36),
    val gasCard: Color = Color(0xFF8E44C9),
    val motion: Color = Color(0xFF2BB3C0),
    val light: Color = Color(0xFFE5A800),
    val gas: Color = Color(0xFFAF6BE0),
    val lock: Color = Color(0xFF6B6BE5),
    val demo: Color,
    val good: Color = Color(0xFF34B35A),
)

private val LightHearthColors = HearthColors(
    ember = Color(0xFFF0801C),
    alarm = Color(0xFFD12F2B),
    doorOpenText = Color(0xFFB95300),
    demo = Color(0xFF1769D2),
)

private val DarkHearthColors = HearthColors(
    ember = Color(0xFFFF9F47),
    alarm = Color(0xFFFF6A63),
    doorOpenText = Color(0xFFFF9A4D),
    demo = Color(0xFF6FB1FF),
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFFA84E00),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDCC2),
    onPrimaryContainer = Color(0xFF351400),
    secondary = Color(0xFF74594A),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFDCC2),
    onSecondaryContainer = Color(0xFF351400),
    background = Color(0xFFF3F1EE),
    onBackground = Color(0xFF1C1B1A),
    surface = Color(0xFFF3F1EE),
    onSurface = Color(0xFF1C1B1A),
    surfaceVariant = Color(0xFFE9E5E0),
    onSurfaceVariant = Color(0xFF5F5A55),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFFBFAF8),
    surfaceContainerHigh = Color(0xFFEFEBE6),
    surfaceContainerHighest = Color(0xFFE6E1DB),
    outline = Color(0xFF8A847D),
    outlineVariant = Color(0xFFDDD7D0),
    error = Color(0xFFC0281F),
    // Snackbars.
    inverseSurface = Color(0xFF33302D),
    inverseOnSurface = Color(0xFFF5F0EB),
    inversePrimary = Color(0xFFFFB77C),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFFF9F47),
    onPrimary = Color(0xFF331600),
    primaryContainer = Color(0xFF5A2F08),
    onPrimaryContainer = Color(0xFFFFDCC2),
    secondary = Color(0xFFE5BFA9),
    onSecondary = Color(0xFF422B1E),
    secondaryContainer = Color(0xFF4A3222),
    onSecondaryContainer = Color(0xFFFFDCC2),
    background = Color(0xFF0B0A09),
    onBackground = Color(0xFFF2EFEC),
    surface = Color(0xFF0B0A09),
    onSurface = Color(0xFFF2EFEC),
    surfaceVariant = Color(0xFF2B2927),
    onSurfaceVariant = Color(0xFFABA5A0),
    surfaceContainerLowest = Color(0xFF060505),
    surfaceContainerLow = Color(0xFF1C1B1A),
    surfaceContainer = Color(0xFF171615),
    surfaceContainerHigh = Color(0xFF2B2927),
    surfaceContainerHighest = Color(0xFF383532),
    outline = Color(0xFF8A847D),
    outlineVariant = Color(0xFF383532),
    error = Color(0xFFFF8A80),
    // Snackbars: a raised dark card, not Material's near-white one.
    inverseSurface = Color(0xFF383532),
    inverseOnSurface = Color(0xFFF2EFEC),
    inversePrimary = Color(0xFFFF9F47),
)

private val HearthShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private val HearthTypography = Typography().run {
    copy(
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.Bold),
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = titleSmall.copy(fontWeight = FontWeight.SemiBold),
    )
}

/** Digits of equal width, so changing numbers don't make the text jump. */
val TextStyle.tabular: TextStyle get() = copy(fontFeatureSettings = "tnum")

private val LocalHearthColors = staticCompositionLocalOf { LightHearthColors }

val MaterialTheme.hearth: HearthColors
    @Composable @ReadOnlyComposable get() = LocalHearthColors.current

@Composable
fun HearthTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalHearthColors provides if (dark) DarkHearthColors else LightHearthColors) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            shapes = HearthShapes,
            typography = HearthTypography,
            content = content,
        )
    }
}
