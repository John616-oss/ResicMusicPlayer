package com.resic.music.presentation.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.resic.music.data.local.datastore.CachedUnifiedRecommendations
import com.resic.music.data.local.datastore.SettingsDataStore
import com.resic.music.data.remote.ApiProtectionManager
import com.resic.music.data.remote.ApiProtectionUtils
import com.resic.music.data.remote.ApiProvider
import com.resic.music.domain.model.OnlineTrackItem
import com.resic.music.domain.model.PlaybackAccessTier
import com.resic.music.domain.model.Playlist
import com.resic.music.domain.model.Song
import com.resic.music.domain.repository.DiscoveryRepository
import com.resic.music.domain.repository.MusicRepository
import com.resic.music.presentation.components.ArtworkImage
import com.resic.music.presentation.components.ReSicAccentPillButton
import com.resic.music.presentation.components.ReSicGlassPillButton
import com.resic.music.presentation.components.ReSicLogoHeader
import com.resic.music.presentation.components.ReSicPlaylistDetailDialog
import com.resic.music.presentation.theme.MonoTextStyle
import com.resic.music.presentation.theme.ReSicThemeTokens
import com.resic.music.presentation.theme.adaptiveGlassCard
import com.resic.music.service.PlaybackController
import com.resic.music.service.isYouTubeUri
import com.resic.music.utils.TimeFormatter
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HomeUiState(
    val featuredSongs: List<Song> = emptyList(),
    val recentlyPlayed: List<Song> = emptyList(),
    val allSongs: List<Song> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val recommendedOnline: List<OnlineTrackItem> = emptyList(),
    val recommendationLabel: String = "Curated on Audius & Jamendo",
    val isLoadingRecommendations: Boolean = false,
    val recommendationNotice: String? = null
)

