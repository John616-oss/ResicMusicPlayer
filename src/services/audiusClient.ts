import { CURATED_YOUTUBE_DISCOVERY } from '../data/catalog';
import type { OnlineTrackResult, PlaybackAccessTier } from '../types/music';
import { formatDuration } from '../utils/musicEngine';
import {
  apiProtection,
  ApiProtectionError,
  ApiProtectionRegistry,
  formatFriendlyCooldownMessage,
  normalizeQueryKey,
  PersistentTtlCache,
  type HttpFetcher,
} from './apiProtection';

const AUDIUS_DISCOVERY_INDEX = 'https://api.audius.co/';
const FALLBACK_AUDIUS_HOSTS = [
  'https://discoveryprovider.audius.co',
  'https://discoveryprovider2.audius.co',
  'https://discoveryprovider3.audius.co',
];

const AUDIUS_SEARCH_CACHE_KEY = 'resic_audius_search_cache_v1';
const AUDIUS_META_CACHE_KEY = 'resic_audius_meta_cache_v1';
const SEARCH_FRESH_TTL_MS = 6 * 60 * 60 * 1000; // 6 hours
const SEARCH_STALE_TTL_MS = 24 * 60 * 60 * 1000; // 24 hours
const META_FRESH_TTL_MS = 6 * 60 * 60 * 1000;
const HOST_CACHE_TTL_MS = 15 * 60 * 1000;

interface AudiusUserDto {
  id?: string;
  name?: string;
  handle?: string;
  is_verified?: boolean;
  profile_picture?: {
    '150x150'?: string;
    '480x480'?: string;
    '1000x1000'?: string;
  };
}

interface AudiusTrackDto {
  id?: string;
  title?: string;
  genre?: string;
  mood?: string;
  duration?: number;
  permalink?: string;
  play_count?: number;
  is_streamable?: boolean;
  is_stream_gated?: boolean;
  stream_conditions?: unknown;
  access?: {
    stream?: boolean;
    download?: boolean;
  };
  artwork?: {
    '150x150'?: string;
    '480x480'?: string;
    '1000x1000'?: string;
  };
  user?: AudiusUserDto;
}

interface AudiusPlaylistDto {
  id?: string;
  playlist_name?: string;
  description?: string;
  permalink?: string;
  track_count?: number;
  artwork?: {
    '150x150'?: string;
    '480x480'?: string;
    '1000x1000'?: string;
  };
  user?: AudiusUserDto;
}

export interface AudiusSearchResult {
  items: OnlineTrackResult[];
  fromCache: boolean;
  staleFallback: boolean;
  notice: string | null;
}

export interface AudiusRequestOptions {
  signal?: AbortSignal;
  forceRefresh?: boolean;
  fetcher?: HttpFetcher;
  registry?: ApiProtectionRegistry;
  appName?: string;
  discoveryHost?: string;
}

const searchCachesByRegistry = new WeakMap<
  ApiProtectionRegistry,
  PersistentTtlCache<OnlineTrackResult[]>
>();
const metaCachesByRegistry = new WeakMap<
  ApiProtectionRegistry,
  PersistentTtlCache<OnlineTrackResult>
>();
const resolvedHostsByRegistry = new WeakMap<
  ApiProtectionRegistry,
  { host: string; expiresAt: number }
>();

function getSearchCache(registry: ApiProtectionRegistry) {
  let cache = searchCachesByRegistry.get(registry);
  if (!cache) {
    cache = new PersistentTtlCache(AUDIUS_SEARCH_CACHE_KEY, registry.storage, registry.now, 60);
    searchCachesByRegistry.set(registry, cache);
  }
  return cache;
}

function getMetaCache(registry: ApiProtectionRegistry) {
  let cache = metaCachesByRegistry.get(registry);
  if (!cache) {
    cache = new PersistentTtlCache(AUDIUS_META_CACHE_KEY, registry.storage, registry.now, 120);
    metaCachesByRegistry.set(registry, cache);
  }
  return cache;
}

export function clearAudiusCaches(registry: ApiProtectionRegistry = apiProtection): void {
  getSearchCache(registry).clear();
  getMetaCache(registry).clear();
  resolvedHostsByRegistry.delete(registry);
}

export function getConfiguredAudiusAppName(): string {
  const env = (import.meta as { env?: Record<string, string | undefined> }).env;
  const configured = env?.VITE_AUDIUS_APP_NAME ?? '';
  return configured.trim() || 'ReSicMusicPlayer';
}

