package com.mmusic.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mmusic.data.OnlineSong
import com.mmusic.data.songShareUrl
import com.mmusic.data.PlaylistSummary
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import com.mmusic.ui.components.EmptyState
import com.mmusic.ui.components.HdAsyncImage
import com.mmusic.ui.components.LoadingState
import com.mmusic.ui.components.SongContextMenuSheet
import com.mmusic.ui.components.ShareOptionsSheet
import com.mmusic.ui.poster.PlaylistPosterDialog

@Composable
fun PlaylistScreen(
    viewModel: AppViewModel,
    bottomContentPadding: Dp = 0.dp,
    /** Hidden when embedded in Home, where the top bar already searches. */
    showSearchBar: Boolean = true,
    /** Scrollable header rendered above the list (Home's logo/search/switch). */
    header: (@Composable () -> Unit)? = null,
) {
    LaunchedEffect(Unit) { viewModel.loadPlaylistShelves() }

    val opened = viewModel.openedPlaylist
    AnimatedContent(
        targetState = opened?.id,
        transitionSpec = {
            if (targetState != null) {
                (slideInHorizontally(tween(320)) { it } + fadeIn(tween(240))) togetherWith
                    (slideOutHorizontally(tween(320)) { -it / 4 } + fadeOut(tween(220)))
            } else {
                (slideInHorizontally(tween(320)) { -it / 4 } + fadeIn(tween(240))) togetherWith
                    (slideOutHorizontally(tween(320)) { it } + fadeOut(tween(220)))
            }
        },
        label = "playlistDetailSlide",
    ) { openedId ->
    if (openedId != null) {
        PlaylistDetail(viewModel = viewModel, bottomContentPadding = bottomContentPadding)
    } else {

    Column(Modifier.fillMaxSize()) {
        if (showSearchBar) {
            OutlinedTextField(
                value = viewModel.playlistQuery,
                onValueChange = viewModel::onPlaylistQueryChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text("Cari playlist orang lain") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (viewModel.playlistSearchLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp))
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(32.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { viewModel.searchPlaylists() }),
            )
        }

        val shelves = PLAYLIST_CATEGORIES.mapNotNull { category ->
            val playlists = viewModel.playlistCategories[category.name]
            if (playlists.isNullOrEmpty()) null else category.name to playlists
        }

        if (viewModel.playlistQuery.isNotBlank()) {
            val publicResults = viewModel.publicPlaylistResults
            val showYtLoading = viewModel.playlistSearchLoading &&
                viewModel.playlistResults.isEmpty() && publicResults.isEmpty()
            if (showYtLoading) {
                Column(Modifier.fillMaxSize()) {
                    header?.invoke()
                    LoadingState()
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 4.dp,
                        bottom = bottomContentPadding,
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    header?.let { h -> item(key = "playlist-header") { h() } }
                    if (publicResults.isNotEmpty()) {
                        item(key = "public-header") {
                            Text(
                                text = "Playlist Pengguna M-Music",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
                            )
                        }
                        items(publicResults, key = { "pub-" + it.ownerUid + it.playlistId }) { pub ->
                            PlaylistRow(
                                playlist = PlaylistSummary(
                                    id = "public:${pub.ownerUid}:${pub.playlistId}",
                                    title = pub.name,
                                    author = "${pub.ownerName} · ${pub.songs.size} lagu",
                                    thumbnailUrl = pub.songs.firstOrNull()?.thumbnailUrl,
                                ),
                            ) { viewModel.openPublicPlaylist(pub) }
                        }
                    }
                    if (viewModel.playlistResults.isEmpty() && publicResults.isEmpty()) {
                        item(key = "search-empty") {
                            EmptyState(
                                title = "Playlist tidak ditemukan",
                                subtitle = viewModel.playlistError
                                    ?: "Ketik nama lagu atau tema, lalu tekan cari.",
                            )
                        }
                    } else {
                        if (publicResults.isNotEmpty()) {
                            item(key = "yt-header") {
                                Text(
                                    text = "Dari YouTube Music",
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
                                )
                            }
                        }
                        items(viewModel.playlistResults, key = { it.id }) { playlist ->
                            PlaylistRow(playlist = playlist) { viewModel.openPlaylist(playlist) }
                        }
                    }
                }
            }
        } else if (shelves.isEmpty() && viewModel.playlistCategoriesLoading) {
            Column(Modifier.fillMaxSize()) {
                header?.invoke()
                LoadingState()
            }
        } else {

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = bottomContentPadding),
        ) {
            header?.let { h -> item(key = "playlist-header") { h() } }
            items(shelves, key = { it.first }) { (name, playlists) ->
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
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(playlists, key = { it.id }) { playlist ->
                            PlaylistCard(playlist = playlist) { viewModel.openPlaylist(playlist) }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
        }
    }
    }
    }
}

