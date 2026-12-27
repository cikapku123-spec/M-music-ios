package com.mmusic.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mmusic.R
import com.mmusic.glass.Backdrop
import com.mmusic.glass.backdrops.LayerBackdrop
import com.mmusic.glass.backdrops.rememberLayerBackdrop
import com.mmusic.glass.catalog.components.LiquidBottomTab
import com.mmusic.glass.catalog.components.LiquidBottomTabs
import com.mmusic.glass.drawBackdrop
import com.mmusic.glass.effects.blur
import com.mmusic.glass.effects.colorControls
import com.mmusic.glass.effects.lens
import com.mmusic.glass.effects.vibrancy
import com.mmusic.glass.highlight.Highlight
import com.mmusic.glass.shadow.InnerShadow

/**
 * Creates the [LayerBackdrop] that the app content is recorded into.
 *
 * Apply [com.mmusic.glass.backdrops.layerBackdrop] with the returned value to the
 * content in AppRoot; glass surfaces then sample whatever is scrolling underneath
 * them (Compose-native, no View capture).
 */
@Composable
fun rememberGlassBackdrop(): LayerBackdrop = rememberLayerBackdrop()

/**
 * Floating bottom navigation built on the ported liquid-glass implementation
 * (`LiquidBottomTabs`, the same component the reference app uses).
 *
 * The capsule is a glass lens with chromatic dispersion; the selected tab is a
 * separate glass indicator that glides between tabs and squishes while pressed,
 * and dragging across the bar switches tabs.
 *
 * [backdrop] is the graphics layer of the content behind the bar (recorded in
 * AppRoot). When it is null the bar falls back to a translucent frosted fill.
 */
