package com.mmusic.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** One track read from an external playlist, before YouTube matching. */
data class SourceTrack(val title: String, val artist: String, val durationSeconds: Int? = null)

enum class PlaylistSource(val label: String) {
    SPOTIFY("Spotify"), YOUTUBE("YouTube"), APPLE("Apple Music")
}

data class ImportResult(
    val source: PlaylistSource,
    val title: String,
    val songs: List<OnlineSong>,
    val totalTracks: Int,
    val unmatched: Int,
)

/**
 * Imports a public playlist shared from Spotify / YouTube / Apple Music and
 * matches every track to the best YouTube Music result.
 *
 * Matching is scored (title + artist token overlap, duration closeness,
 * penalties for live/cover/karaoke versions) rather than taking the first hit,
 * so the chosen video is the studio recording in almost every case. It cannot
 * be literally 100% for every public link: private playlists and playlists
 * whose pages block scraping return an error instead of a wrong playlist.
 */
class PlaylistImporter(private val youTube: YouTubeMusicRepository) {

    fun detectSource(url: String): PlaylistSource = when {
        url.contains("spotify.com") || url.startsWith("spotify:") -> PlaylistSource.SPOTIFY
        url.contains("music.apple.com") || url.contains("music.apple.com") -> PlaylistSource.APPLE
        url.contains("youtube.com") || url.contains("youtu.be") -> PlaylistSource.YOUTUBE
        else -> PlaylistSource.YOUTUBE
    }

    suspend fun import(url: String, onProgress: (Int, Int) -> Unit = { _, _ -> }): ImportResult {
        val source = detectSource(url.trim())
        val tracks: List<SourceTrack>
        val playlistTitle: String
        when (source) {
            PlaylistSource.YOUTUBE -> {
                val id = youtubePlaylistId(url)
                    ?: throw IllegalArgumentException("Link YouTube tidak berisi ID playlist.")
                val songs = youTube.playlistSongs(id)
                if (songs.isEmpty()) throw IllegalStateException("Playlist YouTube kosong atau privat.")
                return ImportResult(source, "Playlist YouTube", songs, songs.size, 0)
            }
            PlaylistSource.SPOTIFY -> {
                val parsed = spotifyTracks(url)
                tracks = parsed.second; playlistTitle = parsed.first
            }
            PlaylistSource.APPLE -> {
                val parsed = appleTracks(url)
                tracks = parsed.second; playlistTitle = parsed.first
            }
        }
        if (tracks.isEmpty()) {
            throw IllegalStateException(
                "Tidak bisa membaca lagu dari link ${source.label} ini. Pastikan playlist bersifat publik lalu coba lagi."
            )
        }
        val matched = mutableListOf<OnlineSong>()
        var unmatched = 0
        tracks.forEachIndexed { index, track ->
            onProgress(index + 1, tracks.size)
            val song = matchTrack(track)
            if (song != null) matched.add(song) else unmatched++
        }
        if (matched.isEmpty()) {
            throw IllegalStateException("Tidak ada lagu yang berhasil dicocokkan dengan YouTube Music.")
        }
        return ImportResult(source, playlistTitle, matched, tracks.size, unmatched)
    }

    // ------------------------------------------------------------- matching

    /**
     * Tries several search phrasings and keeps the best-scoring candidate, so
     * a slightly different title spelling on the source service still lands on
     * the exact studio recording.
     */
    private suspend fun matchTrack(track: SourceTrack): OnlineSong? {
        val queries = buildList {
            add("${track.title} ${track.artist}".trim())
            if (track.artist.isNotBlank()) add(track.title)
            add("${normalizeTitle(track.title)} ${track.artist}".trim())
        }.distinct()
        val pool = LinkedHashMap<String, OnlineSong>()
        for (query in queries) {
            if (query.isBlank()) continue
            runCatching { youTube.search(query, limit = 8) }
                .getOrDefault(emptyList())
                .forEach { pool.putIfAbsent(it.videoId, it) }
        }
        if (pool.isEmpty()) return null
        val best = pool.values.maxByOrNull { score(track, it) } ?: return null
        // 60 = a real title+artist match; vague token overlaps are rejected
        // instead of silently importing the wrong recording.
        return best.takeIf { score(track, it) >= 60 }
    }

