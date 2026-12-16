import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  AlertCircle,
  Clock,
  Disc3,
  ExternalLink,
  ListMusic,
  Lock,
  Play,
  RefreshCw,
  Search,
  Trash2,
  Video,
  Volume2,
  X,
} from 'lucide-react';
import { CURATED_YOUTUBE_DISCOVERY, TRENDING_SEARCHES } from '../data/catalog';
import {
  apiProtection,
  formatFriendlyCooldownMessage,
  normalizeQueryKey,
  type ProviderHealthSnapshot,
} from '../services/apiProtection';
import { getConfiguredJamendoClientId } from '../services/jamendoClient';
import {
  fetchPlaylistTracksUnified,
  searchUnifiedMusic,
} from '../services/multiProviderDiscovery';
import {
  fetchYouTubeMusicTracksPage,
  type YouTubeSearchMode,
} from '../services/youtubeDiscovery';
import type {
  AccentColor,
  OnlineTrackResult,
  OnlineVideoResult,
  Playlist,
  SearchFilter,
  SearchHistoryItem,
  SearchProviderFilter,
  Song,
} from '../types/music';
import { formatDuration } from '../utils/musicEngine';
import { getAccentTokens, getGlassStyle } from '../utils/themeTokens';
import { getYouTubeMusicExternalUrl } from '../utils/youtubeMusic';

interface SearchScreenProps {
  songs: Song[];
  playlists: Playlist[];
  searchHistory: SearchHistoryItem[];
  currentSongId: string | null;
  accentColor: AccentColor;
  glassIntensity: number;
  onRecordSearch: (query: string) => void;
  onClearSearchHistory: () => void;
  onPlaySong: (song: Song, queue?: Song[]) => void;
  onPlayOnlineTrack: (item: OnlineTrackResult, resultsQueue: OnlineTrackResult[]) => void;
  onPlayYouTubeResult: (item: OnlineVideoResult, resultsQueue: OnlineVideoResult[]) => void;
  onOpenPlaylist: (playlist: Playlist) => void;
}

const FILTERS: { id: SearchFilter; label: string }[] = [
  { id: 'all', label: 'All' },
  { id: 'songs', label: 'Songs' },
  { id: 'artists', label: 'Artists' },
  { id: 'albums', label: 'Albums' },
  { id: 'playlists', label: 'Playlists' },
  { id: 'videos', label: 'Music Videos' },
];

const PROVIDER_FILTERS: { id: SearchProviderFilter; label: string }[] = [
  { id: 'all', label: 'All Providers' },
  { id: 'audius', label: 'Audius' },
  { id: 'jamendo', label: 'Jamendo' },
];

