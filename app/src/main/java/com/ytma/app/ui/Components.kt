package com.ytma.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.getValue
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.BasicTextField
import com.ytma.app.innertube.PlaylistTarget
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.em
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.combinedClickable
import androidx.compose.animation.core.animateFloatAsState
import com.ytma.app.playback.DownloadItem
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.RowScope
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import coil3.compose.AsyncImage
import com.ytma.app.R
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

/** Queue [tracks] right after the current song (or play them if nothing is playing). */
/** Adds [tracks] at the end of the queue (or plays them when nothing is queued). */
fun MediaController.addToQueue(tracks: List<Track>) {
    if (tracks.isEmpty()) return
    if (mediaItemCount == 0) return playQueue(tracks)
    addMediaItems(tracks.map { it.toMediaItem() })
}

fun MediaController.playNext(tracks: List<Track>) {
    if (tracks.isEmpty()) return
    if (mediaItemCount == 0) return playQueue(tracks)
    addMediaItems(currentMediaItemIndex + 1, tracks.map { it.toMediaItem() })
}

// ---- Layout pieces ----

/** Page gutter shared by every screen, so text columns line up like a printed page. */
val Gutter = 20.dp

/** A hairline rule (half a dp, in a faint tone), the main separator in place of cards and filled surfaces. */
@Composable
fun Rule(modifier: Modifier = Modifier) {
    val t = LocalAppTheme.current
    Box(modifier.fillMaxWidth().height(0.5.dp).background(t.colors.rule))
}

/**
 * A soft, warm shadow for layers that sit above the page (the bottom dock, menus, large covers).
 * Kept faint: the paper should read as lifted, not as a material card.
 */
fun Modifier.softShadow(elevation: Dp, shape: Shape = RectangleShape, strength: Float = 1f): Modifier = composed {
    val t = LocalAppTheme.current
    shadow(
        elevation, shape, clip = false,
        ambientColor = t.colors.shadow.copy(alpha = 0.10f * strength),
        spotColor = t.colors.shadow.copy(alpha = 0.22f * strength),
    )
}

/**
 * A shadow cast upward, for layers docked at the bottom of the screen. Platform elevation shadows fall
 * downward (the light sits above the screen), so a bottom bar's top edge would get almost none; this draws
 * a short fading band above the layer instead.
 */
fun Modifier.upwardShadow(height: Dp = 14.dp): Modifier = composed {
    val t = LocalAppTheme.current
    val tint = t.colors.shadow
    // On dark paper a faint shadow vanishes: it needs to be deeper and taller, and the layer's top edge
    // gets a hairline of light, like the lit edge of a raised sheet.
    val dark = t.colors.isDark
    val strength = if (dark) 5f else 1f
    val tall = if (dark) 1.6f else 1f
    val edge = t.colors.ink.copy(alpha = 0.08f)
    drawBehind {
        val h = height.toPx() * tall
        drawRect(
            Brush.verticalGradient(
                0f to tint.copy(alpha = 0f),
                0.7f to tint.copy(alpha = (0.035f * strength).coerceAtMost(1f)),
                1f to tint.copy(alpha = (0.08f * strength).coerceAtMost(1f)),
                startY = -h, endY = 0f,
            ),
            topLeft = Offset(0f, -h),
            size = Size(size.width, h),
        )
    }.drawWithContent {
        drawContent()
        if (dark) drawRect(edge, size = Size(size.width, 1.dp.toPx()))
    }
}

/**
 * One line of text that never wraps or ellipsizes: when it does not fit it scrolls sideways (a marquee).
 * The right end always fades; the left end fades only while the text is moving past it, so the line
 * reads clean while it waits at its start. Text that fits stays still and unfaded.
 */
