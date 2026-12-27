package com.mmusic.data.lyrics

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Lyrics sources ported from Metrolist, in Metrolist's priority order:
 *  1. BetterLyrics (lyrics-api.boidu.dev) — Apple-style TTML with word timings.
 *  2. Unison (unison.boidu.dev) — exact videoId match, then metadata search.
 *  3. Limusic (lyrics.limusic.app) — exact videoId, word timings.
 *  4. SimpMusic (api-lyrics.simpmusic.org) — exact videoId, word-synced LRC.
 *  5. LRCLIB (lrclib.net) — line-synced fallback.
 *
 * BetterLyrics caches by "{song} {artist} {album} {duration}s", so album and
 * duration must always be sent or the request misses the cache and returns 401
 * when the server enforces API keys. Metrolist sends the raw YouTube Music
 * metadata, so we try that first and only then the cleaned-up variant.
 */
class LyricsRepository {

    private val client = HttpClient(OkHttp) {
        engine {
            config {
                connectTimeout(15, TimeUnit.SECONDS)
                readTimeout(30, TimeUnit.SECONDS)
                retryOnConnectionFailure(true)
            }
        }
    }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun fetch(
        title: String,
        artist: String,
        durationMs: Long,
        album: String? = null,
        videoId: String? = null,
        preferredSource: String = "Otomatis",
    ): Lyrics? = withContext(Dispatchers.IO) {
        val rawTitle = title.trim()
        val rawArtist = artist.trim()
        val cleanT = cleanTitle(rawTitle)
        val cleanA = cleanArtist(rawArtist)
        if (cleanT.isBlank()) return@withContext null

        val durationSec = durationMs.takeIf { it > 0L }?.div(1000L)
        val cleanAlbum = album?.trim()?.takeIf { it.isNotEmpty() }

        // Prefer word-timed lyrics (karaoke) like Metrolist's AUTO mode: some
        // BetterLyrics entries are line-level only, while Unison/Limusic carry
        // word timings for the same song. Keep the first line-only result as
        // fallback and only return it if no provider has word timings.
        var fallback: Lyrics? = null
        fun consider(source: String, result: Lyrics?): Lyrics? {
            logAttempt(source, result)
            if (result == null) return null
            if (result.hasWordTiming) return result
            if (fallback == null) fallback = result
            return null
        }

        // User-picked source first (Tampilan > Sumber lirik); falls through to
        // the full priority chain below when that source has nothing.
        when (preferredSource) {
            "Unison" -> unison(cleanT, cleanA, cleanAlbum, durationSec, videoId)?.let { return@withContext it }
            "Limusic" -> limusic(videoId)?.let { return@withContext it }
            "SimpMusic" -> simpMusic(videoId, durationSec)?.let { return@withContext it }
            "LRCLIB" -> lrcLib(cleanT, cleanA, cleanAlbum, durationSec)?.let { return@withContext it }
            "BetterLyrics" -> betterLyrics(cleanT, cleanA, cleanAlbum, durationSec)?.let { return@withContext it }
        }

        // ---------------------------------------------------------- BetterLyrics
        val metadataCandidates = buildList {
            add(rawTitle to rawArtist)
            if (cleanT != rawTitle || cleanA != rawArtist) add(cleanT to cleanA)
        }
        for ((candidateTitle, candidateArtist) in metadataCandidates) {
            val lyrics = betterLyrics(candidateTitle, candidateArtist, cleanAlbum, durationSec)
            consider(
                "betterLyrics(\"$candidateTitle\" / \"$candidateArtist\" / \"$cleanAlbum\" / ${durationSec}s)",
                lyrics,
            )?.let { return@withContext it }
        }
        if (cleanAlbum != null) {
            val lyrics = betterLyrics(cleanT, cleanA, null, durationSec)
            consider("betterLyrics(no album)", lyrics)?.let { return@withContext it }
        }

        // --------------------------------------------------------------- Unison
        consider("unison", unison(cleanT, cleanA, cleanAlbum, durationSec, videoId))
            ?.let { return@withContext it }

        // -------------------------------------------------------------- Limusic
        consider("limusic", limusic(videoId))?.let { return@withContext it }

        // ------------------------------------------------------------ SimpMusic
        consider("simpMusic", simpMusic(videoId, durationSec))?.let { return@withContext it }

        // --------------------------------------------------------------- LRCLIB
        fallback?.let { return@withContext it }
        val fromLrcLib = lrcLib(cleanT, cleanA, cleanAlbum, durationSec)
        logAttempt("lrclib", fromLrcLib)
        fromLrcLib
    }

