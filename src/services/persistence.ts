import type {
  AppSettings,
  OnlineTrackResult,
  OnlineVideoResult,
  PlaybackHistoryEntry,
  Playlist,
  SearchHistoryItem,
  Song,
} from '../types/music';
import { clearAllLyricsCache } from './lyricsService';
import {
  clearMultiProviderDiscoveryCaches,
  stripTransientStreamsForPersistence,
} from './multiProviderDiscovery';
import { clearYouTubeDiscoveryCaches } from './youtubeDiscovery';

const KEYS = {
  SETTINGS: 'resic_settings_v1',
  PLAYLISTS: 'resic_playlists_v1',
  FAVORITES: 'resic_favorites_v1',
  HISTORY: 'resic_playback_history_v1',
  RECENTLY_PLAYED: 'resic_recently_played_v1',
  SEARCH_HISTORY: 'resic_search_history_v1',
  LAST_PLAYED: 'resic_last_played_v1',
  YOUTUBE_TRACKS: 'resic_youtube_tracks_v1',
  RECOMMENDATIONS_CACHE: 'resic_online_recommendations_v1',
} as const;

export interface OnlineRecommendationsCache {
  items: OnlineTrackResult[];
  legacyVideos?: OnlineVideoResult[];
  seedKey: string;
  seedLabel: string;
  fetchedAt: number;
}

export const DEFAULT_SETTINGS: AppSettings = {
  autoPlay: true,
  resumeLastPlayed: true,
  gaplessPlayback: true,
  crossfadeSec: 2,
  defaultShuffle: false,
  defaultRepeat: 'off',
  pureBlackAmoled: true,
  glassIntensity: 68,
  accentColor: 'violet',
  fontStyle: 'modern',
  cornerStyle: 'rounded',
  vinylSkin: 'black',
  dynamicArtworkBackground: true,
  animationsEnabled: true,
  nowPlayingLayout: 'classic',
  excludedFolders: [],
  includedFolders: [],
  equalizer: {
    enabled: true,
    preset: 'Studio Warm',
    bands: [3, 2, 0, 1, 2],
    bassBoost: 24,
    virtualizer: 30,
    playbackSpeed: 1.0,
    balance: 0,
  },
};

function readJson<T>(key: string, fallback: T): T {
  try {
    const raw = localStorage.getItem(key);
    if (!raw) return fallback;
    return JSON.parse(raw) as T;
  } catch {
    return fallback;
  }
}

function writeJson<T>(key: string, value: T): void {
  try {
    localStorage.setItem(key, JSON.stringify(value));
  } catch {
    // Ignore storage quota errors
  }
}

function normalizeNowPlayingLayout(raw: unknown): AppSettings['nowPlayingLayout'] {
  if (raw === 'vinyl') return 'vinyl';
  if (raw === 'cassette') return 'cassette';
  if (raw === 'minimal') return 'minimal';
  if (raw === 'fullscreen' || raw === 'poster' || raw === 'lyrics') return 'fullscreen';
  return 'classic';
}

function normalizeAccentColor(raw: unknown): AppSettings['accentColor'] {
  if (raw === 'blue' || raw === 'silver' || raw === 'adaptive') return raw;
  return 'violet';
}

function normalizeFontStyle(raw: unknown): AppSettings['fontStyle'] {
  if (raw === 'editorial' || raw === 'geometric' || raw === 'mono') return raw;
  return 'modern';
}

function normalizeCornerStyle(raw: unknown): AppSettings['cornerStyle'] {
  if (raw === 'sharp' || raw === 'balanced' || raw === 'ultra') return raw;
  return 'rounded';
}

function normalizeVinylSkin(raw: unknown): AppSettings['vinylSkin'] {
  if (raw === 'gold' || raw === 'ice' || raw === 'neon') return raw;
  return 'black';
}

export function loadSettings(): AppSettings {
  const saved = readJson<Partial<AppSettings>>(KEYS.SETTINGS, {});
  return {
    ...DEFAULT_SETTINGS,
    ...saved,
    accentColor: normalizeAccentColor(saved.accentColor),
    fontStyle: normalizeFontStyle(saved.fontStyle),
    cornerStyle: normalizeCornerStyle(saved.cornerStyle),
    vinylSkin: normalizeVinylSkin(saved.vinylSkin),
    nowPlayingLayout: normalizeNowPlayingLayout(saved.nowPlayingLayout),
    equalizer: {
      ...DEFAULT_SETTINGS.equalizer,
      ...(saved.equalizer ?? {}),
    },
  };
}

export function saveSettings(settings: AppSettings): void {
  writeJson(KEYS.SETTINGS, settings);
}

const isDemoSongId = (id: string) => id.startsWith('resic-track-');

export function loadPlaylists(fallback: Playlist[]): Playlist[] {
  const saved = readJson<Playlist[] | null>(KEYS.PLAYLISTS, null);
  if (!Array.isArray(saved)) return fallback;
  return saved
    .map((pl) => ({
      ...pl,
      songIds: Array.isArray(pl.songIds) ? pl.songIds.filter((id) => !isDemoSongId(id)) : [],
    }))
    .filter(
      (pl) =>
        !(
          (pl.id === 'pl-midnight-focus' || pl.id === 'pl-hi-res-vinyl') &&
          pl.songIds.length === 0
        )
    );
}

