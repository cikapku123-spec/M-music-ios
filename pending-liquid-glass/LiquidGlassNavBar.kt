package com.mmusic.ui.components

import android.content.Context
import android.graphics.Canvas
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Space
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.example.liquidglass.LiquidGlassFab
import com.example.liquidglass.LiquidGlassTabBar
import com.mmusic.R

/**
 * Content recorded by Compose into a [GraphicsLayer] so the Liquid Glass views
 * can refract it. [onBackdropDrawn] is called right after each recording and
 * invalidates the glass, which keeps the glass in sync without the library's
 * continuous per-frame redraw.
 */
class GlassBackdrop(val layer: GraphicsLayer)

/**
 * Floating bottom navigation built on the real Liquid Glass library
 * (QWEA0/Liquid-Glass-Android): a glass tab bar whose selection indicator is a
 * refracting glass droplet that slides between tabs with overshoot and liquid
 * stretch (and can be dragged), plus a glass search button.
 *
 * The glass views are hosted through [AndroidView]. Their backdrop is a
 * [LayerBackdropView] that replays the Compose content already recorded into
 * [backdrop]'s layer, so the lens pipeline can sample the app behind the bar
 * without re-entering Compose's own draw recording.
 */
@Composable
fun LiquidNavBar(
    selectedTab: Int,
    onSelect: (Int) -> Unit,
    backdrop: GlassBackdrop,
    dynamic: Boolean,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val routes = remember { listOf(0, 1, 4, 3) }
    val selectedIndex = routes.indexOf(selectedTab).coerceAtLeast(0)
    val latestSelected by rememberUpdatedState(selectedTab)
    val select: (Int) -> Unit = { route ->
        if (route != latestSelected) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onSelect(route)
        }
    }

    val iconTint = MaterialTheme.colorScheme.onSurface.toArgb()
    val normalTint = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()

    AndroidView(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp),
        factory = { ctx ->
            GlassNavHost(ctx).apply {
                tabBar.setTabs(
                    listOf(
                        LiquidGlassTabBar.TabItem(
                            "Beranda",
                            ContextCompat.getDrawable(ctx, R.drawable.ic_home_on),
                        ),
                        LiquidGlassTabBar.TabItem(
                            "Playlist",
                            ContextCompat.getDrawable(ctx, R.drawable.ic_playlist_on),
                        ),
                        LiquidGlassTabBar.TabItem(
                            "Library",
                            ContextCompat.getDrawable(ctx, R.drawable.ic_library_on),
                        ),
                        LiquidGlassTabBar.TabItem(
                            "Akun",
                            ContextCompat.getDrawable(ctx, R.drawable.ic_account_on),
                        ),
                    ),
                )
                tabBar.enableAdaptiveTint = true
                searchFab.enableAdaptiveTint = true
                searchFab.setIconResource(R.drawable.ic_search_custom)
                searchFab.contentDescription = "Cari"
                backdropView.layer = backdrop.layer
                tabBar.backdropSource = backdropView
                searchFab.backdropSource = backdropView
            }
        },
        update = { host ->
            host.backdropView.layer = backdrop.layer
            host.tabBar.enableDynamicBackground = dynamic
            host.searchFab.enableDynamicBackground = dynamic
            host.tabBar.selectedTintColor = iconTint
            host.tabBar.onTabSelected = { index -> select(routes[index]) }
            if (host.tabBar.selectedIndex != selectedIndex) {
                host.tabBar.selectedIndex = selectedIndex
            }
            host.searchFab.setIconTint(if (selectedTab == 2) iconTint else normalTint)
            host.searchFab.setOnClickListener { select(2) }
            host.animateSearch(selectedTab == 2)
        },
        onRelease = { host ->
            host.tabBar.backdropSource = null
            host.searchFab.backdropSource = null
        },
    )
}

/** View host for the glass tab bar and search button. */
private class GlassNavHost(context: Context) : FrameLayout(context) {
    private val density = resources.displayMetrics.density
    val backdropView = LayerBackdropView(context)
    val tabBar = LiquidGlassTabBar(context)
    val searchFab = LiquidGlassFab(context)

    init {
        addView(backdropView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(
            tabBar,
            LinearLayout.LayoutParams(0, dp(64), 1f),
        )
        row.addView(
            Space(context),
            LinearLayout.LayoutParams(dp(12), 1),
        )
        row.addView(
            searchFab,
            LinearLayout.LayoutParams(dp(56), dp(56)),
        )
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private var searchSelected = false

    fun animateSearch(selected: Boolean) {
        if (selected == searchSelected) return
        searchSelected = selected
        val target = if (selected) 1.1f else 1f
        searchFab.animate()
            .scaleX(target)
            .scaleY(target)
            .setDuration(220)
            .start()
    }

    private fun dp(value: Int): Int = (value * density).toInt()
}

/**
 * Draws a Compose [GraphicsLayer] with the origin anchored to the screen, so it
 * lines up with whatever the glass is sampling. Used as the glass backdrop.
 */
private class LayerBackdropView(context: Context) : android.view.View(context) {
    var layer: GraphicsLayer? = null
        set(value) {
            field = value
            invalidate()
        }

    private val location = IntArray(2)
    private val drawScope = CanvasDrawScope()

    override fun onDraw(canvas: Canvas) {
        val graphicsLayer = layer ?: return
        getLocationOnScreen(location)
        drawScope.draw(
            density = Density(resources.displayMetrics.density),
            layoutDirection =
                if (layoutDirection == LAYOUT_DIRECTION_RTL) LayoutDirection.Rtl
                else LayoutDirection.Ltr,
            canvas = ComposeCanvas(canvas),
            size = Size(width.toFloat(), height.toFloat()),
        ) {
            translate(-location[0].toFloat(), -location[1].toFloat()) {
                drawLayer(graphicsLayer)
            }
        }
    }
}
