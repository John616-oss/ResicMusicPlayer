package com.resic.music.presentation.player

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewQuilt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.resic.music.domain.model.AppSettings
import com.resic.music.domain.model.NowPlayingLayout
import com.resic.music.domain.model.Playlist
import com.resic.music.domain.model.RepeatModeSetting
import com.resic.music.domain.model.Song
import com.resic.music.domain.model.SongLyrics
import com.resic.music.domain.model.VinylSkin
import com.resic.music.domain.repository.LyricsRepository
import com.resic.music.domain.repository.MusicRepository
import com.resic.music.domain.repository.SettingsRepository
import com.resic.music.presentation.components.ArtworkImage
import com.resic.music.presentation.components.BottomTab
import com.resic.music.presentation.components.ReSicGlassPillButton
import com.resic.music.presentation.components.ReSicLogoHeader
import com.resic.music.presentation.components.ReSicSongInfoDialog
import com.resic.music.presentation.theme.MonoTextStyle
import com.resic.music.presentation.theme.ReSicThemeTokens
import com.resic.music.service.AudioOutputManager
import com.resic.music.service.AudioOutputUiState
import com.resic.music.service.PlaybackController
import com.resic.music.service.PlaybackUiState
import com.resic.music.service.YouTubePlayerCommand
import com.resic.music.service.isYouTubeUri
import com.resic.music.utils.ArtworkColorExtractor
import com.resic.music.utils.ArtworkPalette
import com.resic.music.utils.LrcParser
import com.resic.music.utils.TimeFormatter
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private val NeonPink = Color(0xFFFF2E93)
private val NeonPinkSoft = Color(0xFFFF5CB8)
private val NeonPinkText = Color(0xFFFF6EC7)
private val NeonPinkInk = Color(0xFFFFFFFF)
private val NeonGlassBg = Color(0x2BFF2E93)
private val NeonGlassBorder = Color(0x66FF5CB8)
private val GlassSurface = Color(0xFF140A20).copy(alpha = 0.56f)
private val GlassBorder = Color.White.copy(alpha = 0.14f)

@HiltViewModel
class PlayerViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val playbackController: PlaybackController,
    private val settingsRepository: SettingsRepository,
    private val musicRepository: MusicRepository,
    private val lyricsRepository: LyricsRepository,
    private val audioOutputManager: AudioOutputManager
) : ViewModel() {
    val playbackState: StateFlow<PlaybackUiState> = playbackController.state
    val youTubeCommands: SharedFlow<YouTubePlayerCommand> = playbackController.youTubeCommands
    val audioOutputState: StateFlow<AudioOutputUiState> = audioOutputManager.state
    val settings = settingsRepository.observeSettings()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())
    val favoriteIds = musicRepository.observeFavoriteIds()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())
    val playlists: StateFlow<List<Playlist>> = musicRepository.observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _lyrics = MutableStateFlow<SongLyrics?>(null)
    val lyrics: StateFlow<SongLyrics?> = _lyrics.asStateFlow()

    private val _lyricsLoading = MutableStateFlow(false)
    val lyricsLoading: StateFlow<Boolean> = _lyricsLoading.asStateFlow()

    private val _palette = MutableStateFlow(ArtworkColorExtractor.fallbackFor("resic"))
    val palette: StateFlow<ArtworkPalette> = _palette.asStateFlow()

    init {
        viewModelScope.launch {
            playbackState
                .map { it.currentSong }
                .distinctUntilChangedBy { it?.contentUri }
                .collectLatest { song ->
                    if (song == null) {
                        _lyrics.value = null
                        _lyricsLoading.value = false
                        _palette.value = ArtworkColorExtractor.fallbackFor("resic")
                    } else {
                        _palette.value = ArtworkColorExtractor.fallbackFor("${song.title} ${song.artist}")
                        launch {
                            _palette.value = ArtworkColorExtractor.extract(
                                context = appContext,
                                artworkUri = song.artworkUri,
                                seed = "${song.title} ${song.artist}"
                            )
                        }
                        fetchLyrics(song, forceRefresh = false)
                    }
                }
        }
    }

    private suspend fun fetchLyrics(song: Song, forceRefresh: Boolean) {
        _lyricsLoading.value = true
        _lyrics.value = runCatching {
            lyricsRepository.getLyricsForSong(song, forceRefresh = forceRefresh)
        }.getOrNull()
        _lyricsLoading.value = false
    }

    fun retryLyrics() {
        val song = playbackState.value.currentSong ?: return
        viewModelScope.launch {
            fetchLyrics(song, forceRefresh = true)
        }
    }

    fun refreshAudioDevices() = audioOutputManager.refresh()
    fun openSystemAudioSwitcher() = audioOutputManager.openSystemAudioSwitcher()

    fun togglePlayPause() = playbackController.togglePlayPause()
    fun next() = playbackController.next()
    fun previous() = playbackController.previous()
    fun seekTo(ms: Long) = playbackController.seekTo(ms)
    fun toggleShuffle() = playbackController.toggleShuffle()
    fun cycleRepeat() = playbackController.cycleRepeat()

    fun playAtIndex(index: Int) {
        val queue = playbackState.value.queue
        if (index in queue.indices) {
            playbackController.playQueue(queue, index)
        }
    }

    fun toggleFavorite(songId: Long) {
        viewModelScope.launch { musicRepository.toggleFavorite(songId) }
    }

    fun addToPlaylist(playlistId: Long, songId: Long) {
        viewModelScope.launch { musicRepository.addSongToPlaylist(playlistId, songId) }
    }

    fun applyLayout(layout: NowPlayingLayout) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(nowPlayingLayout = layout) }
        }
    }

    fun applyVinylSkin(skin: VinylSkin) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(vinylSkin = skin) }
        }
    }

    fun onYouTubeStateChanged(videoId: String, ytStateCode: Int) =
        playbackController.onYouTubeStateChanged(videoId, ytStateCode)

    fun onYouTubeProgress(videoId: String, positionMs: Long, durationMs: Long) =
        playbackController.onYouTubeProgress(videoId, positionMs, durationMs)

    fun onYouTubeError(videoId: String) =
        playbackController.onYouTubeError(videoId)

    fun retryCurrentStream() = playbackController.togglePlayPause()
    fun dismissPlaybackError() = playbackController.dismissPlaybackError()

    fun pauseFromAudioFocus() =
        playbackController.pauseIfYouTube()
}