function pickHttpsArtwork(
  art?: { '150x150'?: string; '480x480'?: string; '1000x1000'?: string },
  fallbackIndex = 0
): string {
  const candidate = art?.['1000x1000'] ?? art?.['480x480'] ?? art?.['150x150'] ?? '';
  if (candidate.startsWith('https://')) return candidate;
  if (candidate.startsWith('http://')) return `https://${candidate.slice('http://'.length)}`;
  return CURATED_YOUTUBE_DISCOVERY[fallbackIndex % CURATED_YOUTUBE_DISCOVERY.length].thumbnail;
}

function determineAudiusTier(dto: AudiusTrackDto): PlaybackAccessTier {
  if (!dto.id) return 'unavailable';
  if (dto.is_streamable === false) return 'unavailable';
  if (dto.is_stream_gated === true) return 'unavailable';
  if (dto.stream_conditions) return 'unavailable';
  if (dto.access && dto.access.stream === false) return 'unavailable';
  return 'full';
}

export function mapAudiusTrackDto(dto: AudiusTrackDto, index = 0): OnlineTrackResult | null {
  const trackId = dto.id?.trim();
  if (!trackId) return null;
  const durationSec = Math.max(0, Math.round(Number(dto.duration ?? 0)));
  const tier = determineAudiusTier(dto);
  const permalink = dto.permalink
    ? dto.permalink.startsWith('http')
      ? dto.permalink
      : `https://audius.co${dto.permalink.startsWith('/') ? '' : '/'}${dto.permalink}`
    : undefined;

  return {
    id: `audius-track-${trackId}`,
    externalId: trackId,
    provider: 'audius',
    providerLabel: 'Audius',
    title: (dto.title ?? 'Untitled Track').trim(),
    artist: (dto.user?.name || dto.user?.handle || 'Audius Artist').trim(),
    artistId: dto.user?.id?.trim() || undefined,
    album: (dto.mood || dto.genre || 'Audius Independent').trim(),
    genre: (dto.genre || 'Audius').trim(),
    durationSec,
    durationLabel: durationSec > 0 ? formatDuration(durationSec) : 'Track',
    artwork: pickHttpsArtwork(dto.artwork ?? dto.user?.profile_picture, index),
    playbackTier: tier,
    category: 'Song',
    licenseName: tier === 'full' ? 'Audius Free Stream' : 'Stream Restricted',
    permalinkUrl: permalink,
  };
}

export function mapAudiusPlaylistDto(dto: AudiusPlaylistDto, index = 0): OnlineTrackResult | null {
  const playlistId = dto.id?.trim();
  if (!playlistId) return null;
  const count = Number(dto.track_count ?? 0);
  return {
    id: `audius-pl-${playlistId}`,
    externalId: playlistId,
    provider: 'audius',
    providerLabel: 'Audius',
    title: (dto.playlist_name ?? 'Audius Playlist').trim(),
    artist: (dto.user?.name || dto.user?.handle || 'Audius Curator').trim(),
    artistId: dto.user?.id?.trim() || undefined,
    album: 'Audius Playlist',
    genre: 'Playlist',
    durationSec: 0,
    durationLabel: count > 0 ? `${count} tracks` : 'Playlist',
    artwork: pickHttpsArtwork(dto.artwork ?? dto.user?.profile_picture, index + 1),
    playbackTier: 'full',
    category: 'Playlist',
    playlistId,
    trackCount: count,
    licenseName: 'Audius Playlist',
  };
}

export async function resolveAudiusDiscoveryHost(
  options: AudiusRequestOptions = {}
): Promise<string> {
  if (options.discoveryHost && options.discoveryHost.startsWith('https://')) {
    return options.discoveryHost.replace(/\/+$/, '');
  }
  const registry = options.registry ?? apiProtection;
  const cached = resolvedHostsByRegistry.get(registry);
  if (cached && cached.expiresAt > registry.now()) {
    return cached.host;
  }

  try {
    const res = await registry.executeHttpJson<{ data?: string[] }>('audius', {
      url: AUDIUS_DISCOVERY_INDEX,
      flightKey: 'audius:discovery-hosts',
      signal: options.signal,
      fetcher: options.fetcher,
    });
    const candidates = (res?.data ?? []).filter(
      (u) => typeof u === 'string' && u.startsWith('https://')
    );
    if (candidates.length > 0) {
      const idx = Math.floor(registry.random() * candidates.length) % candidates.length;
      const chosen = candidates[idx].replace(/\/+$/, '');
      resolvedHostsByRegistry.set(registry, {
        host: chosen,
        expiresAt: registry.now() + HOST_CACHE_TTL_MS,
      });
      return chosen;
    }
  } catch (err) {
    if (err instanceof DOMException && err.name === 'AbortError') throw err;
    if (err instanceof ApiProtectionError && err.code === 'OFFLINE') throw err;
  }

  const fallback = FALLBACK_AUDIUS_HOSTS[0];
  resolvedHostsByRegistry.set(registry, {
    host: fallback,
    expiresAt: registry.now() + 2 * 60 * 1000,
  });
  return fallback;
}

