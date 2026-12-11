package com.ytma.app.ui

import com.ytma.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import coil3.compose.AsyncImage
import com.ytma.app.innertube.Collection
import com.ytma.app.innertube.Track
import com.ytma.app.playback.toMediaItem
import com.ytma.app.ui.theme.LocalAppTheme

// ---- Playback ----

/** Play a whole list as the queue, starting at track [start]. When it ends, autoplay appends radio. */
fun MediaController.playQueue(tracks: List<Track>, start: Int = 0, shuffle: Boolean = false) {
    if (tracks.isEmpty()) return
    shuffleModeEnabled = shuffle
    val first = if (shuffle) tracks.indices.random() else start
    setMediaItems(tracks.map { it.toMediaItem() }, first, 0L)
    prepare()
    play()
}

/** Play one track and let autoplay append its radio (like tapping a search result in YouTube Music). */
fun MediaController.playRadio(track: Track) {
    shuffleModeEnabled = false
    if (repeatMode == Player.REPEAT_MODE_ONE) repeatMode = Player.REPEAT_MODE_OFF
    setMediaItem(track.toMediaItem())
    prepare()
    play()
}

// ---- Shared components ----

@Composable
fun TrackRow(track: Track, onClick: () -> Unit, showArtwork: Boolean = true, trailing: (@Composable () -> Unit)? = null) {
    val t = LocalAppTheme.current
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showArtwork) {
            AsyncImage(
                model = track.thumbnailUrl,
                contentDescription = null,
                modifier = Modifier.size(52.dp).clip(t.shapes.artwork).background(t.colors.surfaceHigh),
            )
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(track.title, color = t.colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
            Text(
                listOfNotNull(track.artists.ifEmpty { null }, track.album.takeIf { showArtwork }).joinToString(" • "),
                color = t.colors.onSurfaceMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (trailing != null) {
            trailing()
        } else {
            track.durationText?.let {
                Spacer(Modifier.width(8.dp))
                Text(it, color = t.colors.onSurfaceMuted, fontSize = 13.sp)
            }
        }
    }
}

/** Square card for an album/playlist (and songs shown as cards on Home). */
@Composable
fun SquareCard(title: String, subtitle: String, imageUrl: String?, width: Dp, onClick: () -> Unit) {
    val t = LocalAppTheme.current
    Column(Modifier.width(width).clip(t.shapes.card).clickable(onClick = onClick).padding(4.dp)) {
        AsyncImage(
            model = imageUrl,
            contentDescription = null,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(t.shapes.card).background(t.colors.surfaceHigh),
        )
        Spacer(Modifier.height(6.dp))
        Text(title, color = t.colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        if (subtitle.isNotBlank()) {
            Text(subtitle, color = t.colors.onSurfaceMuted, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp)
        }
    }
}

@Composable
fun CollectionCard(c: Collection, width: Dp, onClick: () -> Unit) =
    SquareCard(c.title, c.subtitle, c.thumbnailUrl, width, onClick)

@Composable
fun SectionTitle(text: String) {
    val t = LocalAppTheme.current
    Text(
        text, color = t.colors.onSurface, fontSize = 20.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 8.dp),
    )
}

@Composable
fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val t = LocalAppTheme.current
    Box(
        Modifier.clip(t.shapes.button)
            .background(if (selected) t.colors.accent else t.colors.surfaceHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(label, color = if (selected) t.colors.onAccent else t.colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

/** Round icon button. [filled]: accent background (primary button), otherwise transparent. */
@Composable
fun IconButton(
    icon: ImageVector,
    onClick: () -> Unit,
    size: Dp = 44.dp,
    filled: Boolean = false,
    tint: Color? = null,
) {
    val t = LocalAppTheme.current
    Box(
        Modifier.size(size).clip(t.shapes.button)
            .then(if (filled) Modifier.background(t.colors.accent) else Modifier)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint ?: if (filled) t.colors.onAccent else t.colors.onSurface, modifier = Modifier.size(size * 0.55f))
    }
}

/** Renders the state of a [Loadable]: loading, error with "Retry", empty, or the content. */
@Composable
fun <T> LoadableBox(
    state: Loadable<T>,
    onRetry: () -> Unit,
    emptyText: String = "",
    isEmpty: (T) -> Boolean = { false },
    content: @Composable BoxScope.(T) -> Unit,
) {
    val t = LocalAppTheme.current
    val data = state.data
    Box(Modifier.fillMaxSize()) {
        when {
            data != null && !isEmpty(data) -> content(data)
            state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = t.colors.accent)
            state.error != null -> Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.error_prefix, state.error.orEmpty()), color = t.colors.error, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.retry), color = t.colors.accent, modifier = Modifier.clip(t.shapes.button).clickable(onClick = onRetry).padding(8.dp))
            }
            data != null -> Text(emptyText, color = t.colors.onSurfaceMuted, modifier = Modifier.align(Alignment.Center))
        }
    }
}
