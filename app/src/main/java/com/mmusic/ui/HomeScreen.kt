package com.mmusic.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.MailOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mmusic.R
import com.mmusic.data.OnlineSong
import com.mmusic.data.PlaylistSummary
import com.mmusic.data.songShareUrl
import com.mmusic.data.metaLine
import com.mmusic.data.albumArtUri
import com.mmusic.ui.components.EmptyState
import com.mmusic.ui.components.HdAsyncImage
import com.mmusic.ui.components.SongContextMenuSheet
import com.mmusic.ui.poster.PlaylistPosterDialog
import com.mmusic.ui.poster.PosterPickerDialog
import com.mmusic.ui.components.LoadingState

data class HomeCategory(val name: String, val query: String)

/** Mood shelves for the selected Wilayah; the last one is the ~10% international slot. */
fun homeCategoriesForRegion(region: String): List<HomeCategory> {
    if (region == "Indonesia") return HOME_CATEGORIES
    val keyword = REGION_KEYWORDS[region] ?: "pop"
    return listOf(
        HomeCategory("Sedih & Galau", "sad songs $keyword popular"),
        HomeCategory("Ceria", "happy songs $keyword popular"),
        HomeCategory("Semangat", "motivational songs $keyword popular"),
        HomeCategory("Romantis", "romantic love songs $keyword popular"),
        HomeCategory("Santai & Akustik", "acoustic songs $keyword popular"),
        HomeCategory("Nostalgia", "oldies songs $keyword popular"),
        HomeCategory("Dance Hits", "dance hits $keyword popular"),
        HomeCategory("Pop ${region}", "pop songs $keyword popular"),
        HomeCategory("Rock ${region}", "rock songs $keyword popular"),
        HomeCategory("Hits Internasional", "international hits songs popular"),
    )
}

val REGION_KEYWORDS: Map<String, String> = mapOf(
    "Malaysia" to "melayu malaysia",
    "Singapura" to "singapore",
    "Thailand" to "thai",
    "Vietnam" to "vietnamese",
    "Filipina" to "filipino",
    "Jepang" to "japanese",
    "Korea Selatan" to "korean pop",
    "Tiongkok" to "chinese",
    "India" to "indian",
    "Amerika Serikat" to "american pop hits",
    "Inggris" to "british pop hits",
    "Australia" to "australian",
    "Brasil" to "musica brasileira",
    "Arab Saudi" to "arabic",
    "Turki" to "turkish",
)

/** The 10 mood/genre shelves on Home, each filled by its own search. */
val HOME_CATEGORIES = listOf(
    HomeCategory("Sedih & Galau", "lagu sedih indonesia terpopuler"),
    HomeCategory("Ceria", "lagu ceria indonesia terpopuler"),
    HomeCategory("Semangat", "lagu semangat indonesia terpopuler"),
    HomeCategory("Romantis", "lagu romantis indonesia terpopuler"),
    HomeCategory("Santai & Akustik", "lagu akustik indonesia terpopuler"),
    HomeCategory("Nostalgia 90-an", "lagu nostalgia indonesia 90an terpopuler"),
    HomeCategory("Dangdut Koplo", "dangdut koplo terpopuler"),
    HomeCategory("Pop Indonesia", "lagu pop indonesia terpopuler"),
    HomeCategory("Barat Hits", "lagu barat terpopuler"),
    HomeCategory("Rock Indonesia", "lagu rock indonesia terpopuler"),
)

private data class HomeBox(
    val title: String,
    val artworkUrl: String?,
    val localIndex: Int = -1,
    val onlineSong: OnlineSong? = null,
)

