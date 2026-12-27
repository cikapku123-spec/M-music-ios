package com.mmusic.ui.poster

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Redo
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mmusic.R
import com.mmusic.data.OnlineSong
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import com.mmusic.ui.components.HdAsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Card pose in Auralys' 1080x1920 canvas units, ported from its
 * PosterLayoutMath/PosterGeometry: centre x/y, scale, z-rotation, tiltX.
 * Card local size there is 440x660 (half extents 220x330).
 */
private data class AuralysCardPose(
    val x: Float,
    val y: Float,
    val scale: Float,
    val rotation: Float,
    val tiltX: Float,
)

private fun auralysPoses(layout: String, countIn: Int): List<AuralysCardPose> {
    val count = countIn.coerceIn(1, 5)
    val mid = (count - 1) / 2f
    return when (layout) {
        "Tumpuk" -> {
            val scale = listOf(0.9f, 0.85f, 0.8f, 0.74f, 0.68f)[count - 1]
            List(count) { i ->
                val angle = (i - mid) * 15f
                val rad = Math.toRadians(angle.toDouble())
                AuralysCardPose(
                    x = 540f + (Math.sin(rad) * 580.0).toFloat(),
                    y = 1060f - (Math.cos(rad) * 580.0).toFloat(),
                    scale = scale,
                    rotation = angle,
                    tiltX = -angle / 3f,
                )
            }
        }
        "Deret" -> {
            val scale = listOf(0.95f, 0.9f, 0.78f, 0.6f, 0.5f)[count - 1]
            val spacing = if (count == 1) 0f else 1000f / count
            List(count) { i ->
                val f = if (count == 1) 0f else (i - mid) / mid
                AuralysCardPose(
                    x = (i - mid) * spacing + 540f,
                    y = 22f * f * f + (660f * scale) / 2f + 150f,
                    scale = scale,
                    rotation = f * 3f,
                    tiltX = f * -15f,
                )
            }
        }
        "Kolom" -> {
            val scale = listOf(0.8f, 0.66f, 0.58f, 0.5f, 0.47f)[count - 1]
            val step = 739.2f * scale
            val cx = if (count <= 2) 780f else 835f
            List(count) { i ->
                AuralysCardPose(
                    x = cx,
                    y = (i - mid) * step + 960f,
                    scale = scale,
                    rotation = 3f,
                    tiltX = -18f,
                )
            }
        }
        "Kolase" -> {
            val scale = 0.78f
            val stepX = 440f * scale + 36f
            val stepY = 660f * scale + 36f
            List(count) { i ->
                val col = i % 2
                val row = i / 2
                AuralysCardPose(
                    x = 540f + (col - 0.5f) * stepX,
                    y = 851f + (row - 0.5f) * stepY,
                    scale = scale,
                    rotation = if (col == 0) -4f else 4f,
                    tiltX = if (col == 0) 20f else -20f,
                )
            }
        }
        else -> when (count) { // Orbit (Auralys' 9:16 special case, exact values)
            5 -> listOf(
                AuralysCardPose(235f, 470f, 0.74f, -6f, 28f),
                AuralysCardPose(850f, 395f, 0.74f, 6f, -28f),
                AuralysCardPose(225f, 1400f, 0.76f, 4f, 30f),
                AuralysCardPose(860f, 1335f, 0.76f, -4f, -30f),
                AuralysCardPose(540f, 800f, 0.76f, 0f, 0f),
            )
            4 -> listOf(
                AuralysCardPose(275f, 540f, 0.86f, -5f, 26f),
                AuralysCardPose(810f, 455f, 0.86f, 5f, -26f),
                AuralysCardPose(250f, 1350f, 0.86f, 4f, 28f),
                AuralysCardPose(850f, 1285f, 0.86f, -4f, -28f),
            )
            3 -> listOf(
                AuralysCardPose(275f, 540f, 0.86f, -5f, 26f),
                AuralysCardPose(810f, 455f, 0.86f, 5f, -26f),
                AuralysCardPose(250f, 1350f, 0.86f, 4f, 28f),
            )
            2 -> listOf(
                AuralysCardPose(275f, 560f, 0.88f, -5f, 26f),
                AuralysCardPose(805f, 480f, 0.88f, 5f, -26f),
            )
            else -> listOf(AuralysCardPose(330f, 720f, 0.98f, -5f, 24f))
        }
    }
}

/** Auralys PosterGeometry.progressOf: stable per-song progress from its id hash. */
private fun auralysProgress(id: String): Float {
    var h = 17
    for (c in id) h = h * 31 + c.code
    return ((Int.MAX_VALUE and h) % 51) / 100f + 0.2f
}

/** Auralys PosterGeometry.clock: "m:ss". */
private fun posterClock(seconds: Int): String {
    val s = seconds.coerceAtLeast(0)
    return "${s / 60}:" + (s % 60).toString().padStart(2, '0')
}

/** One draggable emoji/text sticker placed on the poster (Auralys-style). */
private data class PosterSticker(
    val text: String,
    val offset: Offset = Offset(120f, 180f),
    val sizeSp: Float = 36f,
    val rotation: Float = 0f,
)

/**
 * Colour grade with the exact parameters from Auralys' PosterTone.spec():
 * contrast, per-channel gamma/toe/white tone-curve points, and saturation.
 * Applied to the exported bitmap via [applyAuralysGrade].
 */
