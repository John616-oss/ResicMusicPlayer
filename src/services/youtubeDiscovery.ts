import { CURATED_YOUTUBE_DISCOVERY } from '../data/catalog';
import type { OnlineVideoResult, SearchHistoryItem, Song } from '../types/music';
import {
  buildYouTubeMusicQuery,
  decodeHtmlEntities,
  deriveRecommendationSeeds,
  filterRecommendationResults,
  normalizeYouTubeMusicArtist,
  parseIso8601Duration,
  rankYouTubeMusicResults,
} from '../utils/youtubeMusic';
import {
  apiProtection,
  ApiProtectionError,
  ApiProtectionRegistry,
  formatFriendlyCooldownMessage,
  normalizeQueryKey,
  PersistentTtlCache,
  type HttpFetcher,
} from './apiProtection';

export type YouTubeSearchMode = 'all' | 'songs' | 'videos' | 'playlists';

interface SearchApiItem {
  id?: { videoId?: string; playlistId?: string };
  snippet?: {
    title?: string;
    channelTitle?: string;
    publishedAt?: string;
    description?: string;
    thumbnails?: { high?: { url?: string }; medium?: { url?: string } };
  };
}

interface SearchApiResponse {
  nextPageToken?: string;
  items?: SearchApiItem[];
}

interface VideoDetailsItem {
  id?: string;
  snippet?: {
    title?: string;
    channelTitle?: string;
    description?: string;
    publishedAt?: string;
  };
  contentDetails?: {
    duration?: string;
  };
}

export interface YouTubeSearchPageResult {
  items: OnlineVideoResult[];
  nextPageToken: string | null;
  fromCache: boolean;
  staleFallback: boolean;
  notice: string | null;
}

export interface YouTubeFetchOptions {
  pageToken?: string | null;
  signal?: AbortSignal;
  forceRefresh?: boolean;
  fetcher?: HttpFetcher;
  registry?: ApiProtectionRegistry;
  apiKey?: string;
}

const SEARCH_CACHE_KEY = 'resic_yt_search_cache_v2';
const VIDEO_DETAILS_CACHE_KEY = 'resic_yt_video_details_v2';
const SEARCH_CACHE_FRESH_TTL_MS = 20 * 60 * 1000;
const SEARCH_CACHE_STALE_TTL_MS = 24 * 60 * 60 * 1000;
const VIDEO_DETAILS_FRESH_TTL_MS = 6 * 60 * 60 * 1000;
const VIDEO_DETAILS_STALE_TTL_MS = 48 * 60 * 60 * 1000;

const searchCachesByRegistry = new WeakMap<
  ApiProtectionRegistry,
  PersistentTtlCache<{ items: OnlineVideoResult[]; nextPageToken: string | null }>
>();

const detailsCachesByRegistry = new WeakMap<
  ApiProtectionRegistry,
  PersistentTtlCache<VideoDetailsItem>
>();

function getSearchCache(registry: ApiProtectionRegistry) {
  let cache = searchCachesByRegistry.get(registry);
  if (!cache) {
    cache = new PersistentTtlCache(SEARCH_CACHE_KEY, registry.storage, registry.now, 60);
    searchCachesByRegistry.set(registry, cache);
  }
  return cache;
}

function getDetailsCache(registry: ApiProtectionRegistry) {
  let cache = detailsCachesByRegistry.get(registry);
  if (!cache) {
    cache = new PersistentTtlCache(VIDEO_DETAILS_CACHE_KEY, registry.storage, registry.now, 150);
    detailsCachesByRegistry.set(registry, cache);
  }
  return cache;
}

export function clearYouTubeDiscoveryCaches(registry: ApiProtectionRegistry = apiProtection): void {
  getSearchCache(registry).clear();
  getDetailsCache(registry).clear();
}

export class YouTubeDiscoveryError extends Error {
  code: 'MISSING_KEY' | 'OFFLINE' | 'QUOTA_OR_BLOCKED' | 'API_ERROR';
  retryAfterMs: number;

  constructor(
    code: 'MISSING_KEY' | 'OFFLINE' | 'QUOTA_OR_BLOCKED' | 'API_ERROR',
    message: string,
    retryAfterMs = 0
  ) {
    super(message);
    this.code = code;
    this.retryAfterMs = retryAfterMs;
  }
}

export function getConfiguredYouTubeApiKey(): string {
  return ((import.meta.env.VITE_YOUTUBE_API_KEY as string | undefined) ?? '').trim();
}

