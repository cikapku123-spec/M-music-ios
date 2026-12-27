package com.mmusic.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import kotlin.math.abs

/**
 * Liquid-glass press feedback: the element squashes down while held and
 * stretches along the finger's drag direction (thinning on the other axis),
 * then springs back on release.
 *
 * It observes pointer events only on the [PointerEventPass.Initial] pass and
 * never consumes them, so an existing click handler / IconButton still works.
 */
@Composable
fun Modifier.pressSquish(
    pressedScale: Float = 0.90f,
    maxStretch: Float = 0.22f,
    dragRangePx: Float = 220f,
): Modifier {
    var pressed by remember { mutableStateOf(false) }
    var drag by remember { mutableStateOf(Offset.Zero) }

    val horizontal = abs(drag.x) >= abs(drag.y)
    val mainDrag = if (horizontal) abs(drag.x) else abs(drag.y)
    val progress = (mainDrag / dragRangePx).coerceIn(0f, 1f)

    val targetScaleX = when {
        !pressed -> 1f
        horizontal -> pressedScale * (1f + maxStretch * progress)
        else -> pressedScale * (1f - maxStretch * progress)
    }
    val targetScaleY = when {
        !pressed -> 1f
        horizontal -> pressedScale * (1f - maxStretch * progress)
        else -> pressedScale * (1f + maxStretch * progress)
    }

    val spec = spring<Float>(
        dampingRatio = Spring.DampingRatioMediumBouncy,
        stiffness = Spring.StiffnessMediumLow,
    )
    val scaleX = animateFloatAsState(targetScaleX, spec, label = "squishX")
    val scaleY = animateFloatAsState(targetScaleY, spec, label = "squishY")

    return this
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(
                    requireUnconsumed = false,
                    pass = PointerEventPass.Initial,
                )
                pressed = true
                drag = Offset.Zero
                var pointer = down.id
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == pointer } ?: break
                    if (!change.pressed) break
                    drag += change.positionChange()
                    pointer = change.id
                }
                pressed = false
                drag = Offset.Zero
            }
        }
        .graphicsLayer {
            this.scaleX = scaleX.value
            this.scaleY = scaleY.value
        }
}