private enum class PosterGrade(
    val label: String,
    val contrast: Float,
    val gamma: List<Float>,
    val toe: List<Float>,
    val white: List<Float>,
    val sat: Float,
) {
    ASLI("Asli", 0f, listOf(1f, 1f, 1f), listOf(0f, 0f, 0f), listOf(1f, 1f, 1f), 1f),
    HANGAT("Hangat", 0.2f, listOf(0.965f, 0.995f, 1.05f), listOf(0.016f, 0.012f, 0.014f), listOf(0.995f, 0.972f, 0.918f), 0.97f),
    DINGIN("Dingin", 0.16f, listOf(1.045f, 1.0f, 0.965f), listOf(0.008f, 0.016f, 0.032f), listOf(0.935f, 0.972f, 0.998f), 0.93f),
    NEON("Neon", 0.3f, listOf(1.0f, 1.035f, 0.975f), listOf(0.014f, 0.008f, 0.042f), listOf(0.992f, 0.948f, 0.985f), 1.06f),
    FILM("Film", 0.06f, listOf(0.985f, 0.99f, 1.025f), listOf(0.058f, 0.062f, 0.07f), listOf(0.975f, 0.952f, 0.9f), 0.86f),
}

/** Builds the 3x256 tone-curve LUT exactly like Auralys' PosterTone table. */
private fun auralysGradeTable(grade: PosterGrade): Array<IntArray> =
    Array(3) { channel ->
        IntArray(256) { i ->
            val x = (i / 255f).coerceIn(0f, 1f)
            var pow = x.pow(grade.gamma[channel])
            val d = grade.contrast + 1f
            val pow2 = pow.pow(d)
            val pow3 = (1f - pow).pow(d) + pow2
            if (pow3 > 1e-9f) pow = pow2 / pow3
            val toe = grade.toe[channel]
            val white = grade.white[channel]
            (((white - toe) * pow + toe) * 4080f).roundToInt().coerceIn(0, 4080) / 16
        }
    }

/** Applies the Auralys tone curve + saturation to an exported poster bitmap. */
private fun applyAuralysGrade(src: Bitmap, grade: PosterGrade): Bitmap {
    if (grade == PosterGrade.ASLI) return src
    val table = auralysGradeTable(grade)
    val w = src.width
    val h = src.height
    val pixels = IntArray(w * h)
    src.getPixels(pixels, 0, w, 0, 0, w, h)
    val sat = grade.sat
    for (idx in pixels.indices) {
        val p = pixels[idx]
        var r = table[0][(p ushr 16) and 0xFF]
        var g = table[1][(p ushr 8) and 0xFF]
        var b = table[2][p and 0xFF]
        val lum = 0.299f * r + 0.587f * g + 0.114f * b
        r = (lum + (r - lum) * sat).roundToInt().coerceIn(0, 255)
        g = (lum + (g - lum) * sat).roundToInt().coerceIn(0, 255)
        b = (lum + (b - lum) * sat).roundToInt().coerceIn(0, 255)
        pixels[idx] = (p and 0xFF000000.toInt()) or (r shl 16) or (g shl 8) or b
    }
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    out.setPixels(pixels, 0, w, 0, 0, w, h)
    return out
}

/** Undo/redo snapshot of the discrete editor controls. */
private data class PosterSnapshot(
    val grade: PosterGrade,
    val scrim: Float,
    val tiltScale: Float,
    val sparkle: Boolean,
    val shadowScale: Float,
    val stickers: List<PosterSticker>,
    val cardRotations: List<Float>,
    val fxGrain: Float = 0f,
)

/**
 * Auralys FX presets (PosterFxEdit.setPreset): grade + bloom/leak/streak/
 * sparkle/grain/rim amounts. M-Music applies grade, sparkle, and grain.
 */
private enum class PosterFxPreset(
    val label: String,
    val grade: PosterGrade,
    val grain: Float,
) {
    BERSIH("Bersih", PosterGrade.ASLI, 0f),
    SINEMA("Sinema", PosterGrade.HANGAT, 0f),
    FILM("Film", PosterGrade.FILM, 0.5f),
}

/**
 * "Poster" for a playlist: 4 tilted now-playing cards over a background
 * (blurred first cover by default, or the user's own picture), exported as a
 * PNG that can be saved to the gallery or shared.
 */
