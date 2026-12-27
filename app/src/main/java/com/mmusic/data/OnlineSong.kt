package com.mmusic.data

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata

/**
 * Android-only playback conversion. The OnlineSong model itself lives in
 * the shared module (com.mmusic.data.OnlineSongModels).
 */
fun OnlineSong.toMediaItem(streamUrl: String): MediaItem =
    MediaItem.Builder()
        .setMediaId("yt:$videoId")
        .setUri(streamUrl)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(album)
                .setArtworkUri(
                    thumbnailUrl?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) } ?: MM_ARTWORK_URI
                )
                .build()
        )
        .build()
