package com.resic.music.data.repository

import com.google.gson.JsonParser
import com.resic.music.BuildConfig
import com.resic.music.data.local.datastore.SettingsDataStore
import com.resic.music.data.local.db.FavoriteDao
import com.resic.music.data.local.db.FavoriteEntity
import com.resic.music.data.local.db.HistoryDao
import com.resic.music.data.local.db.PlaybackHistoryEntity
import com.resic.music.data.local.db.PlaylistDao
import com.resic.music.data.local.db.PlaylistEntity
import com.resic.music.data.local.db.PlaylistSongCrossRef
import com.resic.music.data.local.db.RecentlyPlayedEntity
import com.resic.music.data.local.db.SearchHistoryEntity
import com.resic.music.data.local.db.SongDao
import com.resic.music.data.local.db.SongEntity
import com.resic.music.data.local.mediastore.LocalMusicScanner
import com.resic.music.data.remote.ApiProtectionErrorCode
import com.resic.music.data.remote.ApiProtectionException
import com.resic.music.data.remote.ApiProtectionManager
import com.resic.music.data.remote.ApiProtectionUtils
import com.resic.music.data.remote.ApiProvider
import com.resic.music.data.remote.AudiusApiService
import com.resic.music.data.remote.HttpCallResult
import com.resic.music.data.remote.JamendoApiService
import com.resic.music.data.remote.LrcLibRecordDto
import com.resic.music.data.remote.LyricsApiService
import com.resic.music.data.remote.MultiProviderMusicClient
import com.resic.music.data.remote.YouTubeApiService
import com.resic.music.data.remote.YouTubeVideoDetailItem
import com.resic.music.domain.model.AppSettings
import com.resic.music.domain.model.ListeningStats
import com.resic.music.domain.model.OnlineTrackItem
import com.resic.music.domain.model.OnlineVideoItem
import com.resic.music.domain.model.PlaybackAccessTier
import com.resic.music.domain.model.Playlist
import com.resic.music.domain.model.SearchProviderFilter
import com.resic.music.domain.model.Song
import com.resic.music.domain.model.SongLyrics
import com.resic.music.domain.model.SortOrder
import com.resic.music.domain.model.UnifiedSearchResult
import com.resic.music.domain.repository.DiscoveryRepository
import com.resic.music.domain.repository.LyricsRepository
import com.resic.music.domain.repository.MusicRepository
import com.resic.music.domain.repository.SettingsRepository
import com.resic.music.utils.LrcParser
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private fun SongEntity.toDomain(): Song {
    val tier = runCatching { PlaybackAccessTier.valueOf(playbackTier) }
        .getOrDefault(PlaybackAccessTier.FULL_TRACK)
    return Song(
        id = id,
        title = title,
        artist = artist,
        album = album,
        albumId = albumId,
        durationMs = durationMs,
        contentUri = contentUri,
        artworkUri = artworkUri,
        mimeType = mimeType,
        bitrate = bitrate,
        sizeBytes = sizeBytes,
        folderPath = folderPath,
        dateAddedSec = dateAddedSec,
        genre = genre,
        sourceType = sourceType,
        providerName = providerName,
        playbackTier = tier,
        licenseName = licenseName
    )
}

