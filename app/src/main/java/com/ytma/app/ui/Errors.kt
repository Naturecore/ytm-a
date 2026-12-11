package com.ytma.app.ui

import android.content.Context
import androidx.media3.common.PlaybackException
import com.ytma.app.R
import com.ytma.app.stream.NoAudioStream
import com.ytma.app.stream.PlaybackRefused
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** A user-facing error message: says what happened, never dumps the exception name. */
fun Throwable.friendly(ctx: Context): String {
    val chain = generateSequence(this) { it.cause }.toList()
    if (chain.any { it is NoAudioStream }) return ctx.getString(R.string.err_no_stream)
    chain.firstOrNull { it is PlaybackRefused }?.let { return ctx.getString(R.string.err_refused, it.message?.substringAfter(": ").orEmpty()) }
    return when {
        chain.any { it is UnknownHostException || it is ConnectException } -> ctx.getString(R.string.err_offline)
        chain.any { it is SocketTimeoutException } -> ctx.getString(R.string.err_timeout)
        chain.any { it is SSLException } -> ctx.getString(R.string.err_ssl)
        this is IOException && message?.contains("HTTP") == true -> ctx.getString(R.string.err_http, message!!.substringAfter("HTTP ").take(3))
        else -> message ?: ctx.getString(R.string.err_unknown)
    }
}

/** Playback errors by ExoPlayer error code, with more context than [friendly]. */
fun PlaybackException.friendly(ctx: Context): String = when (errorCode) {
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> ctx.getString(R.string.err_play_offline)
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> ctx.getString(R.string.err_play_timeout)
    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> ctx.getString(R.string.err_play_http)
    else -> (this as Throwable).friendly(ctx)
}