@Composable
fun NowPlayingScreen(
    activeTab: BottomTab = BottomTab.HOME,
    onClose: () -> Unit,
    onNavigateTab: (BottomTab) -> Unit = { onClose() },
    onOpenEqualizer: () -> Unit = {},
    viewModel: PlayerViewModel = hiltViewModel()
) {
    val playback by viewModel.playbackState.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val favoriteIds by viewModel.favoriteIds.collectAsState()
    val playlists by viewModel.playlists.collectAsState()
    val lyrics by viewModel.lyrics.collectAsState()
    val lyricsLoading by viewModel.lyricsLoading.collectAsState()
    val palette by viewModel.palette.collectAsState()
    val audioOutput by viewModel.audioOutputState.collectAsState()
    val song = playback.currentSong ?: return

    LaunchedEffect(Unit) {
        viewModel.refreshAudioDevices()
    }

    val isFavorite = song.id in favoriteIds
    val layout = settings.nowPlayingLayout
    val usesSideRail = layout == NowPlayingLayout.CLASSIC
    val showInlineLyricStrip = layout == NowPlayingLayout.CLASSIC ||
        layout == NowPlayingLayout.VINYL ||
        layout == NowPlayingLayout.CASSETTE

    val animatedPrimaryBg by animateColorAsState(
        targetValue = palette.primary,
        animationSpec = tween(durationMillis = if (settings.animationsEnabled) 650 else 0),
        label = "primaryBg"
    )
    val animatedSecondaryBg by animateColorAsState(
        targetValue = palette.secondary,
        animationSpec = tween(durationMillis = if (settings.animationsEnabled) 650 else 0),
        label = "secondaryBg"
    )

    val activeLyricIndex = remember(lyrics, playback.positionMs) {
        val synced = lyrics?.syncedLines.orEmpty()
        if (synced.isEmpty()) -1 else LrcParser.findActiveIndex(synced, playback.positionMs)
    }

    val inlineLyricPreview = remember(lyricsLoading, lyrics, activeLyricIndex) {
        when {
            lyricsLoading -> "Syncing lyrics..."
            lyrics == null -> "Tap to open lyrics"
            lyrics!!.syncedLines.isNotEmpty() -> {
                lyrics!!.syncedLines.getOrNull(activeLyricIndex)?.text
                    ?: lyrics!!.syncedLines.first().text
            }
            lyrics!!.instrumental -> "Instrumental track"
            !lyrics!!.plainLyrics.isNullOrBlank() -> {
                lyrics!!.plainLyrics!!.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }
                    ?: "View synchronized lyrics"
            }
            else -> "Lyrics unavailable for this track"
        }
    }

    val sourceLabel = remember(song) {
        when {
            song.isAudius -> "Audius · Full Stream"
            song.isJamendo -> "Jamendo · ${song.licenseName ?: song.playbackTier.label}"
            song.isYouTubeUri() -> "YouTube Music · Streaming"
            else -> {
                val fmt = song.mimeType.substringAfter('/').uppercase().ifBlank { "AUDIO" }
                "Local Device · $fmt"
            }
        }
    }

    val outputButtonLabel = remember(audioOutput.activeDeviceName) {
        if (audioOutput.activeDeviceName.equals("This Device", ignoreCase = true) ||
            audioOutput.activeDeviceName.equals("This Phone", ignoreCase = true)
        ) {
            "Playing on This Device"
        } else {
            "Playing on ${audioOutput.activeDeviceName}"
        }
    }

    var showLayoutDialog by remember { mutableStateOf(false) }
    var showQueueDialog by remember { mutableStateOf(false) }
    var showMoreDialog by remember { mutableStateOf(false) }
    var showSongInfo by remember { mutableStateOf(false) }
    var showLyricsDialog by remember { mutableStateOf(false) }
    var showOutputDialog by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF040208))
    ) {
        // Full-Screen Dynamic / Artwork Atmospheric Backdrop (Moon, Cityscape, Sakura, Blurred Art)
        CinematicDynamicBackdrop(
            artworkUri = song.artworkUri,
            primaryColor = animatedPrimaryBg,
            secondaryColor = animatedSecondaryBg,
            layout = layout,
            dynamicArtworkBackground = settings.dynamicArtworkBackground,
            animationsEnabled = settings.animationsEnabled
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Transparent Floating Header with ReSic Logo, App Name, Minimize, Appearance & More
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ScaleGlassCircleButton(
                        size = 42.dp,
                        background = GlassSurface,
                        border = GlassBorder,
                        onClick = onClose
                    ) {
                        Icon(
                            Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Minimize player",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    ReSicLogoHeader()
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .heightIn(min = 42.dp)
                            .clip(CircleShape)
                            .background(GlassSurface)
                            .border(1.dp, GlassBorder, CircleShape)
                            .clickable { showLayoutDialog = true }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Rounded.ViewQuilt,
                            contentDescription = "Appearance mode",
                            tint = NeonPinkText,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = when (layout) {
                                NowPlayingLayout.CLASSIC -> "Classic"
                                NowPlayingLayout.VINYL -> "Vinyl"
                                NowPlayingLayout.CASSETTE -> "Cassette"
                                NowPlayingLayout.MINIMAL -> "Minimal"
                                NowPlayingLayout.FULLSCREEN -> "Dynamic"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White
                        )
                    }
                    ScaleGlassCircleButton(
                        size = 42.dp,
                        background = GlassSurface,
                        border = GlassBorder,
                        onClick = { showMoreDialog = true }
                    ) {
                        Icon(
                            Icons.Rounded.MoreHoriz,
                            contentDescription = "More options",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // Center Stage: Mode 01 Classic Immersion, Mode 02 Vinyl Play, Mode 03 Full-Screen Dynamic
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                val railReserve = 66.dp
                val artSize = min(
                    if (usesSideRail) (maxWidth - railReserve).coerceAtLeast(160.dp) else maxWidth,
                    (maxHeight - 24.dp).coerceAtLeast(160.dp)
                ).coerceAtMost(300.dp)
                val turntableWidth = min(maxWidth, (maxHeight * 1.04f)).coerceAtMost(326.dp)

                AnimatedContent(
                    targetState = Pair(song.id, layout),
                    transitionSpec = {
                        fadeIn(tween(if (settings.animationsEnabled) 280 else 0)) togetherWith
                            fadeOut(tween(if (settings.animationsEnabled) 200 else 0))
                    },
                    label = "stageTransition"
                ) { _ ->
                    when (layout) {
                        // MODE 01 – CLASSIC IMMERSION
                        NowPlayingLayout.CLASSIC -> {
                            Row(
                                modifier = Modifier.fillMaxSize(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    AlbumArtWithReflection(
                                        artworkUri = song.artworkUri,
                                        album = song.album,
                                        artSize = artSize,
                                        glowColor = animatedPrimaryBg
                                    )
                                }
                                VerticalGlassControlRail(
                                    isPlaying = playback.isPlaying,
                                    isFavorite = isFavorite,
                                    onToggleFavorite = { viewModel.toggleFavorite(song.id) },
                                    onPrev = viewModel::previous,
                                    onTogglePlay = viewModel::togglePlayPause,
                                    onNext = viewModel::next
                                )
                            }
                        }

                        // MODE 02 – VINYL PLAY (Centered Audiophile Turntable Plinth)
                        NowPlayingLayout.VINYL -> {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                TurntableDeck(
                                    artworkUri = song.artworkUri,
                                    isPlaying = playback.isPlaying && settings.animationsEnabled,
                                    tonearmEngaged = playback.isPlaying,
                                    animationsEnabled = settings.animationsEnabled,
                                    vinylSkin = settings.vinylSkin,
                                    glowColor = animatedPrimaryBg,
                                    secondaryGlowColor = animatedSecondaryBg,
                                    deckWidth = turntableWidth
                                )
                            }
                        }

                        // MODE 03 – RETRO CASSETTE DECK
                        NowPlayingLayout.CASSETTE -> {
                            val progress = if (playback.durationMs > 0L) {
                                (playback.positionMs.toFloat() / playback.durationMs.toFloat()).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                RetroCassetteDeck(
                                    song = song,
                                    isPlaying = playback.isPlaying && settings.animationsEnabled,
                                    progress = progress,
                                    glowColor = animatedPrimaryBg
                                )
                            }
                        }

                        // MODE 04 – MINIMAL FOCUS
                        NowPlayingLayout.MINIMAL -> {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                MinimalFocusStage(
                                    song = song,
                                    artSize = artSize,
                                    sourceLabel = sourceLabel
                                )
                            }
                        }

                        // MODE 03 – FULL-SCREEN DYNAMIC
                        // Compact Artwork Pill + Floating Glassmorphism Lyrics Panel with Live Visualizer
                        NowPlayingLayout.FULLSCREEN -> {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                // Compact Album Art Badge + Visualizer Status Row
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(20.dp))
                                        .background(GlassSurface)
                                        .border(1.dp, GlassBorder, RoundedCornerShape(20.dp))
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    ArtworkImage(
                                        artworkUri = song.artworkUri,
                                        contentDescription = song.album,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .size(54.dp)
                                            .shadow(14.dp, RoundedCornerShape(12.dp), ambientColor = NeonPink, spotColor = NeonPink)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = song.album,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = sourceLabel,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = NeonPinkText.copy(alpha = 0.90f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    AudioReactiveVisualizer(
                                        isPlaying = playback.isPlaying,
                                        animationsEnabled = settings.animationsEnabled
                                    )
                                }

                                // Floating Glassmorphism Synchronized Lyrics Panel
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f)
                                        .clip(RoundedCornerShape(26.dp))
                                        .background(Color(0xFF12071F).copy(alpha = 0.56f))
                                        .border(1.dp, NeonGlassBorder.copy(alpha = 0.35f), RoundedCornerShape(26.dp))
                                        .padding(horizontal = 16.dp, vertical = 12.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                Icons.Rounded.FormatQuote,
                                                contentDescription = null,
                                                tint = NeonPinkText,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = "Synchronized Lyrics",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = Color(0xFFF5D0FE)
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                            IconButton(
                                                onClick = viewModel::retryLyrics,
                                                modifier = Modifier.size(34.dp)
                                            ) {
                                                Icon(
                                                    Icons.Rounded.Refresh,
                                                    contentDescription = "Refresh lyrics",
                                                    tint = Color(0xFFD4D4D8),
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                            IconButton(
                                                onClick = { showLyricsDialog = true },
                                                modifier = Modifier.size(34.dp)
                                            ) {
                                                Icon(
                                                    Icons.Rounded.OpenInFull,
                                                    contentDescription = "Expand lyrics",
                                                    tint = NeonPinkText,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }

                                    HorizontalDivider(
                                        color = Color.White.copy(alpha = 0.08f),
                                        modifier = Modifier.padding(vertical = 6.dp)
                                    )

                                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                        LyricsStageContent(
                                            lyrics = lyrics,
                                            loading = lyricsLoading,
                                            activeIndex = activeLyricIndex,
                                            animateScroll = settings.animationsEnabled,
                                            onSeekMs = viewModel::seekTo,
                                            onRetry = viewModel::retryLyrics
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Lower Section: Song Info, Optional Classic/Vinyl Lyrics Strip, Progress, 5 Controls, Audio Output & Floating Nav
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Song Title (White), Artist Name (Neon Pink), Music Source Indicator, Favorite & More
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = song.title,
                            style = MaterialTheme.typography.headlineMedium,
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = song.artist,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = NeonPinkText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "$sourceLabel · ${song.album}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFC4B5FD).copy(alpha = 0.80f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (!usesSideRail) {
                        Spacer(Modifier.width(10.dp))
                        ScaleGlassCircleButton(
                            size = 44.dp,
                            background = if (isFavorite) NeonGlassBg else GlassSurface,
                            border = if (isFavorite) NeonGlassBorder else GlassBorder,
                            onClick = { viewModel.toggleFavorite(song.id) }
                        ) {
                            Icon(
                                imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = "Favorite",
                                tint = if (isFavorite) NeonPinkText else Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                playback.playbackError?.let { errMsg ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0x33EF4444))
                            .border(1.dp, Color(0x66F87171), RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = errMsg,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFFEE2E2),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "Retry",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { viewModel.retryCurrentStream() }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        )
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Dismiss error",
                            tint = Color(0xFFFCA5A5),
                            modifier = Modifier
                                .size(18.dp)
                                .clickable { viewModel.dismissPlaybackError() }
                        )
                    }
                }

                // Classic & Vinyl modes show compact synced lyric preview bar above progress
                if (showInlineLyricStrip) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 42.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(GlassSurface)
                            .border(1.dp, GlassBorder, RoundedCornerShape(16.dp))
                            .clickable { showLyricsDialog = true }
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FormatQuote,
                            contentDescription = "Lyrics",
                            tint = if (activeLyricIndex >= 0) NeonPinkText else Color(0xFFA1A1AA),
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = inlineLyricPreview,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = if (activeLyricIndex >= 0) Color(0xFFFFE4F3) else Color(0xFFD4D4D8),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        AudioReactiveVisualizer(
                            isPlaying = playback.isPlaying,
                            animationsEnabled = settings.animationsEnabled
                        )
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = "Open full lyrics",
                            tint = NeonPinkText,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // Seekable Progress Bar + Current & Total Timestamps
                Column {
                    val totalMs = playback.durationMs.coerceAtLeast(1L)
                    Slider(
                        value = (playback.positionMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f),
                        onValueChange = { frac -> viewModel.seekTo((frac * totalMs).toLong()) },
                        colors = SliderDefaults.colors(
                            thumbColor = NeonPinkSoft,
                            activeTrackColor = NeonPink,
                            inactiveTrackColor = Color.White.copy(alpha = 0.18f)
                        ),
                        modifier = Modifier.height(24.dp)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = TimeFormatter.formatMs(playback.positionMs),
                            style = MonoTextStyle.copy(fontSize = 11.sp),
                            color = Color(0xFFD4D4D8)
                        )
                        if (usesSideRail) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(if (playback.shuffleEnabled) NeonGlassBg else Color.Transparent)
                                        .clickable(onClick = viewModel::toggleShuffle),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Rounded.Shuffle,
                                        contentDescription = "Shuffle",
                                        tint = if (playback.shuffleEnabled) NeonPinkText else Color(0xFFA1A1AA),
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (playback.repeatMode != RepeatModeSetting.OFF) NeonGlassBg
                                            else Color.Transparent
                                        )
                                        .clickable(onClick = viewModel::cycleRepeat),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        if (playback.repeatMode == RepeatModeSetting.ONE) Icons.Rounded.RepeatOne
                                        else Icons.Rounded.Repeat,
                                        contentDescription = "Repeat",
                                        tint = if (playback.repeatMode != RepeatModeSetting.OFF) NeonPinkText else Color(0xFFA1A1AA),
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                            }
                        }
                        Text(
                            text = TimeFormatter.formatMs(playback.durationMs),
                            style = MonoTextStyle.copy(fontSize = 11.sp),
                            color = Color(0xFFD4D4D8)
                        )
                    }
                }

                // 5 Circular Glass Playback Controls (Shuffle · Previous · Glowing Play/Pause · Next · Repeat)
                if (!usesSideRail) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ScaleGlassCircleButton(
                            size = 44.dp,
                            background = if (playback.shuffleEnabled) NeonGlassBg else GlassSurface,
                            border = if (playback.shuffleEnabled) NeonGlassBorder else GlassBorder,
                            onClick = viewModel::toggleShuffle
                        ) {
                            Icon(
                                Icons.Rounded.Shuffle,
                                contentDescription = "Shuffle",
                                tint = if (playback.shuffleEnabled) NeonPinkText else Color(0xFFD4D4D8),
                                modifier = Modifier.size(19.dp)
                            )
                        }

                        ScaleGlassCircleButton(
                            size = 48.dp,
                            background = GlassSurface,
                            border = GlassBorder,
                            onClick = viewModel::previous
                        ) {
                            Icon(
                                Icons.Rounded.SkipPrevious,
                                contentDescription = "Previous",
                                tint = NeonPinkText,
                                modifier = Modifier.size(26.dp)
                            )
                        }

                        Box(
                            modifier = Modifier
                                .shadow(
                                    elevation = if (playback.isPlaying) 20.dp else 10.dp,
                                    shape = CircleShape,
                                    ambientColor = NeonPink,
                                    spotColor = NeonPink
                                )
                        ) {
                            ScaleGlassCircleButton(
                                size = 64.dp,
                                background = NeonPink,
                                border = NeonPinkSoft,
                                onClick = viewModel::togglePlayPause
                            ) {
                                Icon(
                                    if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (playback.isPlaying) "Pause" else "Play",
                                    tint = NeonPinkInk,
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                        }

                        ScaleGlassCircleButton(
                            size = 48.dp,
                            background = GlassSurface,
                            border = GlassBorder,
                            onClick = viewModel::next
                        ) {
                            Icon(
                                Icons.Rounded.SkipNext,
                                contentDescription = "Next",
                                tint = NeonPinkText,
                                modifier = Modifier.size(26.dp)
                            )
                        }

                        ScaleGlassCircleButton(
                            size = 44.dp,
                            background = if (playback.repeatMode != RepeatModeSetting.OFF) NeonGlassBg else GlassSurface,
                            border = if (playback.repeatMode != RepeatModeSetting.OFF) NeonGlassBorder else GlassBorder,
                            onClick = viewModel::cycleRepeat
                        ) {
                            Icon(
                                if (playback.repeatMode == RepeatModeSetting.ONE) Icons.Rounded.RepeatOne
                                else Icons.Rounded.Repeat,
                                contentDescription = "Repeat",
                                tint = if (playback.repeatMode != RepeatModeSetting.OFF) NeonPinkText else Color(0xFFD4D4D8),
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }

                // Compact Centered Audio Output Button (NO bottom volume slider!)
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        modifier = Modifier
                            .heightIn(min = 38.dp)
                            .clip(CircleShape)
                            .background(GlassSurface)
                            .border(
                                1.dp,
                                if (audioOutput.devices.any { it.isExternal }) NeonGlassBorder else GlassBorder,
                                CircleShape
                            )
                            .clickable {
                                viewModel.refreshAudioDevices()
                                showOutputDialog = true
                            }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Icon(
                            imageVector = if (audioOutput.devices.any { it.isExternal }) Icons.Rounded.Headphones else Icons.Rounded.Speaker,
                            contentDescription = null,
                            tint = NeonPinkText,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = outputButtonLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Floating Glass Bottom Navigation Bar (Home · Playlists · Library · Search)
                FloatingPlayerBottomNav(
                    activeTab = activeTab,
                    onHome = { onNavigateTab(BottomTab.HOME) },
                    onPlaylists = { onNavigateTab(BottomTab.LIBRARY) },
                    onLibrary = { onNavigateTab(BottomTab.LOCAL) },
                    onSearch = { onNavigateTab(BottomTab.SEARCH) }
                )
            }
        }
    }

    // Dedicated Full Synchronized Lyrics Modal
    if (showLyricsDialog) {
        Dialog(
            onDismissRequest = { showLyricsDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 420.dp, max = 640.dp)
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(Color(0xFF0C0514))
                    .border(1.dp, GlassBorder, RoundedCornerShape(28.dp))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ArtworkImage(
                            artworkUri = song.artworkUri,
                            contentDescription = song.album,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.size(44.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = song.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = when {
                                    lyrics?.syncedLines?.isNotEmpty() == true -> "${song.artist} · Tap any line to seek"
                                    !lyrics?.plainLyrics.isNullOrBlank() -> "${song.artist} · Lyrics"
                                    else -> song.artist
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = NeonPinkText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(onClick = viewModel::retryLyrics, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Reload lyrics", tint = Color(0xFFD4D4D8))
                        }
                        IconButton(onClick = { showLyricsDialog = false }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close lyrics", tint = Color(0xFFD4D4D8))
                        }
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.10f))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 20.dp, vertical = 16.dp)
                ) {
                    LyricsStageContent(
                        lyrics = lyrics,
                        loading = lyricsLoading,
                        activeIndex = activeLyricIndex,
                        animateScroll = settings.animationsEnabled,
                        onSeekMs = viewModel::seekTo,
                        onRetry = viewModel::retryLyrics
                    )
                }
            }
        }
    }

    // Real Connected Audio Output Devices Dialog
    if (showOutputDialog) {
        Dialog(onDismissRequest = { showOutputDialog = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xFF0C0514))
                    .border(1.dp, GlassBorder, RoundedCornerShape(24.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Headphones, contentDescription = null, tint = NeonPinkText, modifier = Modifier.size(20.dp))
                        Text("Audio Output", style = MaterialTheme.typography.titleMedium, color = Color.White)
                    }
                    IconButton(onClick = { showOutputDialog = false }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color(0xFFD4D4D8))
                    }
                }

                audioOutput.devices.forEach { dev ->
                    val isActive = dev.name == audioOutput.activeDeviceName
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isActive) NeonGlassBg else Color.White.copy(alpha = 0.04f))
                            .border(
                                1.dp,
                                if (isActive) NeonGlassBorder else Color.White.copy(alpha = 0.10f),
                                RoundedCornerShape(14.dp)
                            )
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                if (dev.isExternal) Icons.Rounded.Headphones else Icons.Rounded.Speaker,
                                contentDescription = null,
                                tint = if (isActive) NeonPinkText else Color(0xFFA1A1AA),
                                modifier = Modifier.size(18.dp)
                            )
                            Column {
                                Text(dev.name, style = MaterialTheme.typography.bodyMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(dev.typeLabel, style = MaterialTheme.typography.labelSmall, color = Color(0xFFA1A1AA))
                            }
                        }
                        if (isActive) {
                            Icon(Icons.Rounded.Check, contentDescription = "Active", tint = NeonPinkText, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.10f))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(NeonPink)
                        .clickable {
                            showOutputDialog = false
                            viewModel.openSystemAudioSwitcher()
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Rounded.Cast, contentDescription = null, tint = NeonPinkInk, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Switch System Output", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = NeonPinkInk)
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(GlassSurface)
                        .border(1.dp, GlassBorder, RoundedCornerShape(14.dp))
                        .clickable {
                            showOutputDialog = false
                            onOpenEqualizer()
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Rounded.Tune, contentDescription = null, tint = NeonPinkText, modifier = Modifier.size(18.dp))
                        Text("Open 5-Band Equalizer", style = MaterialTheme.typography.bodyMedium, color = Color.White)
                    }
                    Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = Color(0xFFA1A1AA), modifier = Modifier.size(18.dp))
                }
            }
        }
    }

    // 5-Mode Appearance Selector Dialog
    if (showLayoutDialog) {
        var selected by remember { mutableStateOf(settings.nowPlayingLayout) }
        var selectedSkin by remember { mutableStateOf(settings.vinylSkin) }
        Dialog(
            onDismissRequest = { showLayoutDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            @OptIn(ExperimentalLayoutApi::class)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 620.dp)
                    .padding(horizontal = 16.dp)
                    .clip(ReSicThemeTokens.shapes.cardShape)
                    .background(Color(0xFF0C0514))
                    .border(1.dp, GlassBorder, ReSicThemeTokens.shapes.cardShape)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Player Appearance",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White
                        )
                        Text(
                            text = "Switch modes smoothly without interrupting playback",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFA1A1AA)
                        )
                    }
                    IconButton(onClick = { showLayoutDialog = false }, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color(0xFFD4D4D8))
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val options = listOf(
                        Triple(NowPlayingLayout.CLASSIC, "Classic Immersion", "Art & rail"),
                        Triple(NowPlayingLayout.VINYL, "Vinyl Play", "Plinth & tonearm"),
                        Triple(NowPlayingLayout.CASSETTE, "Retro Cassette", "Tape reels & deck"),
                        Triple(NowPlayingLayout.MINIMAL, "Minimal Focus", "Quiet matte cover"),
                        Triple(NowPlayingLayout.FULLSCREEN, "Full-Screen Dynamic", "Lyrics & city")
                    )
                    options.chunked(2).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            rowItems.forEach { (itemLayout, title, desc) ->
                                val isSel = selected == itemLayout
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(if (isSel) NeonGlassBg else Color.White.copy(alpha = 0.03f))
                                        .border(
                                            1.dp,
                                            if (isSel) NeonGlassBorder else Color.White.copy(alpha = 0.10f),
                                            RoundedCornerShape(16.dp)
                                        )
                                        .clickable { selected = itemLayout }
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(72.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(Color(0xFF06020B))
                                            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(10.dp))
                                            .padding(6.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        when (itemLayout) {
                                            NowPlayingLayout.CLASSIC -> {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                                        ArtworkImage(
                                                            artworkUri = song.artworkUri,
                                                            contentDescription = "",
                                                            shape = RoundedCornerShape(6.dp),
                                                            modifier = Modifier.size(34.dp)
                                                        )
                                                    }
                                                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                        Box(Modifier.size(7.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.25f)))
                                                        Box(Modifier.size(7.dp).clip(CircleShape).background(NeonPink))
                                                        Box(Modifier.size(7.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.25f)))
                                                    }
                                                }
                                            }
                                            NowPlayingLayout.VINYL -> {
                                                Column(
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(48.dp, 40.dp)
                                                            .clip(RoundedCornerShape(9.dp))
                                                            .background(Color(0xFF140B1F))
                                                            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(9.dp))
                                                            .padding(4.dp),
                                                        contentAlignment = Alignment.CenterStart
                                                    ) {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(30.dp)
                                                                .clip(CircleShape)
                                                                .background(Color(0xFF09080C))
                                                                .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape),
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            ArtworkImage(
                                                                artworkUri = song.artworkUri,
                                                                contentDescription = "",
                                                                shape = CircleShape,
                                                                modifier = Modifier.size(13.dp)
                                                            )
                                                        }
                                                    }
                                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                                        Box(Modifier.size(5.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.45f)))
                                                        Box(Modifier.size(8.dp).clip(CircleShape).background(NeonPink))
                                                        Box(Modifier.size(5.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.45f)))
                                                    }
                                                }
                                            }
                                            NowPlayingLayout.CASSETTE -> {
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxWidth(0.84f)
                                                        .height(46.dp)
                                                        .clip(RoundedCornerShape(7.dp))
                                                        .background(Color(0xFF1E1B24))
                                                        .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(7.dp))
                                                        .padding(5.dp),
                                                    verticalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .height(10.dp)
                                                            .clip(RoundedCornerShape(3.dp))
                                                            .background(Color(0xFFE4E4E7).copy(alpha = 0.85f))
                                                    )
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceEvenly
                                                    ) {
                                                        Box(Modifier.size(12.dp).clip(CircleShape).background(Color(0xFF09090B)).border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape))
                                                        Box(Modifier.size(12.dp).clip(CircleShape).background(Color(0xFF09090B)).border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape))
                                                    }
                                                }
                                            }
                                            NowPlayingLayout.MINIMAL -> {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .background(Color(0xFF09090B)),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    ArtworkImage(
                                                        artworkUri = song.artworkUri,
                                                        contentDescription = "",
                                                        shape = RoundedCornerShape(8.dp),
                                                        modifier = Modifier.size(38.dp)
                                                    )
                                                }
                                            }
                                            NowPlayingLayout.FULLSCREEN -> {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .background(
                                                            Brush.verticalGradient(
                                                                listOf(Color(0xFF421048), Color(0xFF0A0314))
                                                            )
                                                        ),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Column(
                                                        horizontalAlignment = Alignment.CenterHorizontally,
                                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                                    ) {
                                                        Box(
                                                            modifier = Modifier
                                                                .fillMaxWidth(0.75f)
                                                                .height(24.dp)
                                                                .clip(RoundedCornerShape(6.dp))
                                                                .background(Color.White.copy(alpha = 0.14f))
                                                                .border(1.dp, NeonGlassBorder, RoundedCornerShape(6.dp))
                                                        )
                                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                                            Box(Modifier.size(6.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.7f)))
                                                            Box(Modifier.size(10.dp).clip(CircleShape).background(NeonPink))
                                                            Box(Modifier.size(6.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.7f)))
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    Text(title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(desc, style = MaterialTheme.typography.labelSmall, color = Color(0xFFA1A1AA), maxLines = 1)
                                }
                            }
                            if (rowItems.size == 1) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }

                    if (selected == NowPlayingLayout.VINYL) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = 0.04f))
                                .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Vinyl Disc Skin", style = MaterialTheme.typography.labelMedium, color = Color(0xFFE4E4E7))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                VinylSkin.entries.forEach { skin ->
                                    val skinSel = selectedSkin == skin
                                    Box(
                                        modifier = Modifier
                                            .heightIn(min = 38.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (skinSel) NeonPink else Color.White.copy(alpha = 0.06f))
                                            .border(
                                                1.dp,
                                                if (skinSel) NeonPinkSoft else Color.White.copy(alpha = 0.12f),
                                                RoundedCornerShape(10.dp)
                                            )
                                            .clickable { selectedSkin = skin }
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = skin.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (skinSel) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (skinSel) NeonPinkInk else Color(0xFFD4D4D8)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    ReSicGlassPillButton(
                        text = "Cancel",
                        shape = RoundedCornerShape(12.dp),
                        onClick = { showLayoutDialog = false },
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(NeonPink)
                            .clickable {
                                viewModel.applyLayout(selected)
                                viewModel.applyVinylSkin(selectedSkin)
                                showLayoutDialog = false
                            }
                            .padding(horizontal = 18.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Apply", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = NeonPinkInk)
                    }
                }
            }
        }
    }

    // Queue Modal
    if (showQueueDialog) {
        Dialog(
            onDismissRequest = { showQueueDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xFF0C0514))
                    .border(1.dp, GlassBorder, RoundedCornerShape(24.dp))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Up Next · ${playback.queue.size} songs",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                    IconButton(onClick = { showQueueDialog = false }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close queue", tint = Color(0xFFD4D4D8))
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.10f))
                LazyColumn(modifier = Modifier.heightIn(max = 380.dp)) {
                    itemsIndexed(playback.queue) { idx, qSong ->
                        val active = idx == playback.currentIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (active) NeonGlassBg else Color.Transparent)
                                .clickable {
                                    viewModel.playAtIndex(idx)
                                    showQueueDialog = false
                                }
                                .padding(horizontal = 18.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ArtworkImage(
                                artworkUri = qSong.artworkUri,
                                contentDescription = qSong.album,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.size(40.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = qSong.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = if (active) NeonPinkText else Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = qSong.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFA1A1AA),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    }
                }
            }
        }
    }

    // Track & Navigation More Options Modal
    if (showMoreDialog) {
        Dialog(onDismissRequest = { showMoreDialog = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xFF0C0514))
                    .border(1.dp, GlassBorder, RoundedCornerShape(24.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("More Options", style = MaterialTheme.typography.titleMedium, color = Color.White)
                    IconButton(onClick = { showMoreDialog = false }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color(0xFFD4D4D8))
                    }
                }
                MoreActionRow(
                    icon = Icons.Rounded.QueueMusic,
                    label = "Up Next Queue (${playback.queue.size})",
                    onClick = {
                        showMoreDialog = false
                        showQueueDialog = true
                    }
                )
                MoreActionRow(
                    icon = Icons.Rounded.Info,
                    label = "Audio File Information",
                    onClick = {
                        showMoreDialog = false
                        showSongInfo = true
                    }
                )
                MoreActionRow(
                    icon = Icons.Rounded.Tune,
                    label = "Equalizer & Audio DSP",
                    onClick = {
                        showMoreDialog = false
                        onOpenEqualizer()
                    }
                )
                if (playlists.isNotEmpty()) {
                    HorizontalDivider(color = Color.White.copy(alpha = 0.10f))
                    Text("Add to Playlist", style = MaterialTheme.typography.labelMedium, color = Color(0xFFA1A1AA))
                    playlists.forEach { pl ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    viewModel.addToPlaylist(pl.id, song.id)
                                    showMoreDialog = false
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, tint = NeonPinkText, modifier = Modifier.size(16.dp))
                            Text(pl.name, style = MaterialTheme.typography.bodyMedium, color = Color(0xFFE4E4E7))
                        }
                    }
                }
            }
        }
    }

    if (showSongInfo) {
        ReSicSongInfoDialog(song = song, onClose = { showSongInfo = false })
    }
}

