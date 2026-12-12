package com.ytma.app.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.ytma.app.R

/**
 * The app's token set. Components only read roles (ink, paper, rule…) and text styles from [LocalAppTheme],
 * never hard-coding colours, fonts or corner radii.
 *
 * The look is editorial: paper and ink; serif only for titles (Playfair Display) and song names (EB Garamond),
 * a Vietnamese-first sans (Be Vietnam Pro) for everything else; weight for hierarchy, hairline rules instead of filled surfaces, soft shadows only under layers that float.
 * Colour is reserved for errors and the LIVE mark.
 */
@Immutable
data class AppColors(
    val isDark: Boolean,
    /** Page background. */
    val paper: Color,
    /** Slightly raised areas: menus, the artwork placeholder. */
    val sheet: Color,
    /** Primary text and icons. */
    val ink: Color,
    /** Secondary text: artists, captions, inactive icons. */
    val inkMuted: Color,
    /** Hairline rules and outlines. */
    val rule: Color,
    /**
     * Surface of the dock (mini player and tabs) floating over the page. Same as [paper] in light mode,
     * where the shadow sets it apart; a step lighter in dark mode, where a shadow on near-black hardly shows.
     */
    val raised: Color,
    /** Tint of the soft shadow under floating layers (mini player dock, menus, large covers). */
    val shadow: Color,
    val error: Color,
)

@Immutable
data class AppShapes(
    /** Covers: printed plates with barely softened corners. */
    val artwork: Shape,
    val button: Shape,
    val avatar: Shape,
)

/** Text styles. Each carries the family, size and optical size; colour is applied by the caller. */
@Immutable
data class AppType(
    /** Screen title, set large like a masthead. */
    val masthead: TextStyle,
    /** Now playing title, album/playlist page title. */
    val headline: TextStyle,
    /** Section titles (semi-bold). */
    val section: TextStyle,
    /** Song and card names (serif). */
    val title: TextStyle,
    /** Quiet headings in a regular serif: settings sections, library tabs, the now playing label. */
    val kicker: TextStyle,
    /** Running text: settings, descriptions, the search field. */
    val body: TextStyle,
    /** Artists and other secondary lines. */
    val byline: TextStyle,
    /** Small print: durations, counts. Tabular figures so times do not jitter. */
    val caption: TextStyle,
    /** Small uppercase labels with wide tracking (kickers, settings headers). */
    val label: TextStyle,
    /** Button and tab labels. */
    val button: TextStyle,
    /** Synced lyrics. */
    val lyric: TextStyle,
)

@Immutable
data class AppTheme(
    val id: String,
    val name: String,
    val colors: AppColors,
    val shapes: AppShapes,
    val type: AppType,
)

val LocalAppTheme = staticCompositionLocalOf<AppTheme> { error("no AppThemeProvider") }

