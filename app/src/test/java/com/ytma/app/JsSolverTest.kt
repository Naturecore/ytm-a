package com.ytma.app

import com.ytma.app.stream.JsSolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JsSolverTest {
    @Test fun findsPlayerIdInIframeApi() {
        val iframe = """var a='https:\/\/www.youtube.com\/s\/player\/5203c085\/www-widgetapi.vflset'"""
        assertEquals("5203c085", JsSolver.PLAYER_ID.find(iframe)?.groupValues?.get(1))
        assertEquals("b6fad11a", JsSolver.PLAYER_ID.find("/s/player/b6fad11a/player_ias.vflset")?.groupValues?.get(1))
    }

    @Test fun findsSignatureTimestamp() {
        assertEquals("20732", JsSolver.STS.find("x={a:1,signatureTimestamp:20732,b:2}")?.groupValues?.get(1))
        // Five digits only: shorter or longer numbers are something else.
        assertEquals("20733", JsSolver.STS.find("sts:123,sts:207331,sts:20733")?.groupValues?.get(1))
        assertNull(JsSolver.STS.find("sts:1234"))
    }
}