@Composable
private fun MoreActionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(icon, contentDescription = null, tint = NeonPinkText, modifier = Modifier.size(18.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Color.White)
    }
}

@Composable
private fun FloatingPlayerBottomNav(
    activeTab: BottomTab,
    onHome: () -> Unit,
    onPlaylists: () -> Unit,
    onLibrary: () -> Unit,
    onSearch: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(Color(0xFF0E0618).copy(alpha = 0.84f))
            .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val items = listOf(
            Triple("Home", Icons.Rounded.Home, activeTab == BottomTab.HOME) to onHome,
            Triple("Playlists", Icons.Rounded.QueueMusic, activeTab == BottomTab.LIBRARY) to onPlaylists,
            Triple("Library", Icons.Rounded.LibraryMusic, activeTab == BottomTab.LOCAL) to onLibrary,
            Triple("Search", Icons.Rounded.Search, activeTab == BottomTab.SEARCH) to onSearch
        )
        items.forEach { (meta, action) ->
            val (label, icon, selected) = meta
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .clip(CircleShape)
                    .background(if (selected) NeonGlassBg else Color.Transparent)
                    .clickable(onClick = action)
                    .padding(vertical = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = if (selected) NeonPinkText else Color(0xFFA1A1AA),
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = label,
                        fontSize = 10.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) Color.White else Color(0xFFA1A1AA),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun AlbumArtWithReflection(
    artworkUri: String?,
    album: String,
    artSize: Dp,
    glowColor: Color
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(artSize)
                .shadow(24.dp, RoundedCornerShape(28.dp), ambientColor = glowColor, spotColor = glowColor)
                .clip(RoundedCornerShape(28.dp))
                .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(28.dp))
        ) {
            ArtworkImage(
                artworkUri = artworkUri,
                contentDescription = album,
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(
            modifier = Modifier
                .width(artSize * 0.90f)
                .height(22.dp)
                .padding(top = 3.dp)
                .clip(RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp))
        ) {
            ArtworkImage(
                artworkUri = artworkUri,
                contentDescription = "",
                shape = RoundedCornerShape(0.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleY = -1f
                        alpha = 0.24f
                    }
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.25f), Color.Black)
                        )
                    )
            )
        }
    }
}

