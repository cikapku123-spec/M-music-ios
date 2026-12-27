package com.mmusic.data

import android.util.Log
import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.cipher.PlayerConfigRepository
import com.metrolist.innertubex.cipher.RemotePlayerConfigStore
import com.metrolist.innertubex.cipher.YouTubeCipherService
import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.ContentHints
import com.metrolist.innertubex.extraction.ExtractedStream
import com.metrolist.innertubex.extraction.InnerTubeExtractor
import com.metrolist.innertubex.extraction.YtConfigParserImpl
import com.metrolist.innertubex.models.YouTubeClient
import com.metrolist.innertubex.pages.AlbumItem
import com.metrolist.innertubex.pages.SearchFilter
import com.metrolist.innertubex.pages.SongItem
import com.metrolist.innertubex.pages.ArtistItem
import com.metrolist.innertubex.pages.PlaylistItem
import com.metrolist.innertubex.pages.YTItem
import com.metrolist.innertubex.pages.albumPage
import com.metrolist.innertubex.pages.artistPage
import com.metrolist.innertubex.pages.lyricsForVideo
import com.metrolist.innertubex.pages.moreItems
import com.metrolist.innertubex.pages.playlistPage
import com.metrolist.innertubex.pages.searchPage
import com.metrolist.innertubex.pages.syncedLyricsForVideo
import com.mmusic.data.MusicSearchResults
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.concurrent.TimeUnit

/**
 * YouTube Music source, using the same InnerTubeX engine as Metrolist:
 * WEB_REMIX search for catalog results and the stream extractor for playable audio URLs.
 */
class YouTubeMusicRepository {

    private val httpClient = HttpClient(OkHttp) {
        engine {
            config {
                connectTimeout(20, TimeUnit.SECONDS)
                readTimeout(60, TimeUnit.SECONDS)
                retryOnConnectionFailure(true)
            }
        }
    }

    private val innerTube = InnerTube(httpClient)

    private val configStore = RemotePlayerConfigStore(
        httpClient = httpClient,
        repository = PlayerConfigRepository.disabled(),
    )

    private val cipherService = YouTubeCipherService(httpClient, configStore)

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val extractor = InnerTubeExtractor(
        configParser = YtConfigParserImpl(
            httpClient = httpClient,
            innerTube = innerTube,
            remotePlayerConfigStore = configStore,
            cipherService = cipherService,
        ),
        cipherService = cipherService,
        innerTube = innerTube,
        logger = com.metrolist.innertubex.InnerTubeLogger { event ->
            Log.println(
                when (event.level) {
                    com.metrolist.innertubex.InnerTubeLogLevel.ERROR -> Log.ERROR
                    com.metrolist.innertubex.InnerTubeLogLevel.WARN -> Log.WARN
                    com.metrolist.innertubex.InnerTubeLogLevel.INFO -> Log.INFO
                    else -> Log.DEBUG
                },
                "InnerTubeX",
                "[${event.tag}] ${event.message} ${event.details}",
            )
        },
    )

    suspend fun search(query: String, limit: Int = 30): List<OnlineSong> =
        withContext(Dispatchers.IO) {
            val page = innerTube.searchPage(query, SearchFilter.SONGS)
            page.items
                .filterIsInstance<SongItem>()
                .take(limit)
                .map { it.toOnlineSong() }
        }

    /** Community (user) playlists first, falling back to the featured shelf. */
    suspend fun searchPlaylists(query: String, limit: Int = 30): List<PlaylistSummary> =
        withContext(Dispatchers.IO) {
            val community = runCatching {
                innerTube.searchPage(query, SearchFilter.COMMUNITY_PLAYLISTS)
            }.getOrNull()
            val items = community?.items
                ?.filterIsInstance<PlaylistItem>()
                ?.map { it.toSummary() }
                ?.takeIf { it.isNotEmpty() }
                ?: innerTube.searchPage(query, SearchFilter.FEATURED_PLAYLISTS)
                    .items
                    .filterIsInstance<PlaylistItem>()
                    .map { it.toSummary() }
            items.take(limit)
        }

