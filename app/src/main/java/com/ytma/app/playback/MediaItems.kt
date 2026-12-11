package com.ytma.app.playback

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.core.net.toUri
import com.ytma.app.innertube.Track

/**
 * A track's internal URI. `ytm://<id>`: the file itself, resolved by GoogleVideoDataSource at playback,
 * also the disk cache key. `ytmhls://<id>`: the audio HLS playlist, for networks that cut file streams.
 */
@OptIn(UnstableApi::class)
fun trackUri(videoId: String, hls: Boolean = false): Uri =
    "${if (hls) RoutingDataSource.SCHEME_HLS else RoutingDataSource.SCHEME_FILE}://$videoId".toUri()

/** Attach the URI (and the HLS type if needed) to a MediaItem that only has a mediaId + metadata. */
@OptIn(UnstableApi::class)
fun MediaItem.withSource(hls: Boolean): MediaItem =
    buildUpon()
        .setUri(trackUri(mediaId, hls))
        .setMimeType(if (hls) MimeTypes.APPLICATION_M3U8 else null)
        .build()

@OptIn(UnstableApi::class)
fun Track.toMediaItem(hls: Boolean = false): MediaItem =
    MediaItem.Builder()
        .setMediaId(videoId)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artists)
                .setAlbumTitle(album)
                // Large artwork for the lock screen and the now playing screen.
                .setArtworkUri(artwork(720)?.toUri())
                .build(),
        )
        .build()
        .withSource(hls)
