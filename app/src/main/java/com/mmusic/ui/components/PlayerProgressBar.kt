package com.mmusic.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

fun designTime(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) / 1000L).toInt()
    return "%02d.%02d".format(totalSeconds / 60, totalSeconds % 60)
}

/**
 * The thin progress bar + mm.ss times used identically by the big-cover
 * player and the lyrics page.
 */
@Composable
fun PlayerProgressBar(
    positionMs: Long,
    durationMs: Long,
    enabled: Boolean,
    onSeek: (Long) -> Unit,
    progressColor: Color,
    trackColor: Color,
    timeColor: Color,
    modifier: Modifier = Modifier,
) {
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val liveFraction = if (durationMs > 0L) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val progressFraction = dragFraction ?: liveFraction
    val shownPositionMs = if (dragFraction != null && durationMs > 0L) {
        (progressFraction * durationMs.toFloat()).toLong()
    } else {
        positionMs
    }

    Column(modifier = modifier) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .pointerInput(enabled, durationMs) {
                    if (enabled) {
                        coroutineScope {
                            launch {
                                detectTapGestures { offset ->
                                    val fraction = (offset.x / size.width.toFloat())
                                        .coerceIn(0f, 1f)
                                    onSeek((fraction * durationMs).toLong())
                                }
                            }
                            detectDragGestures(
                                onDragStart = { offset ->
                                    dragFraction = (offset.x / size.width.toFloat())
                                        .coerceIn(0f, 1f)
                                },
                                onDrag = { change, _ ->
                                    dragFraction = (change.position.x / size.width.toFloat())
                                        .coerceIn(0f, 1f)
                                    change.consume()
                                },
                                onDragEnd = {
                                    dragFraction?.let { fraction ->
                                        onSeek((fraction * durationMs).toLong())
                                    }
                                    dragFraction = null
                                },
                                onDragCancel = { dragFraction = null },
                            )
                        }
                    }
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(trackColor),
            )
            Box(
                Modifier
                    .fillMaxWidth(progressFraction.coerceAtLeast(0.001f))
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(progressColor),
            )
        }
        Spacer(Modifier.height(2.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = designTime(shownPositionMs),
                style = MaterialTheme.typography.bodyMedium,
                color = timeColor,
            )
            Text(
                text = designTime(durationMs),
                style = MaterialTheme.typography.bodyMedium,
                color = timeColor,
            )
        }
    }
}

/**
 * "Mixing…" indicator under the progress bar. Mixing runs automatically;
 * this only fades in during the 18s crossfade window, with a shine
 * sweeping left-to-right across the text.
 */
@Composable
fun MixingIndicator(
    active: Boolean,
    baseColor: Color,
    modifier: Modifier = Modifier,
) {
    val shimmer = remember { Animatable(0f) }
    LaunchedEffect(active) {
        if (active) {
            while (true) {
                shimmer.snapTo(0f)
                shimmer.animateTo(1f, tween<Float>(durationMillis = 1800))
                delay(350)
            }
        }
    }

    androidx.compose.animation.AnimatedVisibility(
        visible = active,
        enter = androidx.compose.animation.fadeIn(
                animationSpec = tween<Float>(durationMillis = 450),
            ) +
            androidx.compose.animation.expandVertically(
                animationSpec = tween<androidx.compose.ui.unit.IntSize>(durationMillis = 450),
            ),
        exit = androidx.compose.animation.fadeOut(
                animationSpec = tween<Float>(durationMillis = 300),
            ) +
            androidx.compose.animation.shrinkVertically(
                animationSpec = tween<androidx.compose.ui.unit.IntSize>(durationMillis = 300),
            ),
        modifier = modifier,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            val density = LocalDensity.current
            // The brush works in text-local coordinates, so sweep a short
            // distance across the word itself rather than the full width.
            val travelPx = with(density) { 200.dp.toPx() }
            val shineHalfPx = with(density) { 60.dp.toPx() }
            val shineCenter = (-0.3f + shimmer.value * 1.6f) * travelPx
            val brush = Brush.horizontalGradient(
                colors = listOf(
                    baseColor.copy(alpha = 0.6f),
                    Color.White,
                    baseColor.copy(alpha = 0.6f),
                ),
                startX = shineCenter - shineHalfPx,
                endX = shineCenter + shineHalfPx,
            )
            val styledText = buildAnnotatedString {
                withStyle(SpanStyle(brush = brush)) { append("Mixing…") }
            }
            Text(
                text = styledText,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = Color.White,
            )
        }
    }
}
