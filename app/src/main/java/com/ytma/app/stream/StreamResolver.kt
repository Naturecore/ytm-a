package com.ytma.app.stream

import android.annotation.SuppressLint
import android.util.Log
import com.ytma.app.innertube.InnerTube
import com.ytma.app.innertube.arr
import com.ytma.app.innertube.at
import com.ytma.app.innertube.double
import com.ytma.app.innertube.json
import com.ytma.app.innertube.long
import com.ytma.app.innertube.str
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** A resolved audio stream: a direct googlevideo URL, not ciphered. */
data class AudioStream(
    val videoId: String,
    val url: String,
    val contentLength: Long,
    val itag: Int,
    val mimeType: String,
    /** The User-Agent must match the client that obtained the URL, or googlevideo may refuse it. */
    val userAgent: String,
    /** Loudness relative to YouTube's -14 LUFS reference (dB, positive is louder). Used for normalisation. */
    val loudnessDb: Double?,
    /** When the URL expires (ms epoch), read from the `expire` parameter. */
    val expiresAt: Long,
    /** HLS: used for livestreams, and as a fallback when the network cuts file streams at 1 MiB. */
    val hlsManifestUrl: String?,
    val client: String,
    /** Livestream: no chunked file ([url] is empty), playable only through [hlsManifestUrl]. */
    val live: Boolean = false,
    /** Title, channel and artwork from `videoDetails`: used when only a videoId is known (opening a link). */
    val title: String? = null,
    val author: String? = null,
    val thumbnailUrl: String? = null,
)

class PlaybackRefused(val status: String, reason: String) : IOException("$status: $reason")

/** YouTube returned no audio stream the app can play (not a network error: retrying is pointless). */
class NoAudioStream(videoId: String) : IOException("no playable audio stream for $videoId")

/** The track is a livestream and must play through HLS. PlaybackService catches this and switches the source. */
class LiveStream(val videoId: String) : IOException("$videoId is a livestream")

/**
 * Resolves a `videoId` to an audio URL through InnerTube `/player`.
 *
 * Tier 1: the VISIONOS client returns direct URLs, no signature deciphering or PO token needed
 * (what ytm-rs uses as of December 2026).
 * Tier 2: IOS_PRODUCER, for "Made for Kids" tracks VISIONOS refuses.
 * Before both, with Premium and the "High quality" setting: the signed-in WEB_REMIX player, whose 774 (Opus)
 * and 141 (AAC) streams are ~256 kbps. Its URLs are ciphered, solved by [JsSolver]. This is the one request
 * that carries the account: the others stay anonymous.
 * The interface stays the same so more tiers (NewPipe, HLS…) can plug in without touching the player.
 */
