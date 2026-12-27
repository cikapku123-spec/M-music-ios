package com.mmusic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mmusic.R
import com.mmusic.ui.components.HdAsyncImage
import com.mmusic.ui.components.dimOnCover
import com.mmusic.ui.components.onTopOfCover
import com.mmusic.ui.components.rememberDominantColor
import com.mmusic.ui.lyrics.LyricsPanel
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val lockDateFormat = SimpleDateFormat("d MMMM yyyy", Locale("id", "ID"))
private val lockTimeFormat = SimpleDateFormat("HH.mm", Locale("id", "ID"))

/**
 * Lock-screen page shown over the keyguard while music plays (the activity
 * uses setShowWhenLocked): clock + date, the singing lyrics, and a media
 * card tinted with the cover's dominant color.
 */
@Composable
fun LockScreenLyrics(viewModel: AppViewModel) {
    val info = viewModel.nowPlaying ?: return
    val dominant = rememberDominantColor(info.artworkUri)
        ?: MaterialTheme.colorScheme.background
    val contentColor = dominant.onTopOfCover()
    val dimColor = dominant.dimOnCover()

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val nowDate = remember(nowMs) { Date(nowMs) }

    val lyrics = viewModel.lyrics
    // Live per-frame position for the media-card progress (the lyrics panel
    // runs its own per-frame loop for the karaoke animation).
    var livePos by remember { mutableLongStateOf(viewModel.positionMs) }
    LaunchedEffect(Unit) {
        while (true) {
            livePos = viewModel.livePositionMs()
            withFrameMillis { }
        }
    }
    val position = livePos

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(dominant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars)
                .padding(horizontal = 28.dp),
        ) {
            Spacer(Modifier.height(30.dp))

            if (viewModel.settings.lockScreenClock) {
                Text(
                    text = lockDateFormat.format(nowDate),
                    style = MaterialTheme.typography.bodyLarge,
                    color = dimColor,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = lockTimeFormat.format(nowDate),
                    style = MaterialTheme.typography.displayLarge.copy(
                        fontSize = 84.sp,
                        lineHeight = 92.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = contentColor,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // Locked-screen styles (Tampilan > Tampilan lock screen):
            // "Minimal" hides the lyrics panel, "Lengkap"/"Lirik Besar" show it.
            if (viewModel.settings.lockScreenStyle != "Minimal" &&
                viewModel.settings.showLyricsOnLock
            ) {
                LyricsPanel(
                    lyrics = lyrics,
                    isLoading = viewModel.lyricsLoading,
                    error = viewModel.lyricsError,
                    positionProvider = viewModel::livePositionMs,
                    onRetry = viewModel::retryLyrics,
                    onSeekTo = viewModel::seekTo,
                    litColorOverride = viewModel.settings.lyricColor
                        .takeIf { it != 0L }?.let { Color(it.toInt()) } ?: contentColor,
                    dimColorOverride = dimColor,
                    backgroundOverride = dominant,
                    showProviderLabel = false,
                    animated = viewModel.settings.lyricsStyle != "Statis",
                    smooth = viewModel.settings.lyricsSmooth,
                    textSizeSp = viewModel.settings.lyricsTextSize,
                    bold = viewModel.settings.lyricsBold,
                    centerAlign = viewModel.settings.lyricsCenter,
                    karaokeEnabled = viewModel.settings.karaokeEnabled,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }

            // Media card
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(28.dp))
                    .background(contentColor.copy(alpha = 0.14f))
                    .padding(18.dp),
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(contentColor.copy(alpha = 0.18f)),
                        ) {
                            if (info.artworkUri != null) {
                                HdAsyncImage(
                                    model = info.artworkUri,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = info.title,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = contentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = info.artist,
                                style = MaterialTheme.typography.bodyMedium,
                                color = dimColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    val fraction = if (viewModel.durationMs > 0L) {
                        (position.toFloat() / viewModel.durationMs.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(contentColor.copy(alpha = 0.35f)),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(fraction.coerceAtLeast(0.001f))
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(contentColor),
                        )
                    }

                    Spacer(Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = viewModel::previous, modifier = Modifier.size(64.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.SkipPrevious,
                                contentDescription = "Sebelumnya",
                                modifier = Modifier.size(44.dp),
                                tint = contentColor,
                            )
                        }
                        IconButton(onClick = viewModel::togglePlayPause, modifier = Modifier.size(72.dp)) {
                            Icon(
                                painter = painterResource(
                                    if (viewModel.isPlaying) R.drawable.ic_pause_custom
                                    else R.drawable.ic_play_custom,
                                ),
                                contentDescription = if (viewModel.isPlaying) "Jeda" else "Putar",
                                modifier = Modifier.size(48.dp),
                                tint = contentColor,
                            )
                        }
                        IconButton(onClick = viewModel::next, modifier = Modifier.size(64.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.SkipNext,
                                contentDescription = "Berikutnya",
                                modifier = Modifier.size(44.dp),
                                tint = contentColor,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(26.dp))
        }
    }
}