@Composable
fun MarqueeText(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier, center: Boolean = false) {
    BoxWithConstraints(modifier) {
        val measurer = rememberTextMeasurer()
        val maxPx = constraints.maxWidth
        val textPx = remember(text, style) { measurer.measure(text, style, maxLines = 1, softWrap = false).size.width }
        if (maxPx == Constraints.Infinity || textPx <= maxPx) {
            Text(
                text, style = style, color = color, maxLines = 1, softWrap = false,
                textAlign = if (center) TextAlign.Center else null,
                modifier = if (center) Modifier.fillMaxWidth() else Modifier,
            )
            return@BoxWithConstraints
        }
        val density = LocalDensity.current
        val gapPx = with(density) { MarqueeGap.toPx() }
        val edgePx = with(density) { MarqueeEdge.toPx() }
        val cycle = textPx + gapPx
        val offset = remember(text) { Animatable(0f) }
        LaunchedEffect(text, cycle) {
            val millis = (cycle / with(density) { MarqueeSpeed.toPx() } * 1000).toInt()
            offset.snapTo(0f)
            delay(1600)
            while (true) {
                offset.animateTo(cycle, tween(millis, easing = LinearEasing))
                offset.snapTo(0f) // the second copy now sits exactly where the first started
                delay(2400)
            }
        }
        Row(
            Modifier.fillMaxWidth().clipToBounds()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    val o = offset.value
                    // Left fade: none at rest, full once the text has moved an edge's width, easing out again
                    // as the next copy arrives at the start.
                    val left = (minOf(o, cycle - o) / edgePx).coerceIn(0f, 1f)
                    val f = (edgePx / size.width).coerceIn(0f, 0.5f)
                    drawRect(
                        Brush.horizontalGradient(
                            0f to Color.Black.copy(alpha = 1f - left), f to Color.Black,
                            1f - f to Color.Black, 1f to Color.Transparent,
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                },
        ) {
            Row(Modifier.wrapContentWidth(Alignment.Start, unbounded = true).graphicsLayer { translationX = -offset.value }) {
                Text(text, style = style, color = color, maxLines = 1, softWrap = false)
                Spacer(Modifier.width(MarqueeGap))
                Text(text, style = style, color = color, maxLines = 1, softWrap = false)
            }
        }
    }
}

private val MarqueeGap = 40.dp
private val MarqueeEdge = 14.dp
/** Scroll speed per second. */
private val MarqueeSpeed = 28.dp

/** Fades content out towards both ends (left/right, or top/bottom when [vertical]) over [edge]. */
fun Modifier.fadeEdges(edge: Dp, vertical: Boolean = false): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val length = if (vertical) size.height else size.width
            val f = (edge.toPx() / length).coerceIn(0f, 0.5f)
            val stops = arrayOf(0f to Color.Transparent, f to Color.Black, 1f - f to Color.Black, 1f to Color.Transparent)
            val brush = if (vertical) Brush.verticalGradient(*stops) else Brush.horizontalGradient(*stops)
            drawRect(brush, blendMode = BlendMode.DstIn)
        }

/** A short rule that opens a section, like the dash above a magazine heading. Quieter than a full-width line. */
@Composable
fun ShortRule() {
    val t = LocalAppTheme.current
    Box(Modifier.width(28.dp).height(1.dp).background(t.colors.inkMuted.copy(alpha = 0.5f)))
}

