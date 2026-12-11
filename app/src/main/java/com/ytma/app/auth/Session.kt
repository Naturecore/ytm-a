package com.ytma.app.auth

import java.security.MessageDigest

/**
 * Login session: the cookie string of music.youtube.com (including `.youtube.com` cookies),
 * taken from the app's own login WebView. Never touches the Google accounts on the device.
 */
data class Session(
    val cookie: String,
    /** `X-Goog-AuthUser`: the account index when a browser is signed in to several accounts. */
    val sessionIndex: Int = 0,
    /** Brand channel if one is in use, sent as `X-Goog-PageId`. */
    val pageId: String? = null,
    /** Account-bound visitor ID, read while validating the session. Kept in memory only. */
    val visitorData: String? = null,
) {
    fun get(name: String): String? =
        cookie.split(';').firstNotNullOfOrNull { kv ->
            val t = kv.trim()
            if (t.startsWith("$name=")) t.substring(name.length + 1) else null
        }

    val hasLogin: Boolean get() = get("SAPISID") != null || get("__Secure-3PAPISID") != null

    /** The `Authorization` header as the web client sends it: SAPISIDHASH, SAPISID1PHASH, SAPISID3PHASH. */
    fun authorization(origin: String): String? {
        val ts = System.currentTimeMillis() / 1000
        val parts = listOf(
            "SAPISIDHASH" to "SAPISID",
            "SAPISID1PHASH" to "__Secure-1PAPISID",
            "SAPISID3PHASH" to "__Secure-3PAPISID",
        ).mapNotNull { (scheme, name) ->
            val sid = get(name) ?: return@mapNotNull null
            "$scheme ${ts}_${sha1("$ts $sid $origin")}"
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" ")
    }

    /**
     * Merge the `Set-Cookie`s Google returns (it rotates cookies over time).
     * Returns null if nothing changed.
     */
    fun merged(setCookies: List<String>): Session? {
        if (setCookies.isEmpty()) return null
        val jar = LinkedHashMap<String, String>()
        cookie.split(';').map { it.trim() }.filter { '=' in it }.forEach { jar[it.substringBefore('=')] = it.substringAfter('=') }
        var changed = false
        for (sc in setCookies) {
            val first = sc.substringBefore(';').trim()
            if ('=' !in first) continue
            val name = first.substringBefore('=')
            val value = first.substringAfter('=')
            val attrs = sc.split(';').drop(1).map { it.trim().lowercase() }
            val expired = value.isEmpty() || attrs.any { it == "max-age=0" || it.startsWith("max-age=-") }
            if (expired) {
                if (jar.remove(name) != null) changed = true
            } else if (jar[name] != value) {
                jar[name] = value
                changed = true
            }
        }
        if (!changed) return null
        return copy(cookie = jar.entries.joinToString("; ") { "${it.key}=${it.value}" })
    }

    override fun toString(): String = "Session(index=$sessionIndex, page=${pageId != null}, cookies=${cookie.count { it == ';' } + 1})"

    private companion object {
        fun sha1(s: String): String =
            MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
