package com.mmusic.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mmusic.R
import com.mmusic.data.OnlineSong
import com.mmusic.data.songShareUrl
import com.mmusic.data.Song
import com.mmusic.data.albumArtUri
import com.mmusic.data.toOnlineSong
import com.mmusic.ui.components.HdAsyncImage
import com.mmusic.ui.components.SongContextMenuSheet
import com.mmusic.ui.poster.PlaylistPosterDialog
import com.mmusic.ui.poster.PosterPickerDialog

private enum class LibraryFilter(val label: String) {
    TERAKHIR("Terakhir di putar"),
    PLAYLIST_ANDA("Playlist Anda"),
    PERANGKAT("Dari perangkat anda"),
    SUKA("Suka"),
    IMPOR("Dari impor"),
    ARTIST("Artist"),
    DOWNLOAD("Download"),
}

private data class LibraryArtist(
    val name: String,
    val coverModel: Any?,
    val localIndices: List<Int>,
    val onlineSongs: List<OnlineSong>,
) {
    val songCount: Int get() = localIndices.size + onlineSongs.size
}

/**
 * Library tab, reference layout: big "Library" title, a horizontally
 * scrolling filter row (selected filter is a grey pill, the rest plain
 * text), and a 2-column cover grid with title + artist under each cover.
 */
