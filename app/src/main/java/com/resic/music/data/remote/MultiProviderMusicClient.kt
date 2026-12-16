package com.resic.music.data.remote

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.resic.music.domain.model.OnlineMusicProvider
import com.resic.music.domain.model.OnlineTrackItem
import com.resic.music.domain.model.PlaybackAccessTier
import com.resic.music.domain.model.SearchProviderFilter
import com.resic.music.domain.model.UnifiedSearchResult
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlinx.coroutines.CancellationException
import retrofit2.Response

class MultiProviderMusicClient(
    private val audiusApi: AudiusApiService,
    private val jamendoApi: JamendoApiService,
    private val coordinator: ApiProtectionCoordinator,
    storage: ProtectionStorage,
    gson: Gson,
    private val clock: ProtectionClock = SystemProtectionClock,
    private val jamendoClientIdProvider: () -> String,
    private val audiusAppNameProvider: () -> String = { "ReSicMusicPlayer" }
) {
    private data class CachedTrackList(
        val items: List<OnlineTrackItem> = emptyList()
    )

    private data class EphemeralStreamEntry(
        val streamUrl: String,
        val cachedAtMs: Long
    )

    private val audiusHostCache = PersistentTtlCache<String>(
        storageKey = "resic_audius_host_v1",
        storage = storage,
        gson = gson,
        clock = clock,
        valueType = String::class.java,
        maxEntries = 4
    )

    private val trackSearchCache = PersistentTtlCache<CachedTrackList>(
        storageKey = "resic_multiprovider_search_v2",
        storage = storage,
        gson = gson,
        clock = clock,
        valueType = CachedTrackList::class.java,
        maxEntries = 80
    )

    private val playlistSearchCache = PersistentTtlCache<CachedTrackList>(
        storageKey = "resic_multiprovider_playlists_v2",
        storage = storage,
        gson = gson,
        clock = clock,
        valueType = CachedTrackList::class.java,
        maxEntries = 40
    )

    // Ephemeral in-memory only cache: NEVER persisted to disk
    private val ephemeralStreamUrls = ConcurrentHashMap<String, EphemeralStreamEntry>()

    suspend fun searchUnifiedMusic(
        query: String,
        providerFilter: SearchProviderFilter = SearchProviderFilter.ALL,
        playlistsOnly: Boolean = false
    ): Result<UnifiedSearchResult> {
        val trimmed = query.trim()
        val norm = ApiProtectionUtils.normalizeSearchKey(trimmed)
        if (norm.isBlank()) {
            return Result.success(UnifiedSearchResult())
        }

        return try {
            when (providerFilter) {
                SearchProviderFilter.AUDIUS -> {
                    val items = if (playlistsOnly) searchAudiusPlaylists(trimmed) else searchAudiusTracks(trimmed)
                    val sorted = if (playlistsOnly) items else sortAndDeduplicate(items, trimmed)
                    Result.success(
                        UnifiedSearchResult(
                            tracks = if (playlistsOnly) emptyList() else sorted,
                            playlists = if (playlistsOnly) sorted else emptyList(),
                            usedFallbackProvider = false,
                            activeProvider = OnlineMusicProvider.AUDIUS
                        )
                    )
                }

                SearchProviderFilter.JAMENDO -> {
                    val items = if (playlistsOnly) searchJamendoPlaylists(trimmed) else searchJamendoTracks(trimmed)
                    val sorted = if (playlistsOnly) items else sortAndDeduplicate(items, trimmed)
                    Result.success(
                        UnifiedSearchResult(
                            tracks = if (playlistsOnly) emptyList() else sorted,
                            playlists = if (playlistsOnly) sorted else emptyList(),
                            usedFallbackProvider = false,
                            activeProvider = OnlineMusicProvider.JAMENDO
                        )
                    )
                }

                SearchProviderFilter.ALL -> searchWithSmartFallback(trimmed, playlistsOnly)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private suspend fun searchWithSmartFallback(
        query: String,
        playlistsOnly: Boolean
    ): Result<UnifiedSearchResult> {
        val audiusCooldown = coordinator.getCooldownRemainingMs(ApiProvider.AUDIUS)
        var audiusError: Throwable? = null
        val audiusItems: List<OnlineTrackItem> = if (audiusCooldown > 0L) {
            audiusError = ApiProtectionException(
                provider = ApiProvider.AUDIUS,
                code = ApiProtectionErrorCode.CIRCUIT_OPEN,
                message = ApiProtectionUtils.formatFriendlyCooldownMessage(ApiProvider.AUDIUS, audiusCooldown),
                retryAfterMs = audiusCooldown,
                fromCooldown = true
            )
            emptyList()
        } else {
            try {
                if (playlistsOnly) searchAudiusPlaylists(query) else searchAudiusTracks(query)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                audiusError = t
                emptyList()
            }
        }

        if (audiusItems.isNotEmpty()) {
            val ranked = if (playlistsOnly) audiusItems else sortAndDeduplicate(audiusItems, query)
            return Result.success(
                UnifiedSearchResult(
                    tracks = if (playlistsOnly) emptyList() else ranked,
                    playlists = if (playlistsOnly) ranked else emptyList(),
                    usedFallbackProvider = false,
                    activeProvider = OnlineMusicProvider.AUDIUS
                )
            )
        }

        // Smart fallback to Jamendo if Audius is in cooldown, failed, or returned 0 items
        val jamendoClientId = jamendoClientIdProvider().trim()
        val jamendoCooldown = coordinator.getCooldownRemainingMs(ApiProvider.JAMENDO)

        if (jamendoClientId.isBlank()) {
            val err = audiusError ?: IllegalStateException(
                "No matching tracks found on Audius. Add a Jamendo Client ID to enable secondary fallback."
            )
            return Result.failure(err)
        }

        if (jamendoCooldown > 0L) {
            val err = audiusError ?: ApiProtectionException(
                provider = ApiProvider.JAMENDO,
                code = ApiProtectionErrorCode.CIRCUIT_OPEN,
                message = ApiProtectionUtils.formatFriendlyCooldownMessage(ApiProvider.JAMENDO, jamendoCooldown),
                retryAfterMs = jamendoCooldown,
                fromCooldown = true
            )
            return Result.failure(err)
        }

        val jamendoItems = try {
            if (playlistsOnly) searchJamendoPlaylists(query) else searchJamendoTracks(query)
        } catch (ce: CancellationException) {
            throw ce
        } catch (jamendoErr: Throwable) {
            val combinedMsg = buildString {
                append(audiusError?.message ?: "Audius returned no matches.")
                append(" Secondary fallback (Jamendo) unavailable: ")
                append(jamendoErr.message ?: "Request failed.")
            }
            return Result.failure(IllegalStateException(combinedMsg, jamendoErr))
        }

        if (jamendoItems.isEmpty() && audiusError != null) {
            return Result.failure(audiusError)
        }

        val ranked = if (playlistsOnly) jamendoItems else sortAndDeduplicate(jamendoItems, query)
        val fallbackReason = when {
            audiusError != null -> "Audius temporarily paused (${audiusError.message ?: "unavailable"}) · Showing Jamendo catalog"
            else -> "No exact Audius matches · Showing Jamendo catalog"
        }

        return Result.success(
            UnifiedSearchResult(
                tracks = if (playlistsOnly) emptyList() else ranked,
                playlists = if (playlistsOnly) ranked else emptyList(),
                usedFallbackProvider = true,
                activeProvider = OnlineMusicProvider.JAMENDO,
                fallbackNotice = fallbackReason
            )
        )
    }

    suspend fun searchAudiusTracks(query: String): List<OnlineTrackItem> {
        val norm = ApiProtectionUtils.normalizeSearchKey(query)
        val cacheKey = "audius|tracks|$norm"
        trackSearchCache.getFresh(cacheKey)?.let { return it.items }

        val stale = trackSearchCache.getStale(cacheKey)
        return try {
            val host = resolveAudiusHost()
            val appName = audiusAppName()
            val dtoList = coordinator.runSingleFlight(ApiProvider.AUDIUS, "audius-search:$norm") {
                val url = "${host.trimEnd('/')}/v1/tracks/search"
                val resp = coordinator.execute(
                    provider = ApiProvider.AUDIUS,
                    flightKey = "audius-tracks-http:$norm"
                ) {
                    toHttpCallResult(audiusApi.searchTracks(url = url, query = query, appName = appName))
                }
                resp?.data.orEmpty()
            }
            val mapped = dtoList.mapNotNull { mapAudiusTrack(it) }
                .map { it.copy(transientStreamUrl = null) }
            trackSearchCache.put(cacheKey, CachedTrackList(mapped), SEARCH_FRESH_TTL_MS, SEARCH_STALE_TTL_MS)
            mapped
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            stale?.items ?: throw t
        }
    }

    suspend fun searchAudiusPlaylists(query: String): List<OnlineTrackItem> {
        val norm = ApiProtectionUtils.normalizeSearchKey(query)
        val cacheKey = "audius|playlists|$norm"
        playlistSearchCache.getFresh(cacheKey)?.let { return it.items }

        val stale = playlistSearchCache.getStale(cacheKey)
        return try {
            val host = resolveAudiusHost()
            val appName = audiusAppName()
            val dtoList = coordinator.runSingleFlight(ApiProvider.AUDIUS, "audius-pl:$norm") {
                val url = "${host.trimEnd('/')}/v1/playlists/search"
                val resp = coordinator.execute(
                    provider = ApiProvider.AUDIUS,
                    flightKey = "audius-pl-http:$norm"
                ) {
                    toHttpCallResult(audiusApi.searchPlaylists(url = url, query = query, appName = appName))
                }
                resp?.data.orEmpty()
            }
            val mapped = dtoList.mapNotNull { pl ->
                val pid = pl.id?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val title = pl.playlistName?.takeIf { it.isNotBlank() } ?: "Audius Playlist"
                val artist = pl.user?.name?.takeIf { it.isNotBlank() }
                    ?: pl.user?.handle?.takeIf { it.isNotBlank() }
                    ?: "Audius Curator"
                OnlineTrackItem(
                    id = "audius-playlist:$pid",
                    externalId = pid,
                    provider = OnlineMusicProvider.AUDIUS,
                    providerLabel = "Audius",
                    title = title,
                    artist = artist,
                    artistId = pl.user?.id,
                    album = "Audius Playlist",
                    genre = "Audius Playlist",
                    artworkUrl = validateHttpsUrl(pl.artwork?.bestUrl()),
                    durationMs = 0L,
                    playbackTier = PlaybackAccessTier.FULL_TRACK,
                    isPlaylist = true,
                    trackCount = pl.trackCount ?: pl.tracks?.size,
                    canonicalUri = "audius://playlist/$pid",
                    popularityScore = pl.totalPlayCount ?: 0L
                )
            }
            playlistSearchCache.put(cacheKey, CachedTrackList(mapped), SEARCH_FRESH_TTL_MS, SEARCH_STALE_TTL_MS)
            mapped
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            stale?.items ?: throw t
        }
    }

    suspend fun searchJamendoTracks(query: String): List<OnlineTrackItem> {
        val clientId = jamendoClientIdProvider().trim()
        if (clientId.isBlank()) {
            throw IllegalStateException("Jamendo Client ID is not configured in local.properties or CI secrets.")
        }
        val norm = ApiProtectionUtils.normalizeSearchKey(query)
        val cacheKey = "jamendo|tracks|$norm"
        trackSearchCache.getFresh(cacheKey)?.let { return it.items }

        val stale = trackSearchCache.getStale(cacheKey)
        return try {
            val results = coordinator.runSingleFlight(ApiProvider.JAMENDO, "jamendo-search:$norm") {
                val resp = coordinator.execute(
                    provider = ApiProvider.JAMENDO,
                    flightKey = "jamendo-tracks-http:$norm"
                ) {
                    toHttpCallResult(jamendoApi.searchTracks(clientId = clientId, search = query))
                }
                val headers = resp?.headers
                if (headers?.code != null && headers.code != 0) {
                    throw ApiProtectionException(
                        provider = ApiProvider.JAMENDO,
                        code = if (headers.code == 4) ApiProtectionErrorCode.UNAUTHORIZED else ApiProtectionErrorCode.CLIENT_ERROR,
                        message = headers.errorMessage?.takeIf { it.isNotBlank() }
                            ?: "Jamendo rejected the request. Check your JAMENDO_CLIENT_ID."
                    )
                }
                resp?.results.orEmpty()
            }
            // Strip transient audio URLs before writing to persistent search cache
            val mapped = results.mapNotNull { mapJamendoTrack(it) }
                .map { item ->
                    item.transientStreamUrl?.let { freshUrl ->
                        ephemeralStreamUrls[item.canonicalUri] = EphemeralStreamEntry(freshUrl, clock.nowMs())
                    }
                    item.copy(transientStreamUrl = null)
                }
            trackSearchCache.put(cacheKey, CachedTrackList(mapped), SEARCH_FRESH_TTL_MS, SEARCH_STALE_TTL_MS)
            mapped
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            stale?.items ?: throw t
        }
    }

    suspend fun searchJamendoPlaylists(query: String): List<OnlineTrackItem> {
        val clientId = jamendoClientIdProvider().trim()
        if (clientId.isBlank()) {
            throw IllegalStateException("Jamendo Client ID is not configured in local.properties or CI secrets.")
        }
        val norm = ApiProtectionUtils.normalizeSearchKey(query)
        val cacheKey = "jamendo|playlists|$norm"
        playlistSearchCache.getFresh(cacheKey)?.let { return it.items }

        val stale = playlistSearchCache.getStale(cacheKey)
        return try {
            val results = coordinator.runSingleFlight(ApiProvider.JAMENDO, "jamendo-pl:$norm") {
                val resp = coordinator.execute(
                    provider = ApiProvider.JAMENDO,
                    flightKey = "jamendo-pl-http:$norm"
                ) {
                    toHttpCallResult(jamendoApi.searchPlaylists(clientId = clientId, nameSearch = query))
                }
                resp?.results.orEmpty()
            }
            val mapped = results.mapNotNull { pl ->
                val pid = pl.id?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                OnlineTrackItem(
                    id = "jamendo-playlist:$pid",
                    externalId = pid,
                    provider = OnlineMusicProvider.JAMENDO,
                    providerLabel = "Jamendo",
                    title = pl.name?.takeIf { it.isNotBlank() } ?: "Jamendo Playlist",
                    artist = pl.userName?.takeIf { it.isNotBlank() } ?: "Jamendo Curator",
                    album = "Jamendo Playlist",
                    genre = "Jamendo Playlist",
                    artworkUrl = null,
                    durationMs = 0L,
                    playbackTier = PlaybackAccessTier.FULL_TRACK,
                    isPlaylist = true,
                    trackCount = pl.tracks?.size,
                    canonicalUri = "jamendo://playlist/$pid"
                )
            }
            playlistSearchCache.put(cacheKey, CachedTrackList(mapped), SEARCH_FRESH_TTL_MS, SEARCH_STALE_TTL_MS)
            mapped
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            stale?.items ?: throw t
        }
    }

    suspend fun getOnlinePlaylistTracks(playlist: OnlineTrackItem): Result<List<OnlineTrackItem>> = try {
        when (playlist.provider) {
            OnlineMusicProvider.AUDIUS -> {
                val host = resolveAudiusHost()
                val appName = audiusAppName()
                val url = "${host.trimEnd('/')}/v1/playlists/${encodePath(playlist.externalId)}/tracks"
                val resp = coordinator.execute(
                    provider = ApiProvider.AUDIUS,
                    flightKey = "audius-pl-tracks:${playlist.externalId}"
                ) {
                    toHttpCallResult(audiusApi.getPlaylistTracks(url = url, appName = appName))
                }
                val tracks = resp?.data.orEmpty().mapNotNull { mapAudiusTrack(it) }
                Result.success(tracks)
            }

            OnlineMusicProvider.JAMENDO -> {
                val clientId = jamendoClientIdProvider().trim()
                if (clientId.isBlank()) {
                    Result.failure(IllegalStateException("Jamendo Client ID is required to load playlists."))
                } else {
                    val resp = coordinator.execute(
                        provider = ApiProvider.JAMENDO,
                        flightKey = "jamendo-pl-tracks:${playlist.externalId}"
                    ) {
                        toHttpCallResult(
                            jamendoApi.getPlaylistTracks(clientId = clientId, playlistId = playlist.externalId)
                        )
                    }
                    val tracks = resp?.results.orEmpty()
                        .flatMap { it.tracks.orEmpty() }
                        .mapNotNull { mapJamendoTrack(it) }
                        .map { item ->
                            item.transientStreamUrl?.let { freshUrl ->
                                ephemeralStreamUrls[item.canonicalUri] = EphemeralStreamEntry(freshUrl, clock.nowMs())
                            }
                            item.copy(transientStreamUrl = null)
                        }
                    Result.success(tracks)
                }
            }

            OnlineMusicProvider.YOUTUBE_MUSIC -> Result.success(emptyList())
        }
    } catch (ce: CancellationException) {
        throw ce
    } catch (t: Throwable) {
        Result.failure(t)
    }

    suspend fun resolveFreshStreamUrl(contentUri: String, forceRefresh: Boolean = false): Result<String> {
        if (!forceRefresh) {
            ephemeralStreamUrls[contentUri]?.let { entry ->
                if ((clock.nowMs() - entry.cachedAtMs) < EPHEMERAL_STREAM_TTL_MS) {
                    return Result.success(entry.streamUrl)
                }
            }
        } else {
            ephemeralStreamUrls.remove(contentUri)
        }

        return try {
            when {
                contentUri.startsWith("audius://track/") -> {
                    val trackId = contentUri.removePrefix("audius://track/").trim()
                    if (trackId.isBlank()) {
                        return Result.failure(IllegalStateException("Invalid Audius track identifier."))
                    }
                    val host = resolveAudiusHost(forceRefresh = forceRefresh)
                    val appName = audiusAppName()
                    // Verify streamable & non-gated access via track metadata
                    val metaUrl = "${host.trimEnd('/')}/v1/tracks/${encodePath(trackId)}"
                    val trackResp = coordinator.execute(
                        provider = ApiProvider.AUDIUS,
                        flightKey = "audius-meta:$trackId"
                    ) {
                        toHttpCallResult(audiusApi.getTrack(url = metaUrl, appName = appName))
                    }
                    val dto = trackResp?.data
                    if (dto != null && determineAudiusTier(dto) == PlaybackAccessTier.UNAVAILABLE) {
                        return Result.failure(
                            IllegalStateException("This Audius track is stream-gated or restricted by the artist.")
                        )
                    }
                    val freshStream = validateHttpsUrl(
                        "${host.trimEnd('/')}/v1/tracks/${encodePath(trackId)}/stream?app_name=${encodeQuery(appName)}"
                    ) ?: return Result.failure(IllegalStateException("Audius returned an insecure stream URL."))
                    ephemeralStreamUrls[contentUri] = EphemeralStreamEntry(freshStream, clock.nowMs())
                    Result.success(freshStream)
                }

                contentUri.startsWith("jamendo://track/") -> {
                    val trackId = contentUri.removePrefix("jamendo://track/").trim()
                    val clientId = jamendoClientIdProvider().trim()
                    if (trackId.isBlank() || clientId.isBlank()) {
                        return Result.failure(
                            IllegalStateException("Jamendo Client ID is required to stream Jamendo tracks.")
                        )
                    }
                    val resp = coordinator.execute(
                        provider = ApiProvider.JAMENDO,
                        flightKey = "jamendo-track:$trackId"
                    ) {
                        toHttpCallResult(jamendoApi.getTrackById(clientId = clientId, id = trackId))
                    }
                    val dto = resp?.results?.firstOrNull()
                    val mapped = dto?.let { mapJamendoTrack(it) }
                    val streamUrl = mapped?.transientStreamUrl
                    if (mapped == null || mapped.playbackTier == PlaybackAccessTier.UNAVAILABLE || streamUrl.isNullOrBlank()) {
                        return Result.failure(
                            IllegalStateException("This Jamendo track is unavailable for streaming.")
                        )
                    }
                    ephemeralStreamUrls[contentUri] = EphemeralStreamEntry(streamUrl, clock.nowMs())
                    Result.success(streamUrl)
                }

                contentUri.startsWith("https://") -> Result.success(contentUri)

                else -> Result.failure(IllegalStateException("Track cannot be resolved for online streaming."))
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    suspend fun getUnifiedHomeRecommendations(
        seedQueries: List<String>,
        excludeCanonicalUris: Set<String>
    ): Result<List<OnlineTrackItem>> {
        val queries = seedQueries.ifEmpty { listOf("electronic chill", "acoustic ambient") }.take(2)
        val collected = mutableListOf<OnlineTrackItem>()
        var lastErr: Throwable? = null

        for (q in queries) {
            val res = searchUnifiedMusic(q, SearchProviderFilter.ALL, playlistsOnly = false)
            res.fold(
                onSuccess = { collected.addAll(it.tracks.filter { tr -> tr.playbackTier != PlaybackAccessTier.UNAVAILABLE }) },
                onFailure = { lastErr = it }
            )
        }

        if (collected.isEmpty() && lastErr != null) {
            return Result.failure(lastErr!!)
        }

        val deduped = sortAndDeduplicate(collected, queries.firstOrNull().orEmpty())
        val fresh = deduped.filter { it.canonicalUri !in excludeCanonicalUris }
        val finalList = (if (fresh.size >= 6) fresh else fresh + deduped.filter { it.canonicalUri in excludeCanonicalUris })
            .take(8)
        return Result.success(finalList)
    }

    private suspend fun resolveAudiusHost(forceRefresh: Boolean = false): String {
        if (!forceRefresh) {
            audiusHostCache.getFresh(AUDIUS_HOST_CACHE_KEY)?.let { cached ->
                validateHttpsUrl(cached)?.let { return it }
            }
        }
        val candidates = try {
            val resp = coordinator.execute(
                provider = ApiProvider.AUDIUS,
                flightKey = "audius-discovery-hosts"
            ) {
                toHttpCallResult(audiusApi.getDiscoveryHosts("https://api.audius.co/"))
            }
            resp?.data.orEmpty().mapNotNull { validateHttpsUrl(it) }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            audiusHostCache.getStale(AUDIUS_HOST_CACHE_KEY)?.let { staleHost ->
                return staleHost
            }
            throw t
        }

        val chosen = candidates.firstOrNull()
            ?: "https://discoveryprovider.audius.co"
        audiusHostCache.put(AUDIUS_HOST_CACHE_KEY, chosen, HOST_FRESH_TTL_MS, HOST_STALE_TTL_MS)
        return chosen
    }

    private fun mapAudiusTrack(dto: AudiusTrackDto): OnlineTrackItem? {
        val id = dto.id?.takeIf { it.isNotBlank() } ?: return null
        val title = dto.title?.takeIf { it.isNotBlank() } ?: return null
        val artist = dto.user?.name?.takeIf { it.isNotBlank() }
            ?: dto.user?.handle?.takeIf { it.isNotBlank() }
            ?: "Audius Artist"
        val tier = determineAudiusTier(dto)
        val durationMs = ((dto.duration ?: 180.0) * 1000.0).roundToLong().coerceAtLeast(1_000L)
        return OnlineTrackItem(
            id = "audius:$id",
            externalId = id,
            provider = OnlineMusicProvider.AUDIUS,
            providerLabel = "Audius",
            title = title,
            artist = artist,
            artistId = dto.user?.id,
            album = dto.mood?.takeIf { it.isNotBlank() } ?: dto.genre?.takeIf { it.isNotBlank() } ?: "Audius",
            genre = dto.genre?.takeIf { it.isNotBlank() } ?: "Audius",
            artworkUrl = validateHttpsUrl(dto.artwork?.bestUrl()),
            durationMs = durationMs,
            playbackTier = tier,
            licenseName = if (tier == PlaybackAccessTier.FULL_TRACK) "Audius Open Stream" else "Stream-Gated",
            isPlaylist = false,
            canonicalUri = "audius://track/$id",
            popularityScore = (dto.playCount ?: 0L) + (dto.favoriteCount ?: 0L) * 4L
        )
    }

    private fun mapJamendoTrack(dto: JamendoTrackDto): OnlineTrackItem? {
        val id = dto.id?.takeIf { it.isNotBlank() } ?: return null
        val title = dto.name?.takeIf { it.isNotBlank() } ?: return null
        val artist = dto.artistName?.takeIf { it.isNotBlank() } ?: "Jamendo Artist"
        val safeAudio = validateHttpsUrl(dto.audio)
        val tier = when {
            safeAudio.isNullOrBlank() -> PlaybackAccessTier.UNAVAILABLE
            dto.audiodownloadAllowed == false && (dto.duration ?: 0) in 1..35 -> PlaybackAccessTier.PREVIEW
            else -> PlaybackAccessTier.FULL_TRACK
        }
        val license = extractJamendoLicenseLabel(dto.licenseCcUrl, dto.audiodownloadAllowed)
        val durationMs = ((dto.duration ?: 180) * 1000L).coerceAtLeast(1_000L)
        val genreTag = dto.musicInfo?.tags?.get("genres")?.firstOrNull()?.replaceFirstChar {
            if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString()
        }
        return OnlineTrackItem(
            id = "jamendo:$id",
            externalId = id,
            provider = OnlineMusicProvider.JAMENDO,
            providerLabel = "Jamendo",
            title = title,
            artist = artist,
            artistId = dto.artistId,
            album = dto.albumName?.takeIf { it.isNotBlank() } ?: "Jamendo Music",
            genre = genreTag ?: "Creative Commons",
            artworkUrl = validateHttpsUrl(dto.albumImage ?: dto.image),
            durationMs = durationMs,
            playbackTier = tier,
            licenseName = license,
            isPlaylist = false,
            canonicalUri = "jamendo://track/$id",
            popularityScore = if (tier == PlaybackAccessTier.FULL_TRACK) 100L else 20L,
            transientStreamUrl = safeAudio
        )
    }

    private fun extractJamendoLicenseLabel(url: String?, downloadAllowed: Boolean?): String {
        val lower = url.orEmpty().lowercase(Locale.ROOT)
        val code = when {
            lower.contains("by-nc-nd") -> "CC BY-NC-ND"
            lower.contains("by-nc-sa") -> "CC BY-NC-SA"
            lower.contains("by-nc") -> "CC BY-NC"
            lower.contains("by-sa") -> "CC BY-SA"
            lower.contains("by-nd") -> "CC BY-ND"
            lower.contains("/licenses/by/") -> "CC BY"
            else -> if (downloadAllowed == true) "Jamendo Free License" else "Jamendo Stream License"
        }
        return code
    }

    private fun <T> toHttpCallResult(response: Response<T>): HttpCallResult<T> {
        val retryAfter = response.headers()["Retry-After"]
        return if (response.isSuccessful) {
            HttpCallResult(
                statusCode = response.code(),
                body = response.body(),
                retryAfterHeader = retryAfter
            )
        } else {
            val rawErr = runCatching { response.errorBody()?.string() }.getOrNull()
            val msg = rawErr?.let {
                runCatching {
                    val obj = JsonParser.parseString(it).asJsonObject
                    obj.get("message")?.asString
                        ?: obj.get("error")?.asString
                        ?: obj.getAsJsonObject("error")?.get("message")?.asString
                }.getOrNull()
            } ?: rawErr
            HttpCallResult(
                statusCode = response.code(),
                body = null,
                retryAfterHeader = retryAfter,
                errorMessage = ApiProtectionUtils.sanitizeUrlForLogs(msg ?: "HTTP ${response.code()}")
            )
        }
    }

    private fun audiusAppName(): String =
        audiusAppNameProvider().trim().ifBlank { "ReSicMusicPlayer" }

    private fun encodePath(segment: String): String =
        URLEncoder.encode(segment, "UTF-8").replace("+", "%20")

    private fun encodeQuery(value: String): String =
        URLEncoder.encode(value, "UTF-8")

    companion object {
        private const val AUDIUS_HOST_CACHE_KEY = "active_audius_node"
        private const val HOST_FRESH_TTL_MS = 6 * 60 * 60_000L
        private const val HOST_STALE_TTL_MS = 24 * 60 * 60_000L
        private const val SEARCH_FRESH_TTL_MS = 6 * 60 * 60_000L
        private const val SEARCH_STALE_TTL_MS = 24 * 60 * 60_000L
        private const val EPHEMERAL_STREAM_TTL_MS = 10 * 60_000L

        fun determineAudiusTier(dto: AudiusTrackDto): PlaybackAccessTier {
            if (dto.isStreamable == false) return PlaybackAccessTier.UNAVAILABLE
            if (dto.isStreamGated == true) return PlaybackAccessTier.UNAVAILABLE
            if (dto.streamConditions != null && !dto.streamConditions.isJsonNull) return PlaybackAccessTier.UNAVAILABLE
            if (dto.access?.stream == false) return PlaybackAccessTier.UNAVAILABLE
            return PlaybackAccessTier.FULL_TRACK
        }

        fun validateHttpsUrl(raw: String?): String? {
            val trimmed = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
            return if (trimmed.startsWith("https://", ignoreCase = true)) trimmed else null
        }

        fun normalizeFingerprint(title: String, artist: String): String {
            val cleanTitle = title.lowercase(Locale.ROOT)
                .replace(Regex("\\([^)]*\\)|\\[[^\\]]*\\]"), "")
                .replace(Regex("[^a-z0-9 ]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            val cleanArtist = artist.lowercase(Locale.ROOT)
                .replace(Regex("[^a-z0-9 ]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            return "$cleanTitle::$cleanArtist"
        }

        fun sortAndDeduplicate(items: List<OnlineTrackItem>, query: String): List<OnlineTrackItem> {
            val qLower = ApiProtectionUtils.normalizeSearchKey(query)
            val seen = LinkedHashMap<String, OnlineTrackItem>()
            for (item in items) {
                val fp = normalizeFingerprint(item.title, item.artist)
                val existing = seen[fp]
                if (existing == null || tierPriority(item.playbackTier) > tierPriority(existing.playbackTier)) {
                    seen[fp] = item
                }
            }
            return seen.values.sortedByDescending { scoreTrackRelevance(it, qLower) }
        }

        private fun tierPriority(tier: PlaybackAccessTier): Int = when (tier) {
            PlaybackAccessTier.FULL_TRACK -> 3
            PlaybackAccessTier.PREVIEW -> 2
            PlaybackAccessTier.UNAVAILABLE -> 1
        }

        fun scoreTrackRelevance(track: OnlineTrackItem, normalizedQuery: String): Double {
            var score = 0.0
            val title = track.title.lowercase(Locale.ROOT)
            val artist = track.artist.lowercase(Locale.ROOT)
            if (normalizedQuery.isNotBlank()) {
                if (title == normalizedQuery) score += 160.0
                else if (title.contains(normalizedQuery)) score += 95.0
                if (artist.contains(normalizedQuery)) score += 70.0
                normalizedQuery.split(' ').filter { it.length >= 2 }.forEach { token ->
                    if (title.contains(token)) score += 20.0
                    if (artist.contains(token)) score += 14.0
                }
            }
            score += when (track.playbackTier) {
                PlaybackAccessTier.FULL_TRACK -> 50.0
                PlaybackAccessTier.PREVIEW -> 15.0
                PlaybackAccessTier.UNAVAILABLE -> -80.0
            }
            if (track.artworkUrl != null) score += 8.0
            if (track.popularityScore > 0L) {
                score += (kotlin.math.ln1p(track.popularityScore.toDouble()) * 3.0).coerceAtMost(25.0)
            }
            return score
        }
    }
}
