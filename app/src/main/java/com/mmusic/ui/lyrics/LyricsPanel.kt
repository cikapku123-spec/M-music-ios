package com.mmusic.ui.lyrics

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mmusic.data.lyrics.LyricLine
import com.mmusic.data.lyrics.Lyrics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Scroll easing taken from Metrolist's lyrics scroll (LyPlusScrollEasing). */
private val ScrollEasing = CubicBezierEasing(0.41f, 0f, 0.12f, 0.99f)

private const val INTERLUDE_MIN_GAP_MS = 4_000L

// --- Metrolist lyrics animation constants (LyricsScrollAnimation / LyricsRetiming) ---
private const val LYRICS_FORCED_SCROLL_MS = 500
private const val SCROLL_LOOK_AHEAD_MIN_MS = 350L
private const val SCROLL_LOOK_AHEAD_MAX_MS = 500L
private const val SCROLL_ANIMATION_MAX_DURATION_MS = 450L
private const val SCROLL_DELAY_INCREMENT_RATIO = 0.1f
private const val SPRING_ZETA_TIGHT_GAP = 0.85f
private const val SPRING_ZETA_WIDE_GAP = 0.73f
private const val SPRING_ZETA_DEFAULT = 0.78f
private const val SPRING_GAP_MAX_MS = 2500L
private const val MAX_STAGGER_STEPS = 12

/** Metrolist: scroll duration grows with look-ahead, capped at 450ms. */
private fun calculateScrollDurationMs(scrollLookAheadMs: Long): Long =
    minOf(SCROLL_ANIMATION_MAX_DURATION_MS, scrollLookAheadMs)

private fun calculateAppleScrollDurationMs(appleScrollDurationMs: Long): Long =
    (appleScrollDurationMs * 0.65f).roundToLong().coerceIn(SCROLL_LOOK_AHEAD_MIN_MS, SCROLL_LOOK_AHEAD_MAX_MS)

/** Metrolist: spring damping interpolates tight->wide gap, rounded to 0.02 steps. */
private fun resolveDynamicSpringZeta(gapMs: Long?): Float {
    val raw = if (gapMs != null) {
        val t = (gapMs.toFloat() / SPRING_GAP_MAX_MS).coerceIn(0f, 1f)
        SPRING_ZETA_TIGHT_GAP + (SPRING_ZETA_WIDE_GAP - SPRING_ZETA_TIGHT_GAP) * t
    } else {
        SPRING_ZETA_DEFAULT
    }
    return (kotlin.math.round(raw.coerceIn(0.3f, 0.97f) * 50f) / 50f)
}

/**
 * Metrolist's LyPlusSpring: peak phase follows LyPlusScrollEasing, then a
 * cosine settle tail returns to rest (slight overshoot). Ported from
 * Metrolist's LyricsScrollAnimation.kt (YouLyPlus-derived, MIT).
 */
private class LyPlusSpring(
    private val peakMs: Float,
    zeta: Float = SPRING_ZETA_DEFAULT,
    settleRatio: Float = 1.5f,
) {
    private val tailMs = peakMs * settleRatio
    private val peakValue: Float
    val totalMs: Float = peakMs + tailMs

    init {
        val peakS = peakMs / 1000.0
        val omegaD = kotlin.math.PI / peakS
        val omega0 = omegaD / kotlin.math.sqrt(1.0 - zeta * zeta)
        val decayRate = zeta * omega0
        val dt = 1.0 / 120.0
        var pv = 1.0
        var t = 0.0
        while (t <= peakS) {
            pv = 1.0 - kotlin.math.exp(-decayRate * t) *
                (kotlin.math.cos(omegaD * t) + (decayRate / omegaD) * kotlin.math.sin(omegaD * t))
            t += dt
        }
        peakValue = pv.toFloat()
    }

    fun value(tMs: Float): Float = when {
        tMs <= 0f -> 0f
        tMs >= totalMs -> 1f
        tMs < peakMs -> peakValue * ScrollEasing.transform(tMs / peakMs)
        else -> {
            val u = (tMs - peakMs) / tailMs
            1f + (peakValue - 1f) * 0.5f * (1f + kotlin.math.cos(kotlin.math.PI.toFloat() * u))
        }
    }

    val easing: androidx.compose.animation.core.Easing =
        androidx.compose.animation.core.Easing { fraction -> value(fraction * totalMs) }
}

private sealed interface LyricsItem {
    val key: String