    /**
     * All grouped results for the Cari tab. Each filter is fetched separately
     * so a failure in one category does not hide the other results.
     */
    suspend fun searchAll(
        query: String,
        songLimit: Int = 30,
        artistLimit: Int = 8,
        playlistLimit: Int = 8,
    ): MusicSearchResults = withContext(Dispatchers.IO) {
        coroutineScope {
            val songsDeferred = async {
                runCatching { search(query, songLimit) }.getOrDefault(emptyList())
            }
            val artistsDeferred = async {
                runCatching { searchArtists(query, artistLimit) }.getOrDefault(emptyList())
            }
            val playlistsDeferred = async {
                runCatching { searchPlaylists(query, playlistLimit) }.getOrDefault(emptyList())
            }

            val needle = query.trim()
            val songs = songsDeferred.await()
                .distinctBy { it.videoId }
                .sortedByDescending { song ->
                    when {
                        song.title.equals(needle, ignoreCase = true) -> 3
                        song.title.contains(needle, ignoreCase = true) -> 2
                        song.artist.contains(needle, ignoreCase = true) -> 1
                        else -> 0
                    }
                }
            MusicSearchResults(
                songs = songs,
                artists = artistsDeferred.await().distinctBy { it.id },
                playlists = playlistsDeferred.await().distinctBy { it.id },
            )
        }
    }

    /** Loads the tracks of a playlist. */
    suspend fun playlistSongs(playlistId: String): List<OnlineSong> =
        withContext(Dispatchers.IO) {
            val page = innerTube.playlistPage(playlistId, false)
            page?.items?.items.orEmpty()
                .filterIsInstance<SongItem>()
                .map { it.toOnlineSong() }
        }

    /** Artists returned by the artist filter, in relevance order. */
    suspend fun searchArtists(query: String, limit: Int = 8): List<ArtistSummary> =
        withContext(Dispatchers.IO) {
            innerTube.searchPage(query, SearchFilter.ARTISTS)
                .items
                .filterIsInstance<ArtistItem>()
                .distinctBy { it.id }
                .take(limit)
                .map { it.toSummary() }
        }

    /** Best matching artist for a free-text search, if any. */
    suspend fun searchArtist(query: String): ArtistSummary? =
        withContext(Dispatchers.IO) {
            val artists = searchArtists(query, limit = 8)
            artists.firstOrNull { it.name.equals(query, ignoreCase = true) }
                ?: artists.firstOrNull { it.name.startsWith(query, ignoreCase = true) }
                ?: artists.firstOrNull()
        }

