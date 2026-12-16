package com.resic.music.presentation.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.resic.music.data.remote.ApiProtectionManager
import com.resic.music.data.remote.ApiProtectionUtils
import com.resic.music.data.remote.ApiProvider
import com.resic.music.domain.model.OnlineMusicProvider
import com.resic.music.domain.model.OnlineTrackItem
import com.resic.music.domain.model.OnlineVideoItem
import com.resic.music.domain.model.PlaybackAccessTier
import com.resic.music.domain.model.Playlist
import com.resic.music.domain.model.SearchProviderFilter
import com.resic.music.domain.model.Song
import com.resic.music.domain.repository.MusicRepository
import com.resic.music.domain.usecase.SearchOnlineMusicUseCase
import com.resic.music.presentation.components.ArtworkImage
import com.resic.music.presentation.components.ReSicGlassPillButton
import com.resic.music.presentation.components.ReSicPlaylistDetailDialog
import com.resic.music.presentation.components.ReSicSearchInput
import com.resic.music.presentation.components.ReSicSegmentedChip
import com.resic.music.presentation.theme.MonoTextStyle
import com.resic.music.presentation.theme.ReSicThemeTokens
import com.resic.music.presentation.theme.adaptiveGlassCard
import com.resic.music.service.PlaybackController
import com.resic.music.utils.TimeFormatter
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class SearchFilterOption(val label: String) {
    ALL("All"),
    SONGS("Songs"),
    ARTISTS("Artists"),
    ALBUMS("Albums"),
    PLAYLISTS("Playlists"),
    VIDEOS("Music Videos")
}

private val TRENDING_SEARCHES = listOf(
    "Top Global Hits",
    "Lo-Fi Beats",
    "Acoustic Session",
    "Chill Electronic",
    "Classic Rock",
    "Late Night Pop"
)

data class SearchUiState(
    val query: String = "",
    val filter: SearchFilterOption = SearchFilterOption.ALL,
    val providerFilter: SearchProviderFilter = SearchProviderFilter.ALL,
    val localResults: List<Song> = emptyList(),
    val localArtists: List<Pair<String, List<Song>>> = emptyList(),
    val localAlbums: List<Pair<String, List<Song>>> = emptyList(),
    val matchingPlaylists: List<Playlist> = emptyList(),
    val searchHistory: List<String> = emptyList(),
    val unifiedTracks: List<OnlineTrackItem> = emptyList(),
    val unifiedPlaylists: List<OnlineTrackItem> = emptyList(),
    val expandedPlaylistId: String? = null,
    val expandedPlaylistTracks: List<OnlineTrackItem> = emptyList(),
    val loadingPlaylistId: String? = null,
    val youtubeResults: List<OnlineVideoItem> = emptyList(),
    val nextPageToken: String? = null,
    val isLoadingMore: Boolean = false,
    val activeSongUri: String? = null,
    val isLoading: Boolean = false,
    val fallbackNotice: String? = null,
    val error: String? = null
)

private data class OnlineSearchState(
    val unifiedTracks: List<OnlineTrackItem> = emptyList(),
    val unifiedPlaylists: List<OnlineTrackItem> = emptyList(),
    val youtubeItems: List<OnlineVideoItem> = emptyList(),
    val nextPageToken: String? = null,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val fallbackNotice: String? = null,
    val error: String? = null
)

