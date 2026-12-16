package com.resic.music

import com.google.gson.Gson
import com.resic.music.data.local.db.SongEntity
import com.resic.music.data.remote.ApiProtectionCoordinator
import com.resic.music.data.remote.ApiProvider
import com.resic.music.data.remote.AudiusAccessDto
import com.resic.music.data.remote.AudiusApiService
import com.resic.music.data.remote.AudiusHostsResponse
import com.resic.music.data.remote.AudiusPlaylistDto
import com.resic.music.data.remote.AudiusPlaylistsResponse
import com.resic.music.data.remote.AudiusTrackDto
import com.resic.music.data.remote.AudiusTrackResponse
import com.resic.music.data.remote.AudiusTracksResponse
import com.resic.music.data.remote.AudiusUserDto
import com.resic.music.data.remote.CircuitState
import com.resic.music.data.remote.InMemoryProtectionStorage
import com.resic.music.data.remote.JamendoApiService
import com.resic.music.data.remote.JamendoHeadersDto
import com.resic.music.data.remote.JamendoPlaylistDto
import com.resic.music.data.remote.JamendoPlaylistsResponse
import com.resic.music.data.remote.JamendoTrackDto
import com.resic.music.data.remote.JamendoTracksResponse
import com.resic.music.data.remote.MultiProviderMusicClient
import com.resic.music.data.remote.ProtectionClock
import com.resic.music.domain.model.OnlineMusicProvider
import com.resic.music.domain.model.PlaybackAccessTier
import com.resic.music.domain.model.SearchProviderFilter
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

class MultiProviderDiscoveryTest {

    private class FakeClock(var now: Long = 1_710_000_000_000L) : ProtectionClock {
        override fun nowMs(): Long = now
        override suspend fun sleepMs(ms: Long) {
            now += ms
        }
    }

    private fun <T> errResponse(code: Int, json: String): Response<T> =
        Response.error(code, json.toResponseBody("application/json".toMediaType()))

    @Test
    fun audiusSearchValidatesStreamGatingAndResolvesFreshStreamUrl() = runBlocking {
        val clock = FakeClock()
        val coordinator = ApiProtectionCoordinator(
            storage = InMemoryProtectionStorage(),
            gson = Gson(),
            clock = clock
        )
        val audiusCalls = AtomicInteger(0)

        val fakeAudius = object : AudiusApiService {
            override suspend fun getDiscoveryHosts(url: String) =
                Response.success(AudiusHostsResponse(data = listOf("https://dn.audius.test")))

            override suspend fun searchTracks(url: String, query: String, appName: String): Response<AudiusTracksResponse> {
                audiusCalls.incrementAndGet()
                return Response.success(
                    AudiusTracksResponse(
                        data = listOf(
                            AudiusTrackDto(
                                id = "aud_1",
                                title = "Midnight Synth",
                                genre = "Synthwave",
                                duration = 205.0,
                                isStreamable = true,
                                isStreamGated = false,
                                access = AudiusAccessDto(stream = true),
                                user = AudiusUserDto(id = "u1", name = "Nova")
                            ),
                            AudiusTrackDto(
                                id = "aud_locked",
                                title = "Supporter Exclusive",
                                duration = 180.0,
                                isStreamable = true,
                                isStreamGated = true,
                                access = AudiusAccessDto(stream = false),
                                user = AudiusUserDto(id = "u2", name = "Nova")
                            )
                        )
                    )
                )
            }

            override suspend fun getTrack(url: String, appName: String) = Response.success(
                AudiusTrackResponse(
                    data = AudiusTrackDto(
                        id = "aud_1",
                        title = "Midnight Synth",
                        isStreamable = true,
                        isStreamGated = false,
                        access = AudiusAccessDto(stream = true)
                    )
                )
            )

            override suspend fun getUserTracks(url: String, appName: String, limit: Int) =
                Response.success(AudiusTracksResponse(emptyList()))

            override suspend fun searchPlaylists(url: String, query: String, appName: String) =
                Response.success(AudiusPlaylistsResponse(emptyList()))

            override suspend fun getPlaylistTracks(url: String, appName: String) =
                Response.success(AudiusTracksResponse(emptyList()))
        }

        val idleJamendo = object : JamendoApiService {
            override suspend fun searchTracks(clientId: String, format: String, limit: Int, offset: Int, search: String, include: String, audioFormat: String, order: String) =
                Response.success(JamendoTracksResponse())
            override suspend fun getTrackById(clientId: String, format: String, id: String, include: String, audioFormat: String) =
                Response.success(JamendoTracksResponse())
            override suspend fun searchPlaylists(clientId: String, format: String, limit: Int, nameSearch: String) =
                Response.success(JamendoPlaylistsResponse())
            override suspend fun getPlaylistTracks(clientId: String, format: String, playlistId: String, limit: Int, audioFormat: String) =
                Response.success(JamendoPlaylistsResponse())
            override suspend fun getArtistTracks(clientId: String, format: String, artistId: String, limit: Int, audioFormat: String) =
                Response.success(JamendoTracksResponse())
        }

        val client = MultiProviderMusicClient(
            audiusApi = fakeAudius,
            jamendoApi = idleJamendo,
            coordinator = coordinator,
            storage = InMemoryProtectionStorage(),
            gson = Gson(),
            clock = clock,
            jamendoClientIdProvider = { "jam_key" },
            audiusAppNameProvider = { "ReSicTest" }
        )

        val result = client.searchUnifiedMusic("Midnight Synth", SearchProviderFilter.AUDIUS).getOrThrow()
        assertEquals(2, result.tracks.size)
        assertNull("Volatile stream URLs must never persist in search results", result.tracks.first().transientStreamUrl)
        assertEquals(PlaybackAccessTier.FULL_TRACK, result.tracks.first { it.externalId == "aud_1" }.playbackTier)
        assertEquals(PlaybackAccessTier.UNAVAILABLE, result.tracks.first { it.externalId == "aud_locked" }.playbackTier)

        val streamUrl = client.resolveFreshStreamUrl("audius://track/aud_1", forceRefresh = false).getOrThrow()
        assertEquals("https://dn.audius.test/v1/tracks/aud_1/stream?app_name=ReSicTest", streamUrl)

        // Repeated identical normalized search hits 6h cache with 0 additional HTTP calls
        client.searchUnifiedMusic("  midnight   synth ", SearchProviderFilter.AUDIUS).getOrThrow()
        assertEquals(1, audiusCalls.get())
    }