@Singleton
class MusicRepositoryImpl @Inject constructor(
    private val songDao: SongDao,
    private val playlistDao: PlaylistDao,
    private val favoriteDao: FavoriteDao,
    private val historyDao: HistoryDao,
    private val localScanner: LocalMusicScanner
) : MusicRepository {

    override fun observeLocalSongs(sortOrder: SortOrder): Flow<List<Song>> {
        val source = when (sortOrder) {
            SortOrder.TITLE -> songDao.observeAllByTitle()
            SortOrder.ARTIST -> songDao.observeAllByArtist()
            SortOrder.ALBUM -> songDao.observeAllByAlbum()
            SortOrder.RECENTLY_ADDED -> songDao.observeAllByRecentlyAdded()
        }
        return source.map { list -> list.map { it.toDomain() } }
    }

    override suspend fun scanDeviceMusic(): Result<Int> = runCatching {
        val scanned = localScanner.scanAudioFiles()
        songDao.upsertAll(scanned)
        if (scanned.isNotEmpty()) {
            songDao.deleteMissing(scanned.map { it.id })
        }
        scanned.size
    }

    override fun observeFavorites(): Flow<List<Song>> =
        favoriteDao.observeFavoriteSongs().map { list -> list.map { it.toDomain() } }

    override fun observeFavoriteIds(): Flow<Set<Long>> =
        favoriteDao.observeFavoriteIds().map { it.toSet() }

    override suspend fun toggleFavorite(songId: Long) {
        if (favoriteDao.isFavorite(songId)) {
            favoriteDao.delete(songId)
        } else {
            favoriteDao.insert(FavoriteEntity(songId = songId))
        }
    }

    override fun observePlaylists(): Flow<List<Playlist>> =
        playlistDao.observePlaylists().map { entities ->
            entities.map { entity ->
                val count = playlistDao.observeSongCount(entity.id).first()
                Playlist(
                    id = entity.id,
                    name = entity.name,
                    description = entity.description,
                    songCount = count,
                    createdAt = entity.createdAt
                )
            }
        }

    override fun observePlaylistSongs(playlistId: Long): Flow<List<Song>> =
        playlistDao.observePlaylistSongs(playlistId).map { list -> list.map { it.toDomain() } }

    override suspend fun createPlaylist(name: String, description: String): Long =
        playlistDao.insertPlaylist(PlaylistEntity(name = name, description = description))

    override suspend fun addSongToPlaylist(playlistId: Long, songId: Long) {
        playlistDao.addSongToPlaylist(PlaylistSongCrossRef(playlistId = playlistId, songId = songId))
    }

    override suspend fun removeSongFromPlaylist(playlistId: Long, songId: Long) {
        playlistDao.removeSongFromPlaylist(playlistId, songId)
    }

    override suspend fun deletePlaylist(playlistId: Long) {
        playlistDao.deletePlaylist(playlistId)
    }

    override fun observeRecentlyPlayed(): Flow<List<Song>> =
        historyDao.observeRecentlyPlayed().map { list -> list.map { it.toDomain() } }

    override fun observeListeningStats(): Flow<ListeningStats> =
        combine(historyDao.observeHistory(), songDao.observeAllSongsIncludingOnline()) { history, songs ->
            val songMap = songs.associateBy { it.id }
            val totalMinutes = history.sumOf { it.durationListenedMs } / 60_000L
            val artistCounts = mutableMapOf<String, Int>()
            history.forEach { entry ->
                songMap[entry.songId]?.artist?.let { artist ->
                    artistCounts[artist] = (artistCounts[artist] ?: 0) + 1
                }
            }
            val topArtist = artistCounts.maxByOrNull { it.value }?.key ?: "—"
            ListeningStats(
                totalMinutes = totalMinutes,
                totalSongsPlayed = history.size,
                uniqueArtists = artistCounts.size,
                topArtist = topArtist
            )
        }

    override suspend fun recordPlayback(songId: Long, durationListenedMs: Long) {
        val now = System.currentTimeMillis()
        historyDao.insertHistory(
            PlaybackHistoryEntity(
                songId = songId,
                playedAt = now,
                durationListenedMs = durationListenedMs
            )
        )
        historyDao.upsertRecentlyPlayed(
            RecentlyPlayedEntity(songId = songId, lastPlayedAt = now)
        )
    }

    override suspend fun recordYouTubePlayback(video: OnlineVideoItem) {
        val onlineId = -(abs(video.videoId.hashCode().toLong()) + 10_000L)
        val nowSec = System.currentTimeMillis() / 1000L
        songDao.upsertSong(
            SongEntity(
                id = onlineId,
                title = video.title,
                artist = video.channelTitle,
                album = "YouTube Music",
                albumId = 0L,
                durationMs = 210_000L,
                contentUri = "youtube://${video.videoId}",
                artworkUri = video.thumbnailUrl,
                mimeType = "audio/youtube",
                bitrate = 0,
                sizeBytes = 0L,
                folderPath = "YouTube Music (Streaming)",
                dateAddedSec = nowSec,
                genre = "YouTube Music",
                sourceType = "YOUTUBE_MUSIC",
                providerName = "YouTube Music",
                playbackTier = PlaybackAccessTier.FULL_TRACK.name
            )
        )
        recordPlayback(onlineId, 210_000L)
    }

    override suspend fun recordOnlineTrackPlayback(track: OnlineTrackItem) {
        val onlineId = track.stableRoomId()
        val nowSec = System.currentTimeMillis() / 1000L
        val durMs = track.durationMs.coerceAtLeast(1_000L)
        songDao.upsertSong(
            SongEntity(
                id = onlineId,
                title = track.title,
                artist = track.artist,
                album = track.album.ifBlank { track.providerLabel },
                albumId = 0L,
                durationMs = durMs,
                contentUri = track.canonicalUri,
                artworkUri = track.artworkUrl,
                mimeType = if (track.provider.name == "AUDIUS") "audio/audius" else "audio/jamendo",
                bitrate = 0,
                sizeBytes = 0L,
                folderPath = "${track.providerLabel} Streaming",
                dateAddedSec = nowSec,
                genre = track.genre.ifBlank { track.providerLabel },
                sourceType = track.provider.name,
                providerName = track.providerLabel,
                playbackTier = track.playbackTier.name,
                licenseName = track.licenseName
            )
        )
        recordPlayback(onlineId, durMs)
    }

    override fun observeSearchHistory(): Flow<List<String>> = historyDao.observeSearchHistory()

    override suspend fun recordSearchQuery(query: String) {
        historyDao.upsertSearch(SearchHistoryEntity(query = query, searchedAt = System.currentTimeMillis()))
    }

    override suspend fun clearSearchHistory() {
        historyDao.clearSearchHistory()
    }
}

