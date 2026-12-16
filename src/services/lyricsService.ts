import type { Song } from '../types/music';
import {
  cleanTrackMetadataForLyrics,
  parseLrcLyrics,
  type SongLyrics,
} from '../utils/lyrics';
import {
  apiProtection,
  ApiProtectionRegistry,
  normalizeQueryKey,
  PersistentTtlCache,
  type HttpFetcher,
} from './apiProtection';

interface LrcLibRecord {
  trackName?: string;
  artistName?: string;
  duration?: number;
  instrumental?: boolean;
  plainLyrics?: string | null;
  syncedLyrics?: string | null;
}

const LYRICS_STORAGE_KEY = 'resic_lyrics_cache_v2';
const LYRICS_FOUND_TTL_MS = 24 * 60 * 60 * 1000;
const LYRICS_NOT_FOUND_TTL_MS = 15 * 60 * 1000;

const lyricsMemoryCache = new Map<string, SongLyrics>();
const lyricsCachesByRegistry = new WeakMap<
  ApiProtectionRegistry,
  PersistentTtlCache<SongLyrics>
>();

function getLyricsCache(registry: ApiProtectionRegistry): PersistentTtlCache<SongLyrics> {
  let cache = lyricsCachesByRegistry.get(registry);
  if (!cache) {
    cache = new PersistentTtlCache<SongLyrics>(
      LYRICS_STORAGE_KEY,
      registry.storage,
      registry.now,
      80
    );
    lyricsCachesByRegistry.set(registry, cache);
  }
  return cache;
}

function buildLyricsKey(song: Song): string {
  const cleaned = cleanTrackMetadataForLyrics(song.title, song.artist);
  const titleKey = normalizeQueryKey(cleaned.title || song.title);
  const artistKey = normalizeQueryKey(cleaned.artist || song.artist);
  return `${song.id}|${artistKey}|${titleKey}`;
}

function toSongLyrics(record: LrcLibRecord, fallbackTitle: string, fallbackArtist: string): SongLyrics {
  const syncedLines = parseLrcLyrics(record.syncedLyrics);
  const plain = record.plainLyrics?.trim() || null;
  return {
    trackName: record.trackName || fallbackTitle,
    artistName: record.artistName || fallbackArtist,
    syncedLines,
    plainLyrics: plain,
    instrumental: Boolean(record.instrumental),
    source: syncedLines.length > 0 || plain || record.instrumental ? 'lrclib' : 'none',
  };
}

function scoreCandidate(
  candidate: LrcLibRecord,
  targetTitle: string,
  targetArtist: string,
  targetDurationSec: number
): number {
  let score = 0;
  if (candidate.syncedLyrics && candidate.syncedLyrics.trim()) score += 50;
  else if (candidate.plainLyrics && candidate.plainLyrics.trim()) score += 20;

  const candTitle = (candidate.trackName ?? '').toLowerCase();
  const candArtist = (candidate.artistName ?? '').toLowerCase();
  const titleLower = targetTitle.toLowerCase();
  const artistLower = targetArtist.toLowerCase();

  if (candTitle === titleLower) score += 40;
  else if (candTitle.includes(titleLower) || titleLower.includes(candTitle)) score += 20;

  if (
    artistLower &&
    (candArtist === artistLower ||
      candArtist.includes(artistLower) ||
      artistLower.includes(candArtist))
  ) {
    score += 30;
  }

  if (targetDurationSec > 0 && typeof candidate.duration === 'number') {
    const diff = Math.abs(candidate.duration - targetDurationSec);
    if (diff <= 4) score += 25;
    else if (diff <= 12) score += 10;
    else if (diff > 45) score -= 20;
  }

  return score;
}

export function getCachedLyrics(
  songId: string,
  registry: ApiProtectionRegistry = apiProtection
): SongLyrics | null {
  const mem = lyricsMemoryCache.get(songId);
  if (mem) return mem;
  // Also look up by prefix in persistent store if previously loaded by songId
  const cache = getLyricsCache(registry);
  const exact = cache.getFresh(songId);
  if (exact) {
    lyricsMemoryCache.set(songId, exact);
    return exact;
  }
  return null;
}

export function clearLyricsCacheForSong(
  songId: string,
  registry: ApiProtectionRegistry = apiProtection
): void {
  lyricsMemoryCache.delete(songId);
  getLyricsCache(registry).delete(songId);
}

export function clearAllLyricsCache(registry: ApiProtectionRegistry = apiProtection): void {
  lyricsMemoryCache.clear();
  getLyricsCache(registry).clear();
}