/** A screen's title, set large like a masthead, with an optional italic line above it. */
@Composable
fun Masthead(title: String, kicker: String? = null, trailing: (@Composable () -> Unit)? = null) {
    val t = LocalAppTheme.current
    Row(
        Modifier.fillMaxWidth().padding(start = Gutter, end = 8.dp, top = 24.dp, bottom = 8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Column(Modifier.weight(1f)) {
            if (kicker != null) Text(kicker, style = t.type.byline, color = t.colors.inkMuted)
            Text(title, style = t.type.masthead, color = t.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing?.invoke()
    }
}

/** Section title: a semi-bold heading under a short rule. */
@Composable
fun SectionTitle(text: String) {
    val t = LocalAppTheme.current
    Column(Modifier.padding(start = Gutter, end = Gutter, top = 36.dp, bottom = 12.dp)) {
        ShortRule()
        Spacer(Modifier.height(12.dp))
        Text(text, style = t.type.section, color = t.colors.ink)
    }
}

/** Small uppercase label with wide tracking, for settings headers and kickers. */
@Composable
fun Label(text: String, modifier: Modifier = Modifier, color: Color? = null) {
    val t = LocalAppTheme.current
    Text(text.uppercase(), style = t.type.label, color = color ?: t.colors.inkMuted, modifier = modifier)
}

@Composable
fun Artwork(url: String?, modifier: Modifier = Modifier) {
    val t = LocalAppTheme.current
    AsyncImage(
        model = url,
        contentDescription = null,
        // Crop: video thumbnails are 16:9 and would otherwise sit letterboxed inside the square.
        contentScale = ContentScale.Crop,
        modifier = modifier.clip(t.shapes.artwork).background(t.colors.sheet),
    )
}

@Composable
fun TrackRow(
    track: Track,
    onClick: () -> Unit,
    showArtwork: Boolean = true,
    /** Album pages: the track number in place of the cover, like a table of contents. */
    number: Int? = null,
    showDuration: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    val t = LocalAppTheme.current
    val menu = LocalTrackMenu.current
    val haptics = LocalHapticFeedback.current
    Row(
        Modifier.fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClickLabel = stringResource(R.string.track_options),
                onLongClick = menu?.let { m -> { haptics.performHapticFeedback(HapticFeedbackType.LongPress); m.open(track) } },
            )
            .padding(horizontal = Gutter, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            number != null -> {
                Text(
                    number.toString(), style = t.type.caption, color = t.colors.inkMuted,
                    modifier = Modifier.widthIn(min = 28.dp),
                )
            }
            showArtwork -> {
                Artwork(track.thumbnailUrl, Modifier.size(48.dp))
                Spacer(Modifier.width(14.dp))
            }
        }
        Column(Modifier.weight(1f)) {
            MarqueeText(track.title, t.type.title, t.colors.ink)
            Spacer(Modifier.height(5.dp))
            val by = listOfNotNull(track.artists.ifEmpty { null }, track.album.takeIf { showArtwork && number == null })
                .joinToString(" · ")
            if (by.isNotEmpty()) {
                MarqueeText(by, t.type.byline, t.colors.inkMuted)
            }
        }
        if (trailing != null) {
            trailing()
        } else {
            // Offline status (downloading / downloaded) stays visible on every list.
            val state = menu?.let { downloadState(listOf(track), it.downloads) } ?: DownloadState.None
            if (state !is DownloadState.None) {
                Spacer(Modifier.width(12.dp))
                DownloadGlyph(state, 16.dp, tint = t.colors.inkMuted)
            }
            if (showDuration) track.durationText?.let {
                Spacer(Modifier.width(12.dp))
                Text(it, style = t.type.caption, color = t.colors.inkMuted)
            }
        }
    }
}

/**
 * Short confirmations ("Added to queue") drawn by the app itself, in its own type and colours:
 * a system Toast would carry the launcher's (possibly stale) icon and the system's styling.
 */
class Notices {
    var text by mutableStateOf<String?>(null)
        private set
    var seq by mutableIntStateOf(0)
        private set

    fun show(message: String) {
        text = message
        seq++
    }

    fun hide() { text = null }
}

val LocalNotices = staticCompositionLocalOf { Notices() }

/** Shows the latest notice for two seconds: a small slip of ink with paper-coloured type. */
@Composable
fun NoticeHost(notices: Notices, modifier: Modifier = Modifier) {
    val t = LocalAppTheme.current
    var shown by remember { mutableStateOf("") }
    LaunchedEffect(notices.seq) {
        notices.text?.let { shown = it; delay(2000); notices.hide() }
    }
    AnimatedVisibility(
        visible = notices.text != null,
        modifier = modifier,
        enter = fadeIn(tween(160)) + slideInVertically(tween(200)) { it / 3 },
        exit = fadeOut(tween(220)),
    ) {
        Text(
            shown,
            style = t.type.byline.copy(fontSize = 14.sp, lineHeight = 20.sp), color = t.colors.paper,
            modifier = Modifier
                .shadow(10.dp, t.shapes.button, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.25f))
                .clip(t.shapes.button).background(t.colors.ink)
                .padding(horizontal = 18.dp, vertical = 11.dp),
        )
    }
}

/**
 * "Add to playlist": the account's playlists to pick from, with "New playlist" on top, which turns the
 * sheet into a name field. Adding tells the result in a notice; a song already there is not added twice.
 */
@Composable
fun PlaylistPickerSheet(
    track: Track,
    loadTargets: suspend () -> List<PlaylistTarget>,
    add: suspend (PlaylistTarget) -> Boolean,
    create: suspend (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val t = LocalAppTheme.current
    val notices = LocalNotices.current
    val scope = rememberCoroutineScope()
    var targets by remember { mutableStateOf<List<PlaylistTarget>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val added = stringResource(R.string.added_to_playlist)
    val already = stringResource(R.string.already_in_playlist)
    val created = stringResource(R.string.playlist_created)
    val error = stringResource(R.string.playlist_error)
    LaunchedEffect(track.videoId) {
        targets = try { loadTargets() } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            failed = true; emptyList()
        }
    }
    PaperSheet(onDismiss, header = { SheetTitle(stringResource(if (naming) R.string.new_playlist else R.string.add_to_playlist)) }) { close ->
        fun run(work: suspend () -> String) {
            if (busy) return
            busy = true
            scope.launch {
                val msg = try { work() } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    error
                }
                busy = false
                notices.show(msg)
                close()
            }
        }
        if (naming) {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { focus.requestFocus() }
            val style = t.type.body.copy(fontSize = 19.sp, lineHeight = 28.sp, color = t.colors.ink)
            val submit = { if (name.isNotBlank()) run { create(name); created.format(name.trim()) } }
            Column(Modifier.padding(horizontal = Gutter)) {
                BasicTextField(
                    value = name, onValueChange = { name = it.take(150) }, singleLine = true, textStyle = style,
                    cursorBrush = SolidColor(t.colors.ink),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, capitalization = KeyboardCapitalization.Sentences),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).padding(vertical = 10.dp),
                    decorationBox = { inner ->
                        if (name.isEmpty()) Text(stringResource(R.string.playlist_name_hint), style = style, color = t.colors.inkMuted)
                        inner()
                    },
                )
                Rule()
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.playlist_private_note), style = t.type.caption, color = t.colors.inkMuted)
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SheetButton(stringResource(R.string.cancel), filled = false, modifier = Modifier.weight(1f)) { naming = false }
                    SheetButton(stringResource(R.string.create), filled = true, enabled = name.isNotBlank() && !busy, modifier = Modifier.weight(1f)) { submit() }
                }
                Spacer(Modifier.height(8.dp))
            }
            return@PaperSheet
        }
        Rule(Modifier.padding(horizontal = Gutter))
        SheetRow(stringResource(R.string.new_playlist), icon = AppIcons.Plus) { naming = true }
        val list = targets
        when {
            list == null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { Spinner() }
            failed -> Text(error, style = t.type.byline, color = t.colors.inkMuted, modifier = Modifier.padding(horizontal = Gutter, vertical = 16.dp))
            else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                items(list, key = { it.id }) { p ->
                    Rule(Modifier.padding(horizontal = Gutter))
                    SheetRow(p.title, icon = AppIcons.Queue, enabled = !busy) {
                        run { if (add(p)) added.format(p.title) else already.format(p.title) }
                    }
                }
            }
        }
    }
}

