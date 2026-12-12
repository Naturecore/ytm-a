package com.ytma.app.ui

import android.os.Bundle
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import kotlin.math.roundToInt
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.DragInteraction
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
import androidx.compose.ui.unit.em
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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.geometry.Offset
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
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

/** Mini player above the tab bar: a progress hairline, cover, title and artist, play/pause and next. */
@Composable
fun MiniPlayer(s: PlayerUiState, onExpand: () -> Unit) {
    val t = LocalAppTheme.current
    if (!s.hasItem) return
    LaunchedEffect(s, s.playing) {
        while (s.playing) {
            s.refreshProgress()
            delay(1000)
        }
    }
    val duration = s.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onExpand).padding(start = Gutter, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(s.metadata.artworkUri?.toString(), Modifier.size(40.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                MarqueeText(s.metadata.title?.toString().orEmpty(), t.type.section.copy(fontSize = 17.sp, lineHeight = 23.sp), t.colors.ink)
                Spacer(Modifier.height(5.dp))
                MarqueeText(
                    s.error ?: if (s.buffering) stringResource(R.string.loading) else s.metadata.artist?.toString().orEmpty(),
                    t.type.byline, if (s.error != null) t.colors.error else t.colors.inkMuted,
                )
            }
            IconButton(if (s.playing) AppIcons.Pause else AppIcons.Play, s::togglePlay)
            IconButton(AppIcons.Next, { s.controller.seekToNext() })
        }
        // The progress is the rule between the mini player and the tabs: drawn on paper on both sides, it
        // stays legible, where a line on the dock's top edge sank into whatever artwork scrolled behind it.
        Box(Modifier.fillMaxWidth().padding(horizontal = Gutter).height(1.dp).background(t.colors.rule)) {
            if (duration > 0 && !s.live) {
                Box(Modifier.fillMaxWidth((s.position.toFloat() / duration).coerceIn(0f, 1f)).height(1.dp).background(t.colors.ink))
            }
        }
    }
}

