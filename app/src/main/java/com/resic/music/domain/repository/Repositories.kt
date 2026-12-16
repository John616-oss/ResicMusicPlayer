package com.resic.music.domain.repository

import com.resic.music.domain.model.AppSettings
import com.resic.music.domain.model.ListeningStats
import com.resic.music.domain.model.OnlineTrackItem
import com.resic.music.domain.model.OnlineVideoItem
import com.resic.music.domain.model.Playlist
import com.resic.music.domain.model.SearchProviderFilter
import com.resic.music.domain.model.Song
import com.resic.music.domain.model.SongLyrics
import com.resic.music.domain.model.SortOrder
import com.resic.music.domain.model.UnifiedSearchResult
import kotlinx.coroutines.flow.Flow

interface MusicRepository {
    fun observeLocalSongs(sortOrder: SortOrder = SortOrder.TITLE): Flow<List<Song>>
    suspend fun scanDeviceMusic(): Result<Int>
    fun observeFavorites(): Flow<List<Song>>
    fun observeFavoriteIds(): Flow<Set<Long>>
    suspend fun toggleFavorite(songId: Long)
    fun observePlaylists(): Flow<List<Playlist>>
    fun observePlaylistSongs(playlistId: Long): Flow<List<Song>>
    suspend fun createPlaylist(name: String, description: String): Long
    suspend fun addSongToPlaylist(playlistId: Long, songId: Long)
    suspend fun removeSongFromPlaylist(playlistId: Long, songId: Long)
    suspend fun deletePlaylist(playlistId: Long)
    fun observeRecentlyPlayed(): Flow<List<Song>>
    fun observeListeningStats(): Flow<ListeningStats>
    suspend fun recordPlayback(songId: Long, durationListenedMs: Long)
    suspend fun recordYouTubePlayback(video: OnlineVideoItem)
    suspend fun recordOnlineTrackPlayback(track: OnlineTrackItem)
    fun observeSearchHistory(): Flow<List<String>>
    suspend fun recordSearchQuery(query: String)
    suspend fun clearSearchHistory()
}

interface DiscoveryRepository {
    suspend fun searchUnifiedMusic(
        query: String,
        providerFilter: SearchProviderFilter = SearchProviderFilter.ALL,
        playlistsOnly: Boolean = false
    ): Result<UnifiedSearchResult>

    suspend fun resolveFreshStreamUrl(
        contentUri: String,
        forceRefresh: Boolean = false
    ): Result<String>

    suspend fun getOnlinePlaylistTracks(playlist: OnlineTrackItem): Result<List<OnlineTrackItem>>

    suspend fun getUnifiedHomeRecommendations(
        seedQueries: List<String>,
        excludeCanonicalUris: Set<String>
    ): Result<List<OnlineTrackItem>>

    suspend fun searchYouTubeMusic(query: String, pageToken: String? = null): Result<Pair<List<OnlineVideoItem>, String?>>
    suspend fun getPersonalizedRecommendations(
        seedQueries: List<String>,
        excludeVideoIds: Set<String>
    ): Result<List<OnlineVideoItem>>
}

interface LyricsRepository {
    suspend fun getLyricsForSong(song: Song, forceRefresh: Boolean = false): SongLyrics
}

interface SettingsRepository {
    fun observeSettings(): Flow<AppSettings>
    suspend fun updateSettings(transform: (AppSettings) -> AppSettings)
}
