package com.resic.music.presentation.library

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.resic.music.domain.model.ListeningStats
import com.resic.music.domain.model.Playlist
import com.resic.music.domain.model.Song
import com.resic.music.domain.repository.MusicRepository
import com.resic.music.presentation.components.ArtworkImage
import com.resic.music.presentation.components.ReSicAccentPillButton
import com.resic.music.presentation.components.ReSicGlassPillButton
import com.resic.music.presentation.components.ReSicPlaylistDetailDialog
import com.resic.music.presentation.components.ReSicSegmentedChip
import com.resic.music.presentation.theme.MonoTextStyle
import com.resic.music.presentation.theme.adaptiveGlassCard
import com.resic.music.service.PlaybackController
import com.resic.music.utils.TimeFormatter
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class LibrarySectionTab(val label: String) {
    OVERVIEW("Overview"),
    FAVORITES("Favorites"),
    PLAYLISTS("Playlists"),
    RECENT("Recently Played"),
    ARTISTS("Artists"),
    ALBUMS("Albums"),
    GENRES("Genres"),
    LOCAL("Local Audio")
}

data class LibraryUiState(
    val stats: ListeningStats = ListeningStats(0L, 0, 0, "—"),
    val favorites: List<Song> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val recentlyPlayed: List<Song> = emptyList(),
    val localSongs: List<Song> = emptyList()
)

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val musicRepository: MusicRepository,
    private val playbackController: PlaybackController
) : ViewModel() {
    val uiState: StateFlow<LibraryUiState> = combine(
        musicRepository.observeListeningStats(),
        musicRepository.observeFavorites(),
        musicRepository.observePlaylists(),
        musicRepository.observeRecentlyPlayed(),
        musicRepository.observeLocalSongs()
    ) { stats, favorites, playlists, recent, localSongs ->
        LibraryUiState(stats, favorites, playlists, recent, localSongs)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LibraryUiState())

    fun playSong(song: Song, queue: List<Song>) {
        val rawIdx = queue.indexOfFirst { it.id == song.id }
        val targetQueue = if (rawIdx >= 0) queue else listOf(song) + queue
        val idx = if (rawIdx >= 0) rawIdx else 0
        playbackController.playQueue(targetQueue, idx)
        viewModelScope.launch {
            musicRepository.recordPlayback(song.id, song.durationMs)
        }
    }

    fun toggleFavorite(songId: Long) {
        viewModelScope.launch { musicRepository.toggleFavorite(songId) }
    }

    fun createPlaylist(name: String, description: String) {
        viewModelScope.launch { musicRepository.createPlaylist(name, description) }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch { musicRepository.deletePlaylist(playlistId) }
    }

    fun observePlaylistSongs(playlistId: Long): Flow<List<Song>> =
        musicRepository.observePlaylistSongs(playlistId)

    fun removeSongFromPlaylist(playlistId: Long, songId: Long) {
        viewModelScope.launch { musicRepository.removeSongFromPlaylist(playlistId, songId) }
    }
}

