package com.ytma.app.playback

import android.content.Intent
import android.os.Bundle
import androidx.core.net.toUri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.ytma.app.YtmApp
import com.ytma.app.stream.LiveStream
import com.ytma.app.stream.StreamResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.math.pow

/**
 * Background playback service. ExoPlayer + MediaSession handle the notification, lock screen, headset buttons,
 * Bluetooth and Android Auto. On top of that:
 * - Autoplay: when the queue runs low, append the radio of the current track.
 * - Networks that cut file streams at 1 MiB: move the queue to HLS.
 * - Network errors: retry with backoff, and retry right away when the network returns.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null
    private val scope = MainScope()
    private lateinit var resolver: StreamResolver
    private var radioJob: Job? = null
    /** The track used as the radio seed, so the same track's radio is not requested twice. */
    private var radioSeed: String? = null
    private var retryJob: Job? = null
    private var retries = 0
    private lateinit var exo: ExoPlayer
    private lateinit var reporter: PlayReporter

    override fun onCreate() {
        super.onCreate()
        val app = application as YtmApp
        resolver = app.resolver

        // ytm://    → the file in chunks, with a disk cache.
        // ytmhls:// → audio HLS playlist URL (resolved on open); HLS https URLs go straight through OkHttp.
        // Read downloaded music first (read-only), then the recent cache, and only then googlevideo.
        val recent = CacheDataSource.Factory()
            .setCache(app.mediaCache)
            .setUpstreamDataSourceFactory(GoogleVideoDataSource.Factory(app.http, resolver))
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        val progressive = CacheDataSource.Factory()
            .setCache(app.downloads.cache)
            .setUpstreamDataSourceFactory(recent)
            .setCacheWriteDataSinkFactory(null)
        val hls = ResolvingDataSource.Factory(OkHttpDataSource.Factory(app.http).setUserAgent(StreamResolver.HLS_UA)) { spec ->
            if (spec.uri.scheme == RoutingDataSource.SCHEME_HLS) {
                Log.i(TAG, "HLS: ${spec.uri.host}")
                spec.withUri(runBlocking { resolver.hlsAudioPlaylist(spec.uri.host!!) }.toUri())
            } else spec
        }

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(RoutingDataSource.Factory(progressive, hls))
                    .setLoadErrorHandlingPolicy(NoRetryWhenBlocked),
            )
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        exo = player
        reporter = PlayReporter(app.innerTube, app.solver, scope) { app.settings.reportHistory.value }
        // Audio only: never fetch video (the HLS master also lists video streams).
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build()

        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                applyVolume(player)
                reporter.onItem(player)
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                    // The user set a new queue: drop any radio still loading for the old one.
                    radioJob?.cancel()
                    radioSeed = null
                }
                maybeExtend(player)
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) retries = 0
            }
            override fun onPlayerError(error: PlaybackException) = handleError(player, error)
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                // "End of track" sleep timer: ExoPlayer paused at the end of the item, so clear that mode.
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM && sleepAtEnd) setSleep(0)
            }
        })

        // Once the current track's loudness is known (when its URL resolves, on the loader thread), adjust the volume.
        resolver.onLoudness = { id -> mainHandler.post { if (player.currentMediaItem?.mediaId == id) applyVolume(player) } }
        scope.launch { app.settings.normalize.state.collect { applyVolume(player) } }

        // Network back while in error: retry now instead of waiting out the backoff.
        scope.launch {
            app.network.online.drop(1).filter { it }.collect {
                if (player.playerError != null) { retryJob?.cancel(); retry(player) }
            }
        }

        session = MediaSession.Builder(this, player)
            .setCallback(Callback())
            .build()
    }

    // ---- Loudness normalisation ----

    private val mainHandler by lazy { android.os.Handler(mainLooper) }
    /** Factor while fading out before a sleep timer stop (1 = normal). */
    private var fade = 1f

    /**
     * loudnessDb > 0 means the track is louder than YouTube's reference: lower it by that many dB. Never
     * raise it (avoids clipping). Turned off in Settings, the volume stays as is.
     */
    private fun applyVolume(player: Player) {
        val app = application as YtmApp
        val db = player.currentMediaItem?.mediaId?.let { resolver.loudness[it] }
        val gain = if (app.settings.normalize.value && db != null && db > 0) 10.0.pow(-db / 20).toFloat() else 1f
        if (player.volume != gain * fade) Log.i(TAG, "volume ${"%.2f".format(gain * fade)} (loudness ${db ?: "?"} dB)")
        player.volume = gain * fade
    }

    // ---- Sleep timer ----

    private var sleepJob: Job? = null
    private var sleepAtEnd = false

    /** [minutes] > 0: stop after that many minutes (fading out over the last 10 s); -1: stop at the end of this track; 0: cancel. */
    private fun setSleep(minutes: Int) {
        val player = exo
        sleepJob?.cancel()
        sleepAtEnd = minutes == -1
        player.pauseAtEndOfMediaItems = sleepAtEnd
        if (fade != 1f) { fade = 1f; applyVolume(player) }
        val at = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else 0L
        if (minutes > 0) {
            sleepJob = scope.launch {
                delay(minutes * 60_000L - FADE_MS)
                val steps = 20
                for (i in steps downTo 1) { fade = i / steps.toFloat(); applyVolume(player); delay(FADE_MS / steps) }
                player.pause()
                fade = 1f; applyVolume(player)
                setSleep(0)
            }
        }
        // Tell the UI through session extras: stop time (ms), -1 = end of track, 0 = none.
        session?.setSessionExtras(Bundle().apply { putLong(EXTRA_SLEEP_AT, if (sleepAtEnd) -1L else at) })
        Log.i(TAG, "sleep timer: ${if (minutes == 0) "off" else if (minutes < 0) "end of track" else "$minutes min"}")
    }

    private fun handleError(player: Player, error: PlaybackException) {
        val causes = generateSequence<Throwable>(error) { it.cause }.toList()
        causes.firstNotNullOfOrNull { it as? LiveStream }?.let { live ->
            val i = player.currentMediaItemIndex
            if (player.currentMediaItem?.mediaId == live.videoId && i >= 0) {
                Log.i(TAG, "livestream ${live.videoId}: playing through HLS")
                player.replaceMediaItem(i, player.getMediaItemAt(i).withSource(hls = true))
                player.prepare()
                player.play()
            }
            return
        }
        val blocked = causes.firstNotNullOfOrNull { it as? FileStreamBlocked }
        if (blocked != null && blocked.client == StreamResolver.WEB_CLIENT && player.currentMediaItem?.mediaId == blocked.videoId) {
            // The signed-in web stream was refused: this song plays the anonymous stream, from where it stopped.
            Log.w(TAG, "${blocked.message}: standard quality for ${blocked.videoId}")
            resolver.refuseWeb(blocked.videoId)
            player.prepare()
            player.play()
            return
        }
        if (blocked != null && !resolver.preferHls) {
            Log.w(TAG, "file stream blocked midway (${blocked.message}): switching to HLS")
            resolver.preferHls = true
            switchToHls(player)
            return
        }
        val network = error.errorCode in NETWORK_ERRORS
        val app = application as YtmApp
        if (network && !app.network.online.value) {
            // Offline: retrying is pointless. Skip to the next downloaded track in the queue;
            // if none, wait: the network.online collector retries when the network returns.
            val next = (player.currentMediaItemIndex + 1 until player.mediaItemCount)
                .firstOrNull { app.downloads.isDownloaded(player.getMediaItemAt(it).mediaId) }
            if (next != null) {
                Log.i(TAG, "offline: skipping to the downloaded track at index $next")
                player.seekTo(next, 0)
                player.prepare()
                player.play()
            } else {
                Log.i(TAG, "offline and no downloaded track ahead: waiting for the network")
            }
            return
        }
        if (network && retries < MAX_RETRIES) {
            val wait = 2_000L shl retries // 2 s, 4 s, 8 s
            retries++
            Log.w(TAG, "network error (${error.errorCodeName}), retry $retries in ${wait / 1000} s")
            retryJob?.cancel()
            retryJob = scope.launch { delay(wait); retry(player) }
        }
    }

    private fun retry(player: Player) {
        if (player.playerError == null) return
        player.prepare()
        player.play()
    }

    /** Move the current and following tracks to HLS, resuming at the same position. */
    private fun switchToHls(player: Player) {
        val from = player.currentMediaItemIndex
        val position = player.currentPosition
        val items = (from until player.mediaItemCount).map { player.getMediaItemAt(it).let { m -> m.withSource(useHls(m.mediaId)) } }
        player.replaceMediaItems(from, player.mediaItemCount, items)
        player.seekTo(from, position)
        player.prepare()
        player.play()
    }

    /** Autoplay: with ≤ 2 tracks left and repeat off, append the radio of the current track. */
    private fun maybeExtend(player: Player) {
        if (player.repeatMode != Player.REPEAT_MODE_OFF || player.mediaItemCount == 0) return
        if (player.mediaItemCount - player.currentMediaItemIndex > 2) return
        val seed = player.currentMediaItem?.mediaId ?: return
        if (seed == radioSeed || radioJob?.isActive == true) return
        radioSeed = seed
        val innerTube = (application as YtmApp).innerTube
        radioJob = scope.launch {
            try {
                val queued = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }.toSet()
                val more = innerTube.radio(seed).filter { it.videoId !in queued }.take(RADIO_BATCH)
                Log.i(TAG, "autoplay: +${more.size} tracks from radio")
                if (more.isNotEmpty()) player.addMediaItems(more.map { it.toMediaItem(hls = useHls(it.videoId)) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "autoplay: radio failed: ${e.message}")
                radioSeed = null // allow a retry at the next transition
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        resolver.onLoudness = null
        scope.cancel()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    /**
     * MediaController sends MediaItems with their URI stripped (a Media3 security measure),
     * so the source is re-attached here from the mediaId: the file itself, or HLS when the network cuts file streams.
     */
    private inner class Callback : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
            MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(
                    MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(SessionCommand(CMD_SLEEP, Bundle.EMPTY)).build(),
                )
                .build()

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction != CMD_SLEEP) return super.onCustomCommand(session, controller, customCommand, args)
            setSleep(args.getInt(ARG_MINUTES))
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> =
            Futures.immediateFuture(mediaItems.map { it.withSource(useHls(it.mediaId)) }.toMutableList())
    }

    /** HLS for livestreams, or when the network cuts file streams and the track is not downloaded (downloads always read the local file). */
    private fun useHls(videoId: String) =
        videoId in resolver.liveIds || (resolver.preferHls && !(application as YtmApp).downloads.isDownloaded(videoId))

    companion object {
        /** Sleep timer command; argument [ARG_MINUTES] as in [setSleep]. */
        const val CMD_SLEEP = "ytma.sleep"
        const val ARG_MINUTES = "minutes"
        const val EXTRA_SLEEP_AT = "sleep_at"
        private const val FADE_MS = 10_000L
        private const val TAG = "PlaybackService"
        private const val RADIO_BATCH = 25
        private const val MAX_RETRIES = 3
        private val NETWORK_ERRORS = setOf(
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        )
    }
}

/** A blocked file stream will not unblock on retry: surface it at once so the player switches to HLS. */
@UnstableApi
private object NoRetryWhenBlocked : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
        if (generateSequence<Throwable>(info.exception) { it.cause }.any { it is FileStreamBlocked }) androidx.media3.common.C.TIME_UNSET
        else super.getRetryDelayMsFor(info)
}
