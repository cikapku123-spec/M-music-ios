package com.mmusic.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mmusic.R
import com.mmusic.glass.Backdrop
import com.mmusic.ui.components.Artwork
import com.mmusic.ui.components.liquidGlass

/**
 * Vertical swipe on the mini player, like Metrolist's BottomSheet: the pill
 * follows the finger while dragging, then either settles back with a spring
 * or — past the distance/fling threshold — flies off and triggers:
 * swipe up opens the big player, swipe down closes the current song.
 */
@Composable
fun Modifier.miniPlayerSwipe(
    onSwipeUp: () -> Unit,
    onSwipeDown: () -> Unit,
    onDragFraction: (Float) -> Unit = {},
    onSwipeCancelled: () -> Unit = {},
): Modifier {
    val currentUp by rememberUpdatedState(onSwipeUp)
    val currentDown by rememberUpdatedState(onSwipeDown)
    val currentFraction by rememberUpdatedState(onDragFraction)
    val currentCancelled by rememberUpdatedState(onSwipeCancelled)
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    return this
        .graphicsLayer { translationY = offset.value }
        .pointerInput(Unit) {
            val maxOffset = 240.dp.toPx()
            val expandDistance = 70.dp.toPx()
            val dismissDistance = 90.dp.toPx()
            var total = 0f
            detectVerticalDragGestures(
                onDragStart = { total = 0f },
                onDragEnd = {
                    val expand = total < -expandDistance
                    val dismiss = total > dismissDistance
                    when {
                        expand -> {
                            // Open immediately: the sheet is already partly up
                            // following the finger, and the caller springs it
                            // the rest of the way to full player.
                            scope.launch {
                                offset.animateTo(
                                    0f,
                                    animationSpec = spring(dampingRatio = 0.9f, stiffness = 420f),
                                )
                            }
                            currentUp()
                        }
                        dismiss -> {
                            scope.launch {
                                offset.animateTo(
                                    maxOffset * 2f,
                                    animationSpec = spring(dampingRatio = 0.9f, stiffness = 420f),
                                )
                                currentDown()
                                offset.snapTo(0f)
                            }
                        }
                        else -> {
                            scope.launch {
                                offset.animateTo(
                                    0f,
                                    animationSpec = spring(dampingRatio = 0.8f, stiffness = 380f),
                                )
                            }
                            currentCancelled()
                        }
                    }
                    total = 0f
                },
                onDragCancel = {
                    scope.launch {
                        offset.animateTo(0f, animationSpec = spring(dampingRatio = 0.8f, stiffness = 380f))
                    }
                    currentCancelled()
                    total = 0f
                },
            ) { change, dragAmount ->
                change.consume()
                total += dragAmount
                val clamped = total.coerceIn(-maxOffset, maxOffset)
                scope.launch { offset.snapTo(clamped) }
                currentFraction(clamped / maxOffset)
            }
        }
}

@Composable
fun MiniPlayer(
    info: NowPlayingInfo,
    isPlaying: Boolean,
    progress: Float,
    onExpand: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit = {},
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    onSwipeProgress: (Float) -> Unit = {},
    onSwipeCancelled: () -> Unit = {},
    showProgress: Boolean = true,
    showNextButton: Boolean = true,
    showArtist: Boolean = true,
    isLoading: Boolean = false,
    backdrop: Backdrop? = null,
) {
    // Shared content backdrop recorded in AppRoot; the pill samples it so the
    // blur follows the page while it scrolls.
    val glassBackdrop = backdrop
    // Shared cover: on expand, this small cover grows into the big player's
    // cover (Metrolist-style shared element), and shrinks back on close.
    val sharedCoverModifier = if (sharedTransitionScope != null && animatedVisibilityScope != null) {
        with(sharedTransitionScope) {
            Modifier.sharedElement(
                sharedContentState = sharedTransitionScope.rememberSharedContentState("playerCover"),
                animatedVisibilityScope = animatedVisibilityScope,
            )
        }
    } else {
        Modifier
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .miniPlayerSwipe(
                onSwipeUp = onExpand,
                onSwipeDown = onClose,
                onDragFraction = onSwipeProgress,
                onSwipeCancelled = onSwipeCancelled,
            )
            .liquidGlass(
                backdrop = glassBackdrop,
                shape = CircleShape,
                blur = 16.dp,
                lensHeight = 10.dp,
                lensAmount = 22.dp,
            ),
    ) {
        // Clip the content (progress bar included) to the same pill outline the
        // glass draws, without clipping the glass rim itself.
        Column(Modifier.clip(CircleShape)) {
            if (!info.isLive && showProgress) {
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                    color = MaterialTheme.colorScheme.onSurface,
                    trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onExpand)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = sharedCoverModifier.size(44.dp)) {
                    AnimatedContent(
                        targetState = info.artworkUri,
                        transitionSpec = {
                            fadeIn(animationSpec = tween(durationMillis = 450)) togetherWith
                                fadeOut(animationSpec = tween(durationMillis = 450))
                        },
                        label = "miniCoverFade",
                    ) { uri ->
                        Artwork(uri = uri, size = 44.dp, cornerRadius = 22.dp)
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp)
                ) {
                    Text(
                        text = info.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = if (!showArtist) "" else if (info.isLive) "LIVE • ${info.artist}" else info.artist,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                IconButton(onClick = onTogglePlay) {
                    if (isLoading) {
                        androidx.compose.material3.CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.5.dp,
                        )
                    } else {
                        Icon(
                            painter = painterResource(
                                if (isPlaying) R.drawable.ic_pause_custom else R.drawable.ic_play_custom,
                            ),
                            contentDescription = if (isPlaying) "Jeda" else "Putar",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                if (showNextButton) {
                    IconButton(onClick = onNext) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = "Berikutnya",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}
