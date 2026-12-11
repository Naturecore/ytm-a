package com.ytma.app

import com.ytma.app.innertube.Card
import com.ytma.app.innertube.Collection
import com.ytma.app.innertube.InnerTube
import com.ytma.app.stream.StreamResolver
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import com.ytma.app.lyrics.LyricsQuery
import com.ytma.app.lyrics.LyricsRepository

/**
 * Checks against real YouTube: search, stream resolving, fetching a chunk past the 1 MiB mark.
 * Needs network; run with `./gradlew :app:testDebugUnitTest -Plive`. Skipped by default so builds do not depend on the network.
 */
class LiveApiTest {
    private val http = OkHttpClient()
    private val innerTube = InnerTube(http)
    private val resolver = StreamResolver(http, innerTube)

    @Test
    fun searchResolveAndFetch() = runBlocking {
        assumeTrue("skipped: add -Plive to run", System.getProperty("live") == "true")

        val tracks = innerTube.searchSongs("son tung mtp")
        println("search: ${tracks.size} results")
        tracks.take(3).forEach { println("  ${it.videoId} | ${it.title} | ${it.artists} | ${it.album} | ${it.durationText}") }
        assertTrue(tracks.size >= 5)
        val first = tracks.first()
        assertTrue(first.title.isNotBlank() && first.artists.isNotBlank() && first.thumbnailUrl != null)

        val s = resolver.resolve(first.videoId)
        println("stream: client=${s.client} itag=${s.itag} len=${s.contentLength} loudness=${s.loudnessDb} expires=${s.expiresAt}")
        assertTrue(s.itag in listOf(251, 140, 139))
        assertTrue(s.expiresAt > System.currentTimeMillis())

        // A 512 KiB chunk starting after 1 MiB: exactly how GoogleVideoDataSource fetches.
        val a = 1L shl 20
        val b = minOf(a + (512 shl 10) - 1, s.contentLength - 1)
        // Like GoogleVideoDataSource: on 403 get a fresh URL once and retry.
        var stream = s
        repeat(2) { attempt ->
            http.newCall(Request.Builder().url("${stream.url}&range=$a-$b").header("User-Agent", stream.userAgent).build()).execute().use {
                if (it.code == 403 && attempt == 0) {
                    println("stream: 403, getting a fresh URL and retrying")
                    stream = resolver.resolve(first.videoId, fresh = true)
                    return@repeat
                }
                assertTrue("HTTP ${it.code}", it.isSuccessful)
                assertEquals(b - a + 1, it.body!!.bytes().size.toLong())
                return@runBlocking
            }
        }
    }

    @Test
    fun homePagesAndRadio() = runBlocking {
        assumeTrue("skipped: add -Plive to run", System.getProperty("live") == "true")

        val home = innerTube.home()
        println("home: ${home.size} shelf")
        home.forEach { println("  ${it.title}: ${it.rows.size} rows, ${it.cards.size} cards") }
        assertTrue(home.size >= 3)
        home.flatMap { it.rows }.take(3).forEach { println("  row: ${it.title} | ${it.artists} | ${it.album}") }
        assertTrue(home.flatMap { it.rows }.none { it.album?.contains("lượt phát") == true })

        val pl = home.flatMap { it.cards }.filterIsInstance<Card.Open>().map { it.collection }
            .first { it.kind == Collection.Kind.PLAYLIST }
        val plPage = innerTube.collectionPage(pl)
        println("playlist: ${plPage.title} | ${plPage.subtitle} | ${plPage.tracks.size} tracks")
        plPage.tracks.take(2).forEach { println("  ${it.title} | ${it.artists} | ${it.album} | ${it.durationText}") }
        assertTrue(plPage.tracks.size >= 5)

        val radio = innerTube.radio("ybU4uwTbyH8")
        println("radio: ${radio.size} tracks")
        radio.take(3).forEach { println("  ${it.title} | ${it.artists} | ${it.album} | ${it.durationText}") }
        assertTrue(radio.size >= 10)

        val album = innerTube.collectionPage(Collection(Collection.Kind.ALBUM, "MPREb_5tXWPBOaZL3", "", "", null))
        println("album: ${album.title} | ${album.subtitle} | ${album.tracks.size} tracks")
        album.tracks.take(2).forEach { println("  ${it.title} | ${it.artists} | ${it.album} | ${it.durationText}") }
        assertTrue(album.tracks.isNotEmpty() && album.tracks.all { it.artists.isNotBlank() && it.thumbnailUrl != null })
    }

    @Test
    fun hlsFallbackPlaylist() = runBlocking {
        assumeTrue("skipped: add -Plive to run", System.getProperty("live") == "true")
        val url = resolver.hlsAudioPlaylist("ybU4uwTbyH8")
        val playlist = http.newCall(Request.Builder().url(url).header("User-Agent", StreamResolver.HLS_UA).build()).execute().use { it.body!!.string() }
        val segments = playlist.lines().filter { it.startsWith("https://") }
        println("hls: ${segments.size} segments, itag 234 = ${"/itag/234/" in segments.first()}")
        assertTrue(playlist.startsWith("#EXTM3U") && segments.size >= 10)
        http.newCall(Request.Builder().url(segments[3]).header("User-Agent", StreamResolver.HLS_UA).build()).execute().use {
            val bytes = it.body!!.bytes()
            println("hls: segment 4 = ${bytes.size} bytes, starts with ${bytes.take(3).map { b -> b.toInt().toChar() }.joinToString("")}")
            assertTrue(it.isSuccessful && bytes.size > 10_000)
        }
    }

    @Test
    fun lyricsFromBothSources() = runBlocking {
        assumeTrue("skipped: add -Plive to run", System.getProperty("live") == "true")
        val synced = LyricsRepository(http, innerTube) { true }
            .get(LyricsQuery("L9igl6Q7LM4", "SUPERCAR", "Sơn Tùng M-TP", "SUPERCAR", 155))
        println("lyrics: lrclib synced=${synced?.synced} lines=${synced?.lines?.size} source=${synced?.source}")
        assertTrue(synced != null && synced.synced && synced.lines.size > 10)

        val plain = LyricsRepository(http, innerTube) { false }
            .get(LyricsQuery("ybU4uwTbyH8", "Hanamizuki", "Yo Hitoto", null, 261))
        println("lyrics: ytm synced=${plain?.synced} chars=${plain?.plain?.length} source=${plain?.source}")
        assertTrue(plain != null && !plain.synced && plain.plain!!.length > 100)
    }

    @Test
    fun livestreamGoesToHls() = runBlocking {
        assumeTrue("skipped: add -Plive to run", System.getProperty("live") == "true")
        // "The Enya Station": a 24/7 livestream with no chunked file.
        val s = resolver.resolve("mkIvHso5nI8")
        val playlist = resolver.hlsAudioPlaylist("mkIvHso5nI8")
        println("live: live=${s.live} hls=${playlist.contains("/itag/234/") || playlist.contains("/234/")}")
        assertTrue(s.live && "mkIvHso5nI8" in resolver.liveIds)
        assertTrue(playlist.startsWith("https://"))
    }
}