function mapProtectionError(err: unknown): YouTubeDiscoveryError {
  if (err instanceof YouTubeDiscoveryError) return err;
  if (err instanceof ApiProtectionError) {
    if (err.code === 'OFFLINE') {
      return new YouTubeDiscoveryError('OFFLINE', err.message, err.retryAfterMs);
    }
    if (err.code === 'RATE_LIMITED' || err.code === 'CIRCUIT_OPEN') {
      return new YouTubeDiscoveryError('QUOTA_OR_BLOCKED', err.message, err.retryAfterMs);
    }
    return new YouTubeDiscoveryError('API_ERROR', err.message, err.retryAfterMs);
  }
  if (err instanceof Error) {
    return new YouTubeDiscoveryError('API_ERROR', err.message);
  }
  return new YouTubeDiscoveryError('API_ERROR', 'Unable to reach YouTube Music right now.');
}

export async function fetchYouTubeMusicTracksPage(
  rawTerm: string,
  mode: YouTubeSearchMode = 'all',
  maxResults = 15,
  options: YouTubeFetchOptions = {}
): Promise<YouTubeSearchPageResult> {
  const registry = options.registry ?? apiProtection;
  const term = rawTerm.trim();
  const normalizedTerm = normalizeQueryKey(term);
  const pageKey = options.pageToken?.trim() || 'first';
  const cacheKey = `${normalizedTerm}|${mode}|${maxResults}|${pageKey}`;

  const searchCache = getSearchCache(registry);
  const detailsCache = getDetailsCache(registry);

  if (!options.forceRefresh) {
    const fresh = searchCache.getFresh(cacheKey);
    if (fresh) {
      return {
        items: fresh.items,
        nextPageToken: fresh.nextPageToken,
        fromCache: true,
        staleFallback: false,
        notice: null,
      };
    }
  }

  const apiKey = (options.apiKey ?? getConfiguredYouTubeApiKey()).trim();
  if (!apiKey) {
    const stale = searchCache.getStale(cacheKey);
    if (stale) {
      return {
        items: stale.items,
        nextPageToken: stale.nextPageToken,
        fromCache: true,
        staleFallback: true,
        notice: 'Showing cached YouTube Music results (API key not configured).',
      };
    }
    throw new YouTubeDiscoveryError(
      'MISSING_KEY',
      'Live YouTube Music search is paused because VITE_YOUTUBE_API_KEY is empty in .env.'
    );
  }

  const staleCached = searchCache.getStale(cacheKey);

  // Immediately honor active cooldown without sending any network request
  const cooldownMs = registry.getCooldownRemainingMs('youtube_music');
  if (cooldownMs > 0) {
    const friendly = formatFriendlyCooldownMessage('youtube_music', cooldownMs);
    if (staleCached) {
      return {
        items: staleCached.items,
        nextPageToken: staleCached.nextPageToken,
        fromCache: true,
        staleFallback: true,
        notice: friendly,
      };
    }
    throw new YouTubeDiscoveryError('QUOTA_OR_BLOCKED', friendly, cooldownMs);
  }

  try {
    return await registry.runSingleFlight(
      'youtube_music',
      `yt-page:${cacheKey}`,
      options.signal,
      async (sharedSignal) => {
        // Re-check cache in case another caller completed right before us
        if (!options.forceRefresh) {
          const fresh = searchCache.getFresh(cacheKey);
          if (fresh) {
            return {
              items: fresh.items,
              nextPageToken: fresh.nextPageToken,
              fromCache: true,
              staleFallback: false,
              notice: null,
            };
          }
        }

        const searchUrl = new URL('https://www.googleapis.com/youtube/v3/search');
        searchUrl.searchParams.set('part', 'snippet');
        searchUrl.searchParams.set('maxResults', String(maxResults));
        searchUrl.searchParams.set('q', buildYouTubeMusicQuery(term, mode));
        searchUrl.searchParams.set('key', apiKey);
        if (options.pageToken) {
          searchUrl.searchParams.set('pageToken', options.pageToken);
        }

        if (mode === 'playlists') {
          searchUrl.searchParams.set('type', 'playlist');
        } else {
          searchUrl.searchParams.set('type', 'video');
          searchUrl.searchParams.set('videoCategoryId', '10');
        }

        const data = await registry.executeHttpJson<SearchApiResponse>('youtube_music', {
          url: searchUrl.toString(),
          flightKey: `yt-search-http:${cacheKey}`,
          signal: sharedSignal,
          fetcher: options.fetcher,
        });

        const rawItems = data?.items ?? [];
        const nextPageToken = data?.nextPageToken ?? null;

        if (mode === 'playlists') {
          const mappedPlaylists = rawItems
            .filter((it) => Boolean(it.id?.playlistId))
            .map((it) => {
              const pid = it.id!.playlistId!;
              const { artist } = normalizeYouTubeMusicArtist(
                it.snippet?.channelTitle ?? 'YouTube Music'
              );
              return {
                id: `yt-pl-${pid}`,
                videoId: pid,
                playlistId: pid,
                title: decodeHtmlEntities(it.snippet?.title ?? 'YouTube Music Playlist'),
                channelTitle: artist,
                thumbnail:
                  it.snippet?.thumbnails?.high?.url ??
                  it.snippet?.thumbnails?.medium?.url ??
                  CURATED_YOUTUBE_DISCOVERY[1].thumbnail,
                publishedAt: it.snippet?.publishedAt?.slice(0, 10) ?? 'YouTube Music',
                durationLabel: 'Playlist',
                category: 'Playlist' as const,
                isYouTubeMusicTrack: true,
                description: decodeHtmlEntities(it.snippet?.description ?? ''),
              };
            });

          searchCache.set(
            cacheKey,
            { items: mappedPlaylists, nextPageToken },
            SEARCH_CACHE_FRESH_TTL_MS,
            SEARCH_CACHE_STALE_TTL_MS
          );

          return {
            items: mappedPlaylists,
            nextPageToken,
            fromCache: false,
            staleFallback: false,
            notice: null,
          };
        }

        const videoItems = rawItems.filter((it) => Boolean(it.id?.videoId));
        const videoIds = videoItems.map((it) => it.id!.videoId!);

        // Only query /videos for IDs not already in fresh metadata cache
        const detailsMap = new Map<string, VideoDetailsItem>();
        const uncachedIds: string[] = [];
        for (const vid of videoIds) {
          const cachedDetail = detailsCache.getFresh(vid);
          if (cachedDetail) {
            detailsMap.set(vid, cachedDetail);
          } else {
            uncachedIds.push(vid);
          }
        }

        if (uncachedIds.length > 0 && registry.getCooldownRemainingMs('youtube_music') === 0) {
          try {
            const detailsUrl = new URL('https://www.googleapis.com/youtube/v3/videos');
            detailsUrl.searchParams.set('part', 'contentDetails,snippet');
            detailsUrl.searchParams.set('id', uncachedIds.join(','));
            detailsUrl.searchParams.set('key', apiKey);
            const detailsJson = await registry.executeHttpJson<{ items?: VideoDetailsItem[] }>(
              'youtube_music',
              {
                url: detailsUrl.toString(),
                flightKey: `yt-details:${uncachedIds.slice().sort().join(',')}`,
                signal: sharedSignal,
                fetcher: options.fetcher,
              }
            );
            for (const d of detailsJson?.items ?? []) {
              if (d.id) {
                detailsMap.set(d.id, d);
                detailsCache.set(
                  d.id,
                  d,
                  VIDEO_DETAILS_FRESH_TTL_MS,
                  VIDEO_DETAILS_STALE_TTL_MS
                );
              }
            }
          } catch (err) {
            if (err instanceof DOMException && err.name === 'AbortError') {
              throw err;
            }
            // Graceful fallback to search snippet metadata or stale detail cache
            for (const vid of uncachedIds) {
              const staleDetail = detailsCache.getStale(vid);
              if (staleDetail) detailsMap.set(vid, staleDetail);
            }
          }
        }

        const mapped: OnlineVideoResult[] = videoItems.map((it) => {
          const vid = it.id!.videoId!;
          const detail = detailsMap.get(vid);
          const rawChannel =
            detail?.snippet?.channelTitle ?? it.snippet?.channelTitle ?? 'YouTube Music';
          const { artist, isTopicTrack } = normalizeYouTubeMusicArtist(rawChannel);
          const title = decodeHtmlEntities(
            detail?.snippet?.title ?? it.snippet?.title ?? 'Untitled Track'
          );
          const description = decodeHtmlEntities(
            detail?.snippet?.description ?? it.snippet?.description ?? ''
          );
          const durationFormatted = parseIso8601Duration(detail?.contentDetails?.duration);
          const lowerDesc = description.toLowerCase();
          const lowerTitle = title.toLowerCase();
          const looksLikeSong =
            isTopicTrack ||
            lowerDesc.includes('provided to youtube by') ||
            lowerDesc.includes('auto-generated by youtube') ||
            lowerTitle.includes('official audio') ||
            lowerTitle.includes('lyric');

          return {
            id: `yt-api-${vid}`,
            videoId: vid,
            title,
            channelTitle: artist,
            thumbnail:
              it.snippet?.thumbnails?.high?.url ??
              it.snippet?.thumbnails?.medium?.url ??
              CURATED_YOUTUBE_DISCOVERY[0].thumbnail,
            publishedAt: it.snippet?.publishedAt?.slice(0, 10) ?? 'YouTube Music',
            durationLabel: durationFormatted ?? (looksLikeSong ? 'Track' : 'Music Video'),
            category: looksLikeSong ? 'Song' : 'Music Video',
            isYouTubeMusicTrack: looksLikeSong,
            description,
          };
        });

        const ranked = rankYouTubeMusicResults(mapped, term);
        searchCache.set(
          cacheKey,
          { items: ranked, nextPageToken },
          SEARCH_CACHE_FRESH_TTL_MS,
          SEARCH_CACHE_STALE_TTL_MS
        );

        return {
          items: ranked,
          nextPageToken,
          fromCache: false,
          staleFallback: false,
          notice: null,
        };
      }
    );
  } catch (err) {
    if (err instanceof DOMException && err.name === 'AbortError') {
      throw err;
    }
    const mappedErr = mapProtectionError(err);
    if (staleCached) {
      return {
        items: staleCached.items,
        nextPageToken: staleCached.nextPageToken,
        fromCache: true,
        staleFallback: true,
        notice: `${mappedErr.message} Showing saved results.`,
      };
    }
    throw mappedErr;
  }
}

