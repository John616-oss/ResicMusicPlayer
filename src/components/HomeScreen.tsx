import React, { useMemo, useState } from 'react';
import { Disc3, ChevronLeft, ChevronRight, FolderPlus, Play, RefreshCw, Search, Settings2, SlidersHorizontal } from 'lucide-react';
import { ARTWORK } from '../data/catalog';
import type {
  AccentColor,
  OnlineTrackResult,
  OnlineVideoResult,
  Playlist,
  Song,
} from '../types/music';
import { resolveHomeHeroState } from '../utils/homeContinue';
import { formatDuration } from '../utils/musicEngine';
import { getAccentTokens, getGlassStyle } from '../utils/themeTokens';
import { ReSicLogo } from './ReSicLogo';

interface HomeScreenProps {
  songs: Song[];
  allSongs: Song[];
  playlists: Playlist[];
  recentlyPlayedIds: string[];
  currentSongId: string | null;
  isPlaying: boolean;
  accentColor: AccentColor;
  glassIntensity: number;
  recommendedOnline: OnlineTrackResult[];
  recommendationLabel: string;
  isLoadingRecommendations: boolean;
  recommendationNotice: string | null;
  onRefreshRecommendations: () => void;
  onPlaySong: (song: Song, queue?: Song[]) => void;
  onPlayOnlineTrack: (item: OnlineTrackResult, resultsQueue: OnlineTrackResult[]) => void;
  onPlayYouTubeResult?: (item: OnlineVideoResult, resultsQueue: OnlineVideoResult[]) => void;
  onOpenPlaylist: (playlist: Playlist) => void;
  onOpenSettings: () => void;
  onOpenEqualizer: () => void;
  onNavigateLocal: () => void;
  onNavigateSearch: () => void;
}

