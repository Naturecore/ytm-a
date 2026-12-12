package com.ytma.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import com.ytma.app.innertube.RecentSearch
import androidx.compose.ui.platform.LocalContext
import com.ytma.app.innertube.Shelf
import com.ytma.app.innertube.ArtistRef
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.session.MediaController
import com.ytma.app.R
import com.ytma.app.innertube.Card
import com.ytma.app.innertube.Collection
import com.ytma.app.innertube.Track
import com.ytma.app.ui.theme.LocalAppTheme
import java.util.Calendar

// ---- Home ----

@Composable
fun HomeTab(vm: MainViewModel, controller: MediaController?, onOpen: (Collection) -> Unit, onOpenArtist: (ArtistRef) -> Unit) {
    val home by vm.home.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        // Until Home has loaded the greeting sits above the spinner; afterwards it scrolls away with the page.
        if (home.data.isNullOrEmpty()) HomeMasthead()
        LoadableBox(home, onRetry = vm::loadHome, emptyText = stringResource(R.string.home_empty), isEmpty = { it.isEmpty() }) { shelves ->
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                item(key = "masthead") { HomeMasthead() }
                // Quick picks: at most 4 rows; tapping a track plays it with its radio.
                shelfItems(shelves, rowLimit = 4, onRow = { shelf, i -> controller?.playRadio(shelf.rows[i]) }, controller, onOpen, onOpenArtist)
            }
        }
    }
}

/**
 * Shelves as page sections: a title, then song rows (at most [rowLimit]) and/or a horizontal row of cards.
 * Shared by Home and artist pages.
 */
fun LazyListScope.shelfItems(
    shelves: List<Shelf>,
    rowLimit: Int,
    onRow: (Shelf, Int) -> Unit,
    controller: MediaController?,
    onOpen: (Collection) -> Unit,
    onOpenArtist: (ArtistRef) -> Unit,
) {
    shelves.forEachIndexed { si, shelf ->
        item(key = "t:$si") { SectionTitle(shelf.title) }
        if (shelf.rows.isNotEmpty()) {
            itemsIndexed(shelf.rows.take(rowLimit), key = { i, tr -> "r:$si:$i:${tr.videoId}" }) { i, tr ->
                TrackRow(tr, onClick = { onRow(shelf, i) })
            }
        }
        if (shelf.cards.isNotEmpty()) {
            item(key = "c:$si") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = Gutter),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(shelf.cards) { card ->
                        when (card) {
                            is Card.Song -> SquareCard(card.track.title, card.track.artists, card.track.thumbnailUrl, 144.dp) {
                                controller?.playRadio(card.track)
                            }
                            is Card.Open -> CollectionCard(card.collection, 144.dp) { onOpen(card.collection) }
                            is Card.Artist -> SquareCard(card.ref.name, "", card.thumbnailUrl, 144.dp) { onOpenArtist(card.ref) }
                        }
                    }
                }
            }
        }
    }
}

/** A greeting for the time of day, set as the page's masthead. */
@Composable
private fun HomeMasthead() {
    val greeting = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
        in 4..10 -> R.string.greeting_morning
        in 11..17 -> R.string.greeting_afternoon
        else -> R.string.greeting_evening
    }
    Masthead(stringResource(greeting))
}

// ---- Library ----

@Composable
fun LibraryTab(vm: MainViewModel, controller: MediaController?, onOpen: (Collection) -> Unit) {
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    var section by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { vm.ensureLibrary() }
    val liked by vm.liked.collectAsStateWithLifecycle()
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val albums by vm.albums.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        Masthead(stringResource(R.string.tab_library))
        TextTabs(
            listOf(
                stringResource(R.string.lib_songs), stringResource(R.string.lib_playlists),
                stringResource(R.string.lib_albums), stringResource(R.string.lib_downloaded),
            ),
            section,
        ) { section = it }
        Rule()
        Box(Modifier.weight(1f)) {
            when (section) {
                0 -> LoadableBox(liked, vm::loadLibrary, stringResource(R.string.liked_empty), { it.isEmpty() }) { tracks ->
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                        item { ListActions(tracks, controller, downloads, onDownload = { vm.downloadAll(tracks) }) }
                        itemsIndexed(tracks, key = { _, tr -> tr.videoId }) { i, tr -> TrackRow(tr, onClick = { controller?.playQueue(tracks, i) }) }
                    }
                }
                1 -> CollectionGrid(playlists, vm::loadLibrary, stringResource(R.string.playlists_empty), onOpen)
                2 -> CollectionGrid(albums, vm::loadLibrary, stringResource(R.string.albums_empty), onOpen)
                else -> DownloadsList(vm, controller)
            }
        }
    }
}

