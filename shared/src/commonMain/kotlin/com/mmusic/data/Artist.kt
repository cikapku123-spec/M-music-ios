package com.mmusic.data

/** An artist result shown inline in search, like Apple Music. */
data class ArtistSummary(
    val id: String,
    val name: String,
    val thumbnailUrl: String?,
    val subtitle: String? = null,
)

/** An album / single / EP card (artist page shelves). */
data class AlbumSummary(
    val id: String,
    val title: String,
    val artist: String,
    val thumbnailUrl: String?,
    val year: Int? = null,
)

/** One horizontally scrolling shelf below the artist's songs. */
data class ArtistShelf(
    val title: String,
    val songs: List<OnlineSong> = emptyList(),
    val albums: List<AlbumSummary> = emptyList(),
    val playlists: List<PlaylistSummary> = emptyList(),
    val artists: List<ArtistSummary> = emptyList(),
) {
    val isEmpty: Boolean
        get() = songs.isEmpty() && albums.isEmpty() && playlists.isEmpty() && artists.isEmpty()
}

/** Full artist page: subscriber count, top songs and the extra shelves. */
data class ArtistProfile(
    val artist: ArtistSummary,
    val subscriberCountText: String?,
    val songs: List<OnlineSong>,
    val shelves: List<ArtistShelf> = emptyList(),
)
