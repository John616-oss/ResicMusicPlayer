package com.resic.music.service

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import java.io.IOException
import java.util.Collections
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.runBlocking

/**
 * Coordinates single-retry force refresh flags between [PlaybackController] and
 * [MediaPlaybackService]'s lazy [ResolvingDataSource.Resolver] when a remote stream expires.
 */
@Singleton
class StreamForceRefreshRegistry @Inject constructor() {
    private val pendingForceRefreshUris: MutableSet<String> =
        Collections.synchronizedSet(mutableSetOf())

    fun markForceRefresh(canonicalUri: String) {
        if (canonicalUri.isNotBlank()) {
            pendingForceRefreshUris.add(canonicalUri)
        }
    }

    fun consumeForceRefresh(canonicalUri: String): Boolean =
        pendingForceRefreshUris.remove(canonicalUri)

    fun clear(canonicalUri: String) {
        pendingForceRefreshUris.remove(canonicalUri)
    }
}

/**
 * Lazily resolves `audius://track/...` and `jamendo://track/...` canonical URIs into live HTTPS
 * stream URLs right inside ExoPlayer's loader thread, allowing multi-item mixed playlists to advance
 * and skip from the Android lockscreen even while the UI activity is backgrounded.
 */
@OptIn(UnstableApi::class)
class OnlineStreamDataSpecResolver(
    private val forceRefreshRegistry: StreamForceRefreshRegistry,
    private val resolveStreamUrl: suspend (canonicalUri: String, forceRefresh: Boolean) -> Result<String>
) : ResolvingDataSource.Resolver {

    override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
        val rawUri = dataSpec.uri.toString()
        val resolved = resolveUriString(rawUri) ?: return dataSpec
        return dataSpec.buildUpon()
            .setUri(Uri.parse(resolved))
            .build()
    }

    fun resolveUriString(rawUri: String): String? {
        val lower = rawUri.lowercase()
        if (!lower.startsWith("audius://") && !lower.startsWith("jamendo://")) {
            return null
        }

        val forceRefresh = forceRefreshRegistry.consumeForceRefresh(rawUri)
        val result = runBlocking {
            resolveStreamUrl(rawUri, forceRefresh)
        }

        val resolvedHttps = result.getOrElse { err ->
            throw IOException(err.message ?: "Unable to resolve online audio stream.")
        }.trim()

        if (!resolvedHttps.startsWith("https://", ignoreCase = true)) {
            throw IOException("Blocked non-HTTPS audio stream URL.")
        }
        return resolvedHttps
    }
}