@Composable
private fun ScaleGlassCircleButton(
    size: Dp,
    background: Color,
    border: Color,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "buttonScale"
    )
    Box(
        modifier = Modifier
            .size(size)
            .scale(scale)
            .clip(CircleShape)
            .background(background)
            .border(1.dp, border, CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
private fun VerticalGlassControlRail(
    isPlaying: Boolean,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onPrev: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(CircleShape)
            .background(GlassSurface)
            .border(1.dp, GlassBorder, CircleShape)
            .padding(vertical = 10.dp, horizontal = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ScaleGlassCircleButton(
            size = 42.dp,
            background = if (isFavorite) NeonGlassBg else Color.White.copy(alpha = 0.08f),
            border = if (isFavorite) NeonGlassBorder else GlassBorder,
            onClick = onToggleFavorite
        ) {
            Icon(
                imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                contentDescription = "Toggle Favorite",
                tint = if (isFavorite) NeonPinkText else Color(0xFFE4E4E7),
                modifier = Modifier.size(18.dp)
            )
        }
        ScaleGlassCircleButton(
            size = 42.dp,
            background = Color.White.copy(alpha = 0.08f),
            border = GlassBorder,
            onClick = onPrev
        ) {
            Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", tint = NeonPinkText, modifier = Modifier.size(20.dp))
        }
        Box(
            modifier = Modifier.shadow(
                elevation = if (isPlaying) 14.dp else 6.dp,
                shape = CircleShape,
                ambientColor = NeonPink,
                spotColor = NeonPink
            )
        ) {
            ScaleGlassCircleButton(
                size = 48.dp,
                background = NeonPink,
                border = NeonPinkSoft,
                onClick = onTogglePlay
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    tint = NeonPinkInk,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
        ScaleGlassCircleButton(
            size = 42.dp,
            background = Color.White.copy(alpha = 0.08f),
            border = GlassBorder,
            onClick = onNext
        ) {
            Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = NeonPinkText, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun TurntableDeck(
    artworkUri: String?,
    isPlaying: Boolean,
    tonearmEngaged: Boolean,
    animationsEnabled: Boolean,
    vinylSkin: VinylSkin,
    glowColor: Color,
    secondaryGlowColor: Color,
    deckWidth: Dp
) {
    val armAngle by animateFloatAsState(
        targetValue = if (tonearmEngaged) 22f else -4f,
        animationSpec = tween(durationMillis = if (animationsEnabled) 560 else 0),
        label = "tonearmAngle"
    )
    val deckHeight = deckWidth / 1.06f
    val platterSize = deckHeight * 0.86f
    val vinylSize = platterSize * 0.91f

    Box(
        modifier = Modifier
            .width(deckWidth)
            .aspectRatio(1.06f)
            .shadow(
                elevation = if (tonearmEngaged) 26.dp else 14.dp,
                shape = RoundedCornerShape(30.dp),
                ambientColor = glowColor.copy(alpha = 0.65f),
                spotColor = secondaryGlowColor.copy(alpha = 0.55f)
            )
            .clip(RoundedCornerShape(30.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        Color(0xFF1B1126),
                        Color(0xFF0B0612),
                        Color(0xFF140B20)
                    )
                )
            )
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(30.dp))
    ) {
        // Plinth hardware screws, strobe ring, speed lamp, and arm cradle
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // Subtle corner screws
            val inset = 12.dp.toPx()
            val screwR = 2.5.dp.toPx()
            listOf(
                Offset(inset, inset),
                Offset(w - inset, inset),
                Offset(inset, h - inset),
                Offset(w - inset, h - inset)
            ).forEach { pt ->
                drawCircle(color = Color.White.copy(alpha = 0.22f), radius = screwR, center = pt)
            }

            // Static rose pitch/speed indicator pill (no blink)
            drawRoundRect(
                color = if (tonearmEngaged) NeonPinkSoft else Color(0xFF52525B),
                topLeft = Offset(14.dp.toPx(), h - 22.dp.toPx()),
                size = Size(4.dp.toPx(), 10.dp.toPx()),
                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
            )

            // Recessed Strobe Platter Well centered at (47% w, 50% h)
            val platterCenter = Offset(w * 0.443f, h * 0.50f)
            val platterRadius = h * 0.43f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFF060409), Color(0xFF241B2E), Color(0xFF100B17)),
                    center = platterCenter,
                    radius = platterRadius
                ),
                radius = platterRadius,
                center = platterCenter
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.12f),
                radius = platterRadius,
                center = platterCenter,
                style = Stroke(width = 1.dp.toPx())
            )
            // Stroboscopic perimeter ticks
            drawCircle(
                color = Color.White.copy(alpha = 0.34f),
                radius = platterRadius - 2.5.dp.toPx(),
                center = platterCenter,
                style = Stroke(
                    width = 2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx()), 0f)
                )
            )

            // Arm rest cradle post
            val restCenter = Offset(w * 0.845f, h * 0.57f)
            drawCircle(color = Color(0xFF18181B), radius = 6.dp.toPx(), center = restCenter)
            drawCircle(
                color = Color.White.copy(alpha = 0.25f),
                radius = 6.dp.toPx(),
                center = restCenter,
                style = Stroke(width = 1.dp.toPx())
            )
            drawCircle(color = Color(0xFF71717A), radius = 2.5.dp.toPx(), center = restCenter)
        }

        // Spinning Vinyl LP centered over the platter well
        Box(
            modifier = Modifier
                .offset(x = deckWidth * 0.038f)
                .align(Alignment.CenterStart)
                .size(platterSize),
            contentAlignment = Alignment.Center
        ) {
            VinylDisc(
                artworkUri = artworkUri,
                isPlaying = isPlaying,
                vinylSkin = vinylSkin,
                centerSize = vinylSize * 0.42f,
                modifier = Modifier.size(vinylSize)
            )
        }

        // 33⅓ engraving label on bottom-left
        Text(
            text = "33⅓",
            style = MonoTextStyle.copy(fontSize = 9.sp, letterSpacing = 1.sp),
            color = Color(0xFFA1A1AA),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 22.dp, bottom = 11.dp)
        )

        // Articulated Counterweighted S-Tonearm Canvas Overlay (Pivot at 89/106 w, 17/100 h)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val pivot = Offset(w * (89f / 106f), h * 0.17f)
            val ux = w / 106f
            val uy = h / 100f

            // Gimbal turret base
            drawCircle(color = Color(0xFF14111A), radius = 8.2f * ux, center = pivot)
            drawCircle(
                color = Color.White.copy(alpha = 0.25f),
                radius = 8.2f * ux,
                center = pivot,
                style = Stroke(width = 0.9f * ux)
            )
            drawCircle(color = Color(0xFF272230), radius = 5.4f * ux, center = pivot)

            rotate(degrees = armAngle, pivot = pivot) {
                // Rear brass/titanium counterweight
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        listOf(Color(0xFF52525B), Color(0xFFE4E4E7), Color(0xFF3F3F46)),
                        startX = pivot.x - 3.2f * ux,
                        endX = pivot.x + 3.2f * ux
                    ),
                    topLeft = Offset(pivot.x - 3.2f * ux, 6.2f * uy),
                    size = Size(6.4f * ux, 7.4f * uy),
                    cornerRadius = CornerRadius(1.6f * ux, 1.6f * ux)
                )

                // S-curved metallic tonearm tube
                val armPath = Path().apply {
                    moveTo(pivot.x, 13.5f * uy)
                    lineTo(pivot.x, 27f * uy)
                    cubicTo(
                        pivot.x, 34f * uy,
                        92f * ux, 38f * uy,
                        91.2f * ux, 44.5f * uy
                    )
                    cubicTo(
                        90.6f * ux, 49.5f * uy,
                        89.2f * ux, 52f * uy,
                        pivot.x, 55f * uy
                    )
                }
                drawPath(
                    path = armPath,
                    color = Color.Black.copy(alpha = 0.6f),
                    style = Stroke(width = 3.2f * ux, cap = StrokeCap.Round)
                )
                drawPath(
                    path = armPath,
                    brush = Brush.horizontalGradient(
                        listOf(Color(0xFFD4D4D8), Color(0xFFFAFAFA), Color(0xFF71717A)),
                        startX = pivot.x - 2f * ux,
                        endX = pivot.x + 4f * ux
                    ),
                    style = Stroke(width = 2.1f * ux, cap = StrokeCap.Round)
                )

                // Pivot bearing cap
                drawCircle(color = Color(0xFFE4E4E7), radius = 2.7f * ux, center = pivot)
                drawCircle(
                    color = Color(0xFF18181B),
                    radius = 2.7f * ux,
                    center = pivot,
                    style = Stroke(width = 0.7f * ux)
                )

                // Angled carbon headshell & stylus LED
                val headshellPivot = Offset(pivot.x, 55f * uy)
                rotate(degrees = 12f, pivot = headshellPivot) {
                    drawLine(
                        color = Color(0xFFD4D4D8),
                        start = Offset(headshellPivot.x + 1.8f * ux, headshellPivot.y + 1.5f * uy),
                        end = Offset(headshellPivot.x + 5.2f * ux, headshellPivot.y + 0.2f * uy),
                        strokeWidth = 0.9f * ux,
                        cap = StrokeCap.Round
                    )
                    drawRoundRect(
                        color = Color(0xFF18141F),
                        topLeft = Offset(headshellPivot.x - 2.5f * ux, headshellPivot.y - 0.5f * uy),
                        size = Size(5f * ux, 8.6f * uy),
                        cornerRadius = CornerRadius(1.3f * ux, 1.3f * ux)
                    )
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.30f),
                        topLeft = Offset(headshellPivot.x - 2.5f * ux, headshellPivot.y - 0.5f * uy),
                        size = Size(5f * ux, 8.6f * uy),
                        cornerRadius = CornerRadius(1.3f * ux, 1.3f * ux),
                        style = Stroke(width = 0.6f * ux)
                    )
                    drawCircle(
                        color = if (tonearmEngaged) NeonPinkSoft else Color(0xFF71717A),
                        radius = 1.35f * ux,
                        center = Offset(headshellPivot.x, headshellPivot.y + 6f * uy)
                    )
                }
            }
        }
    }
}

