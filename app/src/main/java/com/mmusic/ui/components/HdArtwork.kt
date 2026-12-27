package com.mmusic.ui.components

import android.app.ActivityManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.compose.SubcomposeAsyncImage

/**
 * Ordered HD candidates for an artwork model. YouTube search thumbnails are
 * tiny (60-226px) and look terrible stretched full-screen, so upgrade them:
 * ytimg -> maxresdefault/hqdefault, googleusercontent -> w1200-h1200.
 */
fun hdArtworkCandidates(model: Any?, hd: Boolean = true): List<Any> {
    if (model == null) return emptyList()
    val raw = model.toString()

    // Local files (profile photo/banner, saved covers) keep the same path when
    // they are rewritten, and Coil keys its cache by URI string. Append the
    // file's write time so a replaced image is never served from the cache.
    if (raw.startsWith("file://")) {
        val file = runCatching {
            android.net.Uri.parse(raw).path?.let { java.io.File(it) }
        }.getOrNull()
        if (file != null && file.exists()) {
            return listOf("${raw.substringBefore('?')}?v=${file.lastModified()}")
        }
    }

    if (raw.contains("ytimg.com/vi/")) {
        val videoId = raw.substringAfter("/vi/").substringBefore("/")
        if (videoId.isNotBlank()) {
            // Low-RAM phones start at hqdefault: maxres (1280px) decodes are
            // heavy full-screen and gain little behind the artwork overlay.
            return if (hd) {
                listOf(
                    "https://i.ytimg.com/vi/$videoId/maxresdefault.jpg",
                    "https://i.ytimg.com/vi/$videoId/sddefault.jpg",
                    "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                    raw,
                )
            } else {
                listOf(
                    "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                    raw,
                )
            }
        }
    }

    if (raw.contains("googleusercontent.com")) {
        val cap = if (hd) 1200 else 800
        var upgraded = raw
        upgraded = Regex("""=w\d+""").replace(upgraded, "=w$cap")
        upgraded = Regex("""-h\d+""").replace(upgraded, "-h$cap")
        upgraded = Regex("""=s\d+""").replace(upgraded, "=s$cap")
        if (upgraded != raw) return listOf(upgraded, raw)
    }

    return listOf(model)
}

/** Async image that walks HD candidates until one loads. */
@Composable
fun HdAsyncImage(
    model: Any?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    alpha: Float = 1f,
) {
    val imageContext = LocalContext.current
    val lowRam = remember {
        imageContext.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
    }
    val candidates = remember(model, lowRam) { hdArtworkCandidates(model, hd = !lowRam) }
    var index by remember(model) { mutableIntStateOf(0) }
    val current = candidates.getOrNull(index) ?: model

    SubcomposeAsyncImage(
        model = current,
        contentDescription = contentDescription,
        modifier = modifier,
        contentScale = contentScale,
        alpha = alpha,
        loading = {
            CoverPlaceholderImage()
        },
        error = {
            if (index < candidates.lastIndex) {
                LaunchedEffect(index) { index++ }
            } else {
                CoverPlaceholderImage()
            }
        },
    )
}
