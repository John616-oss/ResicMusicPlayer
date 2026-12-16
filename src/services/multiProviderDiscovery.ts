import type {
  OnlineTrackResult,
  SearchFilter,
  SearchHistoryItem,
  SearchProviderFilter,
  Song,
} from '../types/music';
import { formatDuration } from '../utils/musicEngine';
import { deriveRecommendationSeeds } from '../utils/youtubeMusic';
import {
  apiProtection,
  ApiProtectionError,
  ApiProtectionRegistry,
  type HttpFetcher,
} from './apiProtection';
import {
  buildFreshAudiusStreamUrl,
  clearAudiusCaches,
  getAudiusPlaylistTracks,
  searchAudiusPlaylists,
  searchAudiusTracks,
} from './audiusClient';
import {
  clearJamendoCaches,
  getConfiguredJamendoClientId,
  getJamendoPlaylistTracks,
  JamendoClientError,
  resolveFreshJamendoStreamUrl,
  searchJamendoPlaylists,
  searchJamendoTracks,
} from './jamendoClient';

export interface UnifiedSearchResponse {
  items: OnlineTrackResult[];
  providerUsed: 'audius' | 'jamendo' | 'hybrid' | 'none';
  fallbackTriggered: boolean;
  notice: string | null;
  errorMessage: string | null;
}

export interface UnifiedSearchOptions {
  providerFilter?: SearchProviderFilter;
  contentFilter?: SearchFilter;
  limit?: number;
  signal?: AbortSignal;
  forceRefresh?: boolean;
  fetcher?: HttpFetcher;
  registry?: ApiProtectionRegistry;
  jamendoClientId?: string;
  audiusAppName?: string;
  audiusDiscoveryHost?: string;
}

const STREAM_URL_FRESH_WINDOW_MS = 10 * 60 * 1000; // Refresh remote stream URLs after 10 min