@Composable
fun LibraryScreen(
    viewModel: AppViewModel,
    bottomContentPadding: Dp = 0.dp,
    onGoToImport: () -> Unit = {},
) {
    var openedImported by remember { mutableStateOf<ImportedPlaylist?>(null) }
    var openedArtist by remember { mutableStateOf<LibraryArtist?>(null) }
    var openedUserPlaylist by remember { mutableStateOf<UserPlaylist?>(null) }
    BackHandler(
        enabled = openedImported != null || openedArtist != null || openedUserPlaylist != null
    ) {
        openedImported = null
        openedArtist = null
        openedUserPlaylist = null
    }

    val artistGroups = remember(viewModel.songs, viewModel.recentlyPlayed) {
        val byKey = LinkedHashMap<String, LibraryArtist>()
        fun keyOf(name: String) = name.trim().lowercase()
        viewModel.songs.forEachIndexed { index, song ->
            val artistName = song.artist.trim().ifBlank { "Tidak diketahui" }
            val key = keyOf(artistName)
            val existing = byKey[key]
            byKey[key] = if (existing == null) {
                LibraryArtist(
                    name = artistName,
                    coverModel = song.albumArtUri(),
                    localIndices = listOf(index),
                    onlineSongs = emptyList(),
                )
            } else {
                existing.copy(
                    coverModel = existing.coverModel ?: song.albumArtUri(),
                    localIndices = existing.localIndices + index,
                )
            }
        }
        viewModel.recentlyPlayed.forEach { song ->
            val artistName = song.artist.trim().ifBlank { "Tidak diketahui" }
            val key = keyOf(artistName)
            val existing = byKey[key]
            byKey[key] = if (existing == null) {
                LibraryArtist(
                    name = artistName,
                    coverModel = song.thumbnailUrl,
                    localIndices = emptyList(),
                    onlineSongs = listOf(song),
                )
            } else {
                existing.copy(
                    coverModel = existing.coverModel ?: song.thumbnailUrl,
                    onlineSongs = existing.onlineSongs + song,
                )
            }
        }
        byKey.values.sortedWith(
            compareByDescending<LibraryArtist> { it.songCount }
                .thenBy { it.name.lowercase() }
        )
    }

    var filter by remember { mutableStateOf(LibraryFilter.TERAKHIR) }
    var menuSong by remember { mutableStateOf<OnlineSong?>(null) }
    var menuLocalSong by remember { mutableStateOf<Song?>(null) }
    var posterPick by remember { mutableStateOf(false) }
    var posterSongs by remember { mutableStateOf<List<OnlineSong>?>(null) }
    val posterLibrary = remember(viewModel.songs) { viewModel.songs.map { it.toOnlineSong() } }
    var showCreatePlaylist by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    if (showCreatePlaylist) {
        AlertDialog(
            onDismissRequest = { showCreatePlaylist = false },
            title = { Text("Buat playlist") },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    label = { Text("Nama playlist") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val created = viewModel.createUserPlaylist(newPlaylistName)
                        newPlaylistName = ""
                        showCreatePlaylist = false
                        if (created != null) openedUserPlaylist = created
                    },
                    enabled = newPlaylistName.isNotBlank(),
                ) {
                    Text("Buat")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    newPlaylistName = ""
                    showCreatePlaylist = false
                }) {
                    Text("Batal")
                }
            },
        )
    }
    var selectedDownload by remember { mutableStateOf<AppViewModel.DownloadEntry?>(null) }
    LaunchedEffect(viewModel.downloads) {
        while (true) {
            viewModel.refreshDownloadProgress()
            kotlinx.coroutines.delay(1000)
        }
    }

    selectedDownload?.let { entry ->
        AlertDialog(
            onDismissRequest = { selectedDownload = null },
            title = { Text(entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Text(
                    text = when {
                        entry.completed -> "${entry.artist} · Selesai diunduh"
                        entry.failed -> "${entry.artist} · Unduhan gagal"
                        else -> {
                            val p = viewModel.downloadProgress[entry.downloadId]
                            val pct = p?.let { (it.fraction * 100).toInt() } ?: 0
                            "${entry.artist} · Mengunduh… $pct%"
                        }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                Row {
                    if (!entry.completed && !entry.failed) {
                        TextButton(
                            onClick = {
                                viewModel.cancelDownload(entry)
                                selectedDownload = null
                            },
                        ) { Text("Batalkan") }
                    }
                    if (entry.failed) {
                        TextButton(
                            onClick = {
                                viewModel.retryDownload(entry)
                                selectedDownload = null
                            },
                        ) { Text("Coba lagi") }
                    }
                    TextButton(
                        onClick = {
                            viewModel.deleteDownload(entry)
                            selectedDownload = null
                        },
                    ) {
                        Text("Hapus", color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { selectedDownload = null }) { Text("Tutup") }
            },
        )
    }

    // Detail pages slide in from the right and back out to the right.
    AnimatedContent(
        targetState = when {
            openedArtist != null -> "artist"
            openedUserPlaylist != null -> "userplaylist"
            openedImported != null -> "imported"
            else -> "main"
        },
        transitionSpec = {
            if (targetState != "main") {
                (slideInHorizontally(tween(320)) { it } + fadeIn(tween(240))) togetherWith
                    (slideOutHorizontally(tween(320)) { -it / 4 } + fadeOut(tween(220)))
            } else {
                (slideInHorizontally(tween(320)) { -it / 4 } + fadeIn(tween(240))) togetherWith
                    (slideOutHorizontally(tween(320)) { it } + fadeOut(tween(220)))
            }
        },
        label = "libraryDetailSlide",
    ) { detailTarget ->
        val artistState = openedArtist
        val userPlaylistState = openedUserPlaylist
        val importedState = openedImported
        when {
            detailTarget == "userplaylist" && userPlaylistState != null -> UserPlaylistDetail(
                viewModel = viewModel,
                playlist = userPlaylistState,
                bottomContentPadding = bottomContentPadding,
                onBack = { openedUserPlaylist = null },
            )
            detailTarget == "artist" && artistState != null -> ArtistDetail(
                viewModel = viewModel,
                artist = artistState,
                bottomContentPadding = bottomContentPadding,
                onBack = { openedArtist = null },
            )
            detailTarget == "imported" && importedState != null -> ImportedPlaylistDetail(
                viewModel = viewModel,
                imported = importedState,
                bottomContentPadding = bottomContentPadding,
                onBack = { openedImported = null },
            )
            else -> {

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Library",
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Image(
                painter = painterResource(R.drawable.decor_2027_newyear),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.height(34.dp),
            )
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(LibraryFilter.entries.size) { index ->
                val item = LibraryFilter.entries[index]
                val selected = filter == item
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (selected) Color(0xFF565656)
                            else Color.Transparent
                        )
                        .clickable { filter = item }
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                ) {
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = if (selected) Color.White
                        else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        AnimatedContent(
            targetState = filter,
            transitionSpec = {
                fadeIn(tween(220)) togetherWith fadeOut(tween(160))
            },
            label = "libraryFilter",
            modifier = Modifier.weight(1f),
        ) { current ->
            when (current) {
                LibraryFilter.TERAKHIR -> {
                    val recent = viewModel.recentlyPlayed
                    if (recent.isEmpty()) {
                        LibraryEmptyText("Belum ada lagu yang diputar. Lagu yang kamu putar akan muncul di sini.")
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                bottom = bottomContentPadding,
                            ),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            itemsIndexed(recent, key = { _, song -> song.videoId }) { index, song ->
                                LibraryGridCard(
                                    coverModel = song.thumbnailUrl,
                                    title = song.title,
                                    subtitle = song.artist,
                                    onClick = { viewModel.playOnlineListSequential(recent, index) },
                                    onLongClick = { menuSong = song },
                                )
                            }
                        }
                    }
                }

                LibraryFilter.PLAYLIST_ANDA -> {
                    Column(Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Playlist buatan kamu",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            Button(
                                onClick = { showCreatePlaylist = true },
                                shape = RoundedCornerShape(50),
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Buat playlist")
                            }
                        }
                        if (viewModel.userPlaylists.isEmpty()) {
                            LibraryEmptyText("Belum ada playlist buatanmu. Tap Buat playlist, lalu tambahkan lagu dari menu ⋮ atau tekan lama lagu.")
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(2),
                                contentPadding = PaddingValues(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 6.dp,
                                    bottom = bottomContentPadding,
                                ),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalArrangement = Arrangement.spacedBy(18.dp),
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                items(viewModel.userPlaylists, key = { "up-" + it.id }) { playlist ->
                                    LibraryCollageCard(
                                        playlist = playlist,
                                        onClick = { openedUserPlaylist = playlist },
                                    )
                                }
                            }
                        }
                    }
                }

                LibraryFilter.PERANGKAT -> {
                    val songs = viewModel.songs
                    if (songs.isEmpty()) {
                        LibraryEmptyText("Tidak ada lagu lokal yang terbaca di perangkat ini.")
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                bottom = bottomContentPadding,
                            ),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            itemsIndexed(songs, key = { _, song -> song.id }) { index, song ->
                                LibraryGridCard(
                                    coverModel = song.albumArtUri(),
                                    title = song.title,
                                    subtitle = listOf(song.artist, song.album)
                                        .filter { it.isNotBlank() }
                                        .joinToString(" · "),
                                    onClick = { viewModel.playSongs(index) },
                                    onLongClick = { menuLocalSong = song },
                                )
                            }
                        }
                    }
                }

                LibraryFilter.SUKA -> {
                    val liked = viewModel.userPlaylists.firstOrNull { it.name == "Disukai" }
                    val songs = liked?.songs.orEmpty()
                    if (songs.isEmpty()) {
                        LibraryEmptyText("Belum ada lagu yang disukai. Tekan ikon hati di player untuk menyimpan lagu ke sini.")
                    } else {
                        Column(Modifier.fillMaxSize()) {
                            Text(
                                text = "Tekan lama lagu untuk menghapus dari Suka",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            )
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(2),
                                contentPadding = PaddingValues(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 6.dp,
                                    bottom = bottomContentPadding,
                                ),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalArrangement = Arrangement.spacedBy(18.dp),
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                itemsIndexed(songs, key = { _, song -> song.videoId }) { index, song ->
                                    LibraryGridCard(
                                        coverModel = song.thumbnailUrl,
                                        title = song.title,
                                        subtitle = song.artist,
                                        onClick = { viewModel.playOnlineListSequential(songs, index) },
                                        onLongClick = {
                                            liked?.let { viewModel.removeSongFromUserPlaylist(it, song.videoId) }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                LibraryFilter.ARTIST -> {
                    if (artistGroups.isEmpty()) {
                        LibraryEmptyText("Belum ada artis. Lagu yang kamu putar dan lagu di perangkat akan mengelompok di sini.")
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                bottom = bottomContentPadding,
                            ),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(artistGroups, key = { "artist-" + it.name }) { artist ->
                                LibraryGridCard(
                                    coverModel = artist.coverModel,
                                    title = artist.name,
                                    subtitle = "${artist.songCount} lagu",
                                    onClick = { openedArtist = artist },
                                )
                            }
                        }
                    }
                }

                LibraryFilter.DOWNLOAD -> {
                    val downloads = viewModel.downloads
                    if (downloads.isEmpty()) {
                        LibraryEmptyText("Belum ada lagu yang diunduh. Pakai tombol download di player besar atau menu ⋮ lagu untuk mengunduh.")
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                bottom = bottomContentPadding,
                            ),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            item(key = "dl-summary", span = { GridItemSpan(2) }) {
                                val activeCount = downloads.count { !it.completed && !it.failed }
                                val failedCount = downloads.count { it.failed }
                                Text(
                                    text = "${downloads.count { it.completed }} selesai · " +
                                        "$activeCount berlangsung · $failedCount gagal — " +
                                        "tekan lama untuk batal/ulangi/hapus",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 4.dp),
                                )
                            }
                            items(downloads, key = { "dl-" + it.folder + it.fileName }) { entry ->
                                val percent = viewModel.downloadProgress[entry.downloadId]?.fraction
                                val status = when {
                                    entry.completed -> "Selesai"
                                    entry.failed -> "Gagal"
                                    percent != null -> "Mengunduh… ${(percent * 100).toInt()}%"
                                    else -> "Mengunduh…"
                                }
                                // Older/cloud entries may lack a stored thumbnail:
                                // derive the cover from matching library songs.
                                val derivedCover: Any? =
                                    entry.thumbnailUrl.takeIf { it.isNotBlank() }
                                        ?: viewModel.recentlyPlayed
                                            .firstOrNull { it.videoId == entry.videoId }
                                            ?.thumbnailUrl
                                        ?: viewModel.importedPlaylists
                                            .flatMap { it.songs }
                                            .firstOrNull { it.videoId == entry.videoId }
                                            ?.thumbnailUrl
                                        ?: viewModel.userPlaylists
                                            .flatMap { it.songs }
                                            .firstOrNull { it.videoId == entry.videoId }
                                            ?.thumbnailUrl
                                        ?: viewModel.songs.firstOrNull {
                                            it.title.equals(entry.title, ignoreCase = true) &&
                                                it.artist.equals(entry.artist, ignoreCase = true)
                                        }?.albumArtUri()
                                LibraryGridCard(
                                    coverModel = derivedCover,
                                    title = entry.title,
                                    subtitle = "${entry.artist} · $status",
                                    onClick = { viewModel.playDownloaded(entry) },
                                    onLongClick = { selectedDownload = entry },
                                    progress = if (entry.completed || entry.failed) null else percent,
                                )
                            }
                        }
                    }
                }

                LibraryFilter.IMPOR -> {
                    val playlists = viewModel.importedPlaylists
                    if (playlists.isEmpty()) {
                        Column(Modifier.padding(horizontal = 16.dp)) {
                            Text(
                                text = "Belum ada playlist impor. Tambahkan dari link " +
                                    "Spotify, YouTube, atau Apple Music — playlistnya akan muncul di sini.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = onGoToImport) {
                                Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Impor dari link")
                            }
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                bottom = bottomContentPadding,
                            ),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(playlists, key = { "imp-" + it.title + it.songs.size }) { playlist ->
                                LibraryGridCard(
                                    coverModel = playlist.songs.firstOrNull()?.thumbnailUrl,
                                    title = playlist.title,
                                    subtitle = "${playlist.source} · ${playlist.songs.size} lagu",
                                    onClick = { openedImported = playlist },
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
    menuLocalSong?.let { song ->
        SongContextMenuSheet(
            title = song.title,
            artist = song.artist,
            coverModel = song.albumArtUri(),
            shareText = "${song.title} — ${song.artist}",
            playlists = viewModel.importedPlaylists,
            menuMessage = viewModel.menuMessage,
            onDismiss = { menuLocalSong = null },
            onDownload = { viewModel.downloadLocalSong(song, false) },
            onSaveToDevice = { viewModel.downloadLocalSong(song, true) },
            onPlayNext = { viewModel.playNextLocalSong(song) },
            onAddToPlaylist = { viewModel.addLocalSongToImportedPlaylist(it, song) },
                userPlaylists = viewModel.userPlaylists,
                onAddToUserPlaylist = { viewModel.addLocalSongToUserPlaylist(it, song) },
                onPoster = { posterPick = true },
        )
    }

    // Poster from Library: tick songs from the device library, then edit.
    if (posterPick) {
        PosterPickerDialog(
            songs = posterLibrary,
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

/** Live download progress (0..1) from DownloadManager, or 0 if unknown yet. */
private fun queryDownloadPercent(context: android.content.Context, downloadId: Long): Float {
    val dm = context.getSystemService(android.app.DownloadManager::class.java)
    return runCatching {
        dm.query(android.app.DownloadManager.Query().setFilterById(downloadId)).use { cursor ->
            if (!cursor.moveToFirst()) {
                0f
            } else {
                val total = cursor.getLong(
                    cursor.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                )
                val done = cursor.getLong(
                    cursor.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                )
                if (total > 0L) done.toFloat() / total.toFloat() else 0f
            }
        }
    }.getOrDefault(0f)
}

@Composable
private fun LibraryEmptyText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

/** Playlist Anda card: 2x2 collage of the first four songs' covers. */
@Composable
private fun LibraryCollageCard(playlist: UserPlaylist, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.weight(1f)) {
                    CollageMiniCell(playlist.songs.getOrNull(0)?.thumbnailUrl, Modifier.weight(1f).fillMaxHeight())
                    CollageMiniCell(playlist.songs.getOrNull(1)?.thumbnailUrl, Modifier.weight(1f).fillMaxHeight())
                }
                Row(Modifier.weight(1f)) {
                    CollageMiniCell(playlist.songs.getOrNull(2)?.thumbnailUrl, Modifier.weight(1f).fillMaxHeight())
                    CollageMiniCell(playlist.songs.getOrNull(3)?.thumbnailUrl, Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = playlist.name,
            style = MaterialTheme.typography.titleSmall.copy(
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "${playlist.songs.size} lagu · ${if (playlist.isPublic) "Publik" else "Privat"}",
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CollageMiniCell(url: String?, modifier: Modifier = Modifier) {
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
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
private fun LibraryGridCard(
    coverModel: Any?,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    progress: Float? = null,
) {
    Column(
        Modifier.combinedClickable(
            onClick = onClick,
            onLongClick = onLongClick ?: {},
        )
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            val url = coverModel?.toString()?.takeIf { it.isNotBlank() }
            if (url != null) {
                HdAsyncImage(
                    model = coverModel,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                com.mmusic.ui.components.CoverPlaceholderImage()
            }
        }
        if (progress != null) {
            Spacer(Modifier.height(6.dp))
            androidx.compose.material3.LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(50)),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ArtistDetail(
    viewModel: AppViewModel,
    artist: LibraryArtist,
    bottomContentPadding: Dp,
    onBack: () -> Unit,
) {
    var menuSong by remember { mutableStateOf<OnlineSong?>(null) }
    var menuLocalSong by remember { mutableStateOf<Song?>(null) }
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "Kembali")
            }
            Text(
                text = "Artist",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = bottomContentPadding),
        ) {
            item(key = "artist-header") {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(84.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center,
                    ) {
                        val model = artist.coverModel
                        if (model != null && model.toString().isNotBlank()) {
                            HdAsyncImage(
                                model = model,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Icon(
                                Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(34.dp),
                            )
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = artist.name,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "${artist.songCount} lagu",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Button(
                    onClick = {
                        val firstLocal = artist.localIndices.firstOrNull()
                        if (firstLocal != null) {
                            viewModel.playSongs(firstLocal)
                        } else if (artist.onlineSongs.isNotEmpty()) {
                            viewModel.playOnlineList(artist.onlineSongs, 0)
                        }
                    },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Putar semua")
                }
                Spacer(Modifier.height(8.dp))
            }

            itemsIndexed(artist.localIndices, key = { _, index -> "alocal-$index" }) { _, songIndex ->
                val song = viewModel.songs.getOrNull(songIndex) ?: return@itemsIndexed
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .combinedClickable(
                            onClick = { viewModel.playSongs(songIndex) },
                            onLongClick = { menuLocalSong = song },
                        )
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center,
                    ) {
                        val art = song.albumArtUri()
                        if (art != null) {
                            HdAsyncImage(
                                model = art,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Icon(
                                Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = song.title,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = listOf(song.artist, song.album)
                                .filter { it.isNotBlank() }
                                .joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            itemsIndexed(artist.onlineSongs, key = { _, song -> "aonline-" + song.videoId }) { index, song ->
                Box(Modifier.padding(horizontal = 16.dp)) {
                    PlaylistSongRow(
                        song = song,
                        index = artist.localIndices.size + index + 1,
                        isCurrent = viewModel.nowPlaying?.id == "yt:${song.videoId}",
                        onClick = { viewModel.playOnlineListSequential(artist.onlineSongs, index) },
                        onLongClick = { menuSong = song },
                    )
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
            )
        }
        menuLocalSong?.let { song ->
            SongContextMenuSheet(
                title = song.title,
                artist = song.artist,
                coverModel = song.albumArtUri(),
                shareText = "${song.title} — ${song.artist}",
                playlists = viewModel.importedPlaylists,
                menuMessage = viewModel.menuMessage,
                onDismiss = { menuLocalSong = null },
                onDownload = { viewModel.downloadLocalSong(song, false) },
                onSaveToDevice = { viewModel.downloadLocalSong(song, true) },
                onPlayNext = { viewModel.playNextLocalSong(song) },
                onAddToPlaylist = { viewModel.addLocalSongToImportedPlaylist(it, song) },
                userPlaylists = viewModel.userPlaylists,
                onAddToUserPlaylist = { viewModel.addLocalSongToUserPlaylist(it, song) },
            )
        }
    }
}

@Composable
private fun UserPlaylistDetail(
    viewModel: AppViewModel,
    playlist: UserPlaylist,
    bottomContentPadding: Dp,
    onBack: () -> Unit,
) {
    var menuSong by remember { mutableStateOf<OnlineSong?>(null) }
    // Re-read the live copy so the public toggle + additions reflect instantly.
    val current = viewModel.userPlaylists.firstOrNull { it.id == playlist.id } ?: playlist
    var collabOpen by remember { mutableStateOf(false) }
    var collabUsername by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "Kembali")
            }
            Text(
                text = "Playlist Anda",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = bottomContentPadding),
        ) {
            item(key = "user-playlist-header") {
                PlaylistCollageHeader(
                    title = current.name,
                    author = "${current.songs.size} lagu · ${if (current.isPublic) "Publik" else "Privat"}",
                    songs = current.songs,
                    fallbackThumbnail = current.songs.firstOrNull()?.thumbnailUrl,
                    onPlay = {
                        if (current.songs.isNotEmpty()) {
                            viewModel.playOnlineListSequential(current.songs, 0)
                        }
                    },
                )
                Spacer(Modifier.height(6.dp))
                // Three chips do not fit on a phone width. In a plain Row they
                // were squeezed until the labels wrapped, the row grew hundreds
                // of dp tall and left a huge gap before the songs. Scroll them
                // sideways instead, each label on a single line.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = { viewModel.setUserPlaylistPublic(current.id, !current.isPublic) },
                        shape = RoundedCornerShape(50),
                    ) {
                        Icon(
                            if (current.isPublic) Icons.Rounded.Public else Icons.Rounded.Lock,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (current.isPublic) "Publik — jadikan privat" else "Privat — jadikan publik",
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    OutlinedButton(
                        onClick = { viewModel.shareUserPlaylist(current) },
                        shape = RoundedCornerShape(50),
                    ) {
                        Icon(
                            Icons.Rounded.Share,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Bagikan", maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = { collabOpen = true },
                        shape = RoundedCornerShape(50),
                    ) {
                        Icon(
                            Icons.Rounded.Groups,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (current.collaborators.isEmpty()) "Kolaborator"
                            else "Kolaborator (${current.collaborators.size})",
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
            if (current.songs.isEmpty()) {
                item(key = "user-playlist-empty") {
                    Text(
                        text = "Playlist ini masih kosong. Tekan lama lagu di mana pun, lalu pilih Tambahkan ke playlist.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            } else {
                itemsIndexed(current.songs, key = { _, song -> song.videoId }) { index, song ->
                    Box(Modifier.padding(horizontal = 16.dp)) {
                        PlaylistSongRow(
                            song = song,
                            index = index + 1,
                            isCurrent = viewModel.nowPlaying?.id == "yt:${song.videoId}",
                            onClick = { viewModel.playOnlineListSequential(current.songs, index) },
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
                userPlaylists = viewModel.userPlaylists,
                menuMessage = viewModel.menuMessage,
                onDismiss = { menuSong = null },
                onDownload = { viewModel.downloadSong(song, false) },
                onSaveToDevice = { viewModel.downloadSong(song, true) },
                onPlayNext = { viewModel.playNextSong(song) },
                onAddToPlaylist = { viewModel.addSongToImportedPlaylist(it, song) },
                onAddToUserPlaylist = { viewModel.addSongToUserPlaylist(it, song) },
            )
        }
    }

    if (collabOpen) {
        AlertDialog(
            onDismissRequest = { collabOpen = false },
            title = { Text("Kolaborator playlist") },
            text = {
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        text = "Pengguna ini bisa menambahkan lagu ke playlist publikmu.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = collabUsername,
                        onValueChange = { collabUsername = it },
                        label = { Text("Username") },
                        placeholder = { Text("@username") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = {
                            viewModel.inviteCollaborator(current.id, collabUsername)
                            collabUsername = ""
                        },
                        enabled = collabUsername.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Undang")
                    }
                    Spacer(Modifier.height(10.dp))
                    if (current.collaborators.isEmpty()) {
                        Text(
                            text = "Belum ada kolaborator.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    current.collaborators.forEach { uid ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = uid.take(10) + "…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            TextButton(
                                onClick = { viewModel.removeCollaborator(current.id, uid) },
                            ) {
                                Text("Hapus", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { collabOpen = false }) { Text("Tutup") }
            },
        )
    }
}

@Composable
private fun ImportedPlaylistDetail(
    viewModel: AppViewModel,
    imported: ImportedPlaylist,
    bottomContentPadding: Dp,
    onBack: () -> Unit,
) {
    var menuSong by remember { mutableStateOf<OnlineSong?>(null) }
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "Kembali")
            }
            Text(
                text = "Library",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = bottomContentPadding),
        ) {
            item(key = "imported-header") {
                PlaylistCollageHeader(
                    title = imported.title,
                    author = "${imported.source} · ${imported.songs.size} lagu",
                    songs = imported.songs,
                    fallbackThumbnail = imported.songs.firstOrNull()?.thumbnailUrl,
                    onPlay = { viewModel.playOnlineListSequential(imported.songs, 0) },
                )
                Spacer(Modifier.height(10.dp))
            }
            itemsIndexed(imported.songs, key = { _, song -> song.videoId }) { index, song ->
                Box(Modifier.padding(horizontal = 16.dp)) {
                    PlaylistSongRow(
                        song = song,
                        index = index + 1,
                        isCurrent = viewModel.nowPlaying?.id == "yt:${song.videoId}",
                        onClick = { viewModel.playOnlineListSequential(imported.songs, index) },
                        onLongClick = { menuSong = song },
                    )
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
            )
        }
    }
}
