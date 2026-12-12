@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.ytma.app.playback

import android.app.Notification
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.DatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.PlatformScheduler
import androidx.media3.exoplayer.scheduler.Requirements
import androidx.media3.exoplayer.scheduler.Scheduler
import com.ytma.app.R
import com.ytma.app.YtmApp
import com.ytma.app.innertube.Track
import com.ytma.app.innertube.json
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.util.concurrent.Executors

/** One entry of the download list: track info, state and progress (0–100). */
data class DownloadItem(val track: Track, val state: Int, val percent: Float, val bytes: Long) {
    val done: Boolean get() = state == Download.STATE_COMPLETED
    val failed: Boolean get() = state == Download.STATE_FAILED
}

/**
 * Offline music: keeps YouTube's original file (Opus/WebM or AAC/MP4, never re-encoded),
 * in a separate cache that never evicts, under `files/` (the system does not clear it like `cache/`).
 * Track info (title, artist, artwork, loudness) lives in `DownloadRequest.data`, so no extra database.
 *
 * Playback reads this cache first under the same key `ytm://<id>`: downloaded tracks play offline.
 */
@OptIn(UnstableApi::class)
class Downloads(
    private val context: Context,
    database: DatabaseProvider,
    upstream: DataSource.Factory,
    wifiOnly: Boolean,
    private val onLoudness: (videoId: String, db: Double) -> Unit,
) {
    val cache = SimpleCache(File(context.filesDir, "downloads"), NoOpCacheEvictor(), database)
    val manager = DownloadManager(context, database, cache, upstream, Executors.newFixedThreadPool(2)).apply {
        maxParallelDownloads = 2
        requirements = requirements(wifiOnly)
    }

    private val _items = MutableStateFlow<List<DownloadItem>>(emptyList())
    /** Every downloaded or downloading track, newest first. */
    val items: StateFlow<List<DownloadItem>> = _items

    @Volatile private var completed: Set<String> = emptySet()

    init {
        manager.addListener(object : DownloadManager.Listener {
            override fun onInitialized(downloadManager: DownloadManager) {
                refresh()
                resumePending()
            }
            override fun onDownloadChanged(downloadManager: DownloadManager, download: Download, finalException: Exception?) = refresh()
            override fun onDownloadRemoved(downloadManager: DownloadManager, download: Download) = refresh()
        })
    }

    fun isDownloaded(videoId: String): Boolean = videoId in completed

    /** Re-read the list from the download index (call on the main thread; a few hundred SQLite rows, fast). */
    fun refresh() {
        val list = mutableListOf<DownloadItem>()
        manager.downloadIndex.getDownloads().use { c ->
            while (c.moveToNext()) {
                val d = c.download
                val (track, loudness) = decode(d.request) ?: continue
                loudness?.let { onLoudness(track.videoId, it) }
                list += DownloadItem(track, d.state, d.percentDownloaded.coerceAtLeast(0f), d.bytesDownloaded)
            }
        }
        // The latest progress of active downloads is in currentDownloads, not in the index.
        val live = manager.currentDownloads.associateBy { it.request.id }
        _items.value = list.map { item ->
            live[item.track.videoId]?.let { item.copy(state = it.state, percent = it.percentDownloaded.coerceAtLeast(0f), bytes = it.bytesDownloaded) } ?: item
        }.reversed()
        completed = _items.value.filter { it.done }.map { it.track.videoId }.toSet()
    }

    /**
     * Restarts the download service when the index still holds unfinished downloads. DownloadManager
     * starts paused and only the service resumes it, so after the app was killed mid-download (the
     * service dies with it) the queued tracks would otherwise wait forever, shown as downloading.
     * Starting a service is refused while the app is in the background; the activity calls this again
     * when it comes to the foreground.
     */
    fun resumePending() {
        val pending = _items.value.any {
            it.state == Download.STATE_QUEUED || it.state == Download.STATE_DOWNLOADING || it.state == Download.STATE_RESTARTING
        }
        if (!pending) return
        runCatching { DownloadService.sendResumeDownloads(context, DownloadsService::class.java, false) }
    }

    fun add(track: Track, loudnessDb: Double?) {
        val data = buildJsonObject {
            put("t", track.title); put("a", track.artists)
            track.album?.let { put("al", it) }
            track.durationText?.let { put("d", it) }
            track.thumbnailUrl?.let { put("th", it) }
            loudnessDb?.let { put("l", it) }
        }.toString().toByteArray()
        val request = DownloadRequest.Builder(track.videoId, trackUri(track.videoId)).setData(data).build()
        DownloadService.sendAddDownload(context, DownloadsService::class.java, request, false)
    }

    fun remove(videoId: String) = DownloadService.sendRemoveDownload(context, DownloadsService::class.java, videoId, false)

    fun setWifiOnly(wifiOnly: Boolean) =
        DownloadService.sendSetRequirements(context, DownloadsService::class.java, requirements(wifiOnly), false)

    private fun requirements(wifiOnly: Boolean) =
        Requirements(if (wifiOnly) Requirements.NETWORK_UNMETERED else Requirements.NETWORK)

    private fun decode(r: DownloadRequest): Pair<Track, Double?>? = runCatching {
        val o: JsonObject = json.parseToJsonElement(String(r.data)).jsonObject
        fun s(k: String) = o[k]?.jsonPrimitive?.content
        Track(r.id, s("t") ?: return null, s("a").orEmpty(), s("al"), s("d"), s("th")) to o["l"]?.jsonPrimitive?.double
    }.getOrNull()
}

/** Media3's background download service: progress notification, resumes on a suitable network (via JobScheduler). */
@OptIn(UnstableApi::class)
class DownloadsService : DownloadService(
    NOTIFICATION_ID, DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL, CHANNEL, R.string.downloads_channel, 0,
) {
    private val helper by lazy { DownloadNotificationHelper(this, CHANNEL) }

    override fun getDownloadManager(): DownloadManager = (application as YtmApp).downloads.manager

    override fun getScheduler(): Scheduler = PlatformScheduler(this, JOB_ID)

    override fun getForegroundNotification(downloads: MutableList<Download>, notMetRequirements: Int): Notification =
        helper.buildProgressNotification(this, R.drawable.ic_notification, null, null, downloads, notMetRequirements)

    private companion object {
        const val NOTIFICATION_ID = 2
        const val JOB_ID = 1
        const val CHANNEL = "downloads"
    }
}