@Composable
private fun LyricsStageContent(
    lyrics: SongLyrics?,
    loading: Boolean,
    activeIndex: Int,
    animateScroll: Boolean,
    onSeekMs: (Long) -> Unit,
    onRetry: () -> Unit
) {
    val listState = rememberLazyListState()

    LaunchedEffect(activeIndex, lyrics?.syncedLines?.size) {
        if (activeIndex >= 0 && lyrics?.syncedLines?.isNotEmpty() == true) {
            val target = (activeIndex - 1).coerceAtLeast(0)
            if (animateScroll) {
                listState.animateScrollToItem(target)
            } else {
                listState.scrollToItem(target)
            }
        }
    }

    when {
        loading -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(color = NeonPinkText, modifier = Modifier.size(26.dp), strokeWidth = 2.dp)
                    Text(
                        text = "Searching synchronized lyrics...",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFA1A1AA)
                    )
                }
            }
        }

        lyrics?.syncedLines?.isNotEmpty() == true -> {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                itemsIndexed(lyrics.syncedLines) { idx, line ->
                    val isActive = idx == activeIndex
                    val isPast = activeIndex >= 0 && idx < activeIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSeekMs(line.timeMs) }
                            .padding(vertical = 4.dp, horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (isActive) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(22.dp)
                                    .clip(CircleShape)
                                    .background(NeonPink)
                            )
                        }
                        Text(
                            text = line.text,
                            style = if (isActive) {
                                MaterialTheme.typography.titleMedium.copy(
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.Bold,
                                    lineHeight = 25.sp
                                )
                            } else {
                                MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    lineHeight = 21.sp
                                )
                            },
                            color = when {
                                isActive -> NeonPinkText
                                isPast -> Color(0xFF9CA3AF).copy(alpha = 0.65f)
                                else -> Color(0xFFE4E4E7).copy(alpha = 0.78f)
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        !lyrics?.plainLyrics.isNullOrBlank() -> {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 4.dp)
            ) {
                Text(
                    text = lyrics?.plainLyrics.orEmpty(),
                    style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 25.sp),
                    color = Color(0xFFE4E4E7)
                )
            }
        }

        lyrics?.instrumental == true -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = NeonPinkText, modifier = Modifier.size(30.dp))
                    Text("Instrumental Recording", style = MaterialTheme.typography.titleMedium, color = Color.White)
                    Text("No vocals detected for this track.", style = MaterialTheme.typography.bodySmall, color = Color(0xFFA1A1AA))
                }
            }
        }

        else -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Rounded.FormatQuote, contentDescription = null, tint = Color(0xFF71717A), modifier = Modifier.size(30.dp))
                    Text("Lyrics unavailable", style = MaterialTheme.typography.titleSmall, color = Color(0xFFE4E4E7))
                    Text("Tap retry once connected or switch songs.", style = MaterialTheme.typography.bodySmall, color = Color(0xFFA1A1AA))
                    ReSicGlassPillButton(
                        text = "Retry Lyrics",
                        icon = Icons.Rounded.Refresh,
                        shape = CircleShape,
                        onClick = onRetry,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun VinylDisc(
    artworkUri: String?,
    isPlaying: Boolean,
    vinylSkin: VinylSkin,
    centerSize: Dp,
    modifier: Modifier = Modifier
) {
    var currentRotation by remember { mutableFloatStateOf(0f) }
    val rotation = remember { Animatable(currentRotation) }

    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            rotation.snapTo(currentRotation)
            rotation.animateTo(
                targetValue = currentRotation + 360f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 14000, easing = LinearEasing)
                )
            ) {
                currentRotation = value % 360f
            }
        } else {
            rotation.stop()
            currentRotation = rotation.value % 360f
        }
    }

    val discBaseColor = when (vinylSkin) {
        VinylSkin.BLACK -> Color(0xFF08070B)
        VinylSkin.GOLD -> Color(0xFF2B1F09)
        VinylSkin.ICE -> Color(0xFF162231)
        VinylSkin.NEON -> Color(0xFF0A0614)
    }
    val grooveColor = when (vinylSkin) {
        VinylSkin.BLACK -> Color(0xFF1A1621)
        VinylSkin.GOLD -> Color(0xFF6B501B)
        VinylSkin.ICE -> Color(0xFF3A526B)
        VinylSkin.NEON -> Color(0xFF261742)
    }
    val bandGapColor = when (vinylSkin) {
        VinylSkin.GOLD -> Color(0xFF1D1506)
        VinylSkin.ICE -> Color(0xFF0F1824)
        else -> Color(0xFF060508)
    }
    val deadwaxColor = when (vinylSkin) {
        VinylSkin.GOLD -> Color(0xFF3E2D0D)
        VinylSkin.ICE -> Color(0xFF203247)
        else -> Color(0xFF0D0B12)
    }
    val rimBorderColor = when (vinylSkin) {
        VinylSkin.BLACK -> Color.White.copy(alpha = 0.16f)
        VinylSkin.GOLD -> Color(0xFFFBBF24).copy(alpha = 0.60f)
        VinylSkin.ICE -> Color(0xFFBAE6FD).copy(alpha = 0.55f)
        VinylSkin.NEON -> NeonPinkText.copy(alpha = 0.72f)
    }
    val sheenPrimary = when (vinylSkin) {
        VinylSkin.GOLD -> Color(0xFFFDE68A).copy(alpha = 0.28f)
        VinylSkin.ICE -> Color(0xFFE0F2FE).copy(alpha = 0.30f)
        VinylSkin.NEON -> NeonPinkText.copy(alpha = 0.34f)
        VinylSkin.BLACK -> NeonPinkText.copy(alpha = 0.22f)
    }
    val sheenSecondary = when (vinylSkin) {
        VinylSkin.GOLD -> Color(0xFFD97706).copy(alpha = 0.24f)
        VinylSkin.ICE -> Color(0xFF7DD3FC).copy(alpha = 0.22f)
        VinylSkin.NEON -> Color(0xFF38BDF8).copy(alpha = 0.28f)
        VinylSkin.BLACK -> NeonPink.copy(alpha = 0.18f)
    }

    Box(
        modifier = modifier
            .rotate(rotation.value)
            .clip(CircleShape)
            .background(discBaseColor)
            .border(if (vinylSkin == VinylSkin.NEON) 2.dp else 1.dp, rimBorderColor, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val maxR = size.minDimension / 2f
            val deadwaxR = maxR * 0.52f
            var r = deadwaxR + 4f
            while (r < maxR - 4f) {
                val isBandGap = (kotlin.math.abs(r - maxR * 0.70f) < 4f) ||
                    (kotlin.math.abs(r - maxR * 0.84f) < 4f)
                drawCircle(
                    color = if (isBandGap) bandGapColor else grooveColor,
                    radius = r,
                    style = Stroke(width = if (isBandGap) 2.5f else 1.4f)
                )
                r += 6f
            }
            // Glossy run-out deadwax zone around center label
            drawCircle(
                color = deadwaxColor,
                radius = deadwaxR
            )
            drawCircle(
                color = rimBorderColor.copy(alpha = 0.35f),
                radius = deadwaxR,
                style = Stroke(width = 1.dp.toPx())
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.sweepGradient(
                        listOf(
                            Color.Transparent,
                            sheenPrimary,
                            Color.White.copy(alpha = 0.15f),
                            Color.Transparent,
                            Color.Transparent,
                            Color.White.copy(alpha = 0.14f),
                            sheenSecondary,
                            Color.Transparent
                        )
                    )
                )
        )
        Box(
            modifier = Modifier
                .size(centerSize)
                .clip(CircleShape)
                .border(3.dp, Color(0xFF191520), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            ArtworkImage(
                artworkUri = artworkUri,
                contentDescription = "Vinyl record center art",
                shape = CircleShape,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(6.dp)
                    .border(1.dp, Color.White.copy(alpha = 0.20f), CircleShape)
            )
            // Machined metallic center spindle
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            listOf(Color(0xFFF4F4F5), Color(0xFFA1A1AA), Color(0xFF52525B))
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF09060D))
                        .border(1.dp, NeonPinkSoft.copy(alpha = 0.45f), CircleShape)
                )
            }
        }
    }
}