export const SearchScreen: React.FC<SearchScreenProps> = ({
  songs,
  playlists,
  searchHistory,
  currentSongId,
  accentColor,
  glassIntensity,
  onRecordSearch,
  onClearSearchHistory,
  onPlaySong,
  onPlayOnlineTrack,
  onPlayYouTubeResult,
  onOpenPlaylist,
}) => {
  const accent = getAccentTokens(accentColor);
  const glass = getGlassStyle(glassIntensity);

  const [query, setQuery] = useState('');
  const [filter, setFilter] = useState<SearchFilter>('all');
  const [providerFilter, setProviderFilter] = useState<SearchProviderFilter>('all');

  const [onlineTracks, setOnlineTracks] = useState<OnlineTrackResult[]>([]);
  const [hasSearchedOnline, setHasSearchedOnline] = useState(false);
  const [isSearchingApi, setIsSearchingApi] = useState(false);
  const [apiNotice, setApiNotice] = useState<string | null>(null);
  const [apiError, setApiError] = useState<string | null>(null);
  const [expandedPlaylist, setExpandedPlaylist] = useState<{
    playlist: OnlineTrackResult;
    tracks: OnlineTrackResult[];
    loading: boolean;
    error: string | null;
  } | null>(null);

  // YouTube Music Videos support (when Music Videos tab is selected)
  const [liveVideos, setLiveVideos] = useState<OnlineVideoResult[]>(CURATED_YOUTUBE_DISCOVERY);
  const [isUsingLiveVideoApi, setIsUsingLiveVideoApi] = useState(false);
  const [nextPageToken, setNextPageToken] = useState<string | null>(null);
  const [isLoadingMore, setIsLoadingMore] = useState(false);

  const [audiusHealth, setAudiusHealth] = useState<ProviderHealthSnapshot>(() =>
    apiProtection.getHealth('audius')
  );
  const [jamendoHealth, setJamendoHealth] = useState<ProviderHealthSnapshot>(() =>
    apiProtection.getHealth('jamendo')
  );

  const activeAbortRef = useRef<AbortController | null>(null);
  const debounceTimerRef = useRef<number | null>(null);
  const lastCompletedKeyRef = useRef<string | null>(null);
  const loadedPageTokensRef = useRef<Set<string>>(new Set());

  useEffect(() => {
    const unsubA = apiProtection.subscribe('audius', setAudiusHealth);
    const unsubJ = apiProtection.subscribe('jamendo', setJamendoHealth);
    return () => {
      unsubA();
      unsubJ();
    };
  }, []);

  useEffect(() => {
    if (audiusHealth.cooldownRemainingMs <= 0 && jamendoHealth.cooldownRemainingMs <= 0) return;
    const id = window.setInterval(() => {
      setAudiusHealth(apiProtection.getHealth('audius'));
      setJamendoHealth(apiProtection.getHealth('jamendo'));
    }, 1000);
    return () => window.clearInterval(id);
  }, [audiusHealth.cooldownRemainingMs, jamendoHealth.cooldownRemainingMs]);

  useEffect(() => {
    return () => {
      if (debounceTimerRef.current !== null) {
        window.clearTimeout(debounceTimerRef.current);
      }
      activeAbortRef.current?.abort();
    };
  }, []);

  const normalizedQuery = query.trim().toLowerCase();
  const jamendoConfigured = Boolean(getConfiguredJamendoClientId());

  const matchingSongs = useMemo(() => {
    if (!normalizedQuery) return songs.slice(0, 6);
    return songs.filter(
      (s) =>
        s.title.toLowerCase().includes(normalizedQuery) ||
        s.artist.toLowerCase().includes(normalizedQuery) ||
        s.album.toLowerCase().includes(normalizedQuery) ||
        s.genre.toLowerCase().includes(normalizedQuery)
    );
  }, [songs, normalizedQuery]);

  const matchingArtists = useMemo(() => {
    const map = new Map<string, Song[]>();
    songs.forEach((s) => {
      if (!normalizedQuery || s.artist.toLowerCase().includes(normalizedQuery)) {
        const list = map.get(s.artist) ?? [];
        list.push(s);
        map.set(s.artist, list);
      }
    });
    return Array.from(map.entries());
  }, [songs, normalizedQuery]);

  const matchingAlbums = useMemo(() => {
    const map = new Map<string, Song[]>();
    songs.forEach((s) => {
      if (
        !normalizedQuery ||
        s.album.toLowerCase().includes(normalizedQuery) ||
        s.artist.toLowerCase().includes(normalizedQuery)
      ) {
        const list = map.get(s.album) ?? [];
        list.push(s);
        map.set(s.album, list);
      }
    });
    return Array.from(map.entries());
  }, [songs, normalizedQuery]);

  const matchingPlaylists = useMemo(() => {
    if (!normalizedQuery) return playlists;
    return playlists.filter(
      (p) =>
        p.name.toLowerCase().includes(normalizedQuery) ||
        p.description.toLowerCase().includes(normalizedQuery)
    );
  }, [playlists, normalizedQuery]);

  const matchingVideos = useMemo(() => {
    if (isUsingLiveVideoApi) return liveVideos;
    if (!normalizedQuery) return liveVideos;
    return liveVideos.filter(
      (v) =>
        v.title.toLowerCase().includes(normalizedQuery) ||
        v.channelTitle.toLowerCase().includes(normalizedQuery) ||
        v.description.toLowerCase().includes(normalizedQuery)
    );
  }, [liveVideos, normalizedQuery, isUsingLiveVideoApi]);

  const runSearch = useCallback(
    async (
      rawTerm: string,
      overrideFilter?: SearchFilter,
      overrideProvider?: SearchProviderFilter,
      options?: { recordHistory?: boolean; forceRefresh?: boolean }
    ) => {
      const term = rawTerm.trim();
      if (!term) return;
      if (debounceTimerRef.current !== null) {
        window.clearTimeout(debounceTimerRef.current);
        debounceTimerRef.current = null;
      }

      const effectiveFilter = overrideFilter ?? filter;
      const effectiveProvider = overrideProvider ?? providerFilter;
      const dedupeKey = `${normalizeQueryKey(term)}|${effectiveFilter}|${effectiveProvider}`;

      if (options?.recordHistory !== false) {
        onRecordSearch(term);
      }

      if (
        !options?.forceRefresh &&
        lastCompletedKeyRef.current === dedupeKey &&
        hasSearchedOnline &&
        !apiError
      ) {
        return;
      }

      // Cancel any obsolete in-flight search request immediately
      activeAbortRef.current?.abort();
      const controller = new AbortController();
      activeAbortRef.current = controller;

      setIsSearchingApi(true);
      setApiNotice(null);
      setApiError(null);
      setExpandedPlaylist(null);

      try {
        if (effectiveFilter === 'videos') {
          const mode: YouTubeSearchMode = 'videos';
          loadedPageTokensRef.current.clear();
          const page = await fetchYouTubeMusicTracksPage(term, mode, 12, {
            signal: controller.signal,
            forceRefresh: options?.forceRefresh,
          });
          if (controller.signal.aborted) return;
          setIsUsingLiveVideoApi(true);
          setLiveVideos(page.items);
          setNextPageToken(page.nextPageToken);
          setApiNotice(page.notice);
          lastCompletedKeyRef.current = dedupeKey;
          return;
        }

        const res = await searchUnifiedMusic(term, {
          providerFilter: effectiveProvider,
          contentFilter: effectiveFilter,
          limit: 16,
          signal: controller.signal,
          forceRefresh: options?.forceRefresh,
        });
        if (controller.signal.aborted) return;

        setHasSearchedOnline(true);
        setOnlineTracks(res.items);
        setApiNotice(res.notice);
        setApiError(res.errorMessage);
        if (!res.errorMessage) {
          lastCompletedKeyRef.current = dedupeKey;
        }
      } catch (err) {
        if (controller.signal.aborted || (err instanceof DOMException && err.name === 'AbortError')) {
          return;
        }
        setApiError(err instanceof Error ? err.message : 'Unable to search online music right now.');
      } finally {
        if (activeAbortRef.current === controller) {
          setIsSearchingApi(false);
        }
      }
    },
    [apiError, filter, hasSearchedOnline, onRecordSearch, providerFilter]
  );

  // 900ms debounce while typing (queries >= 2 chars) with cancellation of obsolete requests
  useEffect(() => {
    const trimmed = query.trim();
    if (!trimmed || trimmed.length < 2) return;
    const dedupeKey = `${normalizeQueryKey(trimmed)}|${filter}|${providerFilter}`;
    if (dedupeKey === lastCompletedKeyRef.current && hasSearchedOnline) return;

    const timer = window.setTimeout(() => {
      void runSearch(trimmed, filter, providerFilter, { recordHistory: false });
    }, 900);
    debounceTimerRef.current = timer;

    return () => {
      window.clearTimeout(timer);
    };
  }, [query, filter, providerFilter, hasSearchedOnline, runSearch]);

  const handleLoadMoreVideos = async () => {
    if (!nextPageToken || isSearchingApi || isLoadingMore) return;
    const tokenKey = `${normalizeQueryKey(query)}|videos|${nextPageToken}`;
    if (loadedPageTokensRef.current.has(tokenKey)) return;

    loadedPageTokensRef.current.add(tokenKey);
    setIsLoadingMore(true);
    try {
      const page = await fetchYouTubeMusicTracksPage(query, 'videos', 12, {
        pageToken: nextPageToken,
      });
      setLiveVideos((prev) => {
        const seen = new Set(prev.map((item) => item.id));
        return [...prev, ...page.items.filter((item) => !seen.has(item.id))];
      });
      setNextPageToken(page.nextPageToken);
      if (page.notice) setApiNotice(page.notice);
    } catch (err) {
      loadedPageTokensRef.current.delete(tokenKey);
      setApiNotice(err instanceof Error ? err.message : 'Unable to load more videos.');
    } finally {
      setIsLoadingMore(false);
    }
  };

  const handleTrackCardAction = async (track: OnlineTrackResult) => {
    if (track.playbackTier === 'unavailable') return;
    if (track.category === 'Playlist') {
      setExpandedPlaylist({ playlist: track, tracks: [], loading: true, error: null });
      try {
        const tracks = await fetchPlaylistTracksUnified(track);
        setExpandedPlaylist({ playlist: track, tracks, loading: false, error: null });
      } catch (err) {
        setExpandedPlaylist({
          playlist: track,
          tracks: [],
          loading: false,
          error: err instanceof Error ? err.message : 'Unable to load playlist tracks.',
        });
      }
      return;
    }
    const playableQueue = onlineTracks.filter(
      (t) => t.category !== 'Playlist' && t.playbackTier !== 'unavailable'
    );
    onPlayOnlineTrack(track, playableQueue.length > 0 ? playableQueue : [track]);
  };

  const handleFilterClick = (nextFilter: SearchFilter) => {
    setFilter(nextFilter);
    if (query.trim().length >= 2) {
      void runSearch(query, nextFilter, providerFilter, { recordHistory: false });
    }
  };

  const handleProviderClick = (nextProvider: SearchProviderFilter) => {
    setProviderFilter(nextProvider);
    if (query.trim().length >= 2 && filter !== 'videos') {
      void runSearch(query, filter, nextProvider, { recordHistory: false });
    }
  };

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    void runSearch(query, filter, providerFilter, { recordHistory: true });
  };

  const showOnlineMusicSection = filter !== 'videos';

  const activeCooldownBanner = useMemo(() => {
    if (providerFilter === 'audius' && audiusHealth.cooldownRemainingMs > 0) {
      return formatFriendlyCooldownMessage('audius', audiusHealth.cooldownRemainingMs);
    }
    if (providerFilter === 'jamendo' && jamendoHealth.cooldownRemainingMs > 0) {
      return formatFriendlyCooldownMessage('jamendo', jamendoHealth.cooldownRemainingMs);
    }
    if (
      providerFilter === 'all' &&
      audiusHealth.cooldownRemainingMs > 0 &&
      jamendoHealth.cooldownRemainingMs > 0
    ) {
      return formatFriendlyCooldownMessage('audius', audiusHealth.cooldownRemainingMs);
    }
    return null;
  }, [audiusHealth.cooldownRemainingMs, jamendoHealth.cooldownRemainingMs, providerFilter]);

  return (
    <div className="space-y-6 pb-40">
      <header className="pt-2 space-y-1">
        <div className="flex items-center gap-2.5">
          <h1 className="font-display text-2xl sm:text-3xl font-semibold tracking-tight text-white">
            Search &amp; Stream
          </h1>
        </div>
        <p className="text-sm text-zinc-400">
          Unified search across Audius, Jamendo, and your local library with rate-limit protection
        </p>
      </header>

      {/* Large Search Field */}
      <form onSubmit={handleSubmit} className="relative">
        <Search className="w-5 h-5 text-zinc-400 absolute left-4 top-1/2 -translate-y-1/2 pointer-events-none" />
        <input
          type="search"
          value={query}
          onChange={(e) => setQuery(e.target.value)}
          aria-label="Search music, artists, albums, and playlists"
          placeholder="Search Audius, Jamendo, or local tracks..."
          className="w-full min-h-[52px] pl-12 pr-24 rounded-2xl bg-white/[0.06] border border-white/12 text-base text-white placeholder:text-zinc-500 focus:outline-none focus:border-white/35"
        />
        {query && (
          <button
            type="button"
            onClick={() => {
              setQuery('');
              setOnlineTracks([]);
              setHasSearchedOnline(false);
              setApiNotice(null);
              setApiError(null);
              setExpandedPlaylist(null);
              setIsUsingLiveVideoApi(false);
              setLiveVideos(CURATED_YOUTUBE_DISCOVERY);
              lastCompletedKeyRef.current = null;
            }}
            aria-label="Clear search query"
            className="absolute right-20 top-1/2 -translate-y-1/2 min-h-[36px] min-w-[36px] flex items-center justify-center rounded-full text-zinc-400 hover:text-white"
          >
            <X className="w-4 h-4" />
          </button>
        )}
        <button
          type="submit"
          className={`absolute right-2 top-1/2 -translate-y-1/2 min-h-[38px] px-4 rounded-xl text-xs font-semibold ${accent.bg}`}
        >
          Search
        </button>
      </form>

      {/* Content Type & Provider Filters */}
      <div className="space-y-2.5">
        <div
          role="tablist"
          aria-label="Search filters"
          className="flex items-center gap-1.5 overflow-x-auto pb-1"
        >
          {FILTERS.map((f) => {
            const active = filter === f.id;
            return (
              <button
                key={f.id}
                type="button"
                role="tab"
                aria-selected={active}
                onClick={() => handleFilterClick(f.id)}
                className={`min-h-[40px] px-4 py-2 rounded-xl text-xs font-medium transition-colors whitespace-nowrap shrink-0 ${
                  active
                    ? 'bg-white text-black'
                    : 'bg-white/[0.05] text-zinc-300 hover:bg-white/10 hover:text-white'
                }`}
              >
                {f.label}
              </button>
            );
          })}
        </div>

        {showOnlineMusicSection && (
          <div className="flex flex-wrap items-center gap-2" aria-label="Music provider filter">
            <span className="text-[11px] font-medium text-zinc-500 mr-1">Provider:</span>
            {PROVIDER_FILTERS.map((pf) => {
              const active = providerFilter === pf.id;
              return (
                <button
                  key={pf.id}
                  type="button"
                  aria-pressed={active}
                  onClick={() => handleProviderClick(pf.id)}
                  className={`min-h-[32px] px-3 rounded-lg text-xs font-medium border transition-colors ${
                    active
                      ? `${accent.border} bg-white/12 text-white`
                      : 'border-white/10 bg-white/[0.03] text-zinc-400 hover:text-white hover:bg-white/[0.08]'
                  }`}
                >
                  {pf.label}
                  {pf.id === 'jamendo' && !jamendoConfigured && ' (Key Needed)'}
                </button>
              );
            })}
          </div>
        )}
      </div>

      {/* Recent Searches & Trending Searches */}
      {!normalizedQuery && (
        <div className="grid grid-cols-1 lg:grid-cols-2 gap-5">
          <section className="rounded-2xl border border-white/8 p-5 space-y-3" style={glass}>
            <div className="flex items-center justify-between">
              <h2 className="text-sm font-semibold text-zinc-200">Recent Searches</h2>
              {searchHistory.length > 0 && (
                <button
                  type="button"
                  onClick={onClearSearchHistory}
                  className="text-xs text-zinc-400 hover:text-white inline-flex items-center gap-1"
                >
                  <Trash2 className="w-3.5 h-3.5" />
                  <span>Clear</span>
                </button>
              )}
            </div>
            {searchHistory.length === 0 ? (
              <p className="text-xs text-zinc-500">Your recent searches will appear here.</p>
            ) : (
              <div className="flex flex-wrap gap-2">
                {searchHistory.map((item) => (
                  <button
                    key={item.id}
                    type="button"
                    onClick={() => {
                      setQuery(item.query);
                      void runSearch(item.query);
                    }}
                    className="min-h-[36px] inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-white/[0.06] hover:bg-white/12 text-xs text-zinc-200"
                  >
                    <Clock className="w-3.5 h-3.5 text-zinc-400" />
                    <span>{item.query}</span>
                  </button>
                ))}
              </div>
            )}
          </section>

          <section className="rounded-2xl border border-white/8 p-5 space-y-3" style={glass}>
            <h2 className="text-sm font-semibold text-zinc-200">Trending Searches</h2>
            <div className="flex flex-wrap gap-2">
              {TRENDING_SEARCHES.map((term) => (
                <button
                  key={term}
                  type="button"
                  onClick={() => {
                    setQuery(term);
                    void runSearch(term);
                  }}
                  className="min-h-[36px] px-3 py-1.5 rounded-xl bg-white/[0.06] hover:bg-white/12 text-xs text-zinc-200"
                >
                  {term}
                </button>
              ))}
            </div>
          </section>
        </div>
      )}

      {/* Friendly Fallback / Cooldown / Error Notice */}
      {(apiNotice || apiError || activeCooldownBanner) && (
        <div
          role="status"
          className={`rounded-2xl border px-4 py-3 text-xs sm:text-sm flex flex-wrap items-center justify-between gap-3 ${
            apiError
              ? 'border-rose-400/25 bg-rose-500/10 text-rose-100'
              : 'border-amber-400/20 bg-amber-500/10 text-amber-100'
          }`}
          style={glass}
        >
          <span className="inline-flex items-center gap-2 flex-1 min-w-[200px]">
            <AlertCircle className="w-4 h-4 shrink-0" />
            <span>{activeCooldownBanner || apiError || apiNotice}</span>
          </span>
          {normalizedQuery && (
            <button
              type="button"
              onClick={() =>
                void runSearch(query, filter, providerFilter, { forceRefresh: true })
              }
              className="min-h-[34px] inline-flex items-center gap-1.5 px-3 rounded-full bg-white/15 hover:bg-white/25 text-white text-xs font-medium shrink-0"
            >
              <RefreshCw className="w-3.5 h-3.5" />
              <span>Retry</span>
            </button>
          )}
        </div>
      )}

      {/* Expanded Online Playlist Tracks */}
      {expandedPlaylist && (
        <section
          aria-label={`Playlist ${expandedPlaylist.playlist.title}`}
          className="rounded-2xl border border-white/12 p-4 space-y-3"
          style={glass}
        >
          <div className="flex items-center justify-between gap-3">
            <div className="min-w-0">
              <p className="text-xs font-medium text-zinc-400">
                {expandedPlaylist.playlist.providerLabel} Playlist
              </p>
              <h3 className="font-display text-base font-semibold text-white truncate">
                {expandedPlaylist.playlist.title}
              </h3>
            </div>
            <button
              type="button"
              onClick={() => setExpandedPlaylist(null)}
              aria-label="Close playlist preview"
              className="min-h-[36px] min-w-[36px] flex items-center justify-center rounded-full hover:bg-white/10"
            >
              <X className="w-4 h-4" />
            </button>
          </div>
          {expandedPlaylist.loading ? (
            <p className="text-xs text-zinc-400">Loading playlist tracks...</p>
          ) : expandedPlaylist.error ? (
            <p className="text-xs text-rose-300">{expandedPlaylist.error}</p>
          ) : expandedPlaylist.tracks.length === 0 ? (
            <p className="text-xs text-zinc-400">No playable tracks found in this playlist.</p>
          ) : (
            <div className="divide-y divide-white/8">
              {expandedPlaylist.tracks.map((tr) => {
                const blocked = tr.playbackTier === 'unavailable';
                return (
                  <button
                    key={tr.id}
                    type="button"
                    disabled={blocked}
                    onClick={() =>
                      onPlayOnlineTrack(
                        tr,
                        expandedPlaylist.tracks.filter((x) => x.playbackTier !== 'unavailable')
                      )
                    }
                    className="w-full flex items-center justify-between gap-3 py-2.5 text-left hover:bg-white/[0.04] disabled:opacity-45"
                  >
                    <div className="min-w-0 flex-1">
                      <p className="text-sm font-medium text-white truncate">{tr.title}</p>
                      <p className="text-xs text-zinc-400 truncate">
                        {tr.artist} · {tr.providerLabel}
                      </p>
                    </div>
                    <span className="text-xs font-mono text-zinc-400 shrink-0">
                      {blocked ? 'Unavailable' : tr.durationLabel}
                    </span>
                  </button>
                );
              })}
            </div>
          )}
        </section>
      )}

      {/* Unified Audius + Jamendo Results */}
      {showOnlineMusicSection && (hasSearchedOnline || isSearchingApi) && (
        <section aria-label="Online Music Results" className="space-y-3">
          <div className="flex items-center justify-between gap-2 flex-wrap">
            <div className="flex items-center gap-2.5">
              <div className="w-7 h-7 rounded-full bg-white/10 border border-white/15 flex items-center justify-center shrink-0">
                <Disc3 className={`w-4 h-4 ${accent.text}`} />
              </div>
              <div>
                <h2 className="font-display text-lg font-semibold text-white">
                  Online Streaming Tracks
                </h2>
                <p className="text-xs text-zinc-400">
                  Direct streams via Audius &amp; Jamendo · Deduplicated &amp; sorted by relevance
                </p>
              </div>
            </div>
            {isSearchingApi && (
              <span className="text-xs text-zinc-400">Searching providers...</span>
            )}
          </div>

          {!isSearchingApi && onlineTracks.length === 0 ? (
            <p className="text-sm text-zinc-400">
              No online tracks matched "{query.trim()}". Your local library tracks remain searchable below.
            </p>
          ) : (
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3.5">
              {onlineTracks.map((track) => {
                const isActive = currentSongId === track.id;
                const isUnavailable = track.playbackTier === 'unavailable';
                return (
                  <div
                    key={track.id}
                    className={`flex items-center gap-2 p-2.5 rounded-2xl border transition-colors ${
                      isActive
                        ? `${accent.border} bg-white/[0.08]`
                        : 'border-white/8 hover:bg-white/[0.06]'
                    } ${isUnavailable ? 'opacity-65' : ''}`}
                    style={glass}
                  >
                    <button
                      type="button"
                      disabled={isUnavailable}
                      onClick={() => void handleTrackCardAction(track)}
                      aria-label={
                        isUnavailable
                          ? `${track.title} is unavailable for streaming`
                          : `Play ${track.title} by ${track.artist}`
                      }
                      className="flex items-center gap-3.5 flex-1 min-w-0 text-left group rounded-xl p-0.5 disabled:cursor-not-allowed"
                    >
                      <div className="relative w-16 h-16 rounded-xl overflow-hidden border border-white/10 shrink-0 bg-zinc-900">
                        <img
                          src={track.artwork}
                          alt={track.title}
                          referrerPolicy="no-referrer"
                          className="w-full h-full object-cover"
                        />
                        <div className="absolute inset-0 bg-black/35 group-hover:bg-black/50 flex items-center justify-center transition-colors">
                          {isUnavailable ? (
                            <Lock className="w-5 h-5 text-zinc-300" />
                          ) : isActive ? (
                            <Volume2 className={`w-5 h-5 ${accent.text}`} />
                          ) : track.category === 'Playlist' ? (
                            <ListMusic className="w-5 h-5 text-white" />
                          ) : (
                            <Play className="w-5 h-5 text-white fill-current" />
                          )}
                        </div>
                      </div>
                      <div className="min-w-0 flex-1 space-y-1">
                        <p
                          className={`text-sm font-medium line-clamp-2 ${
                            isActive ? accent.text : 'text-white'
                          }`}
                        >
                          {track.title}
                        </p>
                        <p className="text-xs text-zinc-400 truncate">
                          {track.artist} · {track.durationLabel}
                        </p>
                        <div className="flex items-center gap-1.5 text-[11px] font-medium">
                          <span
                            className={
                              track.provider === 'audius' ? 'text-fuchsia-300' : 'text-sky-300'
                            }
                          >
                            {track.providerLabel}
                          </span>
                          <span className="text-zinc-600">·</span>
                          <span
                            className={
                              track.playbackTier === 'full'
                                ? 'text-emerald-300'
                                : track.playbackTier === 'preview'
                                ? 'text-amber-300'
                                : 'text-zinc-400'
                            }
                          >
                            {track.category === 'Playlist'
                              ? 'Playlist'
                              : track.playbackTier === 'full'
                              ? 'Full Track'
                              : track.playbackTier === 'preview'
                              ? 'Preview'
                              : 'Unavailable'}
                          </span>
                        </div>
                      </div>
                    </button>
                    {track.permalinkUrl && (
                      <a
                        href={track.permalinkUrl}
                        target="_blank"
                        rel="noopener noreferrer"
                        aria-label={`Open ${track.title} on ${track.providerLabel}`}
                        className="min-h-[38px] min-w-[38px] flex items-center justify-center rounded-xl text-zinc-400 hover:text-white hover:bg-white/10 shrink-0"
                      >
                        <ExternalLink className="w-4 h-4" />
                      </a>
                    )}
                  </div>
                );
              })}
            </div>
          )}
        </section>
      )}

      {/* Music Videos (YouTube Discovery when Music Videos filter is active) */}
      {filter === 'videos' && (
        <section aria-label="YouTube Music Videos" className="space-y-3">
          <div className="flex items-center justify-between gap-2 flex-wrap">
            <h2 className="font-display text-lg font-semibold text-white">YouTube Music Videos</h2>
            {isSearchingApi && <span className="text-xs text-zinc-400">Searching...</span>}
          </div>
          {matchingVideos.length === 0 ? (
            <p className="text-sm text-zinc-400">No YouTube Music videos match "{query}".</p>
          ) : (
            <div className="space-y-3">
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3.5">
                {matchingVideos.map((video) => {
                  const isActive = currentSongId === video.id;
                  return (
                    <div
                      key={video.id}
                      className={`flex items-center gap-2 p-2.5 rounded-2xl border transition-colors ${
                        isActive
                          ? `${accent.border} bg-white/[0.08]`
                          : 'border-white/8 hover:bg-white/[0.06]'
                      }`}
                      style={glass}
                    >
                      <button
                        type="button"
                        onClick={() => onPlayYouTubeResult(video, matchingVideos)}
                        aria-label={`Play ${video.title} by ${video.channelTitle}`}
                        className="flex items-center gap-3.5 flex-1 min-w-0 text-left group rounded-xl p-0.5"
                      >
                        <div className="relative w-16 h-16 rounded-xl overflow-hidden border border-white/10 shrink-0 bg-zinc-900">
                          <img
                            src={video.thumbnail}
                            alt={video.title}
                            referrerPolicy="no-referrer"
                            className="w-full h-full object-cover"
                          />
                          <div className="absolute inset-0 bg-black/35 group-hover:bg-black/50 flex items-center justify-center transition-colors">
                            {isActive ? (
                              <Volume2 className={`w-5 h-5 ${accent.text}`} />
                            ) : (
                              <Video className="w-5 h-5 text-white" />
                            )}
                          </div>
                        </div>
                        <div className="min-w-0 flex-1 space-y-1">
                          <p
                            className={`text-sm font-medium line-clamp-2 ${
                              isActive ? accent.text : 'text-white'
                            }`}
                          >
                            {video.title}
                          </p>
                          <p className="text-xs text-zinc-400 truncate">
                            {video.channelTitle} · YouTube · {video.durationLabel}
                          </p>
                        </div>
                      </button>
                      <a
                        href={getYouTubeMusicExternalUrl(video)}
                        target="_blank"
                        rel="noopener noreferrer"
                        aria-label={`Open ${video.title} on YouTube Music`}
                        className="min-h-[38px] min-w-[38px] flex items-center justify-center rounded-xl text-zinc-400 hover:text-white hover:bg-white/10 shrink-0"
                      >
                        <ExternalLink className="w-4 h-4" />
                      </a>
                    </div>
                  );
                })}
              </div>
              {isUsingLiveVideoApi && nextPageToken && (
                <div className="flex justify-center pt-1">
                  <button
                    type="button"
                    disabled={isLoadingMore || isSearchingApi}
                    onClick={() => void handleLoadMoreVideos()}
                    className="min-h-[40px] px-5 rounded-full border border-white/12 bg-white/[0.06] hover:bg-white/12 disabled:opacity-50 text-xs font-medium text-zinc-200 transition-colors"
                  >
                    {isLoadingMore ? 'Loading more...' : 'Load More Videos'}
                  </button>
                </div>
              )}
            </div>
          )}
        </section>
      )}

      {/* Local Song Results */}
      {songs.length > 0 && (filter === 'all' || filter === 'songs') && (
        <section className="space-y-3">
          <div className="flex items-center justify-between">
            <h2 className="font-display text-lg font-semibold text-white">Local Library Songs</h2>
            <span className="text-xs font-mono tabular-nums text-zinc-500">
              {matchingSongs.length} results
            </span>
          </div>
          {matchingSongs.length === 0 ? (
            <p className="text-sm text-zinc-400">No local library songs match "{query}".</p>
          ) : (
            <div
              className="divide-y divide-white/8 rounded-2xl border border-white/8 overflow-hidden"
              style={glass}
            >
              {matchingSongs.map((song) => (
                <button
                  key={song.id}
                  type="button"
                  onClick={() => onPlaySong(song, matchingSongs)}
                  className="w-full flex items-center justify-between gap-3 px-4 py-3 text-left hover:bg-white/[0.04]"
                >
                  <div className="flex items-center gap-3 min-w-0">
                    <img
                      src={song.artwork}
                      alt={song.album}
                      referrerPolicy="no-referrer"
                      className="w-11 h-11 rounded-lg object-cover border border-white/10 shrink-0"
                    />
                    <div className="min-w-0">
                      <p className="text-sm font-medium text-white truncate">{song.title}</p>
                      <p className="text-xs text-zinc-400 truncate">
                        {song.artist} · {song.album} · {song.format}
                      </p>
                    </div>
                  </div>
                  <div className="flex items-center gap-3 shrink-0">
                    <span className="text-xs font-mono tabular-nums text-zinc-500">
                      {formatDuration(song.duration)}
                    </span>
                    <Play className="w-4 h-4 text-zinc-300" />
                  </div>
                </button>
              ))}
            </div>
          )}
        </section>
      )}

      {/* Local Artists */}
      {(filter === 'all' || filter === 'artists') && matchingArtists.length > 0 && (
        <section className="space-y-3">
          <h2 className="font-display text-lg font-semibold text-white">Local Artists</h2>
          <div className="grid grid-cols-2 sm:grid-cols-4 gap-3">
            {matchingArtists.map(([artist, tracks]) => (
              <button
                key={artist}
                type="button"
                onClick={() => onPlaySong(tracks[0], tracks)}
                className="flex items-center gap-3 p-3.5 rounded-2xl border border-white/8 text-left hover:bg-white/[0.06]"
                style={glass}
              >
                <img
                  src={tracks[0].artwork}
                  alt={artist}
                  referrerPolicy="no-referrer"
                  className="w-11 h-11 rounded-full object-cover border border-white/15 shrink-0"
                />
                <div className="min-w-0">
                  <p className="text-sm font-medium text-white truncate">{artist}</p>
                  <p className="text-xs text-zinc-400">{tracks.length} songs</p>
                </div>
              </button>
            ))}
          </div>
        </section>
      )}

      {/* Local Albums */}
      {(filter === 'all' || filter === 'albums') && matchingAlbums.length > 0 && (
        <section className="space-y-3">
          <h2 className="font-display text-lg font-semibold text-white">Local Albums</h2>
          <div className="grid grid-cols-2 sm:grid-cols-4 gap-3">
            {matchingAlbums.map(([album, tracks]) => (
              <button
                key={album}
                type="button"
                onClick={() => onPlaySong(tracks[0], tracks)}
                className="p-3 rounded-2xl border border-white/8 text-left hover:bg-white/[0.06]"
                style={glass}
              >
                <img
                  src={tracks[0].artwork}
                  alt={album}
                  referrerPolicy="no-referrer"
                  className="w-full aspect-square rounded-xl object-cover border border-white/10 mb-2.5"
                />
                <p className="text-sm font-medium text-white truncate">{album}</p>
                <p className="text-xs text-zinc-400 truncate">{tracks[0].artist}</p>
              </button>
            ))}
          </div>
        </section>
      )}

      {/* Library Playlists */}
      {(filter === 'all' || filter === 'playlists') && matchingPlaylists.length > 0 && (
        <section className="space-y-3">
          <h2 className="font-display text-lg font-semibold text-white">Library Playlists</h2>
          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-3">
            {matchingPlaylists.map((pl) => (
              <button
                key={pl.id}
                type="button"
                onClick={() => onOpenPlaylist(pl)}
                className="flex items-center gap-3.5 p-3.5 rounded-2xl border border-white/8 text-left hover:bg-white/[0.06]"
                style={glass}
              >
                {pl.artwork && (
                  <img
                    src={pl.artwork}
                    alt={pl.name}
                    referrerPolicy="no-referrer"
                    className="w-12 h-12 rounded-xl object-cover border border-white/10 shrink-0"
                  />
                )}
                <div className="min-w-0">
                  <p className="text-sm font-semibold text-white truncate">{pl.name}</p>
                  <p className="text-xs text-zinc-400">{pl.songIds.length} tracks</p>
                </div>
              </button>
            ))}
          </div>
        </section>
      )}
    </div>
  );
};
