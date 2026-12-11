package com.ytma.app.ui

import com.ytma.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.ytma.app.ui.theme.LocalAppTheme

/** Settings: account, playback, lyrics, offline downloads and storage. */
@Composable
fun SettingsScreen(vm: MainViewModel, onBack: () -> Unit, onSignOut: () -> Unit) {
    val t = LocalAppTheme.current
    val account by vm.account.collectAsStateWithLifecycle()
    val normalize by vm.settings.normalize.state.collectAsStateWithLifecycle()
    val lrclib by vm.settings.lrclib.state.collectAsStateWithLifecycle()
    val wifiOnly by vm.settings.wifiOnly.state.collectAsStateWithLifecycle()
    val storage by vm.storage.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.refreshStorage() }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(AppIcons.Back, onBack)
            Text(stringResource(R.string.settings), color = t.colors.onSurface, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Header(stringResource(R.string.settings_account))
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(
                    model = account?.photoUrl, contentDescription = null,
                    modifier = Modifier.size(40.dp).clip(CircleShape).background(t.colors.surfaceHigh),
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    account?.name ?: "…", color = t.colors.onSurface, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                Text(
                    stringResource(R.string.sign_out), color = t.colors.error, fontSize = 14.sp,
                    modifier = Modifier.clip(t.shapes.button).clickable(onClick = onSignOut).padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }

            Header(stringResource(R.string.settings_playback))
            ToggleRow(
                stringResource(R.string.normalize_title),
                stringResource(R.string.normalize_desc),
                normalize, vm.settings.normalize::set,
            )

            Header(stringResource(R.string.settings_lyrics))
            ToggleRow(
                stringResource(R.string.lrclib_title),
                stringResource(R.string.lrclib_desc),
                lrclib, vm.settings.lrclib::set,
            )

            Header(stringResource(R.string.settings_offline))
            ToggleRow(stringResource(R.string.wifi_only_title), stringResource(R.string.wifi_only_desc), wifiOnly, vm::setWifiOnly)
            InfoRow(stringResource(R.string.downloaded_size), formatBytes(storage.first))

            Header(stringResource(R.string.settings_storage))
            InfoRow(stringResource(R.string.cache_size), formatBytes(storage.second))
            Text(
                stringResource(R.string.clear_cache), color = t.colors.accent, fontSize = 15.sp,
                modifier = Modifier.padding(horizontal = 8.dp).clip(t.shapes.button).clickable(onClick = vm::clearRecentCache)
                    .padding(horizontal = 8.dp, vertical = 10.dp),
            )
            Spacer(Modifier.size(24.dp))
        }
    }
}

@Composable
private fun Header(text: String) {
    val t = LocalAppTheme.current
    Text(
        text, color = t.colors.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp),
    )
}

@Composable
private fun ToggleRow(title: String, description: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val t = LocalAppTheme.current
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!on) }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = t.colors.onSurface, fontSize = 16.sp)
            Text(description, color = t.colors.onSurfaceMuted, fontSize = 13.sp)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = on, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = t.colors.accent, checkedThumbColor = t.colors.onAccent),
        )
    }
}

@Composable
private fun InfoRow(title: String, value: String) {
    val t = LocalAppTheme.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(title, color = t.colors.onSurface, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Text(value, color = t.colors.onSurfaceMuted, fontSize = 15.sp)
    }
}

private fun formatBytes(b: Long): String = when {
    b >= 1L shl 30 -> "%.1f GB".format(b / (1L shl 30).toDouble())
    b >= 1L shl 20 -> "%.0f MB".format(b / (1L shl 20).toDouble())
    else -> "%.0f KB".format(b / 1024.0)
}