@Composable
fun PlaylistPosterDialog(
    songs: List<OnlineSong>,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val graphicsLayer = rememberGraphicsLayer()
    var customBackground by remember { mutableStateOf<ImageBitmap?>(null) }
    // Foreground subject cut out of the picked picture (person segmentation),
    // drawn in front of the cards like the Auvalys poster.
    var subject by remember { mutableStateOf<ImageBitmap?>(null) }
    var segmenting by remember { mutableStateOf(false) }
    // Free selection: nothing is picked for you; tick any songs (min. 4).
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    val four = songs.filter { it.videoId in chosen }.take(4)
    val enough = four.size >= 4
    // Editor effects
    var sparkle by remember { mutableStateOf(true) }
    var scrim by remember { mutableStateOf(0.55f) }
    var tiltScale by remember { mutableStateOf(1f) }
    var grade by remember { mutableStateOf(PosterGrade.ASLI) }
    var fxGrain by remember { mutableStateOf(0f) }
    var fxPresetName by remember { mutableStateOf("Bersih") }
    var shadowScale by remember { mutableStateOf(0.6f) }
    var caption by remember { mutableStateOf("") }
    var captionSize by remember { mutableStateOf(16f) }
    var stickers by remember { mutableStateOf<List<PosterSticker>>(emptyList()) }
    var selectedSticker by remember { mutableStateOf(-1) }

    var undoStack by remember { mutableStateOf<List<PosterSnapshot>>(emptyList()) }
    var redoStack by remember { mutableStateOf<List<PosterSnapshot>>(emptyList()) }
    // Per-card rotation: tap/drag a card to select it, then rotate just it.
    var cardRotations by remember { mutableStateOf(List(4) { 0f }) }
    var selectedCard by remember { mutableStateOf(0) }
    var ultraWide by remember { mutableStateOf(false) }
    // Auralys' exact ratio list (PosterRatio), default 9:16.
    val ratioPresets = listOf(
        "9:16 TikTok" to 9f / 16f, "16:9 YouTube" to 16f / 9f, "4:5 Instagram" to 4f / 5f,
        "1:1 Kotak" to 1f, "3:4 Potret" to 3f / 4f, "4:3 Layar" to 4f / 3f,
        "2:3 Pinterest" to 2f / 3f, "3:2 Foto" to 3f / 2f,
    )
    var ratioIndex by remember { mutableStateOf(0) }
    var posterLayout by remember { mutableStateOf("Orbit") }
    var poseShift by remember { mutableStateOf(0) }
    var exportFormat by remember { mutableStateOf("PNG") }
    var exportQuality by remember { mutableStateOf(92f) }
    var keyLight by remember { mutableStateOf(0.5f) }
    var customRatio by remember { mutableStateOf(false) }
    var customRatioValue by remember { mutableStateOf(0.8f) }
    val posterRatio = when {
        ultraWide -> 21f / 9f
        customRatio -> customRatioValue
        else -> ratioPresets[ratioIndex].second
    }

    fun takeSnapshot() = PosterSnapshot(
        grade = grade, scrim = scrim, tiltScale = tiltScale, sparkle = sparkle,
        shadowScale = shadowScale, stickers = stickers, cardRotations = cardRotations,
        fxGrain = fxGrain,
    )
    fun applySnapshot(s: PosterSnapshot) {
        grade = s.grade; scrim = s.scrim; tiltScale = s.tiltScale; sparkle = s.sparkle
        shadowScale = s.shadowScale; stickers = s.stickers; cardRotations = s.cardRotations
        fxGrain = s.fxGrain
        if (selectedSticker >= stickers.size) selectedSticker = -1
    }
    fun pushUndo() {
        undoStack = undoStack + takeSnapshot()
        redoStack = emptyList()
    }
    fun undoPoster() {
        val last = undoStack.lastOrNull() ?: return
        redoStack = redoStack + takeSnapshot()
        undoStack = undoStack.dropLast(1)
        applySnapshot(last)
    }
    fun redoPoster() {
        val last = redoStack.lastOrNull() ?: return
        undoStack = undoStack + takeSnapshot()
        redoStack = redoStack.dropLast(1)
        applySnapshot(last)
    }

    // Sliders fire continuously: remember the pre-drag state once per drag and
    // commit it to the undo stack when the drag ends.
    var pendingSnapshot by remember { mutableStateOf<PosterSnapshot?>(null) }
    fun beginPotentialChange() {
        if (pendingSnapshot == null) pendingSnapshot = takeSnapshot()
    }
    fun commitPotentialChange() {
        pendingSnapshot?.let {
            undoStack = undoStack + it
            redoStack = emptyList()
        }
        pendingSnapshot = null
    }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) { decodeImage(context, uri) }
                if (bmp != null) {
                    customBackground = bmp.asImageBitmap()
                    segmenting = true
                    val cut = segmentSubject(bmp)
                    subject = cut?.asImageBitmap()
                    segmenting = false
                }
            }
        }
    }

    fun capture(onReady: (Bitmap) -> Unit) {
        scope.launch {
            val bmp = graphicsLayer.toImageBitmap().asAndroidBitmap()
            val graded = withContext(Dispatchers.Default) { applyAuralysGrade(bmp, grade) }
            onReady(graded)
        }
    }

    // Editor tab (Auralys PosterTab order: Foto, Kartu, Gaya, Latar, Efek, Teks, Stiker, Lagu, Ekspor)
    var tabIndex by remember { mutableStateOf(1) }
    var bgMode by remember { mutableStateOf("kabur") }
    var solidIndex by remember { mutableStateOf(0) }
    var showSubject by remember { mutableStateOf(true) }
    var subjectScale by remember { mutableStateOf(0.86f) }
    var subjectOffsetX by remember { mutableStateOf(0f) }
    var subjectOffsetY by remember { mutableStateOf(0f) }
    var vignette by remember { mutableStateOf(false) }
    var cornerDp by remember { mutableStateOf(14f) }
    val posterTabs = listOf("Foto", "Kartu", "Gaya kartu", "Gaya latar", "Efek", "Teks", "Stiker", "Lagu", "Ekspor")
    val solidColors = listOf(
        "Hitam" to Color(0xFF14131A),
        "Ungu tua" to Color(0xFF2A2140),
        "Biru malam" to Color(0xFF14213D),
        "Merah tua" to Color(0xFF3D1414),
        "Hijau tua" to Color(0xFF143D2B),
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                // Top bar like Auralys' editor: back, title, undo/redo, close.
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "Kembali")
                    }
                    Text(
                        text = "Poster lagu",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(enabled = undoStack.isNotEmpty(), onClick = { undoPoster() }) {
                        Icon(Icons.Rounded.Undo, contentDescription = "Urungkan")
                    }
                    IconButton(
                        enabled = enough,
                        onClick = {
                            capture { bmp ->
                                val uri = savePoster(context, bmp, exportFormat, exportQuality.toInt())
                                if (uri != null) sharePoster(context, uri) else Toast.makeText(
                                    context, "Gagal membuat poster", Toast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = "Bagikan")
                    }
                    TextButton(
                        enabled = enough,
                        onClick = {
                            capture { bmp ->
                                val uri = savePoster(context, bmp, exportFormat, exportQuality.toInt())
                                Toast.makeText(
                                    context,
                                    if (uri != null) "Disimpan" else "Poster tidak bisa disimpan.",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                    ) { Text("Simpan") }
                }

                // Live preview, weight-filled like Auralys' PosterEditor canvas
                // (Box(weight 1f) with 12dp/6dp padding, poster letterboxed inside).
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val previewW = if (maxWidth / posterRatio <= maxHeight) maxWidth else maxHeight * posterRatio
                        val previewH = previewW / posterRatio
                        Box(
                            Modifier
                                .align(Alignment.Center)
                                .width(previewW)
                                .height(previewH)
                                .clip(RoundedCornerShape(18.dp))
                            .drawWithContent {
                                graphicsLayer.record { this@drawWithContent.drawContent() }
                                drawLayer(graphicsLayer)
                            },
                    ) {
                        PosterBackground(customBackground, four.firstOrNull(), scrim, bgMode, solidColors[solidIndex].second)
                        PosterCards(
                            songs = four,
                            tiltScale = tiltScale,
                            cardRotations = cardRotations,
                            selectedCard = selectedCard,
                            onSelectCard = { selectedCard = it },
                            ultraWide = ultraWide,
                            shadowElevation = (shadowScale * 28f).dp,
                            cornerDp = cornerDp.dp,
                            layout = posterLayout,
                            poseShift = poseShift,
                        )
                        PosterGradeOverlay(grade, fxGrain, vignette)
                        if (sparkle) SparkleOverlay(intensity = keyLight * 2f)
                        if (showSubject) {
                            subject?.let { bmp ->
                                // Subject stands in the centre-front of the
                                // poster (like the Auralys reference), sized by
                                // height with its own aspect ratio preserved.
                                val ratio = bmp.width.toFloat() / bmp.height.toFloat().coerceAtLeast(1f)
                                Image(
                                    bmp,
                                    contentDescription = null,
                                    contentScale = ContentScale.FillBounds,
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .offset(x = subjectOffsetX.dp, y = subjectOffsetY.dp)
                                        .fillMaxHeight(subjectScale.coerceIn(0.2f, 1f))
                                        .aspectRatio(ratio),
                                )
                            }
                        }
                        stickers.forEachIndexed { index, sticker ->
                            Text(
                                text = sticker.text,
                                fontSize = sticker.sizeSp.sp,
                                modifier = Modifier
                                    .offset {
                                        IntOffset(
                                            sticker.offset.x.roundToInt(),
                                            sticker.offset.y.roundToInt(),
                                        )
                                    }
                                    .rotate(sticker.rotation)
                                    .pointerInput(index) {
                                        detectDragGestures(
                                            onDragStart = { selectedSticker = index },
                                        ) { change, amount ->
                                            change.consume()
                                            stickers = stickers.toMutableList().also {
                                                it[index] = it[index].copy(
                                                    offset = it[index].offset + amount,
                                                )
                                            }
                                        }
                                    },
                            )
                        }
                        if (caption.isNotBlank()) {
                            Text(
                                text = caption,
                                color = Color.White,
                                fontSize = captionSize.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 46.dp, start = 24.dp, end = 24.dp),
                            )
                        }
                        PosterBrand(Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp))
                        }
                        if (!enough) {
                            Text(
                                text = "Pilih minimal 4 lagu di tab Lagu.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 8.dp),
                            )
                        }
                    }
                }

                // Ratio row + shuffle pill, exactly like Auralys' PosterEditor.
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        itemsIndexed(ratioPresets) { idx, preset ->
                            FilterChip(
                                selected = !customRatio && !ultraWide && ratioIndex == idx,
                                onClick = { ratioIndex = idx; customRatio = false; ultraWide = false },
                                label = { Text(preset.first) },
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = {
                            pushUndo()
                            posterLayout = listOf("Orbit", "Tumpuk", "Deret", "Kolom", "Kolase").random()
                            grade = PosterGrade.entries.random()
                            fxGrain = if (grade == PosterGrade.FILM) 0.5f else 0f
                            tiltScale = 0.7f + Math.random().toFloat() * 0.6f
                            shadowScale = 0.2f + Math.random().toFloat() * 0.8f
                        },
                    ) { Text("Acak desain") }
                }

                // Tab bar (Auralys PosterTab order).
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    itemsIndexed(posterTabs) { idx, tab ->
                        FilterChip(
                            selected = tabIndex == idx,
                            onClick = { tabIndex = idx },
                            label = { Text(tab) },
                        )
                    }
                }

                // Tab sections, in Auralys' fixed-height bottom panel
                // (34% of screen height, clamped 200..330dp, surface background).
                val sectionHeight = (LocalConfiguration.current.screenHeightDp * 0.34f)
                    .coerceIn(200f, 330f).dp
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(sectionHeight)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 18.dp, vertical = 8.dp),
                    ) {
                    when (tabIndex) {
                        // ---- Foto ----
                        0 -> {
                            Text("Pilih foto untuk latar dan potongan subjeknya.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(onClick = {
                                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                }) { Text(if (customBackground == null) "Pilih foto" else "Ganti foto") }
                                if (customBackground != null) {
                                    OutlinedButton(onClick = {
                                        customBackground = null
                                        subject = null
                                    }) { Text("Hapus foto") }
                                }
                            }
                            if (segmenting) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "Memotong latar…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                                Text("Tampilkan potongan subjek", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                Switch(
                                    checked = showSubject,
                                    onCheckedChange = { showSubject = it },
                                    enabled = subject != null,
                                )
                            }
                            if (subject != null) {
                                Text("Ukuran subjek", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                                Slider(
                                    value = subjectScale,
                                    onValueChange = { subjectScale = it },
                                    valueRange = 0.4f..1f,
                                )
                                Text("Geser subjek kiri-kanan", style = MaterialTheme.typography.bodySmall)
                                Slider(
                                    value = subjectOffsetX,
                                    onValueChange = { subjectOffsetX = it },
                                    valueRange = -90f..90f,
                                )
                                Text("Geser subjek atas-bawah", style = MaterialTheme.typography.bodySmall)
                                Slider(
                                    value = subjectOffsetY,
                                    onValueChange = { subjectOffsetY = it },
                                    valueRange = -90f..90f,
                                )
                            }
                            Text(
                                "Orang yang dipotong tetap di depan kartu.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        // ---- Kartu ----
                        1 -> {
                            Text("Susunan", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(8.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(listOf("Orbit", "Tumpuk", "Deret", "Kolom")) { name ->
                                    FilterChip(
                                        selected = posterLayout == name,
                                        onClick = { posterLayout = name },
                                        label = { Text(name) },
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                listOf("Kolase", "Satu besar").forEach { name ->
                                    FilterChip(
                                        selected = posterLayout == name,
                                        onClick = { posterLayout = name },
                                        label = { Text(name) },
                                    )
                                }
                                OutlinedButton(onClick = { poseShift++ }) { Text("Susun ulang") }
                            }
                            Spacer(Modifier.height(10.dp))
                            Text("Ketuk kartu di gambar untuk memilihnya.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(8.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(4) { idx ->
                                    FilterChip(
                                        selected = selectedCard == idx,
                                        onClick = { selectedCard = idx },
                                        label = { Text("Kartu ${idx + 1}") },
                                    )
                                }
                            }
                            Text("Putar kartu terpilih", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp))
                            Slider(
                                value = cardRotations[selectedCard],
                                onValueChange = { v ->
                                    beginPotentialChange()
                                    cardRotations = cardRotations.toMutableList().also { it[selectedCard] = v }
                                },
                                onValueChangeFinished = { commitPotentialChange() },
                                valueRange = -45f..45f,
                            )
                            Text("Kemiringan kartu", style = MaterialTheme.typography.bodySmall)
                            Slider(
                                value = tiltScale,
                                onValueChange = { v -> beginPotentialChange(); tiltScale = v },
                                onValueChangeFinished = { commitPotentialChange() },
                                valueRange = 0f..1.6f,
                            )
                            Text("Sudut kartu", style = MaterialTheme.typography.bodySmall)
                            Slider(
                                value = cornerDp,
                                onValueChange = { cornerDp = it },
                                valueRange = 0f..36f,
                            )
                            Text(
                                "Geser kartu di poster untuk memindahkannya.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        // ---- Gaya ----
                        2 -> {
                            Text("Bayangan kartu", style = MaterialTheme.typography.bodySmall)
                            Slider(
                                value = shadowScale,
                                onValueChange = { v -> beginPotentialChange(); shadowScale = v },
                                onValueChangeFinished = { commitPotentialChange() },
                                valueRange = 0f..1.5f,
                            )
                            Text("Preset FX (dari Auralys)", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                                items(PosterFxPreset.entries) { fx ->
                                    FilterChip(
                                        selected = fxPresetName == fx.label,
                                        onClick = {
                                            pushUndo()
                                            fxPresetName = fx.label
                                            grade = fx.grade
                                            fxGrain = fx.grain
                                            sparkle = true
                                        },
                                        label = { Text(fx.label) },
                                    )
                                }
                            }
                            Text("Grade warna (kurva nada asli Auralys, diterapkan saat disimpan/dibagikan)", style = MaterialTheme.typography.bodySmall)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                                items(PosterGrade.entries) { g ->
                                    FilterChip(
                                        selected = grade == g,
                                        onClick = { pushUndo(); grade = g; fxPresetName = "" },
                                        label = { Text(g.label) },
                                    )
                                }
                            }
                        }
                        // ---- Latar ----
                        3 -> {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(listOf("kabur" to "Sampul kabur", "gradien" to "Gradien", "polos" to "Polos", "foto" to "Foto asli")) { (mode, label) ->
                                    FilterChip(
                                        selected = bgMode == mode,
                                        onClick = { bgMode = mode },
                                        label = { Text(label) },
                                    )
                                }
                            }
                            if (bgMode == "polos") {
                                Spacer(Modifier.height(8.dp))
                                Text("Warna latar", style = MaterialTheme.typography.bodySmall)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                                    itemsIndexed(solidColors) { idx, (name, _) ->
                                        FilterChip(
                                            selected = solidIndex == idx,
                                            onClick = { solidIndex = idx },
                                            label = { Text(name) },
                                        )
                                    }
                                }
                            }
                            Text("Kegelapan latar", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                            Slider(
                                value = scrim,
                                onValueChange = { v -> beginPotentialChange(); scrim = v },
                                onValueChangeFinished = { commitPotentialChange() },
                                valueRange = 0f..0.9f,
                            )
                            Text(
                                "Ini menggantikan foto. Orang yang dipotong tetap di depan.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        // ---- Efek ----
                        4 -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Kilau bintang", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                Switch(checked = sparkle, onCheckedChange = { pushUndo(); sparkle = it })
                            }
                            Text("Butiran film", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                            Slider(
                                value = fxGrain,
                                onValueChange = { v -> beginPotentialChange(); fxGrain = v },
                                onValueChangeFinished = { commitPotentialChange() },
                                valueRange = 0f..1f,
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Vinyet", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                Switch(checked = vignette, onCheckedChange = { vignette = it })
                            }
                            Text(
                                "Cahaya utama · ${(keyLight * 100).toInt()}%",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                            Slider(
                                value = keyLight,
                                onValueChange = { keyLight = it },
                                valueRange = 0f..1f,
                            )
                            Text(
                                "Grade Film juga menambahkan vinyet dan butiran otomatis.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        // ---- Teks ----
                        5 -> {
                            OutlinedTextField(
                                value = caption,
                                onValueChange = { caption = it.take(80) },
                                placeholder = { Text("Teksmu") },
                                singleLine = false,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (caption.isNotBlank()) {
                                Text("Ukuran teks", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp))
                                Slider(
                                    value = captionSize,
                                    onValueChange = { captionSize = it },
                                    valueRange = 10f..34f,
                                )
                            }
                        }
                        // ---- Stiker ----
                        6 -> {
                            Text("Tambah stiker (tap untuk menambah, geser di poster untuk memindahkannya)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(8.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(listOf("✨" to "Kilau", "🔥" to "Api", "🎧" to "Headphone", "🎵" to "Musik", "⭐" to "Bintang", "❤️" to "Hati", "🕊️" to "Burung", "💿" to "Piringan")) { (emoji, label) ->
                                    FilterChip(
                                        selected = false,
                                        onClick = {
                                            pushUndo()
                                            stickers = stickers + PosterSticker(
                                                text = emoji,
                                                offset = Offset(140f + stickers.size * 24f, 220f + stickers.size * 18f),
                                            )
                                            selectedSticker = stickers.lastIndex
                                        },
                                        label = { Text("$emoji $label") },
                                    )
                                }
                            }
                            if (selectedSticker in stickers.indices) {
                                val sticker = stickers[selectedSticker]
                                Text("Ukuran stiker", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp))
                                Slider(
                                    value = sticker.sizeSp,
                                    onValueChange = { v ->
                                        beginPotentialChange()
                                        stickers = stickers.toMutableList().also {
                                            it[selectedSticker] = it[selectedSticker].copy(sizeSp = v)
                                        }
                                    },
                                    onValueChangeFinished = { commitPotentialChange() },
                                    valueRange = 18f..84f,
                                )
                                Text("Putar stiker", style = MaterialTheme.typography.bodySmall)
                                Slider(
                                    value = sticker.rotation,
                                    onValueChange = { v ->
                                        beginPotentialChange()
                                        stickers = stickers.toMutableList().also {
                                            it[selectedSticker] = it[selectedSticker].copy(rotation = v)
                                        }
                                    },
                                    onValueChangeFinished = { commitPotentialChange() },
                                    valueRange = -60f..60f,
                                )
                                OutlinedButton(onClick = {
                                    pushUndo()
                                    stickers = stickers.toMutableList().also { it.removeAt(selectedSticker) }
                                    selectedSticker = -1
                                }) { Text("Hapus stiker terpilih") }
                            }
                        }
                        // ---- Lagu ----
                        7 -> {
                            Text(
                                "${chosen.size} lagu dipilih · pilih minimal 4 (bebas, tidak harus berurutan)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(onClick = {
                                chosen = songs.take(4).map { it.videoId }.toSet()
                            }) { Text("Pilih 4 pertama") }
                            Spacer(Modifier.height(8.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                songs.forEach { song ->
                                    FilterChip(
                                        selected = song.videoId in chosen,
                                        onClick = {
                                            chosen = if (song.videoId in chosen) chosen - song.videoId
                                            else chosen + song.videoId
                                        },
                                        leadingIcon = if (song.videoId in chosen) {
                                            {
                                                Icon(
                                                    Icons.Rounded.Check,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        } else null,
                                        label = {
                                            Text(
                                                song.title,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.widthIn(max = 220.dp),
                                            )
                                        },
                                    )
                                }
                            }
                        }
                        // ---- Ekspor ----
                        else -> {
                            Text(
                                "Rasio dipilih di baris atas editor.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(6.dp))
                            FilterChip(
                                selected = customRatio && !ultraWide,
                                onClick = { customRatio = !customRatio; if (customRatio) ultraWide = false },
                                label = { Text("Rasio custom") },
                            )
                            if (customRatio) {
                                Text(
                                    "Rasio custom: 1 : ${"%.2f".format(1f / customRatioValue)}",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                Slider(value = customRatioValue, onValueChange = { customRatioValue = it }, valueRange = 0.4f..2.5f)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Efek ultra wide (21:9)", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                Switch(checked = ultraWide, onCheckedChange = { ultraWide = it })
                            }
                            Spacer(Modifier.height(12.dp))
                            Text("Format", style = MaterialTheme.typography.bodySmall)
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("PNG", "JPEG").forEach { fmt ->
                                    FilterChip(
                                        selected = exportFormat == fmt,
                                        onClick = { exportFormat = fmt },
                                        label = { Text(fmt) },
                                    )
                                }
                            }
                            if (exportFormat == "JPEG") {
                                Text(
                                    "Kualitas · ${exportQuality.toInt()}%",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(top = 10.dp),
                                )
                                Slider(
                                    value = exportQuality,
                                    onValueChange = { exportQuality = it },
                                    valueRange = 10f..100f,
                                )
                            }
                            val exportW = 1080
                            val exportH = (1080f / posterRatio).toInt()
                            Text(
                                "Ukuran: $exportW × $exportH px",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                            Text(
                                "Grade warna diterapkan saat disimpan.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(enabled = enough, onClick = {
                                    capture { bmp ->
                                        val uri = savePoster(context, bmp, exportFormat, exportQuality.toInt())
                                        Toast.makeText(
                                            context,
                                            if (uri != null) "Poster disimpan ke galeri" else "Gagal menyimpan poster",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                }) { Text("Simpan") }
                                Button(enabled = enough, onClick = {
                                    capture { bmp ->
                                        val uri = savePoster(context, bmp, exportFormat, exportQuality.toInt())
                                        if (uri != null) sharePoster(context, uri) else Toast.makeText(
                                            context, "Gagal membuat poster", Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                }) { Text("Bagikan") }
                            }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PosterBackground(
    custom: ImageBitmap?,
    first: OnlineSong?,
    scrim: Float,
    mode: String = "kabur",
    solid: Color = Color(0xFF14131A),
) {
    Box(Modifier.fillMaxSize()) {
        when {
            mode == "polos" -> Box(
                Modifier
                    .fillMaxSize()
                    .background(solid),
            )
            mode == "gradien" && custom == null -> Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color(0xFF3B2A63),
                                Color(0xFF14131A),
                                Color.Black,
                            ),
                        ),
                    ),
            )
            custom != null -> Image(custom, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else -> {
                Box(Modifier.fillMaxSize()) {
                    HdAsyncImage(
                        model = first?.thumbnailUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().blur(48.dp),
                        alpha = 0.7f,
                    )
                }
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = scrim * 0.30f),
                            Color.Black.copy(alpha = (scrim * 0.85f).coerceAtMost(0.95f)),
                        ),
                    ),
                ),
        )
    }
}

/**
 * Preview-only extras for a grade. The tone curve itself is applied to the
 * exported bitmap (it cannot run per-pixel in the Compose preview), so only
 * the Film vignette and the FX grain amount are drawn here.
 */
@Composable
private fun PosterGradeOverlay(grade: PosterGrade, grain: Float = 0f, vignette: Boolean = false) {
    if (grade == PosterGrade.FILM || vignette) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.42f)),
                    ),
                ),
        )
    }
    if (grain > 0.01f) {
        Canvas(Modifier.fillMaxSize()) {
            // Deterministic pseudo-random grain specks (stable between frames),
            // scaled by the FX preset's grain amount (Auralys Film = 0.5).
            var seed = 42
            fun next(): Float {
                seed = (seed * 1103515245 + 12345) and 0x7fffffff
                return seed / 2147483647f
            }
            repeat(260) {
                drawCircle(
                    color = Color.White.copy(alpha = (0.05f + next() * 0.08f) * grain * 2f),
                    radius = 1f + next() * 1.6f,
                    center = Offset(next() * size.width, next() * size.height),
                )
            }
        }
    }
}

