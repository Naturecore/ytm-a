package com.ytma.app

import com.ytma.app.innertube.Credits
import org.junit.Assert.assertEquals
import org.junit.Test

class CreditsTest {
    @Test fun featInTitleBecomesFt() {
        assertEquals("Hong Kong (ft. 王菲季候風)", Credits.title("Hong Kong (cùng với 王菲季候風)"))
        assertEquals("Song [ft. A]", Credits.title("Song [feat. A]"))
        assertEquals("Song (ft. A)", Credits.title("Song (featuring A)"))
        assertEquals("Song (Live)", Credits.title("Song (Live)"))
        // Only right after a bracket: words inside a title stay.
        assertEquals("Đi cùng với em", Credits.title("Đi cùng với em"))
    }

    @Test fun andBetweenArtistsBecomesComma() {
        assertEquals("Trúc Nhân, MIN", Credits.artists("Trúc Nhân và MIN"))
        assertEquals("A, B, C", Credits.artists("A, B và C"))
        assertEquals("Simon, Garfunkel", Credits.artists("Simon & Garfunkel"))
        assertEquals("Vanh", Credits.artists("Vanh"))
    }
}