/** Downloaded music (plays offline) and tracks still downloading, with their percentage. */
@Composable
private fun DownloadsList(vm: MainViewModel, controller: MediaController?) {
    val t = LocalAppTheme.current
    val items by vm.downloads.collectAsStateWithLifecycle()
    if (items.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                stringResource(R.string.downloads_empty), style = t.type.byline,
                color = t.colors.inkMuted, textAlign = TextAlign.Center, modifier = Modifier.padding(32.dp),
            )
        }
        return
    }
    val done = items.filter { it.done }.map { it.track }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        if (done.isNotEmpty()) item { ListActions(done, controller) }
        items(items, key = { it.track.videoId }) { d ->
            TrackRow(
                d.track,
                onClick = { if (d.done) controller?.playQueue(done, done.indexOf(d.track)) },
                trailing = {
                    when {
                        d.failed -> Text(stringResource(R.string.download_failed), style = t.type.caption, color = t.colors.error)
                        !d.done -> Text("${d.percent.toInt()}%", style = t.type.caption, color = t.colors.ink)
                    }
                    IconButton(AppIcons.Close, { vm.removeDownload(d.track.videoId) }, size = 40.dp, tint = t.colors.inkMuted)
                },
            )
        }
    }
}

@Composable
private fun CollectionGrid(state: Loadable<List<Collection>>, onRetry: () -> Unit, empty: String, onOpen: (Collection) -> Unit) {
    LoadableBox(state, onRetry, empty, { it.isEmpty() }) { list ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(150.dp),
            contentPadding = PaddingValues(start = Gutter, end = Gutter, top = 20.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(list, key = { it.browseId }) { c -> CollectionCard(c, null) { onOpen(c) } }
        }
    }
}

// ---- Search ----

@Composable
fun SearchTab(vm: MainViewModel, controller: MediaController?, onOpen: (Collection) -> Unit, onOpenArtist: (ArtistRef) -> Unit) {
    val t = LocalAppTheme.current
    val query by vm.query.collectAsStateWithLifecycle()
    val search by vm.search.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.loadRecent() }
    val keyboard = LocalSoftwareKeyboardController.current
    Column(Modifier.fillMaxSize()) {
        Masthead(stringResource(R.string.tab_search))
        // The field is a line of large type over a rule, like writing on the page.
        Row(Modifier.fillMaxWidth().padding(horizontal = Gutter), verticalAlignment = Alignment.CenterVertically) {
            Icon(AppIcons.Search, null, tint = t.colors.inkMuted, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            val style = t.type.body.copy(fontSize = 19.sp, lineHeight = 28.sp, color = t.colors.ink)
            BasicTextField(
                value = query,
                onValueChange = vm::onQueryChange,
                singleLine = true,
                textStyle = style,
                cursorBrush = SolidColor(t.colors.ink),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); vm.search() }),
                modifier = Modifier.weight(1f).padding(vertical = 10.dp),
                decorationBox = { inner ->
                    if (query.isEmpty()) {
                        Text(stringResource(R.string.search_hint), style = style, color = t.colors.inkMuted)
                    }
                    inner()
                },
            )
            if (query.isNotEmpty()) IconButton(AppIcons.Close, { vm.onQueryChange("") }, size = 40.dp, tint = t.colors.inkMuted)
        }
        Rule(Modifier.padding(horizontal = Gutter))
        Spacer(Modifier.height(8.dp))
        Box(Modifier.weight(1f)) {
            if (query.isBlank()) {
                RecentSearches(recent, onSearch = { keyboard?.hide(); vm.searchFor(it.text) }, onForget = vm::forgetRecent)
                return@Box
            }
            LoadableBox(search, vm::search, stringResource(R.string.search_empty), { it.artists.isEmpty() && it.albums.isEmpty() && it.songs.isEmpty() }) { res ->
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    if (res.artists.isNotEmpty()) {
                        item(key = "artists:title") { SectionTitle(stringResource(R.string.search_artists)) }
                        item(key = "artists") {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = Gutter),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                items(res.artists, key = { it.ref.browseId }) { a ->
                                    SquareCard(a.ref.name, "", a.thumbnailUrl, 112.dp) { onOpenArtist(a.ref) }
                                }
                            }
                        }
                    }
                    if (res.albums.isNotEmpty()) {
                        item(key = "albums:title") { SectionTitle(stringResource(R.string.search_albums)) }
                        item(key = "albums") {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = Gutter),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                items(res.albums, key = { it.browseId }) { c -> CollectionCard(c, 132.dp) { onOpen(c) } }
                            }
                        }
                    }
                    if (res.artists.isNotEmpty() || res.albums.isNotEmpty()) {
                        item(key = "songs:title") { SectionTitle(stringResource(R.string.search_songs)) }
                    }
                    items(res.songs, key = { it.videoId }) { tr -> TrackRow(tr, onClick = { controller?.playRadio(tr) }) }
                }
            }
        }
    }
}