/** Twinkling star sparkles over the cards, like the reference poster. */
@Composable
private fun SparkleOverlay(modifier: Modifier = Modifier, intensity: Float = 1f) {
    val transition = rememberInfiniteTransition(label = "sparkle")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1500), RepeatMode.Reverse),
        label = "sparkleAlpha",
    )
    Canvas(modifier.fillMaxSize()) {
        val spots = listOf(
            Offset(0.16f, 0.20f), Offset(0.82f, 0.15f), Offset(0.22f, 0.60f),
            Offset(0.80f, 0.56f), Offset(0.50f, 0.32f), Offset(0.36f, 0.80f),
        )
        spots.forEachIndexed { i, s ->
            val center = Offset(size.width * s.x, size.height * s.y)
            val r = size.minDimension * (if (i % 2 == 0) 0.028f else 0.019f)
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(Color.White.copy(alpha = alpha * 0.5f), Color.Transparent),
                    center = center,
                    radius = r * 3.4f,
                ),
                radius = r * 3.4f,
                center = center,
            )
            val star = Path().apply {
                moveTo(center.x, center.y - r)
                quadraticTo(center.x + r * 0.10f, center.y - r * 0.10f, center.x + r, center.y)
                quadraticTo(center.x + r * 0.10f, center.y + r * 0.10f, center.x, center.y + r)
                quadraticTo(center.x - r * 0.10f, center.y + r * 0.10f, center.x - r, center.y)
                quadraticTo(center.x - r * 0.10f, center.y - r * 0.10f, center.x, center.y - r)
                close()
            }
            drawPath(star, Color.White.copy(alpha = alpha))
        }
    }
}

