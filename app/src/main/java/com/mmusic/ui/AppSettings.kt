package com.mmusic.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Theme/accent presets offered in Tampilan > Warna tema aplikasi. */
val THEME_COLORS: List<Pair<String, Long>> = listOf(
    "Ungu" to 0xFFB39DFFL,
    "Hijau Mint" to 0xFF7FD8C5L,
    "Biru" to 0xFF7FB4FFL,
    "Merah Muda" to 0xFFFF9EC6L,
    "Oranye" to 0xFFFFB27FL,
    "Kuning" to 0xFFFFE27FL,
    "Abu" to 0xFFB6B1C6L,
)

/** Lyrics active-line color presets offered in Lyrics > Warna lirik. */
val LYRIC_COLORS: List<Pair<String, Long>> = listOf(
    "Otomatis (cover)" to 0L,
    "Putih" to 0xFFFFFFFFL,
    "Hitam" to 0xFF111111L,
    "Ungu" to 0xFFB39DFFL,
    "Mint" to 0xFF7FD8C5L,
    "Kuning" to 0xFFFFE27FL,
)

/**
 * All user preferences shown on the Account tab, persisted in SharedPreferences.
 * Theme mode: "Sistem" / "Terang" / "Gelap". Lyrics style: "Apple Music"
 * (karaoke wipe + scale), "Halus" (animated, no karaoke), "Statis" (no animation).
 */
data class AppSettings(
    val themeMode: String = "Sistem",
    // 0 = application default (unchanged appearance); a preset applies only after the user picks one.
    val themeColor: Long = 0L,
    val lyricsSource: String = "Otomatis",
    val lockScreenStyle: String = "Lengkap",
    val appAppearance: String = "Standar",
    val posterCreate: Boolean = false,
    val downloadWifiOnly: Boolean = true,
    val showLyricsOnLock: Boolean = true,
    val language: String = "Indonesia",
    val region: String = "Indonesia",
    val audioQuality: String = "Tinggi",
    val dolbyAtmos: Boolean = false,
    val lossless: Boolean = false,
    val lyricsStyle: String = "Apple Music",
    val lyricColor: Long = 0L,
    // Font taken from the Auralys APK's bundled fonts; "Default" keeps the old look.
    val appFont: String = "Default",
    val lyricsSmooth: Boolean = true,
    // Tampilan extras (defaults preserve the original look/behaviour)
    val miniPlayerProgress: Boolean = true,
    val miniPlayerNextButton: Boolean = true,
    val miniPlayerArtist: Boolean = true,
    val navBarAutoHide: Boolean = true,
    val lockScreenClock: Boolean = true,
    // Umum
    val recordHistory: Boolean = true,
    // Pemutaran
    val mixingEnabled: Boolean = true,
    val autoAdvance: Boolean = true,
    val playbackSpeed: Float = 1f,
    val audioCacheMb: Int = 200,
    // Lyrics
    val lyricsTextSize: Float = 22f,
    val lyricsBold: Boolean = true,
    val lyricsCenter: Boolean = false,
    val karaokeEnabled: Boolean = true,
)

data class UserProfile(
    val accountName: String = "",
    val displayName: String = "",
    val username: String = "",
    val photoUri: String = "",
    val bannerUri: String = "",
    // Phone number kept only for account recovery (no SMS is ever sent).
    val recoveryPhone: String = "",
    // Visible part of the banner image: zoom scale (1 = fill) and the pan
    // position normalized to 0..1 (0.5 = centered).
    val bannerScale: Float = 1f,
    val bannerOffsetX: Float = 0.5f,
    val bannerOffsetY: Float = 0.5f,
)

