package com.mmusic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mmusic.data.Song
import com.mmusic.data.albumArtUri
import com.mmusic.ui.components.Artwork
import com.mmusic.ui.components.EmptyState
import com.mmusic.ui.components.LoadingState
import com.mmusic.ui.components.formatTime

@Composable
fun SongsScreen(
    songs: List<Song>,
    query: String,
    onQueryChange: (String) -> Unit,
    isLoading: Boolean,
    permissionDenied: Boolean,
    currentSongId: String?,
    isPlaying: Boolean,
    onRequestPermission: () -> Unit,
    onSongClick: (Int) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            placeholder = { Text("Cari lagu, artis, album") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
        )

        when {
            permissionDenied -> EmptyState(
                title = "Akses musik dibutuhkan",
                subtitle = "Izinkan M-Music membaca file audio di perangkat untuk menampilkan lagu lokal.",
                action = {
                    Button(onClick = onRequestPermission) { Text("Izinkan akses") }
                },
            )

            isLoading -> LoadingState()

            songs.isEmpty() -> EmptyState(
                title = if (query.isBlank()) "Belum ada musik" else "Tidak ditemukan",
                subtitle = if (query.isBlank())
                    "Tidak ada file audio yang terdeteksi di perangkat ini."
                else "Coba kata kunci lain untuk \"$query\".",
            )

            else -> LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed(songs, key = { _, song -> song.id }) { index, song ->
                    SongRow(
                        song = song,
                        isCurrent = song.id.toString() == currentSongId,
                        isPlaying = isPlaying,
                        onClick = { onSongClick(index) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SongRow(
    song: Song,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .background(
                if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                else Color.Transparent
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(uri = song.albumArtUri(), size = 52.dp, cornerRadius = 12.dp)

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
        ) {
            Text(
                text = song.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium,
                color = if (isCurrent) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "${song.artist} • ${formatTime(song.durationMs)}",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (isCurrent) {
            Icon(
                imageVector = Icons.Rounded.Equalizer,
                contentDescription = if (isPlaying) "Sedang diputar" else "Dijeda",
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