    // ----------------------------------------------------------- providers

    private suspend fun betterLyrics(
        title: String,
        artist: String,
        album: String?,
        durationSec: Long?,
    ): Lyrics? {
        // BetterLyrics serves pre-cached entries without an API key, and its
        // cache key grows with every parameter sent: popular songs are cached
        // under title+artist alone, so try the leanest combo first, then
        // fuller ones (album/duration), mirroring the combos the cache holds.
        val combos = buildList {
            add(linkedMapOf("s" to title, "a" to artist))
            if (!album.isNullOrBlank() && durationSec != null && durationSec > 0L) {
                add(linkedMapOf("s" to title, "a" to artist, "al" to album, "d" to durationSec.toString()))
            }
            if (durationSec != null && durationSec > 0L) {
                add(linkedMapOf("s" to title, "a" to artist, "d" to durationSec.toString()))
            }
            if (!album.isNullOrBlank()) {
                add(linkedMapOf("s" to title, "a" to artist, "al" to album))
            }
        }
        for (params in combos) {
            val lyrics = runCatching {
                val body = getJson("https://api.betterlyrics.org/getLyrics", params) ?: return@runCatching null
                val ttml = json.decodeFromString<BetterLyricsResponse>(body).ttml ?: return@runCatching null
                parseTtml(ttml, "BetterLyrics")
            }.getOrNull()
            if (lyrics != null) return lyrics
        }
        return null
    }

    private suspend fun unison(
        title: String,
        artist: String,
        album: String?,
        durationSec: Long?,
        videoId: String?,
    ): Lyrics? {
        // Same order as Metrolist: exact video match first, then metadata search.
        if (!videoId.isNullOrBlank()) {
            fetchUnison(linkedMapOf("v" to videoId))?.let { return it }
        }

        val params = linkedMapOf("song" to title)
        if (artist.isNotBlank()) params["artist"] = artist
        album?.let { params["album"] = it }
        durationSec?.takeIf { it > 0L }?.let { params["duration"] = it.toString() }
        return fetchUnison(params)
    }

    private suspend fun fetchUnison(params: Map<String, String>): Lyrics? = runCatching {
        val body = getJson("https://unison.boidu.dev/lyrics", params) ?: return@runCatching null
        val response = json.decodeFromString<UnisonResponse>(body)
        if (!response.success) return@runCatching null
        val data = response.data ?: return@runCatching null
        val payload = data.lyrics?.takeIf { it.isNotBlank() } ?: return@runCatching null

        when (data.format?.lowercase()) {
            "ttml" -> parseTtml(payload, "Unison")
            "lrc" -> parseLrc(payload, "Unison")
            else -> parsePlain(payload, "Unison")
        }
    }.getOrNull()

    private suspend fun limusic(videoId: String?): Lyrics? {
        if (videoId.isNullOrBlank() || !videoIdPattern.matches(videoId)) return null
        return runCatching {
            val response = client.get("https://lyrics.limusic.app/v1/lyrics/$videoId") {
                header("User-Agent", USER_AGENT)
            }
            if (!response.status.isSuccess()) return@runCatching null
            val result = json.decodeFromString<LimusicResponse>(response.bodyAsText())
            if (result.videoId != videoId || result.instrumental || result.lines.isEmpty()) {
                return@runCatching null
            }

            val lines = result.lines.mapNotNull { line ->
                val words = line.words.orEmpty()
                val start = line.start ?: words.minOfOrNull { it.start }
                val end = line.end ?: words.maxOfOrNull { it.end }
                if (start == null || line.text.isBlank()) return@mapNotNull null
                val lead = words.filter { !it.bg }
                val usable = lead.ifEmpty { words }
                LyricLine(
                    timeMs = start,
                    endMs = end,
                    text = line.text,
                    words = usable.map {
                        LyricWord(
                            text = it.text.trim(),
                            startMs = it.start,
                            endMs = it.end,
                            hasTrailingSpace = false,
                        )
                    }.filter { it.text.isNotEmpty() },
                )
            }.sortedBy { it.timeMs }
            if (lines.isEmpty()) null else Lyrics(lines, synced = true, provider = "Limusic")
        }.getOrNull()
    }