/** Plain SharedPreferences holder; AppViewModel exposes it as Compose state. */
class SettingsStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("mmusic_settings", Context.MODE_PRIVATE)

    fun loadSettings(): AppSettings = AppSettings(
        themeMode = prefs.getString("theme_mode", "Sistem") ?: "Sistem",
        themeColor = prefs.getLong("theme_color", 0L),
        lyricsSource = prefs.getString("lyrics_source", "Otomatis") ?: "Otomatis",
        lockScreenStyle = prefs.getString("lock_style", "Lengkap") ?: "Lengkap",
        appAppearance = prefs.getString("app_appearance", "Standar") ?: "Standar",
        posterCreate = prefs.getBoolean("poster_create", false),
        downloadWifiOnly = prefs.getBoolean("dl_wifi_only", true),
        showLyricsOnLock = prefs.getBoolean("lyrics_on_lock", true),
        language = prefs.getString("language", "Indonesia") ?: "Indonesia",
        region = prefs.getString("region", "Indonesia") ?: "Indonesia",
        audioQuality = prefs.getString("audio_quality", "Tinggi") ?: "Tinggi",
        dolbyAtmos = prefs.getBoolean("dolby_atmos", false),
        lossless = prefs.getBoolean("lossless", false),
        lyricsStyle = prefs.getString("lyrics_style", "Apple Music") ?: "Apple Music",
        lyricColor = prefs.getLong("lyric_color", 0L),
        appFont = prefs.getString("app_font", "Default") ?: "Default",
        lyricsSmooth = prefs.getBoolean("lyrics_smooth", true),
        miniPlayerProgress = prefs.getBoolean("mini_progress", true),
        miniPlayerNextButton = prefs.getBoolean("mini_next", true),
        miniPlayerArtist = prefs.getBoolean("mini_artist", true),
        navBarAutoHide = prefs.getBoolean("nav_autohide", true),
        lockScreenClock = prefs.getBoolean("lock_clock", true),
        recordHistory = prefs.getBoolean("record_history", true),
        mixingEnabled = prefs.getBoolean("mixing_enabled", true),
        autoAdvance = prefs.getBoolean("auto_advance", true),
        playbackSpeed = prefs.getFloat("playback_speed", 1f),
        audioCacheMb = prefs.getInt("audio_cache_mb", 200),
        lyricsTextSize = prefs.getFloat("lyrics_text_size", 22f),
        lyricsBold = prefs.getBoolean("lyrics_bold", true),
        lyricsCenter = prefs.getBoolean("lyrics_center", false),
        karaokeEnabled = prefs.getBoolean("karaoke_enabled", true),
    )

    fun saveSettings(s: AppSettings) {
        prefs.edit()
            .putString("theme_mode", s.themeMode)
            .putLong("theme_color", s.themeColor)
            .putString("lyrics_source", s.lyricsSource)
            .putString("lock_style", s.lockScreenStyle)
            .putString("app_appearance", s.appAppearance)
            .putBoolean("poster_create", s.posterCreate)
            .putBoolean("dl_wifi_only", s.downloadWifiOnly)
            .putBoolean("lyrics_on_lock", s.showLyricsOnLock)
            .putString("language", s.language)
            .putString("region", s.region)
            .putString("audio_quality", s.audioQuality)
            .putBoolean("dolby_atmos", s.dolbyAtmos)
            .putBoolean("lossless", s.lossless)
            .putString("lyrics_style", s.lyricsStyle)
            .putLong("lyric_color", s.lyricColor)
            .putString("app_font", s.appFont)
            .putBoolean("lyrics_smooth", s.lyricsSmooth)
            .putBoolean("mini_progress", s.miniPlayerProgress)
            .putBoolean("mini_next", s.miniPlayerNextButton)
            .putBoolean("mini_artist", s.miniPlayerArtist)
            .putBoolean("nav_autohide", s.navBarAutoHide)
            .putBoolean("lock_clock", s.lockScreenClock)
            .putBoolean("record_history", s.recordHistory)
            .putBoolean("mixing_enabled", s.mixingEnabled)
            .putBoolean("auto_advance", s.autoAdvance)
            .putFloat("playback_speed", s.playbackSpeed)
            .putInt("audio_cache_mb", s.audioCacheMb)
            .putFloat("lyrics_text_size", s.lyricsTextSize)
            .putBoolean("lyrics_bold", s.lyricsBold)
            .putBoolean("lyrics_center", s.lyricsCenter)
            .putBoolean("karaoke_enabled", s.karaokeEnabled)
            .apply()
    }

    // Profiles are stored per account: keys are suffixed with the account
    // key, falling back to the legacy shared keys for pre-existing data.
    private fun profileKey(base: String, accountKey: String): String =
        if (accountKey.isBlank()) base else "${base}_$accountKey"

    private fun profileGet(base: String, accountKey: String): String {
        val scoped = prefs.getString(profileKey(base, accountKey), null)
        if (scoped != null) return scoped
        return prefs.getString(base, "") ?: ""
    }

    private fun profileGetFloat(base: String, accountKey: String, fallback: Float): Float {
        val scoped = prefs.contains(profileKey(base, accountKey))
        return if (scoped) prefs.getFloat(profileKey(base, accountKey), fallback)
        else prefs.getFloat(base, fallback)
    }

    fun loadProfile(accountKey: String = ""): UserProfile = UserProfile(
        accountName = profileGet("profile_account_name", accountKey),
        displayName = profileGet("profile_display_name", accountKey),
        username = profileGet("profile_username", accountKey),
        photoUri = profileGet("profile_photo", accountKey),
        bannerUri = profileGet("profile_banner", accountKey),
        recoveryPhone = profileGet("profile_phone", accountKey),
        bannerScale = profileGetFloat("profile_banner_scale", accountKey, 1f),
        bannerOffsetX = profileGetFloat("profile_banner_offset_x", accountKey, 0.5f),
        bannerOffsetY = profileGetFloat("profile_banner_offset_y", accountKey, 0.5f),
    )

    fun saveProfile(p: UserProfile, accountKey: String = "") {
        prefs.edit()
            .putString(profileKey("profile_account_name", accountKey), p.accountName)
            .putString(profileKey("profile_display_name", accountKey), p.displayName)
            .putString(profileKey("profile_username", accountKey), p.username)
            .putString(profileKey("profile_photo", accountKey), p.photoUri)
            .putString(profileKey("profile_banner", accountKey), p.bannerUri)
            .putString(profileKey("profile_phone", accountKey), p.recoveryPhone)
            .putFloat(profileKey("profile_banner_scale", accountKey), p.bannerScale)
            .putFloat(profileKey("profile_banner_offset_x", accountKey), p.bannerOffsetX)
            .putFloat(profileKey("profile_banner_offset_y", accountKey), p.bannerOffsetY)
            .apply()
    }
}

/** Imported playlist kept in memory + its source metadata. */
data class ImportedPlaylist(
    val title: String,
    val source: String,
    val songs: List<com.mmusic.data.OnlineSong>,
)

/** A playlist the user creates in the Library "Playlist Anda" tab. */
data class UserPlaylist(
    val id: String,
    val name: String,
    val isPublic: Boolean = false,
    val songs: List<com.mmusic.data.OnlineSong> = emptyList(),
    /** Uids allowed to add songs to the published playlist (collaborators). */
    val collaborators: List<String> = emptyList(),
)

/** A public playlist published by an M-Music user, discoverable via search. */
data class PublicPlaylist(
    val playlistId: String,
    val ownerUid: String,
    val name: String,
    val ownerName: String,
    val songs: List<com.mmusic.data.OnlineSong>,
    val collaborators: List<String> = emptyList(),
)

/** Countries offered for the Wilayah (region) setting that drives Home. */
val REGIONS: List<String> = listOf(
    "Indonesia", "Malaysia", "Singapura", "Thailand", "Vietnam", "Filipina",
    "Jepang", "Korea Selatan", "Tiongkok", "India", "Amerika Serikat",
    "Inggris", "Australia", "Brasil", "Arab Saudi", "Turki",
)