@Composable
private fun RetroCassetteDeck(
    song: Song,
    isPlaying: Boolean,
    progress: Float,
    glowColor: Color
) {
    var leftAngle by remember { mutableFloatStateOf(0f) }
    val spinAnim = remember { Animatable(leftAngle) }

    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            spinAnim.snapTo(leftAngle)
            spinAnim.animateTo(
                targetValue = leftAngle + 360f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 3800, easing = LinearEasing)
                )
            ) {
                leftAngle = value % 360f
            }
        } else {
            spinAnim.stop()
            leftAngle = spinAnim.value % 360f
        }
    }

    val accent = ReSicThemeTokens.accent
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .shadow(22.dp, ReSicThemeTokens.shapes.cardShape, ambientColor = glowColor, spotColor = glowColor)
            .clip(ReSicThemeTokens.shapes.cardShape)
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF23202B), Color(0xFF131119), Color(0xFF1A1722))
                )
            )
            .border(1.dp, Color.White.copy(alpha = 0.18f), ReSicThemeTokens.shapes.cardShape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Printed Paper Cassette Label Sticker
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFFF4F1EA))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ArtworkImage(
                artworkUri = song.artworkUri,
                contentDescription = song.album,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.size(42.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = song.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF09090B),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${song.artist} · ${song.album}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF52525B),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "SIDE A",
                style = MonoTextStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                color = accent.solidBg
            )
        }

        // Smoked Acrylic Tape Window with Dual Rotating Spools
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(74.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF09080D))
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CassetteSpool(rotation = spinAnim.value, accentColor = accent.highlight)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.10f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(progress.coerceAtLeast(0.03f))
                                .clip(CircleShape)
                                .background(accent.highlight)
                        )
                    }
                    Text(
                        text = "TYPE II · HIGH BIAS",
                        style = MonoTextStyle.copy(fontSize = 9.sp, letterSpacing = 1.sp),
                        color = Color(0xFFA1A1AA)
                    )
                }
                CassetteSpool(rotation = -spinAnim.value * 0.9f, accentColor = accent.highlight)
            }
        }

        // Bottom Capstan & Magnetic Tape Head Bridge
        Box(
            modifier = Modifier
                .fillMaxWidth(0.72f)
                .height(22.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xFF0E0D14))
                .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(6.dp)),
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(Color(0xFF52525B)))
                Box(Modifier.width(24.dp).height(5.dp).clip(CircleShape).background(accent.solidBg.copy(alpha = 0.7f)))
                Box(Modifier.size(7.dp).clip(CircleShape).background(Color(0xFF52525B)))
            }
        }
    }
}

