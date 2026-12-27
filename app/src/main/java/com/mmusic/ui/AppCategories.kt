package com.mmusic.ui

import androidx.compose.ui.graphics.Color

/** Apple Music-style genre tile on the Search tab. */
data class Genre(
    val name: String,
    val query: String,
    val startColor: Color,
    val endColor: Color,
)

val SEARCH_GENRES = listOf(
    Genre("Pop", "lagu pop terpopuler", Color(0xFFEA3B78), Color(0xFFF06A9B)),
    Genre("K-Pop", "kpop hits terpopuler", Color(0xFFB04BB5), Color(0xFFD06A97)),
    Genre("Alternative", "lagu alternative terpopuler", Color(0xFFD8C400), Color(0xFFB8A800)),
    Genre("Rock", "lagu rock terpopuler", Color(0xFFC4521A), Color(0xFFE06A32)),
    Genre("R&B", "rnb hits terpopuler", Color(0xFF7B5BD6), Color(0xFF9C7BE8)),
    Genre("Hip-Hop/Rap", "hip hop rap hits terpopuler", Color(0xFF3F7EDB), Color(0xFF6FA0E8)),
    Genre("Dance", "dance hits terpopuler", Color(0xFF12B36A), Color(0xFF3FD08C)),
    Genre("Charts", "top hits dunia terpopuler", Color(0xFF9AA400), Color(0xFFC2CC2A)),
)

/** Shelves of community playlists on the Playlist tab. */
data class PlaylistCategory(val name: String, val query: String)

val PLAYLIST_CATEGORIES = listOf(
    PlaylistCategory("Playlist Populer", "playlist lagu populer indonesia"),
    PlaylistCategory("Playlist Sedih", "playlist lagu sedih galau"),
    PlaylistCategory("Playlist Ceria", "playlist lagu ceria bahagia"),
    PlaylistCategory("Playlist K-Pop", "playlist kpop hits"),
    PlaylistCategory("Playlist Barat", "playlist lagu barat populer"),
    PlaylistCategory("Playlist Dangdut", "playlist dangdut koplo"),
    PlaylistCategory("Playlist Akustik", "playlist akustik santai"),
    PlaylistCategory("Playlist Rock", "playlist rock indonesia"),
)

/** Shelves of radio stations on the Radio tab. */
data class RadioCategory(val name: String, val tag: String)

val RADIO_CATEGORIES = listOf(
    RadioCategory("Radio Pop", "pop"),
    RadioCategory("Radio Dangdut", "dangdut"),
    RadioCategory("Radio Rock", "rock"),
    RadioCategory("Radio Jazz", "jazz"),
    RadioCategory("Radio Klasik", "classical"),
    RadioCategory("Radio Religi", "religious"),
    RadioCategory("Radio Berita", "news"),
    RadioCategory("Radio Dance", "dance"),
)

/** Quick filters on the Video tab. A null query shows the popular feed. */
data class VideoChip(val label: String, val query: String?)

val VIDEO_CHIPS = listOf(
    VideoChip("Semua", null),
    VideoChip("Musik", "video musik terbaru"),
    VideoChip("Gaming", "gameplay game terbaru"),
    VideoChip("Vlog", "vlog harian indonesia"),
    VideoChip("Komedi", "video lucu komedi indonesia"),
    VideoChip("Berita", "berita terbaru hari ini"),
    VideoChip("Olahraga", "highlight olahraga terbaru"),
    VideoChip("Teknologi", "review teknologi gadget"),
    VideoChip("Masak", "resep masakan simple"),
    VideoChip("Edukasi", "video edukasi sains"),
)

/**
 * Random topics used to keep filling the "Video populer" feed with videos
 * from ordinary channels, so results are not limited to the same artists.
 */
val VIDEO_TOPICS = listOf(
    "video populer hari ini",
    "trending indonesia terbaru",
    "vlog harian indonesia",
    "gameplay mobile legends",
    "reaksi video lucu",
    "prank teman",
    "mukbang indonesia",
    "masak resep simple",
    "review hp terbaru",
    "tutorial editing video",
    "berita terbaru hari ini",
    "stand up comedy indonesia",
    "highlight sepak bola",
    "edukasi sains singkat",
    "hewan lucu",
    "traveling indonesia",
    "konser musik live",
    "dance challenge",
    "unboxing barang unik",
    "podcast indonesia",
    "motivasi hidup singkat",
    "kisah inspiratif",
    "eksperimen sains",
    "diy kerajinan tangan",
)