/** Full-screen now playing: cover (or lyrics), title set like a headline, a spectrum seek bar and thin controls. */
@Composable
fun NowPlaying(
    s: PlayerUiState,
    vm: MainViewModel,
    showLyrics: Boolean,
    onShowLyrics: (Boolean) -> Unit,
    onCollapse: () -> Unit,
    onOpenArtist: () -> Unit,
    onOpenAlbum: () -> Unit,
) {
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
    val duration = s.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
    val progress = if (duration > 0) (s.position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val download = downloads.firstOrNull { it.track.videoId == s.mediaId }

    Column(
        Modifier.fillMaxSize().background(t.colors.paper).statusBarsPadding().navigationBarsPadding().padding(horizontal = Gutter),
    ) {
        var queueOpen by remember { mutableStateOf(false) }
        var playlistOpen by remember { mutableStateOf(false) }
        // Artwork and lyrics side by side: swipe the cover sideways to read the lyrics, and back.
        val pager = rememberPagerState(initialPage = if (showLyrics) 1 else 0) { 2 }
        // Remember the side only once a swipe has settled: reporting it mid-swipe recomposed the whole
        // screen halfway through the gesture.
        LaunchedEffect(pager.settledPage) { onShowLyrics(pager.settledPage == 1) }
        // 0 on the cover, 1 on the lyrics, in between while swiping: the label and marks follow the finger.
        val swipe = (pager.currentPage + pager.currentPageOffsetFraction).coerceIn(0f, 1f)
        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            Box(Modifier.align(Alignment.CenterStart).offset(x = (-10).dp)) { IconButton(AppIcons.ChevronDown, onCollapse) }
            val kicker = t.type.kicker.copy(fontSize = 15.sp, letterSpacing = 0.12.em)
            Text(
                stringResource(R.string.now_playing).uppercase(), style = kicker, color = t.colors.inkMuted,
                modifier = Modifier.align(Alignment.Center).graphicsLayer { alpha = (1f - swipe * 2f).coerceIn(0f, 1f) },
            )
            Text(
                stringResource(R.string.lyrics).uppercase(), style = kicker, color = t.colors.inkMuted,
                modifier = Modifier.align(Alignment.Center).graphicsLayer { alpha = (swipe * 2f - 1f).coerceIn(0f, 1f) },
            )
            Row(Modifier.align(Alignment.CenterEnd).offset(x = 10.dp)) {
                IconButton(AppIcons.Queue, { queueOpen = true }, tint = t.colors.inkMuted, contentDescription = stringResource(R.string.queue))
                IconButton(AppIcons.AddToPlaylist, { playlistOpen = true }, tint = t.colors.inkMuted, contentDescription = stringResource(R.string.add_to_playlist))
            }
        }
        if (queueOpen) QueueSheet(s) { queueOpen = false }
        val sheetTrack = if (playlistOpen) s.currentTrack() else null
        if (sheetTrack != null) sheetTrack.let { tr ->
            PlaylistPickerSheet(
                tr,
                loadTargets = { vm.playlistTargets(tr.videoId) },
                add = { vm.addToPlaylist(it, tr) },
                create = { vm.createPlaylist(it, tr) },
                onDismiss = { playlistOpen = false },
            )
        }
        // Free height is shared by the gaps above the cover, around the title block and below the controls,
        // so none of them grows on its own on tall screens.
        Spacer(Modifier.weight(1f))
        HorizontalPager(
            pager, Modifier.fillMaxWidth().aspectRatio(1f),
            pageSpacing = Gutter, beyondViewportPageCount = 1,
            // A short, quick swipe is enough to turn the page; the settle is a soft spring without bounce.
            flingBehavior = PagerDefaults.flingBehavior(
                pager,
                snapPositionalThreshold = 0.25f,
                snapAnimationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
            ),
        ) { page ->
            // The page leaving fades a little, so the two sides cross over instead of sliding as blocks.
            val fade = Modifier.fillMaxSize().graphicsLayer {
                alpha = 1f - (kotlin.math.abs(page - swipe) * 0.6f).coerceIn(0f, 0.6f)
            }
            if (page == 0) {
                Artwork(s.metadata.artworkUri?.toString(), fade.softShadow(18.dp))
            } else {
                Box(fade) { LyricsPanel(s, vm) }
            }
        }
        Spacer(Modifier.height(24.dp))
        Spacer(Modifier.weight(0.4f))
        MarqueeText(s.metadata.title?.toString().orEmpty(), t.type.headline, t.colors.ink)
        Spacer(Modifier.height(6.dp))
        // Artist and album share one size; each opens its page.
        val credit = t.type.byline.copy(fontSize = 15.sp, lineHeight = 24.sp)
        MarqueeText(
            s.metadata.artist?.toString().orEmpty(), credit, t.colors.inkMuted,
            Modifier.clickable(enabled = !s.live, onClick = onOpenArtist),
        )
        // The album line is always there (empty when there is no album, the error when playback failed),
        // so the seek bar and controls stay put from one song to the next.
        Spacer(Modifier.height(4.dp))
        MarqueeText(
            s.error ?: s.metadata.albumTitle?.toString().orEmpty(),
            credit,
            if (s.error != null) t.colors.error else t.colors.inkMuted,
            Modifier.clickable(enabled = s.error == null && !s.metadata.albumTitle.isNullOrBlank(), onClick = onOpenAlbum),
        )
        Spacer(Modifier.height(24.dp))
        // The title block sits nearer the cover than the seek bar: part of the free height goes here.
        Spacer(Modifier.weight(0.6f))
        // Until the stream is open it is unknown whether this is a song or a livestream: keep the space
        // empty (same height either way) and fade in the seek bar or the LIVE badge once known.
        val mode = when {
            s.live -> SeekMode.LIVE
            duration > 0 -> SeekMode.SONG
            else -> SeekMode.UNKNOWN
        }
        Crossfade(mode, Modifier.fillMaxWidth().height(SeekAreaHeight), label = "seek") { m ->
            when (m) {
                SeekMode.UNKNOWN -> Box(Modifier.fillMaxSize())
                SeekMode.LIVE -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LiveBadge() }
                SeekMode.SONG -> Column {
                    // Position updates arrive every 0.5 s; glide between them so the fill moves continuously.
                    val shown by animateFloatAsState(progress, tween(500, easing = LinearEasing), label = "progress")
                    SpectrumSeekBar(
                        value = if (dragging) dragValue else shown,
                        seed = s.mediaId,
                        onDrag = { dragging = true; dragValue = it },
                        onDragEnd = {
                            if (duration > 0) s.controller.seekTo((dragValue * duration).toLong())
                            dragging = false
                        },
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth()) {
                        Text(formatTime(if (dragging) (dragValue * duration).toLong() else s.position), style = t.type.caption, color = t.colors.inkMuted)
                        Spacer(Modifier.weight(1f))
                        Text(formatTime(duration), style = t.type.caption, color = t.colors.inkMuted)
                    }
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Toggle(AppIcons.Shuffle, s.shuffle) { s.controller.shuffleModeEnabled = !s.shuffle }
            IconButton(AppIcons.Previous, { s.controller.seekToPrevious() }, size = 56.dp)
            IconButton(if (s.playing) AppIcons.Pause else AppIcons.Play, s::togglePlay, size = 54.dp, outlined = true)
            IconButton(AppIcons.Next, { s.controller.seekToNext() }, size = 56.dp)
            Toggle(if (s.repeat == Player.REPEAT_MODE_ONE) AppIcons.RepeatOne else AppIcons.Repeat, s.repeat != Player.REPEAT_MODE_OFF, s::cycleRepeat)
        }
        Spacer(Modifier.weight(1f))
        // Secondary actions sit on a rule at the foot of the page.
        Rule()
        Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            SleepButton(s)
            Spacer(Modifier.weight(1f))
            when {
                s.live -> {} // a livestream has no file to download
                download?.done == true -> FootAction(AppIcons.Downloaded, stringResource(R.string.downloaded), active = true) {}
                download != null && !download.failed -> FootAction(AppIcons.Download, "${download.percent.toInt()}%", active = true) {}
                else -> FootAction(AppIcons.Download, stringResource(R.string.download)) { s.currentTrack()?.let(vm::download) }
            }
        }
    }
}