export async function fetchLyricsForSong(
  song: Song,
  options?: {
    forceRefresh?: boolean;
    signal?: AbortSignal;
    registry?: ApiProtectionRegistry;
    fetcher?: HttpFetcher;
  }
): Promise<SongLyrics> {
  const registry = options?.registry ?? apiProtection;
  const persistentCache = getLyricsCache(registry);
  const cacheKey = buildLyricsKey(song);

  if (!options?.forceRefresh) {
    const mem = lyricsMemoryCache.get(song.id);
    if (mem) return mem;

    const fresh = persistentCache.getFresh(cacheKey) ?? persistentCache.getFresh(song.id);
    if (fresh) {
      lyricsMemoryCache.set(song.id, fresh);
      return fresh;
    }
  }

  return registry.runSingleFlight('lrclib', `lyrics:${cacheKey}`, options?.signal, async (sharedSignal) => {
    const cleaned = cleanTrackMetadataForLyrics(song.title, song.artist);
    const emptyResult: SongLyrics = {
      trackName: cleaned.title || song.title,
      artistName: cleaned.artist || song.artist,
      syncedLines: [],
      plainLyrics: null,
      instrumental: false,
      source: 'none',
    };

    // If LRCLIB is currently in cooldown, serve stale cache if available or return empty WITHOUT overwriting cache
    if (registry.getCooldownRemainingMs('lrclib') > 0) {
      return persistentCache.getStale(cacheKey) ?? persistentCache.getStale(song.id) ?? emptyResult;
    }

    let encounteredTransientOrRateLimit = false;

    try {
      // 1. Direct lookup on LRCLIB when artist & title are known
      if (cleaned.artist && cleaned.title) {
        const params = new URLSearchParams({
          track_name: cleaned.title,
          artist_name: cleaned.artist,
        });
        if (song.duration > 0) {
          params.set('duration', String(Math.round(song.duration)));
        }
        const direct = await registry.executeHttpJson<LrcLibRecord>('lrclib', {
          url: `https://lrclib.net/api/get?${params.toString()}`,
          flightKey: `lrclib-get:${params.toString()}`,
          signal: sharedSignal,
          fetcher: options?.fetcher,
          allow404AsNull: true,
        });
        if (direct && (direct.syncedLyrics || direct.plainLyrics || direct.instrumental)) {
          const parsed = toSongLyrics(direct, cleaned.title, cleaned.artist);
          lyricsMemoryCache.set(song.id, parsed);
          persistentCache.set(cacheKey, parsed, LYRICS_FOUND_TTL_MS, LYRICS_FOUND_TTL_MS * 3);
          persistentCache.set(song.id, parsed, LYRICS_FOUND_TTL_MS, LYRICS_FOUND_TTL_MS * 3);
          return parsed;
        }
      }

      // 2. Fallback search across LRCLIB catalog (skip if step 1 triggered cooldown!)
      const query = cleaned.fallbackQuery || song.title;
      if (query && registry.getCooldownRemainingMs('lrclib') === 0) {
        const searchParams = new URLSearchParams({ q: query });
        const results = await registry.executeHttpJson<LrcLibRecord[]>('lrclib', {
          url: `https://lrclib.net/api/search?${searchParams.toString()}`,
          flightKey: `lrclib-search:${searchParams.toString()}`,
          signal: sharedSignal,
          fetcher: options?.fetcher,
          allow404AsNull: true,
        });
        if (Array.isArray(results) && results.length > 0) {
          const best = [...results]
            .filter((r) => Boolean(r.syncedLyrics || r.plainLyrics || r.instrumental))
            .sort(
              (a, b) =>
                scoreCandidate(b, cleaned.title, cleaned.artist, song.duration) -
                scoreCandidate(a, cleaned.title, cleaned.artist, song.duration)
            )[0];
          if (best) {
            const parsed = toSongLyrics(best, cleaned.title, cleaned.artist);
            lyricsMemoryCache.set(song.id, parsed);
            persistentCache.set(cacheKey, parsed, LYRICS_FOUND_TTL_MS, LYRICS_FOUND_TTL_MS * 3);
            persistentCache.set(song.id, parsed, LYRICS_FOUND_TTL_MS, LYRICS_FOUND_TTL_MS * 3);
            return parsed;
          }
        }
      }
    } catch (err) {
      if (err instanceof DOMException && err.name === 'AbortError') {
        throw err;
      }
      encounteredTransientOrRateLimit = true;
    }

    // Never poison cache when rate-limited, offline, or circuit-open; return stale cache if available
    if (encounteredTransientOrRateLimit || registry.getCooldownRemainingMs('lrclib') > 0) {
      return persistentCache.getStale(cacheKey) ?? persistentCache.getStale(song.id) ?? emptyResult;
    }

    lyricsMemoryCache.set(song.id, emptyResult);
    persistentCache.set(cacheKey, emptyResult, LYRICS_NOT_FOUND_TTL_MS, LYRICS_NOT_FOUND_TTL_MS);
    return emptyResult;
  });
}