export async function buildFreshAudiusStreamUrl(
  trackId: string,
  options: AudiusRequestOptions = {}
): Promise<string> {
  const host = await resolveAudiusDiscoveryHost(options);
  const appName = encodeURIComponent(options.appName ?? getConfiguredAudiusAppName());
  return `${host}/v1/tracks/${encodeURIComponent(trackId)}/stream?app_name=${appName}`;
}

export async function searchAudiusTracks(
  rawQuery: string,
  limit = 15,
  options: AudiusRequestOptions = {}
): Promise<AudiusSearchResult> {
  const registry = options.registry ?? apiProtection;
  const query = rawQuery.trim();
  const normalized = normalizeQueryKey(query);
  const cacheKey = `tracks|${normalized}|${limit}`;
  const searchCache = getSearchCache(registry);

  if (!options.forceRefresh) {
    const fresh = searchCache.getFresh(cacheKey);
    if (fresh) {
      return {
        items: fresh,
        fromCache: true,
        staleFallback: false,
        notice: null,
      };
    }
  }

  const stale = searchCache.getStale(cacheKey);
  const cooldownMs = registry.getCooldownRemainingMs('audius');
  if (cooldownMs > 0) {
    const notice = formatFriendlyCooldownMessage('audius', cooldownMs);
    if (stale) {
      return { items: stale, fromCache: true, staleFallback: true, notice };
    }
    throw new ApiProtectionError({
      provider: 'audius',
      code: 'CIRCUIT_OPEN',
      message: notice,
      retryAfterMs: cooldownMs,
      fromCooldown: true,
    });
  }

  try {
    return await registry.runSingleFlight(
      'audius',
      `audius-search:${cacheKey}`,
      options.signal,
      async (sharedSignal) => {
        if (!options.forceRefresh) {
          const freshAgain = searchCache.getFresh(cacheKey);
          if (freshAgain) {
            return { items: freshAgain, fromCache: true, staleFallback: false, notice: null };
          }
        }

        const host = await resolveAudiusDiscoveryHost({ ...options, signal: sharedSignal });
        const appName = options.appName ?? getConfiguredAudiusAppName();
        const url = new URL(`${host}/v1/tracks/search`);
        url.searchParams.set('query', query);
        url.searchParams.set('app_name', appName);

        const payload = await registry.executeHttpJson<{ data?: AudiusTrackDto[] }>('audius', {
          url: url.toString(),
          flightKey: `audius-http:${cacheKey}`,
          signal: sharedSignal,
          fetcher: options.fetcher,
        });

        const mapped = (payload?.data ?? [])
          .map((dto, idx) => mapAudiusTrackDto(dto, idx))
          .filter((item): item is OnlineTrackResult => item !== null)
          .slice(0, limit);

        const metaCache = getMetaCache(registry);
        for (const item of mapped) {
          metaCache.set(item.externalId, item, META_FRESH_TTL_MS, SEARCH_STALE_TTL_MS);
        }
        searchCache.set(cacheKey, mapped, SEARCH_FRESH_TTL_MS, SEARCH_STALE_TTL_MS);

        return {
          items: mapped,
          fromCache: false,
          staleFallback: false,
          notice: null,
        };
      }
    );
  } catch (err) {
    if (err instanceof DOMException && err.name === 'AbortError') throw err;
    if (stale) {
      return {
        items: stale,
        fromCache: true,
        staleFallback: true,
        notice: `${err instanceof Error ? err.message : 'Audius unavailable'} Showing cached results.`,
      };
    }
    throw err;
  }
}