export function savePlaylists(playlists: Playlist[]): void {
  writeJson(KEYS.PLAYLISTS, playlists);
}

export function loadFavorites(): string[] {
  const saved = readJson<string[]>(KEYS.FAVORITES, []);
  return Array.isArray(saved) ? saved.filter((id) => !isDemoSongId(id)) : [];
}

export function saveFavorites(ids: string[]): void {
  writeJson(KEYS.FAVORITES, ids);
}

export function loadPlaybackHistory(): PlaybackHistoryEntry[] {
  const saved = readJson<PlaybackHistoryEntry[] | null>(KEYS.HISTORY, null);
  if (!Array.isArray(saved)) return [];
  return saved.filter((entry) => !isDemoSongId(entry.songId));
}

export function savePlaybackHistory(history: PlaybackHistoryEntry[]): void {
  writeJson(KEYS.HISTORY, history.slice(0, 500));
}

export function loadRecentlyPlayed(): string[] {
  const saved = readJson<string[] | null>(KEYS.RECENTLY_PLAYED, null);
  if (!Array.isArray(saved)) return [];
  return saved.filter((id) => !isDemoSongId(id));
}

export function saveRecentlyPlayed(songIds: string[]): void {
  writeJson(KEYS.RECENTLY_PLAYED, songIds.slice(0, 30));
}

export function loadSearchHistory(): SearchHistoryItem[] {
  return readJson<SearchHistoryItem[]>(KEYS.SEARCH_HISTORY, []);
}

export function saveSearchHistory(items: SearchHistoryItem[]): void {
  writeJson(KEYS.SEARCH_HISTORY, items.slice(0, 15));
}

export function loadLastPlayed(): { songId: string; positionSec: number } | null {
  const saved = readJson<{ songId: string; positionSec: number } | null>(KEYS.LAST_PLAYED, null);
  if (!saved || isDemoSongId(saved.songId)) return null;
  return saved;
}

export function saveLastPlayed(songId: string, positionSec: number): void {
  writeJson(KEYS.LAST_PLAYED, { songId, positionSec });
}

export function loadYoutubeTracks(): Record<string, Song> {
  const saved = readJson<Record<string, Song> | null>(KEYS.YOUTUBE_TRACKS, null);
  return saved && typeof saved === 'object' ? saved : {};
}

export function saveYoutubeTracks(tracks: Record<string, Song>): void {
  const sanitized = stripTransientStreamsForPersistence(tracks);
  const entries = Object.entries(sanitized)
    .sort(([, a], [, b]) => (b.addedAt ?? 0) - (a.addedAt ?? 0))
    .slice(0, 60);
  writeJson(KEYS.YOUTUBE_TRACKS, Object.fromEntries(entries));
}

export function loadOnlineRecommendationsCache(): OnlineRecommendationsCache | null {
  const saved = readJson<OnlineRecommendationsCache | null>(KEYS.RECOMMENDATIONS_CACHE, null);
  if (!saved || !Array.isArray(saved.items)) return null;
  const normalizedItems: OnlineTrackResult[] = saved.items.map((item) => {
    const raw = item as unknown as Record<string, unknown>;
    if (typeof raw.providerLabel === 'string' && typeof raw.artwork === 'string') {
      return item;
    }
    const vid = typeof raw.videoId === 'string' ? raw.videoId : String(raw.id ?? '');
    return {
      id: String(raw.id ?? vid),
      externalId: vid,
      provider: 'youtube-music',
      providerLabel: 'YouTube Music',
      title: String(raw.title ?? 'Online Track'),
      artist: String(raw.channelTitle ?? 'Artist'),
      album: 'YouTube Music',
      genre: 'YouTube Music',
      durationSec: 0,
      durationLabel: String(raw.durationLabel ?? 'Track'),
      artwork: String(raw.thumbnail ?? ''),
      playbackTier: 'full',
      category: 'Song',
      videoId: vid,
      playlistId: typeof raw.playlistId === 'string' ? raw.playlistId : undefined,
    };
  });
  return {
    ...saved,
    items: normalizedItems,
  };
}

export function saveOnlineRecommendationsCache(cache: OnlineRecommendationsCache): void {
  writeJson(KEYS.RECOMMENDATIONS_CACHE, cache);
}

export function estimateStorageBytes(): number {
  let total = 0;
  try {
    for (let i = 0; i < localStorage.length; i += 1) {
      const k = localStorage.key(i);
      if (k && k.startsWith('resic_')) {
        const v = localStorage.getItem(k) ?? '';
        total += (k.length + v.length) * 2;
      }
    }
  } catch {
    return 0;
  }
  return total;
}

export function clearNonEssentialCache(): void {
  try {
    localStorage.removeItem(KEYS.SEARCH_HISTORY);
    localStorage.removeItem(KEYS.RECENTLY_PLAYED);
    localStorage.removeItem(KEYS.RECOMMENDATIONS_CACHE);
    clearMultiProviderDiscoveryCaches();
    clearYouTubeDiscoveryCaches();
    clearAllLyricsCache();
  } catch {
    // ignore
  }
}
