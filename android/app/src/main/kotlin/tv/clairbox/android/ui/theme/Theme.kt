package tv.clairbox.android.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Colours Material 3 has no role for: status colours and their soft backgrounds, and the muted text. */
@Immutable
data class ClairboxColors(
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val danger: Color,
    val dangerContainer: Color,
    val mutedText: Color,
    val border: Color,
    val isDark: Boolean,
)

private val LocalClairboxColors = staticCompositionLocalOf {
    ClairboxColors(
        success = ClairboxPalette.Dark.success,
        successContainer = ClairboxPalette.Dark.successContainer,
        warning = ClairboxPalette.Dark.warning,
        warningContainer = ClairboxPalette.Dark.warningContainer,
        danger = ClairboxPalette.Dark.danger,
        dangerContainer = ClairboxPalette.Dark.dangerContainer,
        mutedText = ClairboxPalette.Dark.mutedText,
        border = ClairboxPalette.Dark.border,
        isDark = true,
    )
}

/** Access to the Clairbox-only colours: `ClairboxTheme.colors.success`. */
object ClairboxTheme {
    val colors: ClairboxColors
        @Composable get() = LocalClairboxColors.current
}

private val DarkScheme: ColorScheme = with(ClairboxPalette.Dark) {
    darkColorScheme(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = selectedSurface,
        onPrimaryContainer = text,
        secondary = accent,
        onSecondary = onAccent,
        secondaryContainer = surfaceRaised,
        onSecondaryContainer = text,
        tertiary = success,
        onTertiary = onAccent,
        background = background,
        onBackground = text,
        surface = background,
        onSurface = text,
        surfaceVariant = surfaceRaised,
        onSurfaceVariant = mutedText,
        surfaceTint = Color.Transparent,
        surfaceContainerLowest = background,
        surfaceContainerLow = surface,
        surfaceContainer = surface,
        surfaceContainerHigh = surfaceRaised,
        surfaceContainerHighest = surfaceRaised,
        outline = hoverBorder,
        outlineVariant = border,
        error = danger,
        onError = onAccent,
        errorContainer = dangerContainer,
        onErrorContainer = text,
    )
}

private val LightScheme: ColorScheme = with(ClairboxPalette.Light) {
    lightColorScheme(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = selectedSurface,
        onPrimaryContainer = text,
        secondary = accent,
        onSecondary = onAccent,
        secondaryContainer = surfaceRaised,
        onSecondaryContainer = text,
        tertiary = success,
        onTertiary = onAccent,
        background = background,
        onBackground = text,
        surface = background,
        onSurface = text,
        surfaceVariant = surfaceRaised,
        onSurfaceVariant = mutedText,
        surfaceTint = Color.Transparent,
        surfaceContainerLowest = surface,
        surfaceContainerLow = surface,
        surfaceContainer = surface,
        surfaceContainerHigh = surfaceRaised,
        surfaceContainerHighest = surfaceRaised,
        outline = hoverBorder,
        outlineVariant = border,
        error = danger,
        onError = onAccent,
        errorContainer = dangerContainer,
        onErrorContainer = text,
    )
}

private val DarkExtras = with(ClairboxPalette.Dark) {
    ClairboxColors(success, successContainer, warning, warningContainer, danger, dangerContainer, mutedText, border, isDark = true)
}

private val LightExtras = with(ClairboxPalette.Light) {
    ClairboxColors(success, successContainer, warning, warningContainer, danger, dangerContainer, mutedText, border, isDark = false)
}

/** Radii of the desktop tokens (control 6, choice 8, card 10, chip 18), rounded up a little for touch. */
private val ClairboxShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** Larger than Material's defaults: the app is made for beginners, often reading at arm's length. */
private val ClairboxTypography: Typography = Typography().let { base ->
    base.copy(
        headlineLarge = base.headlineLarge.copy(fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold),
        headlineMedium = base.headlineMedium.copy(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold),
        headlineSmall = base.headlineSmall.copy(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold),
        titleLarge = base.titleLarge.copy(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
        titleSmall = base.titleSmall.copy(fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
        bodyLarge = base.bodyLarge.copy(fontSize = 17.sp, lineHeight = 26.sp),
        bodyMedium = base.bodyMedium.copy(fontSize = 15.sp, lineHeight = 22.sp),
        bodySmall = base.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
        labelLarge = base.labelLarge.copy(fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
        labelMedium = base.labelMedium.copy(fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold),
    )
}

/**
 * The Clairbox theme: brand colours in light and dark (following the system), never the wallpaper's dynamic colours,
 * so that the app always looks like Clairbox.
 */
@Composable
fun ClairboxTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalClairboxColors provides if (darkTheme) DarkExtras else LightExtras) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkScheme else LightScheme,
            shapes = ClairboxShapes,
            typography = ClairboxTypography,
            content = content,
        )
    }
}