/** A square-cornered text button for sheets, in the style of the Play/Shuffle tiles. */
@Composable
private fun SheetButton(text: String, filled: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val t = LocalAppTheme.current
    Box(
        modifier.height(44.dp).clip(t.shapes.button)
            .then(if (filled) Modifier.background(if (enabled) t.colors.ink else t.colors.rule) else Modifier.border(1.dp, t.colors.rule, t.shapes.button))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = t.type.byline.copy(fontWeight = FontWeight.Medium), color = if (filled) t.colors.paper else t.colors.ink)
    }
}

/** What a long press on a track row needs: the offline state of tracks and a way to open the track's menu. */
class TrackMenu(val downloads: List<DownloadItem>, val open: (Track) -> Unit)

/** Provided once at the top of the app, so every track row anywhere gets the long-press menu. */
val LocalTrackMenu = staticCompositionLocalOf<TrackMenu?> { null }

/** A bottom sheet on paper: a short kicker title, then rows separated by hairlines. [content] gets a close function. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaperSheet(onDismiss: () -> Unit, header: @Composable () -> Unit, content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    val t = LocalAppTheme.current
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val close: () -> Unit = { scope.launch { state.hide() }.invokeOnCompletion { onDismiss() } }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        containerColor = t.colors.paper,
        contentColor = t.colors.ink,
        shape = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp),
        tonalElevation = 0.dp,
        dragHandle = {
            Box(Modifier.padding(top = 12.dp, bottom = 4.dp).size(width = 32.dp, height = 3.dp).background(t.colors.rule))
        },
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp)) {
            header()
            content(close)
        }
    }
}

/** The kicker heading of a [PaperSheet]. */
@Composable
fun SheetTitle(text: String) {
    val t = LocalAppTheme.current
    Text(
        text.uppercase(),
        style = t.type.kicker.copy(fontSize = 15.sp, letterSpacing = 0.12.em), color = t.colors.inkMuted,
        modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp), textAlign = TextAlign.Center,
    )
}