class StreamResolver(
    private val http: OkHttpClient,
    private val innerTube: InnerTube,
    private val solver: JsSolver? = null,
    /** "High quality" setting: with Premium, play the signed-in web player's ~256 kbps stream. */
    private val highQuality: () -> Boolean = { false },
) {

    private data class Client(
        val name: String, val id: String, val version: String, val ua: String,
        val model: String, val os: String, val osVersion: String,
    )

    private val cache = ConcurrentHashMap<String, AudioStream>()

    /**
     * Loudness (YouTube's loudnessDb) per videoId: does not expire like URLs, and is preloaded for
     * downloaded tracks so normalisation still works offline.
     */
    val loudness = ConcurrentHashMap<String, Double>()

    /** videoIds known to be livestreams: when queued they play straight through HLS. */
    val liveIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Called (on the loader thread) whenever a track's loudness becomes known: PlaybackService adjusts the volume. */
    @Volatile var onLoudness: ((videoId: String) -> Unit)? = null

    /**
     * This network cuts file streams at 1 MiB (seen by ytm-rs since 11/2026): from then on every track plays through HLS.
     * `adb shell setprop debug.ytma.hls 1` turns it on for testing.
     */
    @Volatile var preferHls: Boolean = debugProp("debug.ytma.hls") == "1"

    /**
     * URL of the audio-only HLS playlist (AAC-LC itag 234, same quality as itag 140): read the VISIONOS
     * client's master playlist and pick the itag 234 audio rendition, preferring the original (DEFAULT=YES).
     */
    suspend fun hlsAudioPlaylist(videoId: String): String = withContext(Dispatchers.IO) {
        val master = anonymous(videoId).hlsManifestUrl ?: throw IOException("no HLS for $videoId")
        val text = http.newCall(Request.Builder().url(master).header("User-Agent", HLS_UA).build()).execute().use {
            if (!it.isSuccessful) throw IOException("HLS master: HTTP ${it.code}")
            it.body!!.string()
        }
        val audio = text.lineSequence()
            .filter { it.startsWith("#EXT-X-MEDIA:") && "TYPE=AUDIO" in it }
            .filter { "GROUP-ID=\"234\"" in it || "/234/" in it }
            .toList()
        val line = audio.firstOrNull { "DEFAULT=YES" in it } ?: audio.firstOrNull()
            ?: throw IOException("HLS master has no itag 234 audio")
        URI_ATTR.find(line)?.groupValues?.get(1) ?: throw IOException("HLS: missing URI")
    }

    /**
     * Whether the signed-in account has Premium: unknown (null) until the web player first answers, then
     * whether it offered a ~256 kbps stream. Reset on sign-in/out.
     */
    @Volatile var premium: Boolean? = null

    /** videoIds whose web stream googlevideo refused: they play the anonymous stream from now on. */
    private val webRefused: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun refuseWeb(videoId: String) {
        webRefused += videoId
        cache.remove(videoId)
    }

    /** Sign-in or sign-out: what was learned about the previous account no longer holds. */
    fun accountChanged() {
        premium = null
        cache.clear()
        webRefused.clear()
        if (innerTube.signedIn && highQuality()) solver?.warm()
    }

    /** From the cache if the URL is valid for at least 5 more minutes; [fresh] skips the cache (e.g. after a 403). */
    suspend fun resolve(videoId: String, fresh: Boolean = false): AudioStream {
        if (!fresh) cache[videoId]?.takeIf { it.expiresAt - System.currentTimeMillis() > 5 * 60_000 }?.let { return it }
        val stream = webStream(videoId) ?: anonymous(videoId)
        cache[videoId] = stream
        stream.loudnessDb?.let { loudness[videoId] = it; onLoudness?.invoke(videoId) }
        return stream
    }

    /** The anonymous streams (VISIONOS, then IOS_PRODUCER), also the source of HLS. */
    private suspend fun anonymous(videoId: String): AudioStream {
        val visitor = innerTube.visitorData()
        val stream = try {
            fetch(videoId, visitor, VISIONOS, preferOpus = true)
        } catch (e: PlaybackRefused) {
            Log.w(TAG, "VISIONOS refused $videoId (${e.status}), trying IOS_PRODUCER")
            fetch(videoId, visitor, IOS_PRODUCER, preferOpus = false)
        }
        return stream
    }

    /**
     * The signed-in web player's ~256 kbps stream, or null to use the anonymous one: setting off, signed out,
     * no Premium, refused before, or the solver not prepared yet (it warms up in the background meanwhile,
     * so the first songs after an install or a new player version play standard quality at once).
     */
    private suspend fun webStream(videoId: String): AudioStream? {
        val s = solver ?: return null
        if (!highQuality() || !innerTube.signedIn || premium == false || videoId in webRefused || videoId in liveIds) return null
        if (!s.ready) {
            Log.i(TAG, "$videoId: solver not ready yet, standard quality for now")
            s.warm()
            return null
        }
        return try {
            web(videoId, s)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.w(TAG, "high quality stream failed for $videoId ($e); using standard quality")
            null
        }
    }

    private suspend fun web(videoId: String, s: JsSolver): AudioStream? {
        val player = s.player()
        val body = buildJsonObject {
            put("videoId", videoId)
            putJsonObject("playbackContext") {
                putJsonObject("contentPlaybackContext") {
                    put("html5Preference", "HTML5_PREF_WANTS")
                    // Without the player's signature timestamp the web player answers "UNPLAYABLE".
                    put("signatureTimestamp", player.sts)
                }
            }
            put("contentCheckOk", true)
            put("racyCheckOk", true)
        }
        val resp = innerTube.call("player", body, hl = "en", gl = "US")
        val status = resp.at("playabilityStatus", "status").str ?: "UNPLAYABLE"
        if (status != "OK") throw PlaybackRefused(status, resp.at("playabilityStatus", "reason").str ?: "no reason given")
        if ((resp.at("videoDetails", "isLive") as? JsonPrimitive)?.booleanOrNull == true) return null
        val formats = resp.at("streamingData", "adaptiveFormats").arr
        // 774 (Opus) and 141 (AAC-LC) are Premium's ~256 kbps pair; without them the account has no Premium.
        val f = listOf(774, 141).firstNotNullOfOrNull { pickTrack(formats, it) }
        if (f == null) {
            if (premium != false) Log.i(TAG, "account has no Premium: standard quality")
            premium = false
            return null
        }
        if (premium != true) Log.i(TAG, "account has Premium: high quality")
        premium = true
        val itag = f.at("itag").long!!.toInt()
        val length = f.at("contentLength").long ?: throw IOException("web stream $itag has no length")

        // Either a plain URL, or signatureCipher = s=<challenge>&sp=<param>&url=<url>.
        val cipher = f.at("signatureCipher").str?.let { c ->
            "http://x/?$c".toHttpUrlOrNull() ?: throw IOException("unreadable signatureCipher")
        }
        val raw = f.at("url").str ?: cipher?.queryParameter("url") ?: throw IOException("web stream $itag has no URL")
        var url = raw.toHttpUrlOrNull() ?: throw IOException("unreadable stream URL")
        val (n, sig) = s.solve(player, url.queryParameter("n"), cipher?.queryParameter("s"))
        url = url.newBuilder().apply {
            n?.let { setQueryParameter("n", it) }
            sig?.let { addQueryParameter(cipher?.queryParameter("sp") ?: "signature", it) }
        }.build()
        Log.i(TAG, "WEB_REMIX: $videoId itag $itag (${(f.at("averageBitrate").long ?: f.at("bitrate").long ?: 0) / 1000} kbps)")
        return AudioStream(
            videoId = videoId,
            url = url.toString(),
            contentLength = length,
            itag = itag,
            mimeType = f.at("mimeType").str ?: "",
            userAgent = InnerTube.WEB_UA,
            loudnessDb = f.at("loudnessDb").double ?: resp.at("playerConfig", "audioConfig", "loudnessDb").double,
            expiresAt = url.queryParameter("expire")?.toLongOrNull()?.times(1000) ?: (System.currentTimeMillis() + 5 * 60 * 60_000),
            hlsManifestUrl = null,
            client = WEB_CLIENT,
        )
    }

    private fun fetch(videoId: String, visitor: String, c: Client, preferOpus: Boolean): AudioStream {
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", c.name)
                    put("clientVersion", c.version)
                    put("deviceMake", "Apple")
                    put("deviceModel", c.model)
                    put("userAgent", c.ua)
                    put("osName", c.os)
                    put("osVersion", c.osVersion)
                    put("hl", "en")
                    put("gl", "US")
                    put("visitorData", visitor)
                }
            }
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
        }
        val req = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .header("User-Agent", c.ua)
            .header("X-YouTube-Client-Name", c.id)
            .header("X-YouTube-Client-Version", c.version)
            .header("X-Goog-Visitor-Id", visitor)
            .header("Origin", "https://www.youtube.com")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val resp = http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("${c.name} /player: HTTP ${r.code}")
            json.parseToJsonElement(r.body!!.string())
        }

        val status = resp.at("playabilityStatus", "status").str ?: "UNPLAYABLE"
        if (status != "OK") throw PlaybackRefused(status, resp.at("playabilityStatus", "reason").str ?: "no reason given")

        val hls = resp.at("streamingData", "hlsManifestUrl").str
        val title = resp.at("videoDetails", "title").str
        val author = resp.at("videoDetails", "author").str?.removeSuffix(" - Topic")
        val thumb = resp.at("videoDetails", "thumbnail", "thumbnails").arr.lastOrNull().at("url").str
        val isLive = (resp.at("videoDetails", "isLive") as? JsonPrimitive)?.booleanOrNull == true
        if (isLive && hls != null) {
            // Livestream (e.g. 24/7 "stations"): adaptive streams have no length, so they cannot be fetched in chunks.
            Log.i(TAG, "${c.name}: $videoId is a livestream, playing through HLS")
            liveIds += videoId
            return AudioStream(
                videoId, "", -1, 234, "audio/mp4", c.ua, null, System.currentTimeMillis() + 5 * 60 * 60_000, hls, c.name,
                live = true, title = title, author = author, thumbnailUrl = thumb,
            )
        }

        val formats = resp.at("streamingData", "adaptiveFormats").arr
        val itags = if (preferOpus) listOf(251, 140, 139) else listOf(140, 139)
        for (itag in itags) {
            val f = pickTrack(formats, itag) ?: continue
            val url = f.at("url").str ?: continue
            val length = f.at("contentLength").long ?: continue
            Log.i(TAG, "${c.name}: $videoId itag $itag (${(f.at("averageBitrate").long ?: 0) / 1000} kbps)")
            return AudioStream(
                videoId = videoId,
                url = url,
                contentLength = length,
                itag = itag,
                mimeType = f.at("mimeType").str ?: "",
                userAgent = c.ua,
                loudnessDb = f.at("loudnessDb").double,
                expiresAt = url.toHttpUrlOrNull()?.queryParameter("expire")?.toLongOrNull()?.times(1000)
                    ?: (System.currentTimeMillis() + 5 * 60 * 60_000),
                hlsManifestUrl = hls,
                client = c.name,
                title = title,
                author = author,
                thumbnailUrl = thumb,
            )
        }
        Log.w(TAG, "${c.name}: no suitable audio stream for $videoId")
        throw NoAudioStream(videoId)
    }

    /** Dubbed videos list each itag once per language: prefer the original/default track. */
    private fun pickTrack(formats: List<JsonElement>, itag: Int): JsonElement? {
        val same = formats.filter { it.at("itag").long == itag.toLong() }
        return same.firstOrNull { it.at("audioTrack", "audioIsDefault")?.toString() == "true" } ?: same.firstOrNull()
    }

    companion object {
        private const val TAG = "StreamResolver"
        const val WEB_CLIENT = "WEB_REMIX"
        private val URI_ATTR = Regex("URI=\"([^\"]+)\"")

        /** Reads a system property only to force HLS while testing (`debug.ytma.hls`); on error treat it as unset. */
        @SuppressLint("PrivateApi")
        internal fun debugProp(key: String): String? = runCatching {
            Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, key) as String
        }.getOrNull()

        private const val SAFARI_UA =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15"
        /** User-Agent for HLS: must be the UA of the VISIONOS client that requested the manifest. */
        const val HLS_UA = SAFARI_UA
        private const val IOS_PRODUCER_UA =
            "com.google.ios.youtubeproducer/0.147.945 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"

        // Client definitions follow ytm-rs (src/innertube.rs), which follows yt-dlp. Update them together when YouTube changes.
        private val VISIONOS = Client("VISIONOS", "101", "1.02", SAFARI_UA, "RealityDevice17,1", "visionOS", "26.5.23O471")
        private val IOS_PRODUCER = Client("IOS_PRODUCER", "92", "0.147.945", IOS_PRODUCER_UA, "iPhone16,2", "iPhone", "18.3.2.22D82")
    }
}
