package com.ytma.app.playback

import android.net.Uri
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import com.ytma.app.stream.AudioStream
import com.ytma.app.stream.LiveStream
import com.ytma.app.stream.StreamResolver
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InputStream

/** A failure to connect at all (offline, DNS, timeout), as opposed to an error YouTube returned. */
fun Throwable.isNetworkFailure(): Boolean = generateSequence(this) { it.cause }.any {
    it is java.net.UnknownHostException || it is java.net.ConnectException || it is java.net.NoRouteToHostException ||
        it is java.io.InterruptedIOException || it is javax.net.ssl.SSLException
}

/**
 * googlevideo stopped serving the file stream partway through, in a way a retry will not fix: here
 * YouTube wants a PO token for VISIONOS file URLs past the first MiB or two. Its HLS segments play
 * without one, so PlaybackService switches to HLS when it sees this.
 */
sealed class FileStreamBlocked(val videoId: String, val client: String, val position: Long, message: String) : IOException(message)

/** The server cut the chunk short. */
class StreamCutOff(videoId: String, client: String, position: Long) :
    FileStreamBlocked(videoId, client, position, "googlevideo cut the $client stream at byte $position")

/** HTTP 403 that a freshly resolved URL did not get past (an expired URL is fixed by the refresh). */
class StreamRefused(videoId: String, client: String, position: Long) :
    FileStreamBlocked(videoId, client, position, "googlevideo refused the $client stream at byte $position, fresh URL too")

/**
 * Reads `ytm://<videoId>`: resolves the URL on open (on ExoPlayer's loader thread), then downloads
 * googlevideo in chunks with the `&range=a-b` parameter instead of an open-ended Range header,
 * like ytm-rs. On 403 (URL expired or revoked) it resolves again once.
 */
@UnstableApi
class GoogleVideoDataSource(
    private val http: OkHttpClient,
    private val resolver: StreamResolver,
) : BaseDataSource(/* isNetwork = */ true) {

    private var uri: Uri? = null
    private var stream: AudioStream? = null
    private var position = 0L
    private var bytesRemaining = 0L
    private var refreshed = false

    private var call: Call? = null
    private var response: Response? = null
    private var body: InputStream? = null
    private var chunkRemaining = 0L
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        val videoId = dataSpec.uri.host ?: throw IOException("missing videoId in ${dataSpec.uri}")
        transferInitializing(dataSpec)
        val s = try {
            runBlocking { resolver.resolve(videoId) }
        } catch (e: IOException) {
            if (e.isNetworkFailure()) throw HttpDataSource.HttpDataSourceException(
                e, dataSpec, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, HttpDataSource.HttpDataSourceException.TYPE_OPEN,
            )
            // YouTube answered but refuses playback / has no stream: retrying is pointless.
            throw DataSourceException(e, PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND)
        }
        if (s.live) throw DataSourceException(LiveStream(videoId), PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND)
        stream = s
        refreshed = false
        if (dataSpec.position > s.contentLength) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        position = dataSpec.position
        bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length else s.contentLength - position
        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        if (chunkRemaining == 0L) openChunk()
        val want = minOf(length.toLong(), chunkRemaining, bytesRemaining).toInt()
        val n = body!!.read(buffer, offset, want)
        if (n == -1) {
            // Server cut the chunk short: some networks cut file streams at 1 MiB. PlaybackService catches this and switches to HLS.
            closeChunk()
            throw StreamCutOff(stream!!.videoId, stream!!.client, position)
        }
        position += n
        bytesRemaining -= n
        chunkRemaining -= n
        if (chunkRemaining == 0L) closeChunk()
        bytesTransferred(n)
        return n
    }

    private fun openChunk() {
        val s = stream!!
        val end = minOf(position + CHUNK - 1, position + bytesRemaining - 1, s.contentLength - 1)
        val req = Request.Builder()
            .url("${s.url}&range=$position-$end")
            .header("User-Agent", s.userAgent)
            .build()
        val c = http.newCall(req).also { call = it }
        val r = c.execute()
        if ((r.code == 403 || position >= REFUSE_FROM) && !refreshed) {
            // URL expired: get a fresh one and retry this chunk exactly once.
            Log.w("GoogleVideo", "403 at byte $position, requesting a fresh URL")
            r.close()
            refreshed = true
            stream = runBlocking { resolver.resolve(s.videoId, fresh = true) }
            return openChunk()
        }
        if (r.code == 403 || position >= REFUSE_FROM) {
            r.close()
            Log.w("GoogleVideo", "403 at byte $position with a fresh URL too")
            throw StreamRefused(s.videoId, s.client, position)
        }
        if (!r.isSuccessful) {
            r.close()
            throw HttpDataSource.InvalidResponseCodeException(
                r.code, r.message, null, emptyMap(), DataSpec(uri!!), ByteArray(0),
            )
        }
        response = r
        body = r.body!!.byteStream()
        chunkRemaining = end - position + 1
    }

    private fun closeChunk() {
        body?.close(); response?.close()
        body = null; response = null; call = null
        chunkRemaining = 0
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        call?.cancel()
        closeChunk()
        uri = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    class Factory(private val http: OkHttpClient, private val resolver: StreamResolver) : DataSource.Factory {
        override fun createDataSource(): DataSource = GoogleVideoDataSource(http, resolver)
    }

    companion object {
        /** 512 KiB per chunk: small enough not to be throttled, large enough for few requests. */
        private const val CHUNK = 512L * 1024

        /**
         * Testing only: `adb shell setprop debug.ytma.refuse <byte>` answers every chunk from that byte on
         * as HTTP 403, fresh URLs too, the way YouTube does where it wants a PO token. Read at startup.
         */
        private val REFUSE_FROM: Long = StreamResolver.debugProp("debug.ytma.refuse")?.toLongOrNull() ?: Long.MAX_VALUE
    }
}
