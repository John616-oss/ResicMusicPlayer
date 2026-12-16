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

const JAMENDO_API_BASE = 'https://api.jamendo.com/v3.0';
const JAMENDO_SEARCH_CACHE_KEY = 'resic_jamendo_search_cache_v1';
const JAMENDO_META_CACHE_KEY = 'resic_jamendo_meta_cache_v1';
const SEARCH_FRESH_TTL_MS = 6 * 60 * 60 * 1000;
const SEARCH_STALE_TTL_MS = 24 * 60 * 60 * 1000;

interface JamendoHeadersDto {
  status?: string;
  code?: number;
  error_message?: string;
  results_count?: number;
}

interface JamendoTrackDto {
  id?: string;
  name?: string;
  duration?: number;
  artist_id?: string;
  artist_name?: string;
  album_name?: string;
  album_id?: string;
  license_ccurl?: string;
  album_image?: string;
  image?: string;
  audio?: string;
  audiodownload?: string;
  audiodownload_allowed?: boolean;
  prourl?: string;
  shareurl?: string;
  musicinfo?: {
    tags?: {
      genres?: string[];
    };
  };
}

interface JamendoPlaylistDto {
  id?: string;
  name?: string;
  user_name?: string;
  shareurl?: string;
}

export interface JamendoSearchResult {
  items: OnlineTrackResult[];
  fromCache: boolean;
  staleFallback: boolean;
  notice: string | null;
}

export interface JamendoRequestOptions {
  signal?: AbortSignal;
  forceRefresh?: boolean;
  fetcher?: HttpFetcher;
  registry?: ApiProtectionRegistry;
  clientId?: string;
}

const searchCachesByRegistry = new WeakMap<
  ApiProtectionRegistry,
  PersistentTtlCache<OnlineTrackResult[]>
>();
const metaCachesByRegistry = new WeakMap<
  ApiProtectionRegistry,
  PersistentTtlCache<OnlineTrackResult>
>();

function getSearchCache(registry: ApiProtectionRegistry) {
  let cache = searchCachesByRegistry.get(registry);
  if (!cache) {
    cache = new PersistentTtlCache(JAMENDO_SEARCH_CACHE_KEY, registry.storage, registry.now, 60);
    searchCachesByRegistry.set(registry, cache);
  }
  return cache;
}

function getMetaCache(registry: ApiProtectionRegistry) {
  let cache = metaCachesByRegistry.get(registry);
  if (!cache) {
    cache = new PersistentTtlCache(JAMENDO_META_CACHE_KEY, registry.storage, registry.now, 120);
    metaCachesByRegistry.set(registry, cache);
  }
  return cache;
}

export function clearJamendoCaches(registry: ApiProtectionRegistry = apiProtection): void {
  getSearchCache(registry).clear();
  getMetaCache(registry).clear();
}

export function getConfiguredJamendoClientId(): string {
  const env = (import.meta as { env?: Record<string, string | undefined> }).env;
  return (env?.VITE_JAMENDO_CLIENT_ID ?? '').trim();
}

export class JamendoClientError extends Error {
  readonly code: 'MISSING_KEY' | 'RATE_LIMITED' | 'API_ERROR';
  readonly retryAfterMs: number;

  constructor(code: 'MISSING_KEY' | 'RATE_LIMITED' | 'API_ERROR', message: string, retryAfterMs = 0) {
    super(message);
    this.code = code;
    this.retryAfterMs = retryAfterMs;
  }
}

function toSafeHttpsUrl(raw?: string): string | undefined {
  const trimmed = raw?.trim();
  if (!trimmed) return undefined;
  if (trimmed.startsWith('https://')) return trimmed;
  if (trimmed.startsWith('http://')) return `https://${trimmed.slice('http://'.length)}`;
  return undefined;
}

function formatLicenseLabel(licenseUrl?: string, proUrl?: string): string {
  if (proUrl && proUrl.trim().length > 0 && !licenseUrl) {
    return 'Jamendo Licensing';
  }
  if (!licenseUrl) return 'Creative Commons';
  const match = licenseUrl.match(/licenses\/([^/]+)/i);
  if (match?.[1]) {
    return `CC ${match[1].toUpperCase()}`;
  }
  return 'Creative Commons';
}

