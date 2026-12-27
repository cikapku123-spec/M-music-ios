package com.mmusic.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Accent = Color(0xFFB39DFF)
private val Mint = Color(0xFF7FD8C5)

private val DarkColors = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF1C1140),
    primaryContainer = Color(0xFF34285E),
    onPrimaryContainer = Color(0xFFE7DEFF),
    secondary = Mint,
    onSecondary = Color(0xFF062F28),
    secondaryContainer = Color(0xFF17473E),
    onSecondaryContainer = Color(0xFFB9F2E4),
    background = Color(0xFF0F0E13),
    onBackground = Color(0xFFECEAFF),
    surface = Color(0xFF14131A),
    onSurface = Color(0xFFECEAFF),
    surfaceVariant = Color(0xFF23212C),
    onSurfaceVariant = Color(0xFFB6B1C6),
    outline = Color(0xFF403C4E),
    outlineVariant = Color(0xFF2C2938),
    error = Color(0xFFFFB4AB),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF6246C8),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE7DEFF),
    onPrimaryContainer = Color(0xFF1C1140),
    secondary = Color(0xFF00695C),
    background = Color(0xFFFBFAFF),
    onBackground = Color(0xFF1A1722),
    surface = Color(0xFFFBFAFF),
    onSurface = Color(0xFF1A1722),
    surfaceVariant = Color(0xFFEDE9F5),
    onSurfaceVariant = Color(0xFF535063),
)

@Composable
fun MMusicTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    accent: Color? = null,
    fontFamily: androidx.compose.ui.text.font.FontFamily? = null,
    content: @Composable () -> Unit,
) {
    val base = if (darkTheme) DarkColors else LightColors
    MaterialTheme(
        colorScheme = if (accent != null) base.copy(primary = accent) else base,
        typography = mmusicTypography(fontFamily),
        content = content,
    )
}
