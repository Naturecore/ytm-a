package com.ytma.app

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** User settings: a few switches, stored in SharedPreferences (enough for tiny data, no DataStore needed). */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    inner class Toggle(private val key: String, default: Boolean) {
        private val flow = MutableStateFlow(prefs.getBoolean(key, default))
        val state: StateFlow<Boolean> = flow
        val value: Boolean get() = flow.value
        fun set(on: Boolean) {
            prefs.edit { putBoolean(key, on) }
            flow.value = on
        }
    }

    /** Lower the volume of loud tracks per YouTube's loudnessDb (never raise it), so tracks sound even. */
    val normalize = Toggle("normalize", true)

    /** Synced lyrics from lrclib.net: sends the track title and artist (nothing about the account). */
    val lrclib = Toggle("lrclib", true)

    /** Download offline music only on unmetered networks (Wi-Fi). */
    val wifiOnly = Toggle("wifi_only", true)
}
