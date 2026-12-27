package com.mmusic.data

import com.metrolist.innertubex.sabr.SabrBootstrap

/** A single YouTube video in the Video tab feed. */
data class VideoSummary(
    val videoId: String,
    val title: String,
    val channel: String,
    val thumbnailUrl: String?,
    val durationText: String?,
    val viewsText: String?,
    val publishedText: String?,
    val channelAvatarUrl: String? = null,
    val channelId: String? = null,
    val live: Boolean = false,
    /** True for genuine Shorts entries (reel/lockup), not regular videos. */
    val isShort: Boolean = false,
)

data class VideoPage(
    val items: List<VideoSummary>,
    val continuation: String? = null,
)

/** Direct playback URLs for a YouTube video (audio and/or video tracks). */
data class ResolvedVideo(
    val videoUrl: String?,
    val audioUrl: String?,
    val videoHeaders: Map<String, String>,
    val audioHeaders: Map<String, String>,
    val heights: List<Int> = emptyList(),
    val selectedHeight: Int? = null,
    /** SABR session for videos whose only playable streams use YouTube's SABR protocol. */
    val sabrVideoBootstrap: SabrBootstrap? = null,
    val sabrAudioBootstrap: SabrBootstrap? = null,
    /** Uploader channel info reported by the extractor, when available. */
    val channelName: String? = null,
    val channelId: String? = null,
    val channelAvatarUrl: String? = null,
)

/** Extra metadata shown on the video watch page. */
data class VideoDetails(
    val description: String? = null,
    val subscriberCountText: String? = null,
    val channelAvatarUrl: String? = null,
    val viewCountText: String? = null,
    val dateText: String? = null,
    val channelId: String? = null,
    val channelName: String? = null,
)

/** Metadata line under a video: "1,2 jt x ditonton • 3 hari lalu". */
val VideoSummary.metaLine: String
    get() {
        val parts = listOfNotNull(
            viewsText?.takeIf { it.isNotBlank() },
            publishedText?.takeIf { it.isNotBlank() },
        )
        return if (parts.isEmpty()) channel else parts.joinToString(" • ")
    }

fun VideoSummary.toOnlineSong(): OnlineSong =
    OnlineSong(
        videoId = videoId,
        title = title,
        artist = channel,
        durationSeconds = parseVideoDuration(durationText),
        thumbnailUrl = thumbnailUrl,
    )

private fun parseVideoDuration(text: String?): Int? {
    val value = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (!value.contains(':')) return null
    var total = 0
    for (part in value.split(':')) {
        val number = part.toIntOrNull() ?: return null
        total = total * 60 + number
    }
    return total
}
