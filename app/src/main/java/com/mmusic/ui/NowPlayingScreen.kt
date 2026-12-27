package com.mmusic.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import coil3.compose.AsyncImage
import com.mmusic.R
import com.mmusic.data.lyrics.Lyrics
import com.mmusic.data.songShareUrl
import com.mmusic.ui.components.HdAsyncImage
import com.mmusic.ui.components.GlassMenuSheet
import com.mmusic.ui.components.GlassSheetShape
import com.mmusic.ui.components.LiquidGlassContainer
import com.mmusic.ui.components.dimOnCover
import com.mmusic.ui.components.onTopOfCover
import com.mmusic.ui.components.MixingIndicator
import com.mmusic.ui.components.PlayerProgressBar
import com.mmusic.ui.components.pressSquish
import com.mmusic.ui.components.rememberDominantColor
import com.mmusic.ui.lyrics.LyricsOverlay
import com.mmusic.ui.lyrics.LyricsPanel
import com.mmusic.ui.lyrics.LyricsShareDialog
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingScreen(
    viewModel: AppViewModel,
    onClose: () -> Unit,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    skipEntrance: Boolean = false,
) {
    val info = viewModel.nowPlaying ?: return
    val duration = viewModel.durationMs
    val isSeekable = !info.isLive && duration > 0L

    val dominant = rememberDominantColor(info.artworkUri)
        ?: MaterialTheme.colorScheme.background
    // Fade the background color into the next song's dominant when it changes.
    val animatedDominant by animateColorAsState(
        targetValue = dominant,
        animationSpec = tween<Color>(durationMillis = 550),
        label = "dominantFade",
    )
    val onDominant = dominant.onTopOfCover()
    val dimOnDominant = dominant.dimOnCover()

    var showLyrics by remember { mutableStateOf(false) }
    // Ambient mode (from Auralys): cover bleed fades out, leaving a calm
    // centered cover over the blurred wash with the current lyric line big.
    var ambient by remember { mutableStateOf(false) }
    var shareLine by remember { mutableStateOf<String?>(null) }
    // When the cover fades away for the lyrics, the dominant-colour veil over
    // the blurred background is lightened so the screen doesn't look dark.
    val backgroundTint by animateFloatAsState(
        targetValue = if (showLyrics) 0.35f else 1f,
        animationSpec = tween(durationMillis = 550),
        label = "bgTint",
    )
    // When the lyrics open, the cover fades away into the background color.
    val coverAlpha by animateFloatAsState(
        targetValue = if (showLyrics || ambient) 0f else 1f,
        animationSpec = tween(durationMillis = 550),
        label = "coverFade",
    )
    var showSongMenu by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var showSleepTimer by remember { mutableStateOf(false) }
    var showPlaylistPicker by remember { mutableStateOf(false) }
    val context = LocalContext.current
    BackHandler(enabled = showLyrics || ambient) {
        if (ambient) ambient = false else showLyrics = false
    }

    // Current lyric line shown rolling inside the pill button.
    val pillLine = remember(viewModel.lyrics, viewModel.positionMs) {
        val lyrics = viewModel.lyrics
        when {
            lyrics == null -> "Lirik"
            !lyrics.synced -> lyrics.lines.firstOrNull()?.text?.ifBlank { "Lirik" } ?: "Lirik"
            else -> {
                val position = viewModel.positionMs
                val line = lyrics.lines.lastOrNull { it.timeMs <= position }
                line?.text?.takeIf { it.isNotBlank() } ?: lyrics.lines.firstOrNull()?.text ?: "Lirik"
            }
        }
    }

    // Lightweight "like": the song is saved into a "Disukai" playlist.
    val likedPlaylist = viewModel.userPlaylists.firstOrNull { it.name == "Disukai" }
    val currentVideoId = info.id.removePrefix("yt:")
    val isLiked = likedPlaylist?.songs?.any { it.videoId == currentVideoId } == true
    val shareCurrent: () -> Unit = {
        val text = if (info.id.startsWith("yt:")) {
            "${info.title} — ${info.artist}\n${songShareUrl(currentVideoId, info.title)}"
        } else {
            "${info.title} — ${info.artist}"
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(send, "Bagikan lagu"))
    }

    // Shared cover target: the mini-player cover grows into this cover.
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

    // Drag-down to dismiss (follows the finger), entrance slide/fade on open.
    // With the shared-element transition the cover comes from the mini player,
    // so the old whole-page entrance shift is skipped.
    var dismissOffset by remember { mutableFloatStateOf(0f) }
    var entranceProgress by remember {
        mutableFloatStateOf(if (sharedTransitionScope != null || skipEntrance) 1f else 0f)
    }
    val density = LocalDensity.current
    val maxHeightPx = with(density) {
        LocalConfiguration.current.screenHeightDp.dp.toPx()
    }
    val entranceShiftPx = with(density) { 90.dp.toPx() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        if (sharedTransitionScope == null && !skipEntrance) {
            animate(0f, 1f, animationSpec = tween<Float>(durationMillis = 380)) { value, _ ->
                entranceProgress = value
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(animatedDominant),
    ) {
        // Soft blurred cover wash behind everything, like the design.
        if (info.artworkUri != null) {
            AnimatedContent(
                targetState = info.artworkUri,
                transitionSpec = {
                    fadeIn(animationSpec = tween(450)) togetherWith fadeOut(animationSpec = tween(450))
                },
                label = "bgCoverFade",
                modifier = Modifier.fillMaxSize(),
            ) { uri ->
                if (uri != null) {
                    HdAsyncImage(
                        model = uri,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .blur(85.dp),
                    )
                }
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                animatedDominant.copy(alpha = 0.10f * backgroundTint),
                                animatedDominant.copy(alpha = 0.30f * backgroundTint),
                                animatedDominant.copy(alpha = 0.62f * backgroundTint),
                            ),
                        ),
                    ),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = dismissOffset + (1f - entranceProgress) * entranceShiftPx
                    alpha = entranceProgress.coerceIn(0f, 1f)
                    val shrink = 1f - (dismissOffset / maxHeightPx).coerceIn(0f, 1f) * 0.07f
                    scaleX = shrink
                    scaleY = shrink
                }
                .pointerInput(showLyrics, maxHeightPx) {
                    if (!showLyrics) {
                        detectVerticalDragGestures(
                            onVerticalDrag = { change: androidx.compose.ui.input.pointer.PointerInputChange, dragAmount: Float ->
                                if (dragAmount > 0f || dismissOffset > 0f) {
                                    dismissOffset = (dismissOffset + dragAmount)
                                        .coerceIn(0f, maxHeightPx)
                                    change.consume()
                                }
                            },
                            onDragEnd = {
                                val shouldClose = dismissOffset > maxHeightPx * 0.2f
                                scope.launch {
                                    if (shouldClose) {
                                        // Hand over to AppRoot's exit animation (player
                                        // slides down to the mini player) from the
                                        // current drag position — no jump back to top.
                                        onClose()
                                    } else {
                                        animate(
                                            dismissOffset,
                                            0f,
                                            animationSpec = spring<Float>(),
                                        ) { value, _ -> dismissOffset = value }
                                    }
                                }
                            },
                            onDragCancel = {
                                scope.launch {
                                    animate(
                                        dismissOffset,
                                        0f,
                                        animationSpec = spring<Float>(),
                                    ) { value, _ -> dismissOffset = value }
                                }
                            },
                        )
                    }
                },
        ) {
        // Cover art bleeding from the top, melting into the dominant color.
        // With "Poster" on (Tampilan > Poster), the cover is a rounded poster
        // card with margins instead of the edge-to-edge bleed.
        if (info.artworkUri != null && viewModel.settings.posterCreate) {
            Box(
                modifier = sharedCoverModifier
                    .fillMaxWidth()
                    .height(360.dp)
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 28.dp, vertical = 10.dp)
                    .graphicsLayer { alpha = coverAlpha }
                    .clip(RoundedCornerShape(24.dp)),
            ) {
                HdAsyncImage(
                    model = info.artworkUri,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        } else if (info.artworkUri != null) {
            // The cover dissolves into the blurred artwork behind it instead
            // of ending in a flat colour band, so the top and the background
            // look like one continuous surface. Offscreen compositing keeps
            // the DstIn fade inside this box only.
            Box(
                modifier = sharedCoverModifier
                    .fillMaxWidth()
                    .height(470.dp)
                    .align(Alignment.TopCenter)
                    .graphicsLayer {
                        alpha = coverAlpha
                        compositingStrategy = CompositingStrategy.Offscreen
                    }
                    .drawWithContent {
                        drawContent()
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black,
                                    Color.Black.copy(alpha = 0f),
                                ),
                                startY = size.height * 0.5f,
                                endY = size.height,
                            ),
                            blendMode = BlendMode.DstIn,
                        )
                    },
            ) {
                // Cover crossfades into the next song's artwork.
                AnimatedContent(
                    targetState = info.artworkUri,
                    transitionSpec = {
                        fadeIn(animationSpec = tween(durationMillis = 450)) togetherWith
                            fadeOut(animationSpec = tween(durationMillis = 450))
                    },
                    label = "coverFade",
                    modifier = Modifier.fillMaxSize(),
                ) { uri ->
                    if (uri != null) {
                        HdAsyncImage(
                            model = uri,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars)
                .padding(horizontal = 28.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.pressSquish(),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Tutup",
                        modifier = Modifier.size(34.dp),
                        tint = onDominant,
                    )
                }
                Spacer(Modifier.weight(1f))
                IconButton(
                    onClick = { ambient = !ambient; if (ambient) showLyrics = false },
                    modifier = Modifier.pressSquish(),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DarkMode,
                        contentDescription = "Mode ambient",
                        modifier = Modifier.size(24.dp),
                        tint = if (ambient) onDominant else dimOnDominant,
                    )
                }
                // Glass pill with the quick actions, like the design's top bar.
                LiquidGlassContainer(
                    modifier = Modifier
                        .height(44.dp)
                        .width(116.dp)
                        .clip(CircleShape),
                ) {
                    Row(
                        Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_share_custom),
                            contentDescription = "Bagikan",
                            modifier = Modifier
                                .size(20.dp)
                                .pressSquish()
                                .clickable { shareCurrent() },
                            tint = onDominant,
                        )
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "Menu lagu",
                            modifier = Modifier
                                .size(22.dp)
                                .pressSquish()
                                .clickable {
                                    showPlaylistPicker = false
                                    showSongMenu = true
                                },
                            tint = onDominant,
                        )
                    }
                }
            }

            // Lyrics page = the player layout with the cover area swapped for
            // the animated lyrics, exactly like the design.
            if (ambient) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.weight(1f))
                    Box(
                        Modifier
                            .size(210.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .background(Color.Black.copy(alpha = 0.25f)),
                    ) {
                        HdAsyncImage(
                            model = info.artworkUri,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Spacer(Modifier.height(22.dp))
                    Text(
                        text = info.title,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = onDominant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = info.artist,
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
                        color = dimOnDominant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                    if (viewModel.lyrics != null) {
                        Spacer(Modifier.height(14.dp))
                        AnimatedContent(
                            targetState = pillLine,
                            transitionSpec = {
                                (fadeIn(tween(420)) + slideInVertically { it / 2 }) togetherWith
                                    (fadeOut(tween(260)) + slideOutVertically { -it / 2 })
                            },
                            label = "ambientLyric",
                        ) { line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = onDominant.copy(alpha = 0.92f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 20.dp),
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                }
            } else if (showLyrics) {
                LyricsPanel(
                    lyrics = viewModel.lyrics,
                    isLoading = viewModel.lyricsLoading,
                    error = viewModel.lyricsError,
                    positionProvider = viewModel::livePositionMs,
                    onRetry = viewModel::retryLyrics,
                    onSeekTo = viewModel::seekTo,
                    litColorOverride = onDominant,
                    dimColorOverride = dimOnDominant,
                    backgroundOverride = Color.Transparent,
                    onLineLongPress = { shareLine = it },
                    animated = viewModel.settings.lyricsStyle != "Statis",
                    smooth = viewModel.settings.lyricsSmooth,
                    textSizeSp = viewModel.settings.lyricsTextSize,
                    bold = viewModel.settings.lyricsBold,
                    centerAlign = viewModel.settings.lyricsCenter,
                    karaokeEnabled = viewModel.settings.karaokeEnabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = info.title,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 20.sp,
                            lineHeight = 24.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = onDominant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Start,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = info.artist,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 15.sp,
                            lineHeight = 19.sp,
                            fontWeight = FontWeight.Normal,
                        ),
                        color = dimOnDominant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Start,
                    )
                    if (viewModel.lyrics != null && !showLyrics) {
                        Spacer(Modifier.height(6.dp))
                        // Current lyric, rolling under the artist like Apple Music.
                        AnimatedContent(
                            targetState = pillLine,
                            transitionSpec = {
                                (fadeIn(tween(420)) + slideInVertically { it / 2 }) togetherWith
                                    (fadeOut(tween(260)) + slideOutVertically { -it / 2 })
                            },
                            label = "artistLyric",
                        ) { line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = dimOnDominant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                LiquidGlassContainer(
                    modifier = Modifier
                        .size(46.dp)
                        .pressSquish()
                        .clip(CircleShape)
                        .clickable {
                            if (isLiked) {
                                likedPlaylist?.let { viewModel.removeCurrentFromUserPlaylist(it) }
                            } else {
                                val playlist = likedPlaylist
                                    ?: viewModel.createUserPlaylist("Disukai")
                                if (playlist != null) {
                                    viewModel.addCurrentToUserPlaylist(playlist)
                                }
                            }
                        },
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isLiked) Icons.Rounded.Favorite
                            else Icons.Rounded.FavoriteBorder,
                            contentDescription = if (isLiked) "Disukai" else "Suka",
                            modifier = Modifier.size(24.dp),
                            tint = onDominant,
                        )
                    }
                }
            }

            Spacer(Modifier.height(26.dp))

            if (isSeekable) {
                PlayerProgressBar(
                    positionMs = viewModel.positionMs,
                    durationMs = duration,
                    enabled = true,
                    onSeek = viewModel::seekTo,
                    progressColor = onDominant,
                    trackColor = onDominant.copy(alpha = 0.35f),
                    timeColor = onDominant,
                )
            } else {
                Text(
                    text = "Siaran langsung",
                    style = MaterialTheme.typography.bodyMedium,
                    color = dimOnDominant,
                )
                Spacer(Modifier.height(22.dp))
            }

            MixingIndicator(
                active = viewModel.mixingActive,
                baseColor = onDominant,
            )

            Spacer(Modifier.height(18.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LiquidGlassContainer(
                    modifier = Modifier
                        .size(52.dp)
                        .pressSquish()
                        .clip(CircleShape)
                        .clickable { ambient = false; showLyrics = !showLyrics },
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.ic_lyrics_apple),
                            contentDescription = "Lirik",
                            modifier = Modifier.size(24.dp),
                            tint = onDominant,
                        )
                    }
                }

                IconButton(
                    onClick = viewModel::previous,
                    modifier = Modifier
                        .size(56.dp)
                        .pressSquish(),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = "Sebelumnya",
                        modifier = Modifier.size(42.dp),
                        tint = onDominant,
                    )
                }

                IconButton(
                    onClick = viewModel::togglePlayPause,
                    modifier = Modifier
                        .size(76.dp)
                        .pressSquish(),
                ) {
                    if (viewModel.isResolvingStream || viewModel.isBuffering) {
                        CircularProgressIndicator(
                            color = onDominant,
                            modifier = Modifier.size(40.dp),
                            strokeWidth = 4.dp,
                        )
                    } else {
                        Icon(
                            painter = painterResource(
                                if (viewModel.isPlaying) R.drawable.ic_pause_custom
                                else R.drawable.ic_play_custom,
                            ),
                            contentDescription = if (viewModel.isPlaying) "Jeda" else "Putar",
                            modifier = Modifier.size(54.dp),
                            tint = onDominant,
                        )
                    }
                }

                IconButton(
                    onClick = viewModel::next,
                    modifier = Modifier
                        .size(56.dp)
                        .pressSquish(),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Berikutnya",
                        modifier = Modifier.size(42.dp),
                        tint = onDominant,
                    )
                }

                LiquidGlassContainer(
                    modifier = Modifier
                        .size(52.dp)
                        .pressSquish()
                        .clip(CircleShape)
                        .clickable {
                            showPlaylistPicker = false
                            showSongMenu = true
                        },
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Equalizer,
                            contentDescription = "Opsi pemutaran",
                            modifier = Modifier.size(24.dp),
                            tint = onDominant,
                        )
                    }
                }
            }

            Spacer(Modifier.height(28.dp))

            // Glass "up next" pill with repeat / shuffle, like the design.
            LiquidGlassContainer(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .clip(CircleShape)
                    .clickable { showQueue = true },
            ) {
                Row(
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val nextSong = viewModel.upNextSong
                    Box(
                        Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f)),
                    ) {
                        if (nextSong != null) {
                            HdAsyncImage(
                                model = nextSong.thumbnailUrl,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Selanjutnya",
                            style = MaterialTheme.typography.labelSmall,
                            color = dimOnDominant,
                        )
                        Text(
                            text = nextSong?.title ?: "Tidak ada antrian",
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.Bold,
                            ),
                            color = onDominant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .pressSquish()
                            .clickable { showSleepTimer = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Timer,
                            contentDescription = "Timer tidur",
                            modifier = Modifier.size(22.dp),
                            tint = if (viewModel.sleepTimerRemainingSec > 0L) onDominant else dimOnDominant,
                        )
                        if (viewModel.sleepTimerRemainingSec > 0L) {
                            Text(
                                text = "${viewModel.sleepTimerRemainingSec / 60}m",
                                color = onDominant,
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.align(Alignment.BottomEnd),
                            )
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    val repeatTint =
                        if (viewModel.repeatMode != Player.REPEAT_MODE_OFF) onDominant
                        else dimOnDominant
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .pressSquish()
                            .clickable { viewModel.cycleRepeat() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_repeat_custom),
                            contentDescription = "Ulangi",
                            modifier = Modifier.fillMaxSize(),
                            tint = repeatTint,
                        )
                        if (viewModel.repeatMode == Player.REPEAT_MODE_ONE) {
                            Text(
                                text = "1",
                                color = repeatTint,
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.align(Alignment.BottomEnd),
                            )
                        }
                    }
                    Spacer(Modifier.width(18.dp))
                    Icon(
                        painter = painterResource(R.drawable.ic_shuffle_custom),
                        contentDescription = "Acak",
                        modifier = Modifier
                            .size(24.dp)
                            .pressSquish()
                            .clickable { viewModel.toggleShuffle() },
                        tint = if (viewModel.shuffleEnabled) onDominant else dimOnDominant,
                    )
                    Spacer(Modifier.width(8.dp))
                }
            }

            Spacer(Modifier.height(34.dp))
        }
        }

        // The lyrics now render inside the player layout (cover area swapped
        // for the animated lyrics), so no separate full-screen page is needed.

        // Long-press on any lyric line opens the share sheet with that line
        // already selected; text or picture can be shared from there.
        shareLine?.let { line ->
            LyricsShareDialog(
                title = info.title,
                artist = info.artist,
                artworkUri = info.artworkUri,
                lines = viewModel.lyrics?.lines?.map { it.text }?.filter { it.isNotBlank() }
                    ?: emptyList(),
                initialLine = line,
                onDismiss = { shareLine = null },
            )
        }

        if (showSleepTimer) {
            AlertDialog(
                onDismissRequest = { showSleepTimer = false },
                title = { Text("Timer tidur") },
                text = {
                    Column {
                        if (viewModel.sleepTimerRemainingSec > 0L) {
                            val mins = viewModel.sleepTimerRemainingSec / 60
                            val secs = viewModel.sleepTimerRemainingSec % 60
                            Text(
                                text = "Berhenti dalam $mins:${secs.toString().padStart(2, '0')}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(bottom = 8.dp),
                            )
                        }
                        listOf(0, 10, 15, 30, 45, 60).forEach { minutes ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.setSleepTimer(minutes)
                                        showSleepTimer = false
                                    }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = if (minutes == 0) "Nonaktif" else "$minutes menit",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (viewModel.sleepTimerMinutes == minutes) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                if (viewModel.sleepTimerMinutes == minutes) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { showSleepTimer = false }) { Text("Tutup") }
                },
            )
        }

        // "Selanjutnya" pill: slides up the next 50 songs in the queue.
        if (showQueue) {
            val queueSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { showQueue = false },
                sheetState = queueSheetState,
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                ) {
                    Text(
                        text = "Antrean berikutnya",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                    val queue = viewModel.upNextSongs
                    if (queue.isEmpty()) {
                        Text(
                            text = "Tidak ada lagu berikutnya.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    } else {
                        LazyColumn(
                            Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false),
                        ) {
                            itemsIndexed(queue, key = { index, song -> "$index-${song.videoId}" }) { index, song ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable {
                                            viewModel.playQueueSong(song)
                                            showQueue = false
                                        }
                                        .padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant),
                                    ) {
                                        HdAsyncImage(
                                            model = song.thumbnailUrl,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = song.title,
                                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = song.artist,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }
        }

        // Song overflow menu: slides up from the bottom like a sheet.
        if (showSongMenu) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = {
                    showSongMenu = false
                    showPlaylistPicker = false
                },
                sheetState = sheetState,
                containerColor = Color.Transparent,
                tonalElevation = 0.dp,
                scrimColor = Color.Black.copy(alpha = 0.4f),
                shape = GlassSheetShape,
                contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
                dragHandle = null,
            ) {
                GlassMenuSheet(coverModel = info.artworkUri) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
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
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = info.title,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = info.artist,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(
                            onClick = {
                                if (isLiked) {
                                    likedPlaylist?.let { viewModel.removeCurrentFromUserPlaylist(it) }
                                } else {
                                    val playlist = likedPlaylist
                                        ?: viewModel.createUserPlaylist("Disukai")
                                    if (playlist != null) {
                                        viewModel.addCurrentToUserPlaylist(playlist)
                                    }
                                }
                            },
                        ) {
                            Icon(
                                imageVector = if (isLiked) Icons.Rounded.Favorite
                                else Icons.Rounded.FavoriteBorder,
                                contentDescription = if (isLiked) "Disukai" else "Suka",
                                tint = if (isLiked) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    if (showPlaylistPicker) {
                        Text(
                            text = "Tambahkan ke playlist",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                        if (viewModel.userPlaylists.isNotEmpty()) {
                            Text(
                                text = "Playlist Anda",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp, bottom = 6.dp),
                            )
                            viewModel.userPlaylists.forEach { playlist ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { viewModel.addCurrentToUserPlaylist(playlist) }
                                        .padding(vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant),
                                    ) {
                                        playlist.songs.firstOrNull()?.thumbnailUrl
                                            ?.takeIf { it.isNotBlank() }
                                            ?.let { url ->
                                                HdAsyncImage(
                                                    model = url,
                                                    contentDescription = null,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize(),
                                                )
                                            }
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = playlist.name,
                                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${playlist.songs.size} lagu · ${if (playlist.isPublic) "Publik" else "Privat"}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                        if (viewModel.importedPlaylists.isEmpty() && viewModel.userPlaylists.isEmpty()) {
                            Text(
                                text = "Belum ada playlist. Buat di Library → Playlist Anda, atau impor dari Akun → Pemutaran.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 8.dp),
                            )
                        } else {
                            viewModel.importedPlaylists.forEach { playlist ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { viewModel.addCurrentToImportedPlaylist(playlist) }
                                        .padding(vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant),
                                    ) {
                                        playlist.songs.firstOrNull()?.thumbnailUrl
                                            ?.takeIf { it.isNotBlank() }
                                            ?.let { url ->
                                                HdAsyncImage(
                                                    model = url,
                                                    contentDescription = null,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize(),
                                                )
                                            }
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = playlist.title,
                                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${playlist.source} · ${playlist.songs.size} lagu",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            MenuQuickAction(
                                icon = Icons.Rounded.PlaylistPlay,
                                label = "Putar berikutnya",
                                onClick = { viewModel.playNextFromMenu() },
                                modifier = Modifier.weight(1f),
                            )
                            MenuQuickAction(
                                icon = Icons.Rounded.PlaylistAdd,
                                label = "Tambah ke playlist",
                                onClick = { showPlaylistPicker = true },
                                modifier = Modifier.weight(1f),
                            )
                            MenuQuickAction(
                                painter = painterResource(R.drawable.ic_share_custom),
                                label = "Bagikan",
                                onClick = { shareCurrent() },
                                modifier = Modifier.weight(1f),
                            )
                        }

                        Spacer(Modifier.height(12.dp))

                        MenuGroup {
                            MenuGroupItem(
                                icon = Icons.Rounded.QueueMusic,
                                title = "Tambah ke antrean",
                                subtitle = "Tambahkan ke akhir antrean",
                                onClick = { viewModel.addCurrentToQueue() },
                            )
                        }

                        Spacer(Modifier.height(10.dp))

                        MenuGroup {
                            MenuGroupItem(
                                icon = Icons.Rounded.LibraryMusic,
                                title = "Tambah ke pustaka",
                                subtitle = "Simpan ke pustaka",
                                onClick = {
                                    val playlist = likedPlaylist
                                        ?: viewModel.createUserPlaylist("Disukai")
                                    if (playlist != null) {
                                        viewModel.addCurrentToUserPlaylist(playlist)
                                    }
                                },
                            )
                        }

                        Spacer(Modifier.height(10.dp))

                        MenuGroup {
                            MenuGroupItem(
                                icon = Icons.Rounded.Download,
                                title = "Unduh",
                                subtitle = "Unduh untuk pemutaran offline",
                                onClick = { viewModel.downloadCurrentSong(false) },
                            )
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            )
                            MenuGroupItem(
                                icon = Icons.Rounded.SaveAlt,
                                title = "Simpan ke perangkat",
                                onClick = { viewModel.downloadCurrentSong(true) },
                            )
                        }
                    }

                    viewModel.menuMessage?.let { message ->
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
    }
}

/** One of the three equal quick actions at the top of the song menu. */
@Composable
private fun MenuQuickAction(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    painter: Painter? = null,
) {
    Column(
        modifier = modifier
            .pressSquish()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when {
            painter != null -> Icon(
                painter = painter,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onSurface,
            )
            icon != null -> Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

/** Rounded card that stacks menu rows, separated by thin dividers. */
@Composable
private fun MenuGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
    ) {
        content()
    }
}

@Composable
private fun MenuGroupItem(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(24.dp),
            tint = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Apple Music style lyrics inside the player: the active line is bright and
 * bold, neighbours fade with distance, and the list scrolls smoothly as the
 * song advances.
 */
@Composable
private fun InlineLyrics(
    lyrics: Lyrics?,
    positionMs: Long,
    litColor: Color,
    dimColor: Color,
    modifier: Modifier = Modifier,
) {
    if (lyrics == null || lyrics.lines.isEmpty()) {
        Spacer(modifier)
        return
    }
    val activeIndex = remember(lyrics, positionMs) {
        lyrics.lines.indexOfLast { it.timeMs <= positionMs }.coerceAtLeast(0)
    }
    val listState = rememberLazyListState()
    LaunchedEffect(activeIndex) {
        listState.animateScrollToItem((activeIndex - 1).coerceAtLeast(0))
    }
    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = PaddingValues(vertical = 10.dp),
    ) {
        itemsIndexed(lyrics.lines) { index, line ->
            val active = index == activeIndex
            val distance = kotlin.math.abs(index - activeIndex)
            val alpha = when {
                active -> 1f
                distance == 1 -> 0.55f
                distance == 2 -> 0.32f
                else -> 0.16f
            }
            val size by animateFloatAsState(
                targetValue = if (active) 26f else 22f,
                animationSpec = spring(dampingRatio = 0.8f, stiffness = 300f),
                label = "lyricSize",
            )
            Text(
                text = line.text,
                color = if (active) litColor else dimColor.copy(alpha = alpha),
                fontSize = size.sp,
                lineHeight = (size * 1.25f).sp,
                fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp)
                    .graphicsLayer {
                        val scale = if (active) 1f else 0.96f
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin(0f, 0.5f)
                    },
            )
        }
    }
}