    data class LineItem(val index: Int, val line: LyricLine) : LyricsItem {
        override val key: String get() = "L$index"
    }

    data class Interlude(val startMs: Long, val endMs: Long, val nextLineIndex: Int) : LyricsItem {
        override val key: String get() = "I$nextLineIndex"
    }
}

/**
 * Fade-in stagger when the panel first opens: items appear in order while
 * the panel is young, then snap straight in when recycled during scrolling.
 */
@Composable
private fun entranceAlpha(key: String, order: Int, openedAtNanos: Long): Float {
    val anim = remember(key) { Animatable(0f) }
    LaunchedEffect(key) {
        val elapsedMs = (System.nanoTime() - openedAtNanos) / 1_000_000
        if (elapsedMs > 700) {
            anim.snapTo(1f)
        } else {
            val wait = (order.coerceAtMost(10) * 110L - elapsedMs).coerceAtLeast(0L)
            if (wait > 0) delay(wait)
            anim.animateTo(1f, tween(durationMillis = 450))
        }
    }
    return anim.value
}

/** Big pulsing dots shown during the intro and instrumental gaps. */
@Composable
private fun InterludeDots(active: Boolean, color: Color) {
    var pulse by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            pulse = !pulse
            delay(620)
        }
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.height(24.dp),
    ) {
        InterludeDot(delayMillis = 0, pulse = pulse, active = active, color = color)
        InterludeDot(delayMillis = 170, pulse = pulse, active = active, color = color)
        InterludeDot(delayMillis = 340, pulse = pulse, active = active, color = color)
    }
}

@Composable
private fun InterludeDot(delayMillis: Int, pulse: Boolean, active: Boolean, color: Color) {
    val alpha by animateFloatAsState(
        targetValue = when {
            !active -> 0.35f
            pulse -> 1f
            else -> 0.3f
        },
        animationSpec = tween(durationMillis = 420, delayMillis = delayMillis),
        label = "interludeDot",
    )
    Box(
        Modifier
            .size(10.dp)
            .graphicsLayer { this.alpha = alpha }
            .background(color, androidx.compose.foundation.shape.CircleShape),
    )
}

@Composable
fun LyricsPanel(
    lyrics: Lyrics?,
    isLoading: Boolean,
    error: String?,
    positionProvider: () -> Long,
    onRetry: () -> Unit,
    onSeekTo: (Long) -> Unit = {},
    litColorOverride: Color? = null,
    dimColorOverride: Color? = null,
    backgroundOverride: Color? = null,
    showProviderLabel: Boolean = true,
    onLineLongPress: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
    animated: Boolean = true,
    smooth: Boolean = true,
    textSizeSp: Float = 22f,
    bold: Boolean = true,
    centerAlign: Boolean = false,
    karaokeEnabled: Boolean = true,
) {
    when {
        lyrics == null && isLoading -> LyricsPlaceholder(
            modifier = modifier,
            title = "Mencari lirik…",
            subtitle = "BetterLyrics · Unison · Limusic · SimpMusic · LRCLIB",
            showSpinner = true,
            litColor = litColorOverride,
            dimColor = dimColorOverride,
        )

        lyrics == null -> LyricsPlaceholder(
            modifier = modifier,
            title = error ?: "Lirik tidak ditemukan",
            subtitle = "Coba lagi, atau lagu ini memang belum punya lirik tersinkron.",
            onRetry = onRetry,
            litColor = litColorOverride,
            dimColor = dimColorOverride,
        )

        !lyrics.synced -> UnsyncedLyrics(
            lyrics = lyrics,
            modifier = modifier,
            litColor = litColorOverride,
            showProviderLabel = showProviderLabel,
            textSizeSp = textSizeSp,
            bold = bold,
            centerAlign = centerAlign,
        )

        else -> SyncedLyrics(
            lyrics = lyrics,
            positionProvider = positionProvider,
            onSeekTo = onSeekTo,
            litColorOverride = litColorOverride,
            dimColorOverride = dimColorOverride,
            backgroundOverride = backgroundOverride,
            showProviderLabel = showProviderLabel,
            onLineLongPress = onLineLongPress,
            animated = animated,
            smooth = smooth,
            textSizeSp = textSizeSp,
            bold = bold,
            centerAlign = centerAlign,
            karaokeEnabled = karaokeEnabled,
            modifier = modifier,
        )
    }
}