@Composable
fun LiquidNavBar(
    selectedTab: Int,
    onSelect: (Int) -> Unit,
    backdrop: Backdrop?,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val select: (Int) -> Unit = { tab ->
        if (tab != selectedTab) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onSelect(tab)
        }
    }

    // Tab display order; `route` is the app's tab id. "Cari" is not a tab: it
    // is a separate glass button to the right of the capsule.
    val tabs = remember {
        listOf(
            TabSpec(0, "Beranda", R.drawable.ic_home_on, R.drawable.ic_home_off),
            TabSpec(4, "Pustaka", R.drawable.ic_library_on, R.drawable.ic_library_off),
            TabSpec(3, "Kamu", R.drawable.ic_account_on, R.drawable.ic_account_off),
        )
    }
    // Keep the indicator on the last real tab while the search screen is open.
    val activeIndex = tabs.indexOfFirst { it.route == selectedTab }
    var lastTabIndex by remember { mutableIntStateOf(0) }
    LaunchedEffect(activeIndex) {
        if (activeIndex >= 0) lastTabIndex = activeIndex
    }
    val selectedIndex = if (activeIndex >= 0) activeIndex else lastTabIndex

    val glassBackdrop = backdrop
    if (glassBackdrop != null) {
        val isLightTheme = !isSystemInDarkTheme()
        val contentColor = if (isLightTheme) Color.Black else Color.White
        Row(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LiquidBottomTabs(
                selectedTabIndex = { selectedIndex },
                onTabSelected = { index -> select(tabs[index.coerceIn(0, tabs.lastIndex)].route) },
                backdrop = glassBackdrop,
                tabsCount = tabs.size,
                modifier = Modifier.weight(1f),
            ) {
                tabs.forEachIndexed { index, tab ->
                    val selected = index == selectedIndex
                    LiquidBottomTab(onClick = { select(tab.route) }) {
                        Icon(
                            painter = painterResource(
                                if (selected) tab.iconOn else tab.iconOff,
                            ),
                            contentDescription = tab.label,
                            tint = contentColor,
                            modifier = Modifier.size(if (selected) 23.dp else 22.dp),
                        )
                        Text(
                            text = tab.label,
                            color = contentColor,
                            fontSize = 10.sp,
                            lineHeight = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            SearchGlassButton(
                onClick = { select(2) },
                backdrop = glassBackdrop,
            )
        }
    } else {
        FrostedNavBar(selectedTab = selectedTab, onSelect = select, modifier = modifier)
    }
}

/**
 * Circular liquid-glass search button that sits beside the bottom capsule.
 * Same material recipe as the nav bar: SDF lens with chromatic dispersion over
 * a lightly blurred, saturated backdrop, plus a scrim so the icon stays legible.
 */
@Composable
private fun SearchGlassButton(
    onClick: () -> Unit,
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val contentColor = if (dark) Color.White else Color.Black
    Box(
        modifier = modifier
            .size(56.dp)
            .clip(CircleShape)
            .clickable { onClick() }
            .drawBackdrop(
                backdrop = backdrop,
                shape = { CircleShape },
                effects = {
                    colorControls(saturation = 1.5f)
                    blur(8.dp.toPx())
                    lens(10.dp.toPx(), 14.dp.toPx(), chromaticAberration = true)
                },
                highlight = {
                    Highlight.Default.copy(alpha = if (dark) 0.65f else 1f)
                },
                shadow = null,
                innerShadow = {
                    InnerShadow.Default.copy(alpha = if (dark) 0.45f else 0.2f)
                },
                onDrawSurface = {
                    drawRect(
                        if (dark) Color(0xFF141414).copy(alpha = 0.7f)
                        else Color.White.copy(alpha = 0.8f),
                    )
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_search_custom),
            contentDescription = "Cari",
            tint = contentColor,
            modifier = Modifier.size(23.dp),
        )
    }
}

/** Fallback bar used when no backdrop layer is available. */
@Composable
private fun FrostedNavBar(
    selectedTab: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabs = remember {
        listOf(
            TabSpec(0, "Beranda", R.drawable.ic_home_on, R.drawable.ic_home_off),
            TabSpec(4, "Pustaka", R.drawable.ic_library_on, R.drawable.ic_library_off),
            TabSpec(3, "Kamu", R.drawable.ic_account_on, R.drawable.ic_account_off),
        )
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(CircleShape)
                .background(Color(0xFF121212).copy(alpha = 0.85f))
                .padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { tab ->
                val selected = tab.route == selectedTab
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onSelect(tab.route) }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        painter = painterResource(if (selected) tab.iconOn else tab.iconOff),
                        contentDescription = tab.label,
                        tint = if (selected) Color.White else Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = tab.label,
                        color = if (selected) Color.White else Color.White.copy(alpha = 0.75f),
                        fontSize = 9.sp,
                        lineHeight = 10.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(Color(0xFF121212).copy(alpha = 0.85f))
                .clickable { onSelect(2) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_search_custom),
                contentDescription = "Cari",
                tint = Color.White,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/**
 * Generic frosted pill used outside the nav bar (mini player, player controls,
 * lyrics): translucent tint plus a bright rim.
 */
@Composable
fun LiquidGlassContainer(
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val glass = if (backdrop != null) {
        // Transparent glass: blur only, plus a light scrim for readability.
        Modifier.drawBackdrop(
            backdrop = backdrop,
            shape = { CircleShape },
            effects = {
                vibrancy()
                blur(14.dp.toPx())
            },
            highlight = {
                Highlight.Default.copy(alpha = if (dark) 0.5f else 0.9f)
            },
            shadow = null,
            innerShadow = {
                InnerShadow.Default.copy(alpha = if (dark) 0.3f else 0.15f)
            },
            onDrawSurface = {
                drawRect(
                    if (dark) Color(0xFF141414).copy(alpha = 0.22f)
                    else Color.White.copy(alpha = 0.4f),
                )
            },
        )
    } else {
        Modifier
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.22f),
                        Color.White.copy(alpha = 0.08f),
                    ),
                ),
            )
            .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
    }
    Box(modifier.then(glass)) {
        content()
    }
}

/**
 * Applies the same transparent glass material to any element (e.g. the compact
 * mini player pill), falling back to a light frosted fill without a backdrop.
 */
@Composable
fun Modifier.liquidGlass(
    backdrop: Backdrop?,
    shape: Shape = CircleShape,
    blur: Dp = 14.dp,
    lensHeight: Dp = 0.dp,
    lensAmount: Dp = 0.dp,
): Modifier {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (backdrop != null) {
        this.drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                vibrancy()
                blur(blur.toPx())
                if (lensHeight > 0.dp) lens(lensHeight.toPx(), lensAmount.toPx())
            },
            highlight = {
                Highlight.Default.copy(alpha = if (dark) 0.5f else 0.9f)
            },
            shadow = null,
            innerShadow = {
                InnerShadow.Default.copy(alpha = if (dark) 0.3f else 0.15f)
            },
            onDrawSurface = {
                drawRect(
                    if (dark) Color(0xFF141414).copy(alpha = 0.26f)
                    else Color.White.copy(alpha = 0.45f),
                )
            },
        )
    } else {
        this
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.16f),
                        Color.White.copy(alpha = 0.07f),
                    ),
                ),
            )
            .border(1.dp, Color.White.copy(alpha = 0.18f), shape)
    }
}