@Composable
private fun CassetteSpool(rotation: Float, accentColor: Color) {
    Box(
        modifier = Modifier
            .size(46.dp)
            .rotate(rotation)
            .clip(CircleShape)
            .background(Color(0xFF1D1B26))
            .border(1.5.dp, Color.White.copy(alpha = 0.25f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, size.height / 2f)
            for (i in 0 until 6) {
                val angleRad = (i * 60.0) * (kotlin.math.PI / 180.0)
                val end = Offset(
                    c.x + (size.minDimension * 0.36f) * kotlin.math.cos(angleRad).toFloat(),
                    c.y + (size.minDimension * 0.36f) * kotlin.math.sin(angleRad).toFloat()
                )
                drawLine(
                    color = accentColor.copy(alpha = 0.85f),
                    start = c,
                    end = end,
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
        Box(
            modifier = Modifier
                .size(16.dp)
                .clip(CircleShape)
                .background(Color(0xFF09090B))
                .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)
        )
    }
}

@Composable
private fun MinimalFocusStage(
    song: Song,
    artSize: Dp,
    sourceLabel: String
) {
    val artShape = ReSicThemeTokens.shapes.artworkShape
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(
            modifier = Modifier
                .size(artSize)
                .shadow(20.dp, artShape, ambientColor = Color.Black, spotColor = Color.Black)
                .clip(artShape)
                .border(1.dp, Color.White.copy(alpha = 0.14f), artShape)
        ) {
            ArtworkImage(
                artworkUri = song.artworkUri,
                contentDescription = song.album,
                shape = artShape,
                modifier = Modifier.fillMaxSize()
            )
        }
        Text(
            text = "${song.album} · $sourceLabel",
            style = MaterialTheme.typography.labelMedium,
            color = Color(0xFFA1A1AA),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
