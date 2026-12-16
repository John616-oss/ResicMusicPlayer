package com.resic.music.presentation.localmusic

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.resic.music.domain.model.Playlist
import com.resic.music.domain.model.Song
import com.resic.music.domain.model.SortOrder
import com.resic.music.domain.repository.MusicRepository
import com.resic.music.domain.repository.SettingsRepository
import com.resic.music.domain.usecase.GetSortedLocalSongsUseCase
import com.resic.music.presentation.components.ArtworkImage
import com.resic.music.presentation.components.ReSicAccentPillButton
import com.resic.music.presentation.components.ReSicGlassPillButton
import com.resic.music.presentation.components.ReSicSearchInput
import com.resic.music.presentation.components.ReSicSegmentedChip
import com.resic.music.presentation.components.ReSicSongInfoDialog
import com.resic.music.presentation.components.ReSicWhitePillButton
import com.resic.music.presentation.theme.MonoTextStyle
import com.resic.music.presentation.theme.ReSicThemeTokens
import com.resic.music.presentation.theme.adaptiveGlassCard
import com.resic.music.service.PlaybackController
import com.resic.music.utils.TimeFormatter
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class LocalMusicUiState(
    val songs: List<Song> = emptyList(),
    val favoriteIds: Set<Long> = emptySet(),
    val playlists: List<Playlist> = emptyList(),
    val currentSongId: Long? = null,
    val sortOrder: SortOrder = SortOrder.TITLE,
    val sortAsc: Boolean = true,
    val query: String = "",
    val isScanning: Boolean = false,
    val scanMessage: String? = null
)

