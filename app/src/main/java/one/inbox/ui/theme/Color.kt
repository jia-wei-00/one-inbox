package one.inbox.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/**
 * "Quiet utility": neutral greys with ink as `primary`, so stock controls (switches, checkboxes,
 * fields, buttons) carry no hue. Color means something: [accent] for unread, [doneGreen] for done,
 * `error` for problems.
 */
val QuietDark: ColorScheme = darkColorScheme(
    primary = Color(0xFFE6E6E6),
    onPrimary = Color(0xFF121314),
    primaryContainer = Color(0xFF2B2C30),
    onPrimaryContainer = Color(0xFFE6E6E6),
    inversePrimary = Color(0xFF17181A),
    secondary = Color(0xFFB8BABF),
    onSecondary = Color(0xFF121314),
    secondaryContainer = Color(0xFF2B2C30),
    onSecondaryContainer = Color(0xFFE6E6E6),
    tertiary = Color(0xFFB8BABF),
    onTertiary = Color(0xFF121314),
    tertiaryContainer = Color(0xFF2B2C30),
    onTertiaryContainer = Color(0xFFE6E6E6),
    background = Color(0xFF121314),
    onBackground = Color(0xFFE6E6E6),
    surface = Color(0xFF121314),
    onSurface = Color(0xFFE6E6E6),
    surfaceVariant = Color(0xFF2B2C30),
    onSurfaceVariant = Color(0xFF9A9CA1),
    surfaceTint = Color.Transparent,
    inverseSurface = Color(0xFFE6E6E6),
    inverseOnSurface = Color(0xFF1A1B1D),
    error = Color(0xFFF2827A),
    onError = Color(0xFF3B0A07),
    errorContainer = Color(0xFF3A1714),
    onErrorContainer = Color(0xFFF6C9C4),
    outline = Color(0xFF5C5E63),
    outlineVariant = Color(0xFF2A2B2E),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF2B2C30),
    surfaceDim = Color(0xFF121314),
    surfaceContainerLowest = Color(0xFF0C0D0E),
    surfaceContainerLow = Color(0xFF161718),
    surfaceContainer = Color(0xFF1A1B1D),
    surfaceContainerHigh = Color(0xFF222326),
    surfaceContainerHighest = Color(0xFF2B2C30),
)

val QuietLight: ColorScheme = lightColorScheme(
    primary = Color(0xFF17181A),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE8E8EA),
    onPrimaryContainer = Color(0xFF17181A),
    inversePrimary = Color(0xFFE6E6E6),
    secondary = Color(0xFF3A3C40),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE8E8EA),
    onSecondaryContainer = Color(0xFF17181A),
    tertiary = Color(0xFF3A3C40),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFE8E8EA),
    onTertiaryContainer = Color(0xFF17181A),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF17181A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF17181A),
    surfaceVariant = Color(0xFFE8E8EA),
    onSurfaceVariant = Color(0xFF5E6066),
    surfaceTint = Color.Transparent,
    inverseSurface = Color(0xFF17181A),
    inverseOnSurface = Color(0xFFF2F2F3),
    error = Color(0xFFC62828),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFDECEA),
    onErrorContainer = Color(0xFF7A1410),
    outline = Color(0xFF8A8C92),
    outlineVariant = Color(0xFFE3E3E5),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFE8E8EA),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8F8F9),
    surfaceContainer = Color(0xFFF5F5F6),
    surfaceContainerHigh = Color(0xFFF2F2F3),
    surfaceContainerHighest = Color(0xFFE8E8EA),
)

/** Whether this is the dark scheme, judged from the surface color. */
val ColorScheme.isDark: Boolean get() = surface.luminance() < 0.5f

/** The one hue in the UI: unread counts and times, the selected app, "new since". */
val ColorScheme.accent: Color get() = if (isDark) Color(0xFF7AA7FF) else Color(0xFF1F5FD1)

/** Text and icons on [accent]. */
val ColorScheme.onAccent: Color get() = if (isDark) Color(0xFF0B1A33) else Color(0xFFFFFFFF)

/** Your own chat bubbles: a muted blue-grey, so they read as yours without a loud hue. */
val ColorScheme.ownBubble: Color get() = if (isDark) Color(0xFF26344A) else Color(0xFFDCE6F7)

/** "Done" green, muted to sit in the neutral palette. */
val ColorScheme.doneGreen: Color get() = if (isDark) Color(0xFF7CC48A) else Color(0xFF1E6B2E)

private val SenderColorsDark = listOf(
    Color(0xFFE8A0B4),
    Color(0xFF8CC79A),
    Color(0xFF9DB6E8),
    Color(0xFFE0BE85),
    Color(0xFFBFA8E6),
    Color(0xFF85CFC7),
)

private val SenderColorsLight = listOf(
    Color(0xFF8A2E4C),
    Color(0xFF2E6B3A),
    Color(0xFF2D4F8F),
    Color(0xFF7A4F0E),
    Color(0xFF5B3E8F),
    Color(0xFF1F5E58),
)

/** How many group sender name colors there are; see [one.inbox.ui.components.senderColorIndex]. */
const val SENDER_COLOR_COUNT = 6

/** Group sender name color [index], muted, readable on incoming bubbles in either scheme. */
fun ColorScheme.senderColor(index: Int): Color = (if (isDark) SenderColorsDark else SenderColorsLight)[index]
