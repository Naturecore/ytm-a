package com.ytma.app.ui

import androidx.annotation.StringRes
import com.ytma.app.R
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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import com.ytma.app.innertube.AccountInfo
import com.ytma.app.innertube.Collection
import com.ytma.app.playback.PlaybackService
import com.ytma.app.ui.theme.AppThemeProvider
import com.ytma.app.ui.theme.LocalAppTheme

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private var controller by mutableStateOf<MediaController?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleLink(intent)
        setContent {
            AppThemeProvider {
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
                Box(Modifier.fillMaxSize().background(t.colors.background)) {
                    when (val st = auth) {
                        AuthState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = t.colors.accent)
                        is AuthState.SignedOut -> LoginScreen(
                            message = st.error?.let { stringResource(R.string.login_failed, it) }
                                ?: if (st.expired) stringResource(R.string.session_expired) else null,
                            busy = signingIn,
                            onLogin = { login.launch(Intent(this@MainActivity, LoginActivity::class.java)) },
                        )
                        is AuthState.SignedIn -> AppShell(
                            vm = vm,
                            controller = controller,
                            onSignOut = {
                                controller?.run { stop(); clearMediaItems() }
                                vm.signOut()
                            },
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleLink(intent)
    }

    /** Song links: music.youtube.com/watch?v=…, youtube.com/watch?v=…, youtu.be/… */
    private fun handleLink(intent: Intent?) {
        val uri = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.data ?: return
        val id = if (uri.host == "youtu.be") uri.pathSegments.firstOrNull() else uri.getQueryParameter("v")
        if (id != null && VIDEO_ID.matches(id)) vm.pendingLink.value = id
    }

    override fun onStart() {
        super.onStart()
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

private enum class Tab(@StringRes val label: Int) { HOME(R.string.tab_home), LIBRARY(R.string.tab_library), SEARCH(R.string.tab_search) }

/** The signed-in app shell: tabs, the detail page stack, the mini player and the now playing screen. */
@Composable
private fun AppShell(vm: MainViewModel, controller: MediaController?, onSignOut: () -> Unit) {
    val t = LocalAppTheme.current
    val account by vm.account.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // Stack of open album/playlist pages (a simple stand-in for a navigation library).
    val stack = remember { mutableStateListOf<Collection>() }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    val player = controller?.let { rememberPlayerState(it) }

    val open: (Collection) -> Unit = { c -> vm.openPage(c); stack.add(c) }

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
    BackHandler(enabled = expanded || settingsOpen || stack.isNotEmpty()) {
        when {
            expanded -> expanded = false
            settingsOpen -> settingsOpen = false
            else -> stack.removeAt(stack.lastIndex)
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            Box(Modifier.weight(1f)) {
                val top = stack.lastOrNull()
                if (settingsOpen) {
                    SettingsScreen(vm, onBack = { settingsOpen = false }, onSignOut = { settingsOpen = false; onSignOut() })
                } else if (top != null) {
                    CollectionScreen(top, vm, controller, onBack = { stack.removeAt(stack.lastIndex) })
                } else {
                    Column(Modifier.fillMaxSize()) {
                        if (tab != Tab.SEARCH.ordinal) AccountBar(account, onSettings = { settingsOpen = true })
                        Box(Modifier.weight(1f)) {
                            when (Tab.entries[tab]) {
                                Tab.HOME -> HomeTab(vm, controller, open)
                                Tab.LIBRARY -> LibraryTab(vm, controller, open)
                                Tab.SEARCH -> SearchTab(vm, controller)
                            }
                        }
                    }
                }
            }
            if (player != null) MiniPlayer(player, onExpand = { expanded = true })
            TabBar(tab) { tab = it; stack.clear(); settingsOpen = false }
        }
        AnimatedVisibility(
            visible = expanded && player != null && player.hasItem,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            if (player != null) NowPlaying(player, vm, onCollapse = { expanded = false })
        }
    }
}

@Composable
private fun TabBar(selected: Int, onSelect: (Int) -> Unit) {
    val t = LocalAppTheme.current
    Row(
        Modifier.fillMaxWidth().background(t.colors.surface).padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        Tab.entries.forEach { tab ->
            val on = tab.ordinal == selected
            Text(
                stringResource(tab.label),
                color = if (on) t.colors.accent else t.colors.onSurfaceMuted,
                fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).clip(t.shapes.button).clickable { onSelect(tab.ordinal) }.padding(vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun LoginScreen(message: String?, busy: Boolean, onLogin: () -> Unit) {
    val t = LocalAppTheme.current
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("YTM-A", color = t.colors.onSurface, fontSize = 32.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.login_intro),
            color = t.colors.onSurfaceMuted, textAlign = TextAlign.Center, fontSize = 14.sp,
        )
        Spacer(Modifier.height(32.dp))
        if (busy) {
            CircularProgressIndicator(color = t.colors.accent)
        } else {
            Box(
                Modifier.clip(t.shapes.button).background(t.colors.accent).clickable(onClick = onLogin)
                    .padding(horizontal = 28.dp, vertical = 14.dp),
            ) { Text(stringResource(R.string.login_button), color = t.colors.onAccent, fontWeight = FontWeight.Bold) }
        }
        message?.let {
            Spacer(Modifier.height(20.dp))
            Text(it, color = t.colors.error, textAlign = TextAlign.Center, fontSize = 14.sp)
        }
    }
}

@Composable
private fun AccountBar(account: AccountInfo?, onSettings: () -> Unit) {
    val t = LocalAppTheme.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(
            model = account?.photoUrl, contentDescription = null,
            modifier = Modifier.size(32.dp).clip(CircleShape).background(t.colors.surfaceHigh),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            account?.name ?: "…", color = t.colors.onSurface, fontWeight = FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        IconButton(AppIcons.Settings, onSettings, tint = t.colors.onSurfaceMuted)
    }
}
