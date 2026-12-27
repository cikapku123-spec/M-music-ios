package com.mmusic.ui

import android.Manifest
import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicVideo
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mmusic.R
import com.mmusic.glass.backdrops.layerBackdrop
import com.mmusic.ui.components.Artwork
import com.mmusic.ui.components.LiquidGlassCircleButton
import com.mmusic.ui.components.LiquidNavBar
import com.mmusic.ui.components.liquidGlass
import com.mmusic.ui.components.rememberGlassBackdrop
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val AUDIO_PERMISSION: String =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_AUDIO
    else Manifest.permission.READ_EXTERNAL_STORAGE

private fun hasAudioPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, AUDIO_PERMISSION) == PackageManager.PERMISSION_GRANTED

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot(viewModel: AppViewModel = viewModel()) {
    val context = LocalContext.current
    // Not saveable: after process death / reinstall (e.g. installing from the
    // download site) the app always starts on Beranda instead of restoring
    // whatever tab was open before.
    var selectedTab by remember { mutableIntStateOf(0) }
    // Inbox overlay (opened from the envelope icon on Beranda).
    var inboxOpen by remember { mutableStateOf(false) }
    // Playlist page opened from Home's segmented toggle (not a nav tab).
    var homePlaylistOpen by remember { mutableStateOf(false) }
    val navSelectedTab = selectedTab
    // Player sheet progress: 0 = mini player, 1 = full player. Driven by the
    // finger during swipe (Metrolist BottomSheet style), springs on release.
    val sheetProgress = remember { Animatable(0f) }
    val sheetScope = rememberCoroutineScope()
    fun expandSheet() {
        sheetScope.launch {
            sheetProgress.animateTo(
                1f,
                spring(dampingRatio = 0.85f, stiffness = 280f),
            )
        }
    }
    fun collapseSheet() {
        sheetScope.launch {
            sheetProgress.animateTo(
                0f,
                spring(dampingRatio = 0.9f, stiffness = 280f),
            )
        }
    }
    var permissionDenied by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (hasAudioPermission(context)) {
            permissionDenied = false
            viewModel.loadSongs()
        } else {
            permissionDenied = true
        }
    }

    LaunchedEffect(viewModel.authUser) {
        // Wait until signed in before asking for device permissions.
        if (viewModel.authUser == null) return@LaunchedEffect
        if (hasAudioPermission(context)) {
            viewModel.loadSongs()
        } else {
            val permissions = buildList {
                add(AUDIO_PERMISSION)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            permissionLauncher.launch(permissions.toTypedArray())
        }

        if (viewModel.stations.isEmpty()) {
            viewModel.loadStations()
        }
        viewModel.loadInbox()
    }

    LaunchedEffect(viewModel.isPlaying) {
        while (viewModel.isPlaying) {
            viewModel.refreshProgress()
            delay(500)
        }
    }

    // Lock-screen lyrics page: shown over the keyguard while music plays.
    val keyguardManager = remember {
        context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
    }
    var isLocked by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            isLocked = keyguardManager?.isKeyguardLocked == true
            delay(600)
        }
    }

    // Shared playlist link tapped outside the app: open it in this session.
    LaunchedEffect(com.mmusic.MainActivity.pendingPlaylistLink) {
        val link = com.mmusic.MainActivity.pendingPlaylistLink
        if (link != null) {
            viewModel.openPublicPlaylistLink(link.first, link.second)
            selectedTab = 0
            homePlaylistOpen = true
            com.mmusic.MainActivity.pendingPlaylistLink = null
        }
    }

    // Shared song link tapped outside the app: play it right away.
    LaunchedEffect(com.mmusic.MainActivity.pendingSongLink) {
        val link = com.mmusic.MainActivity.pendingSongLink
        if (link != null) {
            viewModel.openSongLink(link.first, link.second)
            expandSheet()
            com.mmusic.MainActivity.pendingSongLink = null
        }
    }

    BackHandler(enabled = sheetProgress.value > 0.02f) { collapseSheet() }
    BackHandler(enabled = viewModel.openedPlaylist != null) { viewModel.closePlaylist() }
    BackHandler(enabled = viewModel.activeGenre != null) { viewModel.closeGenre() }
    BackHandler(enabled = viewModel.activeArtist != null) { viewModel.closeArtist() }
    BackHandler(enabled = viewModel.videoSearchActive) { viewModel.clearVideoSearch() }

    // Space reserved inside scrollable content so the last item can clear the
    // floating mini player + capsule, while content still draws behind them.
    // The stack sits above the system navigation bar (edge-to-edge activity),
    // so that inset is added here instead of being baked into a magic number.
    val navigationBarInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomInset = navigationBarInset + if (viewModel.nowPlaying != null) 200.dp else 118.dp

    // Content is recorded into this layer (via Modifier.layerBackdrop) so the
    // liquid-glass surfaces can sample whatever scrolls underneath them.
    val glassBackdrop = rememberGlassBackdrop()

    // Collapse the nav into a small circle while the user scrolls down.
    var navCollapsed by remember { mutableStateOf(false) }
    var scrollAccumulator by remember { mutableFloatStateOf(0f) }
    val navScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (!viewModel.settings.navBarAutoHide) return Offset.Zero
                if (consumed.y == 0f) return Offset.Zero
                scrollAccumulator += consumed.y
                if (scrollAccumulator < -90f) {
                    navCollapsed = true
                    scrollAccumulator = 0f
                } else if (scrollAccumulator > 90f) {
                    navCollapsed = false
                    scrollAccumulator = 0f
                }
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(selectedTab) {
        navCollapsed = false
        scrollAccumulator = 0f
    }

    // Sign-in gate: the login screen replaces the whole app until signed in.
    if (viewModel.authUser == null) {
        LoginScreen(viewModel = viewModel)
        return
    }

    val appSettings = viewModel.settings
    val darkTheme = when (appSettings.themeMode) {
        "Terang" -> false
        "Gelap" -> true
        else -> androidx.compose.foundation.isSystemInDarkTheme()
    }
    val fontScale = when (appSettings.appAppearance) {
        "Kompak" -> 0.9f
        "Nyaman" -> 1.12f
        else -> 1f
    }
    // Keep the device's real density; only the font scale may change, so the
    // default ("Standar") appearance is exactly as before.
    val systemDensity = androidx.compose.ui.platform.LocalDensity.current
    com.mmusic.ui.theme.MMusicTheme(
        darkTheme = darkTheme,
        accent = appSettings.themeColor.takeIf { it != 0L }?.let { Color(it.toInt()) },
        fontFamily = com.mmusic.ui.theme.appFontFamily(appSettings.appFont),
    ) {
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalDensity provides
            androidx.compose.ui.unit.Density(density = systemDensity.density, fontScale = fontScale),
    ) {

    // SharedTransitionLayout: the mini-player cover morphs into the big
    // player's cover (Metrolist's artwork handoff) instead of a plain slide.
    androidx.compose.animation.SharedTransitionLayout {
        val sharedScope = this

    Box(Modifier.fillMaxSize()) {
        if (isLocked && viewModel.nowPlaying != null) {
            LockScreenLyrics(viewModel = viewModel)
        } else {
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .nestedScroll(navScrollConnection)
                    .layerBackdrop(glassBackdrop)
            ) {
                // Tab pages slide horizontally toward the tapped tab.
                AnimatedContent(
                    targetState = selectedTab,
                    transitionSpec = {
                        val dir = if (targetState > initialState) 1 else -1
                        (slideInHorizontally(tween(300)) { dir * it } + fadeIn(tween(220))) togetherWith
                            (slideOutHorizontally(tween(300)) { -dir * it } + fadeOut(tween(180)))
                    },
                    label = "tabSlide",
                ) { tab ->
                when (tab) {
                    0 -> HomeScreen(
                        viewModel = viewModel,
                        permissionDenied = permissionDenied,
                        onRequestPermission = {
                            permissionLauncher.launch(arrayOf(AUDIO_PERMISSION))
                        },
                        bottomContentPadding = bottomInset,
                        playlistOpen = homePlaylistOpen,
                        onOpenPlaylist = { homePlaylistOpen = true },
                        onClosePlaylist = { homePlaylistOpen = false },
                        onOpenInbox = { inboxOpen = true },
                        onOpenSearch = { selectedTab = 2 },
                    )

                    2 -> SearchScreen(
                        viewModel = viewModel,
                        autoFocusSearch = false,
                        bottomContentPadding = bottomInset,
                        onOpenPlaylist = {
                            selectedTab = 0
                            homePlaylistOpen = true
                        },
                        // No glassBackdrop here: SearchScreen lives inside the
                        // layer that captures glassBackdrop, so drawing that
                        // backdrop from within it is self-referential and
                        // overflows the RenderThread stack (native SIGSEGV).
                        // The search field falls back to its translucent surface.
                    )

                    4 -> LibraryScreen(
                        viewModel = viewModel,
                        bottomContentPadding = bottomInset,
                        onGoToImport = { selectedTab = 3 },
                    )

                    else -> AccountScreen(
                        viewModel = viewModel,
                        bottomContentPadding = bottomInset,
                        onOpenPlaylistTab = {
                            selectedTab = 0
                            homePlaylistOpen = true
                        },
                    )
                }
                }
            }

            // Floating bottom stack over the content (transparent around it,
            // so the list scrolls visibly underneath): mini player + capsule.
            AnimatedVisibility(
                visible = !navCollapsed,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = fadeIn(animationSpec = tween(220)) +
                    slideInVertically(animationSpec = tween(260)) { it },
                exit = fadeOut(animationSpec = tween(180)) +
                    slideOutVertically(animationSpec = tween(260)) { it },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .graphicsLayer {
                            alpha = 1f - (sheetProgress.value * 3f).coerceIn(0f, 1f)
                        },
                ) {
                    val info = viewModel.nowPlaying
                    AnimatedVisibility(visible = info != null) {
                        if (info != null) {
                            MiniPlayer(
                                info = info,
                                isPlaying = viewModel.isPlaying,
                                progress = viewModel.progressFraction(),
                                onExpand = { expandSheet() },
                                onTogglePlay = viewModel::togglePlayPause,
                                onNext = viewModel::next,
                                onClose = viewModel::closeCurrentSong,
                                onSwipeProgress = { fraction ->
                                    if (fraction < 0f) {
                                        sheetScope.launch {
                                            sheetProgress.snapTo(-fraction)
                                        }
                                    }
                                },
                                onSwipeCancelled = {
                                    sheetScope.launch {
                                        sheetProgress.animateTo(
                                            0f,
                                            spring(dampingRatio = 0.9f, stiffness = 300f),
                                        )
                                    }
                                },
                                showProgress = viewModel.settings.miniPlayerProgress,
                                showNextButton = viewModel.settings.miniPlayerNextButton,
                                showArtist = viewModel.settings.miniPlayerArtist,
                                isLoading = viewModel.isResolvingStream || viewModel.isBuffering,
                                backdrop = glassBackdrop,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp, bottom = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        LiquidNavBar(
                            selectedTab = navSelectedTab,
                            onSelect = { route ->
                                inboxOpen = false
                                homePlaylistOpen = false
                                selectedTab = route
                            },
                            backdrop = glassBackdrop,
                        )
                    }
                }
            }

            // Collapsed: a grey hollow ring on the left, with the mini player
            // shrinking into a compact pill beside it (cover + title + play).
            AnimatedVisibility(
                visible = navCollapsed,
                modifier = Modifier.align(Alignment.BottomStart),
                enter = fadeIn(animationSpec = tween(200)) +
                    scaleIn(animationSpec = tween(240), initialScale = 0.5f),
                exit = fadeOut(animationSpec = tween(150)) +
                    scaleOut(animationSpec = tween(150), targetScale = 0.5f),
            ) {
                Row(
                    modifier = Modifier
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    LiquidGlassCircleButton(
                        iconRes = activeNavIcon(navSelectedTab),
                        contentDescription = "Buka navigasi",
                        onClick = { navCollapsed = false },
                        backdrop = glassBackdrop,
                    )

                    val info = viewModel.nowPlaying
                    if (info != null) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(54.dp)
                                .miniPlayerSwipe(
                                    onSwipeUp = { expandSheet() },
                                    onSwipeDown = viewModel::closeCurrentSong,
                                )
                                .liquidGlass(
                                    backdrop = glassBackdrop,
                                    shape = CircleShape,
                                    lensHeight = 8.dp,
                                    lensAmount = 18.dp,
                                )
                                .padding(horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .clickable { expandSheet() },
                            ) {
                                Artwork(
                                    uri = info.artworkUri,
                                    size = 42.dp,
                                    cornerRadius = 21.dp,
                                )
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 10.dp)
                                    .clickable { expandSheet() },
                            ) {
                                Text(
                                    text = info.title,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = info.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(onClick = viewModel::togglePlayPause) {
                                Icon(
                                    painter = painterResource(
                                        if (viewModel.isPlaying) R.drawable.ic_pause_custom
                                        else R.drawable.ic_play_custom,
                                    ),
                                    contentDescription = if (viewModel.isPlaying) "Jeda" else "Putar",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Big player as a bottom sheet (Metrolist style): progress 0->1 grows
        // the sheet from the mini-player position following the finger during
        // swipe, springs to full on release; top corners round off mid-drag.
        // Clamp: the settle spring overshoots slightly past 1f, which would
        // otherwise make the sheet's corner radius negative and crash.
        val sheetP = sheetProgress.value.coerceIn(0f, 1f)
        if (sheetP > 0.001f && viewModel.nowPlaying != null) {
            val screenHeightPx = with(androidx.compose.ui.platform.LocalDensity.current) {
                androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp.toPx()
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationY = (1f - sheetP) * screenHeightPx * 0.82f
                    }
                    .clip(
                        RoundedCornerShape(
                            topStart = ((1f - sheetP) * 28f).dp,
                            topEnd = ((1f - sheetP) * 28f).dp,
                        )
                    ),
            ) {
                NowPlayingScreen(
                    viewModel = viewModel,
                    onClose = { collapseSheet() },
                    skipEntrance = true,
                )
            }
        }

        // Inbox covers the whole app (tabs, nav, mini player) while open.
        if (inboxOpen) {
            InboxScreen(
                viewModel = viewModel,
                onClose = { inboxOpen = false },
            )
        }
        }
    }
    }
    }
    }
}

/** Icon shown in the collapsed nav circle for the current tab. */
private fun activeNavIcon(tab: Int): Int = when (tab) {
    0 -> R.drawable.ic_home_on
    4 -> R.drawable.ic_library_on
    3 -> R.drawable.ic_account_on
    else -> R.drawable.ic_search_custom
}
