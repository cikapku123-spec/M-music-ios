package com.mmusic.data

import android.content.Context
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MediaStoreRepository(private val context: Context) {

    suspend fun loadSongs(): List<Song> = withContext(Dispatchers.IO) {
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.ALBUM_ID,
        )

        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        val sortOrder = "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"

        val result = mutableListOf<Song>()

        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            null,
            sortOrder,
        )?.use { cursor ->
            val idIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val durationIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val albumIdIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)

            while (cursor.moveToNext()) {
                val duration = cursor.getLong(durationIndex)
                if (duration <= 0L) continue

                result += Song(
                    id = cursor.getLong(idIndex),
                    title = cursor.getString(titleIndex)?.trim().orEmpty()
                        .ifBlank { "Tanpa judul" },
                    artist = cursor.getString(artistIndex)?.trim().orEmpty()
                        .takeUnless { it.isBlank() || it == MediaStore.UNKNOWN_STRING }
                        ?: "Artis tidak dikenal",
                    album = cursor.getString(albumIndex)?.trim().orEmpty()
                        .takeUnless { it.isBlank() || it == MediaStore.UNKNOWN_STRING }
                        ?: "Album tidak dikenal",
                    durationMs = duration,
                    albumId = cursor.getLong(albumIdIndex),
                )
            }
        }

        result
    }
}
