package com.ytma.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.ytma.app.R
import com.ytma.app.Settings
import com.ytma.app.ui.theme.LocalAppTheme

/** The Settings tab: who is signed in, appearance, playback, lyrics, offline downloads, storage and sign-out. */
@Composable
fun SettingsTab(vm: MainViewModel, onSignOut: () -> Unit) {
    val t = LocalAppTheme.current
    val account by vm.account.collectAsStateWithLifecycle()
    val theme by vm.settings.theme.state.collectAsStateWithLifecycle()
    val highQuality by vm.settings.highQuality.state.collectAsStateWithLifecycle()
    val reportHistory by vm.settings.reportHistory.state.collectAsStateWithLifecycle()
    val normalize by vm.settings.normalize.state.collectAsStateWithLifecycle()
    val lrclib by vm.settings.lrclib.state.collectAsStateWithLifecycle()
    val wifiOnly by vm.settings.wifiOnly.state.collectAsStateWithLifecycle()
    val storage by vm.storage.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.refreshStorage() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Masthead(stringResource(R.string.tab_settings))
        Row(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(
                model = account?.photoUrl, contentDescription = null,
                modifier = Modifier.size(56.dp).clip(t.shapes.avatar).background(t.colors.sheet),
            )
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(account?.name ?: "…", style = t.type.headline, color = t.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stringResource(R.string.account_subtitle), style = t.type.byline, color = t.colors.inkMuted)
            }
        }

        Header(stringResource(R.string.settings_appearance))
        Spacer(Modifier.height(8.dp))
        ChoiceButtons(
            listOf(stringResource(R.string.theme_system), stringResource(R.string.theme_light), stringResource(R.string.theme_dark)),
            selected = theme,
            onSelect = vm.settings.theme::set,
        )

        Header(stringResource(R.string.settings_playback))
        ToggleRow(stringResource(R.string.high_quality_title), stringResource(R.string.high_quality_desc), highQuality, vm.settings.highQuality::set)
        ToggleRow(stringResource(R.string.report_history_title), stringResource(R.string.report_history_desc), reportHistory, vm.settings.reportHistory::set)
        ToggleRow(stringResource(R.string.normalize_title), stringResource(R.string.normalize_desc), normalize, vm.settings.normalize::set)

        Header(stringResource(R.string.settings_lyrics))
        ToggleRow(stringResource(R.string.lrclib_title), stringResource(R.string.lrclib_desc), lrclib, vm.settings.lrclib::set)

        Header(stringResource(R.string.settings_offline))
        ToggleRow(stringResource(R.string.wifi_only_title), stringResource(R.string.wifi_only_desc), wifiOnly, vm::setWifiOnly)
        InfoRow(stringResource(R.string.downloaded_size), formatBytes(storage.first))

        Header(stringResource(R.string.settings_storage))
        InfoRow(stringResource(R.string.cache_size), formatBytes(storage.second))
        Row(Modifier.padding(horizontal = Gutter, vertical = 8.dp)) {
            InkButton(stringResource(R.string.clear_cache), vm::clearRecentCache)
        }

        Spacer(Modifier.height(20.dp))
        Rule(Modifier.padding(horizontal = Gutter))
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onSignOut).padding(horizontal = Gutter, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.material3.Icon(AppIcons.SignOut, null, tint = t.colors.error, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.sign_out), style = t.type.button, color = t.colors.error)
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Header(text: String) {
    val t = LocalAppTheme.current
    Column(Modifier.padding(start = Gutter, end = Gutter, top = 32.dp, bottom = 6.dp)) {
        ShortRule()
        Spacer(Modifier.height(10.dp))
        Text(text, style = t.type.kicker, color = t.colors.ink)
    }
}

@Composable
private fun ToggleRow(title: String, description: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val t = LocalAppTheme.current
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!on) }.padding(horizontal = Gutter, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = t.type.button.copy(fontSize = 15.sp, lineHeight = 22.sp), color = t.colors.ink)
            Spacer(Modifier.height(2.dp))
            Text(description, style = t.type.body.copy(fontSize = 13.sp, lineHeight = 20.sp), color = t.colors.inkMuted)
        }
        Spacer(Modifier.width(16.dp))
        SquareSwitch(on, onChange)
    }
}

@Composable
private fun InfoRow(title: String, value: String) {
    val t = LocalAppTheme.current
    Row(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 10.dp)) {
        Text(title, style = t.type.body, color = t.colors.ink, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Text(value, style = t.type.caption, color = t.colors.inkMuted)
    }
}

private fun formatBytes(b: Long): String = when {
    b >= 1L shl 30 -> "%.1f GB".format(b / (1L shl 30).toDouble())
    b >= 1L shl 20 -> "%.0f MB".format(b / (1L shl 20).toDouble())
    else -> "%.0f KB".format(b / 1024.0)
}

/** Light or dark for a [Settings.theme] value, given whether the system is in dark mode. */
fun isDarkTheme(choice: Int, systemDark: Boolean): Boolean = when (choice) {
    Settings.THEME_LIGHT -> false
    Settings.THEME_DARK -> true
    else -> systemDark
}
