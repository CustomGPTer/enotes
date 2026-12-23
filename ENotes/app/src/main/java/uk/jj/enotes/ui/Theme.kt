// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import uk.jj.enotes.data.ThemeMode

/** Extra colours the Material scheme does not cover. */
data class ENColours(
    val dark: Boolean,
    val bg: Color,
    val card: Color,
    val cardBorder: Color,
    val text: Color,
    val muted: Color,
    val faint: Color,
    val accent: Color,
    val accentSoft: Color,
    val danger: Color,
    val ok: Color,
) {
    /** The accent and danger colours for filling a button: a touch deeper where that is all white text needs to be easy to read. */
    val accentFill: Color get() = fillFor(accent)
    val dangerFill: Color get() = fillFor(danger)
    /** Text and icons on top of those fills. */
    val onAccent: Color get() = readableOn(accentFill)
    val onDanger: Color get() = readableOn(dangerFill)
}

/** Deepens a colour by up to a quarter if that lets white sit on it. Light colours are left alone and take dark text. */
fun fillFor(col: Color): Color {
    for (i in 0..25) { val f = 1f - i / 100f; val c = Color(col.red * f, col.green * f, col.blue * f); if (contrast(Color.White, c) >= 4.5) return c }
    return col
}

private fun luminance(c: Color): Double {
    fun ch(v: Float) = if (v <= 0.03928f) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
    return 0.2126 * ch(c.red) + 0.7152 * ch(c.green) + 0.0722 * ch(c.blue)
}

fun contrast(a: Color, b: Color): Double { val x = luminance(a); val y = luminance(b); return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05) }

/** White if it is easy to read on [fill] (4.5 to 1), otherwise black. One of the two always is. */
fun readableOn(fill: Color): Color = if (contrast(Color.White, fill) >= 4.5) Color.White else Color.Black

val LocalEN = staticCompositionLocalOf { ENColours(false, Color.White, Color.White, Color.LightGray, Color.Black, Color.Gray, Color.LightGray, Color.Blue, Color.Blue, Color.Red, Color.Green) }

fun enColours(mode: ThemeMode, systemDark: Boolean, accentArgb: Int): ENColours {
    val accent = Color(accentArgb)
    val dark = when (mode) { ThemeMode.System -> systemDark; ThemeMode.Light -> false; else -> true }
    val amoled = mode == ThemeMode.Amoled
    return if (!dark) ENColours(
        dark = false, bg = Color(0xFFF6F7FB), card = Color.White, cardBorder = Color(0xFFE6E8EF),
        text = Color(0xFF14161B), muted = Color(0xFF6B7180), faint = Color(0xFFA3A8B4),
        accent = accent, accentSoft = accent.copy(alpha = 0.12f).compositeOver(Color.White),
        danger = Color(0xFFD93A3F), ok = Color(0xFF1F9D57),
    ) else ENColours(
        dark = true, bg = if (amoled) Color.Black else Color(0xFF0E1014), card = if (amoled) Color(0xFF0F1013) else Color(0xFF181B21),
        cardBorder = if (amoled) Color(0xFF1D1F25) else Color(0xFF242832),
        text = Color(0xFFF1F3F7), muted = Color(0xFF9AA1AE), faint = Color(0xFF5E6573),
        accent = accent.lighten(0.12f), accentSoft = accent.copy(alpha = 0.22f).compositeOver(if (amoled) Color.Black else Color(0xFF0E1014)),
        danger = Color(0xFFFF6B6F), ok = Color(0xFF4CD18A),
    )
}

private fun Color.lighten(f: Float) = Color(red + (1 - red) * f, green + (1 - green) * f, blue + (1 - blue) * f, alpha)

private val Type = Typography(
    displaySmall = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
    headlineSmall = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun ENotesTheme(mode: ThemeMode, accent: Int, content: @Composable () -> Unit) {
    val c = enColours(mode, isSystemInDarkTheme(), accent)
    val scheme = if (c.dark) darkColorScheme(
        primary = c.accent, onPrimary = readableOn(c.accent), background = c.bg, surface = c.bg, onSurface = c.text, onBackground = c.text,
        surfaceVariant = c.card, onSurfaceVariant = c.muted, surfaceContainer = c.card, surfaceContainerHigh = c.card,
        surfaceContainerHighest = c.card, surfaceContainerLow = c.card, outline = c.cardBorder, outlineVariant = c.cardBorder,
        error = c.danger, secondaryContainer = c.accentSoft, onSecondaryContainer = c.text,
    ) else lightColorScheme(
        primary = c.accent, onPrimary = readableOn(c.accent), background = c.bg, surface = c.bg, onSurface = c.text, onBackground = c.text,
        surfaceVariant = c.card, onSurfaceVariant = c.muted, surfaceContainer = c.card, surfaceContainerHigh = c.card,
        surfaceContainerHighest = c.card, surfaceContainerLow = c.card, outline = c.cardBorder, outlineVariant = c.cardBorder,
        error = c.danger, secondaryContainer = c.accentSoft, onSecondaryContainer = c.text,
    )
    CompositionLocalProvider(LocalEN provides c) {
        MaterialTheme(colorScheme = scheme, typography = Type, content = content)
    }
}
