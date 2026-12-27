package com.mmusic.playback

import android.content.Context
import android.content.SharedPreferences
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer


/**
 * Applies the user's EQ preset to the playback output. Effects are bound to
 * the player's audio session and refreshed from SharedPreferences whenever
 * the settings UI changes them, so changes apply to the current song.
 */
class AudioFxController(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(AudioPresets.PREFS, Context.MODE_PRIVATE)

    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var sessionId: Int = 0

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        apply()
    }

    fun start() {
        prefs.registerOnSharedPreferenceChangeListener(prefListener)
    }

    fun bind(newSessionId: Int) {
        if (newSessionId == sessionId && equalizer != null) return
        sessionId = newSessionId
        releaseEffects()
        if (sessionId == 0) return
        runCatching {
            equalizer = Equalizer(0, sessionId).apply { enabled = true }
        }
        runCatching {
            bassBoost = BassBoost(0, sessionId).apply { enabled = true }
        }
        runCatching {
            virtualizer = Virtualizer(0, sessionId).apply { enabled = true }
        }
        apply()
    }

    fun apply() {
        if (sessionId == 0) return
        val preset = prefs.getString(AudioPresets.KEY_PRESET, "Flat") ?: "Flat"
        val gains = if (preset == "Custom") {
            AudioPresets.decodeGains(prefs.getString(AudioPresets.KEY_CUSTOM_GAINS, null))
        } else {
            AudioPresets.presets[preset] ?: AudioPresets.presets.getValue("Flat")
        }
        val bass = prefs.getInt(
            AudioPresets.KEY_BASS,
            AudioPresets.bassFor(preset),
        ).coerceIn(0, 1000)
        val virt = prefs.getInt(
            AudioPresets.KEY_VIRTUALIZER,
            AudioPresets.virtualizerFor(preset),
        ).coerceIn(0, 1000)

        runCatching {
            equalizer?.let { eq ->
                val bands = eq.numberOfBands.toInt()
                val range = eq.bandLevelRange
                val maxGain = maxOf(kotlin.math.abs(range[1].toFloat()), 1f)
                for (band in 0 until bands) {
                    val fraction = bandFraction(gains, band, bands)
                    val level = (fraction * maxGain).toInt()
                        .coerceIn(range[0].toInt(), range[1].toInt())
                    eq.setBandLevel(band.toShort(), level.toShort())
                }
            }
        }
        runCatching { bassBoost?.setStrength(bass.toShort()) }
        runCatching { bassBoost?.enabled = bass > 0 }
        runCatching { virtualizer?.setStrength(virt.toShort()) }
        runCatching { virtualizer?.enabled = virt > 0 }
    }

    private fun bandFraction(gains: List<Float>, band: Int, bands: Int): Float {
        if (gains.isEmpty()) return 0f
        if (bands <= 1) return gains.first()
        val position = band.toFloat() / (bands - 1) * (gains.size - 1)
        val lower = position.toInt().coerceIn(0, gains.lastIndex)
        val upper = (lower + 1).coerceAtMost(gains.lastIndex)
        val t = position - lower
        return gains[lower] * (1f - t) + gains[upper] * t
    }

    fun release() {
        prefs.unregisterOnSharedPreferenceChangeListener(prefListener)
        releaseEffects()
    }

    private fun releaseEffects() {
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        runCatching { virtualizer?.release() }
        equalizer = null
        bassBoost = null
        virtualizer = null
    }
}