function determineJamendoTier(dto: JamendoTrackDto, streamUrl?: string): PlaybackAccessTier {
  if (!streamUrl) return 'unavailable';
  const durationSec = Number(dto.duration ?? 0);
  // Jamendo Pro / preview-only items typically lack audiodownload and cap at <= 35s preview
  if (durationSec > 0 && durationSec <= 35 && dto.audiodownload_allowed === false && Boolean(dto.prourl)) {
    return 'preview';
  }
  return 'full';
}

export function mapJamendoTrackDto(
  dto: JamendoTrackDto,
  index = 0,
  resolvedAt = Date.now(),
  includeTransientStream = false
): OnlineTrackResult | null {
  const trackId = dto.id?.trim();
  if (!trackId) return null;
  const durationSec = Math.max(0, Math.round(Number(dto.duration ?? 0)));
  const safeAudio = toSafeHttpsUrl(dto.audio);
  const tier = determineJamendoTier(dto, safeAudio);
  const artwork =
    toSafeHttpsUrl(dto.album_image) ??
    toSafeHttpsUrl(dto.image) ??
    CURATED_YOUTUBE_DISCOVERY[(index + 2) % CURATED_YOUTUBE_DISCOVERY.length].thumbnail;
  const genre = dto.musicinfo?.tags?.genres?.[0] ?? 'Independent';

  return {
    id: `jamendo-track-${trackId}`,
    externalId: trackId,
    provider: 'jamendo',
    providerLabel: 'Jamendo',
    title: (dto.name ?? 'Untitled Track').trim(),
    artist: (dto.artist_name ?? 'Jamendo Artist').trim(),
    artistId: dto.artist_id?.trim() || undefined,
    album: (dto.album_name ?? 'Jamendo Single').trim(),
    albumId: dto.album_id?.trim() || undefined,
    genre,
    durationSec,
    durationLabel: durationSec > 0 ? formatDuration(durationSec) : 'Track',
    artwork,
    playbackTier: tier,
    category: 'Song',
    licenseName: formatLicenseLabel(dto.license_ccurl, dto.prourl),
    permalinkUrl: toSafeHttpsUrl(dto.shareurl),
    // Never store ephemeral stream URL inside persisted search entries; only attach in-memory for immediate playback
    transientStreamUrl: includeTransientStream ? safeAudio : undefined,
    streamResolvedAt: includeTransientStream && safeAudio ? resolvedAt : undefined,
  };
}

function validateJamendoHeaders(headers?: JamendoHeadersDto): void {
  if (!headers || headers.status === 'success' || !headers.code || headers.code === 0) return;
  const detail = headers.error_message || `Jamendo API error (${headers.code})`;
  if (headers.code === 22) {
    throw new JamendoClientError(
      'RATE_LIMITED',
      'Jamendo API rate limit reached. Cooling down briefly while Audius and local tracks stay available.'
    );
  }
  throw new JamendoClientError('API_ERROR', `Jamendo rejected request: ${detail}`);
}