/** Shuffle/repeat: ink with a dot underneath when on, muted when off. */
@Composable
private fun Toggle(icon: androidx.compose.ui.graphics.vector.ImageVector, on: Boolean, onClick: () -> Unit) {
    val t = LocalAppTheme.current
    Box(contentAlignment = Alignment.Center) {
        IconButton(icon, onClick, tint = if (on) t.colors.ink else t.colors.inkMuted)
        if (on) Box(Modifier.offset(y = 17.dp).size(3.dp).clip(CircleShape).background(t.colors.ink))
    }
}

/** A small icon-and-word action in the footer of now playing. */
@Composable
private fun FootAction(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, active: Boolean = false, onClick: () -> Unit) {
    val t = LocalAppTheme.current
    val color = if (active) t.colors.ink else t.colors.inkMuted
    Row(
        Modifier.clip(t.shapes.button).clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = t.type.byline, color = color)
    }
}

/**
 * Seek bar drawn as a row of square-cornered spectrum bars standing on a baseline:
 * the played part in ink (filled continuously, even through a bar), the rest faint.
 * The bar heights are a pattern seeded by the track id (decorative, not an analysis of the audio),
 * so each track keeps its own shape. Tap or drag to seek.
 */
@Composable
private fun SpectrumSeekBar(value: Float, seed: String?, onDrag: (Float) -> Unit, onDragEnd: () -> Unit) {
    val t = LocalAppTheme.current
    var width by remember { mutableFloatStateOf(1f) }
    val frac: (Float) -> Float = { x -> (x / width).coerceIn(0f, 1f) }
    val density = LocalDensity.current
    val barW = with(density) { 3.dp.toPx() }
    val step = barW + with(density) { 2.dp.toPx() }
    val count = (width / step).toInt().coerceAtLeast(1)
    val heights = remember(seed, count) { spectrumHeights(seed.orEmpty(), count) }
    val faint = t.colors.inkMuted.copy(alpha = 0.3f)
    Canvas(
        Modifier.fillMaxWidth().height(40.dp)
            .onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) {
                detectTapGestures { onDrag(frac(it.x)); onDragEnd() }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { onDrag(frac(it.x)) },
                    onDragEnd = onDragEnd,
                    onDragCancel = onDragEnd,
                    onHorizontalDrag = { change, _ -> onDrag(frac(change.position.x)) },
                )
            },
    ) {
        // Spread the leftover pixels so the row ends flush with the text column.
        val gap = if (count > 1) (size.width - count * barW) / (count - 1) else 0f
        val bars: (Color) -> Unit = { color ->
            heights.forEachIndexed { i, h ->
                val barH = size.height * h
                drawRect(color, topLeft = Offset(i * (barW + gap), size.height - barH), size = Size(barW, barH))
            }
        }
        bars(faint)
        // The played part is the same bars in ink, clipped at the exact position: the fill sweeps through a bar
        // instead of switching whole bars on.
        clipRect(right = size.width * value) { bars(t.colors.ink) }
    }
}