/**
 * Opaque surface for the mini player: solid black in the dark theme, solid
 * white in the light theme. No blur or translucency, so the content behind it
 * never shows through.
 */
@Composable
fun Modifier.solidGlassSurface(shape: Shape = CircleShape): Modifier {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return this
        .clip(shape)
        .background(if (dark) Color.Black else Color.White)
}

/** Single circular glass button (collapsed nav, quick actions). */
@Composable
fun LiquidGlassCircleButton(
    iconRes: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 54.dp,
    backdrop: Backdrop? = null,
) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    Box(
        modifier = modifier
            .size(size)
            .liquidGlass(backdrop = backdrop, shape = CircleShape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = if (dark) Color.White.copy(alpha = 0.9f) else MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * The glass material itself: blurred content behind, a translucent tint, a
 * top sheen and a bright 1dp rim. Everything is clipped to [shape].
 */
@Composable
fun LiquidGlassSurface(
    backdrop: Backdrop?,
    shape: Shape,
    modifier: Modifier = Modifier,
    blur: Dp = 10.dp,
    refractionHeight: Dp = 24.dp,
    refractionAmount: Dp = 24.dp,
    // Drawn above the glass material and below the content (e.g. an
    // interactive touch highlight).
    overlay: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val glass = if (backdrop != null) {
        Modifier.drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                // Reference nav-bar recipe: SDF lens (depth + chromatic
                // dispersion) over a saturated, lightly blurred backdrop.
                colorControls(saturation = 1.5f)
                blur(blur.toPx())
                lens(refractionHeight.toPx(), refractionAmount.toPx(), true, true)
            },
            highlight = {
                Highlight.Default.copy(alpha = if (dark) 0.65f else 1f)
            },
            shadow = null,
            innerShadow = {
                InnerShadow.Default.copy(alpha = if (dark) 0.45f else 0.2f)
            },
            // No flat fill: only a faint vertical sheen so the rim reads and
            // the labels stay legible over busy artwork.
            onDrawSurface = {
                drawRect(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = if (dark) 0.10f else 0.18f),
                            Color.Transparent,
                            Color.Black.copy(alpha = if (dark) 0.08f else 0.04f),
                        ),
                    ),
                )
            },
        )
    } else {
        Modifier
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.surface.copy(alpha = if (dark) 0.45f else 0.6f),
                        MaterialTheme.colorScheme.surface.copy(alpha = if (dark) 0.26f else 0.36f),
                    ),
                ),
            )
            .border(1.dp, Color.White.copy(alpha = if (dark) 0.45f else 0.85f), shape)
    }
    Box(modifier.then(glass).then(overlay)) {
        content()
    }
}

private data class TabSpec(
    val route: Int,
    val label: String,
    val iconOn: Int,
    val iconOff: Int,
)
