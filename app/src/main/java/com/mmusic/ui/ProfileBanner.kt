package com.mmusic.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.mmusic.ui.components.HdAsyncImage

/**
 * Pixel translation of the banner inside its frame. [scale] is relative to the
 * "fill the frame" (ContentScale.Crop) baseline and [offset] is normalized
 * 0..1 over the pannable range (0.5 = centered).
 */
private fun bannerTranslation(scale: Float, offset: Float, frameSize: Float): Float {
    val span = frameSize * (scale - 1f)
    return (0.5f - offset) * span
}

/**
 * Profile banner rendered with the stored crop transform. Falls back to the
 * original gradient header when no banner is set.
 */
@Composable
fun ProfileBannerImage(
    bannerUri: String,
    scale: Float,
    offsetX: Float,
    offsetY: Float,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 0.dp,
) {
    val shape = RoundedCornerShape(cornerRadius)
    if (bannerUri.isBlank()) {
        Box(
            modifier
                .clip(shape)
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            MaterialTheme.colorScheme.primary,
                            MaterialTheme.colorScheme.secondary,
                        )
                    )
                )
        )
        return
    }
    var frame by remember { mutableStateOf(IntSize.Zero) }
    Box(
        modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .onSizeChanged { frame = it },
    ) {
        HdAsyncImage(
            model = Uri.parse(bannerUri),
            contentDescription = "Banner profil",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = bannerTranslation(scale, offsetX, frame.width.toFloat())
                    translationY = bannerTranslation(scale, offsetY, frame.height.toFloat())
                },
        )
    }
}

/**
 * Adjustment dialog: shows the banner in a fixed frame where the user can
 * pinch to zoom and drag to choose the visible part. Save returns the
 * transform; nothing is persisted on Cancel.
 */
@Composable
fun BannerAdjustDialog(
    imageUri: Uri,
    initialScale: Float,
    initialOffsetX: Float,
    initialOffsetY: Float,
    onSave: (scale: Float, offsetX: Float, offsetY: Float) -> Unit,
    onDismiss: () -> Unit,
) {
    var scale by remember { mutableFloatStateOf(initialScale.coerceIn(1f, 5f)) }
    var offsetX by remember { mutableFloatStateOf(initialOffsetX.coerceIn(0f, 1f)) }
    var offsetY by remember { mutableFloatStateOf(initialOffsetY.coerceIn(0f, 1f)) }
    var frame by remember { mutableStateOf(IntSize.Zero) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp,
        ) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    text = "Atur banner",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(150.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black)
                        .onSizeChanged { frame = it }
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val w = frame.width.toFloat().coerceAtLeast(1f)
                                val h = frame.height.toFloat().coerceAtLeast(1f)
                                val newScale = (scale * zoom).coerceIn(1f, 5f)
                                scale = newScale
                                val spanX = (w * (newScale - 1f)).coerceAtLeast(1f)
                                val spanY = (h * (newScale - 1f)).coerceAtLeast(1f)
                                offsetX = (offsetX - pan.x / spanX).coerceIn(0f, 1f)
                                offsetY = (offsetY - pan.y / spanY).coerceIn(0f, 1f)
                            }
                        },
                ) {
                    HdAsyncImage(
                        model = imageUri,
                        contentDescription = "Pratinjau banner",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = bannerTranslation(scale, offsetX, frame.width.toFloat())
                                translationY = bannerTranslation(scale, offsetY, frame.height.toFloat())
                            },
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Cubit dengan dua jari untuk zoom, geser untuk memilih bagian yang terlihat.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                        Text("Batal")
                    }
                    Button(
                        onClick = { onSave(scale, offsetX, offsetY) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Simpan")
                    }
                }
            }
        }
    }
}