/** One choice in a [PaperSheet], with an optional leading icon (or any small leading content). */
@Composable
fun SheetRow(
    text: String,
    color: Color = LocalAppTheme.current.colors.ink,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val t = LocalAppTheme.current
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(horizontal = Gutter, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null || icon != null) {
            Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                leading?.invoke() ?: Icon(icon!!, null, tint = if (enabled) color else t.colors.inkMuted, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(16.dp))
        }
        Text(text, style = t.type.body.copy(fontSize = 16.sp, lineHeight = 24.sp), color = if (enabled) color else t.colors.inkMuted)
    }
}

/** The long-press menu of a track: its cover, title and artists, then play next / add to queue / download. */
@Composable
fun TrackMenuSheet(
    track: Track,
    downloads: List<DownloadItem>,
    controller: MediaController?,
    onDownload: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onDismiss: () -> Unit,
) {
    val t = LocalAppTheme.current
    val notices = LocalNotices.current
    val queuedNext = stringResource(R.string.queued_next)
    val queuedEnd = stringResource(R.string.queued_end)
    PaperSheet(onDismiss, header = {
        Row(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Artwork(track.thumbnailUrl, Modifier.size(52.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                MarqueeText(track.title, t.type.title, t.colors.ink)
                if (track.artists.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    MarqueeText(track.artists, t.type.byline, t.colors.inkMuted)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
    }) { close ->
        Rule(Modifier.padding(horizontal = Gutter))
        SheetRow(stringResource(R.string.play_next), icon = AppIcons.PlayNext) {
            controller?.playNext(listOf(track))
            notices.show(queuedNext)
            close()
        }
        Rule(Modifier.padding(horizontal = Gutter))
        SheetRow(stringResource(R.string.add_to_queue), icon = AppIcons.AddToQueue) {
            controller?.addToQueue(listOf(track))
            notices.show(queuedEnd)
            close()
        }
        Rule(Modifier.padding(horizontal = Gutter))
        // Close this sheet first; the playlist picker opens as its own sheet.
        SheetRow(stringResource(R.string.add_to_playlist), icon = AppIcons.AddToPlaylist) { onAddToPlaylist(track) }
        Rule(Modifier.padding(horizontal = Gutter))
        val state = downloadState(listOf(track), downloads)
        SheetRow(
            stringResource(
                when (state) {
                    DownloadState.None -> R.string.download
                    is DownloadState.Active -> R.string.downloading
                    DownloadState.Done -> R.string.downloaded
                },
            ),
            enabled = state is DownloadState.None,
            leading = { DownloadGlyph(state, 20.dp, tint = if (state is DownloadState.None) t.colors.ink else t.colors.inkMuted) },
        ) {
            onDownload(track)
            close()
        }
    }
}

/** Square cover with its caption, for albums and playlists (and songs shown as cards on Home). */
@Composable
fun SquareCard(title: String, subtitle: String, imageUrl: String?, width: Dp?, onClick: () -> Unit) {
    val t = LocalAppTheme.current
    Column((if (width != null) Modifier.width(width) else Modifier.fillMaxWidth()).clickable(onClick = onClick)) {
        Artwork(imageUrl, Modifier.fillMaxWidth().aspectRatio(1f))
        Spacer(Modifier.height(10.dp))
        MarqueeText(title, t.type.title, t.colors.ink)
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            MarqueeText(subtitle, t.type.byline, t.colors.inkMuted)
        }
    }
}

@Composable
fun CollectionCard(c: Collection, width: Dp?, onClick: () -> Unit) =
    SquareCard(c.title, c.subtitle, c.thumbnailUrl, width, onClick)

/** A row of text tabs: the selected one in semi-bold ink and underlined, the others muted. */
@Composable
fun TextTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val t = LocalAppTheme.current
    // Equal-width cells across the row; the underline spans the whole selected cell.
    Row(Modifier.fillMaxWidth().padding(horizontal = Gutter)) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            Column(
                Modifier.weight(1f).clickable { onSelect(i) }.padding(top = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(label, style = t.type.kicker, color = if (on) t.colors.ink else t.colors.inkMuted, maxLines = 1)
                Spacer(Modifier.height(8.dp))
                Box(Modifier.height(1.dp).fillMaxWidth().background(if (on) t.colors.ink else Color.Transparent))
            }
        }
    }
}

/** Icon button. [outlined]: a thin ink circle around it (the main play button). */
@Composable
fun IconButton(
    icon: ImageVector,
    onClick: () -> Unit,
    size: Dp = 44.dp,
    outlined: Boolean = false,
    tint: Color? = null,
    contentDescription: String? = null,
) {
    val t = LocalAppTheme.current
    Box(
        Modifier.size(size).clip(CircleShape)
            .then(if (outlined) Modifier.border(1.dp, t.colors.ink, CircleShape) else Modifier)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon, contentDescription = contentDescription, tint = tint ?: t.colors.ink,
            modifier = Modifier.size(if (outlined) size * 0.4f else (size * 0.5f).coerceAtMost(24.dp)),
        )
    }
}

