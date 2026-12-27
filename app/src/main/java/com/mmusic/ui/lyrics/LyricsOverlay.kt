package com.mmusic.ui.lyrics

import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.IconButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import com.mmusic.R
import androidx.compose.ui.res.painterResource
import com.mmusic.data.lyrics.Lyrics
import com.mmusic.ui.components.HdAsyncImage
import com.mmusic.ui.components.LiquidGlassContainer
import com.mmusic.ui.components.MixingIndicator
import com.mmusic.ui.components.PlayerProgressBar
import com.mmusic.ui.components.dimOnCover
import com.mmusic.ui.components.onTopOfCover

/**
 * Full-screen lyrics page like the design: solid dominant cover color,
 * small cover + title/artist at the top-left, lyrics in the middle,
 * progress + transport + circular lyrics toggle at the bottom.
 */
@Composable
fun LyricsOverlay(
    title: String,
    artist: String,
    artworkUri: Uri?,
    dominantColor: Color,
    lyrics: Lyrics?,
    isLoading: Boolean,
    error: String?,
    positionProvider: () -> Long,
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    mixingActive: Boolean,
    onTogglePlay: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onRetry: () -> Unit,
    onSeekTo: (Long) -> Unit = {},
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    lyricsAnimated: Boolean = true,
    lyricsSmooth: Boolean = true,
    lyricColorOverride: Color? = null,
    lyricsTextSizeSp: Float = 22f,
    lyricsBold: Boolean = true,
    lyricsCenter: Boolean = false,
    karaokeEnabled: Boolean = true,
) {
    // Already resolved by the player, so the first frame is never black.
    val dominant = dominantColor
    val contentColor = lyricColorOverride ?: dominant.onTopOfCover()
    val dimColor = dominant.dimOnCover()
    val shareOpen = remember { mutableStateOf(false) }

    // Only the cover animates: it starts big and lower-right, then shrinks
    // up into the top-left corner. The page itself appears instantly.
    val coverProgress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        coverProgress.animateTo(1f, tween(durationMillis = 620))
    }
    val coverShiftX = with(LocalDensity.current) { 60.dp.toPx() }
    val coverShiftY = with(LocalDensity.current) { 46.dp.toPx() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(dominant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars)
                .padding(horizontal = 24.dp),
        ) {
            Spacer(Modifier.height(18.dp))

            // Small cover, now at the top-left, with title/artist beside it.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(contentColor.copy(alpha = 0.14f))
                        .graphicsLayer {
                            val p = coverProgress.value
                            transformOrigin = TransformOrigin(0f, 0f)
                            val s = 2.6f - 1.6f * p
                            scaleX = s
                            scaleY = s
                            translationX = (1f - p) * coverShiftX
                            translationY = (1f - p) * coverShiftY
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (artworkUri != null) {
                        HdAsyncImage(
                            model = artworkUri,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = dimColor,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }

                Spacer(Modifier.width(14.dp))

                Column(
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = contentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (artist.isNotBlank()) {
                        Text(
                            text = artist,
                            style = MaterialTheme.typography.bodyMedium,
                            color = dimColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (shareOpen.value) {
                    LyricsShareDialog(
                        title = title,
                        artist = artist,
                        artworkUri = artworkUri,
                        lines = lyrics?.lines?.map { it.text }?.filter { it.isNotBlank() } ?: emptyList(),
                        onDismiss = { shareOpen.value = false },
                    )
                }
            }

            LyricsPanel(
                lyrics = lyrics,
                isLoading = isLoading,
                error = error,
                positionProvider = positionProvider,
                onRetry = onRetry,
                onSeekTo = onSeekTo,
                litColorOverride = contentColor,
                dimColorOverride = dimColor,
                backgroundOverride = dominant,
                animated = lyricsAnimated,
                smooth = lyricsSmooth,
                textSizeSp = lyricsTextSizeSp,
                bold = lyricsBold,
                centerAlign = lyricsCenter,
                karaokeEnabled = karaokeEnabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )

            // Same progress bar as the big-cover player (seekable too).
            PlayerProgressBar(
                positionMs = positionMs,
                durationMs = durationMs,
                enabled = durationMs > 0L,
                onSeek = onSeekTo,
                progressColor = contentColor,
                trackColor = contentColor.copy(alpha = 0.35f),
                timeColor = contentColor,
            )

            MixingIndicator(
                active = mixingActive,
                baseColor = contentColor,
            )

            Spacer(Modifier.height(18.dp))

            // Transport row like the player: share · prev · play · next · back.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LiquidGlassContainer(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .clickable { shareOpen.value = true },
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = "Bagikan lirik",
                            modifier = Modifier.size(24.dp),
                            tint = contentColor,
                        )
                    }
                }

                IconButton(onClick = onPrevious, modifier = Modifier.size(56.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = "Sebelumnya",
                        modifier = Modifier.size(42.dp),
                        tint = contentColor,
                    )
                }
                IconButton(onClick = onTogglePlay, modifier = Modifier.size(76.dp)) {
                    Icon(
                        painter = painterResource(
                            if (isPlaying) R.drawable.ic_pause_custom else R.drawable.ic_play_custom,
                        ),
                        contentDescription = if (isPlaying) "Jeda" else "Putar",
                        modifier = Modifier.size(54.dp),
                        tint = contentColor,
                    )
                }
                IconButton(onClick = onNext, modifier = Modifier.size(56.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Berikutnya",
                        modifier = Modifier.size(42.dp),
                        tint = contentColor,
                    )
                }

                LiquidGlassContainer(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .clickable { onClose() },
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Lyrics,
                            contentDescription = "Kembali ke pemutar",
                            modifier = Modifier.size(24.dp),
                            tint = contentColor,
                        )
                    }
                }
            }

            Spacer(Modifier.height(30.dp))
        }
    }
}
