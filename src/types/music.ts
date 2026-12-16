export type NavTab = 'home' | 'library' | 'local' | 'search';

export type NowPlayingLayout = 'classic' | 'vinyl' | 'cassette' | 'minimal' | 'fullscreen';

export type RepeatMode = 'off' | 'all' | 'one';

export type SortField = 'title' | 'artist' | 'album' | 'addedAt';

export type AccentColor = 'violet' | 'blue' | 'silver' | 'adaptive';

export type FontStyleProfile = 'modern' | 'editorial' | 'geometric' | 'mono';

export type CornerShapeStyle = 'sharp' | 'balanced' | 'rounded' | 'ultra';

export type VinylSkin = 'black' | 'gold' | 'ice' | 'neon';

export type SearchFilter = 'all' | 'songs' | 'artists' | 'albums' | 'playlists' | 'videos';

export type SearchProviderFilter = 'all' | 'audius' | 'jamendo';

export type MusicProviderId = 'audius' | 'jamendo' | 'youtube-music' | 'local';

export type PlaybackAccessTier = 'full' | 'preview' | 'unavailable';

export type AudioSourceKind =
  | 'local-file'
  | 'audius'
  | 'jamendo'
  | 'synthesized-studio'
  | 'licensed-stream'
  | 'youtube-music';

export interface Song {
  id: string;
  title: string;
  artist: string;
  album: string;
  genre: string;
  duration: number; // seconds
  artwork: string;
  sourceKind: AudioSourceKind;
  provider?: MusicProviderId;
  externalTrackId?: string;
  playbackTier?: PlaybackAccessTier;
  licenseName?: string;
  permalinkUrl?: string;
  audioUrl?: string;
  streamExpiresAt?: number;
  youtubeVideoId?: string;
  youtubePlaylistId?: string;
  synthSeed?: {
    rootHz: number;
    scale: number[];
    tempoBpm: number;
    timbre: 'warm-pad' | 'analog-keys' | 'sub-pulse' | 'glass-arp';
  };
  format: string;
  bitrate?: string;
  sampleRate?: string;
  fileSizeBytes?: number;
  folderPath?: string;
  addedAt: number;
  isLocal: boolean;
}

export interface Playlist {
  id: string;
  name: string;
  description: string;
  songIds: string[];
  artwork?: string;
  createdAt: number;
}

export interface PlaybackHistoryEntry {
  id: string;
  songId: string;
  playedAt: number;
  durationListenedSec: number;
}

export interface SearchHistoryItem {
  id: string;
  query: string;
  searchedAt: number;
}

export interface OnlineTrackResult {
  id: string;
  externalId: string;
  provider: Exclude<MusicProviderId, 'local'>;
  providerLabel: string;
  title: string;
  artist: string;
  artistId?: string;
  album: string;
  albumId?: string;
  genre: string;
  durationSec: number;
  durationLabel: string;
  artwork: string;
  playbackTier: PlaybackAccessTier;
  category: 'Song' | 'Playlist' | 'Artist' | 'Album' | 'Music Video';
  licenseName?: string;
  permalinkUrl?: string;
  /** Transient stream URL resolved from API; never cached permanently as an immortal link. */
  transientStreamUrl?: string;
  streamResolvedAt?: number;
  videoId?: string;
  playlistId?: string;
  relevanceScore?: number;
  trackCount?: number;
}

export interface OnlineVideoResult {
  id: string;
  videoId: string;
  playlistId?: string;
  title: string;
  channelTitle: string;
  thumbnail: string;
  publishedAt: string;
  durationLabel: string;
  category: 'Song' | 'Music Video' | 'Artist' | 'Playlist';
  isYouTubeMusicTrack?: boolean;
  description: string;
}

export interface EqualizerSettings {
  enabled: boolean;
  preset: string;
  bands: [number, number, number, number, number]; // 60Hz, 230Hz, 910Hz, 3.6kHz, 14kHz in dB (-12 to +12)
  bassBoost: number; // 0 to 100
  virtualizer: number; // 0 to 100
  playbackSpeed: number; // 0.5 to 2.0
  balance: number; // -1.0 (L) to +1.0 (R)
}

export interface AppSettings {
  // Playback
  autoPlay: boolean;
  resumeLastPlayed: boolean;
  gaplessPlayback: boolean;
  crossfadeSec: number; // 0 to 12
  defaultShuffle: boolean;
  defaultRepeat: RepeatMode;
  // Appearance
  pureBlackAmoled: boolean;
  glassIntensity: number; // 20 to 100
  accentColor: AccentColor;
  fontStyle: FontStyleProfile;
  cornerStyle: CornerShapeStyle;
  vinylSkin: VinylSkin;
  dynamicArtworkBackground: boolean;
  animationsEnabled: boolean;
  nowPlayingLayout: NowPlayingLayout;
  // Local Music
  excludedFolders: string[];
  includedFolders: string[];
  // Audio
  equalizer: EqualizerSettings;
}

export interface ListeningStats {
  totalMinutes: number;
  totalSongsPlayed: number;
  uniqueArtistsCount: number;
  topGenre: string;
  topArtist: string;
}