@Composable
private fun PosterCards(
    songs: List<OnlineSong>,
    tiltScale: Float,
    cardRotations: List<Float>,
    selectedCard: Int,
    onSelectCard: (Int) -> Unit,
    ultraWide: Boolean,
    shadowElevation: Dp = 16.dp,
    cornerDp: Dp = 14.dp,
    layout: String = "Orbit",
    poseShift: Int = 0,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth
        val h = maxHeight
        val density = LocalDensity.current
        val wPx = with(density) { w.toPx() }
        val hPx = with(density) { h.toPx() }
        // Auralys poses in its 1080x1920 canvas; card local size 440x660.
        // Camera distance from PosterGeometry.cameraFor(lift=0.5), scaled.
        val cameraPx = (((1f - 0.5f).pow(2.1f) * 2600f) + 600f) * (wPx / 1080f)
        val shown = if (layout == "Satu besar") songs.take(1) else songs.take(4)
        val poses = if (layout == "Satu besar") {
            listOf(AuralysCardPose(540f, 980f, 1.25f, -3f, 12f))
        } else {
            auralysPoses(layout, shown.size)
        }
        var drags by remember { mutableStateOf(List(4) { Offset.Zero }) }
        shown.forEachIndexed { i, song ->
            val pose = poses[(i + poseShift).mod(poses.size.coerceAtLeast(1))]
            val cardWPx = wPx * (440f * pose.scale / 1080f)
            val cardHPx = cardWPx * (660f / 440f)
            val cxPx = wPx * (pose.x / 1080f)
            val cyPx = hPx * (pose.y / 1920f)
            PosterCard(
                song = song,
                width = with(density) { cardWPx.toDp() },
                shadowElevation = shadowElevation,
                cornerDp = cornerDp,
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (cxPx - cardWPx / 2f + drags[i].x).roundToInt(),
                            (cyPx - cardHPx / 2f + drags[i].y).roundToInt(),
                        )
                    }
                    .graphicsLayer {
                        rotationZ = pose.rotation * tiltScale + cardRotations[i]
                        rotationX = pose.tiltX * tiltScale
                        cameraDistance = cameraPx
                        transformOrigin = TransformOrigin(0.5f, 0.5f)
                    }
                    .pointerInput(i) {
                        detectDragGestures(
                            onDragStart = { onSelectCard(i) },
                        ) { change, amount ->
                            change.consume()
                            drags = drags.toMutableList().also { it[i] = it[i] + amount }
                        }
                    },
            )
        }
    }
}

