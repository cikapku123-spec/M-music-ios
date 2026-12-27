package com.mmusic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mmusic.data.RadioStation
import com.mmusic.ui.components.Artwork
import com.mmusic.ui.components.EmptyState
import com.mmusic.ui.components.LoadingState

@Composable
fun RadioScreen(
    stations: List<RadioStation>,
    categories: Map<String, List<RadioStation>>,
    categoriesLoading: Boolean,
    onLoadCategories: () -> Unit,
    query: String,
    onQueryChange: (String) -> Unit,
    isLoading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    currentId: String?,
    onStationClick: (RadioStation) -> Unit,
    bottomContentPadding: Dp = 0.dp,
) {
    LaunchedEffect(Unit) { onLoadCategories() }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            placeholder = { Text("Cari stasiun radio online") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            singleLine = true,
            shape = RoundedCornerShape(32.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        )

        if (query.isBlank()) {
            val shelves = RADIO_CATEGORIES.mapNotNull { category ->
                val list = categories[category.name]
                if (list.isNullOrEmpty()) null else category.name to list
            }

            if (shelves.isEmpty() && categoriesLoading) {
                LoadingState()
                return@Column
            }

            if (shelves.isEmpty()) {
                EmptyState(
                    title = "Belum ada radio",
                    subtitle = "Coba muat ulang atau cari stasiun.",
                    action = { Button(onClick = onRetry) { Text("Coba lagi") } },
                )
                return@Column
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = bottomContentPadding),
            ) {
                items(shelves, key = { it.first }) { (name, list) ->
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
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            items(list, key = { it.uuid + it.url }) { station ->
                                StationCard(
                                    station = station,
                                    isCurrent = "radio:${station.uuid}" == currentId,
                                    onClick = { onStationClick(station) },
                                )
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
            return@Column
        }

        when {
            isLoading && stations.isEmpty() -> LoadingState()

            error != null && stations.isEmpty() -> EmptyState(
                title = "Gagal memuat radio",
                subtitle = error,
                action = { Button(onClick = onRetry) { Text("Coba lagi") } },
            )

            stations.isEmpty() -> EmptyState(
                title = "Tidak ada stasiun",
                subtitle = "Coba kata kunci lain.",
            )

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = bottomContentPadding),
            ) {
                items(stations, key = { it.uuid + it.url }) { station ->
                    StationRow(
                        station = station,
                        isCurrent = "radio:${station.uuid}" == currentId,
                        onClick = { onStationClick(station) },
                    )
                }
            }
        }
    }
}

@Composable
private fun StationCard(station: RadioStation, isCurrent: Boolean, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(112.dp)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Artwork(
            uri = station.artworkUri,
            size = 104.dp,
            cornerRadius = 52.dp,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = station.name,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = if (isCurrent) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        Text(
            text = station.country.ifBlank { "Radio online" },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun StationRow(
    station: RadioStation,
    isCurrent: Boolean,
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
        Artwork(uri = station.artworkUri, size = 52.dp, cornerRadius = 12.dp)

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
        ) {
            Text(
                text = station.name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium,
                color = if (isCurrent) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = station.subtitle.ifBlank { "Radio online" },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (isCurrent) {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = "Sedang diputar",
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
