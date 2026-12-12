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

    inner class Choice(private val key: String, default: Int) {
        private val flow = MutableStateFlow(prefs.getInt(key, default))
        val state: StateFlow<Int> = flow
        fun set(v: Int) {
            prefs.edit { putInt(key, v) }
            flow.value = v
        }
    }

    /** Searches made in this app, newest first, kept on this device only (cleared on sign-out). */
    val recentSearches: StateFlow<List<String>> get() = recentFlow
    private val recentFlow = MutableStateFlow(
        prefs.getString("recent_searches", null)?.split('\n')?.filter { it.isNotBlank() }.orEmpty(),
    )

    fun addRecentSearch(query: String) = saveRecent(listOf(query) + recentFlow.value.filterNot { it.equals(query, ignoreCase = true) })

    fun removeRecentSearch(query: String) = saveRecent(recentFlow.value - query)

    fun clearRecentSearches() = saveRecent(emptyList())

    private fun saveRecent(list: List<String>) {
        val kept = list.take(MAX_RECENT)
        prefs.edit { putString("recent_searches", kept.joinToString("\n")) }
        recentFlow.value = kept
    }

    /** Light or dark: [THEME_SYSTEM] follows the system setting. */
    val theme = Choice("theme", THEME_SYSTEM)

    /** Lower the volume of loud tracks per YouTube's loudnessDb (never raise it), so tracks sound even. */
    val normalize = Toggle("normalize", true)

    /** Synced lyrics from lrclib.net: sends the track title and artist (nothing about the account). */
    val lrclib = Toggle("lrclib", true)

    /**
     * High quality (~256 kbps) for Premium accounts: streams come from the signed-in web player, so YouTube
     * sees which songs the account plays. Off, or without Premium, playback stays anonymous (~128–150 kbps).
     */
    val highQuality = Toggle("high_quality", true)

    /**
     * Add what is played here to the account's YouTube Music history (and so Listen again, Recap and
     * recommendations), reporting plays and listening time the way music.youtube.com does.
     */
    val reportHistory = Toggle("report_history", true)

    /** Download offline music only on unmetered networks (Wi-Fi). */
    val wifiOnly = Toggle("wifi_only", true)

    companion object {
        private const val MAX_RECENT = 15
        const val THEME_SYSTEM = 0
        const val THEME_LIGHT = 1
        const val THEME_DARK = 2
    }
}