    /**
     * Artist detail with subscriber count, a queue-ready song list and the
     * extra shelves (Single & EP, Termasuk di, Penggemar mungkin juga suka).
     *
     * The first artist page only exposes a handful of tracks per section, so
     * its "more" continuations are followed in page order until [minSongs]
     * unique songs are collected. Combined credits ("A, B, C") additionally
     * pull each credited artist's songs, so every name in the credit shows up.
     * Nothing is shuffled: the returned order is the queue order.
     */
    suspend fun artistProfile(artistId: String, minSongs: Int = 25): ArtistProfile? =
        withContext(Dispatchers.IO) {
            val page = innerTube.artistPage(artistId) ?: return@withContext null
            val collected = LinkedHashMap<String, OnlineSong>()
            val shelves = mutableListOf<ArtistShelf>()

            fun addSongs(items: List<YTItem>) {
                items.filterIsInstance<SongItem>().forEach { item ->
                    if (!collected.containsKey(item.id)) {
                        collected[item.id] = item.toOnlineSong()
                    }
                }
            }

            // Initial sections, in the order YouTube Music presents them.
            // Song sections feed the main list; everything else becomes a
            // horizontally scrolling shelf below it.
            page.sections.forEach { section ->
                addSongs(section.items)
                val albums = section.items
                    .filterIsInstance<AlbumItem>()
                    .distinctBy { it.id }
                    .map { it.toSummary() }
                val playlists = section.items
                    .filterIsInstance<PlaylistItem>()
                    .distinctBy { it.id }
                    .map { it.toSummary() }
                val artists = section.items
                    .filterIsInstance<ArtistItem>()
                    .distinctBy { it.id }
                    .map { it.toSummary() }
                if (albums.isNotEmpty() || playlists.isNotEmpty() || artists.isNotEmpty()) {
                    shelves += ArtistShelf(
                        title = section.title.orEmpty().ifBlank { "Lainnya" },
                        albums = albums,
                        playlists = playlists,
                        artists = artists,
                    )
                }
            }

            // Then each section's continuation, still in section order.
            for (section in page.sections) {
                var continuation = section.continuation
                var pageCount = 0
                while (continuation != null && collected.size < minSongs && pageCount < 8) {
                    val more = runCatching { innerTube.moreItems(continuation, false) }
                        .getOrNull() ?: break
                    addSongs(more.items)
                    continuation = more.continuation
                    pageCount++
                }
                if (collected.size >= minSongs) break
            }

            // Combined credit: the page belongs to one channel, but the name
            // lists several artists, so include each of their songs too.
            val nameParts = artistNameParts(page.artist.title)
            if (nameParts.size > 1) {
                for (part in nameParts) {
                    val extra = runCatching { innerTube.searchPage(part, SearchFilter.SONGS).items }
                        .getOrDefault(emptyList())
                    addSongs(extra.take(15))
                }
            }

            // Sparse page for a single artist: fill from a name search.
            if (collected.size < minSongs && nameParts.size <= 1) {
                val name = page.artist.title
                if (name.isNotBlank()) {
                    val extra = runCatching { innerTube.searchPage(name, SearchFilter.SONGS).items }
                        .getOrDefault(emptyList())
                    addSongs(extra)
                }
            }

            ArtistProfile(
                artist = page.artist.toSummary(),
                subscriberCountText = page.subscriberCountText,
                songs = collected.values.toList(),
                shelves = shelves,
            )
        }

    /** Every song of an album / single / EP, for opening it like a playlist. */
    suspend fun albumSongs(albumId: String): List<OnlineSong> =
        withContext(Dispatchers.IO) {
            val page = innerTube.albumPage(albumId) ?: return@withContext emptyList()
            val collected = LinkedHashMap<String, OnlineSong>()
            page.songs.forEach { song -> collected.putIfAbsent(song.id, song.toOnlineSong()) }
            var continuation = page.songsContinuation
            var pageCount = 0
            while (continuation != null && pageCount < 4) {
                val more = runCatching { innerTube.moreItems(continuation, false) }
                    .getOrNull() ?: break
                more.items.filterIsInstance<SongItem>().forEach { song ->
                    collected.putIfAbsent(song.id, song.toOnlineSong())
                }
                continuation = more.continuation
                pageCount++
            }
            collected.values.toList()
        }

    /** Splits a combined credit ("A, B & C") into individual artist names. */
    private fun artistNameParts(raw: String): List<String> =
        raw.split(',', '&', '·')
            .map { part ->
                part.replace(Regex("(?i)\\s+(feat\\.?|ft\\.?|with|prod\\.?)\\s+.*$"), "")
                    .trim()
            }
            .filter { it.isNotBlank() }
            .distinct()

    // ---------------------------------------------------------------- videos

    /** Popular YouTube videos for the Video tab (all channels, not only artists). */
    suspend fun trendingVideos(): VideoPage =
        withContext(Dispatchers.IO) {
            val response = innerTube.browse(YouTubeClient.WEB, browseId = "FEtrending")
            parseVideoPage(response.bodyAsText())
        }

    /** Free-text video search on regular YouTube (videos only, not music tracks). */
    suspend fun searchVideos(query: String, continuation: String? = null): VideoPage =
        withContext(Dispatchers.IO) {
            val response = innerTube.search(
                client = YouTubeClient.WEB,
                query = query.takeIf { continuation == null },
                params = VIDEO_FILTER_PARAMS.takeIf { continuation == null },
                continuation = continuation,
            )
            parseVideoPage(response.bodyAsText())
        }

