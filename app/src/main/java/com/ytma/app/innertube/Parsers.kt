package com.ytma.app.innertube

import kotlinx.serialization.json.JsonElement

/**
 * Reads InnerTube renderers into models. Deliberately loose (collects by renderer name at any depth)
 * to survive YouTube changing page layouts without changing the renderers themselves.
 */
internal object Parsers {
    private val DURATION = Regex("""\d{1,2}(:\d{2}){1,2}""")
    /** "14 Tr lượt phát", "1.2M plays", "3 N lượt xem"… */
    private val COUNT = Regex("""^\d.*(lượt phát|lượt xem|plays|views)$""", RegexOption.IGNORE_CASE)
    private val LABELS = setOf("Song", "Bài hát", "Video", "Single", "Đĩa đơn", "Album", "EP")

    /** A `musicResponsiveListItemRenderer` row: search results, Quick picks, playlists, albums. */
    fun listItem(r: JsonElement): Track? {
        val cols = r.at("flexColumns").arr.map { it.at("musicResponsiveListItemFlexColumnRenderer", "text") }
        val titleCol = cols.getOrNull(0) ?: return null
        val title = titleCol.runsText() ?: return null
        val videoId = r.at("playlistItemData", "videoId").str
            ?: titleCol.at("runs").arr.firstNotNullOfOrNull { it.at("navigationEndpoint", "watchEndpoint", "videoId").str }
            ?: return null

        // Column 2: search "Artist • Album • 3:22", Home "Artist • 14M plays", playlist just "Artist".
        val parts = cols.getOrNull(1)?.runsText().orEmpty().split(" • ").map { it.trim() }
            .filter { it.isNotEmpty() && it !in LABELS && !COUNT.matches(it) }
        val inlineDuration = parts.lastOrNull()?.takeIf { DURATION.matches(it) }
        val rest = if (inlineDuration != null) parts.dropLast(1) else parts
        val artists = rest.firstOrNull().orEmpty()
        // Column 3 is the album in playlists; on album pages it is the play count, so filter it.
        val album = rest.getOrNull(1) ?: cols.getOrNull(2)?.runsText()?.takeIf { it.isNotBlank() && !COUNT.matches(it) }
        val duration = inlineDuration
            ?: r.at("fixedColumns", 0, "musicResponsiveListItemFixedColumnRenderer", "text").runsText()?.takeIf { DURATION.matches(it) }
        val thumb = r.at("thumbnail", "musicThumbnailRenderer", "thumbnail", "thumbnails").arr.lastOrNull().at("url").str
        return Track(videoId, title, artists, album, duration, thumb?.let { InnerTube.sizedThumb(it) })
    }

    /** A `musicTwoRowItemRenderer` card: album, playlist, or a song shown as a card. Artists: skipped (no artist page yet). */
    fun twoRow(r: JsonElement): Card? {
        val title = r.at("title").runsText() ?: return null
        val subtitle = r.at("subtitle").runsText().orEmpty()
        val thumb = r.at("thumbnailRenderer", "musicThumbnailRenderer", "thumbnail", "thumbnails").arr.lastOrNull().at("url").str
            ?.let { InnerTube.sizedThumb(it, 400) }
        val nav = r.at("navigationEndpoint")
        nav.at("watchEndpoint", "videoId").str?.let { id ->
            // Subtitle like "Song • Artist" or "Artist • 1.2M views": drop the type label and counts.
            val artists = subtitle.split(" • ").map { it.trim() }.firstOrNull { it.isNotEmpty() && it !in LABELS && !COUNT.matches(it) }.orEmpty()
            return Card.Song(Track(id, title, artists, null, null, thumb))
        }
        nav.at("watchPlaylistEndpoint", "playlistId").str?.let { id ->
            return Card.Open(Collection(Collection.Kind.PLAYLIST, "VL$id", title, subtitle, thumb))
        }
        val browseId = nav.at("browseEndpoint", "browseId").str ?: return null
        val kind = when (pageType(nav)) {
            "MUSIC_PAGE_TYPE_ALBUM", "MUSIC_PAGE_TYPE_AUDIOBOOK" -> Collection.Kind.ALBUM
            "MUSIC_PAGE_TYPE_PLAYLIST" -> Collection.Kind.PLAYLIST
            else -> return null
        }
        return Card.Open(Collection(kind, browseId, title, subtitle, thumb))
    }

    fun shelf(s: JsonElement): Shelf? {
        val title = s.at("header", "musicCarouselShelfBasicHeaderRenderer", "title").runsText() ?: return null
        val items = s.at("contents").arr
        val rows = items.mapNotNull { it.at("musicResponsiveListItemRenderer")?.let(::listItem) }
        val cards = items.mapNotNull { it.at("musicTwoRowItemRenderer")?.let(::twoRow) }
        return Shelf(title, rows, cards).takeIf { rows.isNotEmpty() || cards.isNotEmpty() }
    }

    /** An item of the radio queue (`next`): byline "Artist • Album • Year". */
    fun panelItem(r: JsonElement): Track? {
        val id = r.at("videoId").str ?: return null
        val title = r.at("title").runsText() ?: return null
        val runs = r.at("longBylineText", "runs").arr
        val artists = runs.takeWhile { it.at("text").str?.trim() != "•" }.mapNotNull { it.at("text").str }.joinToString("").trim()
        val album = runs.firstOrNull { pageType(it.at("navigationEndpoint")) == "MUSIC_PAGE_TYPE_ALBUM" }?.at("text").str
        val thumb = r.at("thumbnail", "thumbnails").arr.lastOrNull().at("url").str
        return Track(id, title, artists, album, r.at("lengthText").runsText(), thumb?.let { InnerTube.sizedThumb(it) })
    }

    fun pageType(nav: JsonElement?): String? =
        nav.at("browseEndpoint", "browseEndpointContextSupportedConfigs", "browseEndpointContextMusicConfig", "pageType").str

    /**
     * Continuation token of a track list: only from the track shelf itself
     * (the sectionList token leads to "related playlists", not more tracks).
     */
    fun trackListToken(resp: JsonElement): String? =
        resp.collect("continuationItemRenderer").firstNotNullOfOrNull { it.at("continuationEndpoint", "continuationCommand", "token").str }
            ?: listOf("musicPlaylistShelfRenderer", "musicPlaylistShelfContinuation", "musicShelfRenderer", "musicShelfContinuation")
                .flatMap { resp.collect(it) }
                .firstNotNullOfOrNull { it.at("continuations", 0, "nextContinuationData", "continuation").str }
}