@Composable
fun LibraryScreen(
    bottomClearance: Dp = 156.dp,
    viewModel: LibraryViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    var activeTab by remember { mutableStateOf(LibrarySectionTab.OVERVIEW) }
    var showCreateForm by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var newPlaylistDesc by remember { mutableStateOf("") }
    var inspectedPlaylist by remember { mutableStateOf<Playlist?>(null) }

    val groupedByArtist = remember(state.localSongs) {
        state.localSongs.groupBy { it.artist }.entries.toList()
    }
    val groupedByAlbum = remember(state.localSongs) {
        state.localSongs.groupBy { it.album }.entries.toList()
    }
    val groupedByGenre = remember(state.localSongs) {
        state.localSongs.groupBy { it.genre }.entries.toList()
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = bottomClearance),
        verticalArrangement = Arrangement.spacedBy(20.dp)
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
                        text = "Library",
                        style = MaterialTheme.typography.headlineLarge,
                        color = Color.White
                    )
                    Text(
                        text = "Personal listening analytics, collections, and saved music",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFA1A1AA)
                    )
                }
                Spacer(Modifier.width(10.dp))
                ReSicAccentPillButton(
                    text = "New Playlist",
                    icon = Icons.Rounded.Add,
                    onClick = { showCreateForm = !showCreateForm },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }

        // Listening Statistics Card
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .adaptiveGlassCard(shape = RoundedCornerShape(24.dp), elevated = true)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Listening Statistics",
                        style = MaterialTheme.typography.titleSmall,
                        color = Color(0xFFE4E4E7)
                    )
                    Text(
                        text = "Stored locally",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFA1A1AA)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StatTile(
                        label = "Listening Time",
                        value = "${state.stats.totalMinutes} min",
                        isMono = true,
                        modifier = Modifier.weight(1f)
                    )
                    StatTile(
                        label = "Songs Played",
                        value = state.stats.totalSongsPlayed.toString(),
                        isMono = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StatTile(
                        label = "Top Artist",
                        value = state.stats.topArtist,
                        isMono = false,
                        modifier = Modifier.weight(1f)
                    )
                    StatTile(
                        label = "Unique Artists",
                        value = state.stats.uniqueArtists.toString(),
                        isMono = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Inline Create Playlist Form (matching Web)
        if (showCreateForm) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .adaptiveGlassCard(shape = RoundedCornerShape(20.dp), elevated = true)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Create Playlist",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                    DarkInputField(
                        label = "Playlist Name",
                        value = newPlaylistName,
                        onValueChange = { newPlaylistName = it },
                        placeholder = "Late Night Vinyl"
                    )
                    DarkInputField(
                        label = "Description (optional)",
                        value = newPlaylistDesc,
                        onValueChange = { newPlaylistDesc = it },
                        placeholder = "Ambient and acoustic cuts"
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ReSicGlassPillButton(
                            text = "Cancel",
                            shape = RoundedCornerShape(12.dp),
                            onClick = { showCreateForm = false },
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        ReSicAccentPillButton(
                            text = "Create Playlist",
                            shape = RoundedCornerShape(12.dp),
                            enabled = newPlaylistName.isNotBlank(),
                            onClick = {
                                val trimmed = newPlaylistName.trim()
                                if (trimmed.isNotEmpty()) {
                                    viewModel.createPlaylist(trimmed, newPlaylistDesc.trim())
                                    newPlaylistName = ""
                                    newPlaylistDesc = ""
                                    showCreateForm = false
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }

        // Segmented Section Tabs
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(LibrarySectionTab.entries) { tab ->
                    ReSicSegmentedChip(
                        label = tab.label,
                        selected = activeTab == tab,
                        onClick = { activeTab = tab }
                    )
                }
            }
        }

        // Playlists Section
        if (activeTab == LibrarySectionTab.OVERVIEW || activeTab == LibrarySectionTab.PLAYLISTS) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Playlists", style = MaterialTheme.typography.titleMedium, color = Color.White)
                    Text(
                        "${state.playlists.size} total",
                        style = MonoTextStyle.copy(fontSize = 12.sp),
                        color = Color(0xFF71717A)
                    )
                }
                Spacer(Modifier.height(10.dp))
                if (state.playlists.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No playlists yet. Tap New Playlist above to organize your music.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFA1A1AA)
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        state.playlists.forEach { pl ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
                                    .clickable { inspectedPlaylist = pl }
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color.White.copy(alpha = 0.05f))
                                        .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Rounded.QueueMusic,
                                        contentDescription = null,
                                        tint = Color(0xFFA1A1AA),
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = pl.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${pl.songCount} songs · ${pl.description.ifBlank { "Custom collection" }}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color(0xFFA1A1AA),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(onClick = { viewModel.deletePlaylist(pl.id) }) {
                                    Icon(
                                        Icons.Rounded.Delete,
                                        contentDescription = "Delete playlist",
                                        tint = Color(0xFFA1A1AA),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Favorites Section
        if (activeTab == LibrarySectionTab.OVERVIEW || activeTab == LibrarySectionTab.FAVORITES) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Favorites", style = MaterialTheme.typography.titleMedium, color = Color.White)
                    Text(
                        "${state.favorites.size} songs",
                        style = MonoTextStyle.copy(fontSize = 12.sp),
                        color = Color(0xFF71717A)
                    )
                }
                Spacer(Modifier.height(10.dp))
                if (state.favorites.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
                            .padding(20.dp)
                    ) {
                        Text(
                            text = "Tap the heart icon on any track to keep it in Favorites.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFA1A1AA)
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
                    ) {
                        state.favorites.forEachIndexed { idx, song ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.playSong(song, state.favorites) }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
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
                                        text = "${song.artist} · ${song.album} · ${TimeFormatter.formatMs(song.durationMs)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color(0xFFA1A1AA),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(onClick = { viewModel.toggleFavorite(song.id) }) {
                                    Icon(
                                        Icons.Rounded.Favorite,
                                        contentDescription = "Remove favorite",
                                        tint = Color(0xFFFB7185),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            if (idx < state.favorites.lastIndex) {
                                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                            }
                        }
                    }
                }
            }
        }

        // Recently Played Section
        if (activeTab == LibrarySectionTab.RECENT) {
            item {
                Text("Recently Played", style = MaterialTheme.typography.titleMedium, color = Color.White)
                Spacer(Modifier.height(10.dp))
                if (state.recentlyPlayed.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
                            .padding(20.dp)
                    ) {
                        Text(
                            text = "No recently played tracks yet. Play any YouTube Music song or imported local track to populate your history.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFA1A1AA)
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
                    ) {
                        state.recentlyPlayed.forEachIndexed { idx, song ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.playSong(song, state.recentlyPlayed) }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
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
                            }
                            if (idx < state.recentlyPlayed.lastIndex) {
                                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                            }
                        }
                    }
                }
            }
        }

        // Artists Tab
        if (activeTab == LibrarySectionTab.ARTISTS) {
            if (groupedByArtist.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
                            .padding(20.dp)
                    ) {
                        Text(
                            text = "No artists yet. Import local music to populate Artists.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFA1A1AA)
                        )
                    }
                }
            } else {
                items(groupedByArtist, key = { it.key }) { (artist, tracks) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
                            .clickable { viewModel.playSong(tracks.first(), tracks) }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        ArtworkImage(
                            artworkUri = tracks.first().artworkUri,
                            contentDescription = artist,
                            shape = CircleShape,
                            modifier = Modifier.size(52.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(artist, style = MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${tracks.size} tracks", style = MaterialTheme.typography.bodySmall, color = Color(0xFFA1A1AA))
                        }
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color(0xFFD4D4D8))
                    }
                }
            }
        }

        // Albums Tab
        if (activeTab == LibrarySectionTab.ALBUMS) {
            if (groupedByAlbum.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
                            .padding(20.dp)
                    ) {
                        Text(
                            text = "No albums yet. Import local audio files to organize albums here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFA1A1AA)
                        )
                    }
                }
            } else {
                items(groupedByAlbum.chunked(2)) { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        pair.forEach { (album, tracks) ->
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
                                    .clickable { viewModel.playSong(tracks.first(), tracks) }
                                    .padding(12.dp)
                            ) {
                                ArtworkImage(
                                    artworkUri = tracks.first().artworkUri,
                                    contentDescription = album,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(136.dp)
                                )
                                Spacer(Modifier.height(10.dp))
                                Text(album, style = MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${tracks.first().artist} · ${tracks.size} tracks",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFA1A1AA),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        // Genres Tab
        if (activeTab == LibrarySectionTab.GENRES) {
            if (groupedByGenre.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
                            .padding(20.dp)
                    ) {
                        Text(
                            text = "No genres indexed yet. Import local music to group by genre.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFA1A1AA)
                        )
                    }
                }
            } else {
                items(groupedByGenre, key = { it.key }) { (genre, tracks) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
                            .clickable { viewModel.playSong(tracks.first(), tracks) }
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(genre, style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${tracks.size} tracks", style = MaterialTheme.typography.bodySmall, color = Color(0xFFA1A1AA))
                        }
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color(0xFFD4D4D8))
                    }
                }
            }
        }

        // Local Audio Tab
        if (activeTab == LibrarySectionTab.LOCAL) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Local & Offline Audio", style = MaterialTheme.typography.titleMedium, color = Color.White)
                    Text(
                        "${state.localSongs.size} files",
                        style = MonoTextStyle.copy(fontSize = 12.sp),
                        color = Color(0xFF71717A)
                    )
                }
                Spacer(Modifier.height(10.dp))
                if (state.localSongs.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
                            .padding(20.dp)
                    ) {
                        Text(
                            text = "No local music imported yet. Open the Local Music tab to scan audio files on your device.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFA1A1AA)
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
                    ) {
                        state.localSongs.forEachIndexed { idx, song ->
                            val formatLabel = song.mimeType.substringAfter('/').uppercase().ifBlank { "AUDIO" }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.playSong(song, state.localSongs) }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Album, contentDescription = null, tint = Color(0xFFA1A1AA), modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(song.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${song.artist} · $formatLabel · ${song.folderPath.ifBlank { "Device Storage" }}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color(0xFFA1A1AA),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    TimeFormatter.formatMs(song.durationMs),
                                    style = MonoTextStyle.copy(fontSize = 11.sp),
                                    color = Color(0xFF71717A)
                                )
                            }
                            if (idx < state.localSongs.lastIndex) {
                                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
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

@Composable
private fun StatTile(
    label: String,
    value: String,
    isMono: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.03f))
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = Color(0xFFA1A1AA)
        )
        Text(
            text = value,
            style = if (isMono) MonoTextStyle.copy(fontSize = 20.sp, fontWeight = FontWeight.SemiBold) else MaterialTheme.typography.titleMedium,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DarkInputField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(text = label, style = MaterialTheme.typography.bodySmall, color = Color(0xFFA1A1AA))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black.copy(alpha = 0.50f))
                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            if (value.isEmpty()) {
                Text(text = placeholder, style = MaterialTheme.typography.bodyMedium, color = Color(0xFF71717A))
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                cursorBrush = SolidColor(Color.White),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
