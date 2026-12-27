package com.mmusic.data

/** A YouTube Music playlist (community/user playlist) shown in the Playlist tab. */
data class PlaylistSummary(
    val id: String,
    val title: String,
    val author: String,
    val thumbnailUrl: String?,
    val subtitle: String? = null,
)
