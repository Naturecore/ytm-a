package com.ytma.app.ui

import android.os.Bundle
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.session.SessionCommand
import com.ytma.app.innertube.Track
import com.ytma.app.lyrics.Lyrics
import com.ytma.app.lyrics.LyricsQuery
import com.ytma.app.playback.PlaybackService
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import coil3.compose.AsyncImage
import com.ytma.app.ui.theme.LocalAppTheme
import com.ytma.app.R
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.shape.CircleShape
import androidx.media3.common.Timeline
import kotlinx.coroutines.delay

/** Player state for the UI, updated from the MediaController listener. */
@Stable
class PlayerUiState(val controller: MediaController) {
    var metadata by mutableStateOf(controller.mediaMetadata)
    var playing by mutableStateOf(controller.isPlaying)
    var buffering by mutableStateOf(controller.playbackState == Player.STATE_BUFFERING)
    var error by mutableStateOf<String?>(null)
    var shuffle by mutableStateOf(controller.shuffleModeEnabled)
    var repeat by mutableStateOf(controller.repeatMode)
    var hasItem by mutableStateOf(controller.currentMediaItem != null)
    var position by mutableLongStateOf(controller.currentPosition)
    var duration by mutableLongStateOf(controller.duration)
    var mediaId by mutableStateOf(controller.currentMediaItem?.mediaId)
    /** Livestream: no fixed length, so the UI shows a LIVE badge instead of a seek bar. */
    var live by mutableStateOf(controller.isCurrentMediaItemLive)
    /** Sleep timer: stop time (ms), -1 = end of this track, 0 = none. Read from session extras. */
    var sleepAt by mutableLongStateOf(0L)

    fun refreshProgress() {
        position = controller.currentPosition
        duration = controller.duration
        live = controller.isCurrentMediaItemLive
        sleepAt = controller.sessionExtras.getLong(PlaybackService.EXTRA_SLEEP_AT)
    }

    fun setSleep(minutes: Int) {
        controller.sendCustomCommand(
            SessionCommand(PlaybackService.CMD_SLEEP, Bundle.EMPTY),
            Bundle().apply { putInt(PlaybackService.ARG_MINUTES, minutes) },
        )
    }

    fun togglePlay() {
        if (error != null) { error = null; controller.prepare() }
        if (controller.isPlaying) controller.pause() else controller.play()
    }

    fun cycleRepeat() {
        controller.repeatMode = when (controller.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }
}

@Composable
fun rememberPlayerState(controller: MediaController): PlayerUiState {
    val s = remember(controller) { PlayerUiState(controller) }
    val ctx = LocalContext.current.applicationContext
    DisposableEffect(controller) {
        val listener = object : Player.Listener {
            override fun onMediaMetadataChanged(m: MediaMetadata) { s.metadata = m }
            override fun onIsPlayingChanged(isPlaying: Boolean) { s.playing = isPlaying }
            override fun onTimelineChanged(timeline: Timeline, reason: Int) { s.refreshProgress() }
            override fun onPlaybackStateChanged(state: Int) {
                s.buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) s.error = null
                s.refreshProgress()
            }
            override fun onPlayerError(e: PlaybackException) {
                s.error = e.friendly(ctx)
            }
            override fun onShuffleModeEnabledChanged(on: Boolean) { s.shuffle = on }
            override fun onRepeatModeChanged(mode: Int) { s.repeat = mode }
            override fun onMediaItemTransition(item: androidx.media3.common.MediaItem?, reason: Int) {
                s.hasItem = item != null
                s.mediaId = item?.mediaId
                s.error = null
                s.refreshProgress()
            }
        }
        controller.addListener(listener)
        onDispose { controller.removeListener(listener) }
    }
    return s
}

