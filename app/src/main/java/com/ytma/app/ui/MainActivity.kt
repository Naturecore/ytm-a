package com.ytma.app.ui

import androidx.annotation.StringRes
import com.ytma.app.R
import com.ytma.app.YtmApp
import androidx.compose.ui.res.stringResource
import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import com.ytma.app.innertube.Track
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.vector.ImageVector
import com.ytma.app.ui.theme.Themes
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.flow.filterNotNull
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import coil3.compose.AsyncImage
import com.google.common.util.concurrent.MoreExecutors
import com.ytma.app.auth.AuthState
import com.ytma.app.auth.LoginActivity
import com.ytma.app.innertube.ArtistRef
import com.ytma.app.innertube.Collection
import com.ytma.app.playback.PlaybackService
import com.ytma.app.ui.theme.AppThemeProvider
import com.ytma.app.ui.theme.LocalAppTheme

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private var controller by mutableStateOf<MediaController?>(null)
    /** Screen requested by the launching intent ([EXTRA_OPEN]): a tab name or "player". Consumed by the shell. */
    private var openRequest by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleLink(intent)
        openRequest = intent?.getStringExtra(EXTRA_OPEN)
        setContent {
            val themeChoice by vm.settings.theme.state.collectAsStateWithLifecycle()
            val dark = isDarkTheme(themeChoice, isSystemInDarkTheme())
            // Status and navigation bar icons follow the app's paper colour, not the system theme.
            LaunchedEffect(dark) {
                val bars = if (dark) SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                else SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
            }
            AppThemeProvider(if (dark) Themes.Ink else Themes.Paper) {
                val auth by vm.authState.collectAsStateWithLifecycle()
                val signingIn by vm.signingIn.collectAsStateWithLifecycle()
                val login = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
                    vm.onLoginResult(r.data?.getStringExtra(LoginActivity.EXTRA_COOKIE)?.takeIf { r.resultCode == Activity.RESULT_OK })
                }
                // Notification permission (Android 13+): only asked on the first download, so its progress shows.
                val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
                LaunchedEffect(Unit) {
                    vm.askNotifications.collect {
                        if (Build.VERSION.SDK_INT >= 33 &&
                            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        ) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
                val t = LocalAppTheme.current
                Box(Modifier.fillMaxSize().background(t.colors.paper)) {
                    when (val st = auth) {
                        AuthState.Loading -> Spinner(Modifier.align(Alignment.Center))
                        is AuthState.SignedOut -> LoginScreen(
                            message = st.error?.let { stringResource(R.string.login_failed, it) }
                                ?: if (st.expired) stringResource(R.string.session_expired) else null,
                            busy = signingIn,
                            onLogin = { login.launch(Intent(this@MainActivity, LoginActivity::class.java)) },
                        )
                        is AuthState.SignedIn -> {
                            // One long-press menu for every track row in the app.
                            val downloads by vm.downloads.collectAsStateWithLifecycle()
                            var menuTrack by remember { mutableStateOf<Track?>(null) }
                            var playlistTrack by remember { mutableStateOf<Track?>(null) }
                            val menu = remember(downloads) { TrackMenu(downloads) { menuTrack = it } }
                            val notices = remember { Notices() }
                            CompositionLocalProvider(LocalTrackMenu provides menu, LocalNotices provides notices) {
                                AppShell(
                                    vm = vm,
                                    controller = controller,
                                    openRequest = openRequest,
                                    onOpenHandled = { openRequest = null },
                                    onSignOut = {
                                        controller?.run { stop(); clearMediaItems() }
                                        vm.signOut()
                                    },
                                )
                            }
                            CompositionLocalProvider(LocalNotices provides notices) {
                                menuTrack?.let { tr ->
                                    TrackMenuSheet(
                                        tr, downloads, controller, onDownload = vm::download,
                                        onAddToPlaylist = { menuTrack = null; playlistTrack = it },
                                        onDismiss = { menuTrack = null },
                                    )
                                }
                                playlistTrack?.let { tr ->
                                    PlaylistPickerSheet(
                                        tr,
                                        loadTargets = { vm.playlistTargets(tr.videoId) },
                                        add = { vm.addToPlaylist(it, tr) },
                                        create = { vm.createPlaylist(it, tr) },
                                        onDismiss = { playlistTrack = null },
                                    )
                                }
                            }
                            // Above the mini player and the tab bar.
                            NoticeHost(notices, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 150.dp))
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleLink(intent)
        intent.getStringExtra(EXTRA_OPEN)?.let { openRequest = it }
    }

    /** Song links: music.youtube.com/watch?v=…, youtube.com/watch?v=…, youtu.be/… */
    private fun handleLink(intent: Intent?) {
        val uri = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.data ?: return
        val id = if (uri.host == "youtu.be") uri.pathSegments.firstOrNull() else uri.getQueryParameter("v")
        if (id != null && VIDEO_ID.matches(id)) vm.pendingLink.value = id
    }

    override fun onStart() {
        super.onStart()
        // Downloads left unfinished when the app was killed continue once it is back in front.
        (application as YtmApp).downloads.resumePending()
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val future = MediaController.Builder(this, token).buildAsync()
        future.addListener({ controller = future.get() }, MoreExecutors.directExecutor())
    }

    override fun onStop() {
        controller?.release()
        controller = null
        super.onStop()
    }
}

private val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")

/** Optional launch extra choosing the first screen: home, search, library, settings or player (for shortcuts). */
const val EXTRA_OPEN = "com.ytma.app.extra.OPEN"

private enum class Tab(@StringRes val label: Int, val icon: ImageVector) {
    HOME(R.string.tab_home, AppIcons.Home),
    SEARCH(R.string.tab_search, AppIcons.Search),
    LIBRARY(R.string.tab_library, AppIcons.Library),
    SETTINGS(R.string.tab_settings, AppIcons.Settings),
}

/** The signed-in app shell: tabs, the detail page stack, the mini player and the now playing screen. */
@Composable
private fun AppShell(
    vm: MainViewModel,
    controller: MediaController?,
    openRequest: String?,
    onOpenHandled: () -> Unit,
    onSignOut: () -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // Stack of open detail pages (a simple stand-in for a navigation library).
    val stack = remember { mutableStateListOf<Page>() }
    var expanded by rememberSaveable { mutableStateOf(false) }
    // Kept here, not in the sheet, so lyrics stay open when now playing is closed and reopened.
    var showLyrics by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val player = controller?.let { rememberPlayerState(it) }

    val open: (Collection) -> Unit = { c -> vm.openPage(c); stack.add(Page.Album(c)) }
    val openArtist: (ArtistRef) -> Unit = { a -> vm.openArtist(a); stack.add(Page.Artist(a)) }

    LaunchedEffect(openRequest, player?.hasItem) {
        val req = openRequest ?: return@LaunchedEffect
        if (req == "player") {
            if (player?.hasItem != true) return@LaunchedEffect // wait until the player is connected
            expanded = true
        } else {
            when {
                // "album:MPREb_…" / "artist:UC…": open that page directly.
                req.startsWith("album:") -> { open(Collection(Collection.Kind.ALBUM, req.substringAfter(':'), "", "", null)); expanded = false }
                req.startsWith("artist:") -> { openArtist(ArtistRef(req.substringAfter(':'), "")); expanded = false }
                else -> Tab.entries.firstOrNull { it.name.equals(req, ignoreCase = true) }?.let { tab = it.ordinal; stack.clear(); expanded = false }
            }
        }
        onOpenHandled()
    }

    // A link opened with the app: play that track with its radio once the player is ready, then open now playing.
    // Keyed on the controller only: clearing pendingLink must not cancel the radio load in flight.
    LaunchedEffect(controller) {
        val c = controller ?: return@LaunchedEffect
        vm.pendingLink.filterNotNull().collect { id ->
            vm.pendingLink.value = null
            val queue = vm.linkQueue(id)
            if (queue.isNotEmpty()) {
                c.playQueue(queue)
                expanded = true
            }
        }
    }
    BackHandler(enabled = expanded || stack.isNotEmpty()) {
        if (expanded) expanded = false else stack.removeAt(stack.lastIndex)
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            Box(Modifier.weight(1f)) {
                val top = stack.lastOrNull()
                val back = { stack.removeAt(stack.lastIndex); Unit }
                if (top != null) {
                    when (top) {
                        is Page.Album -> CollectionScreen(top.collection, vm, controller, back, openArtist)
                        is Page.Artist -> ArtistScreen(top.ref, vm, controller, back, open, openArtist)
                    }
                } else {
                    when (Tab.entries[tab]) {
                        Tab.HOME -> HomeTab(vm, controller, open, openArtist)
                        Tab.SEARCH -> SearchTab(vm, controller, open, openArtist)
                        Tab.LIBRARY -> LibraryTab(vm, controller, open)
                        Tab.SETTINGS -> SettingsTab(vm, onSignOut)
                    }
                }
            }
            // The dock (mini player + tabs) floats over the page: a soft shadow above it instead of a rule.
            Column(Modifier.zIndex(1f).upwardShadow().background(LocalAppTheme.current.colors.raised)) {
                if (player != null && player.hasItem) {
                    MiniPlayer(player, onExpand = { expanded = true })
                }
                TabBar(tab) { tab = it; stack.clear() }
            }
        }
        AnimatedVisibility(
            visible = expanded && player != null && player.hasItem,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            // The sheet casts a shadow on the page while it slides in and out.
            // The sheet takes every touch it covers: without this, a tap on its empty space fell through
            // to the page underneath and played whatever track sat there.
            if (player != null) Box(Modifier.softShadow(24.dp).swallowTouches()) { NowPlaying(
                player, vm, showLyrics, { showLyrics = it },
                onCollapse = { expanded = false },
                onOpenArtist = {
                    val id = player.mediaId ?: return@NowPlaying
                    scope.launch {
                        vm.songLinks(id)?.artist?.let { openArtist(it); expanded = false }
                    }
                },
                onOpenAlbum = {
                    val id = player.mediaId ?: return@NowPlaying
                    scope.launch {
                        vm.songLinks(id)?.album?.let { open(it); expanded = false }
                    }
                },
            ) }
        }
    }
}

/** A detail page on the navigation stack. */
private sealed interface Page {
    data class Album(val collection: Collection) : Page
    data class Artist(val ref: ArtistRef) : Page
}

/** Bottom bar: thin icons only; the current tab in ink, the rest muted. */
/** Consumes every pointer event over this element so nothing beneath it receives them. */
// Being hit by a pointer input node is enough to keep a touch from reaching the siblings underneath
// (pointer input is not shared with siblings by default). It must not consume anything: drag detectors
// inside, like the cover/lyrics pager, cancel their touch-slop check when the Final pass is consumed.
private fun Modifier.swallowTouches(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent()
    }
}

@Composable
private fun TabBar(selected: Int, onSelect: (Int) -> Unit) {
    val t = LocalAppTheme.current
    val pill = RoundedCornerShape(50)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        val cell = maxWidth / Tab.entries.size
        // A soft rounded pill marks the current tab and slides straight to the next one.
        val x by animateDpAsState(cell * selected + (cell - PillWidth) / 2, tween(220, easing = FastOutSlowInEasing), label = "tab")
        Box(
            Modifier.offset(x = x).align(Alignment.CenterStart).size(PillWidth, PillHeight)
                .clip(pill).background(t.colors.ink.copy(alpha = 0.07f)),
        )
        Row(Modifier.fillMaxWidth()) {
            Tab.entries.forEach { tab ->
                val on = tab.ordinal == selected
                val color = if (on) t.colors.ink else t.colors.inkMuted
                // Icons only; the label stays as the content description for screen readers.
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Box(
                        // No press ripple: the sliding pill is the feedback, and a ripple under it made the
                        // tab darken and then fade as the two overlapped.
                        Modifier.size(PillWidth, PillHeight).clip(pill).clickable(
                            interactionSource = null, indication = null, role = Role.Tab,
                        ) { onSelect(tab.ordinal) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(tab.icon, stringResource(tab.label), tint = color, modifier = Modifier.size(22.dp))
                    }
                }
            }
        }
    }
}

private val PillWidth = 64.dp
private val PillHeight = 42.dp

@Composable
private fun LoginScreen(message: String?, busy: Boolean, onLogin: () -> Unit) {
    val t = LocalAppTheme.current
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 36.dp, vertical = 48.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Label(stringResource(R.string.login_kicker))
        Spacer(Modifier.height(10.dp))
        Text("YTM-A", style = t.type.masthead.copy(fontSize = 56.sp, lineHeight = 64.sp), color = t.colors.ink)
        Spacer(Modifier.height(20.dp))
        Rule()
        Spacer(Modifier.height(20.dp))
        Text(stringResource(R.string.login_intro), style = t.type.body, color = t.colors.inkMuted)
        Spacer(Modifier.height(36.dp))
        if (busy) Spinner() else InkButton(stringResource(R.string.login_button), onLogin, filled = true)
        message?.let {
            Spacer(Modifier.height(20.dp))
            Text(it, style = t.type.byline, color = t.colors.error)
        }
    }
}