    private suspend fun simpMusic(videoId: String?, durationSec: Long?): Lyrics? {
        if (videoId.isNullOrBlank() || !videoIdPattern.matches(videoId)) return null
        return runCatching {
            val response = client.get("https://api-lyrics.simpmusic.org/v1/$videoId") {
                header("User-Agent", "SimpMusicLyrics/1.0")
                header("Accept", "application/json")
            }
            if (!response.status.isSuccess()) return@runCatching null
            val root = json.decodeFromString<SimpMusicResponse>(response.bodyAsText())
            if (root.type != "success" || root.data.isEmpty()) return@runCatching null

            val best = if (durationSec != null && durationSec > 0) {
                root.data.minByOrNull {
                    abs((it.durationSeconds ?: 0) - durationSec.toInt())
                }
            } else {
                root.data.firstOrNull()
            } ?: return@runCatching null

            val payload = best.richSyncLyrics?.takeIf { it.isNotBlank() }
                ?: best.syncedLyrics?.takeIf { it.isNotBlank() }
                ?: return@runCatching null
            parseLrc(payload.removeNoobSyncCredit(), "SimpMusic")
        }.getOrNull()
    }

    private suspend fun lrcLib(
        title: String,
        artist: String,
        album: String?,
        durationSec: Long?,
    ): Lyrics? = runCatching {
        val params = linkedMapOf("track_name" to title)
        if (artist.isNotBlank()) params["artist_name"] = artist
        album?.let { params["album_name"] = it }
        durationSec?.takeIf { it > 0L }?.let { params["duration"] = it.toString() }

        var body = getJson("https://lrclib.net/api/search", params)
        if (body == null) {
            val exact = linkedMapOf("track_name" to title, "artist_name" to artist)
            album?.let { exact["album_name"] = it }
            durationSec?.takeIf { it > 0L }?.let { exact["duration"] = it.toString() }
            body = getJson("https://lrclib.net/api/get", exact)
        }
        if (body == null) return@runCatching null

        val trimmed = body.trim()
        if (trimmed.startsWith("[")) {
            val results = runCatching {
                json.decodeFromString<List<LrcLibSearchItem>>(trimmed)
            }.getOrNull().orEmpty()
            val candidates = results.filter { it.instrumental != true }
            val best = candidates.firstOrNull { item ->
                !item.syncedLyrics.isNullOrBlank() && durationClose(item.duration, durationSec)
            } ?: candidates.firstOrNull { !it.syncedLyrics.isNullOrBlank() }
                ?: candidates.firstOrNull { item ->
                    !item.plainLyrics.isNullOrBlank() && durationClose(item.duration, durationSec)
                }
                ?: candidates.firstOrNull { !it.plainLyrics.isNullOrBlank() }
                ?: return@runCatching null
            buildLrcLibLyrics(best)
        } else {
            buildLrcLibLyrics(json.decodeFromString<LrcLibResponse>(trimmed).toSearchItem())
        }
    }.getOrNull()

    private fun durationClose(candidate: Float?, expected: Long?): Boolean {
        if (candidate == null || expected == null || expected <= 0L) return true
        return abs(candidate - expected.toFloat()) <= 10f
    }

    private fun buildLrcLibLyrics(item: LrcLibSearchItem): Lyrics? {
        if (item.instrumental == true) {
            return Lyrics(
                lines = listOf(LyricLine(timeMs = -1L, endMs = null, text = "♪ Instrumental ♪")),
                synced = false,
                provider = "LRCLIB",
            )
        }
        item.syncedLyrics?.takeIf { it.isNotBlank() }?.let { return parseLrc(it, "LRCLIB") }
        item.plainLyrics?.takeIf { it.isNotBlank() }?.let { return parsePlain(it, "LRCLIB") }
        return null
    }