@Composable
private fun PlaylistCard(playlist: PlaylistSummary, onClick: () -> Unit) {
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
            playlist.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { url ->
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
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = playlist.author,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PlaylistRow(playlist: PlaylistSummary, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            playlist.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { url ->
                HdAsyncImage(
                    model = url,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Column(
            Modifier
                .weight(1f)
                .padding(horizontal = 12.dp),
        ) {
            Text(
                text = playlist.title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = playlist.author,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PlaylistDetail(viewModel: AppViewModel, bottomContentPadding: Dp) {
    val playlist = viewModel.openedPlaylist ?: return
    val context = androidx.compose.ui.platform.LocalContext.current
    var menuSong by remember { mutableStateOf<OnlineSong?>(null) }
    var posterOpen by remember { mutableStateOf(false) }
    var shareOptionsOpen by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        val detailTopBar: @Composable () -> Unit = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = viewModel::closePlaylist) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "Kembali")
                }
                Text(
                    text = "Playlist",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { shareOptionsOpen = true }) {
                    Icon(
                        Icons.Rounded.Share,
                        contentDescription = "Bagikan playlist",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        when {
            viewModel.openedPlaylistLoading && viewModel.openedPlaylistSongs.isEmpty() ->
                Column(Modifier.fillMaxSize()) {
                    detailTopBar()
                    LoadingState()
                }

            viewModel.openedPlaylistSongs.isEmpty() ->
                Column(Modifier.fillMaxSize()) {
                    detailTopBar()
                    EmptyState(
                        title = "Playlist kosong",
                        subtitle = "Lagu di playlist ini tidak bisa dimuat.",
                    )
                }

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = bottomContentPadding),
            ) {
                item(key = "detail-topbar") { detailTopBar() }
                item {
                    PlaylistCollageHeader(
                        title = playlist.title,
                        author = playlist.author,
                        songs = viewModel.openedPlaylistSongs,
                        fallbackThumbnail = playlist.thumbnailUrl,
                        onPlay = viewModel::playAllPlaylistSongs,
                    )
                    Spacer(Modifier.height(10.dp))
                }

                itemsIndexed(
                    viewModel.openedPlaylistSongs,
                    key = { _, song -> song.videoId },
                ) { index, song ->
                    Box(Modifier.padding(horizontal = 16.dp)) {
                        PlaylistSongRow(
                            song = song,
                            index = index + 1,
                            isCurrent = viewModel.nowPlaying?.id == "yt:${song.videoId}",
                            onClick = { viewModel.playPlaylistSong(index) },
                            onLongClick = { menuSong = song },
                        )
                    }
                }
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
                onPoster = if (viewModel.openedPlaylistSongs.size >= 4) {
                    { posterOpen = true }
                } else null,
                onAddToPublicPlaylist = viewModel.openedPublicPlaylist
                    ?.takeIf { viewModel.isCollaborator(it) }
                    ?.let { public ->
                        {
                            viewModel.addSongToPublicPlaylist(public, song)
                            menuSong = null
                        }
                    },
            )
        }

        if (posterOpen) {
            PlaylistPosterDialog(
                songs = viewModel.openedPlaylistSongs,
                onDismiss = { posterOpen = false },
            )
        }
    }

    if (shareOptionsOpen) {
        ShareOptionsSheet(
            onShareLink = {
                shareOptionsOpen = false
                val text = viewModel.openedPlaylistShareText()
                if (text.isNotBlank()) {
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(android.content.Intent.EXTRA_TEXT, text)
                    }
                    runCatching {
                        context.startActivity(
                            android.content.Intent.createChooser(send, "Bagikan playlist")
                                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
            },
            onDismiss = { shareOptionsOpen = false },
        )
    }

}

/**
 * Reference playlist header shared by the Playlist tab and Library:
 * 2x2 cover collage bleeding full width, big centered title + creator over
 * it, giant white pill "Putar" button overlapping the collage bottom.
 */
@Composable
internal fun PlaylistCollageHeader(
    title: String,
    author: String,
    songs: List<OnlineSong>,
    fallbackThumbnail: String?,
    onPlay: () -> Unit,
) {
    fun cellUrl(index: Int): String? =
        songs.getOrNull(index)?.thumbnailUrl?.takeIf { it.isNotBlank() }
            ?: fallbackThumbnail?.takeIf { it.isNotBlank() }
    Box(
        Modifier
            .fillMaxWidth()
            .height(350.dp),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.weight(1f)) {
                PlaylistCollageCell(cellUrl(0), Modifier.weight(1f).fillMaxHeight())
                PlaylistCollageCell(cellUrl(1), Modifier.weight(1f).fillMaxHeight())
            }
            Row(Modifier.weight(1f)) {
                PlaylistCollageCell(cellUrl(2), Modifier.weight(1f).fillMaxHeight())
                PlaylistCollageCell(cellUrl(3), Modifier.weight(1f).fillMaxHeight())
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0f to Color.Black.copy(alpha = 0.35f),
                            0.45f to Color.Transparent,
                            0.78f to Color.Black.copy(alpha = 0.45f),
                            1f to MaterialTheme.colorScheme.background,
                        )
                    )
                )
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 92.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontSize = 34.sp,
                    lineHeight = 38.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = Color.White,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = author,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp),
                color = Color.White.copy(alpha = 0.88f),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Button(
            onClick = onPlay,
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFFDDE8F0),
                contentColor = Color.Black,
            ),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 14.dp)
                .height(58.dp),
            contentPadding = PaddingValues(horizontal = 34.dp),
        ) {
            Icon(
                Icons.Rounded.PlayArrow,
                contentDescription = null,
                modifier = Modifier.size(28.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Putar",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                ),
            )
        }
    }
}

@Composable
private fun PlaylistCollageCell(url: String?, modifier: Modifier = Modifier) {
    Box(
        modifier
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (!url.isNullOrBlank()) {
            HdAsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            com.mmusic.ui.components.CoverPlaceholderImage()
        }
    }
}

@Composable
internal fun PlaylistSongRow(
    song: OnlineSong,
    index: Int,
    isCurrent: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick ?: {})
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = index.toString(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(24.dp),
        )
        Box(
            Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(8.dp))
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
        Column(
            Modifier
                .weight(1f)
                .padding(horizontal = 10.dp),
        ) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = if (isCurrent) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface,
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