/** Mini player at the bottom of the screen. Tap to open now playing. */
@Composable
fun MiniPlayer(s: PlayerUiState, onExpand: () -> Unit) {
    val t = LocalAppTheme.current
    if (!s.hasItem) return
    Row(
        Modifier.fillMaxWidth().padding(8.dp).clip(t.shapes.card).background(t.colors.surfaceHigh)
            .clickable(onClick = onExpand).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AsyncImage(
            model = s.metadata.artworkUri, contentDescription = null,
            modifier = Modifier.size(44.dp).clip(t.shapes.artwork).background(t.colors.surface),
        )
        Column(Modifier.weight(1f)) {
            Text(s.metadata.title?.toString().orEmpty(), color = t.colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
            Text(
                s.error?.let { stringResource(R.string.error_prefix, it) } ?: if (s.buffering) stringResource(R.string.loading) else s.metadata.artist?.toString().orEmpty(),
                color = if (s.error != null) t.colors.error else t.colors.onSurfaceMuted,
                fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(if (s.playing) AppIcons.Pause else AppIcons.Play, s::togglePlay, filled = true)
        IconButton(AppIcons.Next, { s.controller.seekToNext() })
    }
}

/** Full-screen now playing: artwork (or lyrics), seek bar, controls, sleep timer, download. */
@Composable
fun NowPlaying(s: PlayerUiState, vm: MainViewModel, onCollapse: () -> Unit) {
    val t = LocalAppTheme.current
    // Position only needs updating while this screen is open.
    LaunchedEffect(s) {
        while (true) {
            s.refreshProgress()
            delay(500)
        }
    }
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    var showLyrics by rememberSaveable { mutableStateOf(false) }
    val duration = s.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
    val progress = if (duration > 0) (s.position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val download = downloads.firstOrNull { it.track.videoId == s.mediaId }

    Column(
        Modifier.fillMaxSize().background(t.colors.background).statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(AppIcons.ChevronDown, onCollapse)
            Spacer(Modifier.weight(1f))
            SleepButton(s)
            IconButton(AppIcons.Lyrics, { showLyrics = !showLyrics }, tint = if (showLyrics) t.colors.accent else t.colors.onSurface)
            when {
                s.live -> {} // a livestream has no file to download
                download?.done == true -> IconButton(AppIcons.Downloaded, {}, tint = t.colors.accent)
                download != null && !download.failed ->
                    Text("${download.percent.toInt()}%", color = t.colors.accent, fontSize = 13.sp, modifier = Modifier.width(44.dp), textAlign = TextAlign.Center)
                else -> IconButton(AppIcons.Download, { s.currentTrack()?.let(vm::download) })
            }
        }
        Spacer(Modifier.weight(0.5f))
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            if (showLyrics) {
                LyricsPanel(s, vm)
            } else {
                AsyncImage(
                    model = s.metadata.artworkUri, contentDescription = null,
                    modifier = Modifier.fillMaxSize().clip(t.shapes.card).background(t.colors.surfaceHigh),
                )
            }
        }
        Spacer(Modifier.height(28.dp))
        Text(
            s.metadata.title?.toString().orEmpty(), color = t.colors.onSurface, fontSize = 22.sp, fontWeight = FontWeight.Bold,
            maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            listOfNotNull(s.metadata.artist?.toString(), s.metadata.albumTitle?.toString()).joinToString(" • "),
            color = t.colors.onSurfaceMuted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
        s.error?.let {
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.error_prefix, it), color = t.colors.error, fontSize = 13.sp, textAlign = TextAlign.Center, maxLines = 2)
        }
        Spacer(Modifier.height(20.dp))
        if (s.live) LiveBadge() else Slider(
            value = if (dragging) dragValue else progress,
            onValueChange = { dragging = true; dragValue = it },
            onValueChangeFinished = {
                if (duration > 0) s.controller.seekTo((dragValue * duration).toLong())
                dragging = false
            },
            colors = SliderDefaults.colors(
                thumbColor = t.colors.accent, activeTrackColor = t.colors.accent, inactiveTrackColor = t.colors.surfaceHigh,
            ),
        )
        if (!s.live) Row(Modifier.fillMaxWidth()) {
            Text(formatTime(if (dragging) (dragValue * duration).toLong() else s.position), color = t.colors.onSurfaceMuted, fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            Text(formatTime(duration), color = t.colors.onSurfaceMuted, fontSize = 12.sp)
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                AppIcons.Shuffle, { s.controller.shuffleModeEnabled = !s.shuffle },
                tint = if (s.shuffle) t.colors.accent else t.colors.onSurfaceMuted,
            )
            IconButton(AppIcons.Previous, { s.controller.seekToPrevious() }, size = 56.dp)
            IconButton(if (s.playing) AppIcons.Pause else AppIcons.Play, s::togglePlay, size = 72.dp, filled = true)
            IconButton(AppIcons.Next, { s.controller.seekToNext() }, size = 56.dp)
            IconButton(
                if (s.repeat == Player.REPEAT_MODE_ONE) AppIcons.RepeatOne else AppIcons.Repeat, s::cycleRepeat,
                tint = if (s.repeat == Player.REPEAT_MODE_OFF) t.colors.onSurfaceMuted else t.colors.accent,
            )
        }
        Spacer(Modifier.weight(1f))
        Spacer(Modifier.width(1.dp))
    }
}

/** The current track as a [Track] (to download it or look up lyrics), built from the MediaItem metadata. */
fun PlayerUiState.currentTrack(): Track? {
    val id = mediaId ?: return null
    val m = metadata
    return Track(
        id, m.title?.toString() ?: return null, m.artist?.toString().orEmpty(), m.albumTitle?.toString(),
        duration.takeIf { it > 0 && it != C.TIME_UNSET }?.let { formatTime(it) }, m.artworkUri?.toString(),
    )
}

/** Sleep timer button: shows the time left when set; tap to choose. */
@Composable
private fun SleepButton(s: PlayerUiState) {
    val t = LocalAppTheme.current
    var open by remember { mutableStateOf(false) }
    Box {
        val active = s.sleepAt != 0L
        Row(
            Modifier.clip(t.shapes.button).clickable { open = true }.padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(AppIcons.Sleep, null, tint = if (active) t.colors.accent else t.colors.onSurface, modifier = Modifier.size(22.dp))
            if (active) {
                val label = if (s.sleepAt < 0) stringResource(R.string.sleep_end_short) else formatTime((s.sleepAt - System.currentTimeMillis()).coerceAtLeast(0))
                Spacer(Modifier.width(4.dp))
                Text(label, color = t.colors.accent, fontSize = 12.sp)
            }
        }
        DropdownMenu(open, onDismissRequest = { open = false }, containerColor = t.colors.surfaceHigh) {
            listOf(
                15 to stringResource(R.string.sleep_minutes, 15), 30 to stringResource(R.string.sleep_minutes, 30),
                45 to stringResource(R.string.sleep_minutes, 45), 60 to stringResource(R.string.sleep_hour),
                -1 to stringResource(R.string.sleep_end_of_track),
            ).forEach { (m, label) ->
                DropdownMenuItem(text = { Text(label, color = t.colors.onSurface) }, onClick = { s.setSleep(m); open = false })
            }
            if (active) DropdownMenuItem(text = { Text(stringResource(R.string.sleep_off), color = t.colors.error) }, onClick = { s.setSleep(0); open = false })
        }
    }
}

/** Lyrics: the current line is highlighted and scrolled to; tap a line to seek there. */
@Composable
private fun LyricsPanel(s: PlayerUiState, vm: MainViewModel) {
    val t = LocalAppTheme.current
    val id = s.mediaId ?: return
    val durationSec = (s.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: 0L).div(1000).toInt().takeIf { it > 0 }
    LaunchedEffect(id, durationSec != null) {
        // Wait for the duration (helps pick the right LRCLib match); after a few seconds search anyway.
        if (durationSec == null) delay(3000)
        val m = s.metadata
        vm.loadLyrics(LyricsQuery(id, m.title?.toString().orEmpty(), m.artist?.toString().orEmpty(), m.albumTitle?.toString(), durationSec))
    }
    val entry by vm.lyrics.collectAsStateWithLifecycle()
    val state = entry?.takeIf { it.first == id }?.second ?: Loadable(loading = true)
    Box(Modifier.fillMaxSize().clip(t.shapes.card).background(t.colors.surface)) {
        val lyrics = state.data
        when {
            state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = t.colors.accent)
            state.error != null -> Text(stringResource(R.string.error_prefix, state.error.orEmpty()), color = t.colors.error, modifier = Modifier.align(Alignment.Center).padding(16.dp))
            lyrics == null -> Text(stringResource(R.string.no_lyrics), color = t.colors.onSurfaceMuted, modifier = Modifier.align(Alignment.Center))
            lyrics.synced -> SyncedLyrics(lyrics, s)
            else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                Text(lyrics.plain.orEmpty(), color = t.colors.onSurface, fontSize = 16.sp, lineHeight = 24.sp)
                Spacer(Modifier.height(12.dp))
                Text(lyrics.source, color = t.colors.onSurfaceMuted, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun SyncedLyrics(lyrics: Lyrics, s: PlayerUiState) {
    val t = LocalAppTheme.current
    val lines = lyrics.lines
    // Current line: the last one stamped ≤ the position (0.3 s early to offset the update lag).
    val current = lines.indexOfLast { it.timeMs <= s.position + 300 }
    val list = rememberLazyListState()
    LaunchedEffect(current) { if (current >= 0) list.animateScrollToItem((current - 2).coerceAtLeast(0)) }
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(vertical = 16.dp)) {
        itemsIndexed(lines) { i, line ->
            Text(
                line.text.ifBlank { "♪" },
                color = when {
                    i == current -> t.colors.onSurface
                    else -> t.colors.onSurfaceMuted
                },
                fontSize = if (i == current) 20.sp else 17.sp,
                fontWeight = if (i == current) FontWeight.Bold else FontWeight.Medium,
                modifier = Modifier.fillMaxWidth().clickable { s.controller.seekTo(line.timeMs) }.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }
        item { Text(lyrics.source, color = t.colors.onSurfaceMuted, fontSize = 12.sp, modifier = Modifier.padding(16.dp)) }
    }
}

private fun formatTime(ms: Long): String {
    if (ms <= 0) return "0:00"
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val sec = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/** Shown instead of the seek bar for a livestream: there is no fixed length to seek in. */
@Composable
private fun LiveBadge() {
    val t = LocalAppTheme.current
    Row(Modifier.fillMaxWidth().height(48.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(t.colors.error))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.live), color = t.colors.error, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
    }
}
