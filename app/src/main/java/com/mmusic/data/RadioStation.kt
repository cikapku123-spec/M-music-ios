package com.mmusic.data

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class RadioStationDto(
    @SerialName("stationuuid") val uuid: String = "",
    val name: String = "",
    @SerialName("url_resolved") val urlResolved: String = "",
    val favicon: String = "",
    val country: String = "",
    val tags: String = "",
    val codec: String = "",
    val bitrate: Int = 0,
)

data class RadioStation(
    val uuid: String,
    val name: String,
    val url: String,
    val favicon: String,
    val country: String,
    val tags: String,
    val codec: String,
    val bitrate: Int,
) {
    val subtitle: String
        get() = buildList {
            if (country.isNotBlank()) add(country)
            if (codec.isNotBlank()) add(codec.uppercase())
            if (bitrate > 0) add("$bitrate kbps")
        }.joinToString(" • ")

    val artworkUri: Uri?
        get() = favicon.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
}

fun RadioStationDto.toModel(): RadioStation? {
    if (urlResolved.isBlank() || name.isBlank()) return null
    return RadioStation(
        uuid = uuid,
        name = name.trim(),
        url = urlResolved,
        favicon = favicon,
        country = country,
        tags = tags,
        codec = codec,
        bitrate = bitrate,
    )
}

fun RadioStation.toMediaItem(): MediaItem =
    MediaItem.Builder()
        .setMediaId("radio:$uuid")
        .setUri(url)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(name)
                .setArtist(country.ifBlank { "Radio" })
                .setArtworkUri(artworkUri ?: MM_ARTWORK_URI)
                .build()
        )
        .build()
