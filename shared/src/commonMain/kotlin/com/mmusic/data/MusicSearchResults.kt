package com.mmusic.data

/** Grouped results shown on the Cari tab for one text query. */
data class MusicSearchResults(
    val songs: List<OnlineSong> = emptyList(),
    val artists: List<ArtistSummary> = emptyList(),
    val playlists: List<PlaylistSummary> = emptyList(),
)
