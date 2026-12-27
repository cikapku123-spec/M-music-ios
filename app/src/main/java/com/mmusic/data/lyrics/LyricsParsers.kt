package com.mmusic.data.lyrics

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader

/**
 * TTML + LRC parsing, ported/trimmed from Metrolist's BetterLyricsProvider
 * (GPL-3.0). Supports Apple-style word-level TTML (begin/end on spans).
 */

private val TIME_TAG = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
private val WORD_TAG = Regex("""<(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?>""")
private val OFFSET_TAG = Regex("""\[offset:([+-]?\d+)]""")
private val SKIP_ROLES = setOf("x-bg", "x-translation", "x-roman")
private const val FALLBACK_LINE_MS = 5_000L

fun parseTtml(ttml: String, provider: String): Lyrics? {
    if (ttml.isBlank()) return null
    return runCatching { parseTtmlInternal(ttml, provider) }.getOrNull()
}

private fun parseTtmlInternal(ttml: String, provider: String): Lyrics? {
    val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
    val parser = factory.newPullParser()
    parser.setInput(StringReader(ttml))

    val lines = mutableListOf<LyricLine>()
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
        if (event == XmlPullParser.START_TAG && parser.name == "p") {
            parseParagraph(parser, lines)
        }
        event = try {
            parser.next()
        } catch (_: Exception) {
            break
        }
    }

    if (lines.isEmpty()) {
        val plain = ttml
            .replace(Regex("""<(script|style)[^>]*>.*?</\1>""", RegexOption.DOT_MATCHES_ALL), " ")
            .replace(Regex("<[^>]+>"), "\n")
            .replace(Regex("&amp;", RegexOption.IGNORE_CASE), "&")
            .replace(Regex("&quot;", RegexOption.IGNORE_CASE), "\"")
            .replace(Regex("&#39;|&apos;", RegexOption.IGNORE_CASE), "'")
            .replace(Regex("&lt;", RegexOption.IGNORE_CASE), "<")
            .replace(Regex("&gt;", RegexOption.IGNORE_CASE), ">")
        return parsePlain(plain, provider)
    }

    val timed = lines.sortedBy { it.timeMs }
    val completed = timed.mapIndexed { index, line ->
        val lastWordEnd = line.words.maxOfOrNull { it.endMs }
        val end = line.endMs
            ?: lastWordEnd
            ?: timed.getOrNull(index + 1)?.timeMs?.takeIf { it > line.timeMs }
            ?: (line.timeMs + FALLBACK_LINE_MS)
        if (end > line.timeMs) line.copy(endMs = end) else line
    }
    return Lyrics(completed, synced = true, provider = provider)
}

private class SpanBuf(
    val role: String?,
    val begin: String?,
    val end: String?,
    val text: StringBuilder,
)

private fun parseParagraph(parser: XmlPullParser, out: MutableList<LyricLine>) {
    val begin = attr(parser, "begin") ?: return
    val startSec = parseTime(begin) ?: return
    val endSec = attr(parser, "end")?.let(::parseTime)

    val words = mutableListOf<LyricWord>()
    val plain = StringBuilder()
    var depth = 0
    var span: SpanBuf? = null

    while (true) {
        val event = try {
            parser.next()
        } catch (_: Exception) {
            break
        }
        if (event == XmlPullParser.END_DOCUMENT) break
        if (event == XmlPullParser.END_TAG && parser.name == "p" && depth == 0) break

        when (event) {
            XmlPullParser.TEXT -> {
                val text = parser.text ?: ""
                if (text.isEmpty()) continue
                if (depth > 0) {
                    span?.text?.append(text)
                } else {
                    if (text.any { it.isWhitespace() } && words.isNotEmpty()) {
                        val last = words.lastIndex
                        words[last] = words[last].copy(hasTrailingSpace = true)
                    }
                    if (text.isNotBlank()) plain.append(text)
                }
            }

            XmlPullParser.START_TAG -> {
                if (parser.name == "span") {
                    if (depth == 0) {
                        span = SpanBuf(
                            role = attr(parser, "role"),
                            begin = attr(parser, "begin"),
                            end = attr(parser, "end"),
                            text = StringBuilder(),
                        )
                    }
                    depth++
                }
            }

            XmlPullParser.END_TAG -> {
                if (parser.name == "span") {
                    depth--
                    if (depth <= 0) {
                        depth = 0
                        span?.let { s ->
                            val b = s.begin?.let(::parseTime)
                            val e = s.end?.let(::parseTime)
                            val raw = s.text.toString()
                            if (s.role !in SKIP_ROLES && b != null && e != null && raw.isNotBlank()) {
                                val trailing = raw.lastOrNull()?.isWhitespace() == true
                                words.add(
                                    LyricWord(
                                        text = raw.trim(),
                                        startMs = (b * 1000).toLong(),
                                        endMs = (e * 1000).toLong(),
                                        hasTrailingSpace = trailing,
                                    )
                                )
                            } else if (raw.isNotBlank() && s.role !in SKIP_ROLES) {
                                plain.append(raw)
                            }
                        }
                        span = null
                    }
                }
            }
        }
    }

    val text = if (words.isNotEmpty()) buildLineText(words) else plain.toString().trim()
    if (text.isBlank()) return

    out.add(
        LyricLine(
            timeMs = (startSec * 1000).toLong(),
            endMs = endSec?.let { (it * 1000).toLong() },
            text = text,
            words = words,
        )
    )
}

