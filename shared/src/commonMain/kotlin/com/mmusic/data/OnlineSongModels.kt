package com.mmusic.data

/** A song from YouTube Music. Pure Kotlin model shared by Android and iOS. */
data class OnlineSong(
    val videoId: String,
    val title: String,
    val artist: String,
    val durationSeconds: Int?,
    val thumbnailUrl: String?,
    val album: String? = null,
)

/** Public share link: opens the app (App Link) and plays the song, or the web page and plays there if the app is not installed. */
fun songShareUrl(videoId: String, title: String): String =
    "https://musicm.pages.dev/laguid/${percentEncode(title.lowercase())}/play/$videoId"

/** Percent-encodes like Android's Uri.encode (unreserved chars kept). */
private fun percentEncode(value: String): String {
    val out = StringBuilder()
    for (byte in value.encodeToByteArray()) {
        val c = byte.toInt().coerceAtLeast(0)
        val ch = c.toChar()
        val unreserved = ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' ||
            ch == '-' || ch == '_' || ch == '.' || ch == '~'
        if (unreserved) {
            out.append(ch)
        } else {
            out.append('%').append(c.toString(16).uppercase().padStart(2, '0'))
        }
    }
    return out.toString()
}

data class ResolvedAudio(
    val url: String,
    val headers: Map<String, String>,
)