/** One mini player card styled like the reference player screen. */
@Composable
private fun PosterCard(
    song: OnlineSong,
    width: Dp,
    modifier: Modifier = Modifier,
    shadowElevation: Dp = 16.dp,
    cornerDp: Dp = 14.dp,
) {
    val shape = RoundedCornerShape(cornerDp)
    Column(
        modifier
            .shadow(shadowElevation, shape)
            .width(width)
            .clip(shape)
            .background(Color(0xF20B0B0E))
            .border(1.dp, Color.White.copy(alpha = 0.08f), shape),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            HdAsyncImage(
                model = song.thumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            // Clean cover like the Auralys reference cards: artwork only, with
            // a faint bottom fade into the card body. No text/logo on top.
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Transparent,
                                Color.Transparent,
                                Color(0x40000000),
                            ),
                        ),
                    ),
            )
        }

        Column(Modifier.padding(horizontal = 8.dp, vertical = 7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = song.title,
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 13.sp,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    Icons.Rounded.Favorite,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(11.dp),
                )
            }
            Spacer(Modifier.height(1.dp))
            Text(
                text = song.artist,
                color = Color.White.copy(alpha = 0.8f),
                fontSize = 8.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            val progress = auralysProgress(song.videoId)
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.30f)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                        .fillMaxSize()
                        .background(Color.White),
                )
            }
            Spacer(Modifier.height(2.dp))
            Row {
                val totalSec = song.durationSeconds ?: 0
                Text(posterClock((totalSec * progress).toInt()), color = Color.White.copy(alpha = 0.85f), fontSize = 6.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.weight(1f))
                Text(
                    if (totalSec > 0) posterClock(totalSec) else durationLabel(song.durationSeconds),
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 6.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            Spacer(Modifier.height(2.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.SkipPrevious, contentDescription = "Sebelumnya", tint = Color.White, modifier = Modifier.size(15.dp))
                Icon(Icons.Rounded.PlayArrow, contentDescription = "Putar", tint = Color.White, modifier = Modifier.size(21.dp))
                Icon(Icons.Rounded.SkipNext, contentDescription = "Selanjutnya", tint = Color.White, modifier = Modifier.size(15.dp))
            }
        }
    }
}