/** The account's recent searches: tap one to search it again, or remove it from the account's history. */
@Composable
private fun RecentSearches(items: List<RecentSearch>, onSearch: (RecentSearch) -> Unit, onForget: (RecentSearch) -> Unit) {
    val t = LocalAppTheme.current
    if (items.isEmpty()) return
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item(key = "title") { SectionTitle(stringResource(R.string.recent_searches)) }
        items(items, key = { it.text }) { r ->
            Row(
                Modifier.fillMaxWidth().clickable { onSearch(r) }.padding(start = Gutter, end = 8.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(AppIcons.History, null, tint = t.colors.inkMuted, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(14.dp))
                Text(r.text, style = t.type.body.copy(fontSize = 16.sp, lineHeight = 24.sp), color = t.colors.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(AppIcons.Close, { onForget(r) }, size = 40.dp, tint = t.colors.inkMuted, contentDescription = stringResource(R.string.remove_search))
            }
        }
    }
}

// ---- Album / playlist page ----

@Composable
fun CollectionScreen(c: Collection, vm: MainViewModel, controller: MediaController?, onBack: () -> Unit, onOpenArtist: (ArtistRef) -> Unit) {
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val t = LocalAppTheme.current
    val pages by vm.pages.collectAsStateWithLifecycle()
    val state = pages[c.browseId] ?: Loadable(loading = true)
    PageFrame(onBack) {
        LoadableBox(state, onRetry = { vm.openPage(c, refresh = true) }) { page ->
            val isAlbum = c.kind == Collection.Kind.ALBUM
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    // Artists (or the playlist's owner) and the page's facts on separate lines, so neither is cut.
                    val byline = page.byline.ifBlank { if (page.meta.isBlank()) page.subtitle else "" }
                    PageHeader(
                        imageUrl = page.thumbnailUrl,
                        title = page.title,
                        byline = byline,
                        onByline = page.artist?.let { a -> { onOpenArtist(a) } },
                        meta = page.meta,
                    )
                    ListActions(page.tracks, controller, downloads, onDownload = { vm.downloadAll(page.tracks) })
                    Rule(Modifier.padding(horizontal = Gutter))
                    Spacer(Modifier.height(8.dp))
                }
                if (page.tracks.isEmpty()) {
                    item {
                        Text(stringResource(R.string.collection_empty), style = t.type.byline, color = t.colors.inkMuted, modifier = Modifier.padding(Gutter))
                    }
                }
                itemsIndexed(page.tracks, key = { i, tr -> "$i:${tr.videoId}" }) { i, tr ->
                    // Album: every track shares the cover, so list them by number like a table of contents.
                    TrackRow(
                        tr, onClick = { controller?.playQueue(page.tracks, i) }, number = if (isAlbum) i + 1 else null,
                        // No per-row buttons or durations: hold a row for its menu; offline status still shows.
                        showDuration = false,
                    )
                }
            }
        }
    }
}

@Composable
fun ArtistScreen(
    ref: ArtistRef,
    vm: MainViewModel,
    controller: MediaController?,
    onBack: () -> Unit,
    onOpen: (Collection) -> Unit,
    onOpenArtist: (ArtistRef) -> Unit,
) {
    val pages by vm.artistPages.collectAsStateWithLifecycle()
    val state = pages[ref.browseId] ?: Loadable(loading = true)
    PageFrame(onBack) {
        LoadableBox(state, onRetry = { vm.openArtist(ref, refresh = true) }) { page ->
            val top = page.shelves.firstOrNull { it.rows.isNotEmpty() }?.rows.orEmpty()
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                item(key = "header") {
                    PageHeader(page.thumbnailUrl, page.name, byline = "", onByline = null, meta = "")
                    if (top.isNotEmpty()) ListActions(top, controller)
                }
                // Top songs play as a queue from the one tapped, like the artist's page on YouTube Music.
                shelfItems(page.shelves, rowLimit = 5, onRow = { shelf, i -> controller?.playQueue(shelf.rows, i) }, controller, onOpen, onOpenArtist)
            }
        }
    }
}

/** Queues one song right after the current one, with a short confirmation. */
/** A detail page: a back button over the page's content. */
@Composable
private fun PageFrame(onBack: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(AppIcons.Back, onBack)
        }
        Box(Modifier.weight(1f)) { content() }
    }
}

/** Cover, title, byline (a link when [onByline] is set) and a muted line of facts, centred like a title page. */
@Composable
private fun PageHeader(imageUrl: String?, title: String, byline: String, onByline: (() -> Unit)?, meta: String, metaLines: Int = 2) {
    val t = LocalAppTheme.current
    Column(Modifier.fillMaxWidth().padding(horizontal = Gutter), horizontalAlignment = Alignment.CenterHorizontally) {
        Artwork(imageUrl, Modifier.size(232.dp).softShadow(14.dp))
        Spacer(Modifier.height(20.dp))
        // One line like song titles elsewhere: centred when it fits, scrolling when it is too long.
        MarqueeText(title, t.type.headline, t.colors.ink, Modifier.fillMaxWidth(), center = true)
        if (byline.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(
                byline, style = t.type.byline.copy(fontSize = 15.sp, lineHeight = 24.sp),
                color = if (onByline != null) t.colors.ink else t.colors.inkMuted, textAlign = TextAlign.Center,
                modifier = if (onByline != null) Modifier.clickable(onClick = onByline) else Modifier,
            )
        }
        if (meta.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                meta, style = t.type.byline.copy(lineHeight = 22.sp), color = t.colors.inkMuted, textAlign = TextAlign.Center,
                maxLines = metaLines, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
