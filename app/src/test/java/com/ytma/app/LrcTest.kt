package com.ytma.app

import com.ytma.app.lyrics.LyricLine
import com.ytma.app.lyrics.LyricsRepository
import org.junit.Assert.assertEquals
import org.junit.Test

class LrcTest {
    @Test
    fun parsesTimestampsAndSkipsTags() {
        val lines = LyricsRepository.parseLrc(
            """
            [ar:Artist]
            [00:12.34]Dòng một
            [00:05.5][01:02.123]Lặp lại
            [00:20.00]
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                LyricLine(5_500, "Lặp lại"),
                LyricLine(12_340, "Dòng một"),
                LyricLine(20_000, ""),
                LyricLine(62_123, "Lặp lại"),
            ),
            lines,
        )
    }
}
