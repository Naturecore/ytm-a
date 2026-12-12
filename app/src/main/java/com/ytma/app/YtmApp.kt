@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.ytma.app

import android.app.Application
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.ytma.app.auth.AuthRepository
import com.ytma.app.auth.AuthState
import com.ytma.app.stream.JsSolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.ytma.app.auth.CookieVault
import com.ytma.app.innertube.InnerTube
import com.ytma.app.lyrics.LyricsRepository
import com.ytma.app.playback.Downloads
import com.ytma.app.playback.GoogleVideoDataSource
import com.ytma.app.stream.StreamResolver
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import java.io.File
import java.util.concurrent.TimeUnit

/** Holds the shared objects. No DI framework, so the app starts fast and stays small. */
class YtmApp : Application(), SingletonImageLoader.Factory {

    /** One OkHttpClient for the whole app: a shared connection pool and HTTP/2. */
    val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    val network by lazy { NetworkMonitor(this) }
    val auth by lazy { AuthRepository(http, CookieVault(this)) }
    val innerTube by lazy { InnerTube(http, auth) }
    val settings by lazy { Settings(this) }
    /** YouTube's player script, run in a sandbox: solves stream signatures and gives the signatureTimestamp. */
    val solver by lazy { JsSolver(this, http) }
    val resolver by lazy { StreamResolver(http, innerTube, solver) { settings.highQuality.value } }
    val lyrics by lazy { LyricsRepository(http, innerTube) { settings.lrclib.value } }

    /** One database for the index of both caches and the download list. */
    @get:OptIn(UnstableApi::class)
    private val database by lazy { StandaloneDatabaseProvider(this) }

    /** Recently played cache (LRU 200 MB, the system may clear it). */
    @get:OptIn(UnstableApi::class)
    val mediaCache: SimpleCache by lazy {
        SimpleCache(File(cacheDir, "media"), LeastRecentlyUsedCacheEvictor(200L * 1024 * 1024), database)
    }

    /** Offline music. Downloaded straight from googlevideo in chunks, like playback. */
    @get:OptIn(UnstableApi::class)
    val downloads by lazy {
        Downloads(this, database, GoogleVideoDataSource.Factory(http, resolver), settings.wifiOnly.value) { id, db ->
            resolver.loudness[id] = db
        }
    }

    /** App-wide work that outlives screens: following the account for the stream resolver. */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        // Another account (or none), or the high quality setting turned on: forget what was learned about
        // Premium and prepare the web player's solver ahead of the first song. Cookie refreshes are not changes.
        appScope.launch {
            combine(
                auth.state.map { (it as? AuthState.SignedIn)?.session?.let { s -> s.sessionIndex to s.pageId to s.get("SAPISID") } },
                settings.highQuality.state,
            ) { account, hq -> account to hq }
                .distinctUntilChanged()
                .collect { resolver.accountChanged() }
        }
    }

    /**
     * Artwork is what costs the most RAM (bitmaps live in graphics memory). Cap the memory cache
     * instead of the default (~20% of the app's memory), and keep a small disk cache in the cache dir.
     */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { http })) }
            .memoryCache { MemoryCache.Builder().maxSizeBytes(IMAGE_MEMORY_CACHE).build() }
            .diskCache { DiskCache.Builder().directory(cacheDir.resolve("images").toOkioPath()).maxSizeBytes(IMAGE_DISK_CACHE).build() }
            .build()

    private companion object {
        const val IMAGE_MEMORY_CACHE = 24L * 1024 * 1024
        const val IMAGE_DISK_CACHE = 64L * 1024 * 1024
    }
}