@Composable
fun HomeScreen(
    viewModel: AppViewModel,
    permissionDenied: Boolean,
    onRequestPermission: () -> Unit,
    bottomContentPadding: Dp = 0.dp,
    /** The "Playlist" segment is showing the embedded Playlist screen. */
    playlistOpen: Boolean = false,
    onOpenPlaylist: () -> Unit = {},
    onClosePlaylist: () -> Unit = {},
    onOpenInbox: () -> Unit = {},
    onOpenSearch: () -> Unit = {},
) {
    // System back leaves the embedded Playlist page before leaving the tab,
    // but an opened playlist detail closes first (AppRoot handles that one).
    BackHandler(enabled = playlistOpen && viewModel.openedPlaylist == null) { onClosePlaylist() }

    LaunchedEffect(Unit) {
        viewModel.loadHomeCategories()
        // Same shelves the Playlist tab shows (other people's YouTube playlists).
        viewModel.loadPlaylistShelves()
    }

    val categories = remember(viewModel.homeCategories, viewModel.settings.region) {
        homeCategoriesForRegion(viewModel.settings.region).mapNotNull { category ->
            val songs = viewModel.homeCategories[category.name]
            if (songs.isNullOrEmpty()) null else {
                // Shuffled shelves: not sequential — the order changes on load.
                category.name to songs.shuffled(kotlin.random.Random(System.nanoTime()))
            }
        }
    }
    var menuSong by remember { mutableStateOf<OnlineSong?>(null) }
    var posterPick by remember { mutableStateOf(false) }
    var posterSongs by remember { mutableStateOf<List<OnlineSong>?>(null) }


    val boxes = remember(categories) {
        // ~90% regional songs + ~10% international, all shuffled.
        val international = categories.lastOrNull()?.second.orEmpty()
        val regional = categories.dropLast(1).flatMap { it.second }
        val picked = (
            regional.distinctBy { it.videoId }
                .shuffled(kotlin.random.Random(System.nanoTime()))
                .take(5) +
                international.distinctBy { it.videoId }
                    .shuffled(kotlin.random.Random(System.nanoTime()))
                    .take(1)
            ).shuffled(kotlin.random.Random(System.nanoTime()))
        picked.map { song ->
            HomeBox(title = song.title, artworkUrl = song.thumbnailUrl, onlineSong = song)
        }
    }

    // Pool for the redesigned Home sections: everything already loaded for
    // this region, plus any online search results, de-duplicated.
    val homeSongPool = remember(categories, viewModel.onlineSongs) {
        (categories.flatMap { it.second } + viewModel.onlineSongs).distinctBy { it.videoId }
    }
    val andalanSongs = remember(homeSongPool) { homeSongPool.take(27) }
    val mixSongs = remember(homeSongPool) { windowedSongs(homeSongPool, start = 27, count = 6) }
    val trendingSongs = remember(homeSongPool) { windowedSongs(homeSongPool, start = 33, count = 6) }
    val coverSongs = remember(homeSongPool) { windowedSongs(homeSongPool, start = 39, count = 6) }

    // "Playlist trending": other people's playlists from YouTube, taken from the
    // same shelves the Playlist tab loads. Mood covers fill in missing artwork.
    val communityCards = remember(viewModel.playlistCategories, homeSongPool, onOpenPlaylist) {
        val fallbackCovers = homeSongPool.map { it.thumbnailUrl }
        viewModel.playlistCategories.values
            .flatten()
            .filter { it.title.isNotBlank() }
            .distinctBy { it.id }
            .take(2)
            .map { playlist ->
                CommunityPlaylistCard(
                    title = playlist.title,
                    creator = playlist.author,
                    covers = collageCovers(listOf(playlist.thumbnailUrl), fallbackCovers),
                    onClick = {
                        // Opens on the Playlist page so its header (search +
                        // Beranda/Playlist switch) stays above the detail.
                        onOpenPlaylist()
                        viewModel.openPlaylist(playlist)
                    },
                )
            }
    }

    // Playlists the user imported from their YouTube account, shown in their
    // own row above the community section with the real title and cover.
    val youtubePlaylists = remember(viewModel.importedPlaylists) {
        viewModel.importedPlaylists.filter { it.source.contains("youtube", ignoreCase = true) }
    }

    Box(Modifier.fillMaxSize()) {
    if (playlistOpen) {
        // Header (logo, inbox, search, Beranda/Playlist switch) is rendered
        // inside PlaylistScreen's scrollable content, so it scrolls away with
        // the lists. A playlist detail has its own scrollable top row.
        PlaylistScreen(
            viewModel = viewModel,
            bottomContentPadding = bottomContentPadding,
            showSearchBar = false,
            header = {
                if (viewModel.authUser != null) {
                    HomeTopBar(viewModel = viewModel, onOpenInbox = onOpenInbox)
                }
                HomeSearchBar(
                    onClick = onOpenSearch,
                    placeholder = "Cari playlist",
                    query = viewModel.playlistQuery,
                    onQueryChange = viewModel::onPlaylistQueryChange,
                    onSearch = viewModel::searchPlaylists,
                )
                HomeSegmentedToggle(
                    playlistSelected = true,
                    onSelectHome = onClosePlaylist,
                    onSelectPlaylist = {},
                )
            },
        )
    } else {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            bottom = bottomContentPadding,
        ),
    ) {
        // Top bar: logo, Inbox envelope and profile avatar. Logout lives in
        // the Account tab only.
        if (viewModel.authUser != null) {
            item(key = "home-topbar") {
                HomeTopBar(viewModel = viewModel, onOpenInbox = onOpenInbox)
            }
        }

        // Search bar above the segmented switch (the switch sits below it).
        item(key = "home-search") {
            HomeSearchBar(onClick = onOpenSearch)
        }

        // Beranda / Playlist segmented switch, under the search bar.
        item(key = "home-segments") {
            HomeSegmentedToggle(
                playlistSelected = false,
                onSelectHome = {},
                onSelectPlaylist = onOpenPlaylist,
            )
        }

        // Listening streak banner (Auralys-style), only when there is one.
        if (viewModel.listeningStreakDays >= 2) {
            item(key = "home-streak") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Whatshot,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(26.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "${viewModel.listeningStreakDays} hari beruntun",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Kamu mendengarkan musik ${viewModel.listeningActiveDays.size} hari berbeda sejauh ini.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // "Andalanmu": 3-column cover grid, swipeable pages with dot indicator.
        if (andalanSongs.isNotEmpty()) {
            item(key = "andalanmu") {
                FeaturedCoversPager(
                    songs = andalanSongs,
                    onPlay = { index -> viewModel.playOnlineList(andalanSongs, index) },
                    onLongClick = { menuSong = it },
                )
            }
        }

        // "Mix lagu", "Lagu trending" and "Cover lagu": 6-song list rows.
        if (mixSongs.isNotEmpty()) {
            item(key = "mix-lagu") {
                SongRowsSection(
                    title = "Mix lagu",
                    songs = mixSongs,
                    onPlay = { index -> viewModel.playOnlineList(mixSongs, index) },
                    onMore = { menuSong = it },
                )
            }
        }
        if (trendingSongs.isNotEmpty()) {
            item(key = "lagu-trending") {
                SongRowsSection(
                    title = "Lagu trending",
                    songs = trendingSongs,
                    onPlay = { index -> viewModel.playOnlineList(trendingSongs, index) },
                    onMore = { menuSong = it },
                )
            }
        }
        if (coverSongs.isNotEmpty()) {
            item(key = "cover-lagu") {
                SongRowsSection(
                    title = "Cover lagu",
                    songs = coverSongs,
                    onPlay = { index -> viewModel.playOnlineList(coverSongs, index) },
                    onMore = { menuSong = it },
                )
            }
        }

        // "Playlist YouTube kamu": imported playlists from the YouTube account.
        if (youtubePlaylists.isNotEmpty()) {
            item(key = "playlist-youtube") {
                YouTubePlaylistsSection(
                    playlists = youtubePlaylists,
                    onOpen = { imported ->
                        onOpenPlaylist()
                        viewModel.openSongListAsPlaylist(
                            id = "imported:${imported.title}",
                            title = imported.title,
                            author = imported.source,
                            thumbnailUrl = imported.songs.firstOrNull()?.thumbnailUrl,
                            songs = imported.songs,
                        )
                    },
                )
            }
        }

        // "Playlist trending": two large 2x2 collage cards.
        if (communityCards.isNotEmpty()) {
            item(key = "playlist-trending") {
                CommunityPlaylistsSection(cards = communityCards)
            }
        }

        // Apple-Music-style "Listen Again" row: 5 previously played songs.
        val recentShelf = viewModel.recentlyPlayed
            .take(5)
            .ifEmpty { boxes.mapNotNull { it.onlineSong }.take(5) }
        if (recentShelf.isNotEmpty()) {
            item {
                Column {
                    Text(
                        text = "Putar Lagu Kembali",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 10.dp),
                    )
                    LazyRow(
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(
                            recentShelf,
                            key = { _, song -> song.videoId },
                        ) { index, song ->
                            TopPickCard(
                                song = song,
                                label = "Putar Lagi",
                                onClick = { viewModel.playOnlineList(recentShelf, index) },
                                onLongClick = { menuSong = song },
                            )
                        }
                    }
                }
            }
        }

        if (permissionDenied) {
            item {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "Izin akses audio diperlukan untuk lagu di perangkat.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = onRequestPermission) {
                        Text("Izinkan akses")
                    }
                }
            }
        }

        if (viewModel.homeCategoriesLoading && categories.isEmpty()) {
            item { LoadingState() }
        }

        items(categories, key = { it.first }) { (name, songs) ->
            Column {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(start = 16.dp, top = 18.dp, bottom = 10.dp),
                )
                LazyRow(
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(songs, key = { _, song -> song.videoId }) { index, song ->
                        CategorySongCard(
                            song = song,
                            onClick = { viewModel.playOnlineList(songs, index) },
                            onLongClick = { menuSong = song },
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
    }

    menuSong?.let { song ->
        SongContextMenuSheet(
            title = song.title,
            artist = song.artist,
            coverModel = song.thumbnailUrl,
            shareText = "${song.title} — ${song.artist}\n${songShareUrl(song.videoId, song.title)}",
            playlists = viewModel.importedPlaylists,
            menuMessage = viewModel.menuMessage,
            onDismiss = { menuSong = null },
            onDownload = { viewModel.downloadSong(song, false) },
            onSaveToDevice = { viewModel.downloadSong(song, true) },
            onPlayNext = { viewModel.playNextSong(song) },
            onAddToPlaylist = { viewModel.addSongToImportedPlaylist(it, song) },
            userPlaylists = viewModel.userPlaylists,
            onAddToUserPlaylist = { viewModel.addSongToUserPlaylist(it, song) },
            onPoster = { posterPick = true },
        )
    }

    // Poster from Beranda: tick songs first (checklist), then open the editor.
    val allHomeSongs = remember(categories) { categories.flatMap { it.second }.distinctBy { it.videoId } }
    if (posterPick) {
        PosterPickerDialog(
            songs = allHomeSongs,
            onDismiss = { posterPick = false },
            onConfirm = { picked ->
                posterPick = false
                posterSongs = picked
            },
        )
    }
    posterSongs?.let { picked ->
        PlaylistPosterDialog(songs = picked, onDismiss = { posterSongs = null })
    }
    }
}

@Composable
private fun TopPickCard(song: OnlineSong, label: String, onClick: () -> Unit, onLongClick: (() -> Unit)? = null) {
    Box(
        modifier = Modifier
            .width(150.dp)
            .height(200.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick ?: {}),
    ) {
        song.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { url ->
            HdAsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.45f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.9f),
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(10.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                color = Color.White.copy(alpha = 0.8f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = song.title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                ),
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            song.artist.takeIf { it.isNotBlank() }?.let { artist ->
                Text(
                    text = artist,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                    color = Color.White.copy(alpha = 0.75f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun HomeBoxCard(box: HomeBox, modifier: Modifier = Modifier, onClick: () -> Unit, onLongClick: (() -> Unit)? = null) {
    Row(
        modifier = modifier
            .height(56.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick ?: {}),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(56.dp)
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            if (box.artworkUrl != null) {
                HdAsyncImage(
                    model = box.artworkUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Text(
            text = box.title,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp),
        )
    }
}

@Composable
private fun CategorySongCard(song: OnlineSong, onClick: () -> Unit, onLongClick: (() -> Unit)? = null) {
    Column(
        modifier = Modifier
            .width(140.dp)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick ?: {}),
    ) {
        Box(
            Modifier
                .size(140.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            song.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { url ->
                HdAsyncImage(
                    model = url,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = song.title,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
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

private data class CommunityPlaylistCard(
    val title: String,
    val creator: String,
    val covers: List<String?>,
    val onClick: () -> Unit,
)

/** Full-screen playlist preview opened from a Home playlist card. */
private data class PlaylistPreview(
    val title: String,
    val creator: String,
    val songs: List<OnlineSong>,
    /** Set for [PlaylistSummary] cards whose songs are loaded by the ViewModel. */
    val summaryId: String? = null,
)

/** Repeats [start].. around [pool] so a section always has [count] rows. */
private fun windowedSongs(pool: List<OnlineSong>, start: Int, count: Int): List<OnlineSong> {
    if (pool.isEmpty()) return emptyList()
    return List(count) { offset -> pool[(start + offset) % pool.size] }
}

/** Four collage covers, padded from [fallback] when a playlist has fewer images. */
private fun collageCovers(urls: List<String?>, fallback: List<String?> = emptyList()): List<String?> {
    val valid = (urls + fallback)
        .mapNotNull { it?.takeIf { url -> url.isNotBlank() } }
        .distinct()
    if (valid.isEmpty()) return List(4) { null }
    return List(4) { valid[it % valid.size] }
}

@Composable
private fun HomeSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    showArrow: Boolean = false,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (showArrow) {
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun FeaturedCoversPager(
    songs: List<OnlineSong>,
    onPlay: (Int) -> Unit,
    onLongClick: (OnlineSong) -> Unit,
) {
    val pages = remember(songs) { songs.chunked(9).take(3) }
    val pagerState = rememberPagerState(pageCount = { pages.size })

    Column {
        HomeSectionHeader("Andalanmu")
        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(horizontal = 16.dp),
            pageSpacing = 12.dp,
        ) { page ->
            FeaturedCoversPage(
                songs = pages[page],
                startIndex = page * 9,
                onPlay = onPlay,
                onLongClick = onLongClick,
            )
        }
        if (pages.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                horizontalArrangement = Arrangement.Center,
            ) {
                repeat(pages.size) { index ->
                    val active = pagerState.currentPage == index
                    Box(
                        Modifier
                            .padding(horizontal = 3.dp)
                            .width(if (active) 18.dp else 6.dp)
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(
                                if (active) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                }
                            )
                    )
                }
            }
        }
    }
}

@Composable
private fun FeaturedCoversPage(
    songs: List<OnlineSong>,
    startIndex: Int,
    onPlay: (Int) -> Unit,
    onLongClick: (OnlineSong) -> Unit,
) {
    // Always render 3x3 cells so every page keeps the same height.
    val cells: List<OnlineSong?> = remember(songs) {
        songs + List(9 - songs.size) { null }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        cells.chunked(3).forEachIndexed { rowIndex, rowCells ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                rowCells.forEachIndexed { columnIndex, song ->
                    if (song == null) {
                        Spacer(Modifier.weight(1f))
                    } else {
                        val index = startIndex + rowIndex * 3 + columnIndex
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .combinedClickable(
                                    onClick = { onPlay(index) },
                                    onLongClick = { onLongClick(song) },
                                ),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                            ) {
                                song.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { url ->
                                    HdAsyncImage(
                                        model = url,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                            Spacer(Modifier.height(5.dp))
                            Text(
                                text = song.title,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SongRowsSection(
    title: String,
    songs: List<OnlineSong>,
    onPlay: (Int) -> Unit,
    onMore: (OnlineSong) -> Unit,
) {
    Column {
        HomeSectionHeader(title)
        songs.forEachIndexed { index, song ->
            SongListRow(
                song = song,
                onClick = { onPlay(index) },
                onMore = { onMore(song) },
            )
        }
    }
}

@Composable
private fun SongListRow(
    song: OnlineSong,
    onClick: () -> Unit,
    onMore: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            song.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { url ->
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
                text = song.title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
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
        IconButton(onClick = onMore) {
            Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = "Opsi ${song.title}",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun YouTubePlaylistsSection(
    playlists: List<ImportedPlaylist>,
    onOpen: (ImportedPlaylist) -> Unit,
) {
    Column {
        HomeSectionHeader("Playlist YouTube kamu", showArrow = true)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            itemsIndexed(playlists, key = { index, playlist -> "${playlist.title}_$index" }) { _, playlist ->
                YouTubePlaylistCard(playlist = playlist, onClick = { onOpen(playlist) })
            }
        }
    }
}

@Composable
private fun YouTubePlaylistCard(playlist: ImportedPlaylist, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(150.dp)
            .clickable(onClick = onClick),
    ) {
        Box(
            Modifier
                .size(150.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            // Cover is the first song's thumbnail.
            playlist.songs.firstOrNull()?.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { url ->
                HdAsyncImage(
                    model = url,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = playlist.title,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "YouTube · ${playlist.songs.size} lagu",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CommunityPlaylistsSection(cards: List<CommunityPlaylistCard>) {
    Column {
        HomeSectionHeader("Playlist trending", showArrow = true)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            cards.forEach { card ->
                CommunityPlaylistCardView(card = card, modifier = Modifier.weight(1f))
            }
            if (cards.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun CommunityPlaylistCardView(
    card: CommunityPlaylistCard,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(190.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = card.onClick),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.weight(1f)) {
                CollageCell(card.covers.getOrNull(0), Modifier.weight(1f))
                CollageCell(card.covers.getOrNull(1), Modifier.weight(1f))
            }
            Row(Modifier.weight(1f)) {
                CollageCell(card.covers.getOrNull(2), Modifier.weight(1f))
                CollageCell(card.covers.getOrNull(3), Modifier.weight(1f))
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.35f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.9f),
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(12.dp),
        ) {
            Text(
                text = card.title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = card.creator,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                color = Color.White.copy(alpha = 0.8f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CollageCell(url: String?, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        url?.takeIf { it.isNotBlank() }?.let {
            HdAsyncImage(
                model = it,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * Full-screen preview for a playlist card: collage header with cover, title,
 * creator and song count, followed by the song list. Tapping a song plays it.
 * Reuses the Playlist tab's header/row composables so it looks the same.
 */
@Composable
private fun PlaylistPreviewOverlay(
    preview: PlaylistPreview,
    viewModel: AppViewModel,
    onClose: () -> Unit,
) {
    var menuSong by remember { mutableStateOf<OnlineSong?>(null) }
    // For summary-backed cards the ViewModel loads the tracks; otherwise the
    // card already carries them.
    val summaryLoaded = preview.summaryId != null && viewModel.openedPlaylist?.id == preview.summaryId
    val songs = if (summaryLoaded) viewModel.openedPlaylistSongs else preview.songs
    val loading = summaryLoaded && viewModel.openedPlaylistLoading && songs.isEmpty()

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "Kembali")
            }
            Text(
                text = "Playlist",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        LazyColumn(Modifier.fillMaxSize()) {
            item(key = "preview-header") {
                PlaylistCollageHeader(
                    title = preview.title,
                    author = "${preview.creator} · ${songs.size} lagu",
                    songs = songs,
                    fallbackThumbnail = songs.firstOrNull()?.thumbnailUrl,
                    onPlay = {
                        if (songs.isNotEmpty()) viewModel.playOnlineListSequential(songs, 0)
                    },
                )
                Spacer(Modifier.height(10.dp))
            }
            if (loading) {
                item(key = "preview-loading") { LoadingState() }
            }
            itemsIndexed(songs, key = { _, song -> song.videoId }) { index, song ->
                Box(Modifier.padding(horizontal = 16.dp)) {
                    PlaylistSongRow(
                        song = song,
                        index = index + 1,
                        isCurrent = viewModel.nowPlaying?.id == "yt:${song.videoId}",
                        onClick = { viewModel.playOnlineListSequential(songs, index) },
                        onLongClick = { menuSong = song },
                    )
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    menuSong?.let { song ->
        SongContextMenuSheet(
            title = song.title,
            artist = song.artist,
            coverModel = song.thumbnailUrl,
            shareText = "${song.title} — ${song.artist}\n${songShareUrl(song.videoId, song.title)}",
            playlists = viewModel.importedPlaylists,
            menuMessage = viewModel.menuMessage,
            onDismiss = { menuSong = null },
            onDownload = { viewModel.downloadSong(song, false) },
            onSaveToDevice = { viewModel.downloadSong(song, true) },
            onPlayNext = { viewModel.playNextSong(song) },
            onAddToPlaylist = { viewModel.addSongToImportedPlaylist(it, song) },
            userPlaylists = viewModel.userPlaylists,
            onAddToUserPlaylist = { viewModel.addSongToUserPlaylist(it, song) },
        )
    }
}

/**
 * Home top bar: logo, Inbox envelope (with unread dot) and the profile avatar.
 * Shared by the Beranda and Playlist segments; sign-out is only in Akun.
 */
@Composable
private fun HomeTopBar(
    viewModel: AppViewModel,
    onOpenInbox: () -> Unit,
) {
    val user = viewModel.authUser ?: return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            painter = painterResource(R.drawable.ic_stat_mm),
            contentDescription = "M Music",
            colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onSurface),
            contentScale = ContentScale.Fit,
            modifier = Modifier.height(26.dp),
        )
        Spacer(Modifier.width(10.dp))
        Image(
            painter = painterResource(R.drawable.decor_2027_newyear),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.height(30.dp),
        )
        Spacer(Modifier.weight(1f))
        // Inbox entry, right before the profile avatar, with a dot when
        // there are unread messages.
        Box {
            IconButton(onClick = onOpenInbox) {
                Icon(
                    imageVector = Icons.Rounded.MailOutline,
                    contentDescription = "Inbox",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (viewModel.inboxUnreadCount > 0) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 9.dp, end = 12.dp)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.error),
                )
            }
        }
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            val photoUri = viewModel.profile.photoUri
            if (photoUri.isNotBlank()) {
                HdAsyncImage(
                    model = Uri.parse(photoUri),
                    contentDescription = "Foto profil ${user.name}",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = user.name.take(1).uppercase(),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Rounded search entry above the segmented switch. On Beranda it opens the
 * Search tab; on the Playlist segment it edits the playlist query inline
 * (that segment no longer has its own separate search field).
 */
@Composable
private fun HomeSearchBar(
    onClick: () -> Unit,
    placeholder: String = "Cari lagu, artis, album",
    query: String? = null,
    onQueryChange: (String) -> Unit = {},
    onSearch: () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
            .then(if (query == null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        if (query == null) {
            Text(
                text = placeholder,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    singleLine = true,
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                )
            }
        }
    }
}

/**
 * Capsule segmented switch under the Home top bar. It swaps the Home content
 * area between the Beranda sections and the embedded Playlist screen without
 * touching the bottom-bar selection (route 1 is Chat now, not Playlist).
 */
@Composable
private fun HomeSegmentedToggle(
    playlistSelected: Boolean,
    onSelectHome: () -> Unit,
    onSelectPlaylist: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
            .padding(4.dp),
    ) {
        SegmentPill(
            label = "Beranda",
            selected = !playlistSelected,
            onClick = onSelectHome,
            modifier = Modifier.weight(1f),
        )
        SegmentPill(
            label = "Playlist",
            selected = playlistSelected,
            onClick = onSelectPlaylist,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SegmentPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val background by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
        label = "segmentBackground",
    )
    val foreground by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onSurface
        else MaterialTheme.colorScheme.onSurfaceVariant,
        label = "segmentForeground",
    )
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(background)
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = foreground,
        )
    }
}

