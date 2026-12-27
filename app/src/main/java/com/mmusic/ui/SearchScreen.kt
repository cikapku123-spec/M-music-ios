package com.mmusic.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.mmusic.data.AlbumSummary
import com.mmusic.data.ArtistShelf
import com.mmusic.data.ArtistSummary
import com.mmusic.data.OnlineSong
import com.mmusic.data.PlaylistSummary
import com.mmusic.data.songShareUrl
import com.mmusic.glass.Backdrop
import com.mmusic.glass.catalog.utils.InteractiveHighlight
import com.mmusic.ui.components.EmptyState
import com.mmusic.ui.components.HdAsyncImage
import com.mmusic.ui.components.LiquidGlassSurface
import com.mmusic.ui.components.SongContextMenuSheet
import com.mmusic.ui.poster.PlaylistPosterDialog
import com.mmusic.ui.poster.PosterPickerDialog
import com.mmusic.ui.components.LoadingState

/**
 * Search tab in the style of Apple Music: a genre tile grid by default, and
 * song results once the user picks a genre or searches.
 */
@Composable
fun SearchScreen(
    viewModel: AppViewModel,
    autoFocusSearch: Boolean = false,
    bottomContentPadding: Dp = 0.dp,
    backdrop: Backdrop? = null,
    /** Switch to the Playlist tab after a search playlist is opened. */
    onOpenPlaylist: () -> Unit = {},
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(autoFocusSearch) {
        if (autoFocusSearch) focusRequester.requestFocus()
    }

    var submittedQuery by rememberSaveable { mutableStateOf("") }
    var menuSong by remember { mutableStateOf<OnlineSong?>(null) }
    var posterPick by remember { mutableStateOf(false) }
    var posterSongs by remember { mutableStateOf<List<OnlineSong>?>(null) }
    var searchFocused by remember { mutableStateOf(false) }
    val genre = viewModel.activeGenre

    // ---- Kenali lagu via mic: speech recognition turns the sung/played
    // lyrics into text, which is then searched like a normal query.
    val context = LocalContext.current
    var listening by remember { mutableStateOf(false) }
    var heardText by remember { mutableStateOf<String?>(null) }
    var listenError by remember { mutableStateOf<String?>(null) }
    val recognizer = remember {
        runCatching {
            if (SpeechRecognizer.isRecognitionAvailable(context)) {
                SpeechRecognizer.createSpeechRecognizer(context)
            } else {
                null
            }
        }.getOrNull()
    }
    DisposableEffect(recognizer) {
        onDispose { runCatching { recognizer?.destroy() } }
    }

    fun startListening() {
        val rec = recognizer
        if (rec == null) {
            listenError = "Pengenalan suara tidak tersedia di HP ini."
            return
        }
        listening = true
        heardText = null
        listenError = null
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        runCatching { rec.startListening(intent) }.onFailure {
            listening = false
            listenError = "Tidak bisa memulai mic: ${it.message ?: "error"}"
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startListening()
        } else {
            listenError = "Izin microphone ditolak. Izinkan agar lagu bisa dikenali."
        }
    }

    val recognitionListener = remember {
        object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) {
                listening = false
                listenError = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                        "Tidak ada lagu yang terdengar. Putar lagunya atau nyanyikan liriknya lebih dekat ke mic."
                    SpeechRecognizer.ERROR_AUDIO ->
                        "Mic bermasalah saat merekam. Coba lagi ya."
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                        "Pengenalan suara butuh koneksi internet. Periksa jaringan lalu coba lagi."
                    else -> "Pengenalan suara gagal (kode $error). Coba lagi ya."
                }
            }
            override fun onResults(results: Bundle?) {
                listening = false
                val texts = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    .orEmpty()
                val text = texts.firstOrNull { it.isNotBlank() }?.trim()
                if (text.isNullOrBlank()) {
                    listenError = "Tidak ada kata yang terdengar. Coba nyanyikan liriknya lebih dekat ke mic."
                } else {
                    heardText = text
                    submittedQuery = text
                    viewModel.onOnlineQueryChange(text)
                    viewModel.searchOnline()
                }
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val texts = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    .orEmpty()
                texts.firstOrNull { it.isNotBlank() }?.let { heardText = it }
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        }
    }
    LaunchedEffect(recognizer) {
        recognizer?.setRecognitionListener(recognitionListener)
    }

    Column(Modifier.fillMaxSize()) {
        GlassSearchField(
            value = viewModel.onlineQuery,
            onValueChange = {
                viewModel.onOnlineQueryChange(it)
                if (it.isBlank()) submittedQuery = ""
            },
            backdrop = backdrop,
            focusRequester = focusRequester,
            onFocusChanged = { searchFocused = it },
            loading = viewModel.isLoadingOnline,
            listening = listening,
            onMicClick = {
                if (listening) {
                    listening = false
                    runCatching { recognizer?.cancel() }
                } else if (
                    ContextCompat.checkSelfPermission(
                        context, Manifest.permission.RECORD_AUDIO,
                    ) == PackageManager.PERMISSION_GRANTED
                ) {
                    startListening()
                } else {
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            },
            onSubmit = {
                submittedQuery = viewModel.onlineQuery.trim()
                viewModel.searchOnline()
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        )

        if (listening || heardText != null || listenError != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Rounded.Mic,
                    contentDescription = null,
                    tint = if (listening) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = when {
                        listening && !heardText.isNullOrBlank() -> "Terdengar: $heardText"
                        listening -> "Mendengarkan… nyanyikan liriknya atau putar lagunya"
                        listenError != null -> listenError.orEmpty()
                        else -> "Terdengar: ${heardText.orEmpty()}"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (listenError != null && !listening) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                )
                if (listening) {
                    Text(
                        text = "Berhenti",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                listening = false
                                runCatching { recognizer?.cancel() }
                            }
                            .padding(6.dp),
                    )
                }
            }
        }

        val showHistory = searchFocused &&
            viewModel.onlineQuery.isBlank() &&
            viewModel.searchHistory.isNotEmpty()
        if (showHistory) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 16.dp),
            ) {
                item(key = "history-header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Pencarian terakhir",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "Hapus semua",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { viewModel.clearSearchHistory() }
                                .padding(6.dp),
                        )
                    }
                }
                itemsIndexed(
                    viewModel.searchHistory,
                    key = { _, q -> "hist-$q" },
                ) { _, query ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                submittedQuery = query
                                viewModel.onOnlineQueryChange(query)
                                viewModel.searchOnline()
                            }
                            .padding(vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(21.dp),
                        )
                        Spacer(Modifier.width(14.dp))
                        Text(
                            text = query,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        IconButton(onClick = { viewModel.removeSearchHistory(query) }) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "Hapus dari riwayat",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                }
            }
        } else {

        // Genre / artist / results pages slide in and back like the other tabs.
        val searchBranch = when {
            genre != null -> "genre"
            viewModel.activeArtist != null -> "artist"
            submittedQuery.isNotBlank() -> "results"
            else -> "grid"
        }
        AnimatedContent(
            targetState = searchBranch,
            transitionSpec = {
                if (targetState != "grid") {
                    (slideInHorizontally(tween(320)) { it } + fadeIn(tween(240))) togetherWith
                        (slideOutHorizontally(tween(320)) { -it / 4 } + fadeOut(tween(220)))
                } else {
                    (slideInHorizontally(tween(320)) { -it / 4 } + fadeIn(tween(240))) togetherWith
                        (slideOutHorizontally(tween(320)) { it } + fadeOut(tween(220)))
                }
            },
            label = "searchBranchSlide",
            modifier = Modifier.weight(1f),
        ) { branch ->
        when (branch) {
            "genre" -> GenreResults(
                viewModel = viewModel,
                bottomContentPadding = bottomContentPadding,
            )

            "artist" -> ArtistProfileView(
                viewModel = viewModel,
                bottomContentPadding = bottomContentPadding,
                onSongLongClick = { menuSong = it },
                onOpenPlaylist = onOpenPlaylist,
            )

            "results" -> when {
                viewModel.isLoadingOnline &&
                    viewModel.onlineSongs.isEmpty() &&
                    viewModel.onlineArtists.isEmpty() &&
                    viewModel.onlinePlaylists.isEmpty() -> LoadingState()

                !viewModel.onlineError.isNullOrBlank() &&
                    viewModel.onlineSongs.isEmpty() &&
                    viewModel.onlineArtists.isEmpty() &&
                    viewModel.onlinePlaylists.isEmpty() -> EmptyState(
                        title = "Tidak bisa memutar dari YouTube",
                        subtitle = viewModel.onlineError,
                    )

                viewModel.onlineSongs.isEmpty() &&
                    viewModel.onlineArtists.isEmpty() &&
                    viewModel.onlinePlaylists.isEmpty() -> EmptyState(
                        title = "Tidak ada hasil",
                        subtitle = "Coba kata kunci lain.",
                    )

                else -> {
                    val songs = viewModel.onlineSongs
                    val artists = viewModel.onlineArtists
                    val playlists = viewModel.onlinePlaylists
                    val topSongs = songs.take(3)
                    val moreSongs = songs.drop(3)
                    val topArtists = artists.take(3)
                    val moreArtists = artists.drop(3)
                    val topPlaylists = playlists.take(4)
                    val morePlaylists = playlists.drop(4)
                    val hasMore = moreSongs.isNotEmpty() ||
                        moreArtists.isNotEmpty() ||
                        morePlaylists.isNotEmpty()

                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 4.dp,
                            end = 4.dp,
                            top = 6.dp,
                            bottom = bottomContentPadding,
                        ),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        item(key = "result-query") {
                            Text(
                                text = "Hasil untuk \u201C$submittedQuery\u201D",
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }

                        if (topSongs.isNotEmpty()) {
                            item(key = "songs-header") {
                                ResultSectionHeader(title = "Lagu", count = songs.size)
                            }
                            itemsIndexed(
                                topSongs,
                                key = { _, song -> "song-${song.videoId}" },
                            ) { index, song ->
                                SearchSongRow(
                                    song = song,
                                    isCurrent = "yt:${song.videoId}" == viewModel.nowPlaying?.id,
                                    emphasized = true,
                                    onClick = { viewModel.playOnlineSong(index) },
                                    onLongClick = { menuSong = song },
                                )
                            }
                        }

                        if (topArtists.isNotEmpty()) {
                            item(key = "artists-header") {
                                ResultSectionHeader(title = "Artis", count = artists.size)
                            }
                            item(key = "artists-row") {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                ) {
                                    items(topArtists, key = { "artist-${it.id}" }) { artist ->
                                        SearchArtistTile(artist = artist) {
                                            viewModel.openArtist(artist)
                                        }
                                    }
                                }
                            }
                        }

                        if (topPlaylists.isNotEmpty()) {
                            item(key = "playlists-header") {
                                ResultSectionHeader(title = "Playlist", count = playlists.size)
                            }
                            item(key = "playlists-row") {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    items(topPlaylists, key = { "playlist-${it.id}" }) { playlist ->
                                        SearchPlaylistTile(playlist = playlist) {
                                            viewModel.openPlaylist(playlist)
                                            onOpenPlaylist()
                                        }
                                    }
                                }
                            }
                        }

                        if (hasMore) {
                            item(key = "more-header") {
                                ResultSectionHeader(
                                    title = "Lainnya",
                                    count = moreSongs.size + moreArtists.size + morePlaylists.size,
                                )
                            }
                            itemsIndexed(
                                moreSongs,
                                key = { _, song -> "more-song-${song.videoId}" },
                            ) { offset, song ->
                                SearchSongRow(
                                    song = song,
                                    isCurrent = "yt:${song.videoId}" == viewModel.nowPlaying?.id,
                                    onClick = { viewModel.playOnlineSong(topSongs.size + offset) },
                                    onLongClick = { menuSong = song },
                                )
                            }
                            items(moreArtists, key = { "more-artist-${it.id}" }) { artist ->
                                ArtistSearchCard(artist = artist) {
                                    viewModel.openArtist(artist)
                                }
                            }
                            items(morePlaylists, key = { "more-playlist-${it.id}" }) { playlist ->
                                SearchPlaylistRow(playlist = playlist) {
                                    viewModel.openPlaylist(playlist)
                                    onOpenPlaylist()
                                }
                            }
                        }

                        item(key = "results-tail") { Spacer(Modifier.height(16.dp)) }
                    }
                }
            }

            else -> GenreGrid(
                bottomContentPadding = bottomContentPadding,
                onGenreClick = viewModel::openGenre,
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
                onPoster = { posterPick = true },
            )
        }

        // Poster from Cari: tick songs from the current results, then edit.
        if (posterPick) {
            PosterPickerDialog(
                songs = viewModel.onlineSongs,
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

/**
 * Search field drawn with the app's liquid-glass material. Pressing or
 * dragging on the bar drives [InteractiveHighlight], which paints a white
 * sheen that follows the touch and fades on release.
 */
@Composable
private fun GlassSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    backdrop: Backdrop?,
    focusRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    loading: Boolean,
    listening: Boolean,
    onMicClick: () -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val animationScope = rememberCoroutineScope()
    val highlight = remember(animationScope) {
        InteractiveHighlight(animationScope = animationScope)
    }
    // The text field consumes drags, so drive the highlight ourselves from the
    // Initial pass: we only observe the pointer, never consume it.
    val highlightGesture = Modifier.pointerInput(highlight) {
        awaitEachGesture {
            val down = awaitFirstDown(
                requireUnconsumed = false,
                pass = PointerEventPass.Initial,
            )
            highlight.press(down.position)
            var pressed = true
            while (pressed) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                highlight.drag(change.position)
                pressed = change.pressed
            }
            highlight.release()
        }
    }

    LiquidGlassSurface(
        backdrop = backdrop,
        shape = RoundedCornerShape(28.dp),
        modifier = modifier.height(56.dp),
        blur = 8.dp,
        refractionHeight = 12.dp,
        refractionAmount = 22.dp,
        overlay = highlight.modifier.then(highlightGesture),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                Icons.Rounded.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester)
                    .onFocusChanged { onFocusChanged(it.isFocused) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    color = MaterialTheme.colorScheme.onSurface,
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                decorationBox = { innerTextField ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) {
                            Text(
                                text = "Cari lagu di YouTube Music",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        innerTextField()
                    }
                },
            )
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                )
            }
            IconButton(
                onClick = onMicClick,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    Icons.Rounded.Mic,
                    contentDescription = "Kenali lagu dari suara",
                    tint = if (listening) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@Composable
private fun GenreGrid(bottomContentPadding: Dp, onGenreClick: (Genre) -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 6.dp,
            bottom = bottomContentPadding,
        ),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        gridItems(SEARCH_GENRES, key = { it.name }) { genre ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(96.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(genre.startColor, genre.endColor),
                        ),
                    )
                    .clickable { onGenreClick(genre) },
            ) {
                Text(
                    text = genre.name,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(12.dp),
                )
            }
        }
    }
}