/** Bar heights in 0.15..1: two slow waves plus seeded noise, lightly smoothed so neighbours relate like a spectrum. */
private fun spectrumHeights(seed: String, count: Int): FloatArray {
    val rnd = java.util.Random(seed.hashCode().toLong())
    val p1 = rnd.nextFloat() * 6.28f
    val p2 = rnd.nextFloat() * 6.28f
    val raw = FloatArray(count) { i ->
        val x = i.toFloat() / count
        0.45f + 0.22f * kotlin.math.sin(x * 9.4f + p1) + 0.14f * kotlin.math.sin(x * 23f + p2) + 0.32f * (rnd.nextFloat() - 0.5f)
    }
    return FloatArray(count) { i ->
        val prev = raw[(i - 1).coerceAtLeast(0)]
        val next = raw[(i + 1).coerceAtMost(count - 1)]
        (0.25f * prev + 0.5f * raw[i] + 0.25f * next).coerceIn(0.15f, 1f)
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

/** Sleep timer in the footer: shows the time left when set; tap to choose. */
@Composable
private fun SleepButton(s: PlayerUiState) {
    var open by remember { mutableStateOf(false) }
    val active = s.sleepAt != 0L
    val label = when {
        !active -> stringResource(R.string.sleep_timer)
        s.sleepAt < 0 -> stringResource(R.string.sleep_end_short)
        else -> formatTime((s.sleepAt - System.currentTimeMillis()).coerceAtLeast(0))
    }
    FootAction(AppIcons.Sleep, label, active = active) { open = true }
    if (open) SleepSheet(s, active, onDismiss = { open = false })
}

/** The sleep timer's choices in a bottom sheet: a list of lines on paper, like the rest of the page. */
@Composable
private fun SleepSheet(s: PlayerUiState, active: Boolean, onDismiss: () -> Unit) {
    val t = LocalAppTheme.current
    PaperSheet(onDismiss, header = { SheetTitle(stringResource(R.string.sleep_timer)) }) { close ->
        val choose: (Int) -> Unit = { m -> s.setSleep(m); close() }
        listOf(
            15 to stringResource(R.string.sleep_minutes, 15), 30 to stringResource(R.string.sleep_minutes, 30),
            45 to stringResource(R.string.sleep_minutes, 45), 60 to stringResource(R.string.sleep_hour),
            -1 to stringResource(R.string.sleep_end_of_track),
        ).forEach { (m, text) ->
            Rule(Modifier.padding(horizontal = Gutter))
            SheetRow(text) { choose(m) }
        }
        if (active) {
            Rule(Modifier.padding(horizontal = Gutter))
            SheetRow(stringResource(R.string.sleep_off), t.colors.error) { choose(0) }
        }
    }
}

/**
 * The queue in play order (shuffle included): the current track, then what plays next. Tap a track to
 * play it, remove it with x, or (shuffle off) hold the grip and drag to move it.
 */
@Composable
private fun QueueSheet(s: PlayerUiState, onDismiss: () -> Unit) {
    val t = LocalAppTheme.current
    val c = s.controller
    // Re-read the queue whenever the player's timeline or current item changes.
    var version by remember { mutableIntStateOf(0) }
    DisposableEffect(c) {
        val l = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)) version++
            }
        }
        c.addListener(l)
        onDispose { c.removeListener(l) }
    }
    val order = remember(version) { playOrder(c) }
    val canMove = !c.shuffleModeEnabled
    var dragFrom by remember { mutableIntStateOf(-1) }
    var dragDy by remember { mutableFloatStateOf(0f) }
    var rowPx by remember { mutableFloatStateOf(1f) }
    PaperSheet(onDismiss, header = { SheetTitle(stringResource(R.string.queue)) }) { _ ->
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
            itemsIndexed(order, key = { _, idx -> c.getMediaItemAt(idx).mediaId + "@" + idx }) { pos, idx ->
                val item = c.getMediaItemAt(idx)
                val current = idx == c.currentMediaItemIndex
                val dragging = pos == dragFrom
                Row(
                    Modifier.fillMaxWidth()
                        .onSizeChanged { rowPx = it.height.toFloat().coerceAtLeast(1f) }
                        .zIndex(if (dragging) 1f else 0f)
                        .graphicsLayer { translationY = if (dragging) dragDy else 0f }
                        .background(if (dragging) t.colors.paper else Color.Transparent)
                        .clickable { c.seekToDefaultPosition(idx); c.play() }
                        .padding(start = Gutter, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Artwork(item.mediaMetadata.artworkUri?.toString(), Modifier.size(44.dp))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        val titleStyle = if (current) t.type.title.copy(fontWeight = FontWeight.SemiBold) else t.type.title
                        MarqueeText(item.mediaMetadata.title?.toString().orEmpty(), titleStyle, t.colors.ink)
                        Spacer(Modifier.height(4.dp))
                        val by = if (current) stringResource(R.string.now_playing) else item.mediaMetadata.artist?.toString().orEmpty()
                        MarqueeText(by, t.type.byline, t.colors.inkMuted)
                    }
                    if (!current) {
                        IconButton(AppIcons.Close, { c.removeMediaItem(idx) }, size = 40.dp, tint = t.colors.inkMuted, contentDescription = stringResource(R.string.remove_from_queue))
                    }
                    if (canMove && !current) {
                        Box(
                            Modifier.size(40.dp).pointerInput(idx) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { dragFrom = pos; dragDy = 0f },
                                    onDrag = { change, amount -> change.consume(); dragDy += amount.y },
                                    onDragEnd = {
                                        val to = (pos + (dragDy / rowPx).roundToInt()).coerceIn(1, order.size - 1)
                                        if (to != pos) c.moveMediaItem(idx, order[to])
                                        dragFrom = -1; dragDy = 0f
                                    },
                                    onDragCancel = { dragFrom = -1; dragDy = 0f },
                                )
                            },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(AppIcons.Grip, stringResource(R.string.reorder), tint = t.colors.inkMuted, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
    }
}

/** Indices of the queue from the current item onwards, in the order they will play (shuffle aware). */
private fun playOrder(c: MediaController): List<Int> {
    val tl = c.currentTimeline
    if (tl.isEmpty || c.currentMediaItemIndex == C.INDEX_UNSET) return emptyList()
    val out = mutableListOf<Int>()
    var i = c.currentMediaItemIndex
    while (i != C.INDEX_UNSET && out.size < tl.windowCount) {
        out += i
        i = tl.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, c.shuffleModeEnabled)
    }
    return out
}

/** Lyrics set like a page of verse: the current line in ink, the rest muted; tap a line to seek there. */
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
    Box(Modifier.fillMaxSize()) {
        val lyrics = state.data
        when {
            state.loading -> Spinner(Modifier.align(Alignment.Center))
            state.error != null -> Text(state.error.orEmpty(), style = t.type.byline, color = t.colors.error, modifier = Modifier.align(Alignment.Center))
            lyrics == null -> Text(stringResource(R.string.no_lyrics), style = t.type.byline, color = t.colors.inkMuted, modifier = Modifier.align(Alignment.Center))
            lyrics.synced -> SyncedLyrics(lyrics, s)
            else -> Column(Modifier.fillMaxSize().fadeEdges(36.dp, vertical = true).verticalScroll(rememberScrollState()).padding(vertical = 24.dp)) {
                Text(lyrics.plain.orEmpty(), style = t.type.lyric.copy(fontSize = 17.sp, lineHeight = 28.sp), color = t.colors.ink)
                Spacer(Modifier.height(16.dp))
                Text(lyrics.source, style = t.type.byline, color = t.colors.inkMuted)
            }
        }
    }
}