    /**
     * Short-form videos for the Shorts tab. A blank [query] loads the real
     * Shorts home feed (FEshorts); otherwise the topic is searched and only
     * genuine Shorts entries (reel/lockup items) are kept — never regular
     * landscape videos.
     */
    suspend fun searchShorts(query: String, continuation: String? = null): VideoPage =
        withContext(Dispatchers.IO) {
            if (continuation == null && query.isBlank()) {
                val feed = runCatching {
                    val response = innerTube.browse(YouTubeClient.WEB, browseId = "FEshorts")
                    parseVideoPage(response.bodyAsText())
                }.getOrNull()
                if (feed != null && feed.items.isNotEmpty()) {
                    // Everything in the Shorts feed is a Short by definition.
                    return@withContext VideoPage(feed.items, null)
                }
            }
            val response = innerTube.search(
                client = YouTubeClient.WEB,
                query = query.takeIf { continuation == null }
                    ?.let { if (it.contains("#shorts")) it else "$it #shorts" },
                continuation = continuation,
            )
            val page = parseVideoPage(response.bodyAsText())
            val items = page.items.filter { it.isShort }
            VideoPage(items, page.continuation)
        }

    private fun parseDurationSeconds(text: String?): Int? {
        val value = text?.trim().orEmpty()
        if (!value.contains(':')) return null
        var total = 0
        for (part in value.split(':')) {
            val n = part.toIntOrNull() ?: return null
            total = total * 60 + n
        }
        return total
    }

    /**
     * Resolves real video (+ audio) streams for the video player.
     *
     * First choice is YouTube's SABR protocol via InnerTubeX: it is the
     * official delivery path now, is not throttled like video-only adaptive
     * URLs, works for SABR-only videos, and quality switching reuses the
     * cached extraction. NewPipeExtractor direct URLs are the fallback.
     */
    suspend fun resolveVideo(
        videoId: String,
        maxHeight: Int? = null,
        sabrAllowed: Boolean = true,
        hlsAllowed: Boolean = true,
    ): ResolvedVideo? =
        withContext(Dispatchers.IO) {
            NewPipeVideoResolver.resolve(videoId, maxHeight, preferHls = hlsAllowed)
                ?: if (sabrAllowed) resolveVideoSabr(videoId, maxHeight) else null
        }

    /** HTTP client shared with the SABR player data sources. */
    val sabrHttpClient: HttpClient get() = httpClient