@HiltViewModel
class LocalMusicViewModel @Inject constructor(
    private val getSortedLocalSongs: GetSortedLocalSongsUseCase,
    private val musicRepository: MusicRepository,
    private val settingsRepository: SettingsRepository,
    private val playbackController: PlaybackController
) : ViewModel() {

    private val sortOrder = MutableStateFlow(SortOrder.TITLE)
    private val sortAsc = MutableStateFlow(true)
    private val query = MutableStateFlow("")
    private val isScanning = MutableStateFlow(false)
    private val scanMessage = MutableStateFlow<String?>(null)

    private data class LocalFilterParams(
        val order: SortOrder,
        val asc: Boolean,
        val query: String,
        val excluded: Set<String>
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    val uiState: StateFlow<LocalMusicUiState> = combine(
        sortOrder,
        sortAsc,
        query,
        settingsRepository.observeSettings()
    ) { order, asc, q, settings ->
        LocalFilterParams(order, asc, q, settings.excludedFolders)
    }.flatMapLatest { params ->
        val listFlow = combine(
            getSortedLocalSongs(params.order, params.query, params.excluded),
            musicRepository.observeFavoriteIds(),
            musicRepository.observePlaylists()
        ) { songs, favs, playlists ->
            val ordered = if (params.asc) songs else songs.reversed()
            Triple(ordered, favs, playlists)
        }
        val statusFlow = combine(
            playbackController.state,
            isScanning,
            scanMessage
        ) { playback, scanning, msg ->
            Triple(playback.currentSong?.id, scanning, msg)
        }
        combine(listFlow, statusFlow) { listTuple, statusTuple ->
            val (songs, favs, playlists) = listTuple
            val (currentId, scanning, msg) = statusTuple
            LocalMusicUiState(
                songs = songs,
                favoriteIds = favs,
                playlists = playlists,
                currentSongId = currentId,
                sortOrder = params.order,
                sortAsc = params.asc,
                query = params.query,
                isScanning = scanning,
                scanMessage = msg
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LocalMusicUiState())

    fun setSortOrder(order: SortOrder) { sortOrder.value = order }
    fun toggleSortDirection() { sortAsc.value = !sortAsc.value }
    fun setQuery(q: String) { query.value = q }

    fun rescan() {
        viewModelScope.launch {
            isScanning.value = true
            val res = musicRepository.scanDeviceMusic()
            res.fold(
                onSuccess = { count ->
                    scanMessage.value = "Scanned device storage · $count audio ${if (count == 1) "track" else "tracks"} indexed."
                },
                onFailure = {
                    scanMessage.value = "Unable to scan device storage. Check audio permissions in Android Settings."
                }
            )
            isScanning.value = false
        }
    }

    fun playSong(song: Song, queue: List<Song>) {
        val idx = queue.indexOfFirst { it.id == song.id }.coerceAtLeast(0)
        playbackController.playQueue(queue, idx)
        viewModelScope.launch { musicRepository.recordPlayback(song.id, song.durationMs) }
    }

    fun playAll(shuffle: Boolean) {
        val list = uiState.value.songs
        if (list.isEmpty()) return
        val queue = if (shuffle) list.shuffled() else list
        playbackController.playQueue(queue, 0)
        viewModelScope.launch { musicRepository.recordPlayback(queue.first().id, queue.first().durationMs) }
    }

    fun toggleFavorite(songId: Long) {
        viewModelScope.launch { musicRepository.toggleFavorite(songId) }
    }

    fun addToPlaylist(playlistId: Long, songId: Long) {
        viewModelScope.launch { musicRepository.addSongToPlaylist(playlistId, songId) }
    }
}

@Composable
fun LocalMusicScreen(
    bottomClearance: Dp = 156.dp,
    viewModel: LocalMusicViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val accent = ReSicThemeTokens.accent
    var inspectedSong by remember { mutableStateOf<Song?>(null) }
    var addPlaylistSong by remember { mutableStateOf<Song?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = bottomClearance),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Local Music",
                        style = MaterialTheme.typography.headlineLarge,
                        color = Color.White
                    )
                    Text(
                        text = "MP3 · FLAC · WAV · M4A · OGG · ${state.songs.size} tracks indexed",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFA1A1AA)
                    )
                }
                Spacer(Modifier.width(10.dp))
                ReSicAccentPillButton(
                    text = if (state.isScanning) "Scanning..." else "Scan Music",
                    icon = Icons.Rounded.Refresh,
                    enabled = !state.isScanning,
                    onClick = { viewModel.rescan() },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }

        state.scanMessage?.let { msg ->
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .adaptiveGlassCard(shape = RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFE4E4E7)
                    )
                }
            }
        }

        // Filter Input
        item {
            ReSicSearchInput(
                value = state.query,
                onValueChange = viewModel::setQuery,
                placeholder = "Filter by title, artist, album, or genre..."
            )
        }

        // Sort Chips & Bulk Controls
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(SortOrder.entries) { order ->
                        ReSicSegmentedChip(
                            label = when (order) {
                                SortOrder.TITLE -> "Title"
                                SortOrder.ARTIST -> "Artist"
                                SortOrder.ALBUM -> "Album"
                                SortOrder.RECENTLY_ADDED -> "Recently Added"
                            },
                            selected = state.sortOrder == order,
                            onClick = { viewModel.setSortOrder(order) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ReSicGlassPillButton(
                        text = if (state.sortAsc) "A–Z" else "Z–A",
                        icon = Icons.Rounded.SwapVert,
                        shape = RoundedCornerShape(12.dp),
                        onClick = { viewModel.toggleSortDirection() },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                    )
                    ReSicWhitePillButton(
                        text = "Play All",
                        icon = Icons.Rounded.PlayArrow,
                        enabled = state.songs.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        onClick = { viewModel.playAll(false) }
                    )
                    ReSicGlassPillButton(
                        text = "Shuffle",
                        icon = Icons.Rounded.Shuffle,
                        enabled = state.songs.isNotEmpty(),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                        onClick = { viewModel.playAll(true) }
                    )
                }
            }
        }

        if (state.songs.isEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .adaptiveGlassCard(shape = RoundedCornerShape(24.dp))
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = if (state.query.isBlank()) "No local music imported yet" else "No matching local songs",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = if (state.query.isBlank()) {
                            "Add MP3, FLAC, WAV, M4A, or OGG files to your device Music folder and tap Scan Device Music."
                        } else {
                            "Clear your filter or adjust excluded folders in Settings to see your indexed tracks."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFA1A1AA),
                        textAlign = TextAlign.Center
                    )
                    if (state.query.isBlank()) {
                        ReSicAccentPillButton(
                            text = if (state.isScanning) "Scanning..." else "Scan Device Music",
                            icon = Icons.Rounded.Refresh,
                            enabled = !state.isScanning,
                            onClick = { viewModel.rescan() }
                        )
                    }
                }
            }
        } else {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .adaptiveGlassCard(shape = RoundedCornerShape(24.dp))
                ) {
                    state.songs.forEachIndexed { idx, song ->
                        val isCurrent = song.id == state.currentSongId
                        val isFav = song.id in state.favoriteIds
                        val formatLabel = song.mimeType.substringAfter('/').uppercase().ifBlank { "AUDIO" }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.playSong(song, state.songs) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ArtworkImage(
                                artworkUri = song.artworkUri,
                                contentDescription = song.album,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.size(48.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = song.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = if (isCurrent) accent.highlight else Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${song.artist} · ${song.album} · $formatLabel",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFA1A1AA),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = TimeFormatter.formatMs(song.durationMs),
                                style = MonoTextStyle.copy(fontSize = 11.sp),
                                color = Color(0xFF71717A),
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                            IconButton(
                                onClick = { viewModel.toggleFavorite(song.id) },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = "Favorite",
                                    tint = if (isFav) Color(0xFFFB7185) else Color(0xFFA1A1AA),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = { addPlaylistSong = song },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "Add to playlist",
                                    tint = Color(0xFFA1A1AA),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = { inspectedSong = song },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Info,
                                    contentDescription = "Audio file info",
                                    tint = Color(0xFFA1A1AA),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        if (idx < state.songs.lastIndex) {
                            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                        }
                    }
                }
            }
        }
    }

    inspectedSong?.let { song ->
        ReSicSongInfoDialog(
            song = song,
            onClose = { inspectedSong = null }
        )
    }

    addPlaylistSong?.let { song ->
        Dialog(onDismissRequest = { addPlaylistSong = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0xFF09090B))
                    .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(22.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Add to Playlist",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                    IconButton(onClick = { addPlaylistSong = null }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color(0xFFD4D4D8))
                    }
                }
                if (state.playlists.isEmpty()) {
                    Text(
                        text = "Create a playlist in Library first.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFA1A1AA)
                    )
                } else {
                    state.playlists.forEach { pl ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White.copy(alpha = 0.05f))
                                .clickable {
                                    viewModel.addToPlaylist(pl.id, song.id)
                                    addPlaylistSong = null
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(pl.name, style = MaterialTheme.typography.bodyMedium, color = Color.White)
                            Text("${pl.songCount} songs", style = MaterialTheme.typography.labelSmall, color = Color(0xFFA1A1AA))
                        }
                    }
                }
            }
        }
    }
}