@Singleton
class DiscoveryRepositoryImpl @Inject constructor(
    private val audiusApi: AudiusApiService,
    private val jamendoApi: JamendoApiService,
    private val apiService: YouTubeApiService,
    private val protectionManager: ApiProtectionManager
) : DiscoveryRepository {

    private val multiProviderClient by lazy {
        MultiProviderMusicClient(
            audiusApi = audiusApi,
            jamendoApi = jamendoApi,
            coordinator = protectionManager.coordinator,
            storage = protectionManager.storage,
            gson = protectionManager.gson,
            jamendoClientIdProvider = { BuildConfig.JAMENDO_CLIENT_ID },
            audiusAppNameProvider = { BuildConfig.AUDIUS_APP_NAME }
        )
    }

    override suspend fun searchUnifiedMusic(
        query: String,
        providerFilter: SearchProviderFilter,
        playlistsOnly: Boolean
    ): Result<UnifiedSearchResult> =
        multiProviderClient.searchUnifiedMusic(query, providerFilter, playlistsOnly)

    override suspend fun resolveFreshStreamUrl(
        contentUri: String,
        forceRefresh: Boolean
    ): Result<String> =
        multiProviderClient.resolveFreshStreamUrl(contentUri, forceRefresh)

    override suspend fun getOnlinePlaylistTracks(playlist: OnlineTrackItem): Result<List<OnlineTrackItem>> =
        multiProviderClient.getOnlinePlaylistTracks(playlist)

    override suspend fun getUnifiedHomeRecommendations(
        seedQueries: List<String>,
        excludeCanonicalUris: Set<String>
    ): Result<List<OnlineTrackItem>> =
        multiProviderClient.getUnifiedHomeRecommendations(seedQueries, excludeCanonicalUris)

    private data class CachedYouTubePage(
        val items: List<OnlineVideoItem> = emptyList(),
        val nextPageToken: String? = null
    )

    private val searchCache = protectionManager.createCache<CachedYouTubePage>(
        storageKey = "resic_yt_search_cache_v2",
        valueType = CachedYouTubePage::class.java,
        maxEntries = 60
    )

    private val videoDetailsCache = protectionManager.createCache<YouTubeVideoDetailItem>(
        storageKey = "resic_yt_video_details_v2",
        valueType = YouTubeVideoDetailItem::class.java,
        maxEntries = 150
    )

    private fun extractApiErrorMessage(rawError: String?, fallbackStatus: Int): String {
        if (rawError.isNullOrBlank()) return "HTTP $fallbackStatus"
        val parsed = runCatching {
            JsonParser.parseString(rawError).asJsonObject
                ?.getAsJsonObject("error")
                ?.get("message")
                ?.asString
        }.getOrNull()
        return ApiProtectionUtils.sanitizeUrlForLogs(parsed ?: rawError)
    }

    private fun <T> toHttpCallResult(response: retrofit2.Response<T>): HttpCallResult<T> {
        val retryAfter = response.headers()["Retry-After"]
        return if (response.isSuccessful) {
            HttpCallResult(
                statusCode = response.code(),
                body = response.body(),
                retryAfterHeader = retryAfter
            )
        } else {
            val rawErr = runCatching { response.errorBody()?.string() }.getOrNull()
            HttpCallResult(
                statusCode = response.code(),
                body = null,
                retryAfterHeader = retryAfter,
                errorMessage = extractApiErrorMessage(rawErr, response.code())
            )
        }
    }

    override suspend fun searchYouTubeMusic(
        query: String,
        pageToken: String?
    ): Result<Pair<List<OnlineVideoItem>, String?>> {
        val trimmed = query.trim()
        val normalized = ApiProtectionUtils.normalizeSearchKey(trimmed)
        if (normalized.isBlank()) return Result.success(emptyList<OnlineVideoItem>() to null)

        val cacheKey = "$normalized|${pageToken?.trim() ?: "first"}"
        searchCache.getFresh(cacheKey)?.let { fresh ->
            return Result.success(fresh.items to fresh.nextPageToken)
        }

        val stale = searchCache.getStale(cacheKey)
        val coordinator = protectionManager.coordinator

        val cooldownMs = coordinator.getCooldownRemainingMs(ApiProvider.YOUTUBE_MUSIC)
        if (cooldownMs > 0L) {
            if (stale != null) {
                return Result.success(stale.items to stale.nextPageToken)
            }
            return Result.failure(
                ApiProtectionException(
                    provider = ApiProvider.YOUTUBE_MUSIC,
                    code = ApiProtectionErrorCode.CIRCUIT_OPEN,
                    message = ApiProtectionUtils.formatFriendlyCooldownMessage(
                        ApiProvider.YOUTUBE_MUSIC,
                        cooldownMs
                    ),
                    retryAfterMs = cooldownMs,
                    fromCooldown = true
                )
            )
        }

        val key = BuildConfig.YOUTUBE_API_KEY.trim()
        if (key.isBlank()) {
            if (stale != null) return Result.success(stale.items to stale.nextPageToken)
            return Result.failure(
                IllegalStateException("YouTube API key not configured in local.properties or CI secrets.")
            )
        }

        return try {
            val page = coordinator.runSingleFlight(ApiProvider.YOUTUBE_MUSIC, "yt-page:$cacheKey") {
                searchCache.getFresh(cacheKey)?.let { return@runSingleFlight it }

                val response = coordinator.execute(
                    provider = ApiProvider.YOUTUBE_MUSIC,
                    flightKey = "yt-search-http:$cacheKey"
                ) {
                    toHttpCallResult(
                        apiService.searchVideos(
                            query = trimmed,
                            pageToken = pageToken,
                            apiKey = key
                        )
                    )
                } ?: throw ApiProtectionException(
                    provider = ApiProvider.YOUTUBE_MUSIC,
                    code = ApiProtectionErrorCode.NETWORK_ERROR,
                    message = "Empty response from YouTube Music."
                )

                val videoIds = response.items.mapNotNull { it.id?.videoId }
                val detailsMap = HashMap<String, YouTubeVideoDetailItem>()
                val uncachedIds = mutableListOf<String>()

                for (vid in videoIds) {
                    val cachedDetail = videoDetailsCache.getFresh(vid)
                    if (cachedDetail != null) {
                        detailsMap[vid] = cachedDetail
                    } else {
                        uncachedIds.add(vid)
                    }
                }

                if (uncachedIds.isNotEmpty() && coordinator.getCooldownRemainingMs(ApiProvider.YOUTUBE_MUSIC) == 0L) {
                    runCatching {
                        val sortedIds = uncachedIds.sorted().joinToString(",")
                        val detailResp = coordinator.execute(
                            provider = ApiProvider.YOUTUBE_MUSIC,
                            flightKey = "yt-details:$sortedIds"
                        ) {
                            toHttpCallResult(
                                apiService.getVideoDetails(ids = uncachedIds.joinToString(","), apiKey = key)
                            )
                        }
                        detailResp?.items?.forEach { item ->
                            val id = item.id
                            if (!id.isNullOrBlank()) {
                                detailsMap[id] = item
                                videoDetailsCache.put(id, item, DETAIL_FRESH_TTL_MS, DETAIL_STALE_TTL_MS)
                            }
                        }
                    }.onFailure {
                        for (vid in uncachedIds) {
                            videoDetailsCache.getStale(vid)?.let { detailsMap[vid] = it }
                        }
                    }
                }

                val items = response.items.mapNotNull { item ->
                    val vid = item.id?.videoId ?: return@mapNotNull null
                    val detail = detailsMap[vid]
                    val snip = detail?.snippet ?: item.snippet ?: return@mapNotNull null
                    val rawChannel = cleanEntities(snip.channelTitle ?: "YouTube Music")
                    val isTopic = rawChannel.endsWith(" - Topic", ignoreCase = true)
                    val cleanArtist = if (isTopic) rawChannel.removeSuffix(" - Topic").trim() else rawChannel
                    val cleanTitle = cleanEntities(snip.title ?: "Untitled")
                    val cleanDesc = cleanEntities(snip.description ?: "")
                    OnlineVideoItem(
                        videoId = vid,
                        title = cleanTitle,
                        channelTitle = cleanArtist,
                        thumbnailUrl = snip.thumbnails?.high?.url ?: snip.thumbnails?.medium?.url ?: "",
                        publishedAt = snip.publishedAt?.take(10) ?: "",
                        description = cleanDesc
                    )
                }.sortedByDescending { scoreYouTubeMusic(it, trimmed) }

                val cachedPage = CachedYouTubePage(items = items, nextPageToken = response.nextPageToken)
                searchCache.put(cacheKey, cachedPage, SEARCH_FRESH_TTL_MS, SEARCH_STALE_TTL_MS)
                cachedPage
            }
            Result.success(page.items to page.nextPageToken)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            if (stale != null) {
                Result.success(stale.items to stale.nextPageToken)
            } else {
                Result.failure(t)
            }
        }
    }

    override suspend fun getPersonalizedRecommendations(
        seedQueries: List<String>,
        excludeVideoIds: Set<String>
    ): Result<List<OnlineVideoItem>> {
        val coordinator = protectionManager.coordinator
        val cooldownMs = coordinator.getCooldownRemainingMs(ApiProvider.YOUTUBE_MUSIC)
        if (cooldownMs > 0L) {
            return Result.failure(
                ApiProtectionException(
                    provider = ApiProvider.YOUTUBE_MUSIC,
                    code = ApiProtectionErrorCode.CIRCUIT_OPEN,
                    message = ApiProtectionUtils.formatFriendlyCooldownMessage(
                        ApiProvider.YOUTUBE_MUSIC,
                        cooldownMs
                    ),
                    retryAfterMs = cooldownMs,
                    fromCooldown = true
                )
            )
        }

        val seedKey = seedQueries.take(2).joinToString("|") { ApiProtectionUtils.normalizeSearchKey(it) }
        return try {
            val recs = coordinator.runSingleFlight(ApiProvider.YOUTUBE_MUSIC, "yt-recs:$seedKey") {
                val collected = mutableListOf<OnlineVideoItem>()
                for (seed in seedQueries.take(2)) {
                    if (coordinator.getCooldownRemainingMs(ApiProvider.YOUTUBE_MUSIC) > 0L) {
                        break
                    }
                    val batch = searchYouTubeMusic(seed, null).getOrThrow().first
                    collected.addAll(batch)
                }
                val unique = collected.distinctBy { it.videoId }
                val fresh = unique.filter { it.videoId !in excludeVideoIds }
                (if (fresh.size >= 6) fresh else fresh + unique.filter { it.videoId in excludeVideoIds })
                    .take(6)
            }
            Result.success(recs)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private fun cleanEntities(text: String): String = text
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")

    private fun scoreYouTubeMusic(item: OnlineVideoItem, query: String): Int {
        val q = query.lowercase()
        val t = item.title.lowercase()
        val d = item.description.lowercase()
        val c = item.channelTitle.lowercase()
        var score = 0
        if (d.contains("provided to youtube by")) score += 130
        if (d.contains("auto-generated by youtube")) score += 110
        if (t.contains("official audio") || t.contains("audio")) score += 75
        if (c.contains("official") || c.contains("vevo")) score += 45
        if (t.contains("official music video") || t.contains("official video")) score += 25
        listOf("karaoke", "flashmob", "flash mob", "reaction", "tutorial", "lesson").forEach { noise ->
            if ((t.contains(noise) || d.contains(noise)) && !q.contains(noise)) score -= 90
        }
        return score
    }

    companion object {
        private const val SEARCH_FRESH_TTL_MS = 20 * 60_000L
        private const val SEARCH_STALE_TTL_MS = 24 * 60 * 60_000L
        private const val DETAIL_FRESH_TTL_MS = 6 * 60 * 60_000L
        private const val DETAIL_STALE_TTL_MS = 48 * 60 * 60_000L
    }
}

@Singleton
class SettingsRepositoryImpl @Inject constructor(
    private val dataStore: SettingsDataStore
) : SettingsRepository {
    override fun observeSettings(): Flow<AppSettings> = dataStore.settingsFlow
    override suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        dataStore.update(transform)
    }
}

@Singleton
class LyricsRepositoryImpl @Inject constructor(
    private val lyricsApi: LyricsApiService,
    private val protectionManager: ApiProtectionManager
) : LyricsRepository {

    private val memoryCache = ConcurrentHashMap<String, SongLyrics>()
    private val persistentCache = protectionManager.createCache<SongLyrics>(
        storageKey = "resic_lyrics_cache_v2",
        valueType = SongLyrics::class.java,
        maxEntries = 80
    )

    override suspend fun getLyricsForSong(song: Song, forceRefresh: Boolean): SongLyrics {
        val cleaned = LrcParser.cleanTrackMetadata(song.title, song.artist)
        val normArtist = ApiProtectionUtils.normalizeSearchKey(cleaned.artist.ifBlank { song.artist })
        val normTitle = ApiProtectionUtils.normalizeSearchKey(cleaned.title.ifBlank { song.title })
        val cacheKey = "${song.contentUri}|$normArtist|$normTitle"

        if (!forceRefresh) {
            memoryCache[cacheKey]?.let { return it }
            persistentCache.getFresh(cacheKey)?.let { fresh ->
                memoryCache[cacheKey] = fresh
                return fresh
            }
        }

        val durationSec = (song.durationMs / 1000L).toInt().takeIf { it > 0 }
        val fallback = SongLyrics(
            trackName = cleaned.title.ifBlank { song.title },
            artistName = cleaned.artist.ifBlank { song.artist },
            hasLyrics = false
        )

        val coordinator = protectionManager.coordinator
        if (coordinator.getCooldownRemainingMs(ApiProvider.LRCLIB) > 0L) {
            return persistentCache.getStale(cacheKey) ?: fallback
        }

        return coordinator.runSingleFlight(ApiProvider.LRCLIB, "lyrics:$cacheKey") {
            var transientOrRateLimit = false

            try {
                if (cleaned.artist.isNotBlank() && cleaned.title.isNotBlank()) {
                    val direct = coordinator.execute(
                        provider = ApiProvider.LRCLIB,
                        flightKey = "lrclib-get:$normArtist|$normTitle|${durationSec ?: 0}",
                        allow404AsNull = true
                    ) {
                        val resp = lyricsApi.getLyrics(
                            trackName = cleaned.title,
                            artistName = cleaned.artist,
                            durationSec = durationSec
                        )
                        HttpCallResult(
                            statusCode = resp.code(),
                            body = if (resp.isSuccessful) resp.body() else null,
                            retryAfterHeader = resp.headers()["Retry-After"],
                            errorMessage = if (!resp.isSuccessful) "HTTP ${resp.code()}" else null
                        )
                    }

                    if (direct != null && (!direct.syncedLyrics.isNullOrBlank() || !direct.plainLyrics.isNullOrBlank() || direct.instrumental == true)) {
                        val parsed = direct.toDomain(cleaned.title, cleaned.artist)
                        memoryCache[cacheKey] = parsed
                        persistentCache.put(cacheKey, parsed, LYRICS_FOUND_TTL_MS, LYRICS_FOUND_TTL_MS * 3L)
                        return@runSingleFlight parsed
                    }
                }

                val query = cleaned.fallbackQuery.ifBlank { song.title }
                if (query.isNotBlank() && coordinator.getCooldownRemainingMs(ApiProvider.LRCLIB) == 0L) {
                    val candidates = coordinator.execute(
                        provider = ApiProvider.LRCLIB,
                        flightKey = "lrclib-search:${ApiProtectionUtils.normalizeSearchKey(query)}",
                        allow404AsNull = true
                    ) {
                        val resp = lyricsApi.searchLyrics(query)
                        HttpCallResult(
                            statusCode = resp.code(),
                            body = if (resp.isSuccessful) resp.body() else null,
                            retryAfterHeader = resp.headers()["Retry-After"],
                            errorMessage = if (!resp.isSuccessful) "HTTP ${resp.code()}" else null
                        )
                    }.orEmpty()

                    val best = candidates
                        .filter { !it.syncedLyrics.isNullOrBlank() || !it.plainLyrics.isNullOrBlank() || it.instrumental == true }
                        .maxByOrNull { scoreCandidate(it, cleaned.title, cleaned.artist, durationSec ?: 0) }
                    if (best != null) {
                        val parsed = best.toDomain(cleaned.title, cleaned.artist)
                        memoryCache[cacheKey] = parsed
                        persistentCache.put(cacheKey, parsed, LYRICS_FOUND_TTL_MS, LYRICS_FOUND_TTL_MS * 3L)
                        return@runSingleFlight parsed
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                transientOrRateLimit = true
            }

            if (transientOrRateLimit || coordinator.getCooldownRemainingMs(ApiProvider.LRCLIB) > 0L) {
                return@runSingleFlight persistentCache.getStale(cacheKey) ?: fallback
            }

            memoryCache[cacheKey] = fallback
            persistentCache.put(cacheKey, fallback, LYRICS_NOT_FOUND_TTL_MS, LYRICS_NOT_FOUND_TTL_MS)
            fallback
        }
    }

    private fun LrcLibRecordDto.toDomain(fallbackTitle: String, fallbackArtist: String): SongLyrics {
        val synced = LrcParser.parse(syncedLyrics)
        val plain = plainLyrics?.trim()?.takeIf { it.isNotEmpty() }
        val inst = instrumental == true
        return SongLyrics(
            trackName = trackName?.takeIf { it.isNotBlank() } ?: fallbackTitle,
            artistName = artistName?.takeIf { it.isNotBlank() } ?: fallbackArtist,
            syncedLines = synced,
            plainLyrics = plain,
            instrumental = inst,
            hasLyrics = synced.isNotEmpty() || plain != null || inst
        )
    }

    private fun scoreCandidate(
        candidate: LrcLibRecordDto,
        targetTitle: String,
        targetArtist: String,
        targetDurationSec: Int
    ): Int {
        var score = 0
        if (!candidate.syncedLyrics.isNullOrBlank()) score += 50
        else if (!candidate.plainLyrics.isNullOrBlank()) score += 20

        val candTitle = candidate.trackName.orEmpty().lowercase()
        val candArtist = candidate.artistName.orEmpty().lowercase()
        val titleLower = targetTitle.lowercase()
        val artistLower = targetArtist.lowercase()

        if (candTitle == titleLower) score += 40
        else if (candTitle.contains(titleLower) || titleLower.contains(candTitle)) score += 20

        if (artistLower.isNotBlank() && (candArtist == artistLower || candArtist.contains(artistLower) || artistLower.contains(candArtist))) {
            score += 30
        }

        val candDuration = candidate.duration?.toInt()
        if (targetDurationSec > 0 && candDuration != null) {
            val diff = abs(candDuration - targetDurationSec)
            when {
                diff <= 4 -> score += 25
                diff <= 12 -> score += 10
                diff > 45 -> score -= 20
            }
        }
        return score
    }

    companion object {
        private const val LYRICS_FOUND_TTL_MS = 24 * 60 * 60_000L
        private const val LYRICS_NOT_FOUND_TTL_MS = 15 * 60_000L
    }
}