    @Test
    fun audiusHttp429FallsBackToJamendoWithoutRetryingBlockedAudius() = runBlocking {
        val clock = FakeClock()
        val coordinator = ApiProtectionCoordinator(
            storage = InMemoryProtectionStorage(),
            gson = Gson(),
            clock = clock,
            randomDouble = { 0.0 }
        )
        val audiusCalls = AtomicInteger(0)
        val jamendoCalls = AtomicInteger(0)

        val rateLimitedAudius = object : AudiusApiService {
            override suspend fun getDiscoveryHosts(url: String) =
                Response.success(AudiusHostsResponse(data = listOf("https://dn.audius.test")))

            override suspend fun searchTracks(url: String, query: String, appName: String): Response<AudiusTracksResponse> {
                audiusCalls.incrementAndGet()
                return errResponse<AudiusTracksResponse>(429, """{"message":"Rate limited"}""")
                    .let {
                        val raw = okhttp3.Response.Builder()
                            .code(429)
                            .message("Too Many Requests")
                            .protocol(okhttp3.Protocol.HTTP_1_1)
                            .request(okhttp3.Request.Builder().url(url).build())
                            .header("Retry-After", "45")
                            .build()
                        Response.error(
                            """{"message":"Too Many Requests"}""".toResponseBody("application/json".toMediaType()),
                            raw
                        )
                    }
            }

            override suspend fun getTrack(url: String, appName: String) = errResponse<AudiusTrackResponse>(404, "{}")
            override suspend fun getUserTracks(url: String, appName: String, limit: Int) = errResponse<AudiusTracksResponse>(404, "{}")
            override suspend fun searchPlaylists(url: String, query: String, appName: String) = errResponse<AudiusPlaylistsResponse>(404, "{}")
            override suspend fun getPlaylistTracks(url: String, appName: String) = errResponse<AudiusTracksResponse>(404, "{}")
        }

        val workingJamendo = object : JamendoApiService {
            override suspend fun searchTracks(clientId: String, format: String, limit: Int, offset: Int, search: String, include: String, audioFormat: String, order: String): Response<JamendoTracksResponse> {
                jamendoCalls.incrementAndGet()
                return Response.success(
                    JamendoTracksResponse(
                        headers = JamendoHeadersDto(status = "success", code = 0, resultsCount = 2),
                        results = listOf(
                            JamendoTrackDto(
                                id = "j100",
                                name = "Classic Rock Jam",
                                duration = 220,
                                artistName = "Horizon Band",
                                albumName = "Echoes",
                                audio = "https://mp3d.jamendo.com/?trackid=j100",
                                audiodownloadAllowed = true,
                                licenseCcUrl = "https://creativecommons.org/licenses/by-nc/3.0/"
                            ),
                            JamendoTrackDto(
                                id = "j100_dup",
                                name = "Classic Rock Jam (Acoustic)",
                                duration = 219,
                                artistName = "Horizon Band",
                                albumName = "Echoes",
                                audio = "https://mp3d.jamendo.com/?trackid=j100_dup",
                                audiodownloadAllowed = false
                            )
                        )
                    )
                )
            }

            override suspend fun getTrackById(clientId: String, format: String, id: String, include: String, audioFormat: String) =
                Response.success(
                    JamendoTracksResponse(
                        headers = JamendoHeadersDto(code = 0),
                        results = listOf(
                            JamendoTrackDto(
                                id = "j100",
                                name = "Classic Rock Jam",
                                duration = 220,
                                artistName = "Horizon Band",
                                audio = "https://mp3d.jamendo.com/?trackid=j100&fresh=1",
                                audiodownloadAllowed = true
                            )
                        )
                    )
                )

            override suspend fun searchPlaylists(clientId: String, format: String, limit: Int, nameSearch: String) =
                Response.success(JamendoPlaylistsResponse(results = listOf(JamendoPlaylistDto(id = "pl1", name = "Rock Mix"))))

            override suspend fun getPlaylistTracks(clientId: String, format: String, playlistId: String, limit: Int, audioFormat: String) =
                Response.success(JamendoPlaylistsResponse())

            override suspend fun getArtistTracks(clientId: String, format: String, artistId: String, limit: Int, audioFormat: String) =
                Response.success(JamendoTracksResponse())
        }

        val client = MultiProviderMusicClient(
            audiusApi = rateLimitedAudius,
            jamendoApi = workingJamendo,
            coordinator = coordinator,
            storage = InMemoryProtectionStorage(),
            gson = Gson(),
            clock = clock,
            jamendoClientIdProvider = { "jam_test_id" }
        )

        val fallback = client.searchUnifiedMusic("Classic Rock", SearchProviderFilter.ALL).getOrThrow()
        assertTrue(fallback.usedFallbackProvider)
        assertEquals(OnlineMusicProvider.JAMENDO, fallback.activeProvider)
        assertEquals(1, fallback.tracks.size)
        assertEquals("CC BY-NC", fallback.tracks.first().licenseName)
        assertEquals(CircuitState.OPEN, coordinator.getHealth(ApiProvider.AUDIUS).circuitState)
        assertEquals(1, audiusCalls.get())
        assertEquals(1, jamendoCalls.get())

        // Second search during Audius cooldown skips Audius completely and uses Jamendo directly
        client.searchUnifiedMusic("Indie Folk", SearchProviderFilter.ALL).getOrThrow()
        assertEquals(1, audiusCalls.get())
        assertEquals(2, jamendoCalls.get())

        // Verify local SongEntity defaults keep local vs online cleanly separated
        val localEntity = SongEntity(
            id = 42L,
            title = "Local Track",
            artist = "Local Artist",
            album = "Downloads",
            albumId = 1L,
            durationMs = 180_000L,
            contentUri = "content://media/external/audio/media/42",
            artworkUri = null,
            mimeType = "audio/mpeg",
            bitrate = 320_000,
            sizeBytes = 5_000_000L,
            folderPath = "Music/",
            dateAddedSec = 100L,
            genre = "Local Audio"
        )
        assertEquals("LOCAL", localEntity.sourceType)
        assertFalse(fallback.tracks.first().toSong().isYouTube)
        assertTrue(fallback.tracks.first().toSong().isJamendo)
    }
}