private data class RecommendationsState(
    val items: List<OnlineTrackItem> = emptyList(),
    val label: String = "Trending on Audius & Jamendo",
    val isLoading: Boolean = false,
    val notice: String? = null
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val musicRepository: MusicRepository,
    private val discoveryRepository: DiscoveryRepository,
    private val protectionManager: ApiProtectionManager,
    private val settingsDataStore: SettingsDataStore,
    private val playbackController: PlaybackController
) : ViewModel() {

    private val recState = MutableStateFlow(RecommendationsState())

    val uiState: StateFlow<HomeUiState> = combine(
        musicRepository.observeLocalSongs(),
        musicRepository.observeRecentlyPlayed(),
        musicRepository.observePlaylists(),
        recState
    ) { songs, recent, playlists, recs ->
        HomeUiState(
            featuredSongs = recent.ifEmpty { songs }.take(5),
            recentlyPlayed = recent,
            allSongs = songs,
            playlists = playlists,
            recommendedOnline = recs.items,
            recommendationLabel = recs.label,
            isLoadingRecommendations = recs.isLoading,
            recommendationNotice = recs.notice
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HomeUiState())

    init {
        viewModelScope.launch {
            settingsDataStore.loadUnifiedRecommendationsCache()?.let { cached ->
                recState.value = recState.value.copy(
                    items = cached.items,
                    label = cached.seedLabel
                )
            }
            combine(
                musicRepository.observeRecentlyPlayed(),
                musicRepository.observeSearchHistory()
            ) { recent, searches ->
                buildSeedPlan(recent, searches)
            }
                .distinctUntilChanged { a, b -> a.first == b.first }
                .collect {
                    refreshOnlineRecommendations(force = false)
                }
        }
    }

    private fun buildSeedPlan(
        recent: List<Song>,
        searches: List<String>
    ): Triple<String, List<String>, String> {
        val candidates = mutableListOf<String>()
        val seen = mutableSetOf<String>()

        fun push(raw: String) {
            val cleaned = raw.trim()
            if (cleaned.length >= 2 && seen.add(cleaned.lowercase())) {
                candidates.add(cleaned)
            }
        }

        recent.forEach { song ->
            if (candidates.size < 2) {
                val term = song.artist.takeIf {
                    it.isNotBlank() &&
                        !it.equals("YouTube Music", ignoreCase = true) &&
                        !it.equals("Audius", ignoreCase = true) &&
                        !it.equals("Jamendo", ignoreCase = true)
                } ?: song.title
                push(term)
            }
        }
        searches.forEach { q ->
            if (candidates.size < 2) push(q)
        }

        return if (candidates.isEmpty()) {
            Triple(
                "default-audius-jamendo-discovery",
                listOf("electronic chill", "acoustic ambient"),
                "Discover on Audius & Jamendo"
            )
        } else {
            Triple(
                candidates.joinToString("|") { it.lowercase() },
                candidates,
                "Based on ${candidates.joinToString(" · ")}"
            )
        }
    }

    fun refreshOnlineRecommendations(force: Boolean = true) {
        viewModelScope.launch {
            val recent = musicRepository.observeRecentlyPlayed().first()
            val searches = musicRepository.observeSearchHistory().first()
            val (seedKey, queries, label) = buildSeedPlan(recent, searches)
            val cached = settingsDataStore.loadUnifiedRecommendationsCache()
            val cacheFresh = !force &&
                cached != null &&
                cached.items.isNotEmpty() &&
                cached.seedKey == seedKey &&
                (System.currentTimeMillis() - cached.fetchedAtMs) < 6 * 60 * 60 * 1000L

            if (cacheFresh && cached != null) {
                recState.value = RecommendationsState(
                    items = cached.items,
                    label = cached.seedLabel,
                    isLoading = false,
                    notice = null
                )
                return@launch
            }

            val audiusCooldown = protectionManager.coordinator.getCooldownRemainingMs(ApiProvider.AUDIUS)
            val jamendoCooldown = protectionManager.coordinator.getCooldownRemainingMs(ApiProvider.JAMENDO)
            if (audiusCooldown > 0L && jamendoCooldown > 0L) {
                val msg = ApiProtectionUtils.formatFriendlyCooldownMessage(ApiProvider.AUDIUS, audiusCooldown)
                val existing = recState.value.items
                recState.value = recState.value.copy(
                    isLoading = false,
                    notice = if (existing.isNotEmpty()) "$msg Showing cached picks." else msg
                )
                return@launch
            }

            recState.value = recState.value.copy(isLoading = true, notice = null, label = label)
            val excludeUris = recent.mapTo(HashSet()) { it.contentUri }

            val result = discoveryRepository.getUnifiedHomeRecommendations(queries, excludeUris)
            result.fold(
                onSuccess = { items ->
                    settingsDataStore.saveUnifiedRecommendationsCache(
                        CachedUnifiedRecommendations(
                            seedKey = seedKey,
                            seedLabel = label,
                            items = items,
                            fetchedAtMs = System.currentTimeMillis()
                        )
                    )
                    recState.value = RecommendationsState(
                        items = items,
                        label = label,
                        isLoading = false,
                        notice = null
                    )
                },
                onFailure = { err ->
                    val existing = recState.value.items
                    val msg = err.message ?: "Offline or rate limit reached."
                    recState.value = recState.value.copy(
                        isLoading = false,
                        notice = if (existing.isNotEmpty()) "$msg Showing cached picks." else msg
                    )
                }
            )
        }
    }

    fun observePlaylistSongs(playlistId: Long): Flow<List<Song>> =
        musicRepository.observePlaylistSongs(playlistId)

    fun removeSongFromPlaylist(playlistId: Long, songId: Long) {
        viewModelScope.launch {
            musicRepository.removeSongFromPlaylist(playlistId, songId)
        }
    }

    fun playSong(song: Song, queue: List<Song>) {
        val rawIdx = queue.indexOfFirst { it.id == song.id }
        val targetQueue = if (rawIdx >= 0) queue else listOf(song) + queue
        val idx = if (rawIdx >= 0) rawIdx else 0
        playbackController.playQueue(targetQueue, idx)
        viewModelScope.launch {
            musicRepository.recordPlayback(song.id, song.durationMs)
        }
    }

    fun playOnlineQueue(tracks: List<OnlineTrackItem>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
        val safeIdx = startIndex.coerceIn(0, tracks.lastIndex)
        val clicked = tracks[safeIdx]
        if (clicked.playbackTier == PlaybackAccessTier.UNAVAILABLE) return
        val playable = tracks.filter { !it.isPlaylist && it.playbackTier != PlaybackAccessTier.UNAVAILABLE }
        val targetIndex = playable.indexOfFirst { it.id == clicked.id }.coerceAtLeast(0)
        val songQueue = playable.map { it.toSong() }
        if (songQueue.isEmpty()) return
        playbackController.playQueue(songQueue, targetIndex)
        viewModelScope.launch {
            musicRepository.recordOnlineTrackPlayback(clicked)
        }
    }
}

private fun Song.sourceDisplayLabel(): String = when {
    isAudius -> "Audius · ${playbackTier.label}"
    isJamendo -> "Jamendo · ${licenseName ?: playbackTier.label}"
    isYouTubeUri() -> "YouTube Music · Streaming"
    else -> "Local Library · ${mimeType.substringAfter('/').uppercase().ifBlank { "AUDIO" }}"
}

@Composable
fun HomeScreen(
    bottomClearance: Dp = 156.dp,
    onOpenSettings: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onNavigateLocal: () -> Unit = {},
    onNavigateSearch: () -> Unit = {},
    viewModel: HomeViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val accent = ReSicThemeTokens.accent
    var carouselIdx by remember { mutableIntStateOf(0) }
    var inspectedPlaylist by remember { mutableStateOf<Playlist?>(null) }

    val activeFeatured = if (state.featuredSongs.isNotEmpty()) {
        state.featuredSongs[carouselIdx % state.featuredSongs.size]
    } else null
    val continueSong = state.recentlyPlayed.firstOrNull()
    val topOnlinePick = state.recommendedOnline.firstOrNull()

    val popularArtists = remember(state.allSongs) {
        state.allSongs.groupBy { it.artist }.entries.take(6).map { (artist, tracks) ->
            Triple(artist, tracks.first(), tracks)
        }
    }
    val popularAlbums = remember(state.allSongs) {
        state.allSongs.groupBy { it.album }.entries.take(6).map { (album, tracks) ->
            Triple(album, tracks.first(), tracks)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomClearance),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        // Top Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ReSicLogoHeader()
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton(
                        onClick = onOpenEqualizer,
                        modifier = Modifier
                            .size(44.dp)
                            .adaptiveGlassCard(shape = CircleShape)
                    ) {
                        Icon(
                            Icons.Rounded.Tune,
                            contentDescription = "Audio Equalizer",
                            tint = Color(0xFFD4D4D8),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier
                            .size(44.dp)
                            .adaptiveGlassCard(shape = CircleShape)
                    ) {
                        Icon(
                            Icons.Rounded.Settings,
                            contentDescription = "Settings",
                            tint = Color(0xFFD4D4D8),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // Featured Hero Card + Continue Listening Card (matching Web split layout stacked cleanly for mobile)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                when {
                    activeFeatured != null -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(264.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(24.dp))
                                .clickable {
                                    val queue = if (state.recentlyPlayed.isNotEmpty()) state.recentlyPlayed else state.allSongs
                                    viewModel.playSong(activeFeatured, queue)
                                }
                        ) {
                            ArtworkImage(
                                artworkUri = activeFeatured.artworkUri,
                                contentDescription = activeFeatured.album,
                                shape = RoundedCornerShape(24.dp),
                                modifier = Modifier.fillMaxSize()
                            )

                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(
                                                Color.Black.copy(alpha = 0.15f),
                                                Color.Black.copy(alpha = 0.58f),
                                                Color.Black
                                            )
                                        )
                                    )
                            )

                            if (state.featuredSongs.size > 1) {
                                Row(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(14.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.55f))
                                            .border(1.dp, Color.White.copy(alpha = 0.15f), CircleShape)
                                            .clickable {
                                                val safeIdx = carouselIdx % state.featuredSongs.size
                                                carouselIdx = (safeIdx - 1 + state.featuredSongs.size) % state.featuredSongs.size
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Rounded.ChevronLeft,
                                            contentDescription = "Previous featured track",
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.55f))
                                            .border(1.dp, Color.White.copy(alpha = 0.15f), CircleShape)
                                            .clickable {
                                                val safeIdx = carouselIdx % state.featuredSongs.size
                                                carouselIdx = (safeIdx + 1) % state.featuredSongs.size
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Rounded.ChevronRight,
                                            contentDescription = "Next featured track",
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }

                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = activeFeatured.sourceDisplayLabel(),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color(0xFFD4D4D8),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = activeFeatured.title,
                                    style = MaterialTheme.typography.headlineLarge,
                                    color = Color.White,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${activeFeatured.artist} · ${activeFeatured.genre}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color(0xFFD4D4D8),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(4.dp))
                                ReSicAccentPillButton(
                                    text = "Continue Listening",
                                    icon = Icons.Rounded.PlayArrow,
                                    onClick = {
                                        val queue = if (state.recentlyPlayed.isNotEmpty()) state.recentlyPlayed else state.allSongs
                                        viewModel.playSong(activeFeatured, queue)
                                    }
                                )
                            }
                        }
                    }

                    topOnlinePick != null -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(256.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(24.dp))
                                .clickable {
                                    viewModel.playOnlineQueue(state.recommendedOnline, 0)
                                }
                        ) {
                            ArtworkImage(
                                artworkUri = topOnlinePick.artworkUrl,
                                contentDescription = topOnlinePick.title,
                                shape = RoundedCornerShape(24.dp),
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(
                                                Color.Black.copy(alpha = 0.2f),
                                                Color.Black.copy(alpha = 0.62f),
                                                Color.Black
                                            )
                                        )
                                    )
                            )
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Online Pick · ${topOnlinePick.providerLabel} · ${topOnlinePick.playbackTier.label}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color(0xFFD4D4D8)
                                )
                                Text(
                                    text = topOnlinePick.title,
                                    style = MaterialTheme.typography.headlineLarge,
                                    color = Color.White,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = topOnlinePick.artist,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color(0xFFD4D4D8),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(4.dp))
                                ReSicAccentPillButton(
                                    text = "Play Online Pick",
                                    icon = Icons.Rounded.PlayArrow,
                                    onClick = {
                                        viewModel.playOnlineQueue(state.recommendedOnline, 0)
                                    }
                                )
                            }
                        }
                    }

                    else -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(256.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            accent.softBg,
                                            Color(0xFF101018),
                                            Color.Black
                                        )
                                    )
                                )
                                .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(24.dp))
                                .padding(20.dp)
                        ) {
                            Column(
                                modifier = Modifier.align(Alignment.BottomStart),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "ReSic Audio Studio",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color(0xFFD4D4D8)
                                )
                                Text(
                                    text = "Your Music Starts Here",
                                    style = MaterialTheme.typography.headlineLarge,
                                    color = Color.White
                                )
                                Text(
                                    text = "Stream songs from YouTube Music or import your local audio files when ready.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFD4D4D8)
                                )
                                Spacer(Modifier.height(4.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    ReSicAccentPillButton(
                                        text = "Search Music",
                                        icon = Icons.Rounded.Search,
                                        onClick = onNavigateSearch
                                    )
                                    ReSicGlassPillButton(
                                        text = "Import Local",
                                        icon = Icons.Rounded.FolderOpen,
                                        onClick = onNavigateLocal
                                    )
                                }
                            }
                        }
                    }
                }

                // Dedicated Continue Listening Card (mirrors Web's side panel)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .adaptiveGlassCard(shape = RoundedCornerShape(24.dp), elevated = true)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    when {
                        continueSong != null -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Continue Listening",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = Color(0xFFE4E4E7)
                                )
                                Text(
                                    text = TimeFormatter.formatMs(continueSong.durationMs),
                                    style = MonoTextStyle.copy(fontSize = 12.sp),
                                    color = Color(0xFFA1A1AA)
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                ArtworkImage(
                                    artworkUri = continueSong.artworkUri,
                                    contentDescription = continueSong.album,
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier.size(68.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = continueSong.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = continueSong.artist,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color(0xFFA1A1AA),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = continueSong.sourceDisplayLabel(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF71717A),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                ReSicGlassPillButton(
                                    text = "Resume Track",
                                    icon = Icons.Rounded.PlayArrow,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        viewModel.playSong(continueSong, state.recentlyPlayed)
                                    }
                                )
                                ReSicGlassPillButton(
                                    text = "Local Files",
                                    shape = RoundedCornerShape(12.dp),
                                    onClick = onNavigateLocal
                                )
                            }
                        }

                        topOnlinePick != null -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Continue Listening",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = Color(0xFFE4E4E7)
                                )
                                Text(
                                    text = topOnlinePick.providerLabel,
                                    style = MonoTextStyle.copy(fontSize = 11.sp),
                                    color = Color(0xFFA1A1AA)
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                ArtworkImage(
                                    artworkUri = topOnlinePick.artworkUrl,
                                    contentDescription = topOnlinePick.title,
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier.size(68.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = topOnlinePick.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = topOnlinePick.artist,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color(0xFFA1A1AA),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${topOnlinePick.providerLabel} · ${topOnlinePick.playbackTier.label}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF71717A)
                                    )
                                }
                            }
                            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                ReSicGlassPillButton(
                                    text = "Play Online",
                                    icon = Icons.Rounded.PlayArrow,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        viewModel.playOnlineQueue(state.recommendedOnline, 0)
                                    }
                                )
                                ReSicGlassPillButton(
                                    text = "Import Local",
                                    shape = RoundedCornerShape(12.dp),
                                    onClick = onNavigateLocal
                                )
                            }
                        }

                        else -> {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Continue Listening",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = Color(0xFFE4E4E7)
                                )
                                Text(
                                    text = "Nothing played yet",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White
                                )
                                Text(
                                    text = "No local music has been imported yet. Play a track on YouTube Music or import your local audio files.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFA1A1AA)
                                )
                            }
                            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                ReSicGlassPillButton(
                                    text = "Search Music",
                                    icon = Icons.Rounded.Search,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f),
                                    onClick = onNavigateSearch
                                )
                                ReSicGlassPillButton(
                                    text = "Import Local",
                                    shape = RoundedCornerShape(12.dp),
                                    onClick = onNavigateLocal
                                )
                            }
                        }
                    }
                }
            }
        }

        // Recently Played Section
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Recently Played",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )
                Text(
                    text = "${state.recentlyPlayed.size} ${if (state.recentlyPlayed.size == 1) "track" else "tracks"}",
                    style = MonoTextStyle.copy(fontSize = 12.sp),
                    color = Color(0xFF71717A)
                )
            }
            Spacer(Modifier.height(12.dp))
            if (state.recentlyPlayed.isEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
                        .padding(18.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "No recently played tracks yet",
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.White
                        )
                        Text(
                            text = "Any YouTube Music song or imported local track you play will appear here automatically.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFA1A1AA)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    ReSicGlassPillButton(
                        text = "Find Music",
                        onClick = onNavigateSearch,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(state.recentlyPlayed.take(8), key = { it.id }) { song ->
                        Column(
                            modifier = Modifier
                                .width(148.dp)
                                .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
                                .clickable {
                                    viewModel.playSong(song, state.recentlyPlayed)
                                }
                                .padding(10.dp)
                        ) {
                            ArtworkImage(
                                artworkUri = song.artworkUri,
                                contentDescription = song.album,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.size(128.dp)
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = song.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (song.isOnlineTrack) "${song.artist} · ${song.providerName ?: "Stream"}" else "${song.artist} · ${TimeFormatter.formatMs(song.durationMs)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFA1A1AA),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // Recommended Music (Online YouTube Music)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Recommended Music",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                    Text(
                        text = state.recommendationLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFA1A1AA),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(10.dp))
                ReSicGlassPillButton(
                    text = "Refresh",
                    icon = Icons.Rounded.Refresh,
                    enabled = !state.isLoadingRecommendations,
                    onClick = { viewModel.refreshOnlineRecommendations(force = true) },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }

        state.recommendationNotice?.let { notice ->
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0x1AF59E0B))
                        .border(1.dp, Color(0x33FBBF24), RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = notice,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFFDE68A),
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(10.dp))
                    ReSicGlassPillButton(
                        text = "Retry",
                        onClick = { viewModel.refreshOnlineRecommendations(force = true) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        if (state.isLoadingRecommendations && state.recommendedOnline.isEmpty()) {
            items(4) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .adaptiveGlassCard(shape = RoundedCornerShape(16.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.65f)
                                .height(12.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.45f)
                                .height(10.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(Color.White.copy(alpha = 0.05f))
                        )
                    }
                }
            }
        } else if (state.recommendedOnline.isEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Online recommendations paused",
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.White
                        )
                        Text(
                            text = "Connect to the internet or search YouTube Music to build your personalized picks.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFA1A1AA)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ReSicGlassPillButton(
                            text = "Retry",
                            onClick = { viewModel.refreshOnlineRecommendations(force = true) },
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                        )
                        ReSicAccentPillButton(
                            text = "Search Music",
                            icon = Icons.Rounded.Search,
                            onClick = onNavigateSearch,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        } else {
            itemsIndexed(state.recommendedOnline, key = { _, it -> "rec_${it.id}" }) { idx, track ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .adaptiveGlassCard(shape = RoundedCornerShape(16.dp))
                        .clickable {
                            viewModel.playOnlineQueue(state.recommendedOnline, idx)
                        }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ArtworkImage(
                        artworkUri = track.artworkUrl,
                        contentDescription = track.title,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = Color.White,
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
                    }
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        Icons.Rounded.PlayArrow,
                        contentDescription = "Play recommended",
                        tint = Color(0xFFD4D4D8),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // Popular Artists & Albums (when local songs exist, matching Web)
        if (popularArtists.isNotEmpty()) {
            item {
                Text(
                    text = "Popular Artists",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )
                Spacer(Modifier.height(12.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(popularArtists, key = { it.first }) { (artist, leadSong, tracks) ->
                        Column(
                            modifier = Modifier
                                .width(128.dp)
                                .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
                                .clickable { viewModel.playSong(leadSong, tracks) }
                                .padding(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            ArtworkImage(
                                artworkUri = leadSong.artworkUri,
                                contentDescription = artist,
                                shape = CircleShape,
                                modifier = Modifier.size(64.dp)
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = artist,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${tracks.size} tracks",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFA1A1AA)
                            )
                        }
                    }
                }
            }
        }

        if (popularAlbums.isNotEmpty()) {
            item {
                Text(
                    text = "Popular Albums",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )
                Spacer(Modifier.height(12.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(popularAlbums, key = { it.first }) { (album, leadSong, tracks) ->
                        Column(
                            modifier = Modifier
                                .width(148.dp)
                                .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
                                .clickable { viewModel.playSong(leadSong, tracks) }
                                .padding(10.dp)
                        ) {
                            ArtworkImage(
                                artworkUri = leadSong.artworkUri,
                                contentDescription = album,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.size(128.dp)
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = album,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = leadSong.artist,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFA1A1AA),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // Your Playlists
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Your Playlists",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )
                Text(
                    text = "${state.playlists.size} ${if (state.playlists.size == 1) "playlist" else "playlists"}",
                    style = MonoTextStyle.copy(fontSize = 12.sp),
                    color = Color(0xFF71717A)
                )
            }
            Spacer(Modifier.height(12.dp))
            if (state.playlists.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
                        .padding(18.dp)
                ) {
                    Text(
                        text = "No playlists yet. Create one in Library once you add or play songs.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFA1A1AA)
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    state.playlists.forEach { playlist ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
                                .clickable { inspectedPlaylist = playlist }
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.White.copy(alpha = 0.05f))
                                    .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Rounded.Album,
                                    contentDescription = null,
                                    tint = Color(0xFFA1A1AA),
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = playlist.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = playlist.description.ifBlank { "Custom playlist" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFA1A1AA),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${playlist.songCount} songs",
                                    style = MonoTextStyle.copy(fontSize = 11.sp),
                                    color = Color(0xFF71717A)
                                )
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
                viewModel.playSong(song, queue)
                inspectedPlaylist = null
            },
            onRemoveSong = { songId ->
                viewModel.removeSongFromPlaylist(playlist.id, songId)
            }
        )
    }
}