export async function searchAudiusPlaylists(
  rawQuery: string,
  limit = 10,
  options: AudiusRequestOptions = {}
): Promise<AudiusSearchResult> {
  const registry = options.registry ?? apiProtection;
  const query = rawQuery.trim();
  const normalized = normalizeQueryKey(query);
  const cacheKey = `playlists|${normalized}|${limit}`;
  const searchCache = getSearchCache(registry);

  if (!options.forceRefresh) {
    const fresh = searchCache.getFresh(cacheKey);
    if (fresh) {
      return { items: fresh, fromCache: true, staleFallback: false, notice: null };
    }
  }

  const host = await resolveAudiusDiscoveryHost(options);
  const appName = options.appName ?? getConfiguredAudiusAppName();
  const url = new URL(`${host}/v1/playlists/search`);
  url.searchParams.set('query', query);
  url.searchParams.set('app_name', appName);

  const payload = await registry.executeHttpJson<{ data?: AudiusPlaylistDto[] }>('audius', {
    url: url.toString(),
    flightKey: `audius-pl:${cacheKey}`,
    signal: options.signal,
    fetcher: options.fetcher,
  });

  const mapped = (payload?.data ?? [])
    .map((dto, idx) => mapAudiusPlaylistDto(dto, idx))
    .filter((item): item is OnlineTrackResult => item !== null)
    .slice(0, limit);

  searchCache.set(cacheKey, mapped, SEARCH_FRESH_TTL_MS, SEARCH_STALE_TTL_MS);
  return { items: mapped, fromCache: false, staleFallback: false, notice: null };
}

export async function getAudiusPlaylistTracks(
  playlistId: string,
  options: AudiusRequestOptions = {}
): Promise<OnlineTrackResult[]> {
  const registry = options.registry ?? apiProtection;
  const host = await resolveAudiusDiscoveryHost(options);
  const appName = options.appName ?? getConfiguredAudiusAppName();
  const url = new URL(`${host}/v1/playlists/${encodeURIComponent(playlistId)}/tracks`);
  url.searchParams.set('app_name', appName);

  const payload = await registry.executeHttpJson<{ data?: AudiusTrackDto[] }>('audius', {
    url: url.toString(),
    flightKey: `audius-pl-tracks:${playlistId}`,
    signal: options.signal,
    fetcher: options.fetcher,
  });

  return (payload?.data ?? [])
    .map((dto, idx) => mapAudiusTrackDto(dto, idx))
    .filter((item): item is OnlineTrackResult => item !== null);
}

export async function getAudiusTrackMetadata(
  trackId: string,
  options: AudiusRequestOptions = {}
): Promise<OnlineTrackResult | null> {
  const registry = options.registry ?? apiProtection;
  const metaCache = getMetaCache(registry);
  if (!options.forceRefresh) {
    const cached = metaCache.getFresh(trackId);
    if (cached) return cached;
  }

  const host = await resolveAudiusDiscoveryHost(options);
  const appName = options.appName ?? getConfiguredAudiusAppName();
  const url = new URL(`${host}/v1/tracks/${encodeURIComponent(trackId)}`);
  url.searchParams.set('app_name', appName);

  const payload = await registry.executeHttpJson<{ data?: AudiusTrackDto }>('audius', {
    url: url.toString(),
    flightKey: `audius-track-meta:${trackId}`,
    signal: options.signal,
    fetcher: options.fetcher,
    allow404AsNull: true,
  });

  if (!payload?.data) return null;
  const mapped = mapAudiusTrackDto(payload.data);
  if (mapped) {
    metaCache.set(trackId, mapped, META_FRESH_TTL_MS, SEARCH_STALE_TTL_MS);
  }
  return mapped;
}

export async function getAudiusArtistTracks(
  userId: string,
  options: AudiusRequestOptions = {}
): Promise<OnlineTrackResult[]> {
  const registry = options.registry ?? apiProtection;
  const host = await resolveAudiusDiscoveryHost(options);
  const appName = options.appName ?? getConfiguredAudiusAppName();
  const url = new URL(`${host}/v1/users/${encodeURIComponent(userId)}/tracks`);
  url.searchParams.set('app_name', appName);

  const payload = await registry.executeHttpJson<{ data?: AudiusTrackDto[] }>('audius', {
    url: url.toString(),
    flightKey: `audius-artist-tracks:${userId}`,
    signal: options.signal,
    fetcher: options.fetcher,
  });

  return (payload?.data ?? [])
    .map((dto, idx) => mapAudiusTrackDto(dto, idx))
    .filter((item): item is OnlineTrackResult => item !== null);
}
