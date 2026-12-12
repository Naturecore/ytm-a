package com.ytma.app.ui

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ytma.app.YtmApp
import com.ytma.app.auth.AuthState
import com.ytma.app.auth.NotSignedIn
import com.ytma.app.innertube.AccountInfo
import com.ytma.app.innertube.ArtistPage
import com.ytma.app.innertube.ArtistRef
import com.ytma.app.innertube.Collection
import com.ytma.app.innertube.RecentSearch
import com.ytma.app.innertube.PlaylistTarget
import com.ytma.app.innertube.SearchResults
import com.ytma.app.innertube.SongLinks
import com.ytma.app.innertube.CollectionPage
import com.ytma.app.innertube.Shelf
import com.ytma.app.innertube.Track
import com.ytma.app.lyrics.Lyrics
import com.ytma.app.lyrics.LyricsQuery
import com.ytma.app.playback.DownloadItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.async

/** Data loaded from the network: loading, loaded, or failed. Reloading keeps the old data so the screen does not flicker. */
data class Loadable<T>(val loading: Boolean = false, val data: T? = null, val error: String? = null)

@OptIn(UnstableApi::class)
class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val app: Application get() = getApplication()
    private val ytm = app as YtmApp
    private val innerTube = ytm.innerTube
    private val auth = ytm.auth

    val authState: StateFlow<AuthState> = auth.state

    private val _account = MutableStateFlow<AccountInfo?>(null)
    val account: StateFlow<AccountInfo?> = _account

    val home = MutableStateFlow(Loadable<List<Shelf>>())
    val liked = MutableStateFlow(Loadable<List<Track>>())
    val playlists = MutableStateFlow(Loadable<List<Collection>>())
    val albums = MutableStateFlow(Loadable<List<Collection>>())
    val search = MutableStateFlow(Loadable<SearchResults>())

    /** Opened album/playlist pages by browseId: going back needs no reload. */
    val pages = MutableStateFlow<Map<String, Loadable<CollectionPage>>>(emptyMap())

    /** Opened artist pages by channel id. */
    val artistPages = MutableStateFlow<Map<String, Loadable<ArtistPage>>>(emptyMap())

    /** Artist/album links of songs looked up from now playing, by videoId. */
    private val links = HashMap<String, SongLinks>()

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query
    private var searchJob: Job? = null

    private val _signingIn = MutableStateFlow(false)
    val signingIn: StateFlow<Boolean> = _signingIn

    init {
        viewModelScope.launch { auth.restore() }
        viewModelScope.launch {
            ytm.network.online.drop(1).filter { it }.collect { reloadFailed() }
        }
        // Download progress is only available by polling DownloadManager: poll every second, only while something downloads.
        viewModelScope.launch {
            ytm.downloads.refresh()
            while (true) {
                delay(1000)
                if (ytm.downloads.items.value.any { !it.done && !it.failed }) ytm.downloads.refresh()
            }
        }
        // Whenever we become signed in (app start or fresh login): load account info, Home and the library.
        viewModelScope.launch {
            auth.state.distinctUntilChangedBy { it is AuthState.SignedIn }.collect { st ->
                if (st is AuthState.SignedIn) {
                    viewModelScope.launch { _account.value = guarded { innerTube.accountInfo() } }
                    loadHome()
                    // The library loads only when its tab opens (ensureLibrary): a lighter startup.
                } else {
                    _account.value = null
                    home.value = Loadable()
                    liked.value = Loadable()
                    playlists.value = Loadable()
                    albums.value = Loadable()
                    search.value = Loadable()
                    pages.value = emptyMap()
                }
            }
        }
    }

    // ---- Offline downloads ----

    val downloads: StateFlow<List<DownloadItem>> = ytm.downloads.items
    val settings = ytm.settings

    /** Download one track. Resolve the URL first to learn its loudness (normalisation while offline). */
    fun download(track: Track) = downloadAll(listOf(track))

    /** Emitted when the user starts a download: the screen asks for notification permission (Android 13+) to show progress. */
    val askNotifications = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    fun downloadAll(tracks: List<Track>) {
        val todo = tracks.filter { t -> downloads.value.none { it.track.videoId == t.videoId && !it.failed } }
        if (todo.isEmpty()) return
        askNotifications.tryEmit(Unit)
        viewModelScope.launch {
            for (t in todo) {
                val stream = runCatching { ytm.resolver.resolve(t.videoId) }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrNull()
                if (stream?.live == true) continue // livestream: no file to download
                ytm.downloads.add(t, stream?.loudnessDb)
            }
        }
    }

    fun removeDownload(videoId: String) = ytm.downloads.remove(videoId)

    fun setWifiOnly(on: Boolean) {
        settings.wifiOnly.set(on)
        ytm.downloads.setWifiOnly(on)
    }

    /** Sizes (bytes): downloaded music and the recent cache. */
    val storage = MutableStateFlow(0L to 0L)

    fun refreshStorage() {
        viewModelScope.launch(Dispatchers.IO) {
            storage.value = ytm.downloads.cache.cacheSpace to ytm.mediaCache.cacheSpace
        }
    }

    /** Clear the recent cache (downloads are untouched). */
    fun clearRecentCache() {
        viewModelScope.launch(Dispatchers.IO) {
            val cache = ytm.mediaCache
            cache.keys.toList().forEach { runCatching { cache.removeResource(it) } }
            refreshStorage()
        }
    }

    // ---- Lyrics ----

    /** Lyrics of the track being viewed, by videoId. */
    val lyrics = MutableStateFlow<Pair<String, Loadable<Lyrics?>>?>(null)

    fun loadLyrics(q: LyricsQuery) {
        if (lyrics.value?.first == q.videoId && lyrics.value?.second?.error == null) return
        lyrics.value = q.videoId to Loadable(loading = true)
        viewModelScope.launch {
            val result = runCatching { ytm.lyrics.get(q) }
            if (lyrics.value?.first != q.videoId) return@launch
            lyrics.value = q.videoId to result.fold(
                { Loadable(data = it) },
                { if (it is CancellationException) throw it; Loadable(error = it.friendly(app)) },
            )
        }
    }

    /** videoId from a YouTube Music link opened with the app, waiting for the player to be ready. */
    val pendingLink = MutableStateFlow<String?>(null)

    /**
     * Queue for a link: that track first, then its radio. The radio usually includes the track itself (with full
     * title/artwork); when it does not (e.g. a livestream), take title/channel/artwork from `/player` and put it first.
     */
    suspend fun linkQueue(videoId: String): List<Track> {
        val radio = runCatching { guarded { innerTube.radio(videoId) } }
            .onFailure { if (it is CancellationException) throw it; Log.w(TAG, "link: radio failed: ${it.message}") }
            .getOrNull().orEmpty()
        val i = radio.indexOfFirst { it.videoId == videoId }
        if (i >= 0) return radio.drop(i)
        val s = runCatching { ytm.resolver.resolve(videoId) }
            .onFailure { if (it is CancellationException) throw it; Log.w(TAG, "link: could not read track $videoId: ${it.message}") }
            .getOrNull() ?: return radio
        val seed = Track(videoId, s.title ?: videoId, s.author.orEmpty(), null, null, s.thumbnailUrl)
        return listOf(seed) + radio
    }

    /** Network is back: reload the parts that failed (parts with data are left alone). */
    private fun reloadFailed() {
        if (auth.session == null) return
        if (home.value.error != null) loadHome()
        if (listOf(liked, playlists, albums).any { it.value.error != null }) loadLibrary()
        pages.value.filterValues { it.error != null }.keys.forEach { id ->
            pages.value[id]?.data?.collection?.let { openPage(it, refresh = true) }
        }
    }

    fun onLoginResult(cookie: String?) {
        if (cookie == null) return
        viewModelScope.launch {
            _signingIn.value = true
            try {
                auth.signIn(cookie)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "sign-in failed", e)
                auth.signOut(error = e.friendly(app))
            } finally {
                _signingIn.value = false
            }
        }
    }

    fun signOut() = viewModelScope.launch { settings.clearRecentSearches(); auth.signOut() }

    fun loadHome() = load(home) { innerTube.home() }

    /** Called when the Library tab shows: load the first time, never reload if already loaded. */
    fun ensureLibrary() {
        if (liked.value.data == null && !liked.value.loading) loadLibrary()
    }

    fun loadLibrary() {
        load(liked) { innerTube.likedSongs() }
        load(playlists) { innerTube.libraryPlaylists() }
        load(albums) { innerTube.libraryAlbums() }
    }

    fun openPage(c: Collection, refresh: Boolean = false) {
        val cur = pages.value[c.browseId]
        if (!refresh && cur != null && (cur.loading || cur.data != null)) return
        pages.update { it + (c.browseId to Loadable(loading = true, data = cur?.data)) }
        viewModelScope.launch {
            val next = try {
                guarded { innerTube.collectionPage(c) }?.let { Loadable(data = it) } ?: return@launch
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "page failed", e)
                Loadable(data = cur?.data, error = e.friendly(app))
            }
            pages.update { it + (c.browseId to next) }
        }
    }

    fun openArtist(ref: ArtistRef, refresh: Boolean = false) {
        val cur = artistPages.value[ref.browseId]
        if (!refresh && cur != null && (cur.loading || cur.data != null)) return
        artistPages.update { it + (ref.browseId to Loadable(loading = true, data = cur?.data)) }
        viewModelScope.launch {
            val next = try {
                guarded { innerTube.artistPage(ref) }?.let { Loadable(data = it) } ?: return@launch
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "artist page failed", e)
                Loadable(data = cur?.data, error = e.friendly(app))
            }
            artistPages.update { it + (ref.browseId to next) }
        }
    }

    /** The artist and album [videoId] links to (looked up once per song); null when offline or unknown. */
    suspend fun songLinks(videoId: String): SongLinks? = links[videoId] ?: try {
        innerTube.songLinks(videoId).also { links[videoId] = it }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Log.w(TAG, "song links failed: $e")
        null
    }

    fun onQueryChange(q: String) { _query.value = q }

    fun search() {
        val q = _query.value.trim()
        if (q.isEmpty()) return
        searchJob?.cancel()
        settings.addRecentSearch(q)
        searchJob = load(search) {
            coroutineScope {
                // Both searches at once; artists are a bonus, so their failure leaves just the songs.
                val artists = async { runCatching { innerTube.searchArtists(q) }.getOrDefault(emptyList()) }
                val albums = async { runCatching { innerTube.searchAlbums(q) }.getOrDefault(emptyList()) }
                val songs = innerTube.searchSongs(q)
                SearchResults(artists.await().take(8), albums.await().take(10), songs)
            }.also { loadRecent() } // the search just made is now the most recent one
        }
    }

    // ---- Playlists: add a song, or make a new playlist with it ----

    suspend fun playlistTargets(videoId: String): List<PlaylistTarget> = innerTube.playlistTargets(videoId)

    /** Adds [track] to [target]; false when it was already there. Refreshes what shows that playlist. */
    suspend fun addToPlaylist(target: PlaylistTarget, track: Track): Boolean =
        innerTube.addToPlaylist(target.id, track.videoId).also { if (it) playlistChanged(target.id) }

    /** Makes a private playlist named [title] holding [track]. */
    suspend fun createPlaylist(title: String, track: Track) {
        val id = innerTube.createPlaylist(title, track.videoId)
        playlistChanged(id)
    }

    private fun playlistChanged(id: String) {
        pages.update { it - "VL$id" - id }
        if (playlists.value.data != null) load(playlists) { innerTube.libraryPlaylists() }
    }

    /** The account's recent searches (empty when its search history is off or paused). */
    private val accountRecent = MutableStateFlow<List<RecentSearch>>(emptyList())

    /**
     * Recent searches shown while the search box is empty: the account's own history from YouTube Music;
     * only when that is empty (history off or paused) the searches made on this device.
     */
    val recent: StateFlow<List<RecentSearch>> = combine(settings.recentSearches, accountRecent) { local, account ->
        account.ifEmpty { local.map { RecentSearch(it, null) } }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun loadRecent() {
        if (auth.session == null) return
        viewModelScope.launch {
            runCatching { innerTube.recentSearches() }
                .onSuccess { accountRecent.value = it }
                .onFailure { if (it is CancellationException) throw it; Log.w(TAG, "recent searches failed: $it") }
        }
    }

    /** Search [text] again (a recent search tapped). */
    fun searchFor(text: String) {
        _query.value = text
        search()
    }

    /** Removes a recent search from this device and, when it is there too, from the account's history. */
    fun forgetRecent(item: RecentSearch) {
        settings.removeRecentSearch(item.text)
        val token = item.forgetToken ?: return
        val before = accountRecent.value
        accountRecent.value = before.filterNot { it.text.equals(item.text, ignoreCase = true) }
        viewModelScope.launch {
            try {
                innerTube.forgetSearch(token)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "forget search failed: $e")
                accountRecent.value = before
            }
        }
    }

    private fun <T> load(target: MutableStateFlow<Loadable<T>>, fetch: suspend () -> T): Job =
        viewModelScope.launch {
            target.update { it.copy(loading = true, error = null) }
            try {
                val data = guarded(fetch) ?: return@launch
                target.value = Loadable(data = data)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "load failed", e)
                target.update { it.copy(loading = false, error = e.friendly(app)) }
            }
        }

    /** If Google revokes the session midway, go back to the login screen. */
    private suspend fun <T> guarded(block: suspend () -> T): T? = try {
        block()
    } catch (e: NotSignedIn) {
        auth.signOut(expired = true)
        null
    }

    private companion object { const val TAG = "MainViewModel" }
}
