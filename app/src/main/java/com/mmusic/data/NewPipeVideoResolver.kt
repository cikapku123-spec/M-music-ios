package com.mmusic.data

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream
import java.util.concurrent.TimeUnit

/**
 * Resolves actual video streams with NewPipeExtractor.
 *
 * Only the Video tab uses this resolver; music playback/audio streaming keeps using
 * InnerTubeX. NewPipeExtractor still returns classic progressive/adaptive URLs for
 * videos whose player response is SABR-only in other clients, which is exactly what
 * ExoPlayer needs.
 */
object NewPipeVideoResolver {

    private const val TAG = "MMusicVideo"
    private const val CACHE_TTL_MS = 10 * 60 * 1000L
    private const val CACHE_SIZE = 8

    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:153.0) Gecko/20100101 Firefox/153.0"

    private val mediaHeaders = linkedMapOf(
        "User-Agent" to USER_AGENT,
        "Accept" to "*/*",
    )

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    @Volatile
    private var initialized = false

    private val cache = object : LinkedHashMap<String, CachedStreams>(CACHE_SIZE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedStreams>?): Boolean =
            size > CACHE_SIZE
    }

    /** Drops cached streams (e.g. after a 403) so the next resolve re-extracts fresh URLs. */
    fun invalidate(videoId: String) {
        synchronized(cache) { cache.remove(videoId) }
    }

    @Synchronized
    private fun ensureInitialized() {
        if (initialized) return
        NewPipe.init(
            OkHttpDownloader(httpClient),
            Localization("id", "ID"),
            ContentCountry("ID"),
        )
        initialized = true
    }

    /**
     * Returns video (+ audio) URLs for [videoId]. When [maxHeight] is set, the
     * closest available height at or below it is chosen. In auto mode
     * ([maxHeight] == null) the HLS manifest is preferred when enabled: it is a
     * single combined audio+video source, which avoids merging two throttled
     * adaptive tracks.
     */
    suspend fun resolve(
        videoId: String,
        maxHeight: Int? = null,
        preferHls: Boolean = true,
    ): ResolvedVideo? =
        withContext(Dispatchers.IO) {
            ensureInitialized()
            val streams = cachedStreams(videoId) ?: return@withContext null

            if (maxHeight == null && preferHls) {
                val hls = streams.hlsUrl
                if (!hls.isNullOrBlank()) {
                    Log.d(TAG, "NewPipe($videoId) using HLS manifest (auto)")
                    return@withContext ResolvedVideo(
                        videoUrl = hls,
                        audioUrl = null,
                        videoHeaders = mediaHeaders,
                        audioHeaders = mediaHeaders,
                        heights = streams.videos.map { it.height }.distinct().sortedDescending(),
                        selectedHeight = null,
                        channelName = streams.channelName,
                        channelId = streams.channelId,
                        channelAvatarUrl = streams.channelAvatarUrl,
                    )
                }
            }

            val chosen = chooseVideo(streams.videos, maxHeight)
            if (chosen != null) {
                Log.d(
                    TAG,
                    "NewPipe($videoId) video=${chosen.height}p mpeg4=${chosen.mpeg4} " +
                        "muxed=${chosen.muxed} audio=${streams.audioUrl != null} " +
                        "heights=${streams.videos.map { it.height }.distinct()}",
                )
                return@withContext ResolvedVideo(
                    videoUrl = chosen.url,
                    // A muxed stream already carries audio; merging a second
                    // audio track only wastes bandwidth and can stall playback.
                    audioUrl = if (chosen.muxed) null else streams.audioUrl,
                    videoHeaders = mediaHeaders,
                    audioHeaders = mediaHeaders,
                    heights = streams.videos.map { it.height }.distinct().sortedDescending(),
                    selectedHeight = chosen.height,
                    channelName = streams.channelName,
                    channelId = streams.channelId,
                    channelAvatarUrl = streams.channelAvatarUrl,
                )
            }

            // Live streams (and a few regular ones) only expose an HLS manifest.
            val hls = streams.hlsUrl
            if (!hls.isNullOrBlank()) {
                Log.d(TAG, "NewPipe($videoId) using HLS manifest")
                return@withContext ResolvedVideo(
                    videoUrl = hls,
                    audioUrl = null,
                    videoHeaders = mediaHeaders,
                    audioHeaders = mediaHeaders,
                    heights = emptyList(),
                    selectedHeight = null,
                    channelName = streams.channelName,
                    channelId = streams.channelId,
                    channelAvatarUrl = streams.channelAvatarUrl,
                )
            }

            Log.w(TAG, "NewPipe($videoId) returned no playable video streams")
            null
        }

    /**
     * Loads a regular YouTube channel page (identity, banner and uploaded videos)
     * with NewPipeExtractor. Returns null when the channel cannot be read.
     */
    suspend fun channelProfile(channelId: String): ChannelProfile? =
        withContext(Dispatchers.IO) {
            ensureInitialized()
            try {
                val service = NewPipe.getService("YouTube")
                val extractor = service.getChannelExtractor(
                    "https://www.youtube.com/channel/$channelId",
                )
                extractor.fetchPage()
                val info = ChannelInfo.getInfo(extractor)

                val tab = service.getChannelTabExtractorFromId(channelId, ChannelTabs.VIDEOS)
                tab.fetchPage()
                val videos = tab.initialPage.items
                    .filterIsInstance<StreamInfoItem>()
                    .mapNotNull { item ->
                        item.toVideoSummary(
                            channelId = channelId,
                            channelName = info.name,
                            channelAvatar = info.avatars.bestUrl(),
                        )
                    }
                    .distinctBy { it.videoId }

                val profile = ChannelProfile(
                    channel = ChannelSummary(
                        id = channelId,
                        name = info.name?.takeIf { it.isNotBlank() } ?: "Channel",
                        avatarUrl = info.avatars.bestUrl(),
                    ),
                    bannerUrl = info.banners.bestUrl(),
                    subscriberCountText = formatSubscriberCount(info.subscriberCount),
                    videoCountText = if (videos.isEmpty()) null else "${videos.size} video",
                    handleText = info.url.handleFromChannelUrl(),
                    description = info.description?.takeIf { it.isNotBlank() },
                    verified = info.isVerified,
                    videos = videos,
                )
                Log.d(
                    TAG,
                    "NewPipe channel($channelId) ${profile.channel.name} " +
                        "videos=${videos.size} subs=${info.subscriberCount}",
                )
                profile
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                Log.w(
                    TAG,
                    "NewPipe channel($channelId) extraction failed: " +
                        "${error.javaClass.simpleName}: ${error.message}",
                )
                null
            }
        }

    private fun List<org.schabi.newpipe.extractor.Image>.bestUrl(): String? =
        maxByOrNull { it.height }?.url

    private fun StreamInfoItem.toVideoSummary(
        channelId: String,
        channelName: String,
        channelAvatar: String?,
    ): VideoSummary? {
        val id = listOfNotNull(
            Regex("[?&]v=([A-Za-z0-9_-]+)").find(url)?.groupValues?.getOrNull(1),
            url.substringAfterLast("/", "").takeIf { it.length in 8..15 },
        ).firstOrNull() ?: return null
        val title = name?.takeIf { it.isNotBlank() } ?: return null
        return VideoSummary(
            videoId = id,
            title = title,
            channel = uploaderName?.takeIf { it.isNotBlank() } ?: channelName,
            thumbnailUrl = thumbnails.bestUrl()
                ?: "https://i.ytimg.com/vi/$id/hq720.jpg",
            durationText = formatVideoDuration(duration),
            viewsText = formatViewCount(viewCount),
            publishedText = localizeUploadDate(textualUploadDate),
            channelAvatarUrl = channelAvatar,
            channelId = channelId,
            live = streamType == StreamType.LIVE_STREAM,
        )
    }

    private fun String?.handleFromChannelUrl(): String? {
        val url = this ?: return null
        val handle = url.substringAfter("youtube.com/", "")
            .substringBefore("/")
            .takeIf { it.startsWith("@") && it.length > 1 }
        return handle
    }

    private fun cachedStreams(videoId: String): CachedStreams? {
        synchronized(cache) {
            val hit = cache[videoId]
            if (hit != null && System.currentTimeMillis() - hit.createdAt < CACHE_TTL_MS) {
                return hit
            }
            if (hit != null) cache.remove(videoId)
        }

        val extracted = extract(videoId) ?: return null
        synchronized(cache) { cache[videoId] = extracted }
        return extracted
    }

    private fun extract(videoId: String): CachedStreams? {
        return try {
            val service = NewPipe.getService("YouTube")
            val extractor = service.getStreamExtractor("https://www.youtube.com/watch?v=$videoId")
            val info = StreamInfo.getInfo(extractor)

            val videos = buildList {
                info.videoStreams.forEach { add(it.toTrack(muxed = true)) }
                info.videoOnlyStreams.forEach { add(it.toTrack(muxed = false)) }
            }.filter { it.height > 0 }
                .distinctBy { Triple(it.height, it.url, it.codecRank) }

            CachedStreams(
                createdAt = System.currentTimeMillis(),
                videos = videos,
                audioUrl = bestAudio(info.audioStreams),
                hlsUrl = info.hlsUrl,
                channelName = info.uploaderName?.takeIf { it.isNotBlank() },
                channelId = channelIdFromUrl(info.uploaderUrl),
                channelAvatarUrl = info.uploaderAvatars.bestUrl(),
            )
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            Log.w(
                TAG,
                "NewPipe($videoId) extraction failed: ${error.javaClass.simpleName}: ${error.message}",
            )
            null
        }
    }

    private fun VideoStream.toTrack(muxed: Boolean): VideoTrack = VideoTrack(
        url = url ?: "",
        height = height,
        mpeg4 = format == MediaFormat.MPEG_4,
        codecRank = videoCodecRank(codec, format),
        muxed = muxed,
    )

    private fun AudioStream.toTrack(): AudioTrack = AudioTrack(
        url = url ?: "",
        bitrate = averageBitrate,
        m4a = format == MediaFormat.M4A,
    )

    private fun videoCodecRank(codec: String?, format: MediaFormat?): Int = when {
        codec?.startsWith("avc", ignoreCase = true) == true -> 0 // H.264: universally supported
        format == MediaFormat.MPEG_4 -> 1
        codec?.startsWith("vp9", ignoreCase = true) == true -> 2
        codec?.startsWith("vp8", ignoreCase = true) == true -> 3
        codec?.startsWith("av01", ignoreCase = true) == true -> 4
        else -> 5
    }

    private fun bestAudio(streams: List<AudioStream>): String? =
        streams.asSequence()
            .map { it.toTrack() }
            .filter { it.url.startsWith("http") }
            .sortedWith(
                compareByDescending<AudioTrack> { it.m4a }
                    .thenByDescending { it.bitrate }
                    .thenBy { it.url.length },
            )
            .map { it.url }
            .firstOrNull()

    private fun chooseVideo(videos: List<VideoTrack>, maxHeight: Int?): VideoTrack? {
        val playable = videos.filter { it.url.startsWith("http") }
        if (playable.isEmpty()) return null

        // Prefer H.264 MP4; fall back to other codecs only when necessary.
        val preferred = playable.filter { it.codecRank <= 1 }
            .ifEmpty { playable.filter { it.codecRank <= 3 } }
            .ifEmpty { playable }

        // Auto quality: YouTube throttles video-only adaptive streams, which
        // causes endless buffering even on a fast connection. A muxed
        // (progressive) stream is not throttled, so prefer it in auto mode.
        if (maxHeight == null) {
            val muxed = preferred.filter { it.muxed }
            val bestMuxed = muxed.filter { it.height <= 720 }.maxByOrNull { it.height }
                ?: muxed.minByOrNull { it.height }
            if (bestMuxed != null && bestMuxed.height >= 360) return bestMuxed
        }

        val target = maxHeight ?: 720
        val atOrBelow = preferred.filter { it.height <= target }.maxByOrNull { it.height }
        return atOrBelow
            ?: preferred.minByOrNull { it.height }
            ?: preferred.first()
    }

    private data class VideoTrack(
        val url: String,
        val height: Int,
        val mpeg4: Boolean,
        val codecRank: Int,
        val muxed: Boolean,
    )

    private data class AudioTrack(
        val url: String,
        val bitrate: Int,
        val m4a: Boolean,
    )

    private data class CachedStreams(
        val createdAt: Long,
        val videos: List<VideoTrack>,
        val audioUrl: String?,
        val hlsUrl: String?,
        val channelName: String? = null,
        val channelId: String? = null,
        val channelAvatarUrl: String? = null,
    )

    private fun channelIdFromUrl(url: String?): String? {
        if (url.isNullOrBlank()) return null
        Regex("(UC[0-9A-Za-z_-]{10,})").find(url)?.let { return it.groupValues[1] }
        return url.substringAfter("/channel/", "").substringBefore("/")
            .takeIf { it.isNotBlank() }
    }

    private class OkHttpDownloader(
        private val client: OkHttpClient,
    ) : Downloader() {

        override fun execute(request: Request): Response {
            val body = request.dataToSend()?.toRequestBody()
            val builder = okhttp3.Request.Builder()
                .url(request.url())
                .method(request.httpMethod(), body)
                .header("User-Agent", USER_AGENT)

            request.headers().forEach { (name, values) ->
                builder.removeHeader(name)
                values.forEach { value -> builder.addHeader(name, value) }
            }

            client.newCall(builder.build()).execute().use { response ->
                if (response.code == 429) {
                    throw ReCaptchaException("reCaptcha Challenge requested", request.url())
                }
                return Response(
                    response.code,
                    response.message,
                    response.headers.toMultimap(),
                    response.body?.string(),
                    response.request.url.toString(),
                )
            }
        }
    }
}
