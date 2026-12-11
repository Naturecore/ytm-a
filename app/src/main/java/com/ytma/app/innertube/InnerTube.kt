package com.ytma.app.innertube

import android.util.Log
import com.ytma.app.auth.AuthRepository
import com.ytma.app.auth.NotSignedIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.TimeZone

data class AccountInfo(val name: String, val handle: String?, val photoUrl: String?)

/**
 * YouTube Music's web API (client `WEB_REMIX`), exactly as music.youtube.com calls it.
 * With a login session every request is signed (cookie + SAPISIDHASH); cookies Google returns are merged back.
 */
class InnerTube(private val http: OkHttpClient, private val auth: AuthRepository? = null) {

    /** Client version and anonymous visitor ID read from the music.youtube.com page, refreshed every few hours. */
    data class WebConfig(val version: String, val visitorData: String, val fetchedAt: Long)

    private val mutex = Mutex()
    @Volatile private var web: WebConfig? = null

    suspend fun webConfig(fresh: Boolean = false): WebConfig = mutex.withLock {
        val cached = web
        if (!fresh && cached != null && System.currentTimeMillis() - cached.fetchedAt < REFRESH_MS) return cached
        val loaded = withContext(Dispatchers.IO) { fetchWebConfig() }
        web = loaded
        loaded
    }

    /** Anonymous visitor ID: used for playback requests, so audio streams are not tied to the account. */
    suspend fun visitorData(): String = webConfig().visitorData

