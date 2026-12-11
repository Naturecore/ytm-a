package com.ytma.app.ui

import com.ytma.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.session.MediaController
import coil3.compose.AsyncImage
import com.ytma.app.innertube.Card
import com.ytma.app.innertube.Collection
import com.ytma.app.ui.theme.LocalAppTheme

// ---- Home ----

@Composable
fun HomeTab(vm: MainViewModel, controller: MediaController?, onOpen: (Collection) -> Unit) {
    val home by vm.home.collectAsStateWithLifecycle()
    LoadableBox(home, onRetry = vm::loadHome, emptyText = stringResource(R.string.home_empty), isEmpty = { it.isEmpty() }) { shelves ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
            shelves.forEachIndexed { si, shelf ->
                item(key = "t:$si") { SectionTitle(shelf.title) }
                if (shelf.rows.isNotEmpty()) {
                    // Quick picks: at most 4 rows; tapping a track plays it with its radio.
                    items(shelf.rows.take(4), key = { "r:$si:${it.videoId}" }) { tr ->
                        TrackRow(tr, onClick = { controller?.playRadio(tr) })
                    }
                }
                if (shelf.cards.isNotEmpty()) {
                    item(key = "c:$si") {
                        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp)) {
                            items(shelf.cards) { card ->
                                when (card) {
                                    is Card.Song -> SquareCard(card.track.title, card.track.artists, card.track.thumbnailUrl, 150.dp) {
                                        controller?.playRadio(card.track)
                                    }
                                    is Card.Open -> CollectionCard(card.collection, 150.dp) { onOpen(card.collection) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---- Library ----

@Composable
fun LibraryTab(vm: MainViewModel, controller: MediaController?, onOpen: (Collection) -> Unit) {
    var section by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { vm.ensureLibrary() }
    val liked by vm.liked.collectAsStateWithLifecycle()
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val albums by vm.albums.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(stringResource(R.string.lib_songs), section == 0) { section = 0 }
            Chip(stringResource(R.string.lib_playlists), section == 1) { section = 1 }
            Chip(stringResource(R.string.lib_albums), section == 2) { section = 2 }
            Chip(stringResource(R.string.lib_downloaded), section == 3) { section = 3 }
        }
        Box(Modifier.weight(1f)) {
            when (section) {
                0 -> LoadableBox(liked, vm::loadLibrary, stringResource(R.string.liked_empty), { it.isEmpty() }) { tracks ->
                    LazyColumn(Modifier.fillMaxSize()) {
                        item { PlayButtons(onPlay = { controller?.playQueue(tracks) }, onShuffle = { controller?.playQueue(tracks, shuffle = true) }) }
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
                stringResource(R.string.downloads_empty),
                color = t.colors.onSurfaceMuted, textAlign = TextAlign.Center, modifier = Modifier.padding(24.dp),
            )
        }
        return
    }
    val done = items.filter { it.done }.map { it.track }
    LazyColumn(Modifier.fillMaxSize()) {
        if (done.isNotEmpty()) {
            item { PlayButtons(onPlay = { controller?.playQueue(done) }, onShuffle = { controller?.playQueue(done, shuffle = true) }) }
        }
        items(items, key = { it.track.videoId }) { d ->
            TrackRow(
                d.track,
                onClick = { if (d.done) controller?.playQueue(done, done.indexOf(d.track)) },
                trailing = {
                    when {
                        d.failed -> Text(stringResource(R.string.download_failed), color = t.colors.error, fontSize = 13.sp)
                        !d.done -> Text("${d.percent.toInt()}%", color = t.colors.accent, fontSize = 13.sp)
                    }
                    IconButton(AppIcons.Close, { vm.removeDownload(d.track.videoId) }, size = 40.dp, tint = t.colors.onSurfaceMuted)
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
            contentPadding = PaddingValues(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(list, key = { it.browseId }) { c -> CollectionCard(c, 170.dp) { onOpen(c) } }
        }
    }
}

// ---- Search ----

@Composable
fun SearchTab(vm: MainViewModel, controller: MediaController?) {
    val t = LocalAppTheme.current
    val query by vm.query.collectAsStateWithLifecycle()
    val search by vm.search.collectAsStateWithLifecycle()
    val keyboard = LocalSoftwareKeyboardController.current
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = vm::onQueryChange,
            placeholder = { Text(stringResource(R.string.search_hint)) },
            singleLine = true,
            shape = t.shapes.field,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); vm.search() }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )
        Box(Modifier.weight(1f)) {
            LoadableBox(search, vm::search, stringResource(R.string.search_empty), { it.isEmpty() }) { tracks ->
                LazyColumn(Modifier.fillMaxSize()) {
                    items(tracks, key = { it.videoId }) { tr -> TrackRow(tr, onClick = { controller?.playRadio(tr) }) }
                }
            }
        }
    }
}

// ---- Album / playlist page ----

@Composable
fun CollectionScreen(c: Collection, vm: MainViewModel, controller: MediaController?, onBack: () -> Unit) {
    val t = LocalAppTheme.current
    val pages by vm.pages.collectAsStateWithLifecycle()
    val state = pages[c.browseId] ?: Loadable(loading = true)
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(AppIcons.Back, onBack)
            Text(c.title, color = t.colors.onSurface, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.weight(1f)) {
            LoadableBox(state, onRetry = { vm.openPage(c, refresh = true) }) { page ->
                val isAlbum = c.kind == Collection.Kind.ALBUM
                LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            AsyncImage(
                                model = page.thumbnailUrl, contentDescription = null,
                                modifier = Modifier.size(200.dp).clip(t.shapes.card).background(t.colors.surfaceHigh),
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(page.title, color = t.colors.onSurface, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                            Text(page.subtitle, color = t.colors.onSurfaceMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
                        }
                        PlayButtons(
                            onPlay = { controller?.playQueue(page.tracks) },
                            onShuffle = { controller?.playQueue(page.tracks, shuffle = true) },
                            onDownload = { vm.downloadAll(page.tracks) },
                        )
                    }
                    if (page.tracks.isEmpty()) {
                        item { Text(stringResource(R.string.collection_empty), color = t.colors.onSurfaceMuted, modifier = Modifier.padding(16.dp)) }
                    }
                    itemsIndexed(page.tracks, key = { i, tr -> "$i:${tr.videoId}" }) { i, tr ->
                        // Album: every track shares the cover, so drop the artwork for a tidier list.
                        TrackRow(tr, onClick = { controller?.playQueue(page.tracks, i) }, showArtwork = !isAlbum)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayButtons(onPlay: () -> Unit, onShuffle: () -> Unit, onDownload: (() -> Unit)? = null) {
    val t = LocalAppTheme.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(AppIcons.Play, onPlay, size = 48.dp, filled = true)
        IconButton(AppIcons.Shuffle, onShuffle, size = 48.dp, tint = t.colors.onSurface)
        Spacer(Modifier.weight(1f))
        if (onDownload != null) {
            Row(
                Modifier.clip(t.shapes.button).clickable(onClick = onDownload).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(AppIcons.Download, null, tint = t.colors.onSurface, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.download_all), color = t.colors.onSurface, fontSize = 14.sp)
            }
        }
    }
}