/** How long the lyrics stay where the reader scrolled them before following the song again. */
private const val LyricsHoldMs = 4000L

@Composable
private fun SyncedLyrics(lyrics: Lyrics, s: PlayerUiState) {
    val t = LocalAppTheme.current
    val lines = lyrics.lines
    // Current line: the last one stamped ≤ the position (0.3 s early to offset the update lag).
    val current = lines.indexOfLast { it.timeMs <= s.position + 300 }
    val list = rememberLazyListState()
    // Follow the song, except while the reader is scrolling and for a few seconds after: then it returns
    // to the current line on its own.
    var lastTouch by remember { mutableLongStateOf(0L) }
    val interaction by list.interactionSource.interactions.collectAsState(null)
    LaunchedEffect(interaction) { if (interaction is DragInteraction) lastTouch = System.currentTimeMillis() }
    val dragging = list.interactionSource.collectIsDraggedAsState().value
    LaunchedEffect(current, dragging) {
        if (current < 0 || dragging) return@LaunchedEffect
        val idle = System.currentTimeMillis() - lastTouch
        if (idle < LyricsHoldMs) delay(LyricsHoldMs - idle)
        list.animateScrollToItem((current - 1).coerceAtLeast(0))
    }
    LazyColumn(Modifier.fillMaxSize().fadeEdges(48.dp, vertical = true), state = list, contentPadding = PaddingValues(vertical = 40.dp)) {
        itemsIndexed(lines) { i, line ->
            val now = i == current
            Text(
                line.text.ifBlank { "♪" },
                style = if (now) t.type.lyric.copy(fontWeight = FontWeight.Medium) else t.type.lyric,
                color = if (now) t.colors.ink else t.colors.inkMuted.copy(alpha = 0.6f),
                modifier = Modifier.fillMaxWidth().clickable { s.controller.seekTo(line.timeMs) }.padding(vertical = 6.dp),
            )
        }
        item { Text(lyrics.source, style = t.type.byline, color = t.colors.inkMuted, modifier = Modifier.padding(top = 16.dp)) }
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

private enum class SeekMode { UNKNOWN, SONG, LIVE }

/** The seek bar (40 dp), a gap and the time captions: the LIVE badge and the empty state keep this height too. */
private val SeekAreaHeight = 64.dp

/** Shown instead of the seek bar for a livestream: there is no fixed length to seek in. The one use of colour. */
@Composable
private fun LiveBadge() {
    val t = LocalAppTheme.current
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(t.colors.error))
        Spacer(Modifier.width(10.dp))
        Label(stringResource(R.string.live), color = t.colors.error)
    }
}
