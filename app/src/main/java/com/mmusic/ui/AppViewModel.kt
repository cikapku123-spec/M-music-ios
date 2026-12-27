package com.mmusic.ui

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.messaging.FirebaseMessaging
import com.mmusic.BuildConfig
import com.mmusic.playback.AudioPresets
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject
import com.mmusic.data.AlbumSummary
import com.mmusic.data.ArtistProfile
import com.mmusic.data.ArtistSummary
import com.mmusic.data.ChannelProfile
import com.mmusic.data.ChannelSummary
import com.mmusic.data.MM_ARTWORK_URI
import com.mmusic.data.MediaStoreRepository
import com.mmusic.data.MusicSearchResults
import com.mmusic.data.OnlineSong
import com.mmusic.data.PlaylistImporter
import com.mmusic.data.PlaylistSource
import com.mmusic.data.PlaylistSummary
import com.mmusic.data.RadioRepository
import com.mmusic.data.RadioStation
import com.mmusic.data.Song
import com.mmusic.data.ResolvedVideo
import com.mmusic.data.albumArtUri
import com.mmusic.data.contentUri
import com.mmusic.data.VideoDetails
import com.mmusic.data.VideoSummary
import com.mmusic.data.YouTubeMusicRepository
import com.mmusic.data.toOnlineSong
import com.mmusic.data.lyrics.Lyrics
import com.mmusic.data.lyrics.LyricsRepository
import com.mmusic.data.toMediaItem
import com.mmusic.playback.PlaybackService
import com.mmusic.playback.StreamHeaders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.random.Random

/**
 * SHA-256 of the lowercased email of the one account allowed to write to the
 * inbox. Only the hash lives here so the address is not readable in the APK.
 */
private const val INBOX_WRITER_HASH =
    "ec987be8fcec76883d94208ab114c043940b596a8a29817455da6e6c7fca94a6"


data class AuthUser(
    val name: String,
    val email: String = "",
)



data class NowPlayingInfo(
    val id: String,
    val title: String,
    val artist: String,
    val artworkUri: Uri?,
    val isLive: Boolean,
    val album: String? = null,
)

class AppViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext: Application = application
    private val mediaRepository = MediaStoreRepository(application)
    private val radioRepository = RadioRepository()
    private val youTubeRepository = YouTubeMusicRepository()
    private val lyricsRepository = LyricsRepository()

    // ----- Settings & profile (Akun tab) -----
    private val settingsStore = SettingsStore(application)

    var settings by mutableStateOf(settingsStore.loadSettings())
        private set

    var profile by mutableStateOf(UserProfile())
        private set

    /** True while signed in to Firebase (email/Google): per-account data syncs to Firestore. */
    var cloudSyncActive by mutableStateOf(false)
        private set

    /** Stable per-account namespace for stored data (recent, imports, downloads, profile). */
    fun accountKey(): String {
        val raw = authUser?.email?.takeIf { it.isNotBlank() }
            ?: authUser?.name
            ?: return "guest"
        return raw.trim().lowercase().replace(Regex("[^a-z0-9_]"), "_")
            .ifBlank { "guest" }
    }

    /** Reloads every per-account data set after login/logout switches accounts. */
    private fun reloadAccountData() {
        recentlyPlayed = readRecent()
        importedPlaylists = readImportedPlaylists()
        lastImport = importedPlaylists.firstOrNull()
        downloads = readDownloads()
        userPlaylists = readUserPlaylists()
        listeningStats = readListeningStats()
        statsLastMediaId = null
        statsLastTickAt = 0L
        searchHistory = readSearchHistory()
        profile = settingsStore.loadProfile(accountKey())
        val fbUser = runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull()
        cloudSyncActive = fbUser != null && firebaseConfigured
        if (cloudSyncActive) {
            trackAppOpenOnce()
            pullAndMergeCloudData()
        }
    }

    // ----- Audio effects (EQ preset / bass / virtualizer) -----

    private fun audioFxPrefs() =
        appContext.getSharedPreferences(AudioPresets.PREFS, Context.MODE_PRIVATE)

    var audioPreset by mutableStateOf(
        audioFxPrefs().getString(AudioPresets.KEY_PRESET, "Flat") ?: "Flat"
    )
        private set
    var bassStrength by mutableStateOf(
        audioFxPrefs().getInt(AudioPresets.KEY_BASS, 0)
    )
        private set
    var virtualizerStrength by mutableStateOf(
        audioFxPrefs().getInt(AudioPresets.KEY_VIRTUALIZER, 0)
    )
        private set

    /** Manual 5-band gains (-1..1) used when the preset is "Custom". */
    var customEqGains by mutableStateOf(
        AudioPresets.decodeGains(audioFxPrefs().getString(AudioPresets.KEY_CUSTOM_GAINS, null))
    )
        private set

    /** User-saved EQ presets, name -> gains. */
    var userEqPresets by mutableStateOf<Map<String, List<Float>>>(readUserEqPresets())
        private set

    private fun readUserEqPresets(): Map<String, List<Float>> {
        val raw = audioFxPrefs().getString(AudioPresets.KEY_USER_PRESETS, null)
            ?: return emptyMap()
        return runCatching {
            val obj = org.json.JSONObject(raw)
            buildMap {
                obj.keys().forEach { name ->
                    put(name, AudioPresets.decodeGains(obj.optString(name)))
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun persistUserEqPresets() {
        val obj = org.json.JSONObject()
        userEqPresets.forEach { (name, gains) -> obj.put(name, AudioPresets.encodeGains(gains)) }
        audioFxPrefs().edit().putString(AudioPresets.KEY_USER_PRESETS, obj.toString()).apply()
    }

    fun updateEqBand(index: Int, fraction: Float) {
        if (index !in 0..4) return
        val value = fraction.coerceIn(-1f, 1f)
        customEqGains = customEqGains.toMutableList().also { it[index] = value }
        audioPreset = "Custom"
        audioFxPrefs().edit()
            .putString(AudioPresets.KEY_PRESET, "Custom")
            .putString(AudioPresets.KEY_CUSTOM_GAINS, AudioPresets.encodeGains(customEqGains))
            .apply()
    }

    fun saveUserEqPreset(name: String) {
        val trimmed = name.trim().take(24)
        if (trimmed.isBlank()) return
        userEqPresets = userEqPresets + (trimmed to customEqGains)
        persistUserEqPresets()
        showMenuMessage("Preset EQ \"$trimmed\" disimpan.")
    }

    fun applyUserEqPreset(name: String) {
        val gains = userEqPresets[name] ?: return
        customEqGains = gains
        audioPreset = "Custom"
        audioFxPrefs().edit()
            .putString(AudioPresets.KEY_PRESET, "Custom")
            .putString(AudioPresets.KEY_CUSTOM_GAINS, AudioPresets.encodeGains(gains))
            .apply()
    }

    fun deleteUserEqPreset(name: String) {
        userEqPresets = userEqPresets - name
        persistUserEqPresets()
    }

    // ----- AutoEq headphone profiles (same source Auralys' EQ wizard uses:
    // the ndellagrotte/AutoEq GitHub repo, parametric .txt files) -----

    data class AutoEqProfile(val name: String, val path: String)

    var autoEqResults by mutableStateOf<List<AutoEqProfile>>(emptyList())
        private set
    var autoEqSearching by mutableStateOf(false)
        private set
    var autoEqMessage by mutableStateOf<String?>(null)
        private set
    private var autoEqTreePaths: List<String>? = null

    private fun httpGetText(url: String): String {
        val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "M-Music")
            setRequestProperty("Accept", "application/vnd.github+json, text/plain, */*")
        }
        val code = conn.responseCode
        check(code in 200..299) { "HTTP $code" }
        return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    fun searchAutoEq(query: String) {
        val q = query.trim()
        if (q.isBlank() || autoEqSearching) return
        autoEqSearching = true
        autoEqMessage = "Mencari di database AutoEq…"
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching {
                val paths = autoEqTreePaths ?: run {
                    val tree = JSONObject(
                        httpGetText("https://api.github.com/repos/ndellagrotte/AutoEq/git/trees/master?recursive=1"),
                    )
                    val arr = tree.optJSONArray("tree") ?: org.json.JSONArray()
                    buildList {
                        for (i in 0 until arr.length()) {
                            val p = arr.optJSONObject(i)?.optString("path").orEmpty()
                            if (p.endsWith("ParametricEQ.txt")) add(p)
                        }
                    }.also { autoEqTreePaths = it }
                }
                val needle = q.lowercase()
                paths.filter { it.lowercase().contains(needle) }
                    .take(40)
                    .map { path ->
                        AutoEqProfile(
                            name = path.substringBeforeLast("/").substringAfterLast("/"),
                            path = path,
                        )
                    }
            }
            withContext(Dispatchers.Main) {
                autoEqSearching = false
                result.onSuccess { profiles ->
                    autoEqResults = profiles
                    autoEqMessage = if (profiles.isEmpty()) "Tidak ditemukan untuk \"$q\"." else null
                }.onFailure {
                    autoEqMessage = "Gagal mencari: ${it.message ?: "periksa koneksi"}"
                }
            }
        }
    }

    fun applyAutoEqProfile(profile: AutoEqProfile) {
        if (autoEqSearching) return
        autoEqSearching = true
        autoEqMessage = "Memuat profil ${profile.name}…"
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching {
                val url = "https://raw.githubusercontent.com/ndellagrotte/AutoEq/master/" +
                    profile.path.split("/").joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8") }
                val text = httpGetText(url)
                // Parse parametric bands (Fc/Gain), like Auralys' ParametricEQParser.
                val bands = mutableListOf<Pair<Double, Double>>()
                Regex("Filter.*?Fc\\s+([-+]?\\d+\\.?\\d*)\\s*Hz.*?Gain\\s+([-+]?\\d+\\.?\\d*)\\s*dB", RegexOption.IGNORE_CASE)
                    .findAll(text)
                    .forEach { m ->
                        val fc = m.groupValues[1].toDoubleOrNull()
                        val gain = m.groupValues[2].toDoubleOrNull()
                        if (fc != null && gain != null) bands += fc to gain
                    }
                check(bands.isNotEmpty()) { "Tidak ada band EQ di file ini." }
                // Map parametric bands onto the 5 graphic bands by nearest
                // centre in log-frequency, averaging gains per band.
                val centers = listOf(60.0, 250.0, 1000.0, 4000.0, 12000.0)
                val sums = DoubleArray(5)
                val counts = IntArray(5)
                bands.forEach { (fc, gainDb) ->
                    var best = 0
                    var bestDist = Double.MAX_VALUE
                    centers.forEachIndexed { i, c ->
                        val d = kotlin.math.abs(kotlin.math.ln(fc / c))
                        if (d < bestDist) { bestDist = d; best = i }
                    }
                    sums[best] += gainDb
                    counts[best]++
                }
                List(5) { i ->
                    if (counts[i] == 0) 0f else (sums[i] / counts[i] / 12.0).toFloat().coerceIn(-1f, 1f)
                }
            }
            withContext(Dispatchers.Main) {
                autoEqSearching = false
                result.onSuccess { gains ->
                    customEqGains = gains
                    audioPreset = "Custom"
                    audioFxPrefs().edit()
                        .putString(AudioPresets.KEY_PRESET, "Custom")
                        .putString(AudioPresets.KEY_CUSTOM_GAINS, AudioPresets.encodeGains(gains))
                        .apply()
                    val presetName = profile.name.take(24)
                    userEqPresets = userEqPresets + (presetName to gains)
                    persistUserEqPresets()
                    autoEqMessage = "Profil ${profile.name} dipakai (tersimpan sebagai preset)."
                }.onFailure {
                    autoEqMessage = "Gagal memuat profil: ${it.message ?: "coba lagi"}"
                }
            }
        }
    }

    fun applyAudioPreset(name: String) {
        val preset = if (name in AudioPresets.presets) name else "Flat"
        audioPreset = preset
        // "Custom" keeps the user's own bass/virtualizer values.
        if (preset != "Custom") {
            bassStrength = AudioPresets.bassFor(preset)
            virtualizerStrength = AudioPresets.virtualizerFor(preset)
        }
        audioFxPrefs().edit()
            .putString(AudioPresets.KEY_PRESET, preset)
            .putInt(AudioPresets.KEY_BASS, bassStrength)
            .putInt(AudioPresets.KEY_VIRTUALIZER, virtualizerStrength)
            .apply()
    }

    fun updateBassStrength(value: Int) {
        bassStrength = value.coerceIn(0, 1000)
        audioFxPrefs().edit().putInt(AudioPresets.KEY_BASS, bassStrength).apply()
    }

    fun updateVirtualizerStrength(value: Int) {
        virtualizerStrength = value.coerceIn(0, 1000)
        audioFxPrefs().edit()
            .putInt(AudioPresets.KEY_VIRTUALIZER, virtualizerStrength)
            .apply()
    }

    // ----- Backup & Restore (local file, like Auralys) -----
    // One JSON file holding every on-device preference store (settings,
    // profile, EQ, stats, playlists, downloads, imports) plus the profile
    // photo/banner images. Login credentials are deliberately NOT included.

    private val backupPrefFiles = listOf(
        "mmusic_settings", "mmusic_audiofx", "mmusic_stats",
        "mmusic_imported", "mmusic_userplaylists", "mmusic_downloads",
        "mmusic_inbox",
    )

    fun buildBackupJson(): String {
        val root = org.json.JSONObject().apply {
            put("app", "M-Music")
            put("versionName", BuildConfig.VERSION_NAME)
            put("createdAt", System.currentTimeMillis())
            val prefsObj = org.json.JSONObject()
            backupPrefFiles.forEach { name ->
                val prefs = appContext.getSharedPreferences(name, Context.MODE_PRIVATE)
                val fileObj = org.json.JSONObject()
                prefs.all.forEach { (key, value) ->
                    val entry = org.json.JSONObject()
                    when (value) {
                        is String -> entry.put("t", "s").put("v", value)
                        is Int -> entry.put("t", "i").put("v", value)
                        is Long -> entry.put("t", "l").put("v", value)
                        is Float -> entry.put("t", "f").put("v", value.toDouble())
                        is Boolean -> entry.put("t", "b").put("v", value)
                        is Set<*> -> entry.put("t", "set")
                            .put("v", org.json.JSONArray(value.map { it.toString() }))
                        else -> return@forEach
                    }
                    fileObj.put(key, entry)
                }
                prefsObj.put(name, fileObj)
            }
            put("prefs", prefsObj)
            val photo = profilePhotoFile().takeIf { it.exists() }
            if (photo != null) {
                put("photo", Base64.encodeToString(photo.readBytes(), Base64.NO_WRAP))
            }
            val banner = profileBannerFile().takeIf { it.exists() }
            if (banner != null) {
                put("banner", Base64.encodeToString(banner.readBytes(), Base64.NO_WRAP))
            }
        }
        return root.toString(2)
    }

    /** Applies a backup produced by [buildBackupJson]. Returns a user-facing message. */
    fun importBackupJson(text: String): String {
        val root = org.json.JSONObject(text)
        if (root.optString("app") != "M-Music") return "File ini bukan backup M-Music."
        val prefsObj = root.optJSONObject("prefs") ?: return "Isi backup tidak valid."
        backupPrefFiles.forEach { name ->
            val fileObj = prefsObj.optJSONObject(name) ?: return@forEach
            val editor = appContext.getSharedPreferences(name, Context.MODE_PRIVATE).edit()
            editor.clear()
            fileObj.keys().forEach { key ->
                val entry = fileObj.optJSONObject(key) ?: return@forEach
                when (entry.optString("t")) {
                    "s" -> editor.putString(key, entry.optString("v"))
                    "i" -> editor.putInt(key, entry.optInt("v"))
                    "l" -> editor.putLong(key, entry.optLong("v"))
                    "f" -> editor.putFloat(key, entry.optDouble("v").toFloat())
                    "b" -> editor.putBoolean(key, entry.optBoolean("v"))
                    "set" -> {
                        val arr = entry.optJSONArray("v")
                        val set = mutableSetOf<String>()
                        if (arr != null) for (i in 0 until arr.length()) set += arr.optString(i)
                        editor.putStringSet(key, set)
                    }
                }
            }
            editor.apply()
        }
        listOf("photo" to profilePhotoFile(), "banner" to profileBannerFile()).forEach { (key, file) ->
            val data = root.optString(key)
            if (data.isNotBlank()) {
                runCatching {
                    val bytes = Base64.decode(data, Base64.DEFAULT)
                    if (bytes.size > 1024) {
                        file.parentFile?.mkdirs()
                        file.writeBytes(bytes)
                    }
                }
            }
        }
        // Refresh every in-memory copy from the restored stores.
        settings = settingsStore.loadSettings()
        profile = settingsStore.loadProfile(accountKey())
        audioPreset = audioFxPrefs().getString(AudioPresets.KEY_PRESET, "Flat") ?: "Flat"
        bassStrength = audioFxPrefs().getInt(AudioPresets.KEY_BASS, 0)
        virtualizerStrength = audioFxPrefs().getInt(AudioPresets.KEY_VIRTUALIZER, 0)
        customEqGains = AudioPresets.decodeGains(
            audioFxPrefs().getString(AudioPresets.KEY_CUSTOM_GAINS, null),
        )
        userEqPresets = readUserEqPresets()
        recentlyPlayed = readRecent()
        importedPlaylists = readImportedPlaylists()
        lastImport = importedPlaylists.firstOrNull()
        downloads = readDownloads()
        userPlaylists = readUserPlaylists()
        listeningStats = readListeningStats()
        searchHistory = readSearchHistory()
        statsLastMediaId = null
        scheduleCloudUpload()
        return "Backup dipulihkan."
    }

    // ----- Sleep timer -----

    var sleepTimerEndsAtMs by mutableStateOf(0L)
        private set
    var sleepTimerRemainingSec by mutableStateOf(0L)
        private set
    var sleepTimerMinutes by mutableStateOf(0)
        private set
    private var sleepTimerJob: Job? = null

    fun setSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        sleepTimerMinutes = minutes
        if (minutes <= 0) {
            sleepTimerEndsAtMs = 0L
            sleepTimerRemainingSec = 0L
            withController { it.volume = 1f }
            return
        }
        val endsAt = System.currentTimeMillis() + minutes * 60_000L
        sleepTimerEndsAtMs = endsAt
        sleepTimerRemainingSec = minutes * 60L
        sleepTimerJob = viewModelScope.launch {
            while (true) {
                val remainingMs = endsAt - System.currentTimeMillis()
                if (remainingMs <= 0L) break
                sleepTimerRemainingSec = (remainingMs + 999L) / 1000L
                if (remainingMs <= 10_000L) {
                    val volume = (remainingMs / 10_000f).coerceIn(0f, 1f)
                    withController { it.volume = volume }
                }
                delay(500L)
            }
            sleepTimerEndsAtMs = 0L
            sleepTimerRemainingSec = 0L
            sleepTimerMinutes = 0
            withController { player ->
                player.pause()
                player.volume = 1f
            }
            showMenuMessage("Timer tidur selesai, pemutaran berhenti.")
        }
    }

    // ----- Listening statistics -----

    data class ListeningStat(
        val id: String,
        val title: String,
        val artist: String,
        val plays: Int = 0,
        val seconds: Long = 0L,
        val lastPlayedAt: Long = 0L,
    )

    var listeningStats by mutableStateOf<List<ListeningStat>>(emptyList())
        private set
    private var statsLastMediaId: String? = null
    private var statsLastTickAt: Long = 0L
    private var statsDirtyTicks: Int = 0

    private fun statsPrefs() =
        appContext.getSharedPreferences("mmusic_stats", Context.MODE_PRIVATE)

    private fun readListeningStats(): List<ListeningStat> {
        val raw = statsPrefs().getString("v1_${accountKey()}", null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val o = array.optJSONObject(i) ?: continue
                    add(
                        ListeningStat(
                            id = o.optString("id"),
                            title = o.optString("title"),
                            artist = o.optString("artist"),
                            plays = o.optInt("plays"),
                            seconds = o.optLong("seconds"),
                            lastPlayedAt = o.optLong("lastPlayedAt"),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeListeningStats() {
        runCatching {
            val array = JSONArray()
            listeningStats.take(500).forEach { s ->
                array.put(
                    JSONObject().apply {
                        put("id", s.id)
                        put("title", s.title)
                        put("artist", s.artist)
                        put("plays", s.plays)
                        put("seconds", s.seconds)
                        put("lastPlayedAt", s.lastPlayedAt)
                    }
                )
            }
            statsPrefs().edit().putString("v1_${accountKey()}", array.toString()).apply()
        }
    }

    fun resetListeningStats() {
        listeningStats = emptyList()
        statsLastMediaId = null
        statsPrefs().edit().remove("v1_${accountKey()}").apply()
    }

    val listeningTotalSeconds: Long get() = listeningStats.sumOf { it.seconds }
    val listeningTotalPlays: Int get() = listeningStats.sumOf { it.plays }
    val listeningWeekSeconds: Long
        get() {
            val since = System.currentTimeMillis() - 7L * 24 * 3600 * 1000
            return listeningStats.filter { it.lastPlayedAt >= since }.sumOf { it.seconds }
        }
    val listeningTopSongs: List<ListeningStat>
        get() = listeningStats.sortedByDescending { it.plays }.take(5)
    val listeningTopArtists: List<Pair<String, Long>>
        get() = listeningStats.groupBy { it.artist.ifBlank { "Tidak diketahui" } }
            .entries.map { it.key to it.value.sumOf { s -> s.seconds } }
            .sortedByDescending { it.second }.take(5)

    /** Distinct local days (epoch-day) on which anything was played. */
    val listeningActiveDays: Set<Long>
        get() = listeningStats.filter { it.lastPlayedAt > 0L }
            .map { dayStartMs(it.lastPlayedAt) }
            .toSet()

    /** Consecutive-day listening streak ending today (or yesterday). */
    val listeningStreakDays: Int
        get() {
            val days = listeningActiveDays
            if (days.isEmpty()) return 0
            val dayMs = 24L * 3600 * 1000
            var cursor = dayStartMs(System.currentTimeMillis())
            if (cursor !in days) cursor -= dayMs
            var streak = 0
            while (cursor in days) {
                streak++
                cursor -= dayMs
            }
            return streak
        }

    private fun dayStartMs(timeMs: Long): Long {
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = timeMs
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
        cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun recordStatPlay(id: String, title: String, artist: String) {
        if (id.isBlank() || id == statsLastMediaId) return
        statsLastMediaId = id
        val now = System.currentTimeMillis()
        val existing = listeningStats.firstOrNull { it.id == id }
        listeningStats = if (existing != null) {
            listeningStats.map {
                if (it.id == id) it.copy(
                    title = title.ifBlank { it.title },
                    artist = artist.ifBlank { it.artist },
                    plays = it.plays + 1,
                    lastPlayedAt = now,
                ) else it
            }
        } else {
            listOf(
                ListeningStat(id, title, artist, plays = 1, seconds = 0L, lastPlayedAt = now)
            ) + listeningStats
        }
        writeListeningStats()
    }

    private fun accumulateListeningSeconds() {
        val now = System.currentTimeMillis()
        val last = statsLastTickAt
        statsLastTickAt = now
        if (last <= 0L) return
        val deltaSec = ((now - last) / 1000L).coerceIn(0L, 5L)
        if (deltaSec <= 0L) return
        val info = nowPlaying ?: return
        val id = info.id
        if (listeningStats.none { it.id == id }) {
            recordStatPlay(id, info.title, info.artist)
        }
        listeningStats = listeningStats.map {
            if (it.id == id) it.copy(seconds = it.seconds + deltaSec, lastPlayedAt = now) else it
        }
        if (++statsDirtyTicks >= 20) {
            statsDirtyTicks = 0
            writeListeningStats()
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val lyricsSourceChanged = transform(settings).lyricsSource != settings.lyricsSource
        val next = transform(settings)
        settings = next
        settingsStore.saveSettings(next)
        // Changing the preferred lyrics source should refetch the current song.
        if (lyricsSourceChanged) retryLyrics()
    }

    fun saveProfile(next: UserProfile) {
        profile = next
        settingsStore.saveProfile(next, accountKey())
        scheduleCloudUpload()
        val current = authUser
        if (current != null && next.displayName.isNotBlank() && next.displayName != current.name) {
            val updated = current.copy(name = next.displayName)
            authUser = updated
            saveAuthSession(updated)
        }
    }

    // ----- Profile photo: stored per account as a real image file, and
    // synced to Firestore (users/{uid}/mmusic/profilePhoto, base64 JPEG) so
    // the same account shows its photo after login on any device. A picked
    // content:// URI alone is device-local and would vanish elsewhere. -----

    private fun profilePhotoFile(): java.io.File =
        java.io.File(appContext.filesDir, "profile_photo_${accountKey()}.jpg")

    /**
     * File URI plus a version stamp. Coil keys its image cache by URI string,
     * so rewriting the same photo/banner file (same path) kept showing the old
     * bitmap until the app was reopened. The stamp makes every rewrite a new
     * cache key while the file path itself stays the same.
     */
    private fun versionedFileUri(file: java.io.File): String =
        Uri.fromFile(file).toString() + "?v=" + file.lastModified()

    /** Copies [uri] into this account's photo file: EXIF-rotated, center-cropped square, 512px JPEG. */
    private fun copyPhotoToLocal(uri: Uri): java.io.File {
        val target = profilePhotoFile()
        target.parentFile?.mkdirs()
        val resolver = appContext.contentResolver
        val rotation = runCatching {
            resolver.openInputStream(uri)?.use { input ->
                when (
                    ExifInterface(input).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL,
                    )
                ) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        }.getOrDefault(0f)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        var w = bounds.outWidth
        var h = bounds.outHeight
        while (w > 1024 || h > 1024) {
            sample *= 2
            w /= 2
            h /= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        var bmp = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: error("Gambar tidak terbaca")
        if (rotation != 0f) {
            val rotated = Bitmap.createBitmap(
                bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rotation) }, true,
            )
            if (rotated != bmp) {
                bmp.recycle()
                bmp = rotated
            }
        }
        val side = minOf(bmp.width, bmp.height)
        val cropped = Bitmap.createBitmap(
            bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side,
        )
        if (cropped != bmp) bmp.recycle()
        val scaled = Bitmap.createScaledBitmap(cropped, 512, 512, true)
        if (scaled != cropped) cropped.recycle()
        target.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        scaled.recycle()
        return target
    }

    fun saveProfilePhoto(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val file = copyPhotoToLocal(uri)
                // Fresh version so the new photo is never served from cache.
                val localUri = Uri.fromFile(file).toString() + "?v=" + System.currentTimeMillis()
                withContext(Dispatchers.Main) {
                    profile = profile.copy(photoUri = localUri)
                    settingsStore.saveProfile(profile, accountKey())
                }
                uploadProfilePhoto(file)
                scheduleCloudUpload()
            }
        }
    }

    private fun profilePhotoDocRef(): com.google.firebase.firestore.DocumentReference? {
        val uid = runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull()
            ?: return null
        return runCatching {
            com.google.firebase.firestore.FirebaseFirestore.getInstance()
                .collection("users").document(uid)
                .collection("mmusic").document("profilePhoto")
        }.getOrNull()
    }

    private suspend fun uploadProfilePhoto(file: java.io.File) {
        if (!cloudSyncActive) return
        val ref = profilePhotoDocRef() ?: return
        runCatching {
            val data = mapOf<String, Any>(
                "data" to Base64.encodeToString(file.readBytes(), Base64.NO_WRAP),
                "updatedAt" to System.currentTimeMillis(),
            )
            ref.set(data).await()
        }
    }

    /** Pulls this account's cloud photo into the local file (or migrates an
     *  existing device-local pick up to the cloud) so the photo survives
     *  login on any device. Runs inside pullAndMergeCloudData. */
    private suspend fun syncProfilePhotoFromCloud() {
        val localFile = withContext(Dispatchers.IO) {
            runCatching {
                val ref = profilePhotoDocRef()
                val snap = ref?.let { runCatching { it.get().await() }.getOrNull() }
                val remoteData = snap?.takeIf { it.exists() }?.getString("data")
                if (!remoteData.isNullOrBlank()) {
                    val bytes = Base64.decode(remoteData, Base64.DEFAULT)
                    if (bytes.size > 1024) {
                        val file = profilePhotoFile()
                        file.parentFile?.mkdirs()
                        file.writeBytes(bytes)
                        return@runCatching file
                    }
                }
                // No cloud photo yet: migrate a previously picked local photo
                // (or push one that only made it to the local file so far).
                val currentUri = profile.photoUri.takeIf { it.isNotBlank() }
                if (currentUri != null) {
                    val uri = runCatching { Uri.parse(currentUri) }.getOrNull()
                    if (uri != null) {
                        val isLocalFile = currentUri.startsWith(
                            Uri.fromFile(profilePhotoFile()).toString(),
                        )
                        val file = if (isLocalFile) {
                            profilePhotoFile().takeIf { it.exists() }
                        } else {
                            copyPhotoToLocal(uri)
                        }
                        if (file != null) {
                            uploadProfilePhoto(file)
                            return@runCatching file
                        }
                    }
                }
                null
            }.getOrNull()
        } ?: return
        val localUri = versionedFileUri(localFile)
        if (profile.photoUri != localUri) {
            withContext(Dispatchers.Main) {
                profile = profile.copy(photoUri = localUri)
                settingsStore.saveProfile(profile, accountKey())
            }
        }
    }

    // ----- Profile banner: same mechanism as the photo (per-account file +
    // Firestore base64) so it comes back after login on any device, plus a
    // stored crop transform (zoom/pan) applied when rendering. -----

    private fun profileBannerFile(): java.io.File =
        java.io.File(appContext.filesDir, "profile_banner_${accountKey()}.jpg")

    /** Copies [uri] into this account's banner file: EXIF-rotated, max 1600px, JPEG. */
    private fun copyBannerToLocal(uri: Uri): java.io.File {
        val target = profileBannerFile()
        target.parentFile?.mkdirs()
        val resolver = appContext.contentResolver
        val rotation = runCatching {
            resolver.openInputStream(uri)?.use { input ->
                when (
                    ExifInterface(input).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL,
                    )
                ) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        }.getOrDefault(0f)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        val srcW = bounds.outWidth
        val srcH = bounds.outHeight
        while (srcW > 0 && srcH > 0 && (srcW / sample > 1600 || srcH / sample > 1600)) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        var bmp = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: error("Gambar tidak terbaca")
        if (rotation != 0f) {
            val rotated = Bitmap.createBitmap(
                bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rotation) }, true,
            )
            if (rotated != bmp) {
                bmp.recycle()
                bmp = rotated
            }
        }
        val maxSide = maxOf(bmp.width, bmp.height)
        val scaled = if (maxSide > 1600) {
            val ratio = 1600f / maxSide
            Bitmap.createScaledBitmap(
                bmp,
                (bmp.width * ratio).toInt().coerceAtLeast(1),
                (bmp.height * ratio).toInt().coerceAtLeast(1),
                true,
            )
        } else {
            bmp
        }
        if (scaled != bmp) bmp.recycle()
        target.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        scaled.recycle()
        return target
    }

    fun saveProfileBanner(uri: Uri, scale: Float, offsetX: Float, offsetY: Float) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val file = copyBannerToLocal(uri)
                // Fresh version so the new banner is never served from cache.
                val localUri = Uri.fromFile(file).toString() + "?v=" + System.currentTimeMillis()
                withContext(Dispatchers.Main) {
                    profile = profile.copy(
                        bannerUri = localUri,
                        bannerScale = scale,
                        bannerOffsetX = offsetX,
                        bannerOffsetY = offsetY,
                    )
                    settingsStore.saveProfile(profile, accountKey())
                }
                uploadProfileBanner(file)
                scheduleCloudUpload()
            }
        }
    }

    private fun profileBannerDocRef(): com.google.firebase.firestore.DocumentReference? {
        val uid = runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull()
            ?: return null
        return runCatching {
            com.google.firebase.firestore.FirebaseFirestore.getInstance()
                .collection("users").document(uid)
                .collection("mmusic").document("profileBanner")
        }.getOrNull()
    }

    private suspend fun uploadProfileBanner(file: java.io.File) {
        if (!cloudSyncActive) return
        val ref = profileBannerDocRef() ?: return
        runCatching {
            val data = mapOf<String, Any>(
                "data" to Base64.encodeToString(file.readBytes(), Base64.NO_WRAP),
                "updatedAt" to System.currentTimeMillis(),
            )
            ref.set(data).await()
        }
    }

    /** Pulls this account's cloud banner into the local file (or migrates an
     *  existing device-local pick up to the cloud) so the banner survives
     *  login on any device. Runs inside pullAndMergeCloudData. */
    private suspend fun syncProfileBannerFromCloud() {
        val localFile = withContext(Dispatchers.IO) {
            runCatching {
                val ref = profileBannerDocRef()
                val snap = ref?.let { runCatching { it.get().await() }.getOrNull() }
                val remoteData = snap?.takeIf { it.exists() }?.getString("data")
                if (!remoteData.isNullOrBlank()) {
                    val bytes = Base64.decode(remoteData, Base64.DEFAULT)
                    if (bytes.size > 1024) {
                        val file = profileBannerFile()
                        file.parentFile?.mkdirs()
                        file.writeBytes(bytes)
                        return@runCatching file
                    }
                }
                // No cloud banner yet: reuse/migrate a previously picked local banner.
                val existing = profileBannerFile().takeIf { it.exists() }
                val currentUri = profile.bannerUri.takeIf { it.isNotBlank() }
                if (currentUri != null) {
                    val isLocalFile = currentUri.startsWith(
                        Uri.fromFile(profileBannerFile()).toString(),
                    )
                    if (isLocalFile) return@runCatching existing
                    val uri = runCatching { Uri.parse(currentUri) }.getOrNull()
                    if (uri != null) {
                        val file = runCatching { copyBannerToLocal(uri) }.getOrNull()
                        if (file != null) {
                            uploadProfileBanner(file)
                            return@runCatching file
                        }
                    }
                }
                existing
            }.getOrNull()
        } ?: return
        val localUri = versionedFileUri(localFile)
        if (profile.bannerUri != localUri) {
            withContext(Dispatchers.Main) {
                profile = profile.copy(bannerUri = localUri)
                settingsStore.saveProfile(profile, accountKey())
            }
        }
    }

    // ----- Inbox: Firestore messages from the app team to every user -----
    // Messages live in the top-level `inbox` collection (broadcast). Read
    // state is kept locally per account in SharedPreferences. Only the
    // privileged account may write; the check compares a SHA-256 hash of the
    // lowercased email so the address itself never appears in the source.

    var inboxMessages by mutableStateOf<List<InboxMessage>>(emptyList())
        private set
    var inboxLoading by mutableStateOf(false)
        private set
    var inboxError by mutableStateOf<String?>(null)
        private set
    var inboxSending by mutableStateOf(false)
        private set
    var inboxSendResult by mutableStateOf<String?>(null)
        private set
    private var inboxReadIds by mutableStateOf<Set<String>>(emptySet())
    private var inboxDismissedIds by mutableStateOf<Set<String>>(emptySet())

    private fun inboxPrefs() =
        appContext.getSharedPreferences("mmusic_inbox", Context.MODE_PRIVATE)

    private fun readInboxIds(): Set<String> =
        inboxPrefs().getStringSet("read_${accountKey()}", emptySet())?.toSet() ?: emptySet()

    private fun readInboxDismissedIds(): Set<String> =
        inboxPrefs().getStringSet("dismissed_${accountKey()}", emptySet())?.toSet()
            ?: emptySet()

    private fun sha256Hex(value: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        return digest.digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    /** True only for the privileged account; never exposes which account it is. */
    val inboxIsAdmin: Boolean
        get() {
            val email = authUser?.email?.trim()?.lowercase().orEmpty()
            if (email.isEmpty()) return false
            return sha256Hex(email) == INBOX_WRITER_HASH
        }

    val inboxUnreadCount: Int
        get() = inboxMessages.count { it.id !in inboxReadIds }

    private fun ensureAnnouncementSubscription() {
        if (!firebaseConfigured) return
        runCatching {
            FirebaseMessaging.getInstance()
                .subscribeToTopic(com.mmusic.push.MmusicMessagingService.ANNOUNCEMENTS_TOPIC)
        }
    }

    fun loadInbox() {
        if (authUser == null) {
            inboxMessages = emptyList()
            return
        }
        inboxReadIds = readInboxIds()
        inboxDismissedIds = readInboxDismissedIds()
        if (!firebaseConfigured) {
            inboxMessages = emptyList()
            inboxError = null
            return
        }
        ensureAnnouncementSubscription()
        inboxLoading = true
        inboxError = null
        viewModelScope.launch {
            runCatching {
                com.google.firebase.firestore.FirebaseFirestore.getInstance()
                    .collection("inbox")
                    .orderBy("timestamp", com.google.firebase.firestore.Query.Direction.DESCENDING)
                    .limit(100)
                    .get()
                    .await()
            }.onSuccess { snapshot ->
                inboxMessages = snapshot.documents.mapNotNull { doc ->
                    if (doc.id in inboxDismissedIds) return@mapNotNull null
                    InboxMessage(
                        id = doc.id,
                        text = doc.getString("text").orEmpty(),
                        imageBase64 = doc.getString("imageBase64")?.takeIf { it.isNotBlank() },
                        timestamp = doc.getLong("timestamp") ?: 0L,
                    )
                }
            }.onFailure { error ->
                Log.w("Inbox", "load failed: ${error.javaClass.simpleName}")
                inboxError = "Inbox tidak bisa dimuat. Coba lagi nanti."
            }
            inboxLoading = false
        }
    }

    fun markInboxRead(id: String) {
        if (id.isBlank() || id in inboxReadIds) return
        val next = inboxReadIds + id
        inboxReadIds = next
        inboxPrefs().edit().putStringSet("read_${accountKey()}", next).apply()
    }

    /** Hides a broadcast announcement for this account only (local, persisted). */
    fun dismissInboxMessage(id: String) {
        if (id.isBlank()) return
        val next = inboxDismissedIds + id
        inboxDismissedIds = next
        inboxPrefs().edit().putStringSet("dismissed_${accountKey()}", next).apply()
        inboxMessages = inboxMessages.filterNot { it.id == id }
    }

    /**
     * Privileged account only: removes the announcement for everybody by
     * deleting the Firestore document, then updates the local list immediately.
     */
    fun deleteInboxMessage(id: String, onDone: (Boolean) -> Unit = {}) {
        if (!inboxIsAdmin) {
            onDone(false)
            return
        }
        if (!firebaseConfigured) {
            onDone(false)
            return
        }
        viewModelScope.launch {
            val success = runCatching {
                com.google.firebase.firestore.FirebaseFirestore.getInstance()
                    .collection("inbox")
                    .document(id)
                    .delete()
                    .await()
            }.isSuccess
            if (success) {
                inboxMessages = inboxMessages.filterNot { it.id == id }
                inboxReadIds = inboxReadIds - id
            }
            onDone(success)
        }
    }

    /** Whether this account has already opened [id] (local, per-account). */
    fun isInboxRead(id: String): Boolean = id in inboxReadIds

    fun clearInboxSendResult() {
        inboxSendResult = null
    }

    fun sendInboxMessage(text: String, imageUri: Uri?, onSent: () -> Unit = {}) {
        // Fails closed: a non-privileged account gets a generic error and
        // nothing else happens.
        if (!inboxIsAdmin) {
            inboxSendResult = "Gagal mengirim."
            return
        }
        if (text.isBlank() && imageUri == null) {
            inboxSendResult = "Tulis pesan atau pilih gambar dulu."
            return
        }
        if (!firebaseConfigured) {
            inboxSendResult = "Gagal mengirim."
            return
        }
        inboxSending = true
        inboxSendResult = null
        viewModelScope.launch {
            val imageBase64 = imageUri?.let { uri ->
                withContext(Dispatchers.IO) {
                    runCatching { compressInboxImage(uri) }.getOrNull()
                }
            }
            if (imageUri != null && imageBase64 == null) {
                inboxSendResult = "Gambar gagal diproses."
                inboxSending = false
                return@launch
            }
            runCatching {
                com.google.firebase.firestore.FirebaseFirestore.getInstance()
                    .collection("inbox")
                    .add(
                        mapOf(
                            "sender" to "M-Music",
                            "text" to text.trim(),
                            "imageBase64" to (imageBase64 ?: ""),
                            "timestamp" to System.currentTimeMillis(),
                        )
                    )
                    .await()
            }.onSuccess {
                inboxSendResult = "Pesan terkirim."
                loadInbox()
                onSent()
            }.onFailure { error ->
                Log.w("Inbox", "send failed: ${error.javaClass.simpleName}")
                inboxSendResult = "Gagal mengirim."
            }
            inboxSending = false
        }
    }

    /** Downscales and JPEG-compresses a picked image until it is <= ~500KB. */
    private fun compressInboxImage(uri: Uri): String =
        compressImage(uri, maxSide = 1280, maxBytes = 500_000)


    private fun compressImage(uri: Uri, maxSide: Int, maxBytes: Int): String {
        val resolver = appContext.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / sample > maxSide || bounds.outHeight / sample > maxSide) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        var bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: error("Gambar tidak terbaca")
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest > maxSide) {
            val ratio = maxSide.toFloat() / longest
            val scaled = Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * ratio).toInt().coerceAtLeast(1),
                (bitmap.height * ratio).toInt().coerceAtLeast(1),
                true,
            )
            if (scaled != bitmap) bitmap.recycle()
            bitmap = scaled
        }
        val output = java.io.ByteArrayOutputStream()
        var quality = 85
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)
        while (output.size() > maxBytes && quality > 30) {
            output.reset()
            quality -= 10
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)
        }
        bitmap.recycle()
        return Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
    }


    // ----- Playlist import (Spotify / YouTube / Apple Music link) -----
    private val playlistImporter = PlaylistImporter(youTubeRepository)

    var playlistImportLoading by mutableStateOf(false)
        private set
    var playlistImportProgress by mutableStateOf(0f)
        private set
    var playlistImportMessage by mutableStateOf<String?>(null)
        private set
    var lastImport by mutableStateOf<ImportedPlaylist?>(null)
        private set
    var importedPlaylists by mutableStateOf<List<ImportedPlaylist>>(emptyList())
        private set

    fun importPlaylistFromLink(url: String) {
        val link = url.trim()
        if (link.isBlank() || playlistImportLoading) return
        playlistImportLoading = true
        playlistImportMessage = null
        playlistImportProgress = 0f
        viewModelScope.launch {
            runCatching {
                playlistImporter.import(link) { done, total ->
                    playlistImportProgress = if (total > 0) done.toFloat() / total else 0f
                }
            }.onSuccess { result ->
                val imported = ImportedPlaylist(
                    title = result.title,
                    source = result.source.label,
                    songs = result.songs,
                )
                lastImport = imported
                importedPlaylists = listOf(imported) + importedPlaylists
                writeImportedPlaylists(importedPlaylists)
                playlistImportMessage = "${result.source.label}: ${result.songs.size} dari " +
                    "${result.totalTracks} lagu berhasil dicocokkan" +
                    if (result.unmatched > 0) " (${result.unmatched} dilewati)" else ""
            }.onFailure { error ->
                playlistImportMessage = error.message ?: "Impor playlist gagal."
            }
            playlistImportLoading = false
            playlistImportProgress = 0f
        }
    }

    // Imported playlists persist so they keep showing in the Library tab.
    private fun importedPrefs() =
        appContext.getSharedPreferences("mmusic_imported", Context.MODE_PRIVATE)

    private fun readImportedPlaylists(): List<ImportedPlaylist> {
        val raw = importedPrefs().getString("playlists_v1_${accountKey()}", null)
            ?: importedPrefs().getString("playlists_v1", null)
            ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val songArray = item.optJSONArray("songs") ?: JSONArray()
                    val songs = buildList {
                        for (j in 0 until songArray.length()) {
                            val s = songArray.optJSONObject(j) ?: continue
                            val videoId = s.optString("videoId")
                            if (videoId.isBlank()) continue
                            add(
                                OnlineSong(
                                    videoId = videoId,
                                    title = s.optString("title"),
                                    artist = s.optString("artist"),
                                    durationSeconds = s.optInt("duration", -1).takeIf { it > 0 },
                                    thumbnailUrl = s.optString("thumbnail").takeIf { it.isNotBlank() },
                                    album = s.optString("album").takeIf { it.isNotBlank() },
                                )
                            )
                        }
                    }
                    if (songs.isNotEmpty()) {
                        add(
                            ImportedPlaylist(
                                title = item.optString("title").ifBlank { "Playlist impor" },
                                source = item.optString("source").ifBlank { "Impor" },
                                songs = songs,
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeImportedPlaylists(playlists: List<ImportedPlaylist>) {
        runCatching {
            val array = JSONArray()
            playlists.forEach { imported ->
                val songArray = JSONArray()
                imported.songs.forEach { song ->
                    songArray.put(
                        JSONObject().apply {
                            put("videoId", song.videoId)
                            put("title", song.title)
                            put("artist", song.artist)
                            put("duration", song.durationSeconds ?: -1)
                            put("thumbnail", song.thumbnailUrl ?: "")
                            put("album", song.album ?: "")
                        }
                    )
                }
                array.put(
                    JSONObject().apply {
                        put("title", imported.title)
                        put("source", imported.source)
                        put("songs", songArray)
                    }
                )
            }
            importedPrefs().edit().putString("playlists_v1_${accountKey()}", array.toString()).apply()
        }
        scheduleCloudUpload()
    }

    /** Opens an imported playlist in the Playlist tab's detail page. */
    fun openImportedPlaylist(imported: ImportedPlaylist) {
        playlistDetailJob?.cancel()
        openedPlaylist = PlaylistSummary(
            id = "imported_${imported.source}_${imported.songs.hashCode()}",
            title = imported.title,
            author = imported.source,
            thumbnailUrl = imported.songs.firstOrNull()?.thumbnailUrl,
        )
        openedPlaylistSongs = imported.songs
        openedPlaylistLoading = false
    }

    // ----- Local library -----
    var songs by mutableStateOf<List<Song>>(emptyList())
        private set
    var songsQuery by mutableStateOf("")
        private set
    var isLoadingSongs by mutableStateOf(false)
        private set

    // Cached: recomputing this filter on every recomposition is costly on
    // entry-level phones with large local libraries.
    val filteredSongs: List<Song> by derivedStateOf {
        val query = songsQuery.trim()
        if (query.isEmpty()) {
            songs
        } else {
            songs.filter { song ->
                song.title.contains(query, ignoreCase = true) ||
                    song.artist.contains(query, ignoreCase = true) ||
                    song.album.contains(query, ignoreCase = true)
            }
        }
    }

    // ----- YouTube Music (online) -----
    var onlineSongs by mutableStateOf<List<OnlineSong>>(emptyList())
        private set
    var onlineArtists by mutableStateOf<List<ArtistSummary>>(emptyList())
        private set
    var onlinePlaylists by mutableStateOf<List<PlaylistSummary>>(emptyList())
        private set
    var onlineQuery by mutableStateOf("")
        private set
    var isLoadingOnline by mutableStateOf(false)
        private set
    var isResolvingStream by mutableStateOf(false)
        private set
    var onlineError by mutableStateOf<String?>(null)
        private set

    /** Artist promoted inside search results (4 songs + profile card). */
    var featuredArtist by mutableStateOf<ArtistSummary?>(null)
        private set

    var activeArtist by mutableStateOf<ArtistSummary?>(null)
        private set
    var artistProfile by mutableStateOf<ArtistProfile?>(null)
        private set
    var artistProfileLoading by mutableStateOf(false)
        private set

    private var artistProfileJob: Job? = null

    private var onlineIndex = -1
    private var onlineJob: Job? = null
    private var resolveToken = 0

    // ----- Home shelves (10 mood categories, persisted so they stay stable) -----
    var homeCategories by mutableStateOf<Map<String, List<OnlineSong>>>(emptyMap())
        private set
    var homeCategoriesLoading by mutableStateOf(false)
        private set

    private var homeJob: Job? = null
    private var homeCategoriesLoaded = false
    private var playbackOnline: List<OnlineSong> = emptyList()

    // ----- Playlists (community playlists + their tracks) -----
    var playlistCategories by mutableStateOf<Map<String, List<PlaylistSummary>>>(emptyMap())
        private set
    var playlistCategoriesLoading by mutableStateOf(false)
        private set
    var playlistQuery by mutableStateOf("")
        private set
    var playlistResults by mutableStateOf<List<PlaylistSummary>>(emptyList())
        private set
    var playlistSearchLoading by mutableStateOf(false)
        private set
    var playlistError by mutableStateOf<String?>(null)
        private set

    var openedPlaylist by mutableStateOf<PlaylistSummary?>(null)
        private set
    var openedPlaylistSongs by mutableStateOf<List<OnlineSong>>(emptyList())
        private set
    var openedPlaylistLoading by mutableStateOf(false)
        private set

    private var playlistCategoriesJob: Job? = null
    private var playlistCategoriesLoaded = false
    private var playlistSearchJob: Job? = null
    private var playlistDetailJob: Job? = null

    // ----- Radio shelves (categories of stations, like Home) -----
    var radioCategories by mutableStateOf<Map<String, List<RadioStation>>>(emptyMap())
        private set
    var radioCategoriesLoading by mutableStateOf(false)
        private set

    private var radioCategoriesJob: Job? = null
    private var radioCategoriesLoaded = false

    // ----- Search genres (Apple Music-style tiles) -----
    var activeGenre by mutableStateOf<Genre?>(null)
        private set
    var genreSongs by mutableStateOf<List<OnlineSong>>(emptyList())
        private set
    var genreLoading by mutableStateOf(false)
        private set
    var genreError by mutableStateOf<String?>(null)
        private set

    private var genreJob: Job? = null

    // ----- Video tab (popular videos + search, from all YouTube channels) -----
    var activeVideo by mutableStateOf<VideoSummary?>(null)
        private set
    var videoFeed by mutableStateOf<List<VideoSummary>>(emptyList())
        private set
    var videoResults by mutableStateOf<List<VideoSummary>>(emptyList())
        private set
    var videoQuery by mutableStateOf("")
        private set
    var videoLoading by mutableStateOf(false)
        private set
    var videoLoadingMore by mutableStateOf(false)
        private set
    var videoSearchActive by mutableStateOf(false)
        private set
    var videoError by mutableStateOf<String?>(null)
        private set
    var videoSelectedChip by mutableStateOf<String?>(null)
        private set

    // ----- Video channel page (opened from a video avatar) -----
    var activeChannel by mutableStateOf<ChannelSummary?>(null)
        private set
    var channelProfile by mutableStateOf<ChannelProfile?>(null)
        private set
    var channelProfileLoading by mutableStateOf(false)
        private set
    var channelProfileError by mutableStateOf<String?>(null)
        private set
    private var channelProfileJob: Job? = null

    private var videoFeedJob: Job? = null
    private var videoSearchJob: Job? = null
    private var videoFeedLoaded = false
    private var videoSearchContinuation: String? = null
    private var videoTopicOrder: List<Int> = emptyList()
    private var videoTopicCursor = 0

    private fun nextVideoTopic(): String {
        if (videoTopicOrder.isEmpty() || videoTopicCursor >= videoTopicOrder.size) {
            videoTopicOrder = VIDEO_TOPICS.indices.shuffled()
            videoTopicCursor = 0
        }
        return VIDEO_TOPICS[videoTopicOrder[videoTopicCursor++]]
    }

    /** Loads the first page of popular videos, mixed with a random topic. */
    fun loadVideoFeed(force: Boolean = false) {
        if (!force && (videoFeedLoaded || videoFeedJob?.isActive == true)) return
        videoFeedJob?.cancel()
        videoFeedJob = viewModelScope.launch {
            videoLoading = true
            videoError = null
            val popular = runCatching { youTubeRepository.trendingVideos() }.getOrNull()
            val extra = runCatching { youTubeRepository.searchVideos(nextVideoTopic()) }.getOrNull()
            val merged = ((popular?.items.orEmpty()) + extra?.items.orEmpty())
                .distinctBy { it.videoId }
                .shuffled()
                .take(60)
            if (merged.isEmpty()) {
                videoError = "Tidak bisa memuat video. Periksa koneksi lalu coba lagi."
            } else {
                videoFeed = merged
                videoFeedLoaded = true
                // Warm the stream cache for the first few cards so the first
                // tap opens the player without the extraction wait.
                viewModelScope.launch {
                    merged.take(3).forEach { item ->
                        runCatching { youTubeRepository.resolveVideo(item.videoId, null) }
                    }
                }
            }
            videoLoading = false
        }
    }

    fun retryVideoFeed() {
        videoFeedLoaded = false
        videoFeed = emptyList()
        loadVideoFeed(force = true)
    }

    fun onVideoQueryChange(value: String) {
        videoQuery = value
        if (value.isBlank() && videoSearchActive) clearVideoSearch()
    }

    fun selectVideoChip(chip: VideoChip) {
        videoSelectedChip = chip.label
        if (chip.query == null) {
            clearVideoSearch()
        } else {
            videoQuery = chip.query
            submitVideoSearch()
        }
    }

    fun submitVideoSearch() {
        val query = videoQuery.trim()
        if (query.isEmpty()) return
        videoSearchJob?.cancel()
        videoSelectedChip = null
        videoSearchActive = true
        videoSearchJob = viewModelScope.launch {
            videoLoading = true
            videoError = null
            runCatching { youTubeRepository.searchVideos(query) }
                .onSuccess { page ->
                    videoResults = page.items
                    videoSearchContinuation = page.continuation
                    if (page.items.isEmpty()) {
                        videoError = "Tidak ada video untuk \"$query\"."
                    }
                }
                .onFailure { videoError = it.message ?: "Pencarian video gagal" }
            videoLoading = false
        }
    }

    fun clearVideoSearch() {
        videoSearchJob?.cancel()
        videoSearchActive = false
        videoSelectedChip = null
        videoResults = emptyList()
        videoSearchContinuation = null
        videoError = null
        videoQuery = ""
    }

    /** Appends another page (search continuation, or a new random topic). */
    fun loadMoreVideos() {
        if (videoLoading || videoLoadingMore) return
        if (videoSearchActive && videoSearchContinuation == null) return
        videoLoadingMore = true
        viewModelScope.launch {
            val page = runCatching {
                if (videoSearchActive) {
                    youTubeRepository.searchVideos("", videoSearchContinuation)
                } else {
                    youTubeRepository.searchVideos(nextVideoTopic())
                }
            }.getOrNull()
            if (page != null) {
                if (videoSearchActive) {
                    videoSearchContinuation = page.continuation
                    videoResults = (videoResults + page.items).distinctBy { it.videoId }
                } else {
                    videoFeed = (videoFeed + page.items).distinctBy { it.videoId }
                }
            }
            videoLoadingMore = false
        }
    }

    /** Tapping a video plays its audio (music-video audio) via the player. */
    fun playVideo(video: VideoSummary) {
        val list = if (videoSearchActive) videoResults else videoFeed
        val queue = list.map { it.toOnlineSong() }
        val index = queue.indexOfFirst { it.videoId == video.videoId }
            .takeIf { it >= 0 } ?: 0
        if (queue.isEmpty()) return
        playOnlineList(queue, index)
    }

    fun playVideoAt(index: Int) {
        val list = if (videoSearchActive) videoResults else videoFeed
        val queue = list.map { it.toOnlineSong() }
        if (index !in queue.indices) return
        playOnlineList(queue, index)
    }

    fun openVideo(video: VideoSummary) {
        withController { it.pause() }
        if (video.channel.isNotBlank()) {
            watchedChannels = watchedChannels + (video.channel to
                ((watchedChannels[video.channel] ?: 0) + 1))
        }
        activeVideo = video
    }

    /** Channels the user actually watched, used to rank recommendations. */
    var watchedChannels by mutableStateOf<Map<String, Int>>(emptyMap())
        private set

    /**
     * Algorithmic video recommendations for the Home tab: popularity
     * (views), recency and channels the user has watched before, with a
     * light shuffle inside the top group so the shelf does not go stale.
     */
    val videoRecommendations: List<VideoSummary>
        get() {
            val pool = videoFeed
            if (pool.isEmpty()) return emptyList()
            val scored = pool.map { video ->
                val views = parseViewCount(video.viewsText)
                val days = parseAgeDays(video.publishedText)
                var score = kotlin.math.ln((views ?: 0L).toDouble() + 1.0)
                score -= (days ?: 30.0) * 0.08
                score += (watchedChannels[video.channel] ?: 0) * 1.5
                if (video.channel.isNotBlank() &&
                    watchedChannels.keys.any { it.equals(video.channel, ignoreCase = true) }
                ) {
                    score += 0.5
                }
                video to score
            }.sortedByDescending { it.second }
            val top = scored.take(20).map { it.first }.shuffled(Random(System.nanoTime()))
            val rest = scored.drop(20).map { it.first }
            return (top + rest).take(12)
        }

    fun closeVideo() {
        activeVideo = null
    }

    /**
     * Opens the uploader's channel page. Falls back to the data embedded in the
     * video card when the channel id is missing, so the page still appears.
     */
    fun openChannel(video: VideoSummary) {
        activeChannel = ChannelSummary(
            id = video.channelId ?: video.channel,
            name = video.channel,
            avatarUrl = video.channelAvatarUrl,
        )
        channelProfile = null
        channelProfileError = null
        channelProfileJob?.cancel()

        val channelId = video.channelId
        if (channelId == null) {
            channelProfileError = "Channel video ini tidak dikenali."
            return
        }

        channelProfileJob = viewModelScope.launch {
            channelProfileLoading = true
            val profile = runCatching { youTubeRepository.channelProfile(channelId) }.getOrNull()
            if (activeChannel?.id != channelId) {
                channelProfileLoading = false
                return@launch
            }
            channelProfile = profile
            channelProfileError = if (profile == null) {
                "Tidak bisa memuat channel. Periksa koneksi lalu coba lagi."
            } else {
                null
            }
            channelProfileLoading = false
        }
    }

    fun retryChannelProfile() {
        val summary = activeChannel ?: return
        val id = summary.id
        channelProfileError = null
        channelProfileJob?.cancel()
        channelProfileJob = viewModelScope.launch {
            channelProfileLoading = true
            val profile = runCatching { youTubeRepository.channelProfile(id) }.getOrNull()
            if (activeChannel?.id == id) {
                channelProfile = profile
                channelProfileError = if (profile == null) {
                    "Tidak bisa memuat channel. Periksa koneksi lalu coba lagi."
                } else {
                    null
                }
            }
            channelProfileLoading = false
        }
    }

    fun closeChannel() {
        channelProfileJob?.cancel()
        activeChannel = null
        channelProfile = null
        channelProfileError = null
        channelProfileLoading = false
    }

    /** Opens a video tapped inside a channel page. */
    fun playChannelVideo(video: VideoSummary) {
        closeChannel()
        openVideo(video)
    }

    suspend fun resolveVideoStream(
        videoId: String,
        maxHeight: Int? = null,
        sabrAllowed: Boolean = true,
        hlsAllowed: Boolean = true,
    ): ResolvedVideo? =
        youTubeRepository.resolveVideo(videoId, maxHeight, sabrAllowed, hlsAllowed)

    /** Warms the stream cache for a video (e.g. the next Short) in the background. */
    fun preloadVideoStream(videoId: String) {
        viewModelScope.launch {
            runCatching { youTubeRepository.resolveVideo(videoId, null) }
        }
    }

    fun invalidateVideoStream(videoId: String) {
        youTubeRepository.invalidateVideo(videoId)
    }

    /** Ktor client used by the SABR video player data sources. */
    fun sabrHttpClient(): io.ktor.client.HttpClient = youTubeRepository.sabrHttpClient

    suspend fun loadVideoDetails(videoId: String): VideoDetails? =
        youTubeRepository.videoDetails(videoId)

    // ----- Auth (Firebase Auth when configured, local accounts until then) -----
    var authUser by mutableStateOf<AuthUser?>(loadAuthSession())
        private set

    /** Short stage label shown under the login button while signing in. */
    var loginProgress by mutableStateOf<String?>(null)
        private set

    /**
     * True once Firebase is initialized — normally by the google-services
     * plugin (app/google-services.json), or manually when the BuildConfig
     * FIREBASE_* fields are filled in.
     */
    val firebaseConfigured: Boolean
        get() = FirebaseApp.getApps(appContext).isNotEmpty()

    private fun authPrefs() =
        appContext.getSharedPreferences("mmusic_auth", Context.MODE_PRIVATE)

    private fun accountsPrefs() =
        appContext.getSharedPreferences("mmusic_accounts", Context.MODE_PRIVATE)

    private fun loadAuthSession(): AuthUser? {
        val prefs = appContext.getSharedPreferences("mmusic_auth", Context.MODE_PRIVATE)
        val name = prefs.getString("user_name", null)?.takeIf { it.isNotBlank() } ?: return null
        return AuthUser(name = name, email = prefs.getString("user_email", "").orEmpty())
    }

    private fun saveAuthSession(user: AuthUser) {
        authPrefs().edit()
            .putString("user_name", user.name)
            .putString("user_email", user.email)
            .apply()
    }

    fun logout() {
        authUser = null
        authPrefs().edit().clear().apply()
        if (firebaseConfigured && FirebaseApp.getApps(appContext).isNotEmpty()) {
            runCatching { FirebaseAuth.getInstance().signOut() }
        }
        cloudSyncActive = false
        reloadAccountData()
    }

    private fun hashPassword(password: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        return digest.digest(password.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    /**
     * Logs in (or registers, when [register]) with username/email + password.
     * Returns null on success (and sets [authUser]) or an Indonesian error.
     */
    suspend fun login(identifier: String, password: String, register: Boolean): String? {
        val id = identifier.trim()
        if (id.isEmpty() || password.isEmpty()) {
            return "Isi username/email dan password dulu."
        }
        if (password.length < 6) return "Password minimal 6 karakter."

        loginProgress = "Menghubungkan…"
        try {
        if (firebaseConfigured && id.contains("@")) {
            return try {
                val auth = FirebaseAuth.getInstance()
                val result = if (register) {
                    auth.createUserWithEmailAndPassword(id, password).await()
                } else {
                    auth.signInWithEmailAndPassword(id, password).await()
                }
                val firebaseUser = result.user
                val user = AuthUser(
                    name = firebaseUser?.displayName?.takeIf { it.isNotBlank() }
                        ?: id.substringBefore("@"),
                    email = firebaseUser?.email ?: id,
                )
                authUser = user
                saveAuthSession(user)
                loginProgress = "Memuat data akun…"
                reloadAccountData()
                null
            } catch (error: Exception) {
                firebaseAuthErrorMessage(error, register)
            }
        }

        // Local accounts (used until Firebase config is provided).
        val key = id.lowercase()
        val accounts = accountsPrefs()
        val stored = accounts.getString(key, null)
        if (register) {
            if (stored != null) return "Akun sudah ada. Silakan login."
            val displayName = if (id.contains("@")) id.substringBefore("@") else id
            accounts.edit()
                .putString(key, hashPassword(password) + ":" + displayName)
                .apply()
            val user = AuthUser(
                name = displayName,
                email = if (id.contains("@")) id else "",
            )
            authUser = user
            saveAuthSession(user)
            loginProgress = "Memuat data akun…"
            reloadAccountData()
            return null
        }
        if (stored == null) return "Akun belum terdaftar. Daftar dulu ya."
        val parts = stored.split(":", limit = 2)
        if (parts.getOrNull(0) != hashPassword(password)) return "Password salah."
        val user = AuthUser(
            name = parts.getOrNull(1)?.takeIf { it.isNotBlank() }
                ?: id.substringBefore("@").ifBlank { id },
            email = if (id.contains("@")) id else "",
        )
        authUser = user
        saveAuthSession(user)
        loginProgress = "Memuat data akun…"
        reloadAccountData()
        return null
        } finally {
            loginProgress = null
        }
    }

    private fun firebaseAuthErrorMessage(error: Exception, register: Boolean): String {
        val code = (error as? com.google.firebase.auth.FirebaseAuthException)?.errorCode
        return when (code) {
            "ERROR_EMAIL_ALREADY_IN_USE" ->
                "Email ini sudah terdaftar. Pindah ke mode Masuk untuk login."
            "ERROR_WEAK_PASSWORD" ->
                "Kata sandi terlalu lemah. Minimal 6 karakter, campur huruf dan angka."
            "ERROR_INVALID_EMAIL" ->
                "Format email tidak valid."
            "ERROR_USER_NOT_FOUND" ->
                "Akun tidak ditemukan. Daftar dulu ya."
            "ERROR_WRONG_PASSWORD", "ERROR_INVALID_LOGIN_CREDENTIALS",
            "ERROR_INVALID_CREDENTIAL" ->
                "Email atau password salah."
            "ERROR_NETWORK_REQUEST_FAILED" ->
                "Tidak ada koneksi internet."
            "ERROR_TOO_MANY_REQUESTS" ->
                "Terlalu banyak percobaan gagal. Tunggu sebentar lalu coba lagi."
            "ERROR_OPERATION_NOT_ALLOWED" ->
                "Login email belum diaktifkan di server."
            "ERROR_CREDENTIAL_ALREADY_IN_USE", "ERROR_ACCOUNT_EXISTS_WITH_DIFFERENT_CREDENTIAL" ->
                "Email ini sudah terhubung dengan cara login lain (misalnya Google)."
            else -> if (register) {
                "Daftar gagal. Email mungkin sudah terdaftar atau kata sandi lemah."
            } else {
                "Login gagal. Periksa email dan password kamu."
            }
        }
    }

    /** Sends a Firebase password-reset email; returns a user-facing message. */
    suspend fun sendPasswordReset(emailRaw: String): String {
        val email = emailRaw.trim()
        if (!email.contains("@")) {
            return "Isi email kamu dulu di kolom atas untuk reset password."
        }
        if (!firebaseConfigured) {
            return "Reset password belum aktif (Firebase belum terkonfigurasi)."
        }
        return try {
            FirebaseAuth.getInstance().sendPasswordResetEmail(email).await()
            "Email reset kata sandi dikirim ke $email. Cek inbox atau folder spam."
        } catch (error: Exception) {
            firebaseAuthErrorMessage(error, register = false)
        }
    }

    /** Completes Google Sign-In with a Google ID token from Credential Manager. */
    suspend fun loginWithGoogleIdToken(idToken: String): String? {
        if (!firebaseConfigured) {
            return "Login Google belum dikonfigurasi. Tambahkan google-services.json dulu."
        }
        return try {
            val result = FirebaseAuth.getInstance()
                .signInWithCredential(GoogleAuthProvider.getCredential(idToken, null))
                .await()
            val firebaseUser = result.user
            val user = AuthUser(
                name = firebaseUser?.displayName?.takeIf { it.isNotBlank() }
                    ?: firebaseUser?.email?.substringBefore("@")
                    ?: "Pengguna Google",
                email = firebaseUser?.email.orEmpty(),
            )
            authUser = user
            saveAuthSession(user)
            reloadAccountData()
            null
        } catch (error: Exception) {
            "Login Google gagal. Coba lagi ya."
        }
    }

    /** Queue that playback indexes into (a home shelf, search results, ...). */
    private fun activeOnlineQueue(): List<OnlineSong> =
        playbackOnline.ifEmpty { onlineSongs }

    // Random picks must stay stable between recompositions: without this cache
    // the "Selanjutnya" pill re-rolled the song on every frame, spamming the UI
    // and the prefetcher until the phone lagged.
    private var upNextCacheKey: String? = null
    private var upNextCacheValue: OnlineSong? = null
    private var upNextListCacheKey: String? = null
    private var upNextListCacheValue: List<OnlineSong> = emptyList()

    private fun upNextCacheKey(queue: List<OnlineSong>, index: Int): String =
        "${queue.hashCode()}-$index-$repeatMode-$queueSequential-$queueRandom-$queuedNextVideoId"

    /** Song after the current one, for the "Selanjutnya" pill in the player. */
    val upNextSong: OnlineSong?
        get() {
            val queue = activeOnlineQueue()
            val index = onlineIndex
            if (queue.isEmpty() || index < 0) return null
            val key = upNextCacheKey(queue, index)
            if (upNextCacheKey == key) return upNextCacheValue
            val value = run {
                queuedNextVideoId?.let { id ->
                    queue.firstOrNull { it.videoId == id }?.let { return@run it }
                }
                when {
                    repeatMode == Player.REPEAT_MODE_ONE -> queue.getOrNull(index)
                    queueRandom -> queue.filterIndexed { i, _ -> i != index }.randomOrNull()
                    else -> queue.getOrNull(index + 1)
                }
            }
            upNextCacheKey = key
            upNextCacheValue = value
            return value
        }

    /** Up to 50 songs that come after the current one (queue preview). */
    val upNextSongs: List<OnlineSong>
        get() {
            val queue = activeOnlineQueue()
            val index = onlineIndex
            if (queue.isEmpty() || index < 0) return emptyList()
            val key = upNextCacheKey(queue, index)
            if (upNextListCacheKey == key) return upNextListCacheValue
            val value = when {
                repeatMode == Player.REPEAT_MODE_ONE -> listOf(queue[index])
                queueRandom -> queue.filterIndexed { i, _ -> i != index }.shuffled().take(50)
                else -> queue.drop(index + 1).take(50)
            }
            upNextListCacheKey = key
            upNextListCacheValue = value
            return value
        }

    // ----- Radio -----
    var stations by mutableStateOf<List<RadioStation>>(emptyList())
        private set
    var stationsQuery by mutableStateOf("")
        private set
    var isLoadingStations by mutableStateOf(false)
        private set
    var radioError by mutableStateOf<String?>(null)
        private set

    // ----- Player -----
    var nowPlaying by mutableStateOf<NowPlayingInfo?>(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var positionMs by mutableStateOf(0L)
        private set
    var durationMs by mutableStateOf(0L)
        private set
    var shuffleEnabled by mutableStateOf(false)
        private set
    var repeatMode by mutableStateOf(Player.REPEAT_MODE_OFF)
        private set

    // ----- Recently played (Home "Putar Lagu Kembali" shelf) -----
    var recentlyPlayed by mutableStateOf<List<OnlineSong>>(emptyList())
        private set

    // ----- Mixing (automatic 18s crossfade into an algorithmic next song) -----
    var mixingActive by mutableStateOf(false)
        private set

    private var mixPlayer: ExoPlayer? = null
    private var mixJob: Job? = null
    private var mixForMediaId: String? = null
    private var mixExpectedNextId: String? = null
    private var mixSwapping = false
    private var lastSeenMediaId: String? = null
    private var refreshedMediaId: String? = null
    /**
     * True from the moment a song is tapped until its stream is installed in
     * the player. Player events during that window must not overwrite the
     * just-tapped [nowPlaying] with the previous song still loaded in ExoPlayer.
     */
    private var awaitingOnlineSwitch = false
    private val mixHistory = ArrayDeque<String>()

    private var controller: MediaController? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var pendingAction: ((MediaController) -> Unit)? = null
    private var stationsJob: Job? = null
    private var searchJob: Job? = null

    // ----- Lyrics -----
    var lyrics by mutableStateOf<Lyrics?>(null)
        private set
    var lyricsLoading by mutableStateOf(false)
        private set
    var lyricsError by mutableStateOf<String?>(null)
        private set

    private var lyricsJob: Job? = null
    private var lyricsMediaId: String? = null
    private var lyricsFetchedWithDurationMs: Long = 0L

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            syncPlayerState()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED && isOnlineActive() &&
                settings.autoAdvance &&
                !mixSwapping && mixJob?.isActive != true
            ) {
                val nextIndex = nextQueueIndex(activeOnlineQueue())
                if (nextIndex >= 0) playOnline(nextIndex)
            }
        }

        /**
         * A cached signed URL can expire or be rejected (HTTP 403). Evict it and
         * resolve once more, resuming at the same position, instead of dying.
         */
        override fun onPlayerError(error: PlaybackException) {
            val info = nowPlaying ?: return
            if (!info.id.startsWith("yt:")) return
            val retryable = error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ||
                error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED ||
                error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
            if (!retryable) return
            if (refreshedMediaId == info.id) return
            refreshedMediaId = info.id
            val song = onlineSongFor(info) ?: return
            val position = controller?.currentPosition ?: 0L
            clearResolved(song.videoId)
            viewModelScope.launch {
                val resolved = resolveWithCache(song.videoId) ?: return@launch
                withController { player ->
                    player.setMediaItem(song.toMediaItem(resolved.url), position)
                    awaitingOnlineSwitch = false
                    player.prepare()
                    player.play()
                }
            }
        }
    }

    init {
        profile = settingsStore.loadProfile(accountKey())
        recentlyPlayed = readRecent()
        runCatching {
            val filter = IntentFilter(android.app.DownloadManager.ACTION_DOWNLOAD_COMPLETE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.registerReceiver(
                    downloadReceiver, filter, Context.RECEIVER_NOT_EXPORTED,
                )
            } else {
                @Suppress("DEPRECATION")
                appContext.registerReceiver(downloadReceiver, filter)
            }
        }
        // Admin-dashboard telemetry: a play event per new song, and a
        // "listening" heartbeat every minute while music is playing.
        viewModelScope.launch {
            var lastPlayedId: String? = null
            snapshotFlow { nowPlaying }.collect { info ->
                val id = info?.id ?: return@collect
                if (id != lastPlayedId) {
                    lastPlayedId = id
                    trackEvent("play", info.title, info.artist)
                }
            }
        }
        viewModelScope.launch {
            while (true) {
                delay(60_000)
                val info = nowPlaying
                if (isPlaying && info != null) {
                    trackEvent("listening", info.title, info.artist)
                }
            }
        }
        importedPlaylists = readImportedPlaylists()
        lastImport = importedPlaylists.firstOrNull()
        if (runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull() != null &&
            firebaseConfigured
        ) {
            cloudSyncActive = true
            trackAppOpenOnce()
            pullAndMergeCloudData()
        }
        // First run on the Akun tab: prefill the profile from the signed-in user.
        if (profile.accountName.isBlank() && profile.displayName.isBlank()) {
            val user = authUser
            if (user != null) {
                profile = profile.copy(
                    accountName = user.name,
                    displayName = user.name,
                    username = user.name.lowercase().replace(Regex("[^a-z0-9_]"), "_"),
                )
                settingsStore.saveProfile(profile, accountKey())
            }
        }
        connectController()
    }

    // ---------------------------------------------------------------- library

    fun loadSongs() {
        if (isLoadingSongs) return
        viewModelScope.launch {
            isLoadingSongs = true
            songs = runCatching { mediaRepository.loadSongs() }.getOrDefault(emptyList())
            isLoadingSongs = false
        }
    }

    fun onSongsQueryChange(value: String) {
        songsQuery = value
    }

    // ------------------------------------------------------------ YouTube Music

    fun onOnlineQueryChange(value: String) {
        onlineQuery = value
        if (value.isBlank()) {
            featuredArtist = null
            onlineArtists = emptyList()
            onlinePlaylists = emptyList()
        }
    }

    fun searchOnline() {
        val query = onlineQuery.trim()
        if (query.isEmpty()) return
        addSearchHistory(query)

        onlineJob?.cancel()
        onlineJob = viewModelScope.launch {
            isLoadingOnline = true
            onlineError = null
            featuredArtist = null
            onlineSongs = emptyList()
            onlineArtists = emptyList()
            onlinePlaylists = emptyList()
            runCatching { youTubeRepository.searchAll(query) }
                .onSuccess { results: MusicSearchResults ->
                    onlineSongs = results.songs
                    onlineArtists = results.artists
                    onlinePlaylists = results.playlists
                    featuredArtist = results.artists.firstOrNull()
                    prefetchSongs(results.songs, 0, PREFETCH_WARM_SONGS)
                }
                .onFailure { onlineError = it.message ?: "Pencarian gagal" }
            isLoadingOnline = false
        }
    }

    fun openArtist(artist: ArtistSummary) {
        activeArtist = artist
        artistProfile = null
        artistProfileJob?.cancel()
        artistProfileJob = viewModelScope.launch {
            artistProfileLoading = true
            artistProfile = runCatching { youTubeRepository.artistProfile(artist.id) }.getOrNull()
            artistProfileLoading = false
            // Warm the first tracks so tapping one starts instantly.
            artistProfile?.songs?.let { songs -> prefetchSongs(songs, 0, PREFETCH_WARM_SONGS) }
        }
    }

    fun closeArtist() {
        artistProfileJob?.cancel()
        activeArtist = null
        artistProfile = null
        artistProfileLoading = false
    }

    fun playArtistSong(index: Int) {
        val songs = artistProfile?.songs ?: return
        if (index !in songs.indices) return
        // Artist profiles are ordered queues: no random pick, no mixing.
        playOnlineListSequential(songs, index)
    }

    // ------------------------------------------------------------ home shelves

    fun loadHomeCategories() {
        if (homeCategoriesLoaded || homeJob?.isActive == true) return

        val cached = readHomeCache()
        if (cached.isNotEmpty()) {
            homeCategories = cached
            homeCategoriesLoaded = true
            return
        }

        homeJob = viewModelScope.launch {
            homeCategoriesLoading = true
            val result = linkedMapOf<String, List<OnlineSong>>()
            homeCategoriesForRegion(settings.region).forEach { category ->
                val songs = runCatching {
                    youTubeRepository.search(category.query, limit = 10)
                }.getOrDefault(emptyList()).take(10)
                if (songs.isNotEmpty()) {
                    result[category.name] = songs
                    // Show shelves progressively while the rest load.
                    homeCategories = result.toMap()
                }
            }
            if (result.isNotEmpty()) {
                homeCategories = result
                writeHomeCache(result)
            }
            homeCategoriesLoading = false
            homeCategoriesLoaded = true
        }
    }

    private fun homePrefs() =
        appContext.getSharedPreferences("mmusic_home", Context.MODE_PRIVATE)

    private fun readHomeCache(): Map<String, List<OnlineSong>> {
        val raw = homePrefs().getString("categories_v2_${settings.region}", null)
            ?: homePrefs().getString("categories_v2", null)
            ?: return emptyMap()
        return runCatching {
            val root = JSONObject(raw)
            val result = linkedMapOf<String, List<OnlineSong>>()
            homeCategoriesForRegion(settings.region).forEach { category ->
                val array = root.optJSONArray(category.name) ?: return@forEach
                val songs = buildList {
                    for (i in 0 until array.length()) {
                        val item = array.optJSONObject(i) ?: continue
                        val videoId = item.optString("videoId")
                        if (videoId.isBlank()) continue
                        add(
                            OnlineSong(
                                videoId = videoId,
                                title = item.optString("title"),
                                artist = item.optString("artist"),
                                durationSeconds = item.optInt("duration", -1)
                                    .takeIf { it > 0 },
                                thumbnailUrl = item.optString("thumbnail").takeIf { it.isNotBlank() },
                                album = item.optString("album").takeIf { it.isNotBlank() },
                            ),
                        )
                    }
                }
                if (songs.isNotEmpty()) result[category.name] = songs
            }
            result
        }.getOrDefault(emptyMap())
    }

    private fun writeHomeCache(categories: Map<String, List<OnlineSong>>) {
        runCatching {
            val root = JSONObject()
            categories.forEach { (name, songs) ->
                val array = JSONArray()
                songs.forEach { song ->
                    array.put(
                        JSONObject().apply {
                            put("videoId", song.videoId)
                            put("title", song.title)
                            put("artist", song.artist)
                            put("duration", song.durationSeconds ?: -1)
                            put("thumbnail", song.thumbnailUrl ?: "")
                            put("album", song.album ?: "")
                        },
                    )
                }
                root.put(name, array)
            }
            homePrefs().edit().putString("categories_v2_${settings.region}", root.toString()).apply()
        }
    }

    private fun readRecent(): List<OnlineSong> {
        val raw = homePrefs().getString("recent_v1_${accountKey()}", null)
            ?: homePrefs().getString("recent_v1", null)
            ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val videoId = item.optString("videoId")
                    if (videoId.isBlank()) continue
                    add(
                        OnlineSong(
                            videoId = videoId,
                            title = item.optString("title"),
                            artist = item.optString("artist"),
                            durationSeconds = item.optInt("duration", -1)
                                .takeIf { it > 0 },
                            thumbnailUrl = item.optString("thumbnail").takeIf { it.isNotBlank() },
                            album = item.optString("album").takeIf { it.isNotBlank() },
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun recordRecent(song: OnlineSong) {
        if (!settings.recordHistory) return
        val next = (listOf(song) + recentlyPlayed.filterNot { it.videoId == song.videoId })
            .take(10)
        recentlyPlayed = next
        runCatching {
            val array = JSONArray()
            next.forEach { item ->
                array.put(
                    JSONObject().apply {
                        put("videoId", item.videoId)
                        put("title", item.title)
                        put("artist", item.artist)
                        put("duration", item.durationSeconds ?: -1)
                        put("thumbnail", item.thumbnailUrl ?: "")
                        put("album", item.album ?: "")
                    },
                )
            }
            homePrefs().edit().putString("recent_v1_${accountKey()}", array.toString()).apply()
        }
        scheduleCloudUpload()
    }

    /** Clears Coil's in-memory and on-disk artwork cache. */
    fun clearImageCache() {
        viewModelScope.launch {
            runCatching {
                val loader = coil3.SingletonImageLoader.get(appContext)
                loader.memoryCache?.clear()
                loader.diskCache?.clear()
            }
        }
    }

    fun playRecent(index: Int) {
        if (index !in recentlyPlayed.indices) return
        playOnlineList(recentlyPlayed, index)
    }

    // ---------------------------------------------------------------- playlists

    fun loadPlaylistShelves() {
        if (playlistCategoriesLoaded || playlistCategoriesJob?.isActive == true) return
        playlistCategoriesJob = viewModelScope.launch {
            playlistCategoriesLoading = true
            val result = linkedMapOf<String, List<PlaylistSummary>>()
            PLAYLIST_CATEGORIES.forEach { category ->
                val playlists = runCatching {
                    youTubeRepository.searchPlaylists(category.query, limit = 8)
                }.getOrDefault(emptyList())
                if (playlists.isNotEmpty()) {
                    result[category.name] = playlists
                    playlistCategories = result.toMap()
                }
            }
            playlistCategoriesLoading = false
            playlistCategoriesLoaded = true
        }
    }

    fun onPlaylistQueryChange(value: String) {
        playlistQuery = value
        playlistSearchJob?.cancel()
        if (value.isBlank()) {
            playlistResults = emptyList()
            publicPlaylistResults = emptyList()
            playlistError = null
            playlistSearchLoading = false
            return
        }
        playlistSearchJob = viewModelScope.launch {
            delay(550)
            searchPublicPlaylists(value.trim())
            runPlaylistSearch(value.trim())
        }
    }

    fun searchPlaylists() {
        val query = playlistQuery.trim()
        if (query.isEmpty()) return
        playlistSearchJob?.cancel()
        playlistSearchJob = viewModelScope.launch {
            searchPublicPlaylists(query)
            runPlaylistSearch(query)
        }
    }

    private suspend fun runPlaylistSearch(query: String) {
        playlistSearchLoading = true
        playlistError = null
        runCatching { youTubeRepository.searchPlaylists(query) }
            .onSuccess { playlistResults = it }
            .onFailure { playlistError = it.message ?: "Pencarian playlist gagal" }
        playlistSearchLoading = false
    }

    /**
     * Shows an already-loaded song list as an opened playlist (used for
     * imported playlists so they open on the Playlist page with its header).
     */
    fun openSongListAsPlaylist(
        id: String,
        title: String,
        author: String,
        thumbnailUrl: String?,
        songs: List<OnlineSong>,
    ) {
        playlistDetailJob?.cancel()
        openedPlaylist = PlaylistSummary(id, title, author, thumbnailUrl)
        openedPlaylistSongs = songs
        openedPlaylistLoading = false
    }

    fun openPlaylist(playlist: PlaylistSummary) {
        openedPlaylist = playlist
        openedPlaylistSongs = emptyList()
        playlistDetailJob?.cancel()
        playlistDetailJob = viewModelScope.launch {
            openedPlaylistLoading = true
            runCatching { youTubeRepository.playlistSongs(playlist.id) }
                .onSuccess { songs ->
                    openedPlaylistSongs = songs
                    prefetchSongs(songs, 0, PREFETCH_WARM_SONGS)
                }
                .onFailure { openedPlaylistSongs = emptyList() }
            openedPlaylistLoading = false
        }
    }

    /** Opens an album / single / EP as a playlist-style page with its songs. */
    fun openAlbum(album: AlbumSummary) {
        openedPublicPlaylist = null
        openedPlaylist = PlaylistSummary(
            id = album.id,
            title = album.title,
            author = album.artist,
            thumbnailUrl = album.thumbnailUrl,
        )
        openedPlaylistSongs = emptyList()
        playlistDetailJob?.cancel()
        playlistDetailJob = viewModelScope.launch {
            openedPlaylistLoading = true
            runCatching { youTubeRepository.albumSongs(album.id) }
                .onSuccess { songs ->
                    openedPlaylistSongs = songs
                    prefetchSongs(songs, 0, PREFETCH_WARM_SONGS)
                }
                .onFailure { openedPlaylistSongs = emptyList() }
            openedPlaylistLoading = false
        }
    }

    fun closePlaylist() {
        playlistDetailJob?.cancel()
        openedPublicPlaylist = null
        openedPlaylist = null
        openedPlaylistSongs = emptyList()
        openedPlaylistLoading = false
    }

    fun playPlaylistSong(index: Int) {
        if (index !in openedPlaylistSongs.indices) return
        playOnlineList(openedPlaylistSongs, index)
        queueSequential = true
        queueRandom = false
    }

    fun playAllPlaylistSongs() {
        if (openedPlaylistSongs.isEmpty()) return
        playOnlineList(openedPlaylistSongs, 0)
        queueSequential = true
        queueRandom = false
    }

    // ------------------------------------------------------------------- radio

    fun loadRadioShelves() {
        if (radioCategoriesLoaded || radioCategoriesJob?.isActive == true) return
        radioCategoriesJob = viewModelScope.launch {
            radioCategoriesLoading = true
            val result = linkedMapOf<String, List<RadioStation>>()
            RADIO_CATEGORIES.forEach { category ->
                val stations = runCatching {
                    radioRepository.stationsByTag(category.tag, limit = 12)
                }.getOrDefault(emptyList())
                if (stations.isNotEmpty()) {
                    result[category.name] = stations
                    radioCategories = result.toMap()
                }
            }
            radioCategoriesLoading = false
            radioCategoriesLoaded = true
        }
    }

    // ------------------------------------------------------------------ genres

    fun openGenre(genre: Genre) {
        activeGenre = genre
        genreSongs = emptyList()
        genreError = null
        genreJob?.cancel()
        genreJob = viewModelScope.launch {
            genreLoading = true
            runCatching { youTubeRepository.search(genre.query, limit = 40) }
                .onSuccess { genreSongs = it }
                .onFailure { genreError = it.message ?: "Gagal memuat genre" }
            genreLoading = false
        }
    }

    fun closeGenre() {
        genreJob?.cancel()
        activeGenre = null
        genreSongs = emptyList()
        genreError = null
        genreLoading = false
    }

    fun playGenreSong(index: Int) {
        if (index !in genreSongs.indices) return
        playOnlineList(genreSongs, index)
    }

    fun playOnlineSong(index: Int) {
        if (index !in onlineSongs.indices) return
        playbackOnline = onlineSongs
        queueRandom = true
        queueSequential = false
        queuedNextVideoId = null
        playOnline(index)
    }

    fun playOnlineList(list: List<OnlineSong>, index: Int) {
        if (index !in list.indices) return
        playbackOnline = list
        queueSequential = false
        queueRandom = false
        queuedNextVideoId = null
        playOnline(index)
    }

    /** Plays a song opened from a shared web/app link (/laguid/{slug}/play/{videoId}). */
    fun openSongLink(videoId: String, slugTitle: String) {
        viewModelScope.launch {
            val found = runCatching { youTubeRepository.search(slugTitle, 10) }
                .getOrNull()?.firstOrNull { it.videoId == videoId }
            val song = found ?: OnlineSong(
                videoId = videoId,
                title = slugTitle.replaceFirstChar { it.uppercase() }.ifBlank { "Lagu" },
                artist = "",
                durationSeconds = null,
                thumbnailUrl = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
            )
            playOnlineList(listOf(song), 0)
        }
    }

    // ------------------------------------------------------------- cloud sync
    // Per-account data (recently played, imported playlists, downloads,
    // profile) syncs to Firestore `users/{uid}/mmusic/account` when signed
    // in with Firebase (email/Google). Local username-only accounts have no
    // cloud identity, so their data stays on this device.
    private var cloudUploadJob: Job? = null

    private fun cloudDocRef(): com.google.firebase.firestore.DocumentReference? {
        val uid = runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull()
            ?: return null
        return runCatching {
            com.google.firebase.firestore.FirebaseFirestore.getInstance()
                .collection("users").document(uid)
                .collection("mmusic").document("account")
        }.getOrNull()
    }

    // ----- Admin dashboard telemetry (appStatsEvents collection) -----
    private var appOpenTracked = false

    private fun trackAppOpenOnce() {
        if (appOpenTracked) return
        appOpenTracked = true
        trackEvent("app_open")
    }

    private fun trackEvent(type: String, title: String = "", artist: String = "") {
        if (!firebaseConfigured) return
        val uid = runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull() ?: return
        viewModelScope.launch {
            runCatching {
                com.google.firebase.firestore.FirebaseFirestore.getInstance()
                    .collection("appStatsEvents")
                    .add(
                        mapOf<String, Any>(
                            "type" to type,
                            "uid" to uid,
                            "ts" to System.currentTimeMillis(),
                            "v" to BuildConfig.VERSION_NAME,
                            "title" to title.take(120),
                            "artist" to artist.take(120),
                        ),
                    )
                    .await()
            }
        }
    }

    private fun scheduleCloudUpload() {
        if (!cloudSyncActive) return
        cloudUploadJob?.cancel()
        cloudUploadJob = viewModelScope.launch {
            delay(800)
            uploadCloudData()
        }
    }

    private suspend fun uploadCloudData() {
        val ref = cloudDocRef() ?: return
        val data = mapOf<String, Any>(
            "recentJson" to recentToJson(recentlyPlayed),
            "importedJson" to importedToJson(importedPlaylists),
            "downloadsJson" to downloadsToJson(downloads),
            "userPlaylistsJson" to userPlaylistsToJson(userPlaylists),
            "profileJson" to profileToJson(profile),
            "updatedAt" to System.currentTimeMillis(),
        )
        runCatching { ref.set(data).await() }
    }

    private fun pullAndMergeCloudData() {
        if (!cloudSyncActive) return
        viewModelScope.launch {
            val ref = cloudDocRef() ?: return@launch
            val snap = runCatching { ref.get().await() }.getOrNull() ?: return@launch
            if (!snap.exists()) {
                uploadCloudData()
                syncPublicPlaylists()
                return@launch
            }
            val remoteRecent = parseRecentJson(snap.getString("recentJson"))
            if (remoteRecent.isNotEmpty()) {
                val merged = (remoteRecent +
                    recentlyPlayed.filterNot { r -> remoteRecent.any { it.videoId == r.videoId } })
                    .take(50)
                recentlyPlayed = merged
                homePrefs().edit()
                    .putString("recent_v1_${accountKey()}", recentToJson(merged))
                    .apply()
            }
            val remoteImported = parseImportedJson(snap.getString("importedJson"))
            if (remoteImported.isNotEmpty()) {
                val merged = mergeImportedPlaylists(remoteImported, importedPlaylists)
                importedPlaylists = merged
                writeImportedPlaylists(merged)
            }
            val remoteUserPlaylists = parseUserPlaylistsJson(snap.getString("userPlaylistsJson"))
            if (remoteUserPlaylists.isNotEmpty()) {
                val localById = userPlaylists.associateBy { it.id }
                val merged = remoteUserPlaylists.map { remote ->
                    val local = localById[remote.id]
                    if (local == null) {
                        remote
                    } else {
                        val extra = local.songs.filterNot { s ->
                            remote.songs.any { it.videoId == s.videoId }
                        }
                        remote.copy(songs = remote.songs + extra)
                    }
                }
                val remoteIds = remoteUserPlaylists.map { it.id }.toSet()
                userPlaylists = merged + userPlaylists.filterNot { it.id in remoteIds }
                writeUserPlaylists()
            }
            val remoteDownloads = parseDownloadsJson(snap.getString("downloadsJson"))
            if (remoteDownloads.isNotEmpty()) {
                val merged = remoteDownloads +
                    downloads.filterNot { local ->
                        remoteDownloads.any {
                            it.videoId == local.videoId && it.folder == local.folder
                        }
                    }
                downloads = merged
                writeDownloads()
            }
            snap.getString("profileJson")?.let { raw ->
                val parsed = parseProfileJson(raw)
                if (parsed.accountName.isNotBlank() || parsed.displayName.isNotBlank() ||
                    parsed.username.isNotBlank() || parsed.photoUri.isNotBlank() ||
                    parsed.bannerUri.isNotBlank() || parsed.recoveryPhone.isNotBlank()
                ) {
                    profile = parsed
                    settingsStore.saveProfile(parsed, accountKey())
                }
            }
            // Photo and banner are independent network + file reads: pull
            // them together instead of waiting for each other.
            coroutineScope {
                val photo = async { syncProfilePhotoFromCloud() }
                val banner = async { syncProfileBannerFromCloud() }
                photo.await()
                banner.await()
            }
            uploadCloudData()
            syncPublicPlaylists()
        }
    }

    private fun mergeImportedPlaylists(
        remote: List<ImportedPlaylist>,
        local: List<ImportedPlaylist>,
    ): List<ImportedPlaylist> {
        fun key(p: ImportedPlaylist) = p.title.trim().lowercase() + "|" + p.source.trim().lowercase()
        val localByKey = local.associateBy { key(it) }
        val merged = remote.map { remotePlaylist ->
            val localPlaylist = localByKey[key(remotePlaylist)]
            if (localPlaylist == null) {
                remotePlaylist
            } else {
                val extra = localPlaylist.songs.filterNot { s ->
                    remotePlaylist.songs.any { it.videoId == s.videoId }
                }
                remotePlaylist.copy(songs = remotePlaylist.songs + extra)
            }
        }
        val remoteKeys = remote.map { key(it) }.toSet()
        return merged + local.filterNot { key(it) in remoteKeys }
    }

    private fun recentToJson(list: List<OnlineSong>): String {
        val array = JSONArray()
        list.forEach { item ->
            array.put(
                JSONObject().apply {
                    put("videoId", item.videoId)
                    put("title", item.title)
                    put("artist", item.artist)
                    put("duration", item.durationSeconds ?: -1)
                    put("thumbnail", item.thumbnailUrl ?: "")
                    put("album", item.album ?: "")
                }
            )
        }
        return array.toString()
    }

    private fun parseRecentJson(raw: String?): List<OnlineSong> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val videoId = item.optString("videoId")
                    if (videoId.isBlank()) continue
                    add(
                        OnlineSong(
                            videoId = videoId,
                            title = item.optString("title"),
                            artist = item.optString("artist"),
                            durationSeconds = item.optInt("duration", -1).takeIf { it > 0 },
                            thumbnailUrl = item.optString("thumbnail").takeIf { it.isNotBlank() },
                            album = item.optString("album").takeIf { it.isNotBlank() },
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun importedToJson(list: List<ImportedPlaylist>): String {
        val array = JSONArray()
        list.forEach { imported ->
            val songArray = JSONArray()
            imported.songs.forEach { song ->
                songArray.put(
                    JSONObject().apply {
                        put("videoId", song.videoId)
                        put("title", song.title)
                        put("artist", song.artist)
                        put("duration", song.durationSeconds ?: -1)
                        put("thumbnail", song.thumbnailUrl ?: "")
                        put("album", song.album ?: "")
                    }
                )
            }
            array.put(
                JSONObject().apply {
                    put("title", imported.title)
                    put("source", imported.source)
                    put("songs", songArray)
                }
            )
        }
        return array.toString()
    }

    private fun parseImportedJson(raw: String?): List<ImportedPlaylist> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val songArray = item.optJSONArray("songs") ?: JSONArray()
                    val songs = parseRecentJson(songArray.toString())
                    if (songs.isNotEmpty()) {
                        add(
                            ImportedPlaylist(
                                title = item.optString("title").ifBlank { "Playlist impor" },
                                source = item.optString("source").ifBlank { "Impor" },
                                songs = songs,
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun downloadsToJson(list: List<DownloadEntry>): String {
        val array = JSONArray()
        list.forEach { e ->
            array.put(
                JSONObject().apply {
                    put("videoId", e.videoId)
                    put("title", e.title)
                    put("artist", e.artist)
                    put("fileName", e.fileName)
                    put("folder", e.folder)
                    put("downloadId", e.downloadId)
                    put("completed", e.completed)
                    put("failed", e.failed)
                    put("thumbnail", e.thumbnailUrl)
                }
            )
        }
        return array.toString()
    }

    private fun parseDownloadsJson(raw: String?): List<DownloadEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val o = array.optJSONObject(i) ?: continue
                    add(
                        DownloadEntry(
                            videoId = o.optString("videoId"),
                            title = o.optString("title"),
                            artist = o.optString("artist"),
                            fileName = o.optString("fileName"),
                            folder = o.optString("folder"),
                            downloadId = o.optLong("downloadId", -1L),
                            completed = o.optBoolean("completed", false),
                            failed = o.optBoolean("failed", false),
                            thumbnailUrl = o.optString("thumbnail"),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun profileToJson(p: UserProfile): String = JSONObject().apply {
        put("accountName", p.accountName)
        put("displayName", p.displayName)
        put("username", p.username)
        put("photoUri", p.photoUri)
        put("bannerUri", p.bannerUri)
        put("recoveryPhone", p.recoveryPhone)
        put("bannerScale", p.bannerScale.toDouble())
        put("bannerOffsetX", p.bannerOffsetX.toDouble())
        put("bannerOffsetY", p.bannerOffsetY.toDouble())
    }.toString()

    private fun parseProfileJson(raw: String): UserProfile = runCatching {
        val o = JSONObject(raw)
        UserProfile(
            accountName = o.optString("accountName"),
            displayName = o.optString("displayName"),
            username = o.optString("username"),
            photoUri = o.optString("photoUri"),
            bannerUri = o.optString("bannerUri"),
            recoveryPhone = o.optString("recoveryPhone"),
            bannerScale = o.optDouble("bannerScale", 1.0).toFloat(),
            bannerOffsetX = o.optDouble("bannerOffsetX", 0.5).toFloat(),
            bannerOffsetY = o.optDouble("bannerOffsetY", 0.5).toFloat(),
        )
    }.getOrDefault(UserProfile())

    // ------------------------------------------------- queue behaviour flags
    // Library/Playlist queues play sequentially (no mixing); Search queues
    // pick the next song at random. Everything else is sequential + mixing.
    private var queueSequential = false
    private var queueRandom = false

    /** Song explicitly queued with "Putar Selanjutnya", consumed by the next skip. */
    private var queuedNextVideoId: String? = null

    /**
     * Index to advance to for the current queue, shared by the skip button,
     * auto-advance and the "Putar Selanjutnya" action so they never disagree.
     * A queued song wins, repeat-one replays the current song, Search queues
     * draw at random (never the current one), and playlists keep their order.
     */
    private fun nextQueueIndex(queue: List<OnlineSong>): Int {
        if (queue.isEmpty()) return -1
        val current = onlineIndex

        val queuedId = queuedNextVideoId
        if (queuedId != null) {
            val queued = (current + 1 until queue.size)
                .firstOrNull { queue[it].videoId == queuedId }
                ?: queue.indexOfFirst { it.videoId == queuedId }
            if (queued >= 0) {
                queuedNextVideoId = null
                return queued
            }
        }

        if (repeatMode == Player.REPEAT_MODE_ONE && current in queue.indices) return current

        if (queueRandom) {
            if (queue.size == 1) return 0
            var r = current
            while (r == current || r !in queue.indices) r = Random.nextInt(queue.size)
            return r
        }

        if (queueSequential) {
            return when {
                current + 1 < queue.size -> current + 1
                repeatMode == Player.REPEAT_MODE_ALL -> 0
                else -> current + 1
            }
        }

        // Home / other shelves keep their old sequential behaviour; Mixing
        // provides the "random" feel there.
        return current + 1
    }

    fun playOnlineListSequential(list: List<OnlineSong>, index: Int) {
        if (index !in list.indices) return
        playbackOnline = list
        queueSequential = true
        queueRandom = false
        queuedNextVideoId = null
        playOnline(index)
    }

    /**
     * Plays a song tapped in the "Selanjutnya" queue sheet without turning the
     * current queue into a sequential playlist (Search queues stay random).
     */
    fun playQueueSong(song: OnlineSong) {
        val queue = activeOnlineQueue()
        val index = queue.indexOfFirst { it.videoId == song.videoId }
        if (index < 0) return
        queuedNextVideoId = null
        playOnline(index)
    }

    // ------------------------------------------------------- user playlists
    var userPlaylists by mutableStateOf<List<UserPlaylist>>(readUserPlaylists())
        private set

    private fun userPlaylistsPrefs() =
        appContext.getSharedPreferences("mmusic_userplaylists", Context.MODE_PRIVATE)

    private fun userPlaylistsToJson(list: List<UserPlaylist>): String {
        val array = JSONArray()
        list.forEach { p ->
            val songArray = JSONArray()
            p.songs.forEach { song ->
                songArray.put(
                    JSONObject().apply {
                        put("videoId", song.videoId)
                        put("title", song.title)
                        put("artist", song.artist)
                        put("duration", song.durationSeconds ?: -1)
                        put("thumbnail", song.thumbnailUrl ?: "")
                        put("album", song.album ?: "")
                    }
                )
            }
            val collabArray = JSONArray()
            p.collaborators.forEach { collabArray.put(it) }
            array.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("isPublic", p.isPublic)
                    put("songs", songArray)
                    put("collaborators", collabArray)
                }
            )
        }
        return array.toString()
    }

    private fun parseUserPlaylistsJson(raw: String?): List<UserPlaylist> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val songArray = item.optJSONArray("songs") ?: JSONArray()
                    val collabArray = item.optJSONArray("collaborators") ?: JSONArray()
                    val collaborators = buildList {
                        for (j in 0 until collabArray.length()) {
                            collabArray.optString(j).takeIf { it.isNotBlank() }?.let { add(it) }
                        }
                    }
                    add(
                        UserPlaylist(
                            id = item.optString("id").ifBlank { i.toString() },
                            name = item.optString("name").ifBlank { "Playlist tanpa nama" },
                            isPublic = item.optBoolean("isPublic", false),
                            songs = parseRecentJson(songArray.toString()),
                            collaborators = collaborators,
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun readUserPlaylists(): List<UserPlaylist> {
        val raw = userPlaylistsPrefs().getString("v1_${accountKey()}", null)
            ?: return emptyList()
        return parseUserPlaylistsJson(raw)
    }

    private fun writeUserPlaylists() {
        runCatching {
            userPlaylistsPrefs().edit()
                .putString("v1_${accountKey()}", userPlaylistsToJson(userPlaylists))
                .apply()
        }
        scheduleCloudUpload()
        syncPublicPlaylists()
    }

    fun createUserPlaylist(name: String): UserPlaylist? {
        val clean = name.trim()
        if (clean.isBlank()) return null
        val created = UserPlaylist(
            id = "u" + System.currentTimeMillis().toString(),
            name = clean,
            isPublic = false,
            songs = emptyList(),
        )
        userPlaylists = listOf(created) + userPlaylists
        writeUserPlaylists()
        return created
    }

    fun setUserPlaylistPublic(id: String, public: Boolean) {
        if (public && !cloudSyncActive) {
            showMenuMessage("Masuk dengan email/Google dulu untuk mempublikasikan playlist.")
            return
        }
        userPlaylists = userPlaylists.map {
            if (it.id == id) it.copy(isPublic = public) else it
        }
        writeUserPlaylists()
        showMenuMessage(if (public) "Playlist dijadikan publik." else "Playlist dijadikan privat.")
    }

    /**
     * Invites a user (by @username) to add songs to this public playlist.
     * The invite is stored on the playlist and synced to its public doc.
     */
    fun inviteCollaborator(playlistId: String, usernameRaw: String) {
        val playlist = userPlaylists.firstOrNull { it.id == playlistId } ?: return
        val username = usernameRaw.trim().removePrefix("@").lowercase()
        if (username.isBlank()) {
            showMenuMessage("Isi username dulu.")
            return
        }
        if (!cloudSyncActive) {
            showMenuMessage("Masuk dengan email/Google dulu untuk mengundang kolaborator.")
            return
        }
        viewModelScope.launch {
            val db = runCatching {
                com.google.firebase.firestore.FirebaseFirestore.getInstance()
            }.getOrNull() ?: return@launch
            val myUid = runCatching { FirebaseAuth.getInstance().currentUser?.uid }
                .getOrNull().orEmpty()
            val found = runCatching {
                db.collection("userDirectory")
                    .whereEqualTo("usernameLower", username)
                    .limit(1)
                    .get().await()
                    .documents.firstOrNull()
            }.getOrNull()
            val targetUid = found?.id?.takeIf { it.isNotBlank() }
            if (targetUid == null) {
                showMenuMessage("Username @$username tidak ditemukan.")
                return@launch
            }
            if (targetUid == myUid) {
                showMenuMessage("Itu kamu sendiri.")
                return@launch
            }
            val current = userPlaylists.firstOrNull { it.id == playlistId } ?: playlist
            if (targetUid in current.collaborators) {
                showMenuMessage("@$username sudah jadi kolaborator.")
                return@launch
            }
            userPlaylists = userPlaylists.map {
                if (it.id == playlistId) {
                    it.copy(
                        isPublic = true,
                        collaborators = (it.collaborators + targetUid).distinct(),
                    )
                } else it
            }
            writeUserPlaylists()
            showMenuMessage("@$username ditambahkan sebagai kolaborator.")
        }
    }

    fun removeCollaborator(playlistId: String, uid: String) {
        userPlaylists = userPlaylists.map {
            if (it.id == playlistId) it.copy(collaborators = it.collaborators - uid) else it
        }
        writeUserPlaylists()
        showMenuMessage("Kolaborator dihapus.")
    }

    /** Whether the signed-in Firebase user may edit [public] as a collaborator. */
    fun isCollaborator(public: PublicPlaylist): Boolean {
        val uid = runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull()
            ?: return false
        return uid == public.ownerUid || uid in public.collaborators
    }

    /**
     * Adds [song] to a shared public playlist. Owners edit their own copy;
     * collaborators update the published document directly.
     */
    fun addSongToPublicPlaylist(public: PublicPlaylist, song: OnlineSong) {
        val uid = runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull()
        if (uid == null) {
            showMenuMessage("Masuk dengan email/Google dulu.")
            return
        }
        if (uid == public.ownerUid) {
            val mine = userPlaylists.firstOrNull { it.id == public.playlistId }
            if (mine != null) {
                addSongToUserPlaylist(mine, song)
                return
            }
        }
        if (uid !in public.collaborators) {
            showMenuMessage("Kamu bukan kolaborator playlist ini.")
            return
        }
        viewModelScope.launch {
            val db = runCatching {
                com.google.firebase.firestore.FirebaseFirestore.getInstance()
            }.getOrNull() ?: return@launch
            val ref = db.collection("publicPlaylists")
                .document(publicDocId(public.ownerUid, public.playlistId))
            // Re-read so concurrent collaborator edits are not overwritten.
            val fresh = runCatching { ref.get().await() }.getOrNull()
            val currentSongs = fresh?.let { parseRecentJson(it.getString("songsJson")) }
                ?: public.songs
            if (currentSongs.any { it.videoId == song.videoId }) {
                showMenuMessage("Sudah ada di playlist ini.")
                return@launch
            }
            val updated = currentSongs + song
            val ok = runCatching {
                ref.update(
                    mapOf(
                        "songsJson" to recentToJson(updated),
                        "songCount" to updated.size,
                        "updatedAt" to System.currentTimeMillis(),
                    )
                ).await()
            }.isSuccess
            if (ok) {
                openedPublicPlaylist = public.copy(songs = updated)
                if (openedPlaylist?.id == "public:${public.ownerUid}:${public.playlistId}") {
                    openedPlaylistSongs = updated
                }
                showMenuMessage("Ditambahkan ke \"${public.name}\".")
            } else {
                showMenuMessage("Gagal menambahkan ke playlist bersama.")
            }
        }
    }

    // ------------------------------------------------- public user playlists
    var publicPlaylistResults by mutableStateOf<List<PublicPlaylist>>(emptyList())
        private set
    var publicSearchLoading by mutableStateOf(false)
        private set

    private fun publicDocId(ownerUid: String, playlistId: String) = "${ownerUid}_$playlistId"

    private fun syncPublicPlaylists() {
        if (!cloudSyncActive) return
        viewModelScope.launch {
            val uid = runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull()
                ?: return@launch
            val db = runCatching {
                com.google.firebase.firestore.FirebaseFirestore.getInstance()
            }.getOrNull() ?: return@launch
            val publics = userPlaylists.filter { it.isPublic }
            val publicDocIds = publics.map { publicDocId(uid, it.id) }.toSet()
            runCatching {
                val existing = db.collection("publicPlaylists")
                    .whereEqualTo("ownerUid", uid).get().await()
                existing.documents
                    .filter { it.id !in publicDocIds }
                    .forEach { it.reference.delete().await() }
            }
            publics.forEach { playlist ->
                val data = mapOf<String, Any>(
                    "playlistId" to playlist.id,
                    "ownerUid" to uid,
                    "name" to playlist.name,
                    "nameLowercase" to playlist.name.lowercase(),
                    "ownerName" to (profile.displayName.ifBlank { profile.username }
                        .ifBlank { playlistOwnerFallback() }),
                    "songsJson" to recentToJson(playlist.songs),
                    "songCount" to playlist.songs.size,
                    "collaborators" to playlist.collaborators,
                    "collaborative" to playlist.collaborators.isNotEmpty(),
                    "updatedAt" to System.currentTimeMillis(),
                )
                runCatching {
                    db.collection("publicPlaylists")
                        .document(publicDocId(uid, playlist.id))
                        .set(data).await()
                }
            }
        }
    }

    private fun playlistOwnerFallback(): String =
        authUser?.name?.ifBlank { "Pengguna M-Music" } ?: "Pengguna M-Music"

    fun searchPublicPlaylists(query: String) {
        val q = query.trim().lowercase()
        if (q.isBlank()) {
            publicPlaylistResults = emptyList()
            return
        }
        viewModelScope.launch {
            publicSearchLoading = true
            val db = runCatching {
                com.google.firebase.firestore.FirebaseFirestore.getInstance()
            }.getOrNull()
            if (db == null) {
                publicSearchLoading = false
                return@launch
            }
            val docs = runCatching {
                db.collection("publicPlaylists")
                    .whereGreaterThanOrEqualTo("nameLowercase", q)
                    .whereLessThanOrEqualTo("nameLowercase", q + "\uf8ff")
                    .limit(20)
                    .get().await()
            }.getOrNull()
            publicPlaylistResults = docs?.documents.orEmpty().mapNotNull { doc ->
                val songs = parseRecentJson(doc.getString("songsJson"))
                PublicPlaylist(
                    playlistId = doc.getString("playlistId") ?: doc.id,
                    ownerUid = doc.getString("ownerUid").orEmpty(),
                    name = doc.getString("name") ?: "Playlist",
                    ownerName = doc.getString("ownerName") ?: "Pengguna M-Music",
                    songs = songs,
                    collaborators = (doc.get("collaborators") as? List<*>)
                        ?.mapNotNull { it as? String }.orEmpty(),
                )
            }
            publicSearchLoading = false
        }
    }

    var openedPublicPlaylist by mutableStateOf<PublicPlaylist?>(null)
        private set

    /** Share text for the playlist page: its link when public, else song links. */
    fun openedPlaylistShareText(): String {
        val playlist = openedPlaylist ?: return ""
        val header = "Playlist \"${playlist.title}\" oleh ${playlist.author} di M-Music"
        if (playlist.id.startsWith("public:")) {
            val parts = playlist.id.split(":")
            val owner = parts.getOrNull(1).orEmpty()
            val id = parts.getOrNull(2).orEmpty()
            if (owner.isNotBlank() && id.isNotBlank()) {
                return header +
                    "\nhttps://mmusic-app.pages.dev/p/$owner/$id" +
                    "\nmmusic://playlist/$owner/$id"
            }
        }
        val songs = openedPlaylistSongs.take(5)
        if (songs.isEmpty()) return header
        return header + "\n" + songs.joinToString("\n") { song ->
            "${song.title} — ${song.artist}\n" +
                com.mmusic.data.songShareUrl(song.videoId, song.title)
        }
    }

    fun openPublicPlaylist(public: PublicPlaylist) {
        openedPublicPlaylist = public
        playlistDetailJob?.cancel()
        openedPlaylist = PlaylistSummary(
            id = "public:${public.ownerUid}:${public.playlistId}",
            title = public.name,
            author = public.ownerName,
            thumbnailUrl = public.songs.firstOrNull()?.thumbnailUrl,
        )
        openedPlaylistSongs = public.songs
        openedPlaylistLoading = false
    }

    /** Opens a shared playlist link (mmusic://playlist/{ownerUid}/{playlistId}). */
    fun openPublicPlaylistLink(ownerUid: String, playlistId: String) {
        // Show the Playlist detail page immediately instead of waiting for
        // Firestore; the real title, author and songs fill in when it arrives.
        playlistDetailJob?.cancel()
        openedPlaylist = PlaylistSummary(
            id = "public:$ownerUid:$playlistId",
            title = "Playlist",
            author = "Pengguna M-Music",
            thumbnailUrl = null,
        )
        openedPlaylistSongs = emptyList()
        openedPlaylistLoading = true
        viewModelScope.launch {
            val db = runCatching {
                com.google.firebase.firestore.FirebaseFirestore.getInstance()
            }.getOrNull()
            if (db == null) {
                openedPlaylistLoading = false
                showMenuMessage("Tidak bisa membuka link playlist saat ini.")
                return@launch
            }
            val doc = runCatching {
                db.collection("publicPlaylists")
                    .document(publicDocId(ownerUid, playlistId))
                    .get().await()
            }.getOrNull()
            if (doc == null || !doc.exists()) {
                openedPlaylistLoading = false
                showMenuMessage("Playlist tidak ditemukan atau sudah privat.")
                return@launch
            }
            openPublicPlaylist(
                PublicPlaylist(
                    playlistId = doc.getString("playlistId") ?: playlistId,
                    ownerUid = doc.getString("ownerUid") ?: ownerUid,
                    name = doc.getString("name") ?: "Playlist",
                    ownerName = doc.getString("ownerName") ?: "Pengguna M-Music",
                    songs = parseRecentJson(doc.getString("songsJson")),
                )
            )
        }
    }

    fun shareUserPlaylist(playlist: UserPlaylist) {
        if (!playlist.isPublic) {
            showMenuMessage("Jadikan playlist ini publik dulu untuk membagikan link-nya.")
            return
        }
        val uid = runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull()
        if (uid.isNullOrBlank()) {
            showMenuMessage("Masuk dengan email/Google dulu untuk membagikan playlist.")
            return
        }
        val owner = profile.displayName.ifBlank { profile.username }.ifBlank { "Pengguna M-Music" }
        val text = "Playlist \"${playlist.name}\" oleh $owner di M-Music\n" +
            "https://mmusic-app.pages.dev/p/$uid/${playlist.id}\n" +
            "mmusic://playlist/$uid/${playlist.id}"
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        runCatching {
            appContext.startActivity(
                Intent.createChooser(send, "Bagikan playlist")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure { showMenuMessage("Tidak ada aplikasi untuk membagikan.") }
    }

    private fun addSongToUserPlaylistInternal(playlist: UserPlaylist, song: OnlineSong) {
        if (playlist.songs.any { it.videoId == song.videoId }) {
            showMenuMessage("Sudah ada di \"${playlist.name}\".")
            return
        }
        userPlaylists = userPlaylists.map {
            if (it.id == playlist.id) it.copy(songs = it.songs + song) else it
        }
        writeUserPlaylists()
        showMenuMessage("Ditambahkan ke \"${playlist.name}\".")
    }

    fun addSongToUserPlaylist(playlist: UserPlaylist, song: OnlineSong) {
        addSongToUserPlaylistInternal(playlist, song)
    }

    fun addLocalSongToUserPlaylist(playlist: UserPlaylist, song: Song) {
        viewModelScope.launch {
            val found = searchBestSong("${song.title} ${song.artist}".trim())
            if (found == null) {
                showMenuMessage("Lagu ini tidak ditemukan di YouTube Music untuk ditambahkan.")
            } else {
                addSongToUserPlaylistInternal(playlist, found)
            }
        }
    }

    fun addCurrentToUserPlaylist(playlist: UserPlaylist) {
        viewModelScope.launch {
            val song = songForCurrentPlayback()
            if (song == null) {
                showMenuMessage("Lagu ini tidak bisa ditambahkan.")
                return@launch
            }
            addSongToUserPlaylistInternal(playlist, song)
        }
    }

    fun removeSongFromUserPlaylist(playlist: UserPlaylist, videoId: String) {
        userPlaylists = userPlaylists.map {
            if (it.id == playlist.id) {
                it.copy(songs = it.songs.filterNot { song -> song.videoId == videoId })
            } else {
                it
            }
        }
        writeUserPlaylists()
        showMenuMessage("Dihapus dari \"${playlist.name}\".")
    }

    fun removeCurrentFromUserPlaylist(playlist: UserPlaylist) {
        val videoId = nowPlaying?.id?.removePrefix("yt:")
        if (videoId.isNullOrBlank()) {
            showMenuMessage("Lagu ini tidak bisa dihapus.")
            return
        }
        removeSongFromUserPlaylist(playlist, videoId)
    }

    fun addCurrentToQueue() {
        viewModelScope.launch {
            val song = songForCurrentPlayback() ?: return@launch
            queueOnlineSongNext(song)
        }
    }

    // -------------------------------------------------------- search history
    var searchHistory by mutableStateOf<List<String>>(readSearchHistory())
        private set

    private fun readSearchHistory(): List<String> {
        val raw = homePrefs().getString("history_v1_${accountKey()}", null)
            ?: homePrefs().getString("history_v1", null)
            ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    array.optString(i).takeIf { it.isNotBlank() }?.let { add(it) }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeSearchHistory() {
        runCatching {
            val array = JSONArray()
            searchHistory.forEach { array.put(it) }
            homePrefs().edit()
                .putString("history_v1_${accountKey()}", array.toString())
                .apply()
        }
    }

    fun addSearchHistory(query: String) {
        val clean = query.trim()
        if (clean.isBlank()) return
        searchHistory = (listOf(clean) +
            searchHistory.filterNot { it.equals(clean, ignoreCase = true) })
            .take(10)
        writeSearchHistory()
    }

    fun removeSearchHistory(query: String) {
        searchHistory = searchHistory.filterNot { it.equals(query, ignoreCase = true) }
        writeSearchHistory()
    }

    fun clearSearchHistory() {
        searchHistory = emptyList()
        writeSearchHistory()
    }

    // ------------------------------------------------------------ app update
    var updateChecking by mutableStateOf(false)
        private set
    var updateStatus by mutableStateOf<String?>(null)
        private set
    var updateAvailableVersion by mutableStateOf<String?>(null)
        private set
    var updateApkUrl by mutableStateOf<String?>(null)
        private set
    var updateDownloading by mutableStateOf(false)
        private set
    var updateProgress by mutableStateOf(0f)
        private set

    /** Compares the installed build against version.json on the hosting site. */
    fun checkForUpdates() {
        if (updateChecking) return
        updateChecking = true
        updateStatus = "Memeriksa update…"
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching {
                // Cache-busting: hosting/CDN may keep version.json for minutes,
                // which made a fresh release look "already latest". A unique
                // query plus no-cache headers always reads the live file.
                val url = "https://m-outh.web.app/version.json?t=${System.currentTimeMillis()}"
                val conn = (
                    java.net.URL(url).openConnection()
                        as java.net.HttpURLConnection
                    ).apply {
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    useCaches = false
                    setRequestProperty("Cache-Control", "no-cache, no-store")
                    setRequestProperty("Pragma", "no-cache")
                }
                val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                JSONObject(text)
            }
            result.onSuccess { json ->
                val code = json.optInt("versionCode", 0)
                if (code > BuildConfig.VERSION_CODE) {
                    updateAvailableVersion = json.optString("versionName")
                    updateApkUrl = json.optString("apkUrl").takeIf { it.isNotBlank() }
                    updateStatus = "Update tersedia: v${json.optString("versionName")}."
                } else {
                    updateAvailableVersion = null
                    updateApkUrl = null
                    updateStatus = "Sudah versi terbaru (v${BuildConfig.VERSION_NAME})."
                }
            }.onFailure {
                updateStatus = "Gagal memeriksa update. Periksa koneksi internet lalu coba lagi."
            }
            updateChecking = false
        }
    }

    /** Downloads the update APK inside the app (with % progress), then opens
     *  the system installer straight away — no browser trip needed. */
    fun downloadUpdateApk() {
        val url = updateApkUrl?.takeIf { it.isNotBlank() } ?: return
        if (updateDownloading) return
        updateDownloading = true
        updateProgress = 0f
        updateStatus = "Mengunduh pembaruan… 0%"
        viewModelScope.launch(Dispatchers.IO) {
            val dir = java.io.File(appContext.cacheDir, "update").apply { mkdirs() }
            val file = java.io.File(dir, "M-Music.apk")
            try {
                if (file.exists()) file.delete()
                val conn = (
                    java.net.URL(url).openConnection() as java.net.HttpURLConnection
                    ).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 15_000
                    readTimeout = 60_000
                    setRequestProperty(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 " +
                            "(KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36",
                    )
                    setRequestProperty("Accept", "application/vnd.android.package-archive, */*")
                }
                val code = conn.responseCode
                check(code in 200..299) { "HTTP $code" }
                val total = conn.contentLengthLong
                var downloaded = 0L
                var lastPct = -1
                conn.inputStream.use { input ->
                    file.outputStream().use { out ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            out.write(buffer, 0, read)
                            downloaded += read
                            if (total > 0) {
                                val pct = ((downloaded * 100) / total).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    withContext(Dispatchers.Main) {
                                        updateProgress = pct / 100f
                                        updateStatus = "Mengunduh pembaruan… $pct%"
                                    }
                                }
                            }
                        }
                    }
                }
                // Guard against an HTML interstitial page saved instead of the APK.
                val header = ByteArray(2)
                file.inputStream().use { it.read(header) }
                check(file.length() > 1_000_000 && header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()) {
                    "File yang terunduh bukan APK"
                }
                withContext(Dispatchers.Main) {
                    updateProgress = 1f
                    updateStatus = "Download selesai. Membuka pemasangan…"
                    openApkInstaller(file)
                }
            } catch (error: Exception) {
                runCatching { file.delete() }
                withContext(Dispatchers.Main) {
                    updateStatus = "Download gagal (${error.message ?: "jaringan"}). Coba lagi."
                }
            } finally {
                withContext(Dispatchers.Main) { updateDownloading = false }
            }
        }
    }

    private fun openApkInstaller(file: java.io.File) {
        runCatching {
            val uri = FileProvider.getUriForFile(
                appContext, appContext.packageName + ".fileprovider", file,
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            appContext.startActivity(intent)
        }.onFailure {
            updateStatus = "Download selesai, tapi pemasangan tidak bisa dibuka otomatis. " +
                "Buka file M-Music.apk dari folder unduhan aplikasi."
        }
    }

    fun onRegionChanged() {
        homeCategoriesLoaded = false
        homeJob?.cancel()
        homeCategories = emptyMap()
        loadHomeCategories()
    }

    // Resolved stream URLs are cached in memory *and on disk* (keyed by videoId,
    // 2h TTL - inside their signed lifetime), so replays, skips and even a cold
    // app restart start almost instantly. The audio bytes themselves are cached
    // by the player's SimpleCache. An expired/403 URL is evicted and resolved
    // once more before giving up.
    private val resolvedAudioCache =
        mutableMapOf<String, Pair<com.mmusic.data.ResolvedAudio, Long>>()
    private var resolvedCacheLoaded = false
    private val prefetchInFlight = mutableSetOf<String>()

    private val resolvedCachePrefs by lazy {
        appContext.getSharedPreferences("mmusic_resolved_cache", Context.MODE_PRIVATE)
    }

    @Synchronized
    private fun ensureResolvedCacheLoaded() {
        if (resolvedCacheLoaded) return
        resolvedCacheLoaded = true
        val raw = resolvedCachePrefs.getString("entries", null) ?: return
        runCatching {
            val now = System.currentTimeMillis()
            val array = JSONArray(raw)
            synchronized(resolvedAudioCache) {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val id = item.optString("id")
                    val url = item.optString("url")
                    val ts = item.optLong("ts")
                    if (id.isBlank() || url.isBlank()) continue
                    if (now - ts > RESOLVED_CACHE_TTL_MS) continue
                    val headers = mutableMapOf<String, String>()
                    item.optJSONObject("headers")?.let { obj ->
                        obj.keys().forEach { key -> headers[key] = obj.optString(key) }
                    }
                    resolvedAudioCache[id] =
                        com.mmusic.data.ResolvedAudio(url, headers) to ts
                }
            }
        }
    }

    /** Writes the freshest entries back to disk; old signed URLs are useless. */
    private fun persistResolvedCache() {
        val snapshot = synchronized(resolvedAudioCache) {
            val now = System.currentTimeMillis()
            resolvedAudioCache.entries
                .filter { now - it.value.second <= RESOLVED_CACHE_TTL_MS }
                .sortedByDescending { it.value.second }
                .take(MAX_RESOLVED_CACHE)
                .map { it.key to it.value }
        }
        val array = JSONArray()
        snapshot.forEach { (id, value) ->
            array.put(
                JSONObject().apply {
                    put("id", id)
                    put("url", value.first.url)
                    put("ts", value.second)
                    put(
                        "headers",
                        JSONObject().apply {
                            value.first.headers.forEach { (k, v) -> put(k, v) }
                        },
                    )
                }
            )
        }
        runCatching {
            resolvedCachePrefs.edit().putString("entries", array.toString()).apply()
        }
    }

    private fun putResolved(videoId: String, resolved: com.mmusic.data.ResolvedAudio) {
        ensureResolvedCacheLoaded()
        synchronized(resolvedAudioCache) {
            resolvedAudioCache[videoId] = resolved to System.currentTimeMillis()
            if (resolvedAudioCache.size > MAX_RESOLVED_CACHE) {
                resolvedAudioCache.entries
                    .sortedBy { it.value.second }
                    .take(resolvedAudioCache.size - MAX_RESOLVED_CACHE)
                    .forEach { resolvedAudioCache.remove(it.key) }
            }
        }
        persistResolvedCache()
    }

    private fun clearResolved(videoId: String) {
        ensureResolvedCacheLoaded()
        synchronized(resolvedAudioCache) { resolvedAudioCache.remove(videoId) }
        persistResolvedCache()
    }

    private fun cachedResolved(videoId: String): com.mmusic.data.ResolvedAudio? {
        ensureResolvedCacheLoaded()
        val entry = synchronized(resolvedAudioCache) { resolvedAudioCache[videoId] }
            ?: return null
        if (System.currentTimeMillis() - entry.second > RESOLVED_CACHE_TTL_MS) {
            synchronized(resolvedAudioCache) { resolvedAudioCache.remove(videoId) }
            return null
        }
        return entry.first
    }

    private fun audioQualityForSettings() = when {
        settings.lossless || settings.dolbyAtmos ->
            com.metrolist.innertubex.extraction.AudioQuality.MP4
        settings.audioQuality == "Rendah" ->
            com.metrolist.innertubex.extraction.AudioQuality.LOW
        settings.audioQuality == "Otomatis" ->
            com.metrolist.innertubex.extraction.AudioQuality.AUTO
        else -> com.metrolist.innertubex.extraction.AudioQuality.HIGH
    }

    /** Resolves [videoId] through the cache, always registering stream headers. */
    private suspend fun resolveWithCache(
        videoId: String,
        quality: com.metrolist.innertubex.extraction.AudioQuality = audioQualityForSettings(),
    ): com.mmusic.data.ResolvedAudio? {
        cachedResolved(videoId)?.let {
            StreamHeaders.register(it.url, it.headers)
            return it
        }
        val resolved = runCatching { youTubeRepository.resolveAudio(videoId, quality) }
            .getOrNull() ?: return null
        putResolved(videoId, resolved)
        StreamHeaders.register(resolved.url, resolved.headers)
        return resolved
    }

    /**
     * Resolves the next tracks in the background so skips / auto-advance hit
     * the URL cache instead of waiting for YouTube. Called as soon as playback
     * starts, so the prefetch runs in parallel with the current song's resolve.
     */
    private fun prefetchNextOnline(fromIndex: Int) {
        prefetchSongs(activeOnlineQueue(), fromIndex + 1, PREFETCH_AHEAD_SONGS)
    }

    /** Warms a fixed window of songs that are likely to be tapped next. */
    private fun prefetchSongs(songs: List<OnlineSong>, startIndex: Int, count: Int) {
        if (startIndex < 0) return
        val end = minOf(songs.size, startIndex + count)
        for (index in startIndex until end) {
            val song = songs[index]
            if (cachedResolved(song.videoId) != null) continue
            if (!prefetchInFlight.add(song.videoId)) continue
            viewModelScope.launch {
                try {
                    val resolved = runCatching {
                        youTubeRepository.resolveAudio(song.videoId, audioQualityForSettings())
                    }.getOrNull()
                    if (resolved != null) {
                        putResolved(song.videoId, resolved)
                        StreamHeaders.register(resolved.url, resolved.headers)
                    }
                } finally {
                    prefetchInFlight.remove(song.videoId)
                }
            }
        }
    }

    var isBuffering by mutableStateOf(false)
        private set

    /** Transient feedback for download / playlist menu actions. */
    var menuMessage by mutableStateOf<String?>(null)
        private set

    private fun showMenuMessage(text: String) {
        menuMessage = text
        viewModelScope.launch {
            delay(2600)
            if (menuMessage == text) menuMessage = null
        }
    }

    private fun onlineSongForInfo(info: NowPlayingInfo): OnlineSong? {
        if (!info.id.startsWith("yt:")) return null
        val videoId = info.id.removePrefix("yt:")
        return (activeOnlineQueue() + onlineSongs + recentlyPlayed +
            importedPlaylists.flatMap { it.songs })
            .firstOrNull { it.videoId == videoId }
            ?: OnlineSong(
                videoId = videoId,
                title = info.title,
                artist = info.artist,
                durationSeconds = null,
                thumbnailUrl = info.artworkUri?.toString(),
                album = info.album,
            )
    }

    private suspend fun searchBestSong(query: String): OnlineSong? =
        runCatching { youTubeRepository.search(query, limit = 5) }
            .getOrDefault(emptyList())
            .firstOrNull()

    private suspend fun songForCurrentPlayback(): OnlineSong? {
        val info = nowPlaying ?: return null
        onlineSongForInfo(info)?.let { return it }
        return searchBestSong("${info.title} ${info.artist}".trim())
    }

    // ------------------------------------------------------------ downloads

    data class DownloadEntry(
        val videoId: String,
        val title: String,
        val artist: String,
        val fileName: String,
        val folder: String,
        val downloadId: Long = -1L,
        val completed: Boolean = false,
        val failed: Boolean = false,
        val thumbnailUrl: String = "",
    )

    var downloads by mutableStateOf<List<DownloadEntry>>(readDownloads())
        private set

    private fun downloadsPrefs() =
        appContext.getSharedPreferences("mmusic_downloads", Context.MODE_PRIVATE)

    private fun readDownloads(): List<DownloadEntry> {
        val raw = downloadsPrefs().getString("v1_${accountKey()}", null)
            ?: downloadsPrefs().getString("v1", null)
            ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val o = array.optJSONObject(i) ?: continue
                    add(
                        DownloadEntry(
                            videoId = o.optString("videoId"),
                            title = o.optString("title"),
                            artist = o.optString("artist"),
                            fileName = o.optString("fileName"),
                            folder = o.optString("folder"),
                            downloadId = o.optLong("downloadId", -1L),
                            completed = o.optBoolean("completed", false),
                            failed = o.optBoolean("failed", false),
                            thumbnailUrl = o.optString("thumbnail"),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeDownloads() {
        runCatching {
            val array = JSONArray()
            downloads.forEach { e ->
                array.put(
                    JSONObject().apply {
                        put("videoId", e.videoId)
                        put("title", e.title)
                        put("artist", e.artist)
                        put("fileName", e.fileName)
                        put("folder", e.folder)
                        put("downloadId", e.downloadId)
                        put("completed", e.completed)
                        put("failed", e.failed)
                        put("thumbnail", e.thumbnailUrl)
                    }
                )
            }
            downloadsPrefs().edit().putString("v1_${accountKey()}", array.toString()).apply()
        }
        scheduleCloudUpload()
    }

    private val downloadReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            val id = intent?.getLongExtra(
                android.app.DownloadManager.EXTRA_DOWNLOAD_ID, -1L,
            ) ?: -1L
            if (id < 0L) return
            val entry = downloads.firstOrNull { it.downloadId == id } ?: return
            val dm = appContext.getSystemService(android.app.DownloadManager::class.java)
            val status = runCatching {
                dm.query(
                    android.app.DownloadManager.Query().setFilterById(id)
                ).use { cursor ->
                    if (cursor.moveToFirst()) {
                        cursor.getInt(cursor.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_STATUS))
                    } else {
                        -1
                    }
                }
            }.getOrDefault(-1)
            downloads = downloads.map {
                if (it.downloadId == id) {
                    it.copy(
                        completed = status == android.app.DownloadManager.STATUS_SUCCESSFUL,
                        failed = status == android.app.DownloadManager.STATUS_FAILED,
                    )
                } else {
                    it
                }
            }
            writeDownloads()
            if (status == android.app.DownloadManager.STATUS_SUCCESSFUL) {
                trackEvent("download", entry.title, entry.artist)
            }
            showMenuMessage(
                if (status == android.app.DownloadManager.STATUS_SUCCESSFUL) {
                    "Selesai: ${entry.title}"
                } else {
                    "Unduhan gagal: ${entry.title}"
                }
            )
        }
    }

    private fun sanitizeFileName(raw: String): String =
        raw.replace(Regex("[^A-Za-z0-9 _-]+"), "").trim().trim('.')
            .take(80).ifBlank { "lagu" }

    private suspend fun downloadOnlineSong(song: OnlineSong, toDownloadsFolder: Boolean) {
        val folder = if (toDownloadsFolder) "Download/M-Music" else "Music/M-Music"
        val resolved = resolveWithCache(song.videoId)
        if (resolved == null) {
            showMenuMessage("Gagal mengambil audio untuk \"${song.title}\".")
            return
        }
        val ext = resolved.url.substringBefore('?').substringAfterLast('.', "")
            .lowercase()
            .takeIf { it in setOf("m4a", "webm", "mp3", "opus", "ogg", "aac") }
            ?: "m4a"
        val fileName = sanitizeFileName("${song.artist} - ${song.title}") + "." + ext
        val dm = appContext.getSystemService(android.app.DownloadManager::class.java)
        val dirType = if (toDownloadsFolder) {
            android.os.Environment.DIRECTORY_DOWNLOADS
        } else {
            android.os.Environment.DIRECTORY_MUSIC
        }
        val request = android.app.DownloadManager.Request(Uri.parse(resolved.url))
            .setTitle(song.title)
            .setDescription(song.artist)
            .setNotificationVisibility(
                android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
            )
            .setAllowedOverMetered(true)
            .setDestinationInExternalPublicDir(dirType, "M-Music/$fileName")
        resolved.headers.forEach { (name, value) ->
            runCatching { request.addRequestHeader(name, value) }
        }
        val downloadId = runCatching { dm.enqueue(request) }.getOrDefault(-1L)
        if (downloadId < 0L) {
            showMenuMessage("Unduhan gagal dimulai.")
            return
        }
        val entry = DownloadEntry(
            videoId = song.videoId,
            title = song.title,
            artist = song.artist,
            fileName = fileName,
            folder = folder,
            downloadId = downloadId,
            thumbnailUrl = song.thumbnailUrl.orEmpty(),
        )
        downloads = listOf(entry) +
            downloads.filterNot { it.videoId == entry.videoId && it.folder == entry.folder }
        writeDownloads()
        showMenuMessage("Mengunduh: ${song.title}")
    }

    /** Downloads any online song. [toDownloadsFolder] picks Music vs Downloads. */
    fun downloadSong(song: OnlineSong, toDownloadsFolder: Boolean = false) {
        viewModelScope.launch { downloadOnlineSong(song, toDownloadsFolder) }
    }

    /** Copies a device song into the public Music/Downloads folder. */
    fun downloadLocalSong(song: Song, toDownloadsFolder: Boolean = false) {
        val folder = if (toDownloadsFolder) "Download/M-Music" else "Music/M-Music"
        copyLocalSong(song, folder)
    }

    /** Downloads the current song. [toDownloadsFolder] picks Music vs Downloads. */
    fun downloadCurrentSong(toDownloadsFolder: Boolean = false) {
        val info = nowPlaying ?: return
        viewModelScope.launch {
            // Local song: copy its file into the target public folder.
            val localSong = songs.firstOrNull { it.id.toString() == info.id }
            val folder = if (toDownloadsFolder) "Download/M-Music" else "Music/M-Music"
            if (localSong != null && !info.id.startsWith("yt:")) {
                copyLocalSong(localSong, folder)
                return@launch
            }
            val song = songForCurrentPlayback()
            if (song == null) {
                showMenuMessage("Lagu ini tidak bisa diunduh.")
                return@launch
            }
            downloadOnlineSong(song, toDownloadsFolder)
        }
    }

    private fun copyLocalSong(song: Song, folder: String) {
        runCatching {
            val resolver = appContext.contentResolver
            val mime = resolver.getType(song.contentUri()) ?: "audio/*"
            val ext = mime.substringAfter('/', "mp3")
            val fileName = sanitizeFileName("${song.artist} - ${song.title}") + "." + ext
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                put(android.provider.MediaStore.Audio.Media.MIME_TYPE, mime)
                put(android.provider.MediaStore.Audio.Media.RELATIVE_PATH, folder)
            }
            val uri = resolver.insert(
                android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values,
            ) ?: throw IllegalStateException("insert failed")
            resolver.openInputStream(song.contentUri())?.use { input ->
                resolver.openOutputStream(uri)?.use { output -> input.copyTo(output) }
            }
            val entry = DownloadEntry(
                videoId = "local:${song.id}",
                title = song.title,
                artist = song.artist,
                fileName = fileName,
                folder = folder,
                downloadId = -1L,
                completed = true,
                thumbnailUrl = song.albumArtUri()?.toString().orEmpty(),
            )
            downloads = listOf(entry) +
                downloads.filterNot { it.videoId == entry.videoId && it.folder == entry.folder }
            writeDownloads()
            showMenuMessage("Tersimpan di perangkat: ${song.title}")
        }.onFailure {
            showMenuMessage("Gagal menyimpan ke perangkat.")
        }
    }

    fun playDownloaded(entry: DownloadEntry) {
        val dirType = if (entry.folder.startsWith("Download")) {
            android.os.Environment.DIRECTORY_DOWNLOADS
        } else {
            android.os.Environment.DIRECTORY_MUSIC
        }
        val base = android.os.Environment.getExternalStoragePublicDirectory(dirType)
        val file = java.io.File(base, "M-Music/${entry.fileName}")
        if (!file.exists()) {
            // Metadata synced from another device (or the file was deleted):
            // download it again here so it becomes playable offline.
            val videoId = entry.videoId.removePrefix("yt:")
            if (!entry.videoId.startsWith("local:") && videoId.isNotBlank()) {
                val song = OnlineSong(
                    videoId = videoId,
                    title = entry.title,
                    artist = entry.artist,
                    durationSeconds = null,
                    thumbnailUrl = entry.thumbnailUrl.takeIf { it.isNotBlank() },
                    album = null,
                )
                viewModelScope.launch {
                    downloadOnlineSong(song, entry.folder.startsWith("Download"))
                }
                showMenuMessage("File belum ada di perangkat ini, mengunduh ulang: ${entry.title}")
            } else {
                showMenuMessage("File unduhan tidak ditemukan.")
            }
            return
        }
        cancelMix(restoreVolume = true)
        resolveToken++
        onlineIndex = -1
        playbackOnline = emptyList()
        val fileUri = Uri.fromFile(file)
        nowPlaying = NowPlayingInfo(
            id = "file:${entry.videoId}",
            title = entry.title,
            artist = entry.artist,
            artworkUri = entry.thumbnailUrl.takeIf { it.isNotBlank() }?.let { Uri.parse(it) },
            isLive = false,
        )
        isBuffering = true
        withController { player ->
            player.setMediaItem(
                androidx.media3.common.MediaItem.Builder()
                    .setMediaId("file:${entry.videoId}")
                    .setUri(fileUri)
                    .setMediaMetadata(
                        androidx.media3.common.MediaMetadata.Builder()
                            .setTitle(entry.title)
                            .setArtist(entry.artist)
                            .setArtworkUri(
                                entry.thumbnailUrl.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
                                    ?: MM_ARTWORK_URI
                            )
                            .build()
                    )
                    .build()
            )
            player.playbackParameters =
                androidx.media3.common.PlaybackParameters(settings.playbackSpeed)
            player.prepare()
            player.play()
        }
    }

    data class DownloadProgress(
        val bytes: Long,
        val total: Long,
        val status: Int,
    ) {
        val fraction: Float get() = if (total > 0L) (bytes.toFloat() / total).coerceIn(0f, 1f) else 0f
    }

    var downloadProgress by mutableStateOf<Map<Long, DownloadProgress>>(emptyMap())
        private set

    /** Refreshes bytes/total/status for every in-flight system download. */
    fun refreshDownloadProgress() {
        val active = downloads.filter { !it.completed && !it.failed && it.downloadId >= 0L }
        if (active.isEmpty()) {
            if (downloadProgress.isNotEmpty()) downloadProgress = emptyMap()
            return
        }
        val dm = appContext.getSystemService(android.app.DownloadManager::class.java)
        val next = mutableMapOf<Long, DownloadProgress>()
        active.forEach { entry ->
            runCatching {
                dm.query(
                    android.app.DownloadManager.Query().setFilterById(entry.downloadId)
                ).use { cursor ->
                    if (cursor.moveToFirst()) {
                        next[entry.downloadId] = DownloadProgress(
                            bytes = cursor.getLong(
                                cursor.getColumnIndexOrThrow(
                                    android.app.DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR
                                )
                            ),
                            total = cursor.getLong(
                                cursor.getColumnIndexOrThrow(
                                    android.app.DownloadManager.COLUMN_TOTAL_SIZE_BYTES
                                )
                            ),
                            status = cursor.getInt(
                                cursor.getColumnIndexOrThrow(
                                    android.app.DownloadManager.COLUMN_STATUS
                                )
                            ),
                        )
                    }
                }
            }
        }
        downloadProgress = next
    }

    fun cancelDownload(entry: DownloadEntry) {
        if (entry.downloadId >= 0L) {
            val dm = appContext.getSystemService(android.app.DownloadManager::class.java)
            runCatching { dm.remove(entry.downloadId) }
        }
        val dirType = if (entry.folder.startsWith("Download")) {
            android.os.Environment.DIRECTORY_DOWNLOADS
        } else {
            android.os.Environment.DIRECTORY_MUSIC
        }
        val base = android.os.Environment.getExternalStoragePublicDirectory(dirType)
        runCatching { java.io.File(base, "M-Music/${entry.fileName}").delete() }
        downloads = downloads.filterNot { it == entry }
        downloadProgress = downloadProgress - entry.downloadId
        writeDownloads()
        showMenuMessage("Unduhan dibatalkan: ${entry.title}")
    }

    fun retryDownload(entry: DownloadEntry) {
        if (entry.videoId.startsWith("local:")) {
            showMenuMessage("Lagu lokal tidak bisa diunduh ulang.")
            return
        }
        val song = OnlineSong(
            videoId = entry.videoId.removePrefix("yt:"),
            title = entry.title,
            artist = entry.artist,
            durationSeconds = null,
            thumbnailUrl = entry.thumbnailUrl.takeIf { it.isNotBlank() },
            album = null,
        )
        downloads = downloads.filterNot { it == entry }
        writeDownloads()
        viewModelScope.launch {
            downloadOnlineSong(song, entry.folder.startsWith("Download"))
        }
    }

    fun deleteDownload(entry: DownloadEntry) {
        val dirType = if (entry.folder.startsWith("Download")) {
            android.os.Environment.DIRECTORY_DOWNLOADS
        } else {
            android.os.Environment.DIRECTORY_MUSIC
        }
        val base = android.os.Environment.getExternalStoragePublicDirectory(dirType)
        runCatching { java.io.File(base, "M-Music/${entry.fileName}").delete() }
        if (entry.downloadId >= 0L) {
            val dm = appContext.getSystemService(android.app.DownloadManager::class.java)
            runCatching { dm.remove(entry.downloadId) }
        }
        downloads = downloads.filterNot { it == entry }
        writeDownloads()
    }

    private fun addSongToImportedPlaylistInternal(imported: ImportedPlaylist, song: OnlineSong) {
        if (imported.songs.any { it.videoId == song.videoId }) {
            showMenuMessage("Sudah ada di \"${imported.title}\".")
            return
        }
        val updated = imported.copy(songs = imported.songs + song)
        importedPlaylists = importedPlaylists.map {
            if (it.title == imported.title && it.source == imported.source) updated else it
        }
        writeImportedPlaylists(importedPlaylists)
        showMenuMessage("Ditambahkan ke \"${imported.title}\".")
    }

    fun addSongToImportedPlaylist(imported: ImportedPlaylist, song: OnlineSong) {
        addSongToImportedPlaylistInternal(imported, song)
    }

    fun addLocalSongToImportedPlaylist(imported: ImportedPlaylist, song: Song) {
        viewModelScope.launch {
            val found = searchBestSong("${song.title} ${song.artist}".trim())
            if (found == null) {
                showMenuMessage("Lagu ini tidak ditemukan di YouTube Music untuk ditambahkan.")
            } else {
                addSongToImportedPlaylistInternal(imported, found)
            }
        }
    }

    /** Adds the current song to an imported playlist (persisted to Library). */
    fun addCurrentToImportedPlaylist(imported: ImportedPlaylist) {
        viewModelScope.launch {
            val song = songForCurrentPlayback()
            if (song == null) {
                showMenuMessage("Lagu ini tidak bisa ditambahkan.")
                return@launch
            }
            addSongToImportedPlaylistInternal(imported, song)
        }
    }

    private suspend fun queueOnlineSongNext(song: OnlineSong) {
        if (isOnlineActive() && onlineIndex >= 0) {
            val queue = activeOnlineQueue().toMutableList()
            val insertAt = (onlineIndex + 1).coerceAtMost(queue.size)
            queue.add(insertAt, song)
            playbackOnline = queue
            queuedNextVideoId = song.videoId
            showMenuMessage("Berikutnya: ${song.title}")
            return
        }
        val resolved = resolveWithCache(song.videoId)
        if (resolved == null) {
            showMenuMessage("Gagal menyiapkan lagu berikutnya.")
            return
        }
        if (controller?.currentMediaItem == null) {
            playOnlineList(listOf(song), 0)
        } else {
            withController { player ->
                player.addMediaItem(
                    (player.currentMediaItemIndex + 1).coerceAtMost(player.mediaItemCount),
                    song.toMediaItem(resolved.url),
                )
            }
            showMenuMessage("Berikutnya: ${song.title}")
        }
    }

    fun playNextSong(song: OnlineSong) {
        viewModelScope.launch { queueOnlineSongNext(song) }
    }

    fun playNextLocalSong(song: Song) {
        if (controller?.currentMediaItem == null) {
            playLocalList(listOf(song), 0)
            return
        }
        withController { player ->
            player.addMediaItem(
                (player.currentMediaItemIndex + 1).coerceAtMost(player.mediaItemCount),
                song.toMediaItem(),
            )
        }
        showMenuMessage("Berikutnya: ${song.title}")
    }

    /** Queues the next song: playlist order when playing a playlist, random otherwise. */
    fun playNextFromMenu() {
        viewModelScope.launch {
            val queue = activeOnlineQueue()
            val index = onlineIndex
            val currentId = nowPlaying?.id?.removePrefix("yt:")
            // Playlists (own or other people's) keep their order; songs started
            // from Home or Search get a shuffled pick instead.
            val candidate = if (queueSequential && queue.isNotEmpty() && index >= 0) {
                queue.getOrNull(index + 1) ?: queue.firstOrNull()
            } else {
                queue.filterIndexed { i, _ -> i != index }
                    .filterNot { it.videoId == currentId }
                    .randomOrNull()
            }
            if (candidate == null) {
                showMenuMessage("Tidak ada lagu yang bisa diputar berikutnya.")
                return@launch
            }
            queueOnlineSongNext(candidate)
        }
    }

    private fun playOnline(index: Int) {
        val queue = activeOnlineQueue()
        val song = queue.getOrNull(index)
        if (song == null) {
            withController { it.pause() }
            return
        }

        recordRecent(song)
        cancelMix(restoreVolume = true)
        onlineIndex = index
        // Show the tapped song immediately, before the stream resolves. Pause
        // the previous track and hold this state until the new media item is
        // installed, otherwise player events snap the UI back to the old song.
        awaitingOnlineSwitch = true
        refreshedMediaId = null
        nowPlaying = NowPlayingInfo(
            id = "yt:${song.videoId}",
            title = song.title,
            artist = song.artist,
            artworkUri = song.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) },
            isLive = false,
            album = song.album,
        )
        isBuffering = true
        withController { it.pause() }
        syncLyrics()
        val token = ++resolveToken
        // Start warming the upcoming songs now, not after this song resolves.
        prefetchNextOnline(index)

        viewModelScope.launch {
            onlineError = null
            try {
                val resolved = resolveWithCache(song.videoId)
                if (token != resolveToken) return@launch

                if (resolved == null) {
                    awaitingOnlineSwitch = false
                    onlineError = "\"${song.title}\" tidak menyediakan stream audio yang bisa diputar"
                    return@launch
                }

                withController { player ->
                    player.setMediaItem(song.toMediaItem(resolved.url))
                    awaitingOnlineSwitch = false
                    player.playbackParameters = androidx.media3.common.PlaybackParameters(settings.playbackSpeed)
                    player.prepare()
                    player.play()
                }
            } catch (e: Exception) {
                if (token == resolveToken) {
                    awaitingOnlineSwitch = false
                    onlineError = e.message ?: "Gagal mengambil stream audio"
                }
            } finally {
                if (token == resolveToken) isResolvingStream = false
            }
        }
        if (cachedResolved(song.videoId) == null) isResolvingStream = true
    }

    private fun isOnlineActive(): Boolean =
        controller?.currentMediaItem?.mediaId?.startsWith("yt:") == true

    // ------------------------------------------------------------------ radio

    fun loadStations() {
        loadStationsInternal(stationsQuery.trim().ifEmpty { null })
    }

    fun reloadStations() {
        loadStationsInternal(stationsQuery.trim().ifEmpty { null })
    }

    fun onStationQueryChange(value: String) {
        stationsQuery = value
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(450)
            loadStationsInternal(value.trim().ifEmpty { null })
        }
    }

    private fun loadStationsInternal(query: String?) {
        stationsJob?.cancel()
        stationsJob = viewModelScope.launch {
            isLoadingStations = true
            radioError = null
            runCatching {
                if (query == null) radioRepository.topStations()
                else radioRepository.searchStations(query)
            }.onSuccess { stations = it }
                .onFailure { radioError = it.message ?: "Gagal memuat stasiun radio" }
            isLoadingStations = false
        }
    }

    // --------------------------------------------------------------- playback

    fun playSongs(index: Int) {
        val list = filteredSongs
        if (index !in list.indices) return
        playLocalList(list, index)
    }

    fun playLocalList(list: List<Song>, index: Int) {
        if (index !in list.indices) return
        cancelMix(restoreVolume = true)
        resolveToken++
        onlineIndex = -1
        playbackOnline = emptyList()
        val song = list[index]
        nowPlaying = NowPlayingInfo(
            id = song.id.toString(),
            title = song.title,
            artist = song.artist,
            artworkUri = song.albumArtUri(),
            isLive = false,
            album = song.album,
        )
        isBuffering = true
        syncLyrics()
        withController { player ->
            player.setMediaItems(list.map { it.toMediaItem() }, index, 0L)
            player.playbackParameters = androidx.media3.common.PlaybackParameters(settings.playbackSpeed)
            player.prepare()
            player.play()
        }
    }

    fun playStation(station: RadioStation) {
        cancelMix(restoreVolume = true)
        resolveToken++
        onlineIndex = -1
        nowPlaying = NowPlayingInfo(
            id = "radio:${station.uuid}",
            title = station.name,
            artist = station.country.ifBlank { "Radio online" },
            artworkUri = station.favicon?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) },
            isLive = true,
        )
        isBuffering = true
        withController { player ->
            player.setMediaItem(station.toMediaItem())
            player.playbackParameters = androidx.media3.common.PlaybackParameters(settings.playbackSpeed)
            player.prepare()
            player.play()
        }
    }

    fun togglePlayPause() = withController { player ->
        if (player.isPlaying) {
            if (mixJob?.isActive == true) cancelMix(restoreVolume = true)
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            player.play()
        }
    }

    /** Stops playback and closes the current song (swipe-down on mini player). */
    fun closeCurrentSong() {
        cancelMix(restoreVolume = true)
        resolveToken++
        onlineIndex = -1
        playbackOnline = emptyList()
        lastSeenMediaId = null
        mixForMediaId = null
        lyricsJob?.cancel()
        nowPlaying = null
        isPlaying = false
        positionMs = 0L
        durationMs = 0L
        lyrics = null
        lyricsError = null
        lyricsLoading = false
        withController { player ->
            player.stop()
            player.clearMediaItems()
        }
    }

    fun next() {
        if (isOnlineActive() && onlineIndex >= 0) {
            playOnline(nextQueueIndex(activeOnlineQueue()))
        } else {
            withController { it.seekToNextMediaItem() }
        }
    }

    fun previous() {
        if (isOnlineActive() && onlineIndex > 0) {
            playOnline(onlineIndex - 1)
        } else {
            withController { it.seekToPreviousMediaItem() }
        }
    }

    fun seekTo(position: Long) {
        if (mixJob?.isActive == true) cancelMix(restoreVolume = true)
        withController { it.seekTo(position.coerceAtLeast(0L)) }
    }

    fun toggleShuffle() = withController { player ->
        player.shuffleModeEnabled = !player.shuffleModeEnabled
    }

    fun cycleRepeat() = withController { player ->
        player.repeatMode = when (player.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun refreshProgress() {
        val player = controller ?: return
        if (player.isPlaying) accumulateListeningSeconds() else statsLastTickAt = 0L
        isPlaying = player.isPlaying
        positionMs = player.currentPosition.coerceAtLeast(0L)
        val duration = player.duration
        durationMs = if (duration > 0L && duration != C.TIME_UNSET) duration else 0L
        maybeStartMixing()
    }

    fun progressFraction(): Float {
        val duration = durationMs
        if (duration <= 0L) return 0f
        return (positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    }

    // ----------------------------------------------------------------- mixing

    private sealed interface MixCandidate {
        val mediaId: String
    }

    private data class MixOnline(val index: Int, val song: OnlineSong) : MixCandidate {
        override val mediaId: String = "yt:${song.videoId}"
    }

    private data class MixLocal(val song: Song) : MixCandidate {
        override val mediaId: String = song.id.toString()
    }

    private fun mixTokens(text: String): Set<String> =
        text.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length > 2 }
            .toSet()

    private fun mixScore(
        title: String,
        artist: String,
        album: String?,
        current: NowPlayingInfo,
        currentArtistTokens: Set<String>,
        currentTitleTokens: Set<String>,
    ): Int {
        var score = 0
        val artistTokens = mixTokens(artist)
        score += artistTokens.intersect(currentArtistTokens).size * 30
        if (artist.isNotBlank() && artist.equals(current.artist, ignoreCase = true)) score += 50
        if (!album.isNullOrBlank() && album.equals(current.album, ignoreCase = true)) score += 25
        score += mixTokens(title).intersect(currentTitleTokens).size * 8
        return score
    }

    /**
     * Algorithmic random pick: score the online queue by artist/album/title
     * kinship, then draw weighted-random from the top candidates —
     * deliberately not the sequential order. Local files are never picked.
     */
    private fun pickMixCandidate(exclude: Set<String> = emptySet()): MixCandidate? {
        val current = nowPlaying ?: return null
        val currentArtistTokens = mixTokens(current.artist)
        val currentTitleTokens = mixTokens(current.title)

        val scored = mutableListOf<Pair<MixCandidate, Int>>()
        activeOnlineQueue().forEachIndexed { index, song ->
            val id = "yt:${song.videoId}"
            if (id != current.id && id !in mixHistory && id !in exclude) {
                scored.add(
                    MixOnline(index, song) to mixScore(
                        song.title, song.artist, song.album,
                        current, currentArtistTokens, currentTitleTokens,
                    ),
                )
            }
        }
        // Mixing never pulls from local files — online queue candidates only.
        if (scored.isEmpty()) return null

        val top = scored.sortedByDescending { it.second }.take(5)
        val weights = top.map { maxOf(5, it.second) }
        var roll = Random.nextInt(weights.sum().coerceAtLeast(1))
        for ((candidate, _) in top) {
            roll -= weights[top.indexOfFirst { it.first == candidate }]
            if (roll < 0) return candidate
        }
        return top.first().first
    }

    private fun maybeStartMixing() {
        if (!settings.mixingEnabled) return
        if (queueSequential) return
        if (mixJob?.isActive == true) return
        val info = nowPlaying ?: return
        if (info.isLive || mixForMediaId == info.id) return
        val player = controller ?: return
        if (!player.isPlaying) return
        if (player.repeatMode == Player.REPEAT_MODE_ONE) return
        val dur = player.duration
        if (dur <= 0L || dur == C.TIME_UNSET || dur <= 30_000L) return
        val remaining = dur - player.currentPosition
        if (remaining in 1L..18_000L) {
            startMixTransition(info)
        }
    }

    private fun mixPlayer(): ExoPlayer {
        mixPlayer?.let { return it }
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36",
            )
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(30_000)
        val resolving = ResolvingDataSource.Factory(httpFactory) { dataSpec ->
            val headers = StreamHeaders.forUrl(dataSpec.uri.toString())
            if (headers.isEmpty()) dataSpec else dataSpec.withRequestHeaders(headers)
        }
        val player = ExoPlayer.Builder(appContext)
            .setMediaSourceFactory(DefaultMediaSourceFactory(resolving))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                /* handleAudioFocus = */ false,
            )
            .setHandleAudioBecomingNoisy(false)
            .build()
        player.volume = 0f
        mixPlayer = player
        return player
    }

    private fun cancelMix(restoreVolume: Boolean) {
        mixJob?.cancel()
        mixJob = null
        mixingActive = false
        mixSwapping = false
        mixExpectedNextId = null
        mixPlayer?.let { second ->
            runCatching {
                second.stop()
                second.clearMediaItems()
                second.volume = 1f
            }
        }
        // Drop the preloaded next item if it has not been swapped to yet.
        runCatching {
            val player = controller
            if (player != null && player.currentMediaItemIndex == 0 && player.mediaItemCount > 1) {
                player.removeMediaItem(1)
            }
        }
        if (restoreVolume) {
            runCatching { controller?.volume = 1f }
        }
    }

    private fun startMixTransition(info: NowPlayingInfo) {
        mixForMediaId = info.id
        mixingActive = true
        val trackId = info.id

        mixJob = viewModelScope.launch {
            try {
                // Resolve the next song (a few attempts for online streams).
                var candidate = pickMixCandidate()
                var nextItem: MediaItem? = null
                var nextOnlineIndex = -1
                var attempts = 0
                while (candidate != null && nextItem == null && attempts < 3) {
                    attempts++
                    when (candidate) {
                        is MixLocal -> nextItem = candidate.song.toMediaItem()
                        is MixOnline -> {
                            val resolved = resolveWithCache(candidate.song.videoId)
                            if (resolved != null) {
                                nextItem = candidate.song.toMediaItem(resolved.url)
                                nextOnlineIndex = candidate.index
                            } else {
                                candidate = pickMixCandidate(exclude = setOf(candidate.mediaId))
                            }
                        }
                    }
                }
                val item = nextItem
                if (item == null || nowPlaying?.id != trackId) {
                    Log.d("MMusicMix", "aborted: no next item or track changed")
                    cancelMix(restoreVolume = true)
                    return@launch
                }

                Log.d("MMusicMix", "crossfade into ${item.mediaId}")
                val second = mixPlayer()
                second.stop()
                second.clearMediaItems()
                second.setMediaItem(item)
                second.volume = 0f
                second.prepare()
                second.play()

                // Preload the next song into the main player's timeline so
                // it is already buffered at swap time — no prepare gap.
                mixExpectedNextId = item.mediaId
                mixSwapping = true
                withController { player ->
                    if (player.currentMediaItemIndex == 0 && player.mediaItemCount == 1) {
                        player.addMediaItem(item)
                        player.prepare()
                    }
                }

                // Ramp volumes over whatever is left of the 18s window.
                val fadeMs = ((controller?.duration ?: 0L) -
                    (controller?.currentPosition ?: 0L)).coerceIn(3_000L, 18_000L)
                val fadeStart = System.currentTimeMillis()
                while (isActive) {
                    val progress = ((System.currentTimeMillis() - fadeStart).toFloat() / fadeMs)
                        .coerceIn(0f, 1f)
                    second.volume = progress
                    runCatching { controller?.volume = 1f - progress }
                    if (progress >= 1f) break
                    val nid = nowPlaying?.id
                    if (nid != trackId && nid != mixExpectedNextId) {
                        cancelMix(restoreVolume = true)
                        return@launch
                    }
                    delay(200)
                }

                // From here the main player may auto-advance into the
                // preloaded next item; don't let that look like a manual
                // track change to the sync logic.
                mixSwapping = true

                // Wait for the main track to finish (or be seeked away).
                // mixSwapping is already true so the auto-advance into the
                // preloaded item is not mistaken for a manual track change.
                while (isActive) {
                    val player = controller ?: break
                    if (player.currentMediaItemIndex > 0 ||
                        player.playbackState == Player.STATE_ENDED
                    ) {
                        break
                    }
                    val dur = player.duration
                    val posNow = player.currentPosition
                    if (dur > 0L && dur != C.TIME_UNSET) {
                        if (posNow >= dur - 250L) break
                        if (dur - posNow > 30_000L) {
                            Log.d("MMusicMix", "aborted: seeked away")
                            cancelMix(restoreVolume = true)
                            return@launch
                        }
                    }
                    val nid2 = nowPlaying?.id
                    if (nid2 != trackId && nid2 != mixExpectedNextId) {
                        cancelMix(restoreVolume = true)
                        return@launch
                    }
                    delay(150)
                }

                // Swap seamlessly: the next song is already in the main
                // timeline (buffered), so just jump to it at the second
                // player's position and restore full volume.
                val swapPosition = second.currentPosition.coerceAtLeast(0L)
                runCatching {
                    second.stop()
                    second.clearMediaItems()
                    second.volume = 1f
                }
                withController { player ->
                    if (player.mediaItemCount > 1) {
                        if (player.currentMediaItemIndex == 0) {
                            player.seekToNextMediaItem()
                        }
                        player.seekTo(swapPosition)
                        player.removeMediaItem(0)
                    } else {
                        player.setMediaItem(item)
                        player.seekTo(swapPosition)
                        player.prepare()
                    }
                    player.volume = 1f
                    player.play()
                }
                if (nextOnlineIndex >= 0) onlineIndex = nextOnlineIndex else onlineIndex = -1
                Log.d("MMusicMix", "swapped to ${item.mediaId} at $swapPosition ms")
                mixingActive = false
                mixSwapping = false
                mixExpectedNextId = null
                mixForMediaId = null
                mixJob = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("MMusicMix", "crossfade failed", e)
                cancelMix(restoreVolume = true)
            }
        }
    }

    // ----------------------------------------------------------------- lyrics

    /** Position estimated locally by the controller, polled per frame for smooth karaoke. */
    fun livePositionMs(): Long {
        val player = controller ?: return positionMs
        val live = runCatching { player.currentPosition }.getOrDefault(positionMs)
        return if (live >= 0L) live else positionMs
    }

    fun retryLyrics() {
        val info = nowPlaying ?: return
        fetchLyrics(info)
    }

    private fun syncLyrics() {
        val info = nowPlaying
        if (info == null || info.isLive) {
            lyricsJob?.cancel()
            lyricsMediaId = null
            lyrics = null
            lyricsError = null
            lyricsLoading = false
            return
        }
        if (info.id == lyricsMediaId) {
            // BetterLyrics' cache key includes the exact duration. The first sync
            // often happens before the player reports a duration (or after a
            // session restore with an empty online list), so retry once we know it.
            if (!lyricsLoading && lyricsFetchedWithDurationMs <= 0L && knownDurationMs(info) > 0L) {
                fetchLyrics(info)
            }
            return
        }
        fetchLyrics(info)
    }

    private fun fetchLyrics(info: NowPlayingInfo) {
        lyricsJob?.cancel()
        lyricsMediaId = info.id
        lyrics = null
        lyricsError = null
        lyricsLoading = true

        val videoId = info.id.takeIf { it.startsWith("yt:") }?.removePrefix("yt:")
        val duration = knownDurationMs(info)
        lyricsFetchedWithDurationMs = duration
        val album = info.album ?: knownAlbum(info)
        val title = info.title
        val artist = info.artist

        lyricsJob = viewModelScope.launch {
            val result = runCatching {
                lyricsRepository.fetch(
                    title = title,
                    artist = artist,
                    durationMs = duration,
                    album = album,
                    videoId = videoId,
                    preferredSource = settings.lyricsSource,
                )
            }
            if (info.id != lyricsMediaId) return@launch

            var found = result.getOrNull()
            // Nothing from the regular providers: ask YouTube Music for the
            // exact video, so the song still gets its official lyrics.
            if (found == null && videoId != null) {
                found = runCatching { youTubeRepository.youTubeMusicLyrics(videoId) }
                    .getOrNull()
            }
            if (info.id != lyricsMediaId) return@launch

            lyrics = found
            lyricsError = when {
                found != null -> null
                result.isFailure ->
                    result.exceptionOrNull()?.message ?: "Gagal memuat lirik"
                else -> "Lirik belum tersedia untuk lagu ini"
            }
            android.util.Log.d(
                "MMusicLyrics",
                "\"$title\" / \"$artist\" / \"$album\" -> provider=${found?.provider} " +
                    "synced=${found?.synced} lines=${found?.lines?.size ?: 0} " +
                    "words=${found?.lines?.sumOf { it.words.size } ?: 0}",
            )
            lyricsLoading = false
        }
    }

    private fun onlineSongFor(info: NowPlayingInfo): OnlineSong? {
        val videoId = info.id.removePrefix("yt:")
        val queue = activeOnlineQueue()
        return queue.firstOrNull { it.videoId == videoId }
            ?: queue.getOrNull(onlineIndex)
            ?: onlineSongs.firstOrNull { it.videoId == videoId }
    }

    private fun knownDurationMs(info: NowPlayingInfo): Long {
        if (durationMs > 0L) return durationMs
        if (info.id.startsWith("yt:")) {
            return onlineSongFor(info)
                ?.durationSeconds
                ?.toLong()
                ?.times(1_000L)
                ?: 0L
        }
        return songs.firstOrNull { it.id.toString() == info.id }?.durationMs ?: 0L
    }

    private fun knownAlbum(info: NowPlayingInfo): String? {
        if (info.id.startsWith("yt:")) {
            return onlineSongFor(info)?.album
        }
        return songs.firstOrNull { it.id.toString() == info.id }?.album?.takeIf { it.isNotBlank() }
    }

    private fun withController(action: (MediaController) -> Unit) {
        val player = controller
        if (player != null) action(player) else pendingAction = action
    }

    // -------------------------------------------------------------- controller

    private fun connectController() {
        // Mark the playback service as "started" (not just bound) so it and
        // its foreground notification survive the UI going away / the task
        // being swiped from recents while music keeps playing.
        runCatching {
            appContext.startService(
                Intent(appContext, PlaybackService::class.java)
            )
        }
        val token = SessionToken(
            appContext,
            ComponentName(appContext, PlaybackService::class.java),
        )
        val future = MediaController.Builder(appContext, token).buildAsync()
        controllerFuture = future

        future.addListener({
            runCatching { future.get() }.onSuccess { player ->
                controller = player
                player.addListener(playerListener)
                pendingAction?.let { action ->
                    pendingAction = null
                    action(player)
                }
                syncPlayerState()
            }
        }, ContextCompat.getMainExecutor(appContext))
    }

    private fun syncPlayerState() {
        val player = controller ?: return

        isPlaying = player.isPlaying
        isBuffering = player.playbackState == Player.STATE_BUFFERING
        positionMs = player.currentPosition.coerceAtLeast(0L)
        val duration = player.duration
        durationMs = if (duration > 0L && duration != C.TIME_UNSET) duration else 0L
        shuffleEnabled = player.shuffleModeEnabled
        repeatMode = player.repeatMode

        val item = player.currentMediaItem
        val expectedId = nowPlaying?.id
        if (awaitingOnlineSwitch && expectedId != null && item?.mediaId != expectedId) {
            // The previous song is still loaded while the new stream resolves.
            // Keep showing the tapped song instead of snapping back to the old
            // one via player events (position ticks, pause, buffering, ...).
            isPlaying = false
            isBuffering = true
            positionMs = 0L
            durationMs = 0L
        } else {
            awaitingOnlineSwitch = false
            nowPlaying = item?.let {
                val metadata = it.mediaMetadata
                NowPlayingInfo(
                    id = it.mediaId,
                    title = metadata.title?.toString()?.ifBlank { "Tanpa judul" } ?: "Tanpa judul",
                    artist = metadata.artist?.toString().orEmpty(),
                    artworkUri = metadata.artworkUri,
                    isLive = it.mediaId.startsWith("radio:") || player.isCurrentMediaItemLive,
                    album = metadata.albumTitle?.toString()?.takeIf { value -> value.isNotBlank() },
                )
            }

            if (nowPlaying == null) {
                positionMs = 0L
                durationMs = 0L
            }
        }

        // Track changed outside a mix swap: abandon any pending crossfade.
        // (The preloaded next item auto-advancing is our own doing, not manual.)
        val currentId = nowPlaying?.id
        if (currentId != null && currentId != lastSeenMediaId) {
            val previousId = lastSeenMediaId
            lastSeenMediaId = currentId
            if (previousId != null && mixForMediaId == previousId && !mixSwapping &&
                currentId != mixExpectedNextId
            ) {
                cancelMix(restoreVolume = true)
                mixForMediaId = null
            }
            mixHistory.addLast(currentId)
            while (mixHistory.size > 12) mixHistory.removeFirst()
            nowPlaying?.let { recordStatPlay(it.id, it.title, it.artist) }
        }

        syncLyrics()
    }

    override fun onCleared() {
        runCatching { appContext.unregisterReceiver(downloadReceiver) }
        cancelMix(restoreVolume = false)
        mixPlayer?.release()
        mixPlayer = null
        controller?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controller = null
        youTubeRepository.close()
        lyricsRepository.close()
        super.onCleared()
    }

    /** "838.396 x ditonton" / "1,2 jt x ditonton" -> approximate count. */
    private fun parseViewCount(text: String?): Long? {
        val raw = text?.lowercase()?.replace("x ditonton", "")?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val multiplier = when {
            raw.contains("mld") -> 1_000_000_000.0
            raw.contains("jt") -> 1_000_000.0
            raw.contains("rb") -> 1_000.0
            else -> 1.0
        }
        val number = raw.replace(Regex("[^0-9.,]"), "")
            .replace(".", "")
            .replace(",", ".")
            .toDoubleOrNull() ?: return null
        return (number * multiplier).toLong()
    }

    /** "3 hari yang lalu" / "2 months ago" -> age in days. */
    private fun parseAgeDays(text: String?): Double? {

        val raw = text?.lowercase().orEmpty()
        val amount = Regex("(\\d+)").find(raw)?.groupValues?.get(1)?.toDoubleOrNull()
            ?: return null
        return when {
            raw.contains("detik") || raw.contains("second") -> amount / 86400.0
            raw.contains("menit") || raw.contains("minute") -> amount / 1440.0
            raw.contains("jam") || raw.contains("hour") -> amount / 24.0
            raw.contains("minggu") || raw.contains("week") -> amount * 7.0
            raw.contains("bulan") || raw.contains("month") -> amount * 30.0
            raw.contains("tahun") || raw.contains("year") -> amount * 365.0
            else -> amount
        }
    }

}

/** How long a resolved stream URL stays usable (inside its signed lifetime). */
private const val RESOLVED_CACHE_TTL_MS = 2L * 60 * 60 * 1000

/** Maximum resolved URLs kept in memory / on disk. */
private const val MAX_RESOLVED_CACHE = 100

/** How many upcoming tracks are resolved ahead of the playing song. */
private const val PREFETCH_AHEAD_SONGS = 5

/** Songs warmed as soon as a list (artist/search/playlist) is opened. */
private const val PREFETCH_WARM_SONGS = 5