    private fun normalizeTitle(raw: String): String {
        var value = raw.lowercase()
        value = Regex("""\s*[-–—]\s*(remastered|remaster|live|single version|radio edit|explicit).*""")
            .replace(value, "")
        value = Regex("""\s*[\(\[].*?(feat\.|featuring|with)\s.*?[\)\]]""").replace(value, "")
        value = value.replace(Regex("""[^a-z0-9 ]+"""), " ")
        return value.replace(Regex("""\s+"""), " ").trim()
    }

    private fun normalizeArtist(raw: String): String =
        raw.lowercase()
            .split(",", "&", " feat.", " ft.", " featuring ")
            .map { it.replace(Regex("""[^a-z0-9 ]+"""), " ").trim() }
            .filter { it.isNotBlank() }
            .firstOrNull()
            .orEmpty()

    private fun tokenRatio(a: Set<String>, b: Set<String>): Float {
        if (a.isEmpty() || b.isEmpty()) return 0f
        return a.intersect(b).size.toFloat() / maxOf(a.size, b.size).toFloat()
    }

    private fun score(track: SourceTrack, song: OnlineSong): Int {
        var s = 0
        val sourceTitle = normalizeTitle(track.title)
        val candidateTitle = normalizeTitle(song.title)
        if (candidateTitle == sourceTitle && sourceTitle.isNotBlank()) {
            s += 60
        } else {
            s += (tokenRatio(tokens(sourceTitle), tokens(candidateTitle)) * 50).toInt()
        }
        val sourceArtist = normalizeArtist(track.artist)
        val candidateArtist = normalizeArtist(song.artist)
        if (sourceArtist.isNotBlank() && candidateArtist.isNotBlank()) {
            s += when {
                candidateArtist == sourceArtist -> 50
                candidateArtist.contains(sourceArtist) || sourceArtist.contains(candidateArtist) -> 40
                else -> (tokenRatio(tokens(sourceArtist), tokens(candidateArtist)) * 40).toInt()
            }
        }
        val expected = track.durationSeconds
        val actual = song.durationSeconds
        if (expected != null && actual != null) {
            val diff = kotlin.math.abs(expected - actual)
            s += when {
                diff <= 1 -> 40
                diff <= 3 -> 28
                diff <= 6 -> 15
                diff <= 10 -> 5
                diff > 20 -> -40
                else -> -15
            }
        }
        val lower = song.title.lowercase()
        val unwanted = listOf(
            "live", "cover", "karaoke", "instrumental", "backing track",
            "8d audio", "sped up", "slowed", "nightcore", "reverb", "loop",
        )
        unwanted.forEach { word ->
            if (lower.contains(word) && !track.title.lowercase().contains(word)) s -= 40
        }
        return s
    }