@Composable
private fun LyricsPlaceholder(
    modifier: Modifier,
    title: String,
    subtitle: String,
    showSpinner: Boolean = false,
    onRetry: (() -> Unit)? = null,
    litColor: Color? = null,
    dimColor: Color? = null,
) {
    Column(
        modifier = modifier.fillMaxSize().padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (showSpinner) {
            CircularProgressIndicator(
                modifier = Modifier.height(36.dp),
                color = dimColor ?: MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(18.dp))
        } else {
            Icon(
                imageVector = Icons.Rounded.Lyrics,
                contentDescription = null,
                tint = dimColor ?: MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = litColor ?: MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = dimColor ?: MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (onRetry != null) {
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onRetry) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.height(18.dp))
                Spacer(Modifier.padding(horizontal = 4.dp))
                Text("Coba lagi")
            }
        }
    }
}

@Composable
private fun UnsyncedLyrics(
    lyrics: Lyrics,
    modifier: Modifier,
    litColor: Color? = null,
    showProviderLabel: Boolean = true,
    textSizeSp: Float = 22f,
    bold: Boolean = true,
    centerAlign: Boolean = false,
) {
    Box(modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 16.dp, top = 24.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.Start,
        ) {
            lyrics.lines.forEach { line ->
                Text(
                    text = line.text,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = textSizeSp.sp,
                        lineHeight = (textSizeSp + 8).sp,
                        fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold,
                    ),
                    color = litColor?.copy(alpha = 0.9f) ?: MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                    textAlign = if (centerAlign) TextAlign.Center else TextAlign.Start,
                    modifier = Modifier.padding(vertical = 7.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
        }
        if (showProviderLabel) {
            ProviderLabel(
                provider = lyrics.provider,
                modifier = Modifier.align(Alignment.BottomCenter),
                color = litColor?.copy(alpha = 0.55f),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SyncedLyrics(
    lyrics: Lyrics,
    positionProvider: () -> Long,
    onSeekTo: (Long) -> Unit,
    litColorOverride: Color? = null,
    dimColorOverride: Color? = null,
    backgroundOverride: Color? = null,
    showProviderLabel: Boolean = true,
    onLineLongPress: ((String) -> Unit)? = null,
    animated: Boolean = true,
    smooth: Boolean = true,
    textSizeSp: Float = 22f,
    bold: Boolean = true,
    centerAlign: Boolean = false,
    karaokeEnabled: Boolean = true,
    modifier: Modifier,
) {
    val lines = lyrics.lines
    val positionState = remember { mutableLongStateOf(0L) }
    val currentPosition by rememberUpdatedState(positionProvider)

    LaunchedEffect(Unit) {
        while (true) {
            positionState.longValue = currentPosition().coerceAtLeast(0L)
            withFrameMillis { }
        }
    }

    val activeIndex by remember(lines) {
        derivedStateOf {
            val position = positionState.longValue
            var index = 0
            for (i in lines.indices) {
                if (lines[i].timeMs <= position + 80L) index = i else break
            }
            index
        }
    }

    // Lines sharing one timestamp (duet / backing-vocal pairs) form a group:
    // scrolling/highlighting targets the group's first line so the panel
    // doesn't jump and flicker between the paired lines.
    val activeGroupStart by remember(lines) {
        derivedStateOf {
            var start = activeIndex
            val timeMs = lines.getOrNull(activeIndex)?.timeMs
            while (start > 0 && lines[start - 1].timeMs == timeMs) start--
            start
        }
    }

    // Display items: lyric lines plus animated "..." interludes for the intro
    // and every vocal gap of at least a few seconds.
    val items = remember(lines) {
        val built = mutableListOf<LyricsItem>()
        var previousEnd: Long? = null
        lines.forEachIndexed { index, line ->
            val gapStart = previousEnd
            if (index == 0 && line.timeMs >= INTERLUDE_MIN_GAP_MS) {
                built.add(LyricsItem.Interlude(startMs = 0L, endMs = line.timeMs, nextLineIndex = 0))
            } else if (gapStart != null && line.timeMs - gapStart >= INTERLUDE_MIN_GAP_MS) {
                built.add(
                    LyricsItem.Interlude(
                        startMs = gapStart,
                        endMs = line.timeMs,
                        nextLineIndex = index,
                    )
                )
            }
            built.add(LyricsItem.LineItem(index = index, line = line))
            previousEnd = line.endMs ?: (line.timeMs + 5_000L)
        }
        built
    }

    val scrollTargetKey by remember(items) {
        derivedStateOf {
            val position = positionState.longValue
            val interlude = items.filterIsInstance<LyricsItem.Interlude>()
                .firstOrNull { position >= it.startMs && position < it.endMs }
            interlude?.key ?: "L$activeGroupStart"
        }
    }

    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val background = backgroundOverride ?: MaterialTheme.colorScheme.background
    val openedAtNanos = remember(lyrics) { System.nanoTime() }
    val style = MaterialTheme.typography.titleLarge.copy(
        fontSize = textSizeSp.sp,
        lineHeight = (textSizeSp + 8).sp,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold,
        letterSpacing = 0.sp,
    )
    val litColor = litColorOverride ?: MaterialTheme.colorScheme.onSurface
    val dimColor = dimColorOverride ?: MaterialTheme.colorScheme.onSurfaceVariant
    // Neutral palette only — no colored accent in the wipe.
    val accent = litColor
    // Apple-Music word karaoke only for sources that actually provide timings,
    // and only when the user picked an animated lyrics style.
    val karaoke = animated && karaokeEnabled && !centerAlign &&
        lyrics.provider in setOf("BetterLyrics", "Unison", "Limusic", "SimpMusic")

    BoxWithConstraints(
        modifier = modifier.fillMaxSize().clipToBounds(),
    ) {
        val heightPx = constraints.maxHeight.toFloat()
        val targetCenterPx = heightPx * 0.40f

        val listState = rememberLazyListState()
        // --- Metrolist FLIP scroll animation (Apple Music style) ---
        val flipScope = rememberCoroutineScope()
        // FLIP jump+replay caused visible stutter; use LazyColumn's smooth
        // animated scroll instead. Keep the spring spec for line visuals.
        val useFlipScroll = false
        val activeGapMs = remember(lines, activeIndex, scrollTargetKey) {
            if (scrollTargetKey.startsWith("I")) {
                null
            } else {
                val current = lines.getOrNull(activeIndex)
                val next = lines.getOrNull(activeIndex + 1)
                if (current != null && next != null) {
                    next.timeMs - (current.endMs ?: (current.timeMs + 5_000L))
                } else {
                    null
                }
            }
        }
        val scrollDurationMs = remember(activeGapMs) {
            val clampedGap = (activeGapMs ?: 750L).coerceIn(200L, 750L)
            val t = (clampedGap - 200L).toFloat() / 550f
            val leadMs = (150L + t * 600L).roundToLong()
            calculateScrollDurationMs(calculateAppleScrollDurationMs(leadMs))
        }
        val springZeta = remember(activeGapMs) { resolveDynamicSpringZeta(activeGapMs) }
        val flipSpring = remember(scrollDurationMs, springZeta) {
            LyPlusSpring(scrollDurationMs.toFloat(), springZeta)
        }
        val flipDelayIncrementMs = scrollDurationMs * SCROLL_DELAY_INCREMENT_RATIO
        val itemHeights = remember(lyrics) { HashMap<String, Int>() }
        var heightsVersion by remember(lyrics) { mutableIntStateOf(0) }
        var initialized by remember(lyrics) { mutableStateOf(false) }
        var lastCentered by remember(lyrics) { mutableStateOf<Pair<String, Int>?>(null) }
        var lastSyncNonce by remember(lyrics) { mutableIntStateOf(-1) }
        var autoScrollPaused by remember(lyrics) { mutableStateOf(false) }
        var programmaticScroll by remember { mutableStateOf(false) }
        var syncNonce by remember(lyrics) { mutableIntStateOf(0) }
        // Bumped only on a real programmatic line change: FLIP animations are
        // gated on this so unrelated relayouts (height corrections, manual
        // scrolling, recycling) don't replay them and glitch the lines.
        var flipEpoch by remember(lyrics) { mutableIntStateOf(0) }
        val defaultItemHeightPx = with(density) { 56.dp.roundToPx() }

        // Manual drag pauses auto-scroll until the user taps "Sinkronkan".
        LaunchedEffect(listState, lyrics) {
            snapshotFlow { listState.isScrollInProgress }.collect { inProgress ->
                if (inProgress && !programmaticScroll) {
                    autoScrollPaused = true
                }
            }
        }

        // LazyColumn clamps scrolling at both ends, so the final lines can
        // never be scrolled off-screen, and items past the first screen are
        // measured properly instead of at height 0.
        LaunchedEffect(scrollTargetKey, targetCenterPx, heightsVersion, syncNonce) {
            if (autoScrollPaused) return@LaunchedEffect
            val index = items.indexOfFirst { it.key == scrollTargetKey }
            if (index < 0) return@LaunchedEffect
            val itemHeight = itemHeights[scrollTargetKey] ?: defaultItemHeightPx
            val scrollOffset = (-(targetCenterPx - itemHeight / 2f)).roundToInt()
            val signature = scrollTargetKey to scrollOffset
            val isManualSync = syncNonce != lastSyncNonce
            lastSyncNonce = syncNonce
            if (lastCentered == signature && !isManualSync) return@LaunchedEffect
            val previous = lastCentered
            lastCentered = signature

            // Height-only correction for the same target: snap silently so we don't
            // restart/cancel an in-flight animation (that caused visible stutter).
            val heightOnlyCorrection = initialized && previous?.first == scrollTargetKey && !isManualSync

            if (!initialized) {
                listState.scrollToItem(index, scrollOffset)
                initialized = true
            } else {
                programmaticScroll = true
                try {
                    if (!animated || heightOnlyCorrection) {
                        listState.scrollToItem(index, scrollOffset)
                    } else {
                        // Smooth animated scroll without the old 90ms debounce
                        // which made line changes feel laggy/stuttery.
                        listState.animateScrollToItem(index, scrollOffset)
                    }
                } finally {
                    programmaticScroll = false
                }
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 24.dp,
                end = 16.dp,
                top = 24.dp,
                bottom = 320.dp,
            ),
        ) {
            items(
                count = items.size,
                key = { index: Int -> items[index].key },
            ) { index: Int ->
                val item = items[index]
                val key = item.key
                val onMeasured: (Int) -> Unit = { heightPx ->
                    val previous = itemHeights[key]
                    if (previous == null || abs(previous - heightPx) > 1) {
                        itemHeights[key] = heightPx
                        // Only the scroll target's height correction needs to
                        // restart the centering effect; bumping it for every
                        // recycled item made the whole panel relaunch constantly.
                        if (key == scrollTargetKey) heightsVersion++
                    }
                }

                // FLIP: remember this item's window top; when an instant
                // programmatic scroll moves it, replay the delta as a spring
                // translation staggered by distance from the active line.
                val flipOffset = remember(key) { Animatable(0f) }
                var lastTopY by remember(key) { mutableFloatStateOf(Float.NaN) }
                var lastFlipAtMs by remember(key) { mutableLongStateOf(0L) }
                var lastFlipEpoch by remember(key) { mutableIntStateOf(-1) }
                val onPositioned: (androidx.compose.ui.layout.LayoutCoordinates) -> Unit = onPositioned@{ coordinates ->
                    onMeasured(coordinates.size.height)
                    if (!useFlipScroll) return@onPositioned
                    val top = coordinates.positionInRoot().y
                    val prev = lastTopY
                    lastTopY = top
                    if (initialized && !autoScrollPaused && prev.isFinite()) {
                        val delta = prev - top
                        val nowMs = System.nanoTime() / 1_000_000
                        // Guards against flicker: only replay a real one-line
                        // shift, once, while no flip is already running for
                        // this item. Tiny deltas (height corrections) and huge
                        // ones (seek/recycle) must not snap the item around.
                        if (abs(delta) > 24f &&
                            abs(delta) < heightPx * 0.6f &&
                            !flipOffset.isRunning &&
                            flipEpoch != lastFlipEpoch &&
                            nowMs - lastFlipAtMs > 500
                        ) {
                            lastFlipAtMs = nowMs
                            lastFlipEpoch = flipEpoch
                            val itemLineIndex = when (item) {
                                is LyricsItem.LineItem -> item.index
                                is LyricsItem.Interlude -> item.nextLineIndex
                            }
                            // Stagger only in the scroll direction, like
                            // Metrolist: lines after the active one when moving
                            // forward (delta > 0), before it when moving back.
                            val steps = if (delta > 0f && itemLineIndex > activeIndex) {
                                (itemLineIndex - activeIndex).coerceAtMost(MAX_STAGGER_STEPS)
                            } else if (delta < 0f && itemLineIndex < activeIndex) {
                                (activeIndex - itemLineIndex).coerceAtMost(MAX_STAGGER_STEPS)
                            } else {
                                0
                            }
                            val delayMs = (steps * flipDelayIncrementMs).roundToInt()
                            flipScope.launch {
                                flipOffset.snapTo(delta)
                                flipOffset.animateTo(
                                    0f,
                                    tween(
                                        durationMillis = flipSpring.totalMs.roundToInt().coerceAtLeast(1),
                                        delayMillis = delayMs,
                                        easing = flipSpring.easing,
                                    ),
                                )
                            }
                        }
                    }
                }

                when (item) {
                    is LyricsItem.Interlude -> {
                        val isActiveInterlude = scrollTargetKey == key
                        val entrance = entranceAlpha(key, item.nextLineIndex, openedAtNanos)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp)
                                .clickable { onSeekTo(item.startMs) }
                                .graphicsLayer {
                                    this.alpha = entrance
                                    translationY = flipOffset.value
                                }
                                .onGloballyPositioned(onPositioned),
                        ) {
                            InterludeDots(active = isActiveInterlude, color = litColor)
                        }
                    }

                    is LyricsItem.LineItem -> {
                        val index = item.index
                        val line = item.line
                        val inInterlude = scrollTargetKey.startsWith("I")
                        // Paired lines (same timestamp) light up together;
                        // only the last of the pair runs the karaoke wipe.
                        val isActive = !inInterlude && index <= activeIndex &&
                            lines[index].timeMs == lines[activeIndex].timeMs
                        val isPrimary = !inInterlude && index == activeIndex
                        val isPast = if (inInterlude) {
                            index < (items.firstOrNull { it.key == scrollTargetKey } as? LyricsItem.Interlude)?.nextLineIndex ?: 0
                        } else {
                            index < activeIndex
                        }
                        val lineSpec = when {
                            !animated -> tween<Float>(durationMillis = 0)
                            useFlipScroll -> tween<Float>(
                                durationMillis = flipSpring.totalMs.roundToInt().coerceAtLeast(1),
                                easing = flipSpring.easing,
                            )
                            else -> tween<Float>(durationMillis = 280, easing = ScrollEasing)
                        }
                        val alpha by animateFloatAsState(
                            targetValue = when {
                                !animated -> if (isActive) 1f else 0.6f
                                isActive -> 1f
                                isPast -> 0.85f
                                else -> 0.55f
                            },
                            animationSpec = lineSpec,
                            label = "lyricLineAlpha",
                        )
                        val scale by animateFloatAsState(
                            targetValue = when {
                                !animated -> 1f
                                isActive -> 1.08f
                                isPast -> 0.96f
                                else -> 0.92f
                            },
                            animationSpec = lineSpec,
                            label = "lyricLineScale",
                        )
                        val entrance = if (animated) entranceAlpha(key, index, openedAtNanos) else 1f
                        val karaokeActive = isPrimary && karaoke && line.words.isNotEmpty()
                        // Plain lines lift 1dp as they light up; karaoke lines
                        // lift per passed word inside the canvas instead.
                        val lift by animateFloatAsState(
                            targetValue = if (isPrimary && !karaokeActive) {
                                with(density) { 1.dp.toPx() }
                            } else {
                                0f
                            },
                            animationSpec = lineSpec,
                            label = "lyricLineLift",
                        )

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp)
                                .combinedClickable(
                                    onClick = { onSeekTo(line.timeMs.coerceAtLeast(0L)) },
                                    onLongClick = { onLineLongPress?.invoke(line.text) },
                                )
                                .graphicsLayer {
                                    this.alpha = alpha * entrance
                                    scaleX = scale
                                    scaleY = scale
                                    translationY = flipOffset.value - lift
                                }
                                .onGloballyPositioned(onPositioned),
                        ) {
                            if (karaokeActive) {
                                KaraokeLine(
                                    line = line,
                                    positionState = positionState,
                                    style = style,
                                    litColor = litColor,
                                    dimColor = dimColor,
                                    accent = accent,
                                    textMeasurer = textMeasurer,
                                    density = density.density,
                                )
                            } else {
                                Text(
                                    text = line.text,
                                    style = if (isPrimary) {
                                        style.copy(
                                            shadow = Shadow(
                                                color = litColor.copy(alpha = 0.45f),
                                                offset = Offset.Zero,
                                                blurRadius = 14f,
                                            ),
                                        )
                                    } else {
                                        style
                                    },
                                    color = when {
                                        isActive -> litColor
                                        isPast -> litColor.copy(alpha = 0.85f)
                                        else -> dimColor
                                    },
                                    textAlign = if (centerAlign) TextAlign.Center else TextAlign.Start,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Back to auto-scroll, centered on the active lyric text.
        if (autoScrollPaused) {
            androidx.compose.material3.Button(
                onClick = {
                    autoScrollPaused = false
                    lastCentered = null
                    syncNonce++
                },
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 40.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Sync,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Sinkronkan",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }

        // Soft fade at the edges so lines melt into the background while scrolling.
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(52.dp)
                .background(Brush.verticalGradient(listOf(background, background.copy(alpha = 0f)))),
        )
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(64.dp)
                .background(Brush.verticalGradient(listOf(background.copy(alpha = 0f), background))),
        )

        if (showProviderLabel) {
            ProviderLabel(
                provider = lyrics.provider,
                modifier = Modifier.align(Alignment.BottomCenter),
                color = dimColor.copy(alpha = 0.55f),
            )
        }
    }
}

@Composable
private fun ProviderLabel(provider: String, modifier: Modifier = Modifier, color: Color? = null) {
    Text(
        text = "Lirik · $provider",
        style = MaterialTheme.typography.labelSmall,
        color = color ?: MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
        modifier = modifier.padding(bottom = 8.dp),
    )
}

private data class WordBox(
    val startX: Float,
    val endX: Float,
    val line: Int,
)

/**
 * Apple-Music style word wipe: the already-sung part of the line is drawn in the
 * lit color, the rest stays dim, and the wipe front moves word by word.
 */
@Composable
private fun KaraokeLine(
    line: LyricLine,
    positionState: androidx.compose.runtime.LongState,
    style: TextStyle,
    litColor: Color,
    dimColor: Color,
    accent: Color,
    textMeasurer: androidx.compose.ui.text.TextMeasurer,
    density: Float,
) {
    val text = line.text
    if (text.isEmpty()) return

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val widthPx = constraints.maxWidth
        if (widthPx <= 0) return@BoxWithConstraints

        val layout = remember(text, style, widthPx) {
            textMeasurer.measure(
                text = AnnotatedString(text),
                style = style,
                constraints = Constraints(maxWidth = widthPx),
            )
        }
        // Left-aligned like the static lines.
        val originX = 0f
        val lineEnd = line.endMs ?: (line.timeMs + 5_000L)
        val words = line.words

        val wordBoxes = remember(layout, text, words) {
            buildWordBoxes(layout, text, words)
        }
        val gradientWidth = remember(density) { 18f * density }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(with(LocalDensity.current) { layout.size.height.toDp() }),
        ) {
            val origin = Offset(originX, 0f)
            drawText(textLayoutResult = layout, topLeft = origin, color = dimColor)

            val position = positionState.longValue
            if (position < line.timeMs) return@Canvas

            val lit = litColor
            val fullyLit = position >= lineEnd
            var wipeLine = layout.lineCount - 1
            var wipeX = Float.POSITIVE_INFINITY

            if (!fullyLit) {
                if (words.isNotEmpty()) {
                    var activeWord = -1
                    for (i in words.indices) {
                        if (position >= words[i].startMs) activeWord = i
                    }
                    val wordIndex = if (activeWord < 0) 0 else activeWord
                    val word = words.getOrNull(wordIndex)
                    val box = wordBoxes.getOrNull(wordIndex)
                    if (word != null && box != null) {
                        val progress = if (position < word.startMs) {
                            0f
                        } else {
                            ((position - word.startMs).toFloat() /
                                (word.endMs - word.startMs).coerceAtLeast(1L).toFloat())
                                .coerceIn(0f, 1f)
                        }
                        wipeLine = box.line
                        wipeX = originX + box.startX + (box.endX - box.startX) * progress
                    }
                } else {
                    val duration = (lineEnd - line.timeMs).coerceAtLeast(1L)
                    val progress = ((position - line.timeMs).toFloat() / duration.toFloat()).coerceIn(0f, 1f)
                    val charOffset = ((text.length - 1) * progress).toInt().coerceIn(0, (text.length - 1).coerceAtLeast(0))
                    wipeLine = layout.getLineForOffset(charOffset)
                    wipeX = originX + layout.getHorizontalPosition(charOffset, true)
                }
            }

            val lineCount = layout.lineCount
            for (lineIndex in 0 until lineCount) {
                val top = layout.getLineTop(lineIndex)
                val bottom = layout.getLineBottom(lineIndex)
                val rawLeft = layout.getLineLeft(lineIndex)
                val rawRight = layout.getLineRight(lineIndex)
                val left = min(rawLeft, rawRight) + originX
                val right = max(rawLeft, rawRight) + originX
                if (right <= left) continue

                // Passed text lifts 1dp. Its glow follows the wipe front:
                // strongest at the front, thinning behind it, and once the
                // front has passed this text line the glow dies sweeping
                // right (its left edge chases its right edge over ~450ms).
                val liftPx = density
                fun DrawScope.drawLiftedLit(clipRight: Float) {
                    clipRect(left = left, top = top - liftPx, right = clipRight, bottom = bottom - liftPx) {
                        drawText(
                            textLayoutResult = layout,
                            topLeft = Offset(originX, -liftPx),
                            color = lit,
                        )
                    }
                }
                fun DrawScope.drawGlowWindow(glowRight: Float, glowLeft: Float, strength: Float) {
                    if (strength <= 0f || glowRight <= glowLeft) return
                    val slices = 3
                    val sliceW = (glowRight - glowLeft) / slices
                    for (s in 0 until slices) {
                        val sRight = glowRight - s * sliceW
                        val sLeft = sRight - sliceW
                        val a = (0.32f * strength * (1f - s * 0.3f)).coerceIn(0f, 0.32f)
                        if (a <= 0.01f) continue
                        val haloColor = lit.copy(alpha = a)
                        clipRect(
                            left = sLeft,
                            top = top - liftPx - 4f * density,
                            right = sRight,
                            bottom = bottom - liftPx + 4f * density,
                        ) {
                            drawText(
                                textLayoutResult = layout,
                                topLeft = Offset(originX - 1.5f * density, -liftPx),
                                color = haloColor,
                            )
                            drawText(
                                textLayoutResult = layout,
                                topLeft = Offset(originX + 1.5f * density, -liftPx),
                                color = haloColor,
                            )
                            drawText(
                                textLayoutResult = layout,
                                topLeft = Offset(originX, -liftPx - 1.5f * density),
                                color = haloColor,
                            )
                            drawText(
                                textLayoutResult = layout,
                                topLeft = Offset(originX, -liftPx + 1.5f * density),
                                color = haloColor,
                            )
                        }
                    }
                }
                // Time this text line finished, for the glow sweep-out.
                val passedLineEndMs = if (words.isNotEmpty()) {
                    var end = Long.MIN_VALUE
                    words.forEachIndexed { wi, word ->
                        val box = wordBoxes.getOrNull(wi)
                        if (box != null && box.line == lineIndex && word.endMs > end) end = word.endMs
                    }
                    if (end == Long.MIN_VALUE) lineEnd else end
                } else {
                    val frac = (lineIndex + 1) / lineCount.toFloat()
                    line.timeMs + ((lineEnd - line.timeMs) * frac).toLong()
                }
                val sweep = ((position - passedLineEndMs).toFloat() / 450f).coerceIn(0f, 1f)

                when {
                    fullyLit || lineIndex < wipeLine -> {
                        drawGlowWindow(
                            glowRight = right,
                            glowLeft = left + (right - left) * sweep,
                            strength = 1f - sweep,
                        )
                        drawLiftedLit(right)
                    }

                    lineIndex == wipeLine && wipeX.isFinite() -> {
                        val edge = wipeX.coerceIn(left, right)
                        if (edge > left) {
                            drawGlowWindow(
                                glowRight = edge,
                                glowLeft = max(left, edge - 150f * density),
                                strength = 1f,
                            )
                            drawLiftedLit(edge)
                            val bandStart = max(left, edge - gradientWidth)
                            if (edge > bandStart) {
                                clipRect(left = bandStart, top = top, right = edge, bottom = bottom) {
                                    drawText(
                                        textLayoutResult = layout,
                                        topLeft = origin,
                                        brush = Brush.horizontalGradient(
                                            colors = listOf(accent.copy(alpha = 0.35f), accent),
                                            startX = bandStart,
                                            endX = edge,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun buildWordBoxes(
    layout: TextLayoutResult,
    text: String,
    words: List<com.mmusic.data.lyrics.LyricWord>,
): List<WordBox?> {
    if (text.isEmpty()) return emptyList()
    val boxes = ArrayList<WordBox?>(words.size)
    var from = 0
    for (word in words) {
        val index = text.indexOf(word.text, from)
        if (index < 0) {
            boxes.add(null)
            continue
        }
        from = index + word.text.length
        val start = index.coerceIn(0, text.length - 1)
        val end = (index + word.text.length - 1).coerceIn(0, text.length - 1)
        val startBox = layout.getBoundingBox(start)
        val endBox = layout.getBoundingBox(end)
        boxes.add(
            WordBox(
                startX = startBox.left,
                endX = endBox.right,
                line = layout.getLineForOffset(end),
            )
        )
    }
    return boxes
}
