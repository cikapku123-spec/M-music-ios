package com.mmusic.data

import java.util.Locale

/** Short channel identity, enough to render a header while the page loads. */
data class ChannelSummary(
    val id: String,
    val name: String,
    val avatarUrl: String? = null,
)

/** Full YouTube channel page: banner, identity and uploaded videos. */
data class ChannelProfile(
    val channel: ChannelSummary,
    val bannerUrl: String? = null,
    val subscriberCountText: String? = null,
    val videoCountText: String? = null,
    val handleText: String? = null,
    val description: String? = null,
    val verified: Boolean = false,
    val videos: List<VideoSummary> = emptyList(),
)

/** "12,4 jt subscriber" — Indonesian short number formatting. */
fun formatSubscriberCount(count: Long): String? {
    val number = formatShortCount(count) ?: return null
    return "$number subscriber"
}

/** "1,2 jt x ditonton" — Indonesian short number formatting. */
fun formatViewCount(count: Long): String? {
    val number = formatShortCount(count) ?: return null
    return "$number x ditonton"
}

private fun formatShortCount(count: Long): String? {
    if (count < 0) return null
    val locale = Locale("id", "ID")
    val value = when {
        count >= 1_000_000_000L -> count / 1_000_000_000.0 to "mld"
        count >= 1_000_000L -> count / 1_000_000.0 to "jt"
        count >= 1_000L -> count / 1_000.0 to "rb"
        else -> return count.toString()
    }
    var text = String.format(locale, "%.1f", value.first)
    text = text.removeSuffix(",0")
    return "$text ${value.second}"
}

/** Translates NewPipe's English relative dates ("3 months ago") to Indonesian. */
fun localizeUploadDate(text: String?): String? {
    if (text.isNullOrBlank()) return null
    return text
        .replace(Regex("(\\d+)\\s+seconds?\\s+ago"), "$1 detik lalu")
        .replace(Regex("(\\d+)\\s+minutes?\\s+ago"), "$1 menit lalu")
        .replace(Regex("(\\d+)\\s+hours?\\s+ago"), "$1 jam lalu")
        .replace(Regex("(\\d+)\\s+days?\\s+ago"), "$1 hari lalu")
        .replace(Regex("(\\d+)\\s+weeks?\\s+ago"), "$1 minggu lalu")
        .replace(Regex("(\\d+)\\s+months?\\s+ago"), "$1 bulan lalu")
        .replace(Regex("(\\d+)\\s+years?\\s+ago"), "$1 tahun lalu")
        .replace("a day ago", "1 hari lalu")
        .replace("an hour ago", "1 jam lalu")
        .replace("a minute ago", "1 menit lalu")
        .replace("a second ago", "1 detik lalu")
        .replace("a week ago", "1 minggu lalu")
        .replace("a month ago", "1 bulan lalu")
        .replace("a year ago", "1 tahun lalu")
}

/** "1:04:32" / "4:32" for a duration in seconds. */
fun formatVideoDuration(seconds: Long): String? {
    if (seconds <= 0L) return null
    val hours = seconds / 3600L
    val minutes = (seconds % 3600L) / 60L
    val secs = seconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, secs)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, secs)
    }
}
