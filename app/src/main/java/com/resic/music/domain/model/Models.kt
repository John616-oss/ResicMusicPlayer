package com.resic.music.domain.model

enum class NowPlayingLayout {
    CLASSIC,
    VINYL,
    CASSETTE,
    MINIMAL,
    FULLSCREEN
}

enum class RepeatModeSetting {
    OFF,
    ALL,
    ONE
}

enum class SortOrder {
    TITLE,
    ARTIST,
    ALBUM,
    RECENTLY_ADDED
}

enum class AccentTheme {
    VIOLET,
    BLUE,
    SILVER,
    ADAPTIVE
}

enum class AppFontStyle(val label: String, val subtitle: String) {
    MODERN("Modern Sans", "Balanced clean sans"),
    EDITORIAL("Editorial Serif", "Classic literary serif"),
    GEOMETRIC("Geometric Neo", "Architectural proportions"),
    MONO("Studio Mono", "Precision audiophile spec")
}

enum class CornerShapeStyle(val label: String) {
    SHARP("Sharp"),
    BALANCED("Balanced"),
    ROUNDED("Rounded"),
    ULTRA("Ultra Soft")
}

enum class VinylSkin(val label: String) {
    BLACK("Studio Black"),
    GOLD("Gold Edition"),
    ICE("Frosted Ice"),
    NEON("Neon Rim")
}

enum class OnlineMusicProvider(val label: String) {
    AUDIUS("Audius"),
    JAMENDO("Jamendo"),
    YOUTUBE_MUSIC("YouTube Music")
}

enum class SearchProviderFilter(val label: String) {
    ALL("All Providers"),
    AUDIUS("Audius"),
    JAMENDO("Jamendo")
}

enum class PlaybackAccessTier(val label: String) {
    FULL_TRACK("Full Track"),
    PREVIEW("Preview"),
    UNAVAILABLE("Unavailable")
}

data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val durationMs: Long,
    val contentUri: String,
    val artworkUri: String?,
    val mimeType: String,
    val bitrate: Int = 0,
    val sizeBytes: Long = 0,
    val folderPath: String = "",
    val dateAddedSec: Long = 0L,
    val genre: String = "Local Audio",
    val sourceType: String = "LOCAL",
    val providerName: String? = null,
    val playbackTier: PlaybackAccessTier = PlaybackAccessTier.FULL_TRACK,
    val licenseName: String? = null,
    val externalTrackId: String? = null
) {
    val isAudius: Boolean
        get() = sourceType == "AUDIUS" || contentUri.startsWith("audius://")

    val isJamendo: Boolean
        get() = sourceType == "JAMENDO" || contentUri.startsWith("jamendo://")

    val isYouTube: Boolean
        get() = sourceType == "YOUTUBE_MUSIC" || sourceType == "YOUTUBE" || contentUri.startsWith("youtube://")

    val isOnlineTrack: Boolean
        get() = sourceType != "LOCAL" || isAudius || isJamendo || isYouTube || contentUri.startsWith("https://")
}

data class OnlineTrackItem(
    val id: String,
    val externalId: String,
    val provider: OnlineMusicProvider,
    val providerLabel: String = provider.label,
    val title: String,
    val artist: String,
    val artistId: String? = null,
    val album: String = provider.label,
    val genre: String = provider.label,
    val artworkUrl: String? = null,
    val durationMs: Long = 210_000L,
    val playbackTier: PlaybackAccessTier = PlaybackAccessTier.FULL_TRACK,
    val licenseName: String? = null,
    val isPlaylist: Boolean = false,
    val trackCount: Int? = null,
    val canonicalUri: String,
    val popularityScore: Long = 0L,
    @Transient val transientStreamUrl: String? = null
) {
    fun stableRoomId(): Long {
        val raw = kotlin.math.abs(id.hashCode().toLong())
        return -(raw + 100_000L)
    }

    fun toSong(): Song = Song(
        id = stableRoomId(),
        title = title,
        artist = artist,
        album = album.ifBlank { providerLabel },
        albumId = 0L,
        durationMs = durationMs.coerceAtLeast(1_000L),
        contentUri = canonicalUri,
        artworkUri = artworkUrl?.takeIf { it.isNotBlank() },
        mimeType = when (provider) {
            OnlineMusicProvider.AUDIUS -> "audio/audius"
            OnlineMusicProvider.JAMENDO -> "audio/jamendo"
            OnlineMusicProvider.YOUTUBE_MUSIC -> "audio/youtube"
        },
        bitrate = 0,
        sizeBytes = 0L,
        folderPath = "$providerLabel Streaming",
        dateAddedSec = System.currentTimeMillis() / 1000L,
        genre = genre.ifBlank { providerLabel },
        sourceType = provider.name,
        providerName = providerLabel,
        playbackTier = playbackTier,
        licenseName = licenseName,
        externalTrackId = externalId
    )
}