/** Text button with an optional icon. [filled]: ink background (the primary action on a page). */
@Composable
fun InkButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    filled: Boolean = false,
) {
    val t = LocalAppTheme.current
    val fg = if (filled) t.colors.paper else t.colors.ink
    Row(
        modifier.clip(t.shapes.button)
            .then(if (filled) Modifier.background(t.colors.ink) else Modifier.border(1.dp, t.colors.rule, t.shapes.button))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = fg, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = t.type.button, color = fg)
    }
}

/**
 * A page's actions on a list of songs, as one row of equal square icon buttons:
 * Play (filled), Shuffle, Play next and Download.
 */
@Composable
fun ListActions(
    tracks: List<Track>,
    controller: MediaController?,
    downloads: List<DownloadItem> = emptyList(),
    onDownload: (() -> Unit)? = null,
) {
    val notices = LocalNotices.current
    val queued = stringResource(R.string.queued_next)
    Row(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        IconTile(AppIcons.Play, stringResource(R.string.play), filled = true) { controller?.playQueue(tracks) }
        IconTile(AppIcons.Shuffle, stringResource(R.string.shuffle)) { controller?.playQueue(tracks, shuffle = true) }
        IconTile(AppIcons.PlayNext, stringResource(R.string.play_next)) {
            controller?.playNext(tracks)
            notices.show(queued)
        }
        if (onDownload != null) {
            val state = downloadState(tracks, downloads)
            IconTile(
                AppIcons.Download, stringResource(R.string.download_all), enabled = state is DownloadState.None,
                content = { DownloadGlyph(state, 20.dp) }, onClick = onDownload,
            )
        }
    }
}

/** Where a track, or a whole list, stands with offline downloads. */
sealed interface DownloadState {
    data object None : DownloadState
    /** [progress] 0..1, or null while it is still being looked up / queued. */
    data class Active(val progress: Float?) : DownloadState
    data object Done : DownloadState
}

/** The state of [tracks] together: done when all are, downloading while any is, else none. */
fun downloadState(tracks: List<Track>, downloads: List<DownloadItem>): DownloadState {
    if (tracks.isEmpty()) return DownloadState.None
    val byId = downloads.associateBy { it.track.videoId }
    val items = tracks.map { byId[it.videoId]?.takeUnless { d -> d.failed } }
    return when {
        items.all { it?.done == true } -> DownloadState.Done
        items.any { it != null && !it.done } -> DownloadState.Active(items.sumOf { (it?.percent ?: 0f).toDouble() }.toFloat() / 100f / items.size)
        else -> DownloadState.None
    }
}

