package com.ytma.app.auth

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.util.Log
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback

/**
 * Google login screen, running in its own `:auth` process with its own WebView data directory.
 *
 * - No AccountManager, Google Sign-In or Credential Manager, so it never reads
 *   or shares any Google account on the device.
 * - When done it only returns the cookie string to the main process (via Intent, never on disk), wipes
 *   the WebView's cookies/cache/storage, then ends the `:auth` process.
 */
class LoginActivity : ComponentActivity() {

    private var webView: WebView? = null
    private var done = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        // Must be called before the process creates its first WebView.
        if (Build.VERSION.SDK_INT >= 28) runCatching { WebView.setDataDirectorySuffix("auth") }
        super.onCreate(savedInstanceState)

        val wv = WebView(this)
        webView = wv
        wv.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            // Drop the "; wv" and "Version/4.0" markers so Google treats this as plain Chrome, not an "insecure browser".
            userAgentString = WebSettings.getDefaultUserAgent(this@LoginActivity)
                .replace("; wv", "").replace(Regex("""Version/\S+ """), "")
            setSupportMultipleWindows(false)
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, false)
        wv.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                if (done || !url.startsWith("https://music.youtube.com")) return
                val cookie = CookieManager.getInstance().getCookie("https://music.youtube.com").orEmpty()
                // music.youtube.com also shows when signed out; only a signed-in session has SAPISID.
                if (Session(cookie).hasLogin) finishWith(cookie)
            }
        }
        setContentView(wv)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (wv.canGoBack()) wv.goBack() else { setResult(RESULT_CANCELED); finish() }
            }
        })
        // Start clean (no half-finished session from last time); open the login page only after wiping.
        wipe { wv.loadUrl(START_URL) }
    }

    private fun finishWith(cookie: String) {
        done = true
        Log.i(TAG, "login done, returning the session to the app")
        setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_COOKIE, cookie))
        finish()
    }

    private fun wipe(then: () -> Unit) {
        WebStorage.getInstance().deleteAllData()
        CookieManager.getInstance().removeAllCookies {
            CookieManager.getInstance().flush()
            then()
        }
    }

    override fun onDestroy() {
        webView?.run {
            stopLoading()
            clearCache(true)
            clearHistory()
            destroy()
        }
        webView = null
        val finishing = isFinishing
        super.onDestroy()
        // The :auth process exists only to log in: wipe the WebView data, then kill it to free memory.
        wipe { if (finishing) Process.killProcess(Process.myPid()) }
    }

    companion object {
        private const val TAG = "LoginActivity"
        const val EXTRA_COOKIE = "cookie"
        private const val START_URL =
            "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fmusic.youtube.com%2F"
    }
}
