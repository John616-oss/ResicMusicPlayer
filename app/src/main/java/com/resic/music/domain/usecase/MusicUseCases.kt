package com.resic.music.domain.usecase

import com.resic.music.domain.model.OnlineTrackItem
import com.resic.music.domain.model.OnlineVideoItem
import com.resic.music.domain.model.SearchProviderFilter
import com.resic.music.domain.model.Song
import com.resic.music.domain.model.SortOrder
import com.resic.music.domain.model.UnifiedSearchResult
import com.resic.music.domain.repository.DiscoveryRepository
import com.resic.music.domain.repository.MusicRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class GetSortedLocalSongsUseCase @Inject constructor(
    private val repository: MusicRepository
) {
    operator fun invoke(
        sortOrder: SortOrder,
        query: String,
        excludedFolders: Set<String>
    ): Flow<List<Song>> {
        val q = query.trim().lowercase()
        return repository.observeLocalSongs(sortOrder).map { list ->
            list.filter { song ->
                val notExcluded = excludedFolders.none { ex ->
                    song.folderPath.contains(ex, ignoreCase = true)
                }
                val matchesQuery = q.isEmpty() ||
                    song.title.lowercase().contains(q) ||
                    song.artist.lowercase().contains(q) ||
                    song.album.lowercase().contains(q)
                notExcluded && matchesQuery
            }
        }
    }
}

class SearchOnlineMusicUseCase @Inject constructor(
    private val discoveryRepository: DiscoveryRepository,
    private val musicRepository: MusicRepository
) {
    suspend fun searchUnified(
        query: String,
        providerFilter: SearchProviderFilter = SearchProviderFilter.ALL,
        playlistsOnly: Boolean = false,
        recordHistory: Boolean = true
    ): Result<UnifiedSearchResult> {
        val trimmed = query.trim()
        if (recordHistory && trimmed.isNotBlank()) {
            musicRepository.recordSearchQuery(trimmed)
        }
        return discoveryRepository.searchUnifiedMusic(
            query = trimmed,
            providerFilter = providerFilter,
            playlistsOnly = playlistsOnly
        )
    }

    suspend fun fetchPlaylistTracks(playlist: OnlineTrackItem): Result<List<OnlineTrackItem>> =
        discoveryRepository.getOnlinePlaylistTracks(playlist)

    suspend operator fun invoke(
        query: String,
        pageToken: String? = null
    ): Result<Pair<List<OnlineVideoItem>, String?>> {
        if (query.isNotBlank()) {
            musicRepository.recordSearchQuery(query.trim())
        }
        return discoveryRepository.searchYouTubeMusic(query.trim(), pageToken)
    }

    suspend fun withoutRecording(
        query: String,
        pageToken: String? = null
    ): Result<Pair<List<OnlineVideoItem>, String?>> =
        discoveryRepository.searchYouTubeMusic(query.trim(), pageToken)
}
