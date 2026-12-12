package com.ytma.app.playback

import android.util.Log
import androidx.media3.common.Player
import com.ytma.app.innertube.InnerTube
import com.ytma.app.stream.JsSolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.security.SecureRandom

/**
 * Puts what is played into the account's YouTube Music history, the way music.youtube.com does
 * (and ytm-rs, `ytm::report_play`): once a song starts, the signed-in web player response gives a
 * stats URL that is pinged once, then listening time is reported 10, 20 and 30 s in and every
 * 40 s after, with a last report when the song ends or is left. Time paused does not count.
 *
 * Streams come from other clients; the player request here only fetches those stats URLs.
 * All calls run on the main thread's scope (the player is read there).
 */
class PlayReporter(
    private val innerTube: InnerTube,
    private val solver: JsSolver,
    private val scope: CoroutineScope,
    private val enabled: () -> Boolean,
) {
    private class Stats(val watchtimeUrl: String?, val cpn: String, val flushAt: List<Long>, val flushEvery: Long)

    private var job: Job? = null

    /** A song started (or the queue changed): finish reporting the last one and start on the current one. */
    fun onItem(player: Player) {
        job?.cancel()
        val id = player.currentMediaItem?.mediaId ?: return
        if (!enabled() || !innerTube.signedIn) return
        job = scope.launch { report(player, id) }
    }

    private suspend fun report(player: Player, id: String) {
        // Report once it actually plays, as the web player does.
        while (!(player.isPlaying && player.currentMediaItem?.mediaId == id)) delay(500)
        val stats = try {
            start(id)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.w(TAG, "couldn't report play of $id: $e")
            return
        }
        Log.i(TAG, "reported play of $id")
        var played = 0.0
        var from = player.currentPosition / 1000.0
        var to = from
        var next = 0
        var dueAt = stats.flushAt.getOrNull(0)?.toDouble() ?: stats.flushEvery.toDouble()
        try {
            while (player.currentMediaItem?.mediaId == id) {
                delay(1000)
                if (player.currentMediaItem?.mediaId != id) break
                to = player.currentPosition / 1000.0
                if (player.isPlaying) played += 1.0
                if (played >= dueAt) {
                    watchtime(stats, from, to, played, last = false)
                    from = to
                    next++
                    dueAt = stats.flushAt.getOrNull(next)?.toDouble() ?: (dueAt + stats.flushEvery)
                }
            }
        } finally {
            withContext(NonCancellable) { watchtime(stats, from, to, played, last = true) }
        }
    }

    private suspend fun start(id: String): Stats {
        // Without the current player's signatureTimestamp YouTube leaves the stats URLs out.
        val sts = runCatching { solver.player().sts }.getOrNull()
        val resp = innerTube.call("player", buildJsonObject {
            put("videoId", id)
            if (sts != null) putJsonObject("playbackContext") {
                putJsonObject("contentPlaybackContext") { put("signatureTimestamp", sts) }
            }
            put("contentCheckOk", true)
            put("racyCheckOk", true)
        }, hl = "en", gl = "US")
        val tracking = resp.obj("playbackTracking")
        val playback = tracking?.obj("videostatsPlaybackUrl")?.str("baseUrl")
            ?: throw IllegalStateException("no stats URL (${resp.obj("playabilityStatus")?.str("status")})")
        val cpn = cpn()
        innerTube.statsPing(playback, listOf("ver" to "2", "c" to "WEB_REMIX", "cpn" to cpn))
        return Stats(
            watchtimeUrl = tracking.obj("videostatsWatchtimeUrl")?.str("baseUrl"),
            cpn = cpn,
            flushAt = (tracking["videostatsScheduledFlushWalltimeSeconds"] as? kotlinx.serialization.json.JsonArray)
                ?.mapNotNull { it.jsonPrimitive.longOrNull }.orEmpty(),
            flushEvery = tracking["videostatsDefaultFlushIntervalSeconds"]?.jsonPrimitive?.longOrNull?.takeIf { it > 0 } ?: 40,
        )
    }

    /** Reports the stretch [from]..[to] (seconds into the song) after [elapsed] seconds of listening. */
    private suspend fun watchtime(s: Stats, from: Double, to: Double, elapsed: Double, last: Boolean) {
        val url = s.watchtimeUrl ?: return
        val f = { x: Double -> "%.3f".format(java.util.Locale.US, x) }
        val params = mutableListOf(
            "ver" to "2", "c" to "WEB_REMIX", "cpn" to s.cpn,
            "cmt" to f(to), "st" to f(from), "et" to f(to), "rt" to f(elapsed),
            "state" to if (last) "paused" else "playing",
        )
        if (last) params += "final" to "1"
        runCatching { innerTube.statsPing(url, params) }.onFailure { Log.w(TAG, "watchtime report failed: $it") }
    }

    private fun JsonElement.obj(key: String) = (this as? kotlinx.serialization.json.JsonObject)?.get(key)?.let { it as? kotlinx.serialization.json.JsonObject }
    private fun JsonElement.str(key: String) = (this as? kotlinx.serialization.json.JsonObject)?.get(key)?.jsonPrimitive?.content

    companion object {
        private const val TAG = "PlayReporter"
        private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        private val random = SecureRandom()

        /** A client playback nonce: 16 characters from the web player's alphabet. */
        fun cpn(): String = buildString { repeat(16) { append(ALPHABET[random.nextInt(64)]) } }
    }
}
