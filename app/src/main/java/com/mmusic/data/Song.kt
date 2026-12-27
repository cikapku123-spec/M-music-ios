package com.mmusic.data

import android.content.ContentUris
import android.net.Uri
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata

private val ALBUM_ART_BASE: Uri = Uri.parse("content://media/external/audio/albumart")

/** M logo on black, used as the media-session artwork when a song has no cover. */
val MM_ARTWORK_URI: Uri =
    Uri.parse("android.resource://com.mmusic/${com.mmusic.R.drawable.ic_mm_artwork}")

data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val albumId: Long,
)

fun Song.contentUri(): Uri =
    ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)

fun Song.albumArtUri(): Uri? =
    if (albumId > 0L) ContentUris.withAppendedId(ALBUM_ART_BASE, albumId) else null

/** Adapts a device song to the shape the poster picker/editor expects. */
fun Song.toOnlineSong(): OnlineSong = OnlineSong(
    videoId = "local:$id",
    title = title,
    artist = artist,
    durationSeconds = (durationMs / 1000L).toInt(),
    thumbnailUrl = albumArtUri()?.toString(),
    album = album,
)

fun Song.toMediaItem(): MediaItem =
    MediaItem.Builder()
        .setMediaId(id.toString())
        .setUri(contentUri())
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(album)
                .setArtworkUri(albumArtUri() ?: MM_ARTWORK_URI)
                .build()
        )
        .build()