private fun durationLabel(seconds: Int?): String {
    if (seconds == null || seconds <= 0) return "--.--"
    return "%02d.%02d".format(seconds / 60, seconds % 60)
}

@Composable
private fun PosterBrand(modifier: Modifier = Modifier) {
    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(Color(0xFFB39DFF)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_stat_mm),
                contentDescription = null,
                tint = Color(0xFF1A1722),
                modifier = Modifier.size(13.dp),
            )
        }
        Spacer(Modifier.width(7.dp))
        Text("M-Music", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

/**
 * Runs on-device person segmentation on the picture and returns the cut-out
 * (transparent everywhere except the detected subject).
 */
private suspend fun segmentSubject(bitmap: Bitmap): Bitmap? = withContext(Dispatchers.Default) {
    try {
        val options = SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
            .build()
        val segmenter = Segmentation.getClient(options)
        val mask = segmenter.process(InputImage.fromBitmap(bitmap, 0)).await()
        val w = mask.width
        val h = mask.height
        val buffer = mask.buffer
        // Keep the picture's real colours; the mask only supplies alpha.
        val scaled = if (bitmap.width != w || bitmap.height != h)
            Bitmap.createScaledBitmap(bitmap, w, h, true) else bitmap
        val source = IntArray(w * h)
        scaled.getPixels(source, 0, w, 0, 0, w, h)
        val pixels = IntArray(w * h)
        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1
        for (y in 0 until h) {
            for (x in 0 until w) {
                val i = y * w + x
                val confidence = buffer.float.coerceIn(0f, 1f)
                // Soft edge: low confidence fades out instead of a hard cut.
                val alpha = if (confidence < 0.25f) 0 else ((confidence - 0.25f) / 0.75f * 255f).toInt().coerceIn(0, 255)
                pixels[i] = (alpha shl 24) or (source[i] and 0x00FFFFFF)
                if (alpha > 16) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        val full = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        if (maxX < 0) {
            full.recycle()
            return@withContext null
        }
        // Crop tight to the subject (with padding) so it can stand in the
        // centre of the poster like the Auralys reference, instead of
        // covering the whole frame.
        val padX = ((maxX - minX) * 0.04f).toInt()
        val padY = ((maxY - minY) * 0.02f).toInt()
        val cx0 = (minX - padX).coerceAtLeast(0)
        val cy0 = (minY - padY).coerceAtLeast(0)
        val cx1 = (maxX + padX).coerceAtMost(w - 1)
        val cy1 = (maxY + padY).coerceAtMost(h - 1)
        runCatching {
            Bitmap.createBitmap(full, cx0, cy0, cx1 - cx0 + 1, cy1 - cy0 + 1)
        }.getOrElse { full }
    } catch (e: Exception) {
        null
    }
}

/** Decodes a picked picture, scaled down so the poster stays sharp but light. */
private fun decodeImage(context: Context, uri: Uri): Bitmap? = try {
    context.contentResolver.openInputStream(uri)?.use { input ->
        val bytes = input.readBytes()
        val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        var sample = 1
        while (opts.outWidth / sample > 1600 || opts.outHeight / sample > 1600) sample *= 2
        val decodeOpts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
    }
} catch (e: Exception) {
    null
}

/** Saves the poster to the gallery (Pictures/M-Music) and returns its Uri. */
private fun savePoster(
    context: Context,
    bitmap: Bitmap,
    format: String = "PNG",
    jpegQuality: Int = 92,
): Uri? = try {
    val isJpeg = format.equals("JPEG", ignoreCase = true)
    val ext = if (isJpeg) "jpg" else "png"
    val compressFormat = if (isJpeg) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG
    val quality = if (isJpeg) jpegQuality.coerceIn(1, 100) else 100
    val name = "M-Music-poster-${System.currentTimeMillis()}.$ext"
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, if (isJpeg) "image/jpeg" else "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/M-Music")
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (uri != null) {
            context.contentResolver.openOutputStream(uri)?.use {
                bitmap.compress(compressFormat, quality, it)
            }
        }
        uri
    } else {
        val file = File(File(context.cacheDir, "update").apply { mkdirs() }, name)
        FileOutputStream(file).use { bitmap.compress(compressFormat, quality, it) }
        androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
    }
} catch (e: Exception) {
    null
}

private fun sharePoster(context: Context, uri: Uri) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, "Bagikan poster"))
}
