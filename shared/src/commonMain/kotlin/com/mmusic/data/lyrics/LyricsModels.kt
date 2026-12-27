package com.mmusic.data.lyrics

/** One karaoke word/syllable with its own timing. Ported from Metrolist's lyrics model. */
data class LyricWord(
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val hasTrailingSpace: Boolean = true,
)

data class LyricLine(
    val timeMs: Long,
    val endMs: Long?,
    val text: String,
    val words: List<LyricWord> = emptyList(),
)

data class Lyrics(
    val lines: List<LyricLine>,
    val synced: Boolean,
    val provider: String,
) {
    val hasWordTiming: Boolean
        get() = lines.any { it.words.isNotEmpty() }
}