/** Download arrow, a thin ring filling up while it downloads, or a check once it is offline. */
@Composable
fun DownloadGlyph(state: DownloadState, size: Dp, tint: Color = LocalAppTheme.current.colors.ink) {
    val t = LocalAppTheme.current
    when (state) {
        DownloadState.None -> Icon(AppIcons.Download, null, tint = tint, modifier = Modifier.size(size))
        DownloadState.Done -> Icon(AppIcons.Downloaded, null, tint = tint, modifier = Modifier.size(size))
        is DownloadState.Active -> {
            val stroke = 1.5.dp
            val ring = Modifier.size(size * 0.85f)
            if (state.progress == null || state.progress <= 0f) {
                CircularProgressIndicator(ring, color = tint, strokeWidth = stroke, trackColor = t.colors.rule)
            } else {
                val shown by animateFloatAsState(state.progress.coerceIn(0f, 1f), label = "download")
                CircularProgressIndicator({ shown }, ring, color = tint, strokeWidth = stroke, trackColor = t.colors.rule, gapSize = 0.dp)
            }
        }
    }
}

/** A square-cornered button holding just an icon, sharing its row's width evenly. [filled]: the primary action. */
@Composable
private fun RowScope.IconTile(
    icon: ImageVector,
    description: String,
    filled: Boolean = false,
    enabled: Boolean = true,
    content: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val t = LocalAppTheme.current
    Box(
        Modifier.weight(1f).height(44.dp).clip(t.shapes.button)
            .then(if (filled) Modifier.background(t.colors.ink) else Modifier.border(1.dp, t.colors.rule, t.shapes.button))
            .clickable(enabled = enabled, onClickLabel = description, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        content?.invoke() ?: Icon(icon, null, tint = if (filled) t.colors.paper else t.colors.ink, modifier = Modifier.size(20.dp))
    }
}

/** One choice among a few, as a row of the same square buttons used for Play/Shuffle; the chosen one is filled. */
@Composable
fun ChoiceButtons(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    // Equal widths: the options read as one control, not three buttons of different sizes.
    Row(Modifier.fillMaxWidth().padding(horizontal = Gutter), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { i, label -> InkButton(label, { onSelect(i) }, Modifier.weight(1f), filled = i == selected) }
    }
}

/**
 * An on/off switch in the same square idiom as the buttons: a rectangular track with a square knob.
 * On: ink track, paper knob on the right. Off: outlined track, muted knob on the left.
 */
@Composable
fun SquareSwitch(on: Boolean, onChange: (Boolean) -> Unit) {
    val t = LocalAppTheme.current
    val knob by animateDpAsState(if (on) 22.dp else 4.dp, label = "knob")
    Box(
        Modifier.size(width = 44.dp, height = 24.dp).clip(t.shapes.button)
            .then(if (on) Modifier.background(t.colors.ink) else Modifier.border(1.dp, t.colors.inkMuted, t.shapes.button))
            .clickable { onChange(!on) },
    ) {
        Box(
            Modifier.offset { IntOffset(knob.roundToPx(), 0) }.align(Alignment.CenterStart).size(18.dp)
                .clip(t.shapes.button).background(if (on) t.colors.paper else t.colors.inkMuted),
        )
    }
}

/** A thin spinner in ink. */
@Composable
fun Spinner(modifier: Modifier = Modifier) {
    val t = LocalAppTheme.current
    CircularProgressIndicator(modifier.size(28.dp), color = t.colors.ink, strokeWidth = 1.5.dp, trackColor = Color.Transparent)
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
            state.loading -> Spinner(Modifier.align(Alignment.Center))
            state.error != null -> Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(state.error.orEmpty(), style = t.type.byline, color = t.colors.error, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                InkButton(stringResource(R.string.retry), onRetry)
            }
            data != null -> Text(
                emptyText, style = t.type.byline, color = t.colors.inkMuted, textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(32.dp),
            )
        }
    }
}