private data class PlaylistPreviewState(
    val expandedId: String? = null,
    val tracks: List<OnlineTrackItem> = emptyList(),
    val loadingId: String? = null
)

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val musicRepository: MusicRepository,
    private val searchOnlineMusic: SearchOnlineMusicUseCase,
    private val protectionManager: ApiProtectionManager,
    private val playbackController: PlaybackController
) : ViewModel() {

    private val queryFlow = MutableStateFlow("")
    private val filterFlow = MutableStateFlow(SearchFilterOption.ALL)
    private val providerFilterFlow = MutableStateFlow(SearchProviderFilter.ALL)
    private val onlineFlow = MutableStateFlow(OnlineSearchState())
    private val playlistPreviewFlow = MutableStateFlow(PlaylistPreviewState())

    private var debounceJob: Job? = null
    private var activeSearchJob: Job? = null
    private var lastCompletedSearchKey: String? = null
    private var lastSearchQuery: String = ""
    private val loadedPageTokens = mutableSetOf<String>()

    private val localInputs = combine(
        queryFlow,
        filterFlow,
        providerFilterFlow,
        musicRepository.observeLocalSongs()
    ) { q, filter, providerFilter, allSongs ->
        FilterInputs(q, filter, providerFilter, allSongs)
    }

    private val libraryInputs = combine(
        musicRepository.observePlaylists(),
        musicRepository.observeSearchHistory(),
        onlineFlow,
        playlistPreviewFlow,
        playbackController.state.map { it.currentSong?.contentUri }
    ) { playlists, history, online, plPreview, activeUri ->
        LibraryInputs(playlists, history, online, plPreview, activeUri)
    }

    private data class FilterInputs(
        val query: String,
        val filter: SearchFilterOption,
        val providerFilter: SearchProviderFilter,
        val allSongs: List<Song>
    )

    private data class LibraryInputs(
        val playlists: List<Playlist>,
        val history: List<String>,
        val online: OnlineSearchState,
        val playlistPreview: PlaylistPreviewState,
        val activeUri: String?
    )

    val uiState: StateFlow<SearchUiState> = combine(
        localInputs,
        libraryInputs
    ) { inputs, lib ->
        val q = inputs.query
        val filter = inputs.filter
        val allSongs = inputs.allSongs
        val trimmed = q.trim()
        val matchedSongs = if (trimmed.isEmpty()) {
            allSongs.take(6)
        } else {
            allSongs.filter {
                it.title.contains(trimmed, ignoreCase = true) ||
                    it.artist.contains(trimmed, ignoreCase = true) ||
                    it.album.contains(trimmed, ignoreCase = true) ||
                    it.genre.contains(trimmed, ignoreCase = true)
            }
        }
        val matchedArtists = allSongs
            .filter { trimmed.isEmpty() || it.artist.contains(trimmed, ignoreCase = true) }
            .groupBy { it.artist }
            .entries.map { it.key to it.value }
        val matchedAlbums = allSongs
            .filter {
                trimmed.isEmpty() ||
                    it.album.contains(trimmed, ignoreCase = true) ||
                    it.artist.contains(trimmed, ignoreCase = true)
            }
            .groupBy { it.album }
            .entries.map { it.key to it.value }
        val matchedPlaylists = if (trimmed.isEmpty()) {
            lib.playlists
        } else {
            lib.playlists.filter {
                it.name.contains(trimmed, ignoreCase = true) ||
                    it.description.contains(trimmed, ignoreCase = true)
            }
        }

        SearchUiState(
            query = q,
            filter = filter,
            providerFilter = inputs.providerFilter,
            localResults = matchedSongs,
            localArtists = matchedArtists,
            localAlbums = matchedAlbums,
            matchingPlaylists = matchedPlaylists,
            searchHistory = lib.history,
            unifiedTracks = lib.online.unifiedTracks,
            unifiedPlaylists = lib.online.unifiedPlaylists,
            expandedPlaylistId = lib.playlistPreview.expandedId,
            expandedPlaylistTracks = lib.playlistPreview.tracks,
            loadingPlaylistId = lib.playlistPreview.loadingId,
            youtubeResults = lib.online.youtubeItems,
            nextPageToken = lib.online.nextPageToken,
            isLoadingMore = lib.online.isLoadingMore,
            activeSongUri = lib.activeUri,
            isLoading = lib.online.isLoading,
            fallbackNotice = lib.online.fallbackNotice,
            error = lib.online.error
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SearchUiState())

    fun updateQuery(q: String) {
        queryFlow.value = q
        debounceJob?.cancel()
        if (q.isBlank()) {
            activeSearchJob?.cancel()
            lastCompletedSearchKey = null
            loadedPageTokens.clear()
            onlineFlow.value = OnlineSearchState()
            playlistPreviewFlow.value = PlaylistPreviewState()
            return
        }

        val trimmed = q.trim()
        if (trimmed.length >= 3) {
            val searchKey = buildSearchKey(trimmed, filterFlow.value, providerFilterFlow.value)
            if (searchKey == lastCompletedSearchKey &&
                (onlineFlow.value.unifiedTracks.isNotEmpty() || onlineFlow.value.youtubeItems.isNotEmpty())
            ) {
                return
            }
            debounceJob = viewModelScope.launch {
                delay(900L)
                executeOnlineSearchInternal(trimmed, recordHistory = false)
            }
        }
    }

    fun setFilter(filter: SearchFilterOption) {
        val prev = filterFlow.value
        filterFlow.value = filter
        val trimmed = queryFlow.value.trim()
        if (trimmed.isNotEmpty() && prev != filter && (filter == SearchFilterOption.VIDEOS || filter == SearchFilterOption.PLAYLISTS || prev == SearchFilterOption.VIDEOS || prev == SearchFilterOption.PLAYLISTS)) {
            debounceJob?.cancel()
            executeOnlineSearchInternal(trimmed, recordHistory = false)
        }
    }

    fun setProviderFilter(providerFilter: SearchProviderFilter) {
        if (providerFilterFlow.value == providerFilter) return
        providerFilterFlow.value = providerFilter
        val trimmed = queryFlow.value.trim()
        if (trimmed.isNotEmpty()) {
            debounceJob?.cancel()
            executeOnlineSearchInternal(trimmed, recordHistory = false)
        }
    }

    fun executeOnlineSearch(overrideQuery: String? = null) {
        val q = (overrideQuery ?: queryFlow.value).trim()
        if (overrideQuery != null) {
            queryFlow.value = q
        }
        if (q.isEmpty()) return
        debounceJob?.cancel()
        executeOnlineSearchInternal(q, recordHistory = true)
    }

    private fun buildSearchKey(
        q: String,
        filter: SearchFilterOption,
        provider: SearchProviderFilter
    ): String {
        val norm = ApiProtectionUtils.normalizeSearchKey(q)
        val mode = when (filter) {
            SearchFilterOption.VIDEOS -> "videos"
            SearchFilterOption.PLAYLISTS -> "playlists"
            else -> "tracks"
        }
        return "$norm|$mode|${provider.name}"
    }

    private fun executeOnlineSearchInternal(q: String, recordHistory: Boolean) {
        val activeFilter = filterFlow.value
        val activeProvider = providerFilterFlow.value
        val searchKey = buildSearchKey(q, activeFilter, activeProvider)

        activeSearchJob?.cancel()
        loadedPageTokens.clear()
        lastSearchQuery = q
        playlistPreviewFlow.value = PlaylistPreviewState()

        if (activeFilter == SearchFilterOption.VIDEOS) {
            val cooldownMs = protectionManager.coordinator.getCooldownRemainingMs(ApiProvider.YOUTUBE_MUSIC)
            if (cooldownMs > 0L) {
                onlineFlow.value = onlineFlow.value.copy(
                    isLoading = false,
                    error = ApiProtectionUtils.formatFriendlyCooldownMessage(ApiProvider.YOUTUBE_MUSIC, cooldownMs)
                )
                return
            }
            activeSearchJob = viewModelScope.launch {
                onlineFlow.value = onlineFlow.value.copy(isLoading = true, isLoadingMore = false, error = null, fallbackNotice = null)
                try {
                    val result = if (recordHistory) searchOnlineMusic(q) else searchOnlineMusic.withoutRecording(q)
                    result.fold(
                        onSuccess = { (items, nextToken) ->
                            lastCompletedSearchKey = searchKey
                            onlineFlow.value = OnlineSearchState(
                                youtubeItems = items,
                                nextPageToken = nextToken,
                                isLoading = false
                            )
                        },
                        onFailure = { err ->
                            onlineFlow.value = onlineFlow.value.copy(
                                isLoading = false,
                                nextPageToken = null,
                                error = err.message
                            )
                        }
                    )
                } catch (ce: CancellationException) {
                    throw ce
                }
            }
            return
        }

        val playlistsOnly = activeFilter == SearchFilterOption.PLAYLISTS
        activeSearchJob = viewModelScope.launch {
            onlineFlow.value = onlineFlow.value.copy(isLoading = true, isLoadingMore = false, error = null, fallbackNotice = null)
            try {
                val res = searchOnlineMusic.searchUnified(
                    query = q,
                    providerFilter = activeProvider,
                    playlistsOnly = playlistsOnly,
                    recordHistory = recordHistory
                )
                res.fold(
                    onSuccess = { unified ->
                        lastCompletedSearchKey = searchKey
                        onlineFlow.value = OnlineSearchState(
                            unifiedTracks = unified.tracks,
                            unifiedPlaylists = unified.playlists,
                            isLoading = false,
                            fallbackNotice = unified.fallbackNotice,
                            error = null
                        )
                    },
                    onFailure = { err ->
                        onlineFlow.value = onlineFlow.value.copy(
                            isLoading = false,
                            error = err.message ?: "Online search paused cleanly. You can retry shortly."
                        )
                    }
                )
            } catch (ce: CancellationException) {
                throw ce
            }
        }
    }

    fun toggleOnlinePlaylistPreview(playlist: OnlineTrackItem) {
        val currentExpanded = playlistPreviewFlow.value.expandedId
        if (currentExpanded == playlist.id) {
            playlistPreviewFlow.value = PlaylistPreviewState()
            return
        }
        playlistPreviewFlow.value = PlaylistPreviewState(
            expandedId = playlist.id,
            tracks = emptyList(),
            loadingId = playlist.id
        )
        viewModelScope.launch {
            val res = searchOnlineMusic.fetchPlaylistTracks(playlist)
            res.fold(
                onSuccess = { tracks ->
                    if (playlistPreviewFlow.value.expandedId == playlist.id) {
                        playlistPreviewFlow.value = PlaylistPreviewState(
                            expandedId = playlist.id,
                            tracks = tracks,
                            loadingId = null
                        )
                    }
                },
                onFailure = { err ->
                    playlistPreviewFlow.value = PlaylistPreviewState()
                    onlineFlow.value = onlineFlow.value.copy(
                        error = err.message ?: "Unable to load playlist tracks right now."
                    )
                }
            )
        }
    }

    fun loadMoreYouTubeResults() {
        val cur = onlineFlow.value
        val token = cur.nextPageToken ?: return
        if (cur.isLoading || cur.isLoadingMore || lastSearchQuery.isBlank()) return
        val tokenKey = "${ApiProtectionUtils.normalizeSearchKey(lastSearchQuery)}|$token"
        if (!loadedPageTokens.add(tokenKey)) return

        val cooldownMs = protectionManager.coordinator.getCooldownRemainingMs(ApiProvider.YOUTUBE_MUSIC)
        if (cooldownMs > 0L) {
            loadedPageTokens.remove(tokenKey)
            onlineFlow.value = cur.copy(
                error = ApiProtectionUtils.formatFriendlyCooldownMessage(ApiProvider.YOUTUBE_MUSIC, cooldownMs)
            )
            return
        }

        viewModelScope.launch {
            onlineFlow.value = onlineFlow.value.copy(isLoadingMore = true, error = null)
            val result = searchOnlineMusic.withoutRecording(lastSearchQuery, token)
            result.fold(
                onSuccess = { (moreItems, nextToken) ->
                    val existingIds = onlineFlow.value.youtubeItems.mapTo(HashSet()) { it.videoId }
                    val merged = onlineFlow.value.youtubeItems + moreItems.filter { existingIds.add(it.videoId) }
                    onlineFlow.value = onlineFlow.value.copy(
                        youtubeItems = merged,
                        nextPageToken = nextToken,
                        isLoadingMore = false
                    )
                },
                onFailure = { err ->
                    loadedPageTokens.remove(tokenKey)
                    onlineFlow.value = onlineFlow.value.copy(
                        isLoadingMore = false,
                        error = err.message
                    )
                }
            )
        }
    }

    fun clearSearchHistory() {
        viewModelScope.launch { musicRepository.clearSearchHistory() }
    }

    fun observePlaylistSongs(playlistId: Long): Flow<List<Song>> =
        musicRepository.observePlaylistSongs(playlistId)

    fun removeSongFromPlaylist(playlistId: Long, songId: Long) {
        viewModelScope.launch { musicRepository.removeSongFromPlaylist(playlistId, songId) }
    }

    fun playLocalSong(song: Song, list: List<Song>) {
        val rawIdx = list.indexOfFirst { it.id == song.id }
        val targetQueue = if (rawIdx >= 0) list else listOf(song) + list
        val idx = if (rawIdx >= 0) rawIdx else 0
        playbackController.playQueue(targetQueue, idx)
        viewModelScope.launch {
            musicRepository.recordPlayback(song.id, song.durationMs)
        }
    }

    fun playOnlineTrack(tracks: List<OnlineTrackItem>, index: Int) {
        val clicked = tracks.getOrNull(index) ?: return
        if (clicked.playbackTier == PlaybackAccessTier.UNAVAILABLE) {
            onlineFlow.value = onlineFlow.value.copy(
                error = "\"${clicked.title}\" is gated or restricted on ${clicked.providerLabel}."
            )
            return
        }
        val playable = tracks.filter { !it.isPlaylist && it.playbackTier != PlaybackAccessTier.UNAVAILABLE }
        val targetIndex = playable.indexOfFirst { it.id == clicked.id }.coerceAtLeast(0)
        val songQueue = playable.map { it.toSong() }
        if (songQueue.isEmpty()) return
        playbackController.playQueue(songQueue, targetIndex)
        viewModelScope.launch {
            musicRepository.recordOnlineTrackPlayback(clicked)
        }
    }

    fun playYouTubeTrack(videos: List<OnlineVideoItem>, index: Int) {
        if (videos.isEmpty()) return
        val safeIdx = index.coerceIn(0, videos.lastIndex)
        val songQueue = videos.map { it.toSong() }
        playbackController.playQueue(songQueue, safeIdx)
        viewModelScope.launch {
            musicRepository.recordYouTubePlayback(videos[safeIdx])
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    bottomClearance: Dp = 156.dp,
    viewModel: SearchViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val accent = ReSicThemeTokens.accent
    var inspectedPlaylist by remember { mutableStateOf<Playlist?>(null) }

    val showOnlineAudioTracks = state.filter == SearchFilterOption.ALL ||
        state.filter == SearchFilterOption.SONGS ||
        state.filter == SearchFilterOption.ARTISTS ||
        state.filter == SearchFilterOption.ALBUMS
    val showOnlinePlaylists = state.filter == SearchFilterOption.PLAYLISTS
    val showYouTubeVideos = state.filter == SearchFilterOption.VIDEOS

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = bottomClearance),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Search & Stream Music",
                    style = MaterialTheme.typography.headlineLarge,
                    color = Color.White
                )
                Text(
                    text = "Unified Audius & Jamendo music streaming plus local library & music videos",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFA1A1AA)
                )
            }
        }

        item {
            ReSicSearchInput(
                value = state.query,
                onValueChange = viewModel::updateQuery,
                placeholder = "Search Audius, Jamendo, or local tracks...",
                onSearchAction = { viewModel.executeOnlineSearch() },
                trailingActionText = "Search",
                onTrailingActionClick = { viewModel.executeOnlineSearch() }
            )
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(SearchFilterOption.entries) { option ->
                        ReSicSegmentedChip(
                            label = option.label,
                            selected = state.filter == option,
                            onClick = { viewModel.setFilter(option) }
                        )
                    }
                }
                if (state.filter != SearchFilterOption.VIDEOS) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(SearchProviderFilter.entries) { pf ->
                            ReSicSegmentedChip(
                                label = pf.label,
                                selected = state.providerFilter == pf,
                                onClick = { viewModel.setProviderFilter(pf) }
                            )
                        }
                    }
                }
            }
        }

        if (state.query.isBlank()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Recent Searches",
                                style = MaterialTheme.typography.titleSmall,
                                color = Color(0xFFE4E4E7)
                            )
                            if (state.searchHistory.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { viewModel.clearSearchHistory() }
                                        .padding(horizontal = 6.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Delete,
                                        contentDescription = "Clear search history",
                                        tint = Color(0xFFA1A1AA),
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "Clear",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFFA1A1AA)
                                    )
                                }
                            }
                        }
                        if (state.searchHistory.isEmpty()) {
                            Text(
                                text = "Your recent searches will appear here.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF71717A)
                            )
                        } else {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                state.searchHistory.forEach { term ->
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(Color.White.copy(alpha = 0.06f))
                                            .clickable { viewModel.executeOnlineSearch(term) }
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.Schedule,
                                            contentDescription = null,
                                            tint = Color(0xFFA1A1AA),
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = term,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color(0xFFE4E4E7)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Trending Searches",
                            style = MaterialTheme.typography.titleSmall,
                            color = Color(0xFFE4E4E7)
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TRENDING_SEARCHES.forEach { term ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color.White.copy(alpha = 0.06f))
                                        .clickable { viewModel.executeOnlineSearch(term) }
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = term,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color(0xFFE4E4E7)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        state.fallbackNotice?.let { notice ->
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0x1AEAB308))
                        .border(1.dp, Color(0x33FACC15), RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = notice,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFFEF08A),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        state.error?.let { err ->
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .adaptiveGlassCard(shape = RoundedCornerShape(16.dp))
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFE4E4E7),
                        modifier = Modifier.weight(1f)
                    )
                    if (state.query.isNotBlank()) {
                        Spacer(Modifier.width(10.dp))
                        ReSicGlassPillButton(
                            text = "Retry",
                            icon = Icons.Rounded.Refresh,
                            onClick = { viewModel.executeOnlineSearch() },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        if (showOnlineAudioTracks && state.query.isNotBlank()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(accent.softBg)
                            .border(1.dp, accent.softBorder, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = accent.highlight,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Online Audio Catalog",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White
                        )
                        Text(
                            text = "Audius primary streaming with automatic Jamendo fallback",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFA1A1AA)
                        )
                    }
                }
            }

            if (state.isLoading) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = accent.highlight
                        )
                        Text(
                            text = "Searching ${state.providerFilter.label}...",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFA1A1AA)
                        )
                    }
                }
            }

            itemsIndexed(state.unifiedTracks, key = { _, it -> it.id }) { index, track ->
                val isCurrent = state.activeSongUri == track.canonicalUri
                val isUnavailable = track.playbackTier == PlaybackAccessTier.UNAVAILABLE
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(if (isUnavailable) 0.52f else 1f)
                        .adaptiveGlassCard(shape = RoundedCornerShape(16.dp))
                        .clickable { viewModel.playOnlineTrack(state.unifiedTracks, index) }
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ArtworkImage(
                        artworkUri = track.artworkUrl,
                        contentDescription = track.title,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .size(54.dp)
                            .border(
                                1.dp,
                                if (isCurrent) accent.softBorder else Color.White.copy(alpha = 0.10f),
                                RoundedCornerShape(12.dp)
                            )
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = if (isCurrent) accent.highlight else Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${track.artist} · ${track.providerLabel} · ${track.playbackTier.label}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFA1A1AA),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = TimeFormatter.formatMs(track.durationMs),
                                style = MonoTextStyle.copy(fontSize = 11.sp),
                                color = Color(0xFF71717A)
                            )
                            track.licenseName?.takeIf { it.isNotBlank() }?.let { lic ->
                                Text(
                                    text = "· $lic",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFF71717A),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = if (isUnavailable) Icons.Rounded.Lock else Icons.Rounded.PlayArrow,
                        contentDescription = if (isUnavailable) "Track restricted" else "Play track",
                        tint = when {
                            isUnavailable -> Color(0xFF71717A)
                            isCurrent -> accent.highlight
                            else -> Color(0xFFD4D4D8)
                        },
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        if (showOnlinePlaylists && state.query.isNotBlank()) {
            item {
                Text(
                    text = "Online Playlists (${state.providerFilter.label})",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )
            }

            if (state.isLoading) {
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = accent.highlight
                        )
                        Text(
                            text = "Searching playlists...",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFA1A1AA)
                        )
                    }
                }
            }

            items(state.unifiedPlaylists, key = { it.id }) { pl ->
                val isExpanded = state.expandedPlaylistId == pl.id
                val isLoadingThis = state.loadingPlaylistId == pl.id
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .adaptiveGlassCard(shape = RoundedCornerShape(16.dp))
                        .clickable { viewModel.toggleOnlinePlaylistPreview(pl) }
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ArtworkImage(
                            artworkUri = pl.artworkUrl,
                            contentDescription = pl.title,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = pl.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${pl.artist} · ${pl.providerLabel} · ${pl.trackCount ?: 0} tracks",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFA1A1AA),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (isLoadingThis) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = accent.highlight
                            )
                        } else {
                            Icon(
                                imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = "Toggle playlist tracks",
                                tint = Color(0xFFD4D4D8)
                            )
                        }
                    }

                    if (isExpanded && state.expandedPlaylistTracks.isNotEmpty()) {
                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                        state.expandedPlaylistTracks.forEachIndexed { trIdx, tr ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.playOnlineTrack(state.expandedPlaylistTracks, trIdx) }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (tr.playbackTier == PlaybackAccessTier.UNAVAILABLE) Icons.Rounded.Lock else Icons.Rounded.QueueMusic,
                                    contentDescription = null,
                                    tint = Color(0xFFA1A1AA),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = tr.title,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${tr.artist} · ${tr.playbackTier.label}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFFA1A1AA),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = TimeFormatter.formatMs(tr.durationMs),
                                    style = MonoTextStyle.copy(fontSize = 11.sp),
                                    color = Color(0xFF71717A)
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showYouTubeVideos) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(Color(0x33EF4444))
                            .border(1.dp, Color(0x59F87171), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.Album,
                            contentDescription = null,
                            tint = Color(0xFFF87171),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "YouTube Music Videos",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White
                        )
                        Text(
                            text = "Tap any music video to play inside ReSic",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFA1A1AA)
                        )
                    }
                }
            }

            if (state.isLoading) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = accent.highlight
                        )
                        Text(
                            text = "Searching YouTube Music...",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFA1A1AA)
                        )
                    }
                }
            }

            itemsIndexed(state.youtubeResults, key = { _, it -> it.videoId }) { index, video ->
                val isCurrent = state.activeSongUri == "youtube://${video.videoId}"
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .adaptiveGlassCard(shape = RoundedCornerShape(16.dp))
                        .clickable { viewModel.playYouTubeTrack(state.youtubeResults, index) }
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .border(
                                1.dp,
                                if (isCurrent) accent.softBorder else Color.White.copy(alpha = 0.10f),
                                RoundedCornerShape(12.dp)
                            )
                    ) {
                        AsyncImage(
                            model = video.thumbnailUrl,
                            contentDescription = video.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = video.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = if (isCurrent) accent.highlight else Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${video.channelTitle} · YouTube Music",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFA1A1AA),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        Icons.Rounded.PlayArrow,
                        contentDescription = "Play track",
                        tint = if (isCurrent) accent.highlight else Color(0xFFD4D4D8),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            if (state.nextPageToken != null) {
                item {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        ReSicGlassPillButton(
                            text = if (state.isLoadingMore) "Loading more..." else "Load More Results",
                            onClick = { viewModel.loadMoreYouTubeResults() },
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
                        )
                    }
                }
            }
        }

        // Local Library Songs
        if ((state.filter == SearchFilterOption.ALL || state.filter == SearchFilterOption.SONGS) && state.localResults.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Local Library Songs", style = MaterialTheme.typography.titleMedium, color = Color.White)
                    Text(
                        "${state.localResults.size} results",
                        style = MonoTextStyle.copy(fontSize = 12.sp),
                        color = Color(0xFF71717A)
                    )
                }
                Spacer(Modifier.height(10.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
                ) {
                    state.localResults.forEachIndexed { idx, song ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.playLocalSong(song, state.localResults) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ArtworkImage(
                                artworkUri = song.artworkUri,
                                contentDescription = song.album,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.size(44.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = song.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${song.artist} · ${song.album}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFA1A1AA),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = TimeFormatter.formatMs(song.durationMs),
                                style = MonoTextStyle.copy(fontSize = 11.sp),
                                color = Color(0xFF71717A)
                            )
                            Spacer(Modifier.width(8.dp))
                            Icon(
                                Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = Color(0xFFD4D4D8),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        if (idx < state.localResults.lastIndex) {
                            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                        }
                    }
                }
            }
        }

        // Local Artists
        if ((state.filter == SearchFilterOption.ALL || state.filter == SearchFilterOption.ARTISTS) && state.localArtists.isNotEmpty()) {
            item {
                Text("Local Artists", style = MaterialTheme.typography.titleMedium, color = Color.White)
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(state.localArtists, key = { it.first }) { (artist, tracks) ->
                        Row(
                            modifier = Modifier
                                .adaptiveGlassCard(shape = RoundedCornerShape(16.dp))
                                .clickable { viewModel.playLocalSong(tracks.first(), tracks) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ArtworkImage(
                                artworkUri = tracks.first().artworkUri,
                                contentDescription = artist,
                                shape = CircleShape,
                                modifier = Modifier.size(42.dp)
                            )
                            Column {
                                Text(artist, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = Color.White)
                                Text("${tracks.size} songs", style = MaterialTheme.typography.bodySmall, color = Color(0xFFA1A1AA))
                            }
                        }
                    }
                }
            }
        }

        // Local Albums
        if ((state.filter == SearchFilterOption.ALL || state.filter == SearchFilterOption.ALBUMS) && state.localAlbums.isNotEmpty()) {
            item {
                Text("Local Albums", style = MaterialTheme.typography.titleMedium, color = Color.White)
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(state.localAlbums, key = { it.first }) { (album, tracks) ->
                        Column(
                            modifier = Modifier
                                .width(140.dp)
                                .adaptiveGlassCard(shape = RoundedCornerShape(16.dp))
                                .clickable { viewModel.playLocalSong(tracks.first(), tracks) }
                                .padding(10.dp)
                        ) {
                            ArtworkImage(
                                artworkUri = tracks.first().artworkUri,
                                contentDescription = album,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.size(120.dp)
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(album, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(tracks.first().artist, style = MaterialTheme.typography.bodySmall, color = Color(0xFFA1A1AA), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        // Library Playlists
        if ((state.filter == SearchFilterOption.ALL || state.filter == SearchFilterOption.PLAYLISTS) && state.matchingPlaylists.isNotEmpty()) {
            item {
                Text("Library Playlists", style = MaterialTheme.typography.titleMedium, color = Color.White)
                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    state.matchingPlaylists.forEach { pl ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .adaptiveGlassCard(shape = RoundedCornerShape(16.dp))
                                .clickable { inspectedPlaylist = pl }
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.White.copy(alpha = 0.05f))
                                    .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Album, contentDescription = null, tint = Color(0xFFA1A1AA))
                            }
                            Column {
                                Text(pl.name, style = MaterialTheme.typography.titleSmall, color = Color.White)
                                Text("${pl.songCount} tracks", style = MaterialTheme.typography.bodySmall, color = Color(0xFFA1A1AA))
                            }
                        }
                    }
                }
            }
        }
    }

    inspectedPlaylist?.let { playlist ->
        val plSongs by remember(playlist.id) {
            viewModel.observePlaylistSongs(playlist.id)
        }.collectAsState(initial = emptyList())
        ReSicPlaylistDetailDialog(
            playlist = playlist,
            songs = plSongs,
            onClose = { inspectedPlaylist = null },
            onPlaySong = { song, queue ->
                viewModel.playLocalSong(song, queue)
                inspectedPlaylist = null
            },
            onRemoveSong = { songId ->
                viewModel.removeSongFromPlaylist(playlist.id, songId)
            }
        )
    }
}