    private suspend fun getJson(url: String, params: Map<String, String>): String? {
        val response = client.get(url) {
            params.forEach { (key, value) -> parameter(key, value) }
            header("Accept", "application/json")
            header("User-Agent", USER_AGENT)
        }
        if (!response.status.isSuccess()) return null
        return response.bodyAsText().takeIf { it.isNotBlank() }
    }

    // ------------------------------------------------------------ helpers

    private fun cleanTitle(raw: String): String {
        var value = raw.trim()
        value = value.replace(
            Regex(
                """\s*[\(\[](official\s*(music\s*)?(video|audio)|lyrics?|audio|video|visualizer|mv|m/v|remaster(ed)?|live|hd|hq|color\s*coded)[^)\]]*[\)\]]""",
                RegexOption.IGNORE_CASE,
            ),
            "",
        )
        value = value.replace(Regex("""\s*-\s*topic$""", RegexOption.IGNORE_CASE), "")
        value = value.replace(Regex("""\s+"""), " ")
        return value.trim()
    }

    private fun cleanArtist(raw: String): String {
        var value = raw.trim()
        value = value.replace(Regex("""\s*-\s*topic$""", RegexOption.IGNORE_CASE), "")
        value = value.replace(Regex("""\s*[\(\[].*?[\)\]]"""), "")
        return value.trim()
    }

    private fun String.removeNoobSyncCredit(): String =
        lines()
            .filterNot { line ->
                line
                    .trim()
                    .replace(Regex("""^(?:\[\d{1,2}:\d{2}\.\d{2,3}])+"""), "")
                    .trim()
                    .equals("Synced by Noob.exe", ignoreCase = true)
            }.joinToString("\n")
            .trim()

    private fun logAttempt(attempt: String, lyrics: Lyrics?) {
        val detail = if (lyrics == null) {
            "miss"
        } else {
            "${lyrics.provider}:${lyrics.lines.size} lines/${lyrics.lines.sumOf { it.words.size }} words"
        }
        android.util.Log.d("MMusicLyrics", "$attempt = $detail")
    }

    fun close() {
        runCatching { client.close() }
    }

    @Serializable
    private data class BetterLyricsResponse(val ttml: String? = null)

    @Serializable
    private data class UnisonResponse(
        val success: Boolean = false,
        val data: UnisonData? = null,
    )

    @Serializable
    private data class UnisonData(
        val lyrics: String? = null,
        val format: String? = null,
    )

    @Serializable
    private data class LimusicResponse(
        @SerialName("video_id") val videoId: String,
        val instrumental: Boolean = false,
        val lines: List<LimusicLine> = emptyList(),
    )

    @Serializable
    private data class LimusicLine(
        val text: String,
        @SerialName("time_ms") val start: Long? = null,
        @SerialName("end_time_ms") val end: Long? = null,
        val words: List<LimusicWord>? = null,
    )

    @Serializable
    private data class LimusicWord(
        val text: String,
        @SerialName("start_ms") val start: Long,
        @SerialName("end_ms") val end: Long,
        val bg: Boolean = false,
    )

    @Serializable
    private data class SimpMusicResponse(
        val type: String? = null,
        val data: List<SimpMusicTrack> = emptyList(),
    )

    @Serializable
    private data class SimpMusicTrack(
        val durationSeconds: Int? = null,
        val richSyncLyrics: String? = null,
        val syncedLyrics: String? = null,
    )

    @Serializable
    private data class LrcLibResponse(
        val duration: Float? = null,
        val syncedLyrics: String? = null,
        val plainLyrics: String? = null,
        val instrumental: Boolean? = null,
    ) {
        fun toSearchItem() = LrcLibSearchItem(duration, syncedLyrics, plainLyrics, instrumental)
    }

    @Serializable
    private data class LrcLibSearchItem(
        val duration: Float? = null,
        val syncedLyrics: String? = null,
        val plainLyrics: String? = null,
        val instrumental: Boolean? = null,
    )

    private companion object {
        const val USER_AGENT = "M-Music/1.0 (Android; lyrics)"
        val videoIdPattern = Regex("[A-Za-z0-9_-]{11}")
    }
}
