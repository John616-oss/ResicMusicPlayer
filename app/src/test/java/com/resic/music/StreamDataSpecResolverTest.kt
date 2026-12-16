package com.resic.music

import com.resic.music.service.OnlineStreamDataSpecResolver
import com.resic.music.service.StreamForceRefreshRegistry
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamDataSpecResolverTest {

    @Test
    fun localAndDirectHttpsUrisBypassOnlineResolution() {
        val registry = StreamForceRefreshRegistry()
        var called = false
        val resolver = OnlineStreamDataSpecResolver(registry) { _, _ ->
            called = true
            Result.success("https://unused.example.com/audio.mp3")
        }

        assertNull(resolver.resolveUriString("content://media/external/audio/media/101"))
        assertNull(resolver.resolveUriString("https://cdn.example.com/track.mp3"))
        assertFalse(called)
    }

    @Test
    fun audiusAndJamendoUrisResolveLazilyAndHonorSingleUseForceRefresh() {
        val registry = StreamForceRefreshRegistry()
        val observedForceFlags = mutableListOf<Boolean>()
        val resolver = OnlineStreamDataSpecResolver(registry) { uri, force ->
            observedForceFlags += force
            Result.success(
                if (uri.startsWith("audius://")) {
                    "https://discovery.audius.test/v1/tracks/t1/stream?app_name=ReSic"
                } else {
                    "https://mp3d.jamendo.com/?trackid=22&fresh=$force"
                }
            )
        }

        val audiusUrl = resolver.resolveUriString("audius://track/t1")
        assertEquals("https://discovery.audius.test/v1/tracks/t1/stream?app_name=ReSic", audiusUrl)
        assertEquals(listOf(false), observedForceFlags)

        registry.markForceRefresh("jamendo://track/22")
        val refreshedJamendo = resolver.resolveUriString("jamendo://track/22")
        assertEquals("https://mp3d.jamendo.com/?trackid=22&fresh=true", refreshedJamendo)

        // Force-refresh flag is consumed once and defaults back to false
        val nextJamendo = resolver.resolveUriString("jamendo://track/22")
        assertEquals("https://mp3d.jamendo.com/?trackid=22&fresh=false", nextJamendo)
        assertEquals(listOf(false, true, false), observedForceFlags)
    }

    @Test(expected = IOException::class)
    fun nonHttpsStreamUrlsAreRejectedForSecurity() {
        val resolver = OnlineStreamDataSpecResolver(StreamForceRefreshRegistry()) { _, _ ->
            Result.success("http://insecure.stream.example.com/audio.mp3")
        }
        resolver.resolveUriString("audius://track/t1")
    }

    @Test(expected = IOException::class)
    fun failedResolutionPropagatesAsIOException() {
        val resolver = OnlineStreamDataSpecResolver(StreamForceRefreshRegistry()) { _, _ ->
            Result.failure(IllegalStateException("Track is unavailable"))
        }
        val err = runCatching { resolver.resolveUriString("jamendo://track/99") }.exceptionOrNull()
        assertTrue(err is IOException)
        throw err!!
    }
}