function normalizeTrackToken(value: string): string {
  return value
    .toLowerCase()
    .replace(/\([^)]*\)|\[[^\]]*\]/g, ' ')
    .replace(/[^a-z0-9\s]/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

export function scoreTrackRelevance(track: OnlineTrackResult, query: string): number {
  const qTokens = normalizeTrackToken(query)
    .split(' ')
    .filter((t) => t.length >= 2);
  const titleNorm = normalizeTrackToken(track.title);
  const artistNorm = normalizeTrackToken(track.artist);
  const queryNorm = normalizeTrackToken(query);

  let score = 0;
  if (titleNorm === queryNorm || artistNorm === queryNorm) score += 60;
  if (titleNorm.includes(queryNorm)) score += 32;
  if (artistNorm.includes(queryNorm)) score += 26;

  for (const tok of qTokens) {
    if (titleNorm.includes(tok)) score += 12;
    if (artistNorm.includes(tok)) score += 10;
  }

  // Prefer playable full tracks over previews or unavailable items
  if (track.playbackTier === 'full') score += 25;
  else if (track.playbackTier === 'preview') score += 8;
  else score -= 40;

  // Prefer primary provider slightly on exact ties
  if (track.provider === 'audius') score += 3;

  return score;
}

/**
 * Deduplicate normalized tracks across Audius and Jamendo by (normalized title + artist + close duration),
 * preserving the playable or higher-relevance version cleanly.
 */
export function deduplicateOnlineTracks(tracks: OnlineTrackResult[]): OnlineTrackResult[] {
  const buckets = new Map<string, OnlineTrackResult[]>();

  const tierRank = (tier: OnlineTrackResult['playbackTier']) =>
    tier === 'full' ? 3 : tier === 'preview' ? 2 : 1;

  for (const track of tracks) {
    const titleKey = normalizeTrackToken(track.title);
    const artistKey = normalizeTrackToken(track.artist);
    const baseKey = `${track.category}|${titleKey}|${artistKey}`;
    const bucket = buckets.get(baseKey);

    if (!bucket) {
      buckets.set(baseKey, [track]);
      continue;
    }

    const matchIndex = bucket.findIndex(
      (existing) =>
        existing.durationSec === 0 ||
        track.durationSec === 0 ||
        Math.abs(existing.durationSec - track.durationSec) <= 6
    );

    if (matchIndex === -1) {
      bucket.push(track);
      continue;
    }

    const existing = bucket[matchIndex];
    const existingRank = tierRank(existing.playbackTier);
    const nextRank = tierRank(track.playbackTier);
    if (
      nextRank > existingRank ||
      (nextRank === existingRank && (track.relevanceScore ?? 0) > (existing.relevanceScore ?? 0))
    ) {
      bucket[matchIndex] = track;
    }
  }

  return Array.from(buckets.values()).flat();
}

function rankAndDedupe(tracks: OnlineTrackResult[], query: string): OnlineTrackResult[] {
  const scored = tracks.map((t) => ({
    ...t,
    relevanceScore: scoreTrackRelevance(t, query),
  }));
  return deduplicateOnlineTracks(scored).sort(
    (a, b) => (b.relevanceScore ?? 0) - (a.relevanceScore ?? 0)
  );
}

/**
 * Unified Multi-Provider Search with Smart Fallback:
 * - Provider = 'audius': query Audius only.
 * - Provider = 'jamendo': query Jamendo only.
 * - Provider = 'all':
 *   1. Try Primary (Audius).
 *   2. If Audius returns HTTP 429 / circuit OPEN / error (or returns fewer than 4 hits and Jamendo is healthy & configured),
 *      gracefully fall back to / supplement with Secondary (Jamendo) WITHOUT looping back to rate-limited Audius.
 *   3. Deduplicate & sort by relevance.
 */
export async function searchUnifiedMusic(
  rawQuery: string,
  options: UnifiedSearchOptions = {}
): Promise<UnifiedSearchResponse> {
  const query = rawQuery.trim();
  if (!query) {
    return {
      items: [],
      providerUsed: 'none',
      fallbackTriggered: false,
      notice: null,
      errorMessage: null,
    };
  }

  const registry = options.registry ?? apiProtection;
  const providerFilter = options.providerFilter ?? 'all';
  const contentFilter = options.contentFilter ?? 'all';
  const limit = options.limit ?? 15;
  const jamendoKey = (options.jamendoClientId ?? getConfiguredJamendoClientId()).trim();

  const runAudius = async () => {
    if (contentFilter === 'playlists') {
      return searchAudiusPlaylists(query, limit, {
        signal: options.signal,
        forceRefresh: options.forceRefresh,
        fetcher: options.fetcher,
        registry,
        appName: options.audiusAppName,
        discoveryHost: options.audiusDiscoveryHost,
      });
    }
    return searchAudiusTracks(query, limit, {
      signal: options.signal,
      forceRefresh: options.forceRefresh,
      fetcher: options.fetcher,
      registry,
      appName: options.audiusAppName,
      discoveryHost: options.audiusDiscoveryHost,
    });
  };

  const runJamendo = async () => {
    if (contentFilter === 'playlists') {
      return searchJamendoPlaylists(query, limit, {
        signal: options.signal,
        forceRefresh: options.forceRefresh,
        fetcher: options.fetcher,
        registry,
        clientId: jamendoKey,
      });
    }
    return searchJamendoTracks(query, limit, {
      signal: options.signal,
      forceRefresh: options.forceRefresh,
      fetcher: options.fetcher,
      registry,
      clientId: jamendoKey,
    });
  };

  if (providerFilter === 'audius') {
    try {
      const res = await runAudius();
      return {
        items: rankAndDedupe(res.items, query),
        providerUsed: 'audius',
        fallbackTriggered: false,
        notice: res.notice,
        errorMessage: null,
      };
    } catch (err) {
      if (err instanceof DOMException && err.name === 'AbortError') throw err;
      return {
        items: [],
        providerUsed: 'none',
        fallbackTriggered: false,
        notice: null,
        errorMessage: err instanceof Error ? err.message : 'Unable to search Audius right now.',
      };
    }
  }

  if (providerFilter === 'jamendo') {
    try {
      const res = await runJamendo();
      return {
        items: rankAndDedupe(res.items, query),
        providerUsed: 'jamendo',
        fallbackTriggered: false,
        notice: res.notice,
        errorMessage: null,
      };
    } catch (err) {
      if (err instanceof DOMException && err.name === 'AbortError') throw err;
      return {
        items: [],
        providerUsed: 'none',
        fallbackTriggered: false,
        notice: null,
        errorMessage: err instanceof Error ? err.message : 'Unable to search Jamendo right now.',
      };
    }
  }

  // Unified mode ('all'): Primary = Audius -> Smart Fallback/Supplement = Jamendo
  let audiusItems: OnlineTrackResult[] = [];
  let audiusNotice: string | null = null;
  let audiusError: string | null = null;
  let audiusRateLimitedOrFailed = false;

  try {
    const audiusRes = await runAudius();
    audiusItems = audiusRes.items;
    audiusNotice = audiusRes.notice;
  } catch (err) {
    if (err instanceof DOMException && err.name === 'AbortError') throw err;
    audiusRateLimitedOrFailed = true;
    audiusError = err instanceof Error ? err.message : 'Audius is temporarily unavailable.';
    // Immediately abort on OFFLINE without calling Jamendo unnecessarily
    if (err instanceof ApiProtectionError && err.code === 'OFFLINE') {
      return {
        items: [],
        providerUsed: 'none',
        fallbackTriggered: false,
        notice: null,
        errorMessage: err.message,
      };
    }
  }

  const shouldTryJamendo =
    Boolean(jamendoKey) &&
    registry.getCooldownRemainingMs('jamendo') === 0 &&
    (audiusRateLimitedOrFailed || audiusItems.length < limit);

  let jamendoItems: OnlineTrackResult[] = [];
  let jamendoNotice: string | null = null;
  let jamendoError: string | null = null;

  if (shouldTryJamendo) {
    try {
      const jamRes = await runJamendo();
      jamendoItems = jamRes.items;
      jamendoNotice = jamRes.notice;
    } catch (err) {
      if (err instanceof DOMException && err.name === 'AbortError') throw err;
      if (!(err instanceof JamendoClientError && err.code === 'MISSING_KEY')) {
        jamendoError = err instanceof Error ? err.message : 'Jamendo unavailable.';
      }
    }
  }

  const combined = rankAndDedupe([...audiusItems, ...jamendoItems], query);
  if (combined.length > 0) {
    const fallbackNotice =
      audiusRateLimitedOrFailed && jamendoItems.length > 0
        ? `Audius unavailable — showing Jamendo fallback results. ${audiusError ?? ''}`.trim()
        : audiusNotice ?? jamendoNotice;

    const providerUsed =
      audiusItems.length > 0 && jamendoItems.length > 0
        ? 'hybrid'
        : audiusItems.length > 0
        ? 'audius'
        : 'jamendo';

    return {
      items: combined,
      providerUsed,
      fallbackTriggered: audiusRateLimitedOrFailed && jamendoItems.length > 0,
      notice: fallbackNotice,
      errorMessage: null,
    };
  }

  return {
    items: [],
    providerUsed: 'none',
    fallbackTriggered: audiusRateLimitedOrFailed,
    notice: null,
    errorMessage:
      audiusError && jamendoError
        ? `Online providers are currently unavailable. ${audiusError}`
        : audiusError ?? jamendoError ?? 'No matching online tracks found.',
  };
}

export async function fetchPlaylistTracksUnified(
  trackOrPlaylist: OnlineTrackResult,
  options: UnifiedSearchOptions = {}
): Promise<OnlineTrackResult[]> {
  if (!trackOrPlaylist.playlistId) return [];
  if (trackOrPlaylist.provider === 'audius') {
    return getAudiusPlaylistTracks(trackOrPlaylist.playlistId, {
      signal: options.signal,
      fetcher: options.fetcher,
      registry: options.registry,
      appName: options.audiusAppName,
      discoveryHost: options.audiusDiscoveryHost,
    });
  }
  if (trackOrPlaylist.provider === 'jamendo') {
    return getJamendoPlaylistTracks(trackOrPlaylist.playlistId, {
      signal: options.signal,
      fetcher: options.fetcher,
      registry: options.registry,
      clientId: options.jamendoClientId,
    });
  }
  return [];
}

/**
 * Converts a unified OnlineTrackResult into a playable ReSic Song without permanently
 * persisting expired stream URLs into storage caches.
 */
export function onlineTrackToSong(track: OnlineTrackResult): Song {
  const sourceKind =
    track.provider === 'audius'
      ? 'audius'
      : track.provider === 'jamendo'
      ? 'jamendo'
      : 'youtube-music';

  return {
    id: track.id,
    title: track.title,
    artist: track.artist,
    album: track.album,
    genre: track.genre,
    duration: track.durationSec > 0 ? track.durationSec : 180,
    artwork: track.artwork,
    sourceKind,
    provider: track.provider,
    externalTrackId: track.externalId,
    playbackTier: track.playbackTier,
    licenseName: track.licenseName,
    permalinkUrl: track.permalinkUrl,
    audioUrl: track.transientStreamUrl,
    streamExpiresAt: track.transientStreamUrl ? Date.now() + STREAM_URL_FRESH_WINDOW_MS : undefined,
    youtubeVideoId: track.videoId,
    youtubePlaylistId: track.playlistId,
    format:
      track.provider === 'audius'
        ? 'Audius Stream'
        : track.provider === 'jamendo'
        ? 'Jamendo MP3'
        : 'YT Music',
    addedAt: Date.now(),
    isLocal: false,
  };
}

/**
 * Lazily resolves or refreshes a fresh HTTPS streaming URL right before playback or upon stream expiry.
 */
export async function resolvePlayableSongStream(
  song: Song,
  options: {
    forceRefresh?: boolean;
    signal?: AbortSignal;
    fetcher?: HttpFetcher;
    registry?: ApiProtectionRegistry;
    jamendoClientId?: string;
    audiusAppName?: string;
    audiusDiscoveryHost?: string;
  } = {}
): Promise<Song> {
  if (song.playbackTier === 'unavailable') {
    throw new Error('This track is marked unavailable or stream-restricted by the provider.');
  }

  const registry = options.registry ?? apiProtection;
  const now = registry.now();
  const hasFreshUrl =
    !options.forceRefresh &&
    Boolean(song.audioUrl) &&
    song.audioUrl!.startsWith('https://') &&
    (!song.streamExpiresAt || song.streamExpiresAt > now);

  if (hasFreshUrl) {
    return song;
  }

  if (song.sourceKind === 'audius' || song.provider === 'audius') {
    const extId = song.externalTrackId || song.id.replace(/^audius-track-/, '');
    const freshUrl = await buildFreshAudiusStreamUrl(extId, {
      signal: options.signal,
      fetcher: options.fetcher,
      registry,
      appName: options.audiusAppName,
      discoveryHost: options.audiusDiscoveryHost,
    });
    return {
      ...song,
      audioUrl: freshUrl,
      streamExpiresAt: now + STREAM_URL_FRESH_WINDOW_MS,
    };
  }

  if (song.sourceKind === 'jamendo' || song.provider === 'jamendo') {
    const extId = song.externalTrackId || song.id.replace(/^jamendo-track-/, '');
    const freshUrl = await resolveFreshJamendoStreamUrl(extId, {
      signal: options.signal,
      fetcher: options.fetcher,
      registry,
      clientId: options.jamendoClientId,
    });
    if (!freshUrl) {
      throw new Error('This Jamendo track has no playable stream URL available.');
    }
    return {
      ...song,
      audioUrl: freshUrl,
      streamExpiresAt: now + STREAM_URL_FRESH_WINDOW_MS,
    };
  }

  return song;
}

export async function fetchHomeDiscoverRecommendations(params: {
  recentSongs: Song[];
  searchHistory: SearchHistoryItem[];
  limit?: number;
  signal?: AbortSignal;
  fetcher?: HttpFetcher;
  registry?: ApiProtectionRegistry;
}): Promise<{ items: OnlineTrackResult[]; seedKey: string; seedLabel: string }> {
  const { recentSongs, searchHistory, limit = 6 } = params;
  const registry = params.registry ?? apiProtection;
  const plan = deriveRecommendationSeeds(recentSongs, searchHistory);

  const collected: OnlineTrackResult[] = [];
  for (const query of plan.queries.slice(0, 2)) {
    const res = await searchUnifiedMusic(query, {
      providerFilter: 'all',
      contentFilter: 'songs',
      limit: 6,
      signal: params.signal,
      fetcher: params.fetcher,
      registry,
    });
    collected.push(...res.items);
  }

  const playedIds = new Set(recentSongs.map((s) => s.id));
  const filtered = deduplicateOnlineTracks(collected)
    .filter((t) => t.playbackTier !== 'unavailable' && !playedIds.has(t.id))
    .slice(0, limit);

  return {
    items: filtered.map((t) => ({
      ...t,
      durationLabel: t.durationSec > 0 ? formatDuration(t.durationSec) : t.durationLabel,
    })),
    seedKey: plan.seedKey,
    seedLabel: plan.label,
  };
}

export function stripTransientStreamsForPersistence(tracks: Record<string, Song>): Record<string, Song> {
  const sanitized: Record<string, Song> = {};
  for (const [id, song] of Object.entries(tracks)) {
    if (song.sourceKind === 'audius' || song.sourceKind === 'jamendo') {
      // Never persist ephemeral stream URLs across restarts — re-resolve cleanly on play
      const { audioUrl: _omitUrl, streamExpiresAt: _omitExp, ...rest } = song;
      sanitized[id] = rest;
    } else {
      sanitized[id] = song;
    }
  }
  return sanitized;
}

export function clearMultiProviderDiscoveryCaches(
  registry: ApiProtectionRegistry = apiProtection
): void {
  clearAudiusCaches(registry);
  clearJamendoCaches(registry);
}
