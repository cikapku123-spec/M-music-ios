package com.mmusic.ui.components

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URL
import kotlin.math.max

/** Extracts the dominant (most frequent bucket) color of the artwork. */
@Composable
fun rememberDominantColor(model: Uri?): Color? {
    val context = LocalContext.current
    var dominant by remember(model) { mutableStateOf<Color?>(null) }

    LaunchedEffect(model) {
        dominant = if (model == null) {
            null
        } else {
            withContext(Dispatchers.IO) { extractDominantColor(context, model) }
        }
    }
    return dominant
}

private fun extractDominantColor(context: Context, uri: Uri): Color? = runCatching {
    val stream = if (uri.scheme == "http" || uri.scheme == "https") {
        URL(uri.toString()).openStream()
    } else {
        context.contentResolver.openInputStream(uri)
    } ?: return null

    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeStream(stream, null, bounds)
    stream.close()

    var sample = 1
    while (bounds.outWidth / (sample * 2) >= 96 && bounds.outHeight / (sample * 2) >= 96) {
        sample *= 2
    }
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val input = if (uri.scheme == "http" || uri.scheme == "https") {
        URL(uri.toString()).openStream()
    } else {
        context.contentResolver.openInputStream(uri)
    } ?: return null
    val bitmap = BitmapFactory.decodeStream(input, null, options) ?: return null
    input.close()

    val targetWidth = 48
    val targetHeight = max(1, (48L * bitmap.height / max(1, bitmap.width)).toInt())
    val scaled = android.graphics.Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)

    data class Bucket(var count: Long = 0, var r: Long = 0, var g: Long = 0, var b: Long = 0)

    val buckets = HashMap<Int, Bucket>()
    for (y in 0 until scaled.height) {
        for (x in 0 until scaled.width) {
            val pixel = scaled.getPixel(x, y)
            val r = android.graphics.Color.red(pixel)
            val g = android.graphics.Color.green(pixel)
            val b = android.graphics.Color.blue(pixel)
            val key = ((r shr 5) shl 10) or ((g shr 5) shl 5) or (b shr 5)
            val bucket = buckets.getOrPut(key) { Bucket() }
            bucket.count++
            bucket.r += r
            bucket.g += g
            bucket.b += b
        }
    }

    fun Bucket.average(): Triple<Int, Int, Int> = Triple(
        (r / count).toInt(),
        (g / count).toInt(),
        (b / count).toInt(),
    )

    fun Bucket.luminance(): Float {
        val (r, g, b) = average()
        return (0.2126f * r + 0.7152f * g + 0.0722f * b) / 255f
    }

    val best = buckets.values
        .filter { it.luminance() in 0.08f..0.92f }
        .maxByOrNull { it.count }
        ?: buckets.values.maxByOrNull { it.count }
        ?: return null

    val (r, g, b) = best.average()
    Color(red = r / 255f, green = g / 255f, blue = b / 255f)
}.getOrNull()

/** Readable content color on top of a dominant cover color. */
fun Color.onTopOfCover(): Color = if (luminance() > 0.55f) Color.Black else Color.White

fun Color.dimOnCover(): Color = onTopOfCover().copy(alpha = 0.62f)
