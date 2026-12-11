package com.ytma.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * The app's token set. Components only read roles (surface, accent…) from [LocalAppTheme],
 * never hard-coding colours or corner radii. Later each theme is a JSON file loaded here.
 */
@Immutable
data class AppColors(
    val background: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val onSurface: Color,
    val onSurfaceMuted: Color,
    val accent: Color,
    val onAccent: Color,
    val error: Color,
)

@Immutable
data class AppShapes(
    val artwork: Shape,
    val card: Shape,
    val button: Shape,
    val field: Shape,
)

@Immutable
data class AppTheme(
    val id: String,
    val name: String,
    val colors: AppColors,
    val shapes: AppShapes,
)

val LocalAppTheme = staticCompositionLocalOf<AppTheme> { error("no AppThemeProvider") }

object Themes {
    val Midnight = AppTheme(
        id = "midnight",
        name = "Midnight",
        colors = AppColors(
            background = Color(0xFF0B0D12),
            surface = Color(0xFF141821),
            surfaceHigh = Color(0xFF1D2330),
            onSurface = Color(0xFFE8EAF0),
            onSurfaceMuted = Color(0xFF9AA1B2),
            accent = Color(0xFFFF4E6A),
            onAccent = Color(0xFF14070A),
            error = Color(0xFFFF8A80),
        ),
        shapes = AppShapes(
            artwork = RoundedCornerShape(6.dp),
            card = RoundedCornerShape(12.dp),
            button = RoundedCornerShape(50),
            field = RoundedCornerShape(14.dp),
        ),
    )
}

/** The single place the theme is applied. Material 3 is still mapped so stock widgets (TextField, Slider…) match. */
@Composable
fun AppThemeProvider(theme: AppTheme = Themes.Midnight, content: @Composable () -> Unit) {
    val c = theme.colors
    CompositionLocalProvider(LocalAppTheme provides theme) {
        MaterialTheme(
            colorScheme = darkColorScheme(
                primary = c.accent, onPrimary = c.onAccent,
                background = c.background, onBackground = c.onSurface,
                surface = c.surface, onSurface = c.onSurface,
                surfaceVariant = c.surfaceHigh, onSurfaceVariant = c.onSurfaceMuted,
                error = c.error,
            ),
            content = content,
        )
    }
}
