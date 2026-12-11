package com.ytma.app.playback

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener

/**
 * Picks the source by scheme: `ytm://` (the file itself, disk cached) or everything else
 * (`ytmhls://` and the https URLs of HLS playlists/segments).
 */
@UnstableApi
class RoutingDataSource(
    private val progressive: DataSource,
    private val other: DataSource,
) : DataSource {
    private var current: DataSource? = null

    override fun addTransferListener(listener: TransferListener) {
        progressive.addTransferListener(listener)
        other.addTransferListener(listener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val ds = if (dataSpec.uri.scheme == SCHEME_FILE) progressive else other
        current = ds
        return ds.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = current!!.read(buffer, offset, length)
    override fun getUri(): Uri? = current?.uri
    override fun getResponseHeaders(): Map<String, List<String>> = current?.responseHeaders ?: emptyMap()

    override fun close() {
        try { current?.close() } finally { current = null }
    }

    class Factory(private val progressive: DataSource.Factory, private val other: DataSource.Factory) : DataSource.Factory {
        override fun createDataSource(): DataSource = RoutingDataSource(progressive.createDataSource(), other.createDataSource())
    }

    companion object {
        const val SCHEME_FILE = "ytm"
        const val SCHEME_HLS = "ytmhls"
    }
}