private fun buildLineText(words: List<LyricWord>): String = buildString {
    words.forEachIndexed { index, word ->
        append(word.text)
        if (word.hasTrailingSpace && index < words.lastIndex) append(' ')
    }
}.trim()

private fun attr(parser: XmlPullParser, name: String): String? {
    for (i in 0 until parser.attributeCount) {
        val attrName = parser.getAttributeName(i) ?: continue
        if (attrName == name || attrName.endsWith(":$name")) {
            return parser.getAttributeValue(i)
        }
    }
    return null
}

/** Accepts "12.5", "00:12.500", "1:02:03.250", "250ms", "12.5s". */
private fun parseTime(raw: String): Double? {
    val time = raw.trim()
    if (time.isEmpty()) return null
    if (time.endsWith("ms")) {
        return time.dropLast(2).toDoubleOrNull()?.div(1000.0)
    }
    val numeric = if (time.endsWith("s") || time.endsWith("m") || time.endsWith("h")) time.dropLast(1) else time
    val parts = numeric.split(':')
    return try {
        when (parts.size) {
            1 -> numeric.toDoubleOrNull()
            2 -> parts[0].toDouble() * 60.0 + parts[1].toDouble()
            3 -> parts[0].toDouble() * 3600.0 + parts[1].toDouble() * 60.0 + parts[2].toDouble()
            else -> null
        }
    } catch (_: NumberFormatException) {
        null
    }
}

fun parseLrc(lrc: String, provider: String): Lyrics? {
    if (lrc.isBlank()) return null

    val offset = OFFSET_TAG.find(lrc)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
    val rawLines = mutableListOf<Pair<Long, String>>()

    lrc.lineSequence().forEach { raw ->
        val line = raw.trim()
        if (line.isEmpty()) return@forEach
        val matches = TIME_TAG.findAll(line).toList()
        if (matches.isEmpty()) return@forEach
        val text = line.substring(matches.last().range.last + 1).trim()
        if (text.isEmpty()) return@forEach
        matches.forEach { match ->
            rawLines.add(timeOf(match) + offset to text)
        }
    }

    if (rawLines.isEmpty()) {
        return parsePlain(lrc, provider)
    }

    val sorted = rawLines.sortedBy { it.first }
    val lines = sorted.mapIndexed { index, (ms, text) ->
        val words = parseEnhancedWords(text, offset, sorted.getOrNull(index + 1)?.first)
        LyricLine(
            timeMs = ms,
            endMs = sorted.getOrNull(index + 1)?.first?.takeIf { it > ms } ?: (ms + FALLBACK_LINE_MS),
            text = if (words.isNotEmpty()) buildLineText(words) else text,
            words = words,
        )
    }
    return Lyrics(lines, synced = true, provider = provider)
}

private fun parseEnhancedWords(text: String, offset: Long, nextLineMs: Long?): List<LyricWord> {
    val matches = WORD_TAG.findAll(text).toList()
    if (matches.isEmpty()) return emptyList()

    val words = mutableListOf<LyricWord>()
    matches.forEachIndexed { index, match ->
        val segmentEnd = matches.getOrNull(index + 1)?.range?.first ?: text.length
        val segment = text.substring(match.range.last + 1, segmentEnd)
        if (segment.isNotBlank()) {
            val start = timeOf(match) + offset
            val nextStart = matches.getOrNull(index + 1)?.let { timeOf(it) + offset }
            words.add(
                LyricWord(
                    text = segment.trim(),
                    startMs = start,
                    endMs = nextStart ?: nextLineMs ?: (start + 1_000L),
                    hasTrailingSpace = segment.lastOrNull()?.isWhitespace() == true,
                )
            )
        }
    }
    if (words.isEmpty()) return emptyList()

    // Close the last word on the next line's start when available.
    return words.mapIndexed { index, word ->
        if (index == words.lastIndex && nextLineMs != null && nextLineMs > word.startMs) {
            word.copy(endMs = nextLineMs)
        } else if (word.endMs <= word.startMs) {
            word.copy(endMs = word.startMs + 500L)
        } else {
            word
        }
    }
}

private fun timeOf(match: MatchResult): Long {
    val minutes = match.groupValues[1].toLongOrNull() ?: 0L
    val seconds = match.groupValues[2].toLongOrNull() ?: 0L
    val fractionRaw = match.groupValues[3]
    val fraction = when (fractionRaw.length) {
        0 -> 0L
        1 -> fractionRaw.toLongOrNull()?.times(100) ?: 0L
        2 -> fractionRaw.toLongOrNull()?.times(10) ?: 0L
        else -> fractionRaw.take(3).toLongOrNull() ?: 0L
    }
    return minutes * 60_000L + seconds * 1_000L + fraction
}

fun parsePlain(text: String, provider: String): Lyrics? {
    val lines = text
        .replace("\r\n", "\n")
        .split('\n')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
    if (lines.isEmpty()) return null
    return Lyrics(
        lines = lines.map { LyricLine(timeMs = -1L, endMs = null, text = it) },
        synced = false,
        provider = provider,
    )
}
