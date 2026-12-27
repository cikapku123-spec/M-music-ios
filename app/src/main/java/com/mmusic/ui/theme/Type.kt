package com.mmusic.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.mmusic.R

/**
 * Fonts offered in Tampilan > Font aplikasi. Every TTF here is the actual
 * font file taken from the Auralys APK (assets/fonts), copied into res/font.
 */
val APP_FONT_NAMES: List<String> = listOf(
    "Default",
    "Inter",
    "DM Sans",
    "Figtree",
    "Nunito Sans",
    "Nunito",
    "Rubik",
    "Jost",
    "Space Grotesk",
    "Albert Sans",
    "Arimo",
    "Gelasio",
    "Newsreader",
    "Playfair Display",
    "Caveat",
    "JetBrains Mono",
)

private fun fontFamily(resId: Int): FontFamily = FontFamily(Font(resId))

/** The picked app font, or null for the built-in default (SansSerif). */
fun appFontFamily(name: String): FontFamily? = when (name) {
    "Inter" -> fontFamily(R.font.auralys_inter)
    "DM Sans" -> fontFamily(R.font.auralys_dm_sans)
    "Figtree" -> fontFamily(R.font.auralys_figtree)
    "Nunito Sans" -> fontFamily(R.font.auralys_nunito_sans)
    "Nunito" -> fontFamily(R.font.auralys_nunito)
    "Rubik" -> fontFamily(R.font.auralys_rubik)
    "Jost" -> fontFamily(R.font.auralys_jost)
    "Space Grotesk" -> fontFamily(R.font.auralys_space_grotesk)
    "Albert Sans" -> fontFamily(R.font.auralys_albert_sans)
    "Arimo" -> fontFamily(R.font.auralys_arimo)
    "Gelasio" -> fontFamily(R.font.auralys_gelasio)
    "Newsreader" -> fontFamily(R.font.auralys_newsreader)
    "Playfair Display" -> fontFamily(R.font.auralys_playfair_display)
    "Caveat" -> fontFamily(R.font.auralys_caveat)
    "JetBrains Mono" -> fontFamily(R.font.auralys_jetbrains_mono)
    else -> null
}

fun mmusicTypography(fontFamily: FontFamily?): Typography {
    val family = fontFamily ?: FontFamily.SansSerif
    return Typography(
        headlineSmall = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Bold,
            fontSize = 24.sp,
            letterSpacing = 0.sp,
        ),
        titleLarge = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.SemiBold,
            fontSize = 20.sp,
        ),
        titleMedium = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Medium,
            fontSize = 15.sp,
        ),
        bodyLarge = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Normal,
            fontSize = 16.sp,
        ),
        bodyMedium = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Normal,
            fontSize = 13.sp,
        ),
        bodySmall = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Normal,
            fontSize = 12.sp,
        ),
        labelLarge = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Medium,
            fontSize = 14.sp,
        ),
        labelSmall = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Medium,
            fontSize = 10.sp,
            letterSpacing = 1.sp,
        ),
    )
}

val MMusicTypography = mmusicTypography(null)