    private val sabrCache = object : LinkedHashMap<String, Pair<Long, ExtractedStream>>(8, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, Pair<Long, ExtractedStream>>?,
        ): Boolean = size > 8
    }

    private suspend fun extractedStream(videoId: String): ExtractedStream? {
        val now = System.currentTimeMillis()
        synchronized(sabrCache) {
            val hit = sabrCache[videoId]
            if (hit != null && now - hit.first < SABR_CACHE_TTL_MS) return hit.second
            if (hit != null) sabrCache.remove(videoId)
        }
        val stream = withTimeoutOrNull(20_000) {
            runCatching {
                extractor.extract(
                    videoId = videoId,
                    hints = ContentHints(wantVideo = true)
                        .copy(sabrFirst = true)
                        .withStreamCapabilities(allowSabr = true),
                    audioQuality = AudioQuality.HIGH,
                )
            }.getOrNull()
        } ?: return null
        synchronized(sabrCache) { sabrCache[videoId] = now to stream }
        return stream
    }

    private suspend fun resolveVideoSabr(videoId: String, maxHeight: Int?): ResolvedVideo? {
        val stream = extractedStream(videoId) ?: return null

        val videoBootstrap = stream.sabrVideoBootstrap
        if (videoBootstrap != null) {
            val variants = videoBootstrap.videoVariants
            val mp4Variants = variants.filter { it.mimeType.contains("mp4", ignoreCase = true) }
            val pool = mp4Variants.ifEmpty { variants }
            val target = maxHeight ?: 720
            val chosen = pool.filter { it.height <= target }.maxByOrNull { it.height }
                ?: pool.minByOrNull { it.height }
            val finalBootstrap = if (chosen != null) {
                runCatching { videoBootstrap.withVideoVariant(chosen) }.getOrDefault(videoBootstrap)
            } else {
                videoBootstrap
            }
            val height = chosen?.height
                ?: finalBootstrap.selectedVideoHeight
                ?: stream.videoHeight
            Log.d(
                TAG,
                "Sabr($videoId) height=$height variants=${variants.map { it.height }.distinct()}",
            )
            return ResolvedVideo(
                videoUrl = null,
                audioUrl = null,
                videoHeaders = emptyMap(),
                audioHeaders = emptyMap(),
                heights = stream.availableVideoHeights.sortedDescending()
                    .ifEmpty { variants.map { it.height }.distinct().sortedDescending() },
                selectedHeight = height,
                sabrVideoBootstrap = finalBootstrap,
                sabrAudioBootstrap = stream.sabrBootstrap ?: finalBootstrap,
            )
        }

        // No SABR session: a direct progressive URL beats nothing.
        val directVideo = stream.videoUrl.orEmpty()
        if (directVideo.startsWith("http")) {
            val directAudio = stream.audioUrl.orEmpty()
                .takeIf { it.startsWith("http") && it != directVideo }
            Log.d(TAG, "InnerTubeX($videoId) direct video height=${stream.videoHeight}")
            return ResolvedVideo(
                videoUrl = directVideo,
                audioUrl = directAudio,
                videoHeaders = stream.headers,
                audioHeaders = stream.headers,
                heights = stream.availableVideoHeights.sortedDescending(),
                selectedHeight = stream.videoHeight,
            )
        }
        return null
    }

    /** Drops cached stream URLs for [videoId] so the next resolve re-extracts. */
    fun invalidateVideo(videoId: String) {
        NewPipeVideoResolver.invalidate(videoId)
        synchronized(sabrCache) { sabrCache.remove(videoId) }
    }

    /** Regular YouTube channel page (banner, subscribers and videos), via NewPipe. */
    suspend fun channelProfile(channelId: String): ChannelProfile? =
        withContext(Dispatchers.IO) {
            NewPipeVideoResolver.channelProfile(channelId)
        }

    /** Description, channel subscriber count and other watch-page metadata. */
    suspend fun videoDetails(videoId: String): VideoDetails? =
        withContext(Dispatchers.IO) {
            val body = runCatching {
                innerTube.next(YouTubeClient.WEB, videoId = videoId).bodyAsText()
            }.getOrNull() ?: return@withContext null
            val root = runCatching { json.parseToJsonElement(body) }.getOrNull()
                ?: return@withContext null
            val secondary = root.findObjectByKey("videoSecondaryInfoRenderer")
            val primary = root.findObjectByKey("videoPrimaryInfoRenderer")
            val owner = secondary?.obj("owner")?.obj("videoOwnerRenderer")
            val viewCount = primary
                ?.obj("viewCount")
                ?.obj("videoViewCountRenderer")
                ?.textValue("viewCount")
                ?: primary?.textValue("viewCount")
            VideoDetails(
                description = secondary?.obj("attributedDescription")?.stringValue("content")
                    ?: secondary?.textValue("description"),
                subscriberCountText = owner?.textValue("subscriberCountText"),
                channelAvatarUrl = owner?.thumbnailUrl(),
                viewCountText = viewCount,
                dateText = primary?.textValue("dateText"),
                channelId = owner?.obj("title")?.runs()?.firstOrNull()
                    ?.obj("navigationEndpoint")?.obj("browseEndpoint")?.stringValue("browseId")
                    ?: owner?.obj("navigationEndpoint")?.obj("browseEndpoint")?.stringValue("browseId"),
                channelName = owner?.obj("title")?.runs()?.firstOrNull()?.stringValue("text")
                    ?: owner?.obj("title")?.textValue("simpleText"),
            )
        }

    private fun JsonElement.findObjectByKey(key: String): JsonObject? =
        when (this) {
            is JsonObject -> (this[key] as? JsonObject)
                ?: values.firstNotNullOfOrNull { it.findObjectByKey(key) }

            is JsonArray -> firstNotNullOfOrNull { it.findObjectByKey(key) }
            else -> null
        }

    private fun parseVideoPage(body: String): VideoPage {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull()
            ?: return VideoPage(emptyList())
        val videos = LinkedHashMap<String, VideoSummary>()
        collectVideos(root, videos)
        return VideoPage(videos.values.toList(), findVideoContinuation(root))
    }

    private fun collectVideos(element: JsonElement, out: MutableMap<String, VideoSummary>) {
        when (element) {
            is JsonObject -> {
                (element["videoRenderer"] as? JsonObject)?.let { renderer ->
                    parseVideo(renderer)?.let { out.putIfAbsent(it.videoId, it) }
                }
                (element["reelItemRenderer"] as? JsonObject)?.let { renderer ->
                    parseReel(renderer)?.let { out.putIfAbsent(it.videoId, it) }
                }
                (element["shortsLockupViewModel"] as? JsonObject)?.let { lockup ->
                    parseShortsLockup(lockup)?.let { out.putIfAbsent(it.videoId, it) }
                }
                element.values.forEach { collectVideos(it, out) }
            }

            is JsonArray -> element.forEach { collectVideos(it, out) }
            else -> Unit
        }
    }

    /** Shorts shelf entries (`reelItemRenderer`) from search results. */
    private fun parseReel(renderer: JsonObject): VideoSummary? {
        val id = renderer.stringValue("videoId") ?: return null
        val title = renderer.obj("headline")?.textValue("headline")
            ?: renderer.stringValue("title")
            ?: return null
        val channel = renderer.obj("ownerText")
            ?.runs()?.firstOrNull()?.stringValue("text")
            ?: renderer.obj("longBylineText")
                ?.runs()?.firstOrNull()?.stringValue("text")
            ?: ""
        return VideoSummary(
            videoId = id,
            title = title,
            channel = channel,
            thumbnailUrl = renderer.obj("thumbnail")?.thumbnailUrl()
                ?: "https://i.ytimg.com/vi/$id/hq720.jpg",
            durationText = renderer.textValue("lengthText"),
            viewsText = renderer.obj("viewCountText")?.textValue("viewCountText"),
            publishedText = null,
            channelAvatarUrl = renderer.channelAvatarUrl(),
            channelId = renderer.channelId(renderer.obj("ownerText")),
            live = false,
            isShort = true,
        )
    }

    /** Shorts feed entries (`shortsLockupViewModel`) with deeply nested fields. */
    private fun parseShortsLockup(lockup: JsonObject): VideoSummary? {
        val id = lockup.findDeepString("videoId") ?: return null
        // accessibilityText looks like:
        // "Judul #shorts, 1,7 juta x ditonton, 1 hari yang lalu"
        val accessibility = lockup.stringValue("accessibilityText").orEmpty()
        val viewsStart = Regex(",\\s*\\d").find(accessibility)?.range?.first ?: -1
        val title = lockup.obj("title")?.textValue("title")
            ?: when {
                viewsStart > 0 -> accessibility.substring(0, viewsStart).trim()
                else -> accessibility.substringBefore(" - ").trim()
            }.takeIf { it.isNotBlank() }
            ?: return null
        val viewsText = if (viewsStart > 0) {
            accessibility.substring(viewsStart + 1).trim().substringBefore(", ").trim()
                .takeIf { it.isNotBlank() }
        } else {
            null
        }
        val publishedText = if (viewsStart > 0) {
            accessibility.substring(viewsStart + 1).trim().substringAfter(", ", "").trim()
                .substringBefore(" - putar video")
                .substringBefore(" - Play video")
                .trim()
                .takeIf { it.isNotBlank() }
        } else {
            null
        }
        return VideoSummary(
            videoId = id,
            title = title,
            channel = "",
            thumbnailUrl = lockup.findDeepThumbnail()
                ?: "https://i.ytimg.com/vi/$id/hq720.jpg",
            durationText = null,
            viewsText = viewsText,
            publishedText = publishedText,
            channelAvatarUrl = null,
            channelId = null,
            live = false,
            isShort = true,
        )
    }

    private fun JsonObject.findDeepString(key: String): String? {
        stringValue(key)?.takeIf { it.isNotBlank() }?.let { return it }
        for (value in values) {
            val found = when (value) {
                is JsonObject -> value.findDeepString(key)
                is JsonArray -> value.firstNotNullOfOrNull {
                    (it as? JsonObject)?.findDeepString(key)
                }
                else -> null
            }
            if (found != null) return found
        }
        return null
    }

    private fun JsonObject.findDeepThumbnail(): String? {
        array("thumbnails")?.let { thumbs ->
            val url = thumbs.mapNotNull { (it as? JsonObject)?.stringValue("url") }.lastOrNull()
            if (url != null) return url
        }
        array("sources")?.let { sources ->
            val url = sources.mapNotNull { (it as? JsonObject)?.stringValue("url") }.lastOrNull()
            if (url != null) return url
        }
        for (value in values) {
            val found = when (value) {
                is JsonObject -> value.findDeepThumbnail()
                is JsonArray -> value.firstNotNullOfOrNull {
                    (it as? JsonObject)?.findDeepThumbnail()
                }
                else -> null
            }
            if (found != null) return found
        }
        return null
    }

    private fun parseVideo(renderer: JsonObject): VideoSummary? {
        val id = renderer.stringValue("videoId") ?: return null
        val title = renderer.textValue("title") ?: return null
        val owner = renderer.obj("ownerText")
            ?: renderer.obj("longBylineText")
            ?: renderer.obj("shortBylineText")
        val channel = owner?.runs()?.firstOrNull()?.stringValue("text")
            ?.takeIf { it.isNotBlank() }
            ?: "YouTube"
        val live = renderer.array("badges")?.any { badge ->
            ((badge as? JsonObject)?.obj("metadataBadgeRenderer")?.stringValue("style")
                == "BADGE_STYLE_TYPE_LIVE_NOW")
        } == true || renderer.boolValue("isLiveNow") == true
        return VideoSummary(
            videoId = id,
            title = title,
            channel = channel,
            thumbnailUrl = renderer.thumbnailUrl(),
            durationText = renderer.textValue("lengthText")?.takeUnless { live },
            viewsText = renderer.textValue("viewCountText"),
            publishedText = renderer.textValue("publishedTimeText"),
            channelAvatarUrl = renderer.channelAvatarUrl(),
            channelId = renderer.channelId(owner),
            live = live,
        )
    }

    private fun findVideoContinuation(root: JsonElement): String? {
        var token: String? = null

        fun walk(element: JsonElement) {
            if (token != null) return
            when (element) {
                is JsonObject -> {
                    val continuation = element["continuationItemRenderer"] as? JsonObject
                    token = continuation
                        ?.obj("continuationEndpoint")
                        ?.obj("continuationCommand")
                        ?.stringValue("token")
                    if (token == null) element.values.forEach(::walk)
                }

                is JsonArray -> element.forEach(::walk)
                else -> Unit
            }
        }

        walk(root)
        return token
    }

    private fun JsonObject.stringValue(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.boolValue(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull()

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.array(key: String): JsonArray? = this[key] as? JsonArray

    private fun JsonObject.runs(): List<JsonObject> =
        (this["runs"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

    private fun JsonObject.textValue(key: String): String? {
        val element = this[key] ?: return null
        if (element is JsonPrimitive) {
            return element.contentOrNull?.takeIf { it.isNotBlank() }
        }
        if (element !is JsonObject) return null
        val simple = (element["simpleText"] as? JsonPrimitive)?.contentOrNull
        if (!simple.isNullOrBlank()) return simple
        return element.runs()
            .joinToString("") { it.stringValue("text").orEmpty() }
            .takeIf { it.isNotBlank() }
    }

    private fun JsonObject.thumbnailUrl(): String? =
        obj("thumbnail")
            ?.array("thumbnails")
            ?.mapNotNull { (it as? JsonObject)?.stringValue("url") }
            ?.lastOrNull()

    private fun JsonObject.channelAvatarUrl(): String? =
        obj("channelThumbnailSupportedRenderers")
            ?.obj("channelThumbnailWithLinkRenderer")
            ?.thumbnailUrl()

    private fun JsonObject.channelId(owner: JsonObject?): String? {
        val fromOwner = owner
            ?.runs()
            ?.firstOrNull()
            ?.obj("navigationEndpoint")
            ?.obj("browseEndpoint")
            ?.stringValue("browseId")
        if (!fromOwner.isNullOrBlank()) return fromOwner
        return stringValue("channelId")?.takeIf { it.isNotBlank() }
    }

    private fun SongItem.toOnlineSong(): OnlineSong =
        OnlineSong(
            videoId = id,
            title = title,
            artist = artists
                .joinToString(", ") { it.name }
                .ifBlank { "Artis tidak dikenal" },
            durationSeconds = durationSeconds,
            thumbnailUrl = thumbnail,
            album = album?.name?.takeIf { it.isNotBlank() },
        )

    private fun PlaylistItem.toSummary(): PlaylistSummary =
        PlaylistSummary(
            id = id.takeIf { it.startsWith("VL") || it.startsWith("FEmusic") || it.startsWith("LM:") }
                ?: "VL$playlistId",
            title = title,
            author = author?.name?.takeIf { it.isNotBlank() } ?: "YouTube Music",
            thumbnailUrl = thumbnail,
            subtitle = subtitle,
        )

    private fun ArtistItem.toSummary(): ArtistSummary =
        ArtistSummary(
            id = id,
            name = title,
            thumbnailUrl = thumbnail,
            subtitle = subtitle,
        )

    private fun AlbumItem.toSummary(): AlbumSummary =
        AlbumSummary(
            id = id,
            title = title,
            artist = artists.joinToString(", ") { it.name }.ifBlank { "YouTube Music" },
            thumbnailUrl = thumbnail,
            year = year,
        )

    /**
     * Resolves a signed, time-limited audio URL for [videoId].
     * Returns null when YouTube only exposes formats this app cannot play (e.g. SABR-only).
     */
    suspend fun resolveAudio(
        videoId: String,
        quality: AudioQuality = AudioQuality.HIGH,
    ): ResolvedAudio? =
        withContext(Dispatchers.IO) {
            suspend fun attempt(allowSabr: Boolean): ResolvedAudio? {
                val stream = runCatching {
                    extractor.extract(
                        videoId = videoId,
                        hints = ContentHints(wantVideo = false)
                            .withStreamCapabilities(allowSabr = allowSabr),
                        audioQuality = quality,
                    )
                }.getOrNull() ?: return null
                val url = stream.audioUrl
                if (!url.startsWith("http")) return null
                return ResolvedAudio(url = url, headers = stream.headers)
            }

            attempt(allowSabr = false) ?: attempt(allowSabr = true)
        }

    /**
     * Lyrics served by YouTube Music itself for [videoId]. Used as the last
     * fallback when every third-party provider has nothing for the song.
     * Synced lines are preferred; plain text is parsed as LRC when it is
     * timestamped.
     */
    suspend fun youTubeMusicLyrics(videoId: String): com.mmusic.data.lyrics.Lyrics? =
        withContext(Dispatchers.IO) {
            val syncedLines = runCatching { innerTube.syncedLyricsForVideo(videoId) }
                .getOrNull()
                ?.lines
                .orEmpty()
                .filter { it.text.isNotBlank() }
            if (syncedLines.isNotEmpty()) {
                return@withContext com.mmusic.data.lyrics.Lyrics(
                    lines = syncedLines.map {
                        com.mmusic.data.lyrics.LyricLine(
                            timeMs = it.startMillis,
                            endMs = it.endMillis.takeIf { end -> end > it.startMillis },
                            text = it.text.trim(),
                        )
                    },
                    synced = true,
                    provider = "YouTube Music",
                )
            }

            val plain = runCatching { innerTube.lyricsForVideo(videoId) }
                .getOrNull()
                ?.text
                ?.trim()
                .orEmpty()
            if (plain.isBlank()) return@withContext null
            com.mmusic.data.lyrics.parseLrc(plain, "YouTube Music")
                ?: com.mmusic.data.lyrics.parsePlain(plain, "YouTube Music")
        }

    fun close() {
        runCatching { innerTube.close() }
        runCatching { httpClient.close() }
    }
}

/** YouTube search filter that keeps only videos (no channels/playlists). */
private const val VIDEO_FILTER_PARAMS = "EgIQAQ=="

private const val TAG = "MMusicVideo"

/** How long an extracted SABR session is reused (quality switches, next-video preload). */
private const val SABR_CACHE_TTL_MS = 30 * 60 * 1000L
