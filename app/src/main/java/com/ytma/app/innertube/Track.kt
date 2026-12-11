package com.ytma.app.innertube

data class Track(
    val videoId: String,
    val title: String,
    val artists: String,
    val album: String?,
    val durationText: String?,
    val thumbnailUrl: String?,
) {
    /** Artwork at [px] (lh3/yt3 images resize via a URL suffix). */
    fun artwork(px: Int): String? = thumbnailUrl?.let { InnerTube.sizedThumb(it, px) }
}

/** An album or playlist: opens into a track list page. */
data class Collection(
    val kind: Kind,
    /** `MPREb_…` for albums, `VL…` for playlists. */
    val browseId: String,
    val title: String,
    val subtitle: String,
    val thumbnailUrl: String?,
) {
    enum class Kind { ALBUM, PLAYLIST }
}

/** A Home tile: a song (plays now) or an album/playlist (opens its page). */
sealed interface Card {
    data class Song(val track: Track) : Card
    data class Open(val collection: Collection) : Card
}

/** A Home row. [rows] are tracks shown as rows (Quick picks); otherwise a horizontally scrolling row of cards. */
data class Shelf(val title: String, val rows: List<Track>, val cards: List<Card>)

/** An album/playlist detail page. */
data class CollectionPage(
    val collection: Collection,
    val title: String,
    val subtitle: String,
    val thumbnailUrl: String?,
    val tracks: List<Track>,
)

/** YouTube Music's unsynced lyrics, with the source line (e.g. "Source: Musixmatch"). */
data class PlainLyrics(val text: String, val source: String?)