@Composable
private fun GenreResults(viewModel: AppViewModel, bottomContentPadding: Dp) {
    val genre = viewModel.activeGenre ?: return

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = viewModel::closeGenre) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "Kembali")
            }
            Text(
                text = genre.name,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        when {
            viewModel.genreLoading && viewModel.genreSongs.isEmpty() -> LoadingState()

            viewModel.genreError != null && viewModel.genreSongs.isEmpty() -> EmptyState(
                title = "Gagal memuat genre",
                subtitle = viewModel.genreError,
            )

            viewModel.genreSongs.isEmpty() -> EmptyState(
                title = "Belum ada lagu",
                subtitle = "Coba lagi nanti.",
            )

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = bottomContentPadding),
            ) {
                itemsIndexed(
                    viewModel.genreSongs,
                    key = { _, song -> song.videoId },
                ) { index, song ->
                    SearchSongRow(
                        song = song,
                        isCurrent = "yt:${song.videoId}" == viewModel.nowPlaying?.id,
                        onClick = { viewModel.playGenreSong(index) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ResultSectionHeader(title: String, count: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SearchArtistTile(artist: ArtistSummary, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(92.dp)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(84.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            val photo = artist.thumbnailUrl?.takeIf { it.isNotBlank() }
            if (photo != null) {
                HdAsyncImage(
                    model = photo,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = artist.name.take(1).uppercase().ifBlank { "A" },
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.Bold,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = artist.name,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SearchPlaylistTile(playlist: PlaylistSummary, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(150.dp)
            .clickable(onClick = onClick),
    ) {
        Box(
            Modifier
                .size(150.dp)
                .clip(RoundedCornerShape(14.dp))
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
        Spacer(Modifier.height(8.dp))
        Text(
            text = playlist.title,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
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
private fun SearchPlaylistRow(playlist: PlaylistSummary, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(60.dp)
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
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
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
        Icon(
            Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ArtistSearchCard(artist: ArtistSummary, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(60.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            val photo = artist.thumbnailUrl?.takeIf { it.isNotBlank() }
            if (photo != null) {
                HdAsyncImage(
                    model = photo,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = artist.name.take(1).uppercase().ifBlank { "A" },
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Column(
            Modifier
                .weight(1f)
                .padding(horizontal = 12.dp),
        ) {
            Text(
                text = artist.name,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "Artis",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ArtistProfileView(
    viewModel: AppViewModel,
    bottomContentPadding: Dp,
    onSongLongClick: (OnlineSong) -> Unit,
    onOpenPlaylist: () -> Unit,
) {
    val artist = viewModel.activeArtist ?: return
    val profile = viewModel.artistProfile

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = bottomContentPadding),
    ) {
        // Top bar lives inside the scroll, so it scrolls away with the songs.
        item(key = "artist-topbar") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = viewModel::closeArtist) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "Kembali")
                }
                Text(
                    text = "Artis",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        when {
            viewModel.artistProfileLoading && profile == null ->
                item(key = "artist-loading") {
                    Box(Modifier.fillMaxWidth().height(360.dp)) {
                        LoadingState()
                    }
                }

            profile == null ->
                item(key = "artist-empty") {
                    Box(Modifier.fillMaxWidth().height(360.dp)) {
                        EmptyState(
                            title = "Profil artis tidak ditemukan",
                            subtitle = "Coba lagi nanti.",
                        )
                    }
                }

            else -> {
                item(key = "artist-hero") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier
                                .size(132.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                        ) {
                            (profile.artist.thumbnailUrl ?: artist.thumbnailUrl)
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
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = artist.name.ifBlank { profile.artist.name },
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.Bold,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 24.dp),
                        )
                        Text(
                            text = profile.subscriberCountText?.takeIf { it.isNotBlank() }
                                ?: "Artis",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                item(key = "artist-songs-header") {
                    Text(
                        text = "Lagu (${profile.songs.size})",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 2.dp),
                    )
                }

                // Songs run vertically, one full-width row each, like the
                // playlist detail page.
                itemsIndexed(
                    profile.songs,
                    key = { _, song -> "artist-song-${song.videoId}" },
                ) { index, song ->
                    SearchSongRow(
                        song = song,
                        isCurrent = "yt:${song.videoId}" == viewModel.nowPlaying?.id,
                        onClick = { viewModel.playArtistSong(index) },
                        onLongClick = { onSongLongClick(song) },
                    )
                }

                // After the songs: Single & EP, Termasuk di, Penggemar mungkin
                // juga suka, ... each as a sideways-scrolling shelf.
                profile.shelves.filterNot { it.isEmpty }.forEach { shelf ->
                    item(key = "artist-shelf-${shelf.title}") {
                        ArtistShelfSection(
                            shelf = shelf,
                            viewModel = viewModel,
                            onOpenPlaylist = onOpenPlaylist,
                        )
                    }
                }
            }
        }
    }
}

/** One horizontal shelf on the artist page (albums, playlists, artists, songs). */
@Composable
private fun ArtistShelfSection(
    shelf: ArtistShelf,
    viewModel: AppViewModel,
    onOpenPlaylist: () -> Unit,
) {
    Column(Modifier.padding(top = 20.dp)) {
        Text(
            text = shelf.title,
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            itemsIndexed(
                shelf.songs,
                key = { _, song -> "shelf-song-${song.videoId}" },
            ) { index, song ->
                ArtistShelfSongCard(song = song) {
                    viewModel.playOnlineListSequential(shelf.songs, index)
                }
            }
            items(shelf.albums, key = { "shelf-album-${it.id}" }) { album ->
                ArtistAlbumCard(album = album) {
                    viewModel.openAlbum(album)
                    onOpenPlaylist()
                }
            }
            items(shelf.playlists, key = { "shelf-playlist-${it.id}" }) { playlist ->
                SearchPlaylistTile(playlist = playlist) {
                    viewModel.openPlaylist(playlist)
                    onOpenPlaylist()
                }
            }
            items(shelf.artists, key = { "shelf-artist-${it.id}" }) { other ->
                SearchArtistTile(artist = other) { viewModel.openArtist(other) }
            }
        }
    }
}

@Composable
private fun ArtistAlbumCard(album: AlbumSummary, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(140.dp)
            .clickable(onClick = onClick),
    ) {
        Box(
            Modifier
                .size(140.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            album.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { url ->
                HdAsyncImage(
                    model = url,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = album.title,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = album.year?.toString() ?: "Album",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ArtistShelfSongCard(song: OnlineSong, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(140.dp)
            .clickable(onClick = onClick),
    ) {
        Box(
            Modifier
                .size(140.dp)
                .clip(RoundedCornerShape(14.dp))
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
        Spacer(Modifier.height(8.dp))
        Text(
            text = song.title,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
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

@Composable
private fun SearchSongRow(
    song: OnlineSong,
    isCurrent: Boolean,
    onClick: () -> Unit,
    emphasized: Boolean = false,
    onLongClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick ?: {})
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(if (emphasized) 60.dp else 52.dp)
                .clip(RoundedCornerShape(if (emphasized) 12.dp else 8.dp))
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
                .padding(horizontal = 12.dp),
        ) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = if (isCurrent) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface,
                maxLines = if (emphasized) 2 else 1,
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
        if (isCurrent) {
            Icon(
                Icons.Rounded.Equalizer,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
