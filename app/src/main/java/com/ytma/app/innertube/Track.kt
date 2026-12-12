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

/** A Home tile: a song (plays now), an album/playlist (opens its page) or an artist (opens theirs). */
sealed interface Card {
    data class Song(val track: Track) : Card
    data class Open(val collection: Collection) : Card
    data class Artist(val ref: ArtistRef, val thumbnailUrl: String?) : Card
}

/** Search results: matching artists and albums first, then songs. */
data class SearchResults(val artists: List<Card.Artist>, val albums: List<Collection>, val songs: List<Track>)

/** One of the account's own playlists, as a place to add songs ([id] without the "VL" prefix). */
data class PlaylistTarget(val id: String, val title: String)

/** One of the account's past searches; [forgetToken] removes it from the account's search history. */
data class RecentSearch(val text: String, val forgetToken: String?)

/** An artist channel (`UC…`) and the name it was shown with. */
data class ArtistRef(val browseId: String, val name: String)

/** Where a song belongs: its (first) artist and its album, as YouTube Music links them. */
data class SongLinks(val artist: ArtistRef?, val album: Collection?)

/** An artist page: name, photo, a short bio and its shelves (top songs, albums, singles, videos…). */
data class ArtistPage(
    val ref: ArtistRef,
    val name: String,
    val thumbnailUrl: String?,
    val description: String?,
    val shelves: List<Shelf>,
)

/** A Home row. [rows] are tracks shown as rows (Quick picks); otherwise a horizontally scrolling row of cards. */
data class Shelf(val title: String, val rows: List<Track>, val cards: List<Card>)

/** An album/playlist detail page. */
data class CollectionPage(
    val collection: Collection,
    val title: String,
    val subtitle: String,
    val thumbnailUrl: String?,
    val tracks: List<Track>,
    /** Albums: the album's (first) artist, so the page can link to them. */
    val artist: ArtistRef? = null,
    /** The byline under the title, artists for an album or the owner for a playlist. */
    val byline: String = "",
    /** "Album · 2026 · 12 songs · 45 minutes": the page's facts, in one muted line. */
    val meta: String = "",
)

/** YouTube Music's unsynced lyrics, with the source line (e.g. "Source: Musixmatch"). */
data class PlainLyrics(val text: String, val source: String?)
