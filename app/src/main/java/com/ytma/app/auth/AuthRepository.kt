package com.ytma.app.auth

import android.util.Log
import com.ytma.app.innertube.InnerTube
import com.ytma.app.innertube.between
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

sealed interface AuthState {
    data object Loading : AuthState
    /** [expired]: Google revoked the saved session; [error]: why the last sign-in failed. */
    data class SignedOut(val expired: Boolean = false, val error: String? = null) : AuthState
    data class SignedIn(val session: Session) : AuthState
}

class NotSignedIn : IOException("login session is no longer valid")

/** Holds the app's single login session. Login is mandatory: without a session only the login screen shows. */
class AuthRepository(private val http: OkHttpClient, private val vault: CookieVault) {

    private val _state = MutableStateFlow<AuthState>(AuthState.Loading)
    val state: StateFlow<AuthState> = _state

    val session: Session? get() = (_state.value as? AuthState.SignedIn)?.session

    /** Called at app start: read the saved session and check it with YouTube. Offline, keep using the saved one. */
    suspend fun restore() {
        if (_state.value != AuthState.Loading) return
        val saved = withContext(Dispatchers.IO) { vault.load() }
        if (saved == null) {
            _state.value = AuthState.SignedOut()
            return
        }
        _state.value = try {
            AuthState.SignedIn(validate(saved).also { persist(it) })
        } catch (e: NotSignedIn) {
            withContext(Dispatchers.IO) { vault.clear() }
            AuthState.SignedOut(expired = true)
        } catch (e: IOException) {
            Log.w(TAG, "could not validate the session (network?), using the saved one: ${e.message}")
            AuthState.SignedIn(saved)
        }
    }

    /** Takes the cookie from LoginActivity, validates it, then stores it encrypted. */
    suspend fun signIn(cookie: String) {
        val s = validate(Session(cookie))
        persist(s)
        _state.value = AuthState.SignedIn(s)
        Log.i(TAG, "signed in: $s")
    }

    suspend fun signOut(expired: Boolean = false, error: String? = null) {
        withContext(Dispatchers.IO) { vault.clear() }
        _state.value = AuthState.SignedOut(expired, error)
    }

    /** Merge new cookies Google returns after a signed-in request, saving them if anything changed. */
    fun keep(used: Session, setCookies: List<String>) {
        val cur = session ?: return
        if (cur.get("SAPISID") != used.get("SAPISID")) return // the session changed meanwhile
        val next = cur.merged(setCookies) ?: return
        _state.value = AuthState.SignedIn(next)
        runCatching { vault.save(next) }.onFailure { Log.w(TAG, "could not save the new cookie", it) }
    }

    private suspend fun persist(s: Session) = withContext(Dispatchers.IO) { vault.save(s) }

    /** Load youtube.com with the cookie: a signed-in page has `USER_SESSION_ID`. Also reads the account index, channel and visitor ID. */
    private suspend fun validate(s: Session): Session = withContext(Dispatchers.IO) {
        if (!s.hasLogin) throw NotSignedIn()
        val req = Request.Builder().url("https://www.youtube.com/results?search_query=")
            .header("User-Agent", InnerTube.WEB_UA)
            .header("Cookie", s.cookie)
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("youtube.com: HTTP ${resp.code}")
            val html = resp.body!!.string()
            if (!html.contains("\"USER_SESSION_ID\":\"")) throw NotSignedIn()
            // datasyncId is "<page>||<user>" for a brand channel, "<user>||" for the main channel.
            val pageId = html.between("\"datasyncId\":\"", "\"")?.split("||")?.takeIf { it.size == 2 && it[1].isNotEmpty() }?.get(0)
            val index = html.between("\"SESSION_INDEX\":\"", "\"")?.toIntOrNull() ?: 0
            val visitor = html.between("\"VISITOR_DATA\":\"", "\"")?.ifEmpty { null }
            val base = s.merged(resp.headers("Set-Cookie")) ?: s
            base.copy(sessionIndex = index, pageId = pageId, visitorData = visitor)
        }
    }

    private companion object { const val TAG = "Auth" }
}