data class UnifiedSearchResult(
    val tracks: List<OnlineTrackItem> = emptyList(),
    val playlists: List<OnlineTrackItem> = emptyList(),
    val usedFallbackProvider: Boolean = false,
    val activeProvider: OnlineMusicProvider = OnlineMusicProvider.AUDIUS,
    val fallbackNotice: String? = null,
    val fromCache: Boolean = false
)

data class Playlist(
    val id: Long,
    val name: String,
    val description: String,
    val songCount: Int,
    val createdAt: Long
)

data class ListeningStats(
    val totalMinutes: Long,
    val totalSongsPlayed: Int,
    val uniqueArtists: Int,
    val topArtist: String
)

data class OnlineVideoItem(
    val videoId: String,
    val title: String,
    val channelTitle: String,
    val thumbnailUrl: String,
    val publishedAt: String,
    val description: String
) {
    fun toSong(durationMs: Long = 210_000L): Song {
        val onlineId = -(kotlin.math.abs(videoId.hashCode().toLong()) + 10_000L)
        return Song(
            id = onlineId,
            title = title,
            artist = channelTitle,
            album = "YouTube Music",
            albumId = 0L,
            durationMs = durationMs,
            contentUri = "youtube://$videoId",
            artworkUri = thumbnailUrl.ifBlank { null },
            mimeType = "audio/youtube",
            bitrate = 0,
            sizeBytes = 0L,
            folderPath = "YouTube Music (Streaming)",
            dateAddedSec = System.currentTimeMillis() / 1000L,
            genre = "YouTube Music",
            sourceType = "YOUTUBE_MUSIC",
            providerName = "YouTube Music",
            playbackTier = PlaybackAccessTier.FULL_TRACK,
            externalTrackId = videoId
        )
    }
}

data class EqualizerConfig(
    val enabled: Boolean = true,
    val presetIndex: Int = 0,
    val bandLevelsMb: List<Short> = listOf(0, 0, 0, 0, 0),
    val bassBoostStrength: Short = 250,
    val virtualizerStrength: Short = 250,
    val playbackSpeed: Float = 1.0f
)

data class AppSettings(
    val autoPlay: Boolean = true,
    val resumeLastPlayed: Boolean = true,
    val gaplessPlayback: Boolean = true,
    val crossfadeSec: Int = 2,
    val defaultShuffle: Boolean = false,
    val defaultRepeat: RepeatModeSetting = RepeatModeSetting.OFF,
    val pureBlackAmoled: Boolean = true,
    val glassIntensity: Float = 0.68f,
    val accentTheme: AccentTheme = AccentTheme.VIOLET,
    val fontStyle: AppFontStyle = AppFontStyle.MODERN,
    val cornerStyle: CornerShapeStyle = CornerShapeStyle.ROUNDED,
    val vinylSkin: VinylSkin = VinylSkin.BLACK,
    val dynamicArtworkBackground: Boolean = true,
    val animationsEnabled: Boolean = true,
    val nowPlayingLayout: NowPlayingLayout = NowPlayingLayout.CLASSIC,
    val excludedFolders: Set<String> = emptySet(),
    val equalizer: EqualizerConfig = EqualizerConfig()
)

data class LyricLine(
    val timeMs: Long,
    val text: String
)

data class SongLyrics(
    val trackName: String,
    val artistName: String,
    val syncedLines: List<LyricLine> = emptyList(),
    val plainLyrics: String? = null,
    val instrumental: Boolean = false,
    val hasLyrics: Boolean = syncedLines.isNotEmpty() || !plainLyrics.isNullOrBlank() || instrumental
)