    private fun fetchWebConfig(): WebConfig {
        val req = Request.Builder().url(ORIGIN)
            .header("User-Agent", WEB_UA)
            .header("Cookie", CONSENT)
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("music.youtube.com returned HTTP ${resp.code}")
            val fromCookie = resp.headers("Set-Cookie").firstNotNullOfOrNull {
                it.substringAfter("__Secure-YEC=", "").substringBefore(';').ifEmpty { null }
            }
            val html = resp.body!!.string()
            val visitor = fromCookie ?: html.between("\"VISITOR_DATA\":\"", "\"")
                ?: throw IOException("visitor ID not found on the page")
            val version = html.between("\"INNERTUBE_CLIENT_VERSION\":\"", "\"") ?: FALLBACK_VERSION
            Log.i(TAG, "music.youtube.com client $version")
            return WebConfig(version, visitor, System.currentTimeMillis())
        }
    }

    /** Calls `youtubei/v1/<endpoint>` with the WEB_REMIX context, signed with the login session if there is one. */
    suspend fun call(endpoint: String, body: JsonObject, query: String = ""): JsonElement {
        val web = webConfig()
        val session = auth?.session
        val visitor = session?.visitorData ?: web.visitorData
        val tz = TimeZone.getDefault()
        val payload = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "WEB_REMIX")
                    put("clientVersion", web.version)
                    put("platform", "DESKTOP")
                    put("originalUrl", ORIGIN)
                    put("visitorData", visitor)
                    put("hl", "vi")
                    put("gl", "VN")
                    put("timeZone", tz.id)
                    put("utcOffsetMinutes", tz.getOffset(System.currentTimeMillis()) / 60_000)
                }
            }
            for ((k, v) in body) put(k, v)
        }
        val req = Request.Builder()
            .url("$ORIGIN/youtubei/v1/$endpoint?prettyPrint=false$query")
            .header("User-Agent", WEB_UA)
            .header("Origin", ORIGIN)
            .header("X-Origin", ORIGIN)
            .header("Referer", ORIGIN)
            .header("X-YouTube-Client-Name", "67")
            .header("X-YouTube-Client-Version", web.version)
            .header("X-Goog-Visitor-Id", visitor)
            .apply {
                if (session == null) {
                    header("Cookie", CONSENT)
                } else {
                    header("Cookie", session.cookie)
                    session.authorization(ORIGIN)?.let { header("Authorization", it) }
                    header("X-Goog-AuthUser", session.sessionIndex.toString())
                    session.pageId?.let { header("X-Goog-PageId", it) }
                }
            }
            .post(payload.toString().toRequestBody(JSON_TYPE))
            .build()
        return withContext(Dispatchers.IO) {
            http.newCall(req).execute().use { resp ->
                if (session != null) auth?.keep(session, resp.headers("Set-Cookie"))
                if (session != null && resp.code == 401) throw NotSignedIn()
                if (!resp.isSuccessful) throw IOException("$endpoint: HTTP ${resp.code}")
                json.parseToJsonElement(resp.body!!.string())
            }
        }
    }

    suspend fun searchSongs(query: String): List<Track> {
        val resp = call("search", buildJsonObject {
            put("query", query)
            put("params", SONGS_FILTER)
        })
        return resp.collect("musicResponsiveListItemRenderer").mapNotNull(Parsers::listItem).distinctBy { it.videoId }
    }

    /** The personalised Home page: the first page and up to [pages] more. */
    suspend fun home(pages: Int = 3): List<Shelf> {
        var resp = call("browse", buildJsonObject { put("browseId", "FEmusic_home") })
        val shelves = resp.collect("musicCarouselShelfRenderer").mapNotNull(Parsers::shelf).toMutableList()
        repeat(pages) {
            val token = resp.collect("sectionListRenderer").firstNotNullOfOrNull {
                it.at("continuations", 0, "nextContinuationData", "continuation").str
            } ?: return shelves
            resp = call("browse", buildJsonObject { put("continuation", token) })
            // Later pages still carry the old `contents`: read only `continuationContents` to avoid duplicates.
            val cont = resp.at("continuationContents", "sectionListContinuation") ?: return shelves
            shelves += cont.collect("musicCarouselShelfRenderer").mapNotNull(Parsers::shelf)
            resp = buildJsonObject { put("sectionListRenderer", cont) }
        }
        return shelves
    }

    /** The "Liked songs" list (playlist LM). */
    suspend fun likedSongs(maxPages: Int = 20): List<Track> =
        trackList(call("browse", buildJsonObject { put("browseId", "FEmusic_liked_videos") }), maxPages)

    suspend fun libraryPlaylists(): List<Collection> = libraryGrid("FEmusic_liked_playlists")
    suspend fun libraryAlbums(): List<Collection> = libraryGrid("FEmusic_liked_albums")

    private suspend fun libraryGrid(browseId: String): List<Collection> =
        call("browse", buildJsonObject { put("browseId", browseId) })
            .collect("musicTwoRowItemRenderer")
            .mapNotNull { (Parsers.twoRow(it) as? Card.Open)?.collection }
            .distinctBy { it.browseId }

    /** An album or playlist page: title, artwork and every track (following continuations, at most [maxPages]). */
    suspend fun collectionPage(c: Collection, maxPages: Int = 20): CollectionPage {
        val resp = call("browse", buildJsonObject { put("browseId", c.browseId) })
        val header = resp.collect("musicResponsiveHeaderRenderer").firstOrNull()
            ?: resp.collect("musicDetailHeaderRenderer").firstOrNull()
        val title = header.at("title").runsText() ?: c.title
        val subtitle = listOfNotNull(
            header.at("straplineTextOne").runsText(),
            header.at("subtitle").runsText(),
            header.at("secondSubtitle").runsText(),
        ).filter { it.isNotBlank() }.joinToString(" • ").ifEmpty { c.subtitle }
        val thumb = header?.collect("thumbnails")?.firstOrNull()?.arr?.lastOrNull().at("url").str
            ?.let { sizedThumb(it, 544) } ?: c.thumbnailUrl
        var tracks = trackList(resp, maxPages)
        if (c.kind == Collection.Kind.ALBUM) {
            // Album page rows have no artist or artwork of their own: take them from the page header.
            val artists = header.at("straplineTextOne").runsText().orEmpty()
            tracks = tracks.map {
                it.copy(
                    artists = it.artists.ifBlank { artists },
                    album = title,
                    thumbnailUrl = it.thumbnailUrl ?: thumb?.let { u -> sizedThumb(u) },
                )
            }
        }
        return CollectionPage(c, title, subtitle, thumb, tracks)
    }

    /** Radio from a track (like YouTube Music's "Start radio"): songs only, videos dropped. */
    suspend fun radio(videoId: String): List<Track> {
        val resp = call("next", buildJsonObject {
            put("videoId", videoId)
            put("playlistId", "RDAMVM$videoId")
            put("params", "wAEB8gECeAE%3D")
            put("enablePersistentPlaylistPanel", true)
            put("isAudioOnly", true)
            put("tunerSettingValue", "AUTOMIX_SETTING_NORMAL")
        })
        return resp.collect("playlistPanelVideoRenderer").mapNotNull(Parsers::panelItem).distinctBy { it.videoId }
    }

    /**
     * YouTube Music's lyrics (usually unsynced): the "Lyrics" tab of the `next` page points to
     * an `MPLYt…` page holding a `musicDescriptionShelfRenderer`. Returns null if the track has none.
     */
    suspend fun lyrics(videoId: String): PlainLyrics? {
        val next = call("next", buildJsonObject {
            put("videoId", videoId)
            put("playlistId", "RDAMVM$videoId")
            put("isAudioOnly", true)
            put("enablePersistentPlaylistPanel", true)
        })
        val browseId = next.collect("browseId").mapNotNull { it.str }.firstOrNull { it.startsWith("MPLYt") } ?: return null
        val shelf = call("browse", buildJsonObject { put("browseId", browseId) })
            .collect("musicDescriptionShelfRenderer").firstOrNull() ?: return null
        val text = shelf.at("description").runsText()?.trim().orEmpty()
        if (text.isEmpty()) return null
        return PlainLyrics(text, shelf.at("footer").runsText()?.trim())
    }

    /** Tracks on the current page, then follow the token of the track shelf itself. */
    private suspend fun trackList(first: JsonElement, maxPages: Int): List<Track> {
        val out = mutableListOf<Track>()
        var resp = first
        for (page in 0 until maxPages) {
            out += resp.collect("musicResponsiveListItemRenderer").mapNotNull(Parsers::listItem)
            val token = Parsers.trackListToken(resp) ?: break
            resp = call("browse", buildJsonObject { put("continuation", token) })
        }
        return out.distinctBy { it.videoId }
    }

    /** Name and avatar of the signed-in account. */
    suspend fun accountInfo(): AccountInfo? {
        val header = call("account/account_menu", buildJsonObject {}).collect("activeAccountHeaderRenderer").firstOrNull()
            ?: return null
        val name = header.at("accountName").runsText() ?: return null
        val handle = header.at("channelHandle").runsText()
        val photo = header.at("accountPhoto", "thumbnails").arr.lastOrNull().at("url").str
        return AccountInfo(name, handle, photo)
    }

    companion object {
        private const val TAG = "InnerTube"
        const val ORIGIN = "https://music.youtube.com"
        const val WEB_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"
        /** Default cookie consent (personalisation declined), so we are not redirected to the consent page. */
        private const val CONSENT = "SOCS=CAISAiAD"
        private const val FALLBACK_VERSION = "1.20261006.10.00"
        private const val SONGS_FILTER = "EgWKAQIIAWoQEAMQBBAJEAoQBRAREBAQFQ%3D%3D"
        private const val REFRESH_MS = 6 * 60 * 60 * 1000L
        private val JSON_TYPE = "application/json".toMediaType()

        /** lh3/yt3 artwork takes a `=wN-hN` suffix: request the displayed size to save RAM and bandwidth. */
        fun sizedThumb(url: String, px: Int = 226): String =
            if ("googleusercontent.com" in url || "ggpht.com" in url) url.substringBefore('=') + "=w$px-h$px-l90-rj" else url
    }
}

internal fun String.between(start: String, end: String): String? {
    val i = indexOf(start).takeIf { it >= 0 } ?: return null
    val from = i + start.length
    val j = indexOf(end, from).takeIf { it >= 0 } ?: return null
    return substring(from, j)
}