    private fun tokens(text: String): Set<String> =
        text.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length > 2 }.toSet()

    // --------------------------------------------------------------- Spotify

    private suspend fun spotifyTracks(url: String): Pair<String, List<SourceTrack>> = withContextBlocking {
        val id = Regex("""playlist[/:]([A-Za-z0-9]+)""").find(url)?.groupValues?.get(1)
            ?: throw IllegalArgumentException("Link Spotify tidak berisi ID playlist.")
        val html = fetchText("https://open.spotify.com/embed/playlist/$id")
        val jsonText = extractNextData(html) ?: html
        val title = Regex(""""title"\s*:\s*"([^"]+)"\s*,\s*"subtitle"""").find(html)
            ?.groupValues?.get(1)?.let { unescape(it) }
            ?: Regex("""<meta property="og:title" content="([^"]+)"""").find(html)
                ?.groupValues?.get(1)?.let { unescape(it) }
            ?: "Playlist Spotify"
        val tracks = mutableListOf<SourceTrack>()
        // Current embed pages server-render the track rows in HTML
        // (__NEXT_DATA__ no longer carries tracks): title in TracklistRow_title,
        // artists in TracklistRow_subtitle, duration as MM:SS.
        val rowRegex = Regex(
            """<h3[^>]*TracklistRow_title[^>]*>([^<]+)</h3>\s*<h4[^>]*TracklistRow_subtitle[^>]*>(.*?)</h4>.*?data-testid="duration-cell">(\d+:\d{2}(?::\d{2})?)<""",
            RegexOption.DOT_MATCHES_ALL,
        )
        rowRegex.findAll(html).forEach { m ->
            val title = htmlUnescape(m.groupValues[1]).trim()
            val artistRaw = m.groupValues[2]
                .replace(Regex("""<span[^>]*data-testid="tag"[^>]*>.*?</span>""", RegexOption.DOT_MATCHES_ALL), "")
                .replace(Regex("""<[^>]+>"""), "")
            val artist = htmlUnescape(artistRaw)
                .replace('\u00A0', ' ')
                .replace(Regex("""\s+"""), " ")
                .trim()
            if (title.isNotBlank()) {
                tracks.add(SourceTrack(title, artist, parseClockDuration(m.groupValues[3])))
            }
        }
        if (tracks.isEmpty()) {
            runCatching { collectSpotifyTracks(JSONObject(jsonText), tracks) }
        }
        if (tracks.isEmpty()) {
            // Fallback: "name":"Title","artists":[{"name":"Artist"} ...] fragments.
            Regex(""""name"\s*:\s*"([^"]{1,120})"\s*,\s*"artists"\s*:\s*\[\s*\{\s*"name"\s*:\s*"([^"]+)"""")
                .findAll(html).forEach { m ->
                    tracks.add(SourceTrack(unescape(m.groupValues[1]), unescape(m.groupValues[2])))
                }
        }
        title to tracks.distinctBy { (it.title + it.artist).lowercase() }
    }

    private fun collectSpotifyTracks(node: Any?, out: MutableList<SourceTrack>) {
        when (node) {
            is JSONObject -> {
                val name = node.optString("name").takeIf { it.isNotBlank() }
                val artists = node.optJSONArray("artists") ?: node.optJSONArray("artist")
                val duration = node.optLong("duration_ms", node.optLong("durationMs", 0L))
                if (name != null && artists != null && artists.length() > 0 &&
                    (node.has("duration") || duration > 0L || node.has("artists"))
                ) {
                    val artistNames = buildList {
                        for (i in 0 until artists.length()) {
                            val a = artists.optJSONObject(i)
                            val n = a?.optString("name")?.takeIf { it.isNotBlank() }
                                ?: artists.optString(i).takeIf { it.isNotBlank() }
                            if (!n.isNullOrBlank()) add(n)
                        }
                    }
                    if (artistNames.isNotEmpty()) {
                        out.add(
                            SourceTrack(
                                title = name,
                                artist = artistNames.joinToString(", "),
                                durationSeconds = if (duration > 0L) (duration / 1000).toInt()
                                else node.optInt("duration", 0).takeIf { it > 0 },
                            )
                        )
                    }
                }
                node.keys().forEach { collectSpotifyTracks(node.opt(it), out) }
            }
            is JSONArray -> for (i in 0 until node.length()) collectSpotifyTracks(node.opt(i), out)
        }
    }

    // ----------------------------------------------------------------- Apple

    private suspend fun appleTracks(url: String): Pair<String, List<SourceTrack>> = withContextBlocking {
        val clean = url.trim()
        val html = fetchText(clean)
        // Titles + durations come from the ld+json MusicPlaylist block;
        // artist names only exist in the serialized track-lockup objects
        // further down the page, so map them per track by title.
        val ldText = Regex(
            """<script type="application/ld\+json">(.*?)</script>""",
            RegexOption.DOT_MATCHES_ALL,
        ).find(html)?.groupValues?.get(1)?.trim()
        val ldRoot = ldText?.let { runCatching { JSONObject(it) }.getOrNull() }
        val ldTitle = ldRoot?.optString("name")?.takeIf { it.isNotBlank() }
        val title = Regex("""<meta property="og:title" content="([^"]+)"""").find(html)
            ?.groupValues?.get(1)?.let { unescape(it) }
            ?: ldTitle
            ?: "Playlist Apple Music"

        val artistByTitle = LinkedHashMap<String, String>()
        html.split("\"id\":\"track-lockup").drop(1).forEach { chunk ->
            val t = Regex(""""title":"([^"]{1,200})"""").find(chunk)
                ?.groupValues?.get(1)?.let { unescape(it).trim() }
            val a = Regex(""""artistName":"([^"]{1,120})"""").find(chunk)
                ?.groupValues?.get(1)?.let { unescape(it).trim() }
            if (!t.isNullOrBlank() && !a.isNullOrBlank()) {
                artistByTitle.putIfAbsent(t.lowercase(), a)
            }
        }

        val tracks = mutableListOf<SourceTrack>()
        val ldTracks = ldRoot?.optJSONArray("track")
        if (ldTracks != null) {
            for (i in 0 until ldTracks.length()) {
                val item = ldTracks.optJSONObject(i) ?: continue
                val name = item.optString("name").trim()
                if (name.isBlank()) continue
                val duration = parseIsoDuration(item.optString("duration"))
                tracks.add(
                    SourceTrack(
                        title = name,
                        artist = artistByTitle[name.lowercase()].orEmpty(),
                        durationSeconds = duration,
                    )
                )
            }
        }
        if (tracks.isEmpty()) {
            // Fallback: name/artistName pairs in the serialized page data,
            // with a wide window (title and artistName sit far apart here).
            val pairRegex = Regex(
                """(?:name|title)\\?"?\s*:\s*\\?"([^"\\]{1,140})\\?"\s*,.{0,1500}?(?:artistName)\\?"?\s*:\s*\\?"([^"\\]{1,80})\\?"""",
                RegexOption.DOT_MATCHES_ALL,
            )
            pairRegex.findAll(html).forEach { m ->
                val t = unescape(m.groupValues[1]).trim()
                val a = unescape(m.groupValues[2]).trim()
                if (t.isNotBlank() && !t.equals(a, true) && t.length > 1 && a.isNotBlank()) {
                    tracks.add(SourceTrack(t, a))
                }
            }
        }
        title to tracks.distinctBy { (it.title + it.artist).lowercase() }
    }

    // ---------------------------------------------------------------- helpers

    private suspend fun <T> withContextBlocking(block: () -> T): T =
        withContext(Dispatchers.IO) { block() }

    private fun fetchText(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000; readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Safari/537.36")
            setRequestProperty("Accept-Language", "id-ID,id;q=0.9,en;q=0.8")
        }
        return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    private fun extractNextData(html: String): String? {
        val marker = "<script id=\"__NEXT_DATA__\" type=\"application/json\">"
        val start = html.indexOf(marker)
        if (start < 0) return null
        val from = start + marker.length
        val end = html.indexOf("</script>", from)
        return if (end > from) html.substring(from, end) else null
    }

    private fun youtubePlaylistId(url: String): String? {
        val fromParam = Regex("""[?&]list=([A-Za-z0-9_-]+)""").find(url)?.groupValues?.get(1)
        if (!fromParam.isNullOrBlank()) return fromParam
        return Regex("""(?:playlist\?list=|/playlist/|list=)([A-Za-z0-9_-]{8,})""").find(url)
            ?.groupValues?.get(1)
    }

    private fun unescape(s: String): String = runCatching {
        JSONObject("""{"v":"$s"}""").optString("v")
    }.getOrDefault(s)

    private fun htmlUnescape(s: String): String = s
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&nbsp;", " ")
        .replace(Regex("""&#(\d+);""")) { m ->
            m.groupValues[1].toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value
        }

    /** ISO-8601 duration from Apple ld+json, e.g. PT5M11S / PT1H2M3S. */
    private fun parseIsoDuration(text: String): Int? {
        val m = Regex("""PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?""").find(text.trim()) ?: return null
        val h = m.groupValues[1].toIntOrNull() ?: 0
        val min = m.groupValues[2].toIntOrNull() ?: 0
        val s = m.groupValues[3].toIntOrNull() ?: 0
        return (h * 3600 + min * 60 + s).takeIf { it > 0 }
    }

    private fun parseClockDuration(text: String): Int? {
        val parts = text.split(":").mapNotNull { it.toIntOrNull() }
        if (parts.isEmpty()) return null
        return parts.reduce { acc, part -> acc * 60 + part }.takeIf { it > 0 }
    }
}
