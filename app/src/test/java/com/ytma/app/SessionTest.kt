package com.ytma.app

import com.ytma.app.auth.Session
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionTest {
    private val s = Session("SID=a; SAPISID=k; __Secure-3PAPISID=k3; HSID=h")

    @Test fun readsCookies() {
        assertEquals("k", s.get("SAPISID"))
        assertEquals("k3", s.get("__Secure-3PAPISID"))
        assertNull(s.get("SAPISI"))
        assertTrue(s.hasLogin)
        assertFalse(Session("SID=a").hasLogin)
    }

    @Test fun authorizationHasEachPresentScheme() {
        val auth = s.authorization("https://music.youtube.com")!!
        val re = Regex("""SAPISIDHASH \d+_[0-9a-f]{40} SAPISID3PHASH \d+_[0-9a-f]{40}""")
        assertTrue(auth, re.matches(auth))
        assertNull(Session("SID=a").authorization("https://music.youtube.com"))
    }

    @Test fun mergeReplacesAddsAndRemoves() {
        val next = s.merged(
            listOf(
                "SID=b; Domain=.youtube.com; Path=/; Secure",
                "SIDCC=c; Domain=.youtube.com",
                "HSID=; Domain=.youtube.com",
            ),
        )!!
        assertEquals("SID=b; SAPISID=k; __Secure-3PAPISID=k3; SIDCC=c", next.cookie)
        assertNull(s.merged(listOf("SID=a; Path=/")))
        assertNull(s.merged(emptyList()))
    }

    @Test fun toStringHidesCookies() {
        assertFalse(s.toString().contains("SAPISID"))
    }
}