export async function fetchYouTubeMusicTracks(
  rawTerm: string,
  mode: YouTubeSearchMode = 'all',
  maxResults = 15,
  options: YouTubeFetchOptions = {}
): Promise<OnlineVideoResult[]> {
  const page = await fetchYouTubeMusicTracksPage(rawTerm, mode, maxResults, options);
  return page.items;
}

export async function fetchPersonalizedOnlineRecommendations(params: {
  recentSongs: Song[];
  searchHistory: SearchHistoryItem[];
  limit?: number;
  signal?: AbortSignal;
  fetcher?: HttpFetcher;
  registry?: ApiProtectionRegistry;
  apiKey?: string;
}): Promise<{ items: OnlineVideoResult[]; seedKey: string; seedLabel: string }> {
  const { recentSongs, searchHistory, limit = 6 } = params;
  const registry = params.registry ?? apiProtection;
  const plan = deriveRecommendationSeeds(recentSongs, searchHistory);

  // Stop immediately if YouTube Music is currently in cooldown — zero network calls!
  const cooldownMs = registry.getCooldownRemainingMs('youtube_music');
  if (cooldownMs > 0) {
    throw new YouTubeDiscoveryError(
      'QUOTA_OR_BLOCKED',
      formatFriendlyCooldownMessage('youtube_music', cooldownMs),
      cooldownMs
    );
  }

  return registry.runSingleFlight(
    'youtube_music',
    `yt-recs:${plan.seedKey}:${limit}`,
    params.signal,
    async (sharedSignal) => {
      // Execute sequentially through the centralized rate limiter so if seed 1 hits 429,
      // seed 2 is NEVER sent!
      const batches: OnlineVideoResult[][] = [];
      for (const q of plan.queries.slice(0, 2)) {
        if (registry.getCooldownRemainingMs('youtube_music') > 0) {
          break;
        }
        const batch = await fetchYouTubeMusicTracks(q, 'songs', 8, {
          signal: sharedSignal,
          fetcher: params.fetcher,
          registry,
          apiKey: params.apiKey,
        });
        batches.push(batch);
      }

      const combined: OnlineVideoResult[] = [];
      const maxLen = Math.max(...batches.map((b) => b.length), 0);
      for (let i = 0; i < maxLen; i += 1) {
        for (const batch of batches) {
          if (batch[i]) combined.push(batch[i]);
        }
      }

      const playedVideoIds = new Set(
        recentSongs
          .map((s) => s.youtubeVideoId)
          .filter((vid): vid is string => Boolean(vid))
      );

      return {
        items: filterRecommendationResults(combined, playedVideoIds, limit),
        seedKey: plan.seedKey,
        seedLabel: plan.label,
      };
    }
  );
}