export async function searchJamendoTracks(
  rawQuery: string,
  limit = 15,
  options: JamendoRequestOptions = {}
): Promise<JamendoSearchResult> {
  const registry = options.registry ?? apiProtection;
  const query = rawQuery.trim();
  const normalized = normalizeQueryKey(query);
  const cacheKey = `tracks|${normalized}|${limit}`;
  const searchCache = getSearchCache(registry);

  if (!options.forceRefresh) {
    const fresh = searchCache.getFresh(cacheKey);
    if (fresh) {
      return { items: fresh, fromCache: true, staleFallback: false, notice: null };
    }
  }

  const clientId = (options.clientId ?? getConfiguredJamendoClientId()).trim();
  const stale = searchCache.getStale(cacheKey);
  if (!clientId) {
    if (stale) {
      return {
        items: stale,
        fromCache: true,
        staleFallback: true,
        notice: 'Showing saved Jamendo results (VITE_JAMENDO_CLIENT_ID is not configured).',
      };
    }
    throw new JamendoClientError(
      'MISSING_KEY',
      'Jamendo search requires a free VITE_JAMENDO_CLIENT_ID in .env (from developer.jamendo.com).'
    );
  }

  const cooldownMs = registry.getCooldownRemainingMs('jamendo');
  if (cooldownMs > 0) {
    const notice = formatFriendlyCooldownMessage('jamendo', cooldownMs);
    if (stale) {
      return { items: stale, fromCache: true, staleFallback: true, notice };
    }
    throw new ApiProtectionError({
      provider: 'jamendo',
      code: 'CIRCUIT_OPEN',
      message: notice,
      retryAfterMs: cooldownMs,
      fromCooldown: true,
    });
  }

  try {
    return await registry.runSingleFlight(
      'jamendo',
      `jamendo-search:${cacheKey}`,
      options.signal,
      async (sharedSignal) => {
        if (!options.forceRefresh) {
          const freshAgain = searchCache.getFresh(cacheKey);
          if (freshAgain) {
            return { items: freshAgain, fromCache: true, staleFallback: false, notice: null };
          }
        }

        const url = new URL(`${JAMENDO_API_BASE}/tracks/`);
        url.searchParams.set('client_id', clientId);
        url.searchParams.set('format', 'json');
        url.searchParams.set('limit', String(limit));
        url.searchParams.set('search', query);
        url.searchParams.set('audioformat', 'mp32');
        url.searchParams.set('imagesize', '600');
        url.searchParams.set('include', 'licenses musicinfo');

        const payload = await registry.executeHttpJson<{
          headers?: JamendoHeadersDto;
          results?: JamendoTrackDto[];
        }>('jamendo', {
          url: url.toString(),
          flightKey: `jamendo-http:${cacheKey}`,
          signal: sharedSignal,
          fetcher: options.fetcher,
        });

        validateJamendoHeaders(payload?.headers);

        const nowMs = registry.now();
        // Persisted cache items NEVER store transientStreamUrl as an immortal playback link
        const persistable = (payload?.results ?? [])
          .map((dto, idx) => mapJamendoTrackDto(dto, idx, nowMs, false))
          .filter((item): item is OnlineTrackResult => item !== null);

        // Return immediate transient stream URLs on the live search response
        const liveItems = (payload?.results ?? [])
          .map((dto, idx) => mapJamendoTrackDto(dto, idx, nowMs, true))
          .filter((item): item is OnlineTrackResult => item !== null);

        const metaCache = getMetaCache(registry);
        for (const item of persistable) {
          metaCache.set(item.externalId, item, SEARCH_FRESH_TTL_MS, SEARCH_STALE_TTL_MS);
        }
        searchCache.set(cacheKey, persistable, SEARCH_FRESH_TTL_MS, SEARCH_STALE_TTL_MS);

        return {
          items: liveItems,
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
        notice: `${err instanceof Error ? err.message : 'Jamendo unavailable'} Showing cached results.`,
      };
    }
    throw err;
  }
}

export async function searchJamendoPlaylists(
  rawQuery: string,
  limit = 10,
  options: JamendoRequestOptions = {}
): Promise<JamendoSearchResult> {
  const registry = options.registry ?? apiProtection;
  const clientId = (options.clientId ?? getConfiguredJamendoClientId()).trim();
  if (!clientId) {
    throw new JamendoClientError(
      'MISSING_KEY',
      'Jamendo playlists require VITE_JAMENDO_CLIENT_ID in .env.'
    );
  }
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

  const url = new URL(`${JAMENDO_API_BASE}/playlists/`);
  url.searchParams.set('client_id', clientId);
  url.searchParams.set('format', 'json');
  url.searchParams.set('limit', String(limit));
  url.searchParams.set('search', query);

  const payload = await registry.executeHttpJson<{
    headers?: JamendoHeadersDto;
    results?: JamendoPlaylistDto[];
  }>('jamendo', {
    url: url.toString(),
    flightKey: `jamendo-pl:${cacheKey}`,
    signal: options.signal,
    fetcher: options.fetcher,
  });

  validateJamendoHeaders(payload?.headers);

  const mapped: OnlineTrackResult[] = (payload?.results ?? [])
    .filter((pl) => Boolean(pl.id))
    .map((pl, idx) => ({
      id: `jamendo-pl-${pl.id}`,
      externalId: String(pl.id),
      provider: 'jamendo',
      providerLabel: 'Jamendo',
      title: (pl.name ?? 'Jamendo Playlist').trim(),
      artist: (pl.user_name ?? 'Jamendo Curator').trim(),
      album: 'Jamendo Playlist',
      genre: 'Playlist',
      durationSec: 0,
      durationLabel: 'Playlist',
      artwork: CURATED_YOUTUBE_DISCOVERY[(idx + 3) % CURATED_YOUTUBE_DISCOVERY.length].thumbnail,
      playbackTier: 'full',
      category: 'Playlist',
      playlistId: String(pl.id),
      permalinkUrl: toSafeHttpsUrl(pl.shareurl),
      licenseName: 'Jamendo Playlist',
    }));

  searchCache.set(cacheKey, mapped, SEARCH_FRESH_TTL_MS, SEARCH_STALE_TTL_MS);
  return { items: mapped, fromCache: false, staleFallback: false, notice: null };
}

export async function getJamendoPlaylistTracks(
  playlistId: string,
  options: JamendoRequestOptions = {}
): Promise<OnlineTrackResult[]> {
  const registry = options.registry ?? apiProtection;
  const clientId = (options.clientId ?? getConfiguredJamendoClientId()).trim();
  if (!clientId) {
    throw new JamendoClientError(
      'MISSING_KEY',
      'Jamendo requires VITE_JAMENDO_CLIENT_ID in .env to stream tracks.'
    );
  }

  const url = new URL(`${JAMENDO_API_BASE}/playlists/tracks/`);
  url.searchParams.set('client_id', clientId);
  url.searchParams.set('format', 'json');
  url.searchParams.set('id', playlistId);
  url.searchParams.set('audioformat', 'mp32');

  const payload = await registry.executeHttpJson<{
    headers?: JamendoHeadersDto;
    results?: Array<{ tracks?: JamendoTrackDto[] }>;
  }>('jamendo', {
    url: url.toString(),
    flightKey: `jamendo-pl-tracks:${playlistId}`,
    signal: options.signal,
    fetcher: options.fetcher,
  });

  validateJamendoHeaders(payload?.headers);
  const rawTracks = payload?.results?.[0]?.tracks ?? [];
  const nowMs = registry.now();
  return rawTracks
    .map((dto, idx) => mapJamendoTrackDto(dto, idx, nowMs, true))
    .filter((item): item is OnlineTrackResult => item !== null);
}

export async function resolveFreshJamendoStreamUrl(
  trackId: string,
  options: JamendoRequestOptions = {}
): Promise<string | null> {
  const registry = options.registry ?? apiProtection;
  const clientId = (options.clientId ?? getConfiguredJamendoClientId()).trim();
  if (!clientId) {
    throw new JamendoClientError(
      'MISSING_KEY',
      'Jamendo requires VITE_JAMENDO_CLIENT_ID in .env to refresh streaming URLs.'
    );
  }

  const url = new URL(`${JAMENDO_API_BASE}/tracks/`);
  url.searchParams.set('client_id', clientId);
  url.searchParams.set('format', 'json');
  url.searchParams.set('id', trackId);
  url.searchParams.set('audioformat', 'mp32');

  const payload = await registry.executeHttpJson<{
    headers?: JamendoHeadersDto;
    results?: JamendoTrackDto[];
  }>('jamendo', {
    url: url.toString(),
    flightKey: `jamendo-stream:${trackId}`,
    signal: options.signal,
    fetcher: options.fetcher,
  });

  validateJamendoHeaders(payload?.headers);
  const first = payload?.results?.[0];
  return toSafeHttpsUrl(first?.audio) ?? null;
}
