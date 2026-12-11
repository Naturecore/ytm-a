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
 * The interface stays the same so more tiers (NewPipe, HLS…) can plug in without touching the player.
 */
class StreamResolver(private val http: OkHttpClient, private val innerTube: InnerTube) {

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
        val master = resolve(videoId).hlsManifestUrl ?: throw IOException("no HLS for $videoId")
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

    /** From the cache if the URL is valid for at least 5 more minutes; [fresh] skips the cache (e.g. after a 403). */
    suspend fun resolve(videoId: String, fresh: Boolean = false): AudioStream {
        if (!fresh) cache[videoId]?.takeIf { it.expiresAt - System.currentTimeMillis() > 5 * 60_000 }?.let { return it }
        val visitor = innerTube.visitorData()
        val stream = try {
            fetch(videoId, visitor, VISIONOS, preferOpus = true)
        } catch (e: PlaybackRefused) {
            Log.w(TAG, "VISIONOS refused $videoId (${e.status}), trying IOS_PRODUCER")
            fetch(videoId, visitor, IOS_PRODUCER, preferOpus = false)
        }
        cache[videoId] = stream
        stream.loudnessDb?.let { loudness[videoId] = it; onLoudness?.invoke(videoId) }
        return stream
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
        private val URI_ATTR = Regex("URI=\"([^\"]+)\"")

        /** Reads a system property only to force HLS while testing (`debug.ytma.hls`); on error treat it as unset. */
        @SuppressLint("PrivateApi")
        private fun debugProp(key: String): String? = runCatching {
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
