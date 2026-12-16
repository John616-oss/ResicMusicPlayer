package com.resic.music.service

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors
import com.resic.music.domain.model.PlaybackAccessTier
import com.resic.music.domain.model.RepeatModeSetting
import com.resic.music.domain.model.Song
import com.resic.music.domain.repository.DiscoveryRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class PlaybackUiState(
    val currentSong: Song? = null,
    val queue: List<Song> = emptyList(),
    val currentIndex: Int = 0,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isYouTubeTrack: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatModeSetting = RepeatModeSetting.OFF,
    val playbackSpeed: Float = 1.0f,
    val playbackError: String? = null
)

sealed interface YouTubePlayerCommand {
    data class SetPlaying(val playing: Boolean) : YouTubePlayerCommand
    data class SeekTo(val seconds: Float) : YouTubePlayerCommand
    data class SetPlaybackRate(val rate: Float) : YouTubePlayerCommand
}

fun Song.isYouTubeUri(): Boolean = contentUri.startsWith("youtube://")

fun Song.isLazyOnlineAudioUri(): Boolean =
    contentUri.startsWith("audius://") || contentUri.startsWith("jamendo://")

fun Song.youtubeVideoIdOrNull(): String? =
    if (isYouTubeUri()) contentUri.removePrefix("youtube://").trim().takeIf { it.isNotEmpty() } else null

