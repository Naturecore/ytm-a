package com.ytma.app.lyrics

import com.ytma.app.innertube.InnerTube
import com.ytma.app.innertube.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.math.abs

/** One lyric line with its timestamp (ms). */
data class LyricLine(val timeMs: Long, val text: String)

/** Lyrics: synced ([lines] with timestamps) or plain ([plain]). [source] for attribution. */
data class Lyrics(val lines: List<LyricLine>, val plain: String?, val source: String) {
    val synced: Boolean get() = lines.isNotEmpty()
}

/** What is needed to look up lyrics. */
data class LyricsQuery(val videoId: String, val title: String, val artist: String, val album: String?, val durationSec: Int?)

/**
 * Finds lyrics: LRCLib first (synced, if enabled in Settings), otherwise YouTube Music's plain lyrics.
 * Results (including "no lyrics") are remembered for the session so reopening needs no network.
 */
class LyricsRepository(
    private val http: OkHttpClient,
    private val innerTube: InnerTube,
    /** Whether to use LRCLib (user setting). */
    private val useLrclib: () -> Boolean,
) {
    private val memo = object : LinkedHashMap<String, Lyrics?>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Lyrics?>?) = size > 30
    }

    suspend fun get(q: LyricsQuery): Lyrics? {
        synchronized(memo) { if (memo.containsKey(q.videoId)) return memo[q.videoId] }
        var failure: Exception? = null
        /** A failing source must not block the other; cancellation still propagates. */
        suspend fun <T> attempt(block: suspend () -> T?): T? = try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = e
            null
        }
        val found = (if (useLrclib()) attempt { lrclib(q) } else null)
            ?: attempt { innerTube.lyrics(q.videoId)?.let { Lyrics(emptyList(), it.text, it.source ?: "YouTube Music") } }
        // Remember only answered lookups: offline, ask again next time (online), and report an error instead of "no lyrics".
        if (found == null) failure?.let { throw it }
        synchronized(memo) { memo[q.videoId] = found }
        return found
    }

    /**
     * `api/search` by title + artist (more reliable than `api/get`, which needs an exact album and duration match),
     * then pick the synced result with the closest duration (dropped if off by more than 5 seconds).
     */
    private suspend fun lrclib(q: LyricsQuery): Lyrics? = withContext(Dispatchers.IO) {
        val url = "https://lrclib.net/api/search".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", q.title)
            .addQueryParameter("artist_name", q.artist.substringBefore(",").substringBefore(" & ").trim())
            .build()
        // The app's generic User-Agent, nothing about the user.
        val req = Request.Builder().url(url).header("User-Agent", "YTM-A (personal music player)").build()
        val body = http.newCall(req).execute().use { if (it.isSuccessful) it.body!!.string() else return@withContext null }
        val results = (json.parseToJsonElement(body) as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        val best = results
            .filter { (it["syncedLyrics"]?.jsonPrimitive?.contentOrNullSafe()).isNullOrBlank().not() }
            .minByOrNull { r -> q.durationSec?.let { d -> abs((r["duration"]?.jsonPrimitive?.doubleOrNull ?: 0.0) - d) } ?: 0.0 }
            ?.takeIf { r -> q.durationSec == null || abs((r["duration"]?.jsonPrimitive?.doubleOrNull ?: 0.0) - q.durationSec) <= 5 }
            ?: return@withContext null
        val lines = parseLrc(best["syncedLyrics"]!!.jsonPrimitive.content)
        if (lines.isEmpty()) null else Lyrics(lines, null, "LRCLib")
    }

    companion object {
        private val TAG = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]""")

        /** Parse LRC: a line may carry several `[mm:ss.xx]` stamps; tag lines like `[ar:…]` are skipped. */
        fun parseLrc(text: String): List<LyricLine> = text.lineSequence().flatMap { raw ->
            val tags = TAG.findAll(raw).toList()
            if (tags.isEmpty()) return@flatMap emptySequence()
            val words = raw.substring(tags.last().range.last + 1).trim()
            tags.asSequence().map { m ->
                val (mm, ss, frac) = m.destructured
                val ms = when (frac.length) { 0 -> 0L; 1 -> frac.toLong() * 100; 2 -> frac.toLong() * 10; else -> frac.take(3).toLong() }
                LyricLine(mm.toLong() * 60_000 + ss.toLong() * 1000 + ms, words)
            }
        }.sortedBy { it.timeMs }.toList()

        private fun kotlinx.serialization.json.JsonPrimitive.contentOrNullSafe(): String? = if (isString) content else null
    }
}