/** EB Garamond: weight 400–600 kept variable in the bundled subset (Latin, Vietnamese, Greek, Cyrillic). */
private fun garamond(weight: Int) = Font(
    R.font.ebgaramond,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

/** Song names and quiet headings: EB Garamond, a refined old-style serif. */
private val SongFamily = FontFamily(garamond(400), garamond(500), garamond(600))

/** Titles: Playfair Display Bold, a high-contrast display serif, for mastheads, sections and headlines. */
private val DisplayFamily = FontFamily(Font(R.font.playfair_bold, FontWeight.Bold))

/** Everything else (artists, buttons, labels, settings, lyrics): Be Vietnam Pro, a sans drawn for Vietnamese. */
private val SansFamily = FontFamily(
    Font(R.font.bevietnam_regular, FontWeight.Normal),
    Font(R.font.bevietnam_medium, FontWeight.Medium),
)

private val EditorialType = AppType(
    masthead = TextStyle(fontFamily = DisplayFamily, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 37.sp),
    headline = TextStyle(fontFamily = DisplayFamily, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 33.sp),
    section = TextStyle(fontFamily = DisplayFamily, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 28.sp),
    title = TextStyle(fontFamily = SongFamily, fontWeight = FontWeight.W500, fontSize = 17.sp, lineHeight = 24.sp),
    kicker = TextStyle(fontFamily = SongFamily, fontSize = 18.sp, lineHeight = 25.sp),
    body = TextStyle(fontFamily = SansFamily, fontSize = 14.sp, lineHeight = 22.sp),
    byline = TextStyle(fontFamily = SansFamily, fontSize = 13.sp, lineHeight = 20.sp),
    caption = TextStyle(fontFamily = SansFamily, fontSize = 12.sp, lineHeight = 18.sp, fontFeatureSettings = "tnum"),
    label = TextStyle(fontFamily = SansFamily, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.12.em),
    button = TextStyle(fontFamily = SansFamily, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    lyric = TextStyle(fontFamily = SansFamily, fontSize = 19.sp, lineHeight = 31.sp),
)

private val EditorialShapes = AppShapes(
    artwork = RoundedCornerShape(3.dp),
    button = RoundedCornerShape(2.dp),
    avatar = CircleShape,
)

object Themes {
    val Paper = AppTheme(
        id = "paper",
        name = "Paper",
        colors = AppColors(
            isDark = false,
            paper = Color(0xFFF6F3EC),
            sheet = Color(0xFFECE7DC),
            ink = Color(0xFF1C1B18),
            inkMuted = Color(0xFF6F6A60),
            rule = Color(0xFFE4DED3),
            raised = Color(0xFFF6F3EC),
            shadow = Color(0xFF4A3A22),
            error = Color(0xFFA2392A),
        ),
        shapes = EditorialShapes,
        type = EditorialType,
    )

    val Ink = AppTheme(
        id = "ink",
        name = "Ink",
        colors = AppColors(
            isDark = true,
            paper = Color(0xFF131210),
            sheet = Color(0xFF1E1C19),
            // Warm off-white kept well below pure white: full-strength text on near-black glares.
            ink = Color(0xFFD5CEC1),
            inkMuted = Color(0xFF8E887D),
            rule = Color(0xFF292723),
            raised = Color(0xFF1C1B18),
            shadow = Color(0xFF000000),
            error = Color(0xFFE07F6B),
        ),
        shapes = EditorialShapes,
        type = EditorialType,
    )
}

/** The single place the theme is applied. Material 3 is mapped too, so stock widgets (menus, switches) match. */
@Composable
fun AppThemeProvider(theme: AppTheme, content: @Composable () -> Unit) {
    val c = theme.colors
    val scheme = if (c.isDark) {
        darkColorScheme(
            primary = c.ink, onPrimary = c.paper, background = c.paper, onBackground = c.ink,
            surface = c.paper, onSurface = c.ink, surfaceVariant = c.sheet, onSurfaceVariant = c.inkMuted,
            surfaceContainer = c.sheet, outline = c.rule, outlineVariant = c.rule, error = c.error,
        )
    } else {
        lightColorScheme(
            primary = c.ink, onPrimary = c.paper, background = c.paper, onBackground = c.ink,
            surface = c.paper, onSurface = c.ink, surfaceVariant = c.sheet, onSurfaceVariant = c.inkMuted,
            surfaceContainer = c.sheet, outline = c.rule, outlineVariant = c.rule, error = c.error,
        )
    }
    val type = theme.type
    val typography = Typography().copy(
        bodyLarge = type.body, bodyMedium = type.body.copy(fontSize = 15.sp), bodySmall = type.caption,
        labelLarge = type.button, labelMedium = type.caption, labelSmall = type.caption,
        titleMedium = type.title, titleLarge = type.headline,
    )
    CompositionLocalProvider(LocalAppTheme provides theme) {
        MaterialTheme(colorScheme = scheme, typography = typography, content = content)
    }
}
