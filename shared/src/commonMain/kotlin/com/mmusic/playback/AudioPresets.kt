package com.mmusic.playback

import kotlin.math.absoluteValue
import kotlin.math.roundToInt

/** Named EQ presets shared by the settings UI and the platform audio controllers. */
object AudioPresets {
    const val PREFS = "mmusic_audiofx"
    const val KEY_PRESET = "preset"
    const val KEY_BASS = "bass"
    const val KEY_VIRTUALIZER = "virtualizer"
    const val KEY_CUSTOM_GAINS = "custom_gains"
    const val KEY_USER_PRESETS = "user_presets"

    /** Labels for the five manual EQ bands, low to high. */
    val bandLabels = listOf("60 Hz", "250 Hz", "1 kHz", "4 kHz", "12 kHz")

    fun encodeGains(gains: List<Float>): String =
        gains.joinToString(",") { (it * 1000).roundToInt().toString() }

    fun decodeGains(raw: String?): List<Float> {
        val parsed = raw?.split(",")?.mapNotNull { it.trim().toFloatOrNull() }
            ?.map { value ->
                // Stored either as fractions (-1..1) by older builds or as
                // thousandths by this encoder; normalize both shapes.
                val fraction = if (value.absoluteValue > 1f) value / 1000f else value
                fraction.coerceIn(-1f, 1f)
            }
            ?: return List(5) { 0f }
        return if (parsed.size >= 5) parsed.take(5) else parsed + List(5 - parsed.size) { 0f }
    }

    /** Band gains as fractions of the device range (-1..1), low to high. */
    val presets: Map<String, List<Float>> = linkedMapOf(
        "Custom" to listOf(0f, 0f, 0f, 0f, 0f),
        "Flat" to listOf(0f, 0f, 0f, 0f, 0f),
        "Bass" to listOf(0.9f, 0.6f, 0.1f, -0.1f, -0.2f),
        "Vocal" to listOf(-0.3f, 0.1f, 0.7f, 0.8f, 0.3f),
        "Acoustic" to listOf(0.3f, 0.2f, 0f, 0.3f, 0.5f),
        "Pop" to listOf(0.2f, 0.5f, 0.6f, 0.4f, 0.3f),
        "Rock" to listOf(0.8f, 0.3f, 0f, 0.5f, 0.8f),
        "Classical" to listOf(0.5f, 0.3f, 0f, 0.3f, 0.4f),
        "Treble" to listOf(-0.2f, -0.1f, 0.2f, 0.6f, 0.9f),
    )

    fun bassFor(preset: String): Int = when (preset) {
        "Bass" -> 700
        "Rock", "Pop" -> 350
        else -> 0
    }

    fun virtualizerFor(preset: String): Int = when (preset) {
        "Classical", "Acoustic" -> 400
        else -> 0
    }
}