@Singleton
class PlaybackController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val discoveryRepository: DiscoveryRepository,
    private val forceRefreshRegistry: StreamForceRefreshRegistry
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var controller: MediaController? = null
    private var pendingControllerAction: ((MediaController) -> Unit)? = null
    private var isMixedWithYouTube: Boolean = false
    private var consecutiveYouTubeErrors: Int = 0
    private var resolveStreamJob: Job? = null
    private var retriedStreamUri: String? = null

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private val _youTubeCommands = MutableSharedFlow<YouTubePlayerCommand>(extraBufferCapacity = 32)
    val youTubeCommands: SharedFlow<YouTubePlayerCommand> = _youTubeCommands.asSharedFlow()

    init {
        val token = SessionToken(context, ComponentName(context, MediaPlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            controller = future.get().apply {
                addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        if (!_state.value.isYouTubeTrack) {
                            _state.value = _state.value.copy(
                                isPlaying = isPlaying,
                                isBuffering = if (isPlaying) false else _state.value.isBuffering
                            )
                        }
                    }

                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        if (_state.value.isYouTubeTrack || isMixedWithYouTube) return
                        val list = _state.value.queue
                        val idx = currentMediaItemIndex.coerceIn(0, (list.lastIndex).coerceAtLeast(0))
                        val transitionSong = list.getOrNull(idx)
                        _state.value = _state.value.copy(
                            currentIndex = idx,
                            currentSong = transitionSong,
                            positionMs = 0L,
                            durationMs = duration.takeIf { it > 0L } ?: (transitionSong?.durationMs ?: 0L),
                            playbackError = null
                        )
                    }

                    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                        if (!isMixedWithYouTube) {
                            _state.value = _state.value.copy(shuffleEnabled = shuffleModeEnabled)
                        }
                    }

                    override fun onRepeatModeChanged(repeatMode: Int) {
                        if (!isMixedWithYouTube) {
                            val mapped = when (repeatMode) {
                                Player.REPEAT_MODE_ALL -> RepeatModeSetting.ALL
                                Player.REPEAT_MODE_ONE -> RepeatModeSetting.ONE
                                else -> RepeatModeSetting.OFF
                            }
                            _state.value = _state.value.copy(repeatMode = mapped)
                        }
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (_state.value.isYouTubeTrack) return
                        when (playbackState) {
                            Player.STATE_BUFFERING -> {
                                _state.value = _state.value.copy(isBuffering = true)
                            }
                            Player.STATE_READY -> {
                                retriedStreamUri = null
                                val activeDuration = controller?.duration?.takeIf { it > 0L }
                                _state.value = _state.value.copy(
                                    isBuffering = false,
                                    durationMs = activeDuration ?: _state.value.durationMs,
                                    playbackError = null
                                )
                            }
                            Player.STATE_ENDED -> {
                                if (isMixedWithYouTube) {
                                    next(fromTrackEnd = true)
                                } else {
                                    _state.value = _state.value.copy(isPlaying = false, isBuffering = false)
                                }
                            }
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        if (_state.value.isYouTubeTrack) return
                        val song = _state.value.currentSong ?: return
                        if (song.isLazyOnlineAudioUri() && retriedStreamUri != song.contentUri) {
                            retriedStreamUri = song.contentUri
                            forceRefreshRegistry.markForceRefresh(song.contentUri)
                            _state.value = _state.value.copy(isBuffering = true, playbackError = null)
                            if (!isMixedWithYouTube) {
                                controller?.let { c ->
                                    c.seekToDefaultPosition(c.currentMediaItemIndex)
                                    c.prepare()
                                    c.play()
                                }
                            } else {
                                resolveAndPlayOnlineSong(song, _state.value.currentIndex, forceRefresh = true)
                            }
                            return
                        }
                        val friendlyMsg = when {
                            song.isLazyOnlineAudioUri() ->
                                "Unable to stream \"${song.title}\" right now. Check your connection or try another track."
                            else ->
                                "Could not play \"${song.title}\". The audio file may be moved or unsupported."
                        }
                        _state.value = _state.value.copy(
                            isPlaying = false,
                            isBuffering = false,
                            playbackError = friendlyMsg
                        )
                    }
                })
            }.also { connected ->
                connected.volume = 1.0f
                pendingControllerAction?.invoke(connected)
                pendingControllerAction = null
            }
        }, MoreExecutors.directExecutor())

        scope.launch {
            while (true) {
                if (!_state.value.isYouTubeTrack) {
                    controller?.let { c ->
                        if (c.isPlaying) {
                            _state.value = _state.value.copy(
                                positionMs = c.currentPosition.coerceAtLeast(0L),
                                durationMs = c.duration.coerceAtLeast(_state.value.currentSong?.durationMs ?: 0L)
                            )
                        }
                    }
                }
                delay(250L)
            }
        }
    }

    fun dismissPlaybackError() {
        _state.value = _state.value.copy(playbackError = null)
    }

    fun playQueue(songs: List<Song>, startIndex: Int = 0) {
        if (songs.isEmpty()) return
        val requestedIndex = startIndex.coerceIn(0, songs.lastIndex)
        val requestedSong = songs[requestedIndex]
        consecutiveYouTubeErrors = 0
        retriedStreamUri = null
        resolveStreamJob?.cancel()

        val hasYouTube = songs.any { it.isYouTubeUri() }
        if (!hasYouTube) {
            if (requestedSong.playbackTier == PlaybackAccessTier.UNAVAILABLE) {
                _state.value = _state.value.copy(
                    queue = songs,
                    currentIndex = requestedIndex,
                    currentSong = requestedSong,
                    isYouTubeTrack = false,
                    isPlaying = false,
                    isBuffering = false,
                    positionMs = 0L,
                    durationMs = requestedSong.durationMs,
                    playbackError = "\"${requestedSong.title}\" is restricted by the artist and cannot be streamed."
                )
                controller?.pause()
                return
            }

            // Filter out unavailable tracks in multi-track audio queues while mapping requested index cleanly
            val playableSongs = songs.filter { it.playbackTier != PlaybackAccessTier.UNAVAILABLE }
            val mappedIndex = playableSongs.indexOfFirst { it.contentUri == requestedSong.contentUri && it.id == requestedSong.id }
                .takeIf { it >= 0 } ?: 0
            val target = playableSongs.getOrNull(mappedIndex) ?: return

            isMixedWithYouTube = false
            val items = playableSongs.map { it.toMediaItem(it.contentUri) }
            val currentRepeat = _state.value.repeatMode
            val currentShuffle = _state.value.shuffleEnabled
            _state.value = _state.value.copy(
                queue = playableSongs,
                currentIndex = mappedIndex,
                currentSong = target,
                isYouTubeTrack = false,
                isBuffering = target.isLazyOnlineAudioUri(),
                isPlaying = true,
                positionMs = 0L,
                durationMs = target.durationMs,
                playbackError = null
            )
            runWithController {
                shuffleModeEnabled = currentShuffle
                repeatMode = when (currentRepeat) {
                    RepeatModeSetting.OFF -> Player.REPEAT_MODE_OFF
                    RepeatModeSetting.ALL -> Player.REPEAT_MODE_ALL
                    RepeatModeSetting.ONE -> Player.REPEAT_MODE_ONE
                }
                setMediaItems(items, mappedIndex, 0L)
                prepare()
                play()
            }
        } else {
            isMixedWithYouTube = true
            _state.value = _state.value.copy(queue = songs, playbackError = null)
            activateMixedQueueIndex(requestedIndex)
        }
    }

    private fun activateMixedQueueIndex(index: Int) {
        resolveStreamJob?.cancel()
        retriedStreamUri = null
        val list = _state.value.queue
        val target = list.getOrNull(index) ?: return

        if (target.playbackTier == PlaybackAccessTier.UNAVAILABLE) {
            _state.value = _state.value.copy(
                currentIndex = index,
                currentSong = target,
                isYouTubeTrack = false,
                isPlaying = false,
                isBuffering = false,
                positionMs = 0L,
                durationMs = target.durationMs,
                playbackError = "\"${target.title}\" is restricted by the artist and cannot be streamed."
            )
            controller?.pause()
            return
        }

        if (target.isYouTubeUri()) {
            controller?.apply {
                pause()
                clearMediaItems()
            }
            _state.value = _state.value.copy(
                currentIndex = index,
                currentSong = target,
                isYouTubeTrack = true,
                isPlaying = true,
                isBuffering = true,
                positionMs = 0L,
                durationMs = target.durationMs.coerceAtLeast(1000L),
                playbackError = null
            )
        } else if (target.isLazyOnlineAudioUri()) {
            pauseIfYouTube()
            resolveAndPlayOnlineSong(target, index, forceRefresh = false)
        } else {
            pauseIfYouTube()
            _state.value = _state.value.copy(
                currentIndex = index,
                currentSong = target,
                isYouTubeTrack = false,
                isPlaying = true,
                isBuffering = false,
                positionMs = 0L,
                durationMs = target.durationMs,
                playbackError = null
            )
            runWithController {
                setMediaItems(listOf(target.toMediaItem(target.contentUri)), 0, 0L)
                prepare()
                play()
            }
        }
    }

    private fun resolveAndPlayOnlineSong(song: Song, index: Int, forceRefresh: Boolean) {
        resolveStreamJob?.cancel()
        _state.value = _state.value.copy(
            currentIndex = index,
            currentSong = song,
            isYouTubeTrack = false,
            isPlaying = false,
            isBuffering = true,
            positionMs = 0L,
            durationMs = song.durationMs,
            playbackError = null
        )

        resolveStreamJob = scope.launch {
            try {
                val res = discoveryRepository.resolveFreshStreamUrl(song.contentUri, forceRefresh = forceRefresh)
                if (_state.value.currentSong?.contentUri != song.contentUri) return@launch

                res.fold(
                    onSuccess = { resolvedHttpsUrl ->
                        _state.value = _state.value.copy(
                            isBuffering = true,
                            isPlaying = true,
                            playbackError = null
                        )
                        runWithController {
                            setMediaItems(listOf(song.toMediaItem(resolvedHttpsUrl)), 0, 0L)
                            prepare()
                            play()
                        }
                    },
                    onFailure = { err ->
                        _state.value = _state.value.copy(
                            isPlaying = false,
                            isBuffering = false,
                            playbackError = err.message ?: "Stream unavailable for \"${song.title}\"."
                        )
                    }
                )
            } catch (ce: CancellationException) {
                throw ce
            }
        }
    }

    private fun runWithController(action: MediaController.() -> Unit) {
        val active = controller
        if (active != null) {
            active.action()
        } else {
            pendingControllerAction = { it.action() }
        }
    }

    fun togglePlayPause() {
        val cur = _state.value
        if (cur.isYouTubeTrack) {
            val nextPlaying = !cur.isPlaying
            _state.value = cur.copy(isPlaying = nextPlaying)
            _youTubeCommands.tryEmit(YouTubePlayerCommand.SetPlaying(nextPlaying))
        } else if (cur.playbackError != null && cur.currentSong?.isLazyOnlineAudioUri() == true) {
            forceRefreshRegistry.markForceRefresh(cur.currentSong.contentUri)
            _state.value = cur.copy(isBuffering = true, playbackError = null)
            if (isMixedWithYouTube) {
                resolveAndPlayOnlineSong(cur.currentSong, cur.currentIndex, forceRefresh = true)
            } else {
                controller?.let { c ->
                    c.prepare()
                    c.play()
                }
            }
        } else {
            controller?.let { c ->
                if (c.isPlaying) c.pause() else c.play()
            }
        }
    }

    fun pauseIfYouTube() {
        if (_state.value.isYouTubeTrack && _state.value.isPlaying) {
            _state.value = _state.value.copy(isPlaying = false, isBuffering = false)
            _youTubeCommands.tryEmit(YouTubePlayerCommand.SetPlaying(false))
        }
    }

    fun next() = next(fromTrackEnd = false)

    private fun next(fromTrackEnd: Boolean) {
        val curState = _state.value
        if (!curState.isYouTubeTrack && !isMixedWithYouTube) {
            controller?.seekToNextMediaItem()
            return
        }
        val list = curState.queue
        if (list.isEmpty()) return

        if (fromTrackEnd && curState.repeatMode == RepeatModeSetting.ONE) {
            seekTo(0L)
            if (curState.isYouTubeTrack) {
                _state.value = _state.value.copy(isPlaying = true)
                _youTubeCommands.tryEmit(YouTubePlayerCommand.SetPlaying(true))
            } else {
                controller?.play()
            }
            return
        }

        val nextIdx = when {
            curState.shuffleEnabled && list.size > 1 -> {
                val candidates = list.indices.filter { it != curState.currentIndex }
                candidates[Random.nextInt(candidates.size)]
            }
            curState.currentIndex < list.lastIndex -> curState.currentIndex + 1
            curState.repeatMode == RepeatModeSetting.ALL -> 0
            else -> null
        }

        if (nextIdx != null) {
            activateMixedQueueIndex(nextIdx)
        } else {
            _state.value = _state.value.copy(isPlaying = false, isBuffering = false)
            if (curState.isYouTubeTrack) {
                _youTubeCommands.tryEmit(YouTubePlayerCommand.SetPlaying(false))
            } else {
                controller?.pause()
            }
        }
    }

    fun previous() {
        val curState = _state.value
        if (!curState.isYouTubeTrack && !isMixedWithYouTube) {
            controller?.seekToPrevious()
            return
        }
        val list = curState.queue
        if (list.isEmpty()) return

        if (curState.positionMs > 3000L) {
            seekTo(0L)
            return
        }

        val prevIdx = when {
            curState.currentIndex > 0 -> curState.currentIndex - 1
            curState.repeatMode == RepeatModeSetting.ALL -> list.lastIndex
            else -> 0
        }
        activateMixedQueueIndex(prevIdx)
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceAtLeast(0L)
        _state.value = _state.value.copy(positionMs = clamped)
        if (_state.value.isYouTubeTrack) {
            _youTubeCommands.tryEmit(YouTubePlayerCommand.SeekTo(clamped / 1000f))
        } else {
            controller?.seekTo(clamped)
        }
    }

    fun toggleShuffle() {
        val next = !_state.value.shuffleEnabled
        if (!_state.value.isYouTubeTrack && !isMixedWithYouTube) {
            controller?.shuffleModeEnabled = next
        }
        _state.value = _state.value.copy(shuffleEnabled = next)
    }

    fun cycleRepeat() {
        val next = when (_state.value.repeatMode) {
            RepeatModeSetting.OFF -> RepeatModeSetting.ALL
            RepeatModeSetting.ALL -> RepeatModeSetting.ONE
            RepeatModeSetting.ONE -> RepeatModeSetting.OFF
        }
        if (!_state.value.isYouTubeTrack && !isMixedWithYouTube) {
            controller?.repeatMode = when (next) {
                RepeatModeSetting.OFF -> Player.REPEAT_MODE_OFF
                RepeatModeSetting.ALL -> Player.REPEAT_MODE_ALL
                RepeatModeSetting.ONE -> Player.REPEAT_MODE_ONE
            }
        }
        _state.value = _state.value.copy(repeatMode = next)
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        _state.value = _state.value.copy(playbackSpeed = clamped)
        controller?.setPlaybackSpeed(clamped)
        if (_state.value.isYouTubeTrack) {
            _youTubeCommands.tryEmit(YouTubePlayerCommand.SetPlaybackRate(clamped))
        }
    }

    fun onYouTubeStateChanged(videoId: String, ytStateCode: Int) {
        val activeId = _state.value.currentSong?.youtubeVideoIdOrNull() ?: return
        if (videoId != activeId) return

        when (ytStateCode) {
            1 -> {
                consecutiveYouTubeErrors = 0
                _state.value = _state.value.copy(isPlaying = true, isBuffering = false, playbackError = null)
            }
            2 -> {
                _state.value = _state.value.copy(isPlaying = false, isBuffering = false)
            }
            3 -> {
                _state.value = _state.value.copy(isBuffering = true)
            }
            0 -> {
                next(fromTrackEnd = true)
            }
        }
    }

    fun onYouTubeProgress(videoId: String, positionMs: Long, durationMs: Long) {
        val activeId = _state.value.currentSong?.youtubeVideoIdOrNull() ?: return
        if (videoId != activeId) return
        _state.value = _state.value.copy(
            positionMs = positionMs.coerceAtLeast(0L),
            durationMs = if (durationMs > 0L) durationMs else _state.value.durationMs
        )
    }

    fun onYouTubeError(videoId: String) {
        val curState = _state.value
        val activeId = curState.currentSong?.youtubeVideoIdOrNull() ?: return
        if (videoId != activeId) return

        consecutiveYouTubeErrors += 1
        if (curState.queue.size > 1 && consecutiveYouTubeErrors < curState.queue.size) {
            next(fromTrackEnd = false)
        } else {
            _state.value = curState.copy(
                isPlaying = false,
                isBuffering = false,
                playbackError = "YouTube player encountered an error for \"${curState.currentSong?.title ?: "this track"}\"."
            )
        }
    }

    private fun Song.toMediaItem(resolvedUri: String): MediaItem =
        MediaItem.Builder()
            .setMediaId("${id}:$contentUri")
            .setUri(resolvedUri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                    .setAlbumTitle(album)
                    .setDisplayTitle(title)
                    .setSubtitle(artist)
                    .setDurationMs(durationMs.takeIf { it > 0L })
                    .setArtworkUri(artworkUri?.let(Uri::parse))
                    .build()
            )
            .build()
}