export const HomeScreen: React.FC<HomeScreenProps> = ({
  songs,
  allSongs,
  playlists,
  recentlyPlayedIds,
  currentSongId,
  accentColor,
  glassIntensity,
  recommendedOnline,
  recommendationLabel,
  isLoadingRecommendations,
  recommendationNotice,
  onRefreshRecommendations,
  onPlaySong,
  onPlayOnlineTrack,
  onOpenPlaylist,
  onOpenSettings,
  onOpenEqualizer,
  onNavigateLocal,
  onNavigateSearch,
}) => {
  const accent = getAccentTokens(accentColor);
  const glass = getGlassStyle(glassIntensity);

  const recentSongs = useMemo(() => {
    const map = new Map(allSongs.map((s) => [s.id, s]));
    return recentlyPlayedIds
      .map((id) => map.get(id))
      .filter((s): s is Song => Boolean(s));
  }, [recentlyPlayedIds, allSongs]);

  const heroState = useMemo(
    () =>
      resolveHomeHeroState({
        localSongs: songs,
        recentSongs,
        recommendedOnline,
      }),
    [songs, recentSongs, recommendedOnline]
  );

  const featuredSongs = useMemo(() => {
    if (heroState.featuredLocalSongs.length > 0) return heroState.featuredLocalSongs;
    return heroState.continueSong ? [heroState.continueSong] : [];
  }, [heroState.featuredLocalSongs, heroState.continueSong]);

  const [carouselIdx, setCarouselIdx] = useState(0);
  const activeFeatured =
    featuredSongs.length > 0 ? featuredSongs[carouselIdx % featuredSongs.length] : null;
  const continueSong = heroState.continueSong;
  const onlinePick = recommendedOnline[0] ?? null;

  const popularArtists = useMemo(() => {
    const map = new Map<string, { name: string; artwork: string; trackCount: number; firstSong: Song }>();
    for (const s of songs) {
      const existing = map.get(s.artist);
      if (!existing) {
        map.set(s.artist, { name: s.artist, artwork: s.artwork, trackCount: 1, firstSong: s });
      } else {
        existing.trackCount += 1;
      }
    }
    return Array.from(map.values()).slice(0, 6);
  }, [songs]);

  const popularAlbums = useMemo(() => {
    const map = new Map<string, { album: string; artist: string; artwork: string; tracks: Song[] }>();
    for (const s of songs) {
      const existing = map.get(s.album);
      if (!existing) {
        map.set(s.album, { album: s.album, artist: s.artist, artwork: s.artwork, tracks: [s] });
      } else {
        existing.tracks.push(s);
      }
    }
    return Array.from(map.values()).slice(0, 6);
  }, [songs]);

  return (
    <div className="space-y-10 pb-40">
      {/* Top Header */}
      <header className="flex items-center justify-between gap-4 pt-2">
        <ReSicLogo size={34} accent={accentColor} showWordmark />
        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={onOpenEqualizer}
            aria-label="Open Audio Equalizer"
            className="min-h-[44px] min-w-[44px] flex items-center justify-center rounded-full border border-white/10 text-zinc-300 hover:text-white hover:bg-white/10 transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-white/40"
            style={glass}
          >
            <SlidersHorizontal className="w-4 h-4" />
          </button>
          <button
            type="button"
            onClick={onOpenSettings}
            aria-label="Open Settings and Profile"
            className="min-h-[44px] min-w-[44px] flex items-center justify-center rounded-full border border-white/10 text-zinc-300 hover:text-white hover:bg-white/10 transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-white/40"
            style={glass}
          >
            <Settings2 className="w-4 h-4" />
          </button>
        </div>
      </header>

      {/* Featured Music Carousel / Online Pick Hero + Continue Listening Split */}
      <section aria-label="Featured Music" className="grid grid-cols-1 lg:grid-cols-12 gap-5 items-stretch">
        {activeFeatured ? (
          <div className="lg:col-span-8 relative overflow-hidden rounded-3xl border border-white/10 min-h-[280px] sm:min-h-[340px] flex flex-col justify-end">
            <img
              src={activeFeatured.artwork}
              alt={`${activeFeatured.album} featured artwork`}
              referrerPolicy="no-referrer"
              className="absolute inset-0 w-full h-full object-cover transition-transform duration-500"
            />
            <div className="absolute inset-0 bg-gradient-to-t from-black via-black/55 to-black/15" />

            <div className="relative z-10 p-6 sm:p-8 flex flex-col sm:flex-row sm:items-end justify-between gap-4">
              <div className="space-y-1.5 max-w-xl">
                <p className="text-xs font-medium text-zinc-300">
                  {activeFeatured.sourceKind === 'audius'
                    ? 'Audius · Free Full Stream'
                    : activeFeatured.sourceKind === 'jamendo'
                    ? `Jamendo · ${activeFeatured.licenseName || 'Free Stream'}`
                    : activeFeatured.sourceKind === 'youtube-music'
                    ? 'YouTube Music · Ready to Stream'
                    : `Local Library · ${activeFeatured.format} · ${activeFeatured.album}`}
                </p>
                <h1 className="font-display text-2xl sm:text-4xl font-semibold tracking-tight text-white [text-wrap:balance]">
                  {activeFeatured.title}
                </h1>
                <p className="text-sm text-zinc-300">
                  {activeFeatured.artist} · {activeFeatured.genre}
                </p>
              </div>

              <div className="flex items-center gap-3 shrink-0">
                <button
                  type="button"
                  onClick={() =>
                    onPlaySong(
                      activeFeatured,
                      featuredSongs.length > 0 ? featuredSongs : recentSongs
                    )
                  }
                  className={`min-h-[44px] inline-flex items-center gap-2 px-5 py-2.5 rounded-full text-sm font-semibold transition-all active:scale-[0.98] whitespace-nowrap focus-visible:outline-none focus-visible:ring-2 ${accent.bg} ${accent.ring}`}
                >
                  <Play className="w-4 h-4 fill-current" />
                  <span>Continue Listening</span>
                </button>
              </div>
            </div>

            {featuredSongs.length > 1 && (
              <div className="absolute top-4 right-4 z-10 flex items-center gap-1.5">
                <button
                  type="button"
                  onClick={() => setCarouselIdx((prev) => (prev - 1 + featuredSongs.length) % featuredSongs.length)}
                  aria-label="Previous featured track"
                  className="min-h-[40px] min-w-[40px] flex items-center justify-center rounded-full bg-black/50 border border-white/15 text-white hover:bg-black/75 transition-colors"
                >
                  <ChevronLeft className="w-4 h-4" />
                </button>
                <button
                  type="button"
                  onClick={() => setCarouselIdx((prev) => (prev + 1) % featuredSongs.length)}
                  aria-label="Next featured track"
                  className="min-h-[40px] min-w-[40px] flex items-center justify-center rounded-full bg-black/50 border border-white/15 text-white hover:bg-black/75 transition-colors"
                >
                  <ChevronRight className="w-4 h-4" />
                </button>
              </div>
            )}
          </div>
        ) : onlinePick ? (
          <div className="lg:col-span-8 relative overflow-hidden rounded-3xl border border-white/10 min-h-[280px] sm:min-h-[340px] flex flex-col justify-end">
            <img
              src={onlinePick.artwork}
              alt={`${onlinePick.title} artwork`}
              referrerPolicy="no-referrer"
              className="absolute inset-0 w-full h-full object-cover transition-transform duration-500"
            />
            <div className="absolute inset-0 bg-gradient-to-t from-black via-black/60 to-black/20" />

            <div className="relative z-10 p-6 sm:p-8 flex flex-col sm:flex-row sm:items-end justify-between gap-4">
              <div className="space-y-1.5 max-w-xl">
                <p className="text-xs font-medium text-zinc-300">
                  Online Pick · {onlinePick.providerLabel} · {onlinePick.durationLabel}
                </p>
                <h1 className="font-display text-2xl sm:text-4xl font-semibold tracking-tight text-white [text-wrap:balance]">
                  {onlinePick.title}
                </h1>
                <p className="text-sm text-zinc-300">{onlinePick.artist}</p>
              </div>

              <div className="flex flex-wrap items-center gap-2.5 shrink-0">
                <button
                  type="button"
                  onClick={() => onPlayOnlineTrack(onlinePick, recommendedOnline)}
                  className={`min-h-[44px] inline-flex items-center gap-2 px-5 py-2.5 rounded-full text-sm font-semibold transition-all active:scale-[0.98] whitespace-nowrap focus-visible:outline-none focus-visible:ring-2 ${accent.bg} ${accent.ring}`}
                >
                  <Play className="w-4 h-4 fill-current" />
                  <span>Play Online Pick</span>
                </button>
              </div>
            </div>
          </div>
        ) : (
          <div className="lg:col-span-8 relative overflow-hidden rounded-3xl border border-white/10 min-h-[280px] sm:min-h-[340px] flex flex-col justify-end">
            <img
              src={ARTWORK.stageBanner}
              alt="ReSic audio studio backdrop"
              className="absolute inset-0 w-full h-full object-cover opacity-55"
            />
            <div className="absolute inset-0 bg-gradient-to-t from-black via-black/65 to-black/25" />

            <div className="relative z-10 p-6 sm:p-8 flex flex-col sm:flex-row sm:items-end justify-between gap-4">
              <div className="space-y-1.5 max-w-xl">
                <p className="text-xs font-medium text-zinc-300">ReSic Audio Studio</p>
                <h1 className="font-display text-2xl sm:text-4xl font-semibold tracking-tight text-white [text-wrap:balance]">
                  Your Music Starts Here
                </h1>
                <p className="text-sm text-zinc-300">
                  Stream tracks via Audius &amp; Jamendo or import your local audio files anytime.
                </p>
              </div>

              <div className="flex flex-wrap items-center gap-2.5 shrink-0">
                <button
                  type="button"
                  onClick={onNavigateSearch}
                  className={`min-h-[44px] inline-flex items-center gap-2 px-5 py-2.5 rounded-full text-sm font-semibold transition-all active:scale-[0.98] whitespace-nowrap focus-visible:outline-none focus-visible:ring-2 ${accent.bg} ${accent.ring}`}
                >
                  <Search className="w-4 h-4" />
                  <span>Search Music</span>
                </button>
                <button
                  type="button"
                  onClick={onNavigateLocal}
                  className="min-h-[44px] inline-flex items-center gap-2 px-4 py-2.5 rounded-full border border-white/20 bg-black/50 hover:bg-white/10 text-sm font-medium text-white transition-colors whitespace-nowrap"
                >
                  <FolderPlus className="w-4 h-4" />
                  <span>Import Local</span>
                </button>
              </div>
            </div>
          </div>
        )}

        {/* Continue Listening Card */}
        {continueSong ? (
          <div
            className="lg:col-span-4 rounded-3xl border border-white/10 p-6 flex flex-col justify-between gap-5"
            style={glass}
          >
            <div className="space-y-4">
              <div className="flex items-center justify-between gap-2">
                <h2 className="text-sm font-semibold text-zinc-200">Continue Listening</h2>
                <span className="text-xs font-mono tabular-nums text-zinc-400">
                  {formatDuration(continueSong.duration)}
                </span>
              </div>
              <div className="flex items-center gap-4">
                <img
                  src={continueSong.artwork}
                  alt={`${continueSong.album} artwork`}
                  referrerPolicy="no-referrer"
                  className="w-20 h-20 rounded-2xl object-cover border border-white/10 shrink-0"
                />
                <div className="min-w-0">
                  <p className="text-base font-semibold text-white truncate">{continueSong.title}</p>
                  <p className="text-sm text-zinc-400 truncate">{continueSong.artist}</p>
                  <p className="text-xs text-zinc-500 mt-1 truncate">
                    {continueSong.album === continueSong.format
                      ? continueSong.album
                      : `${continueSong.album} · ${continueSong.format}`}
                  </p>
                </div>
              </div>
            </div>

            <div className="flex items-center gap-2.5 pt-2 border-t border-white/8">
              <button
                type="button"
                onClick={() => onPlaySong(continueSong, recentSongs)}
                className="flex-1 min-h-[44px] inline-flex items-center justify-center gap-2 px-4 py-2 rounded-xl bg-white/10 hover:bg-white/16 text-sm font-medium text-white transition-colors"
              >
                <Play className="w-4 h-4 fill-current" />
                <span>Resume Track</span>
              </button>
              <button
                type="button"
                onClick={onNavigateLocal}
                className="min-h-[44px] px-4 py-2 rounded-xl border border-white/10 hover:bg-white/10 text-sm font-medium text-zinc-300 transition-colors whitespace-nowrap"
              >
                Local Files
              </button>
            </div>
          </div>
        ) : onlinePick ? (
          <div
            className="lg:col-span-4 rounded-3xl border border-white/10 p-6 flex flex-col justify-between gap-5"
            style={glass}
          >
            <div className="space-y-4">
              <div className="flex items-center justify-between gap-2">
                <h2 className="text-sm font-semibold text-zinc-200">Continue Listening</h2>
                <span className="text-xs font-mono tabular-nums text-zinc-400">
                  {onlinePick.durationLabel}
                </span>
              </div>
              <div className="flex items-center gap-4">
                <img
                  src={onlinePick.artwork}
                  alt={onlinePick.title}
                  referrerPolicy="no-referrer"
                  className="w-20 h-20 rounded-2xl object-cover border border-white/10 shrink-0"
                />
                <div className="min-w-0">
                  <p className="text-base font-semibold text-white truncate">{onlinePick.title}</p>
                  <p className="text-sm text-zinc-400 truncate">{onlinePick.artist}</p>
                  <p className="text-xs text-zinc-500 mt-1 truncate">
                    {onlinePick.providerLabel} · Online Pick
                  </p>
                </div>
              </div>
            </div>

            <div className="flex items-center gap-2.5 pt-2 border-t border-white/8">
              <button
                type="button"
                onClick={() => onPlayOnlineTrack(onlinePick, recommendedOnline)}
                className="flex-1 min-h-[44px] inline-flex items-center justify-center gap-2 px-4 py-2 rounded-xl bg-white/10 hover:bg-white/16 text-sm font-medium text-white transition-colors whitespace-nowrap"
              >
                <Play className="w-4 h-4 fill-current" />
                <span>Play Online</span>
              </button>
              <button
                type="button"
                onClick={onNavigateLocal}
                className="min-h-[44px] px-4 py-2 rounded-xl border border-white/10 hover:bg-white/10 text-sm font-medium text-zinc-300 transition-colors whitespace-nowrap"
              >
                Import Local
              </button>
            </div>
          </div>
        ) : (
          <div
            className="lg:col-span-4 rounded-3xl border border-white/10 p-6 flex flex-col justify-between gap-5"
            style={glass}
          >
            <div className="space-y-2">
              <h2 className="text-sm font-semibold text-zinc-200">Continue Listening</h2>
              <p className="text-base font-semibold text-white">Nothing played yet</p>
              <p className="text-xs text-zinc-400 leading-relaxed">
                Stream a track from Audius or Jamendo, or import your local audio files.
              </p>
            </div>

            <div className="flex items-center gap-2.5 pt-2 border-t border-white/8">
              <button
                type="button"
                onClick={onNavigateSearch}
                className="flex-1 min-h-[44px] inline-flex items-center justify-center gap-2 px-4 py-2 rounded-xl bg-white/10 hover:bg-white/16 text-sm font-medium text-white transition-colors whitespace-nowrap"
              >
                <Search className="w-4 h-4" />
                <span>Search Music</span>
              </button>
              <button
                type="button"
                onClick={onNavigateLocal}
                className="min-h-[44px] px-4 py-2 rounded-xl border border-white/10 hover:bg-white/10 text-sm font-medium text-zinc-300 transition-colors whitespace-nowrap"
              >
                Import Local
              </button>
            </div>
          </div>
        )}
      </section>

      {/* Recently Played */}
      <section aria-label="Recently Played" className="space-y-4">
        <div className="flex items-center justify-between">
          <h2 className="font-display text-lg font-semibold text-white">Recently Played</h2>
          <span className="text-xs text-zinc-500 font-mono tabular-nums">
            {recentSongs.length} {recentSongs.length === 1 ? 'track' : 'tracks'}
          </span>
        </div>
        {recentSongs.length === 0 ? (
          <div
            className="rounded-2xl border border-white/10 p-6 flex flex-col sm:flex-row sm:items-center justify-between gap-4"
            style={glass}
          >
            <div className="space-y-1">
              <p className="text-sm font-medium text-white">No recently played tracks yet</p>
              <p className="text-xs text-zinc-400">
                Any online stream or imported local track you play will appear here automatically.
              </p>
            </div>
            <button
              type="button"
              onClick={onNavigateSearch}
              className="min-h-[40px] px-4 rounded-full bg-white/10 hover:bg-white/18 text-xs font-medium text-white shrink-0 whitespace-nowrap"
            >
              Find Music
            </button>
          </div>
        ) : (
          <div className="grid grid-cols-2 sm:grid-cols-4 lg:grid-cols-4 gap-4">
            {recentSongs.slice(0, 4).map((song) => {
              const isCurrent = currentSongId === song.id;
              return (
                <button
                  key={song.id}
                  type="button"
                  onClick={() => onPlaySong(song, recentSongs)}
                  aria-label={`Play ${song.title} by ${song.artist}`}
                  className="group text-left rounded-2xl border border-white/8 p-3 transition-colors hover:bg-white/[0.06] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-white/40"
                  style={glass}
                >
                  <div className="relative aspect-square rounded-xl overflow-hidden mb-3 border border-white/10">
                    <img
                      src={song.artwork}
                      alt={`${song.album} cover`}
                      referrerPolicy="no-referrer"
                      className="w-full h-full object-cover group-hover:scale-[1.03] transition-transform duration-300"
                    />
                    <div className="absolute inset-0 bg-black/30 opacity-0 group-hover:opacity-100 transition-opacity flex items-center justify-center">
                      <span className="w-10 h-10 rounded-full bg-white text-black flex items-center justify-center shadow-lg">
                        <Play className="w-4 h-4 fill-current ml-0.5" />
                      </span>
                    </div>
                  </div>
                  <p className={`text-sm font-medium truncate ${isCurrent ? accent.text : 'text-white'}`}>
                    {song.title}
                  </p>
                  <p className="text-xs text-zinc-400 truncate mt-0.5">
                    {song.artist} · {formatDuration(song.duration)}
                  </p>
                </button>
              );
            })}
          </div>
        )}
      </section>

      {/* Recommended Music (Audius & Jamendo) */}
      <section aria-label="Recommended Music" className="space-y-4">
        <div className="flex items-center justify-between gap-3">
          <div className="min-w-0">
            <h2 className="font-display text-lg font-semibold text-white">Recommended Music</h2>
            <p className="text-xs text-zinc-400 truncate mt-0.5">{recommendationLabel}</p>
          </div>
          <button
            type="button"
            onClick={onRefreshRecommendations}
            disabled={isLoadingRecommendations}
            aria-label="Refresh online recommendations"
            className="min-h-[40px] inline-flex items-center gap-1.5 px-3.5 rounded-full border border-white/10 text-xs font-medium text-zinc-300 hover:text-white hover:bg-white/10 disabled:opacity-50 transition-colors shrink-0 whitespace-nowrap"
            style={glass}
          >
            <RefreshCw className={`w-3.5 h-3.5 ${isLoadingRecommendations ? 'animate-spin' : ''}`} />
            <span>Refresh</span>
          </button>
        </div>

        {recommendationNotice && (
          <div
            role="status"
            className="flex flex-wrap items-center justify-between gap-3 px-4 py-2.5 rounded-2xl border border-amber-400/20 bg-amber-500/10 text-xs text-amber-200"
          >
            <span className="flex-1 min-w-[200px]">{recommendationNotice}</span>
            <button
              type="button"
              onClick={onRefreshRecommendations}
              className="min-h-[34px] px-3 rounded-full bg-white/15 hover:bg-white/25 text-white font-medium whitespace-nowrap transition-colors"
            >
              Retry
            </button>
          </div>
        )}

        {isLoadingRecommendations && recommendedOnline.length === 0 ? (
          <div className="grid grid-cols-1 md:grid-cols-2 gap-3" aria-label="Loading online recommendations">
            {Array.from({ length: 4 }).map((_, i) => (
              <div
                key={`rec-skeleton-${i}`}
                className="flex items-center gap-3.5 p-3 rounded-2xl border border-white/8 animate-pulse"
                style={glass}
              >
                <div className="w-12 h-12 rounded-xl bg-white/10 shrink-0" />
                <div className="flex-1 space-y-2">
                  <div className="h-3.5 w-2/3 rounded bg-white/10" />
                  <div className="h-3 w-1/2 rounded bg-white/5" />
                </div>
              </div>
            ))}
          </div>
        ) : recommendedOnline.length > 0 ? (
          <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
            {recommendedOnline.map((track) => {
              const isCurrent = currentSongId === track.id;
              return (
                <button
                  key={track.id}
                  type="button"
                  onClick={() => onPlayOnlineTrack(track, recommendedOnline)}
                  aria-label={`Play recommended track ${track.title}`}
                  className="flex items-center gap-3.5 p-3 rounded-2xl border border-white/8 text-left hover:bg-white/[0.07] transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-white/40"
                  style={glass}
                >
                  <img
                    src={track.artwork}
                    alt={track.title}
                    referrerPolicy="no-referrer"
                    className="w-12 h-12 rounded-xl object-cover shrink-0 border border-white/10"
                  />
                  <div className="min-w-0 flex-1">
                    <p className={`text-sm font-medium truncate ${isCurrent ? accent.text : 'text-white'}`}>
                      {track.title}
                    </p>
                    <p className="text-xs text-zinc-400 truncate mt-0.5">
                      {track.artist} · {track.providerLabel} · {track.playbackTier === 'full' ? 'Full Track' : track.playbackTier === 'preview' ? 'Preview' : 'Stream'}
                    </p>
                  </div>
                  <span className="text-xs font-mono tabular-nums text-zinc-500 shrink-0">
                    {track.durationLabel}
                  </span>
                </button>
              );
            })}
          </div>
        ) : (
          <div
            className="rounded-2xl border border-white/10 p-5 flex flex-col sm:flex-row sm:items-center justify-between gap-4"
            style={glass}
          >
            <div className="space-y-1">
              <p className="text-sm font-medium text-white">Online recommendations paused</p>
              <p className="text-xs text-zinc-400">
                Connect to the internet or search Audius &amp; Jamendo to discover new tracks.
              </p>
            </div>
            <div className="flex items-center gap-2 shrink-0">
              <button
                type="button"
                onClick={onRefreshRecommendations}
                className="min-h-[40px] px-4 rounded-full bg-white/12 hover:bg-white/20 text-xs font-medium text-white whitespace-nowrap"
              >
                Retry
              </button>
              <button
                type="button"
                onClick={onNavigateSearch}
                className={`min-h-[40px] inline-flex items-center gap-1.5 px-4 rounded-full text-xs font-semibold whitespace-nowrap ${accent.bg}`}
              >
                <Search className="w-3.5 h-3.5" />
                <span>Search Music</span>
              </button>
            </div>
          </div>
        )}
      </section>

      {/* Popular Artists & Popular Albums (only when local music is imported) */}
      {(popularArtists.length > 0 || popularAlbums.length > 0) && (
        <div className="grid grid-cols-1 lg:grid-cols-2 gap-8">
          <section aria-label="Popular Artists" className="space-y-4">
            <h2 className="font-display text-lg font-semibold text-white">Popular Artists</h2>
            <div className="grid grid-cols-2 sm:grid-cols-3 gap-3">
              {popularArtists.map((artist) => (
                <button
                  key={artist.name}
                  type="button"
                  onClick={() => onPlaySong(artist.firstSong, songs.filter((s) => s.artist === artist.name))}
                  className="flex flex-col items-center text-center p-4 rounded-2xl border border-white/8 hover:bg-white/[0.07] transition-colors"
                  style={glass}
                >
                  <img
                    src={artist.artwork}
                    alt={artist.name}
                    referrerPolicy="no-referrer"
                    className="w-16 h-16 rounded-full object-cover border border-white/15 mb-3"
                  />
                  <p className="text-sm font-medium text-white truncate w-full">{artist.name}</p>
                  <p className="text-xs text-zinc-400 mt-0.5">{artist.trackCount} tracks</p>
                </button>
              ))}
            </div>
          </section>

          <section aria-label="Popular Albums" className="space-y-4">
            <h2 className="font-display text-lg font-semibold text-white">Popular Albums</h2>
            <div className="grid grid-cols-2 sm:grid-cols-3 gap-3">
              {popularAlbums.map((item) => (
                <button
                  key={`${item.album}-${item.artist}`}
                  type="button"
                  onClick={() => onPlaySong(item.tracks[0], item.tracks)}
                  className="text-left p-3 rounded-2xl border border-white/8 hover:bg-white/[0.07] transition-colors"
                  style={glass}
                >
                  <img
                    src={item.artwork}
                    alt={item.album}
                    referrerPolicy="no-referrer"
                    className="w-full aspect-square rounded-xl object-cover border border-white/10 mb-2.5"
                  />
                  <p className="text-sm font-medium text-white truncate">{item.album}</p>
                  <p className="text-xs text-zinc-400 truncate mt-0.5">{item.artist}</p>
                </button>
              ))}
            </div>
          </section>
        </div>
      )}

      {/* Your Playlists */}
      <section aria-label="Your Playlists" className="space-y-4">
        <div className="flex items-center justify-between">
          <h2 className="font-display text-lg font-semibold text-white">Your Playlists</h2>
          <span className="text-xs text-zinc-500 font-mono tabular-nums">
            {playlists.length} {playlists.length === 1 ? 'playlist' : 'playlists'}
          </span>
        </div>
        {playlists.length === 0 ? (
          <div className="rounded-2xl border border-white/8 p-5 text-xs text-zinc-400" style={glass}>
            No playlists yet. Create one in Library once you add or play songs.
          </div>
        ) : (
          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4">
            {playlists.map((pl) => (
              <button
                key={pl.id}
                type="button"
                onClick={() => onOpenPlaylist(pl)}
                className="flex items-center gap-4 p-4 rounded-2xl border border-white/8 text-left hover:bg-white/[0.07] transition-colors"
                style={glass}
              >
                {pl.artwork ? (
                  <img
                    src={pl.artwork}
                    alt={pl.name}
                    referrerPolicy="no-referrer"
                    className="w-16 h-16 rounded-xl object-cover border border-white/10 shrink-0"
                  />
                ) : (
                  <div className="w-16 h-16 rounded-xl bg-white/5 border border-white/10 flex items-center justify-center shrink-0">
                    <Disc3 className="w-6 h-6 text-zinc-400" />
                  </div>
                )}
                <div className="min-w-0">
                  <p className="text-sm font-semibold text-white truncate">{pl.name}</p>
                  <p className="text-xs text-zinc-400 line-clamp-1 mt-0.5">{pl.description || 'Custom playlist'}</p>
                  <p className="text-xs text-zinc-500 font-mono tabular-nums mt-1">
                    {pl.songIds.length} songs
                  </p>
                </div>
              </button>
            ))}
          </div>
        )}
      </section>
    </div>
  );
};
