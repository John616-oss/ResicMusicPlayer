import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  Cast,
  Check,
  ChevronDown,
  ChevronRight,
  ExternalLink,
  Headphones,
  Heart,
  Home,
  Info,
  LayoutTemplate,
  Library,
  ListMusic,
  Maximize2,
  MessageSquareQuote,
  MoreHorizontal,
  Music2,
  Pause,
  Play,
  Plus,
  RefreshCw,
  Repeat,
  Repeat1,
  Search,
  Shuffle,
  SkipBack,
  SkipForward,
  SlidersHorizontal,
  Speaker,
  Trash2,
  Video,
  X,
} from 'lucide-react';
import { fetchLyricsForSong, getCachedLyrics } from '../services/lyricsService';
import type {
  AccentColor,
  NavTab,
  NowPlayingLayout,
  Playlist,
  RepeatMode,
  Song,
  VinylSkin,
} from '../types/music';
import {
  deriveFallbackPalette,
  extractDominantPalette,
  type ArtworkPalette,
} from '../utils/artworkPalette';
import { findActiveLyricIndex, type SongLyrics } from '../utils/lyrics';
import { formatDuration } from '../utils/musicEngine';
import {
  AudioReactiveVisualizer,
  DynamicCinematicBackdrop,
} from './DynamicCinematicBackdrop';
import { ReSicLogo } from './ReSicLogo';

interface NowPlayingModalProps {
  isOpen: boolean;
  activeTab?: NavTab;
  song: Song | null;
  queue: Song[];
  currentIndex: number;
  playlists: Playlist[];
  isPlaying: boolean;
  currentTime: number;
  duration: number;
  shuffle: boolean;
  repeatMode: RepeatMode;
  isFavorite: boolean;
  layout: NowPlayingLayout;
  vinylSkin?: VinylSkin;
  accentColor: AccentColor;
  dynamicArtworkBg: boolean;
  animationsEnabled: boolean;
  getFrequencyBands?: (barCount: number) => number[] | null;
  onSelectOutputDevice?: (deviceId: string) => Promise<boolean>;
  onNavigateTab?: (tab: NavTab) => void;
  onClose: () => void;
  onTogglePlay: () => void;
  onNext: () => void;
  onPrev: () => void;
  onSeek: (seconds: number) => void;
  onToggleShuffle: () => void;
  onCycleRepeat: () => void;
  onToggleFavorite: (songId: string) => void;
  onApplyLayout: (layout: NowPlayingLayout) => void;
  onApplyVinylSkin?: (skin: VinylSkin) => void;
  onSelectQueueIndex: (index: number) => void;
  onRemoveFromQueue: (index: number) => void;
  onAddToPlaylist: (playlistId: string, songId: string) => void;
  onOpenEqualizer: () => void;
  onInspectSong: (song: Song) => void;
  showYouTubeVideo?: boolean;
  onToggleYouTubeVideo?: () => void;
}

interface AudioOutputOption {
  deviceId: string;
  label: string;
  isExternal: boolean;
}

const LAYOUT_OPTIONS: { id: NowPlayingLayout; name: string; description: string }[] = [
  {
    id: 'classic',
    name: 'Classic Immersion',
    description: 'Large artwork, reflection & side rail',
  },
  {
    id: 'vinyl',
    name: 'Vinyl Play',
    description: 'Turntable plinth, skins & tonearm',
  },
  {
    id: 'cassette',
    name: 'Retro Cassette',
    description: 'Dual tape spools, shell & VU bars',
  },
  {
    id: 'minimal',
    name: 'Minimal Focus',
    description: 'Distraction-free cover & crisp controls',
  },
  {
    id: 'fullscreen',
    name: 'Full-Screen Dynamic',
    description: 'Cinematic backdrop, visualizer & lyrics',
  },
];

const VINYL_SKIN_OPTIONS: { id: VinylSkin; label: string; swatch: string }[] = [
  { id: 'black', label: 'Studio Black', swatch: '#141118' },
  { id: 'gold', label: 'Gold Edition', swatch: '#D4AF37' },
  { id: 'ice', label: 'Frosted Ice', swatch: '#BAE6FD' },
  { id: 'neon', label: 'Neon Rim', swatch: '#FF2E93' },
];

export const NowPlayingModal: React.FC<NowPlayingModalProps> = ({
  isOpen,
  activeTab = 'home',
  song,
  queue,
  currentIndex,
  playlists,
  isPlaying,
  currentTime,
  duration,
  shuffle,
  repeatMode,
  isFavorite,
  layout,
  vinylSkin = 'black',
  accentColor,
  dynamicArtworkBg,
  animationsEnabled,
  getFrequencyBands,
  onSelectOutputDevice,
  onNavigateTab,
  onClose,
  onTogglePlay,
  onNext,
  onPrev,
  onSeek,
  onToggleShuffle,
  onCycleRepeat,
  onToggleFavorite,
  onApplyLayout,
  onApplyVinylSkin,
  onSelectQueueIndex,
  onRemoveFromQueue,
  onAddToPlaylist,
  onOpenEqualizer,
  onInspectSong,
  showYouTubeVideo = false,
  onToggleYouTubeVideo,
}) => {
  const [showQueue, setShowQueue] = useState(false);
  const [showMore, setShowMore] = useState(false);
  const [showLayoutPicker, setShowLayoutPicker] = useState(false);
  const [showLyricsSheet, setShowLyricsSheet] = useState(false);
  const [showOutputSheet, setShowOutputSheet] = useState(false);
  const [pendingLayout, setPendingLayout] = useState<NowPlayingLayout>(layout);
  const [pendingVinylSkin, setPendingVinylSkin] = useState<VinylSkin>(vinylSkin);

  const [palette, setPalette] = useState<ArtworkPalette>(() =>
    deriveFallbackPalette(song ? `${song.title} ${song.artist}` : 'resic')
  );
  const [lyrics, setLyrics] = useState<SongLyrics | null>(null);
  const [lyricsLoading, setLyricsLoading] = useState(false);
  const [lyricsReloadNonce, setLyricsReloadNonce] = useState(0);

  const [outputDevices, setOutputDevices] = useState<AudioOutputOption[]>([
    { deviceId: '', label: 'This Device', isExternal: false },
  ]);
  const [activeDeviceId, setActiveDeviceId] = useState<string>('');
  const [activeDeviceLabel, setActiveDeviceLabel] = useState<string>('This Device');

  const inlineLineRefs = useRef<Map<number, HTMLButtonElement>>(new Map());
  const sheetLineRefs = useRef<Map<number, HTMLButtonElement>>(new Map());

  // Extract dominant artwork palette dynamically per song
  useEffect(() => {
    if (!song) return;
    let cancelled = false;
    const seed = `${song.title} ${song.artist}`;
    setPalette(deriveFallbackPalette(seed));
    void extractDominantPalette(song.artwork, seed).then((next) => {
      if (!cancelled) setPalette(next);
    });
    return () => {
      cancelled = true;
    };
  }, [song?.id, song?.artwork, song?.title, song?.artist]);

  // Fetch synced lyrics automatically for every active song
  useEffect(() => {
    if (!isOpen || !song) return;

    const forceRefresh = lyricsReloadNonce > 0;
    const cached = !forceRefresh ? getCachedLyrics(song.id) : null;
    if (cached) {
      setLyrics(cached);
      setLyricsLoading(false);
      return;
    }

    const controller = new AbortController();
    setLyricsLoading(true);
    fetchLyricsForSong(song, { forceRefresh, signal: controller.signal })
      .then((res) => {
        if (!controller.signal.aborted) {
          setLyrics(res);
        }
      })
      .catch(() => {
        // ignore aborts
      })
      .finally(() => {
        if (!controller.signal.aborted) {
          setLyricsLoading(false);
        }
      });

    return () => controller.abort();
  }, [isOpen, song?.id, lyricsReloadNonce]);

  useEffect(() => {
    setLyricsReloadNonce(0);
  }, [song?.id]);

  // Discover real available audio output devices
  useEffect(() => {
    if (!isOpen) return;
    if (typeof navigator === 'undefined' || !navigator.mediaDevices?.enumerateDevices) {
      return;
    }

    let cancelled = false;
    const refreshDevices = async () => {
      try {
        const list = await navigator.mediaDevices.enumerateDevices();
        if (cancelled) return;
        const rawOutputs = list.filter((d) => d.kind === 'audiooutput');
        if (rawOutputs.length > 0) {
          const mapped: AudioOutputOption[] = rawOutputs.map((d, idx) => {
            const clean = d.label?.trim();
            const isDefault = d.deviceId === 'default' || d.deviceId === '' || idx === 0;
            const label = clean || (isDefault ? 'This Device' : `Audio Output ${idx + 1}`);
            return {
              deviceId: d.deviceId,
              label,
              isExternal:
                !isDefault &&
                !/speaker|built-in|default/i.test(label),
            };
          });
          setOutputDevices(mapped);
          const current = mapped.find((o) => o.deviceId === activeDeviceId) ?? mapped[0];
          const display =
            !current.label || /^default$/i.test(current.label) ? 'This Device' : current.label;
          setActiveDeviceLabel(display);
        }
      } catch {
        // ignore permission-restricted browsers
      }
    };

    void refreshDevices();
    navigator.mediaDevices.addEventListener?.('devicechange', refreshDevices);
    return () => {
      cancelled = true;
      navigator.mediaDevices.removeEventListener?.('devicechange', refreshDevices);
    };
  }, [isOpen, activeDeviceId]);

  const activeLyricIndex = useMemo(() => {
    if (!lyrics?.syncedLines.length) return -1;
    return findActiveLyricIndex(lyrics.syncedLines, currentTime);
  }, [lyrics, currentTime]);

  useEffect(() => {
    if (!isOpen || activeLyricIndex < 0) return;
    const behavior = animationsEnabled ? 'smooth' : 'auto';
    if (layout === 'fullscreen') {
      inlineLineRefs.current
        .get(activeLyricIndex)
        ?.scrollIntoView({ behavior, block: 'center' });
    }
    if (showLyricsSheet) {
      sheetLineRefs.current
        .get(activeLyricIndex)
        ?.scrollIntoView({ behavior, block: 'center' });
    }
  }, [activeLyricIndex, isOpen, layout, showLyricsSheet, animationsEnabled]);

  const inlineLyricPreview = useMemo(() => {
    if (lyricsLoading) return 'Syncing lyrics...';
    if (!lyrics) return 'Tap to open lyrics';
    if (lyrics.syncedLines.length > 0) {
      return lyrics.syncedLines[activeLyricIndex]?.text ?? lyrics.syncedLines[0].text;
    }
    if (lyrics.instrumental) return 'Instrumental track';
    if (lyrics.plainLyrics) {
      const firstLine = lyrics.plainLyrics
        .split(/\r?\n/)
        .map((l) => l.trim())
        .find(Boolean);
      return firstLine ?? 'View synchronized lyrics';
    }
    return 'Lyrics unavailable for this track';
  }, [lyricsLoading, lyrics, activeLyricIndex]);

  if (!isOpen || !song) return null;

  const progressPct =
    duration > 0 ? Math.min(100, Math.max(0, (currentTime / duration) * 100)) : 0;
  const showVideoStage = song.sourceKind === 'youtube-music' && showYouTubeVideo;
  const usesSideRail = layout === 'classic' && !showVideoStage;
  const showInlineLyricStrip =
    (layout === 'classic' || layout === 'vinyl' || layout === 'cassette') && !showVideoStage;

  const sourceIndicator =
    song.sourceKind === 'audius'
      ? `Audius · ${song.playbackTier === 'preview' ? 'Preview' : 'Full Stream'}`
      : song.sourceKind === 'jamendo'
      ? `Jamendo · ${song.licenseName || (song.playbackTier === 'preview' ? 'Preview' : 'Free Stream')}`
      : song.sourceKind === 'youtube-music'
      ? 'YouTube Music · Streaming'
      : `Local Audio · ${(song.format || 'AUDIO').toUpperCase()}`;

  const outputButtonText =
    !activeDeviceLabel ||
    activeDeviceLabel === 'This Device' ||
    /system default|default/i.test(activeDeviceLabel)
      ? 'Playing on This Device'
      : `Playing on ${activeDeviceLabel}`;

  const hasExternalOutput = outputDevices.some((d) => d.isExternal);

  const openLayoutPicker = () => {
    setPendingLayout(layout);
    setPendingVinylSkin(vinylSkin);
    setShowLayoutPicker(true);
  };

  const handleRetryLyrics = () => setLyricsReloadNonce((n) => n + 1);

  const handleChooseOutput = async (option: AudioOutputOption) => {
    if (onSelectOutputDevice) {
      await onSelectOutputDevice(option.deviceId);
    }
    setActiveDeviceId(option.deviceId);
    setActiveDeviceLabel(option.label);
    setShowOutputSheet(false);
  };

  const navigateOrClose = (tab: NavTab) => {
    if (onNavigateTab) {
      onNavigateTab(tab);
    } else {
      onClose();
    }
  };

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label={`Now Playing: ${song.title}`}
      className="fixed inset-0 z-50 bg-[#05020A] text-white flex flex-col overflow-hidden"
    >
      {/* Dynamic Artwork + Atmospheric Moon/Cityscape/Sakura Backdrop */}
      <DynamicCinematicBackdrop
        artworkUrl={song.artwork}
        palette={palette}
        mode={layout}
        dynamicArtworkBg={dynamicArtworkBg}
        animationsEnabled={animationsEnabled}
      />

      {/* Transparent Floating Header with ReSic Logo & Brand Name */}
      <header className="relative z-10 flex items-center justify-between px-4 sm:px-8 pt-4 pb-2 max-w-4xl w-full mx-auto shrink-0">
        <div className="flex items-center gap-2.5 min-w-0">
          <button
            type="button"
            onClick={onClose}
            aria-label="Minimize Now Playing"
            className="min-h-[44px] min-w-[44px] flex items-center justify-center rounded-full bg-white/[0.08] hover:bg-white/[0.15] border border-white/[0.14] backdrop-blur-xl transition-transform active:scale-95"
          >
            <ChevronDown className="w-5 h-5" />
          </button>
          <ReSicLogo size={32} accent={accentColor} showWordmark />
        </div>

        <div className="flex items-center gap-2 shrink-0">
          <button
            type="button"
            onClick={openLayoutPicker}
            aria-label="Choose Appearance Mode"
            className="min-h-[44px] px-3.5 rounded-full bg-white/[0.08] hover:bg-white/[0.15] border border-white/[0.14] backdrop-blur-xl text-xs font-medium inline-flex items-center gap-1.5 transition-transform active:scale-95"
          >
            <LayoutTemplate className="w-4 h-4 text-[#FF6EC7]" />
            <span>
              {layout === 'classic'
                ? 'Classic'
                : layout === 'vinyl'
                  ? 'Vinyl'
                  : layout === 'cassette'
                    ? 'Cassette'
                    : layout === 'minimal'
                      ? 'Minimal'
                      : 'Dynamic'}
            </span>
          </button>
          <button
            type="button"
            onClick={() => setShowMore(true)}
            aria-label="More options"
            className="min-h-[44px] min-w-[44px] flex items-center justify-center rounded-full bg-white/[0.08] hover:bg-white/[0.15] border border-white/[0.14] backdrop-blur-xl transition-transform active:scale-95"
          >
            <MoreHorizontal className="w-5 h-5" />
          </button>
        </div>
      </header>

      {/* Main Content */}
      <main className="relative z-10 flex-1 flex flex-col justify-between px-4 sm:px-10 pb-3 pt-1 max-w-3xl w-full mx-auto overflow-hidden">
        {/* Stage Section */}
        {song.sourceKind === 'youtube-music' && showYouTubeVideo ? (
          <div className="flex-1 min-h-[190px]" />
        ) : (
          <div className="flex-1 flex flex-col justify-center min-h-0 py-1.5">
            {/* MODE 01 – CLASSIC IMMERSION */}
            {layout === 'classic' && (
              <div className="w-full h-full flex items-center justify-center gap-4 sm:gap-8 min-h-0">
                <div className="flex-1 flex flex-col items-center justify-center min-w-0">
                  <AlbumArtWithReflection
                    key={song.id}
                    artwork={song.artwork}
                    album={song.album}
                    sizeClass="w-[218px] sm:w-[290px] md:w-[310px]"
                    glowColor={palette.primary}
                  />
                </div>
                <VerticalControlRail
                  isPlaying={isPlaying}
                  isFavorite={isFavorite}
                  songTitle={song.title}
                  onToggleFavorite={() => onToggleFavorite(song.id)}
                  onPrev={onPrev}
                  onTogglePlay={onTogglePlay}
                  onNext={onNext}
                />
              </div>
            )}

            {/* MODE 02 – VINYL PLAY (Centered Audiophile Turntable Plinth + Selectable Skin) */}
            {layout === 'vinyl' && (
              <div className="w-full h-full flex items-center justify-center min-h-0">
                <VinylTurntable
                  key={song.id}
                  artwork={song.artwork}
                  album={song.album}
                  isPlaying={isPlaying}
                  animationsEnabled={animationsEnabled}
                  skin={vinylSkin}
                  glowColor={palette.primary}
                  secondaryGlowColor={palette.secondary}
                />
              </div>
            )}

            {/* MODE 03 – RETRO CASSETTE (Tactile Dual-Spool Analog Deck) */}
            {layout === 'cassette' && (
              <div className="w-full h-full flex items-center justify-center min-h-0">
                <RetroCassetteDeck
                  song={song}
                  isPlaying={isPlaying}
                  animationsEnabled={animationsEnabled}
                  progressPct={progressPct}
                  duration={duration}
                  glowColor={palette.vibrantAccent}
                />
              </div>
            )}

            {/* MODE 04 – MINIMAL FOCUS (Distraction-free Centered Cover) */}
            {layout === 'minimal' && (
              <div className="w-full h-full flex items-center justify-center min-h-0">
                <MinimalFocusStage
                  artwork={song.artwork}
                  album={song.album}
                />
              </div>
            )}

            {/* MODE 03 – FULL-SCREEN DYNAMIC: Artwork Capsule + Floating Glassmorphism Synced Lyrics Panel + Visualizer */}
            {layout === 'fullscreen' && (
              <div className="w-full h-full flex flex-col gap-2.5 min-h-0">
                <div className="flex items-center justify-between gap-3 px-3.5 py-2.5 rounded-2xl bg-[#140A20]/55 border border-white/[0.14] backdrop-blur-2xl shrink-0">
                  <div className="flex items-center gap-3 min-w-0">
                    <img
                      src={song.artwork}
                      alt={`${song.album} cover`}
                      referrerPolicy="no-referrer"
                      className="w-12 h-12 rounded-xl object-cover border border-white/15 shadow-[0_8px_24px_rgba(255,46,147,0.25)] shrink-0"
                    />
                    <div className="min-w-0">
                      <p className="text-sm font-semibold text-white truncate">{song.album}</p>
                      <p className="text-xs text-[#FF6EC7] truncate">{sourceIndicator}</p>
                    </div>
                  </div>
                  <AudioReactiveVisualizer
                    isPlaying={isPlaying}
                    animationsEnabled={animationsEnabled}
                    getFrequencyBands={getFrequencyBands}
                  />
                </div>

                <div className="flex-1 min-h-0 rounded-3xl bg-[#12071F]/55 border border-[#FF5CB8]/25 backdrop-blur-2xl flex flex-col overflow-hidden shadow-[0_20px_60px_rgba(0,0,0,0.65)]">
                  <div className="flex items-center justify-between px-4 py-2.5 border-b border-white/10 shrink-0">
                    <div className="flex items-center gap-2 text-xs font-medium text-fuchsia-200">
                      <MessageSquareQuote className="w-4 h-4 text-[#FF6EC7]" />
                      <span>Synchronized Lyrics</span>
                    </div>
                    <div className="flex items-center gap-1">
                      <button
                        type="button"
                        onClick={handleRetryLyrics}
                        aria-label="Refresh lyrics"
                        className="min-h-[36px] min-w-[36px] flex items-center justify-center rounded-full text-zinc-300 hover:text-white hover:bg-white/10 transition-colors"
                      >
                        <RefreshCw className={`w-3.5 h-3.5 ${lyricsLoading ? 'animate-spin' : ''}`} />
                      </button>
                      <button
                        type="button"
                        onClick={() => setShowLyricsSheet(true)}
                        aria-label="Expand full lyrics"
                        className="min-h-[36px] min-w-[36px] flex items-center justify-center rounded-full text-[#FF6EC7] hover:bg-white/10 transition-colors"
                      >
                        <Maximize2 className="w-3.5 h-3.5" />
                      </button>
                    </div>
                  </div>

                  <div className="flex-1 overflow-y-auto px-4 py-3">
                    {lyricsLoading ? (
                      <div className="h-full flex flex-col items-center justify-center text-center gap-2.5 text-zinc-400">
                        <RefreshCw className="w-5 h-5 animate-spin text-[#FF6EC7]" />
                        <p className="text-xs">Searching synchronized lyrics...</p>
                      </div>
                    ) : lyrics?.syncedLines.length ? (
                      <div className="space-y-2.5 py-1">
                        {lyrics.syncedLines.map((line, idx) => {
                          const isActive = idx === activeLyricIndex;
                          const isPast = activeLyricIndex >= 0 && idx < activeLyricIndex;
                          return (
                            <button
                              key={`${line.timeMs}-${idx}`}
                              ref={(el) => {
                                if (el) inlineLineRefs.current.set(idx, el);
                                else inlineLineRefs.current.delete(idx);
                              }}
                              type="button"
                              onClick={() => onSeek(line.timeMs / 1000)}
                              className={`w-full text-left py-1 px-2 rounded-xl transition-all duration-300 ${
                                isActive
                                  ? 'text-lg sm:text-xl font-display font-bold text-[#FF6EC7] bg-[#FF2E93]/12'
                                  : isPast
                                    ? 'text-sm font-medium text-zinc-400/70 hover:text-zinc-200'
                                    : 'text-sm font-medium text-zinc-200/80 hover:text-white'
                              }`}
                            >
                              {line.text}
                            </button>
                          );
                        })}
                      </div>
                    ) : lyrics?.plainLyrics ? (
                      <div className="text-sm leading-relaxed text-zinc-200 whitespace-pre-line py-1">
                        {lyrics.plainLyrics}
                      </div>
                    ) : lyrics?.instrumental ? (
                      <div className="h-full flex flex-col items-center justify-center text-center gap-1.5 text-zinc-300">
                        <Music2 className="w-7 h-7 text-[#FF6EC7]" />
                        <p className="text-sm font-medium">Instrumental Recording</p>
                        <p className="text-xs text-zinc-400">No vocals detected for this track.</p>
                      </div>
                    ) : (
                      <div className="h-full flex flex-col items-center justify-center text-center gap-2.5">
                        <MessageSquareQuote className="w-7 h-7 text-zinc-500" />
                        <p className="text-xs text-zinc-300">Lyrics unavailable for this track</p>
                        <button
                          type="button"
                          onClick={handleRetryLyrics}
                          className="min-h-[38px] px-4 rounded-full bg-[#FF2E93]/20 hover:bg-[#FF2E93]/30 border border-[#FF5CB8]/40 text-xs font-semibold text-[#FF6EC7] inline-flex items-center gap-1.5"
                        >
                          <RefreshCw className="w-3.5 h-3.5" />
                          <span>Retry Lyrics</span>
                        </button>
                      </div>
                    )}
                  </div>
                </div>
              </div>
            )}
          </div>
        )}

        {/* Lower Section: Song Info, Optional Classic/Vinyl Lyric Strip, Seek, 5 Controls, Audio Output & Floating Nav */}
        <div className="space-y-2.5 pt-1.5 shrink-0">
          {/* Song Title (White), Artist (Neon Pink), Music Source Indicator, Favorite & More */}
          <div className="flex items-start justify-between gap-3">
            <div className="min-w-0 flex-1">
              <h2 className="font-display text-xl sm:text-2xl font-bold tracking-tight text-white truncate">
                {song.title}
              </h2>
              <p className="text-sm font-semibold text-[#FF6EC7] truncate mt-0.5">
                {song.artist}
              </p>
              <p className="text-xs text-purple-200/75 truncate mt-0.5">
                {sourceIndicator} · {song.album}
              </p>
            </div>

            {!usesSideRail && (
              <div className="flex items-center shrink-0">
                <button
                  type="button"
                  onClick={() => onToggleFavorite(song.id)}
                  aria-label={
                    isFavorite
                      ? `Remove ${song.title} from Favorites`
                      : `Favorite ${song.title}`
                  }
                  className={`min-h-[44px] min-w-[44px] flex items-center justify-center rounded-full border backdrop-blur-xl transition-transform active:scale-95 ${
                    isFavorite
                      ? 'bg-[#FF2E93]/22 border-[#FF5CB8]/45 text-[#FF6EC7]'
                      : 'bg-white/[0.08] border-white/[0.14] text-zinc-200 hover:bg-white/[0.15]'
                  }`}
                >
                  <Heart className={`w-5 h-5 ${isFavorite ? 'fill-current' : ''}`} />
                </button>
              </div>
            )}
          </div>

          {/* Classic & Vinyl modes show compact synced lyric preview bar */}
          {showInlineLyricStrip && (
            <button
              type="button"
              onClick={() => setShowLyricsSheet(true)}
              aria-label="Open synchronized lyrics"
              className="w-full min-h-[44px] px-3.5 py-2 rounded-2xl bg-[#140A20]/55 hover:bg-[#140A20]/75 border border-white/[0.14] backdrop-blur-xl flex items-center justify-between gap-3 text-left transition-colors"
            >
              <div className="flex items-center gap-2.5 min-w-0">
                <MessageSquareQuote
                  className={`w-4 h-4 shrink-0 ${
                    activeLyricIndex >= 0 ? 'text-[#FF6EC7]' : 'text-zinc-400'
                  }`}
                />
                <span
                  className={`text-sm font-medium truncate ${
                    activeLyricIndex >= 0 ? 'text-pink-100' : 'text-zinc-300'
                  }`}
                >
                  {inlineLyricPreview}
                </span>
              </div>
              <AudioReactiveVisualizer
                isPlaying={isPlaying}
                animationsEnabled={animationsEnabled}
                getFrequencyBands={getFrequencyBands}
              />
              <ChevronRight className="w-4 h-4 text-[#FF6EC7] shrink-0" />
            </button>
          )}

          {/* Seekable Progress Bar + Timestamps */}
          <div className="space-y-1">
            <input
              type="range"
              min={0}
              max={Math.max(1, Math.floor(duration))}
              value={Math.min(duration, Math.floor(currentTime))}
              onChange={(e) => onSeek(Number(e.target.value))}
              aria-label="Seek playback position"
              className="w-full accent-[#FF2E93] cursor-pointer h-1.5 bg-white/15 rounded-full"
              style={{
                background: `linear-gradient(to right, #FF2E93 ${progressPct}%, rgba(255,255,255,0.18) ${progressPct}%)`,
              }}
            />
            <div className="flex items-center justify-between text-xs font-mono tabular-nums text-zinc-300">
              <span>{formatDuration(currentTime)}</span>
              {usesSideRail && (
                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    onClick={onToggleShuffle}
                    aria-label={shuffle ? 'Disable Shuffle' : 'Enable Shuffle'}
                    aria-pressed={shuffle}
                    className={`min-h-[36px] min-w-[36px] flex items-center justify-center rounded-full transition-colors ${
                      shuffle
                        ? 'text-[#FF6EC7] bg-[#FF2E93]/20'
                        : 'text-zinc-400 hover:text-white'
                    }`}
                  >
                    <Shuffle className="w-4 h-4" />
                  </button>
                  <button
                    type="button"
                    onClick={onCycleRepeat}
                    aria-label={`Repeat mode: ${repeatMode}`}
                    className={`min-h-[36px] min-w-[36px] flex items-center justify-center rounded-full transition-colors ${
                      repeatMode !== 'off'
                        ? 'text-[#FF6EC7] bg-[#FF2E93]/20'
                        : 'text-zinc-400 hover:text-white'
                    }`}
                  >
                    {repeatMode === 'one' ? (
                      <Repeat1 className="w-4 h-4" />
                    ) : (
                      <Repeat className="w-4 h-4" />
                    )}
                  </button>
                </div>
              )}
              <span>{formatDuration(duration)}</span>
            </div>
          </div>

          {/* 5 Circular Glass Playback Controls (Shuffle · Previous · Glowing Play/Pause · Next · Repeat) */}
          {!usesSideRail && (
            <div className="flex items-center justify-between gap-2">
              <button
                type="button"
                onClick={onToggleShuffle}
                aria-label={shuffle ? 'Disable Shuffle' : 'Enable Shuffle'}
                aria-pressed={shuffle}
                className={`min-h-[44px] min-w-[44px] flex items-center justify-center rounded-full border backdrop-blur-xl transition-transform active:scale-95 ${
                  shuffle
                    ? 'text-[#FF6EC7] bg-[#FF2E93]/22 border-[#FF5CB8]/45'
                    : 'text-zinc-300 bg-white/[0.08] border-white/[0.14] hover:bg-white/[0.15]'
                }`}
              >
                <Shuffle className="w-4 h-4" />
              </button>

              <button
                type="button"
                onClick={onPrev}
                aria-label="Previous track"
                className="min-h-[48px] min-w-[48px] flex items-center justify-center rounded-full bg-white/[0.08] border border-white/[0.14] text-[#FF6EC7] hover:bg-white/[0.15] transition-transform active:scale-95"
              >
                <SkipBack className="w-5 h-5 fill-current" />
              </button>

              <button
                type="button"
                onClick={onTogglePlay}
                aria-label={isPlaying ? 'Pause playback' : 'Start playback'}
                className="w-16 h-16 flex items-center justify-center rounded-full bg-[#FF2E93] text-white hover:bg-[#FF5CB8] transition-transform active:scale-95 shadow-[0_0_30px_rgba(255,46,147,0.55)] border border-[#FF85C8]/60"
              >
                {isPlaying ? (
                  <Pause className="w-7 h-7 fill-current" />
                ) : (
                  <Play className="w-7 h-7 fill-current ml-0.5" />
                )}
              </button>

              <button
                type="button"
                onClick={onNext}
                aria-label="Next track"
                className="min-h-[48px] min-w-[48px] flex items-center justify-center rounded-full bg-white/[0.08] border border-white/[0.14] text-[#FF6EC7] hover:bg-white/[0.15] transition-transform active:scale-95"
              >
                <SkipForward className="w-5 h-5 fill-current" />
              </button>

              <button
                type="button"
                onClick={onCycleRepeat}
                aria-label={`Repeat mode: ${repeatMode}`}
                className={`min-h-[44px] min-w-[44px] flex items-center justify-center rounded-full border backdrop-blur-xl transition-transform active:scale-95 ${
                  repeatMode !== 'off'
                    ? 'text-[#FF6EC7] bg-[#FF2E93]/22 border-[#FF5CB8]/45'
                    : 'text-zinc-300 bg-white/[0.08] border-white/[0.14] hover:bg-white/[0.15]'
                }`}
              >
                {repeatMode === 'one' ? (
                  <Repeat1 className="w-4 h-4" />
                ) : (
                  <Repeat className="w-4 h-4" />
                )}
              </button>
            </div>
          )}

          {/* Compact Centered Audio Output Button (Bottom volume slider removed) */}
          <div className="flex justify-center">
            <button
              type="button"
              onClick={() => setShowOutputSheet(true)}
              aria-label="Audio output and device routing"
              className={`min-h-[38px] px-4 rounded-full bg-[#140A20]/60 hover:bg-[#140A20]/80 border backdrop-blur-xl inline-flex items-center gap-2 text-xs font-medium text-white transition-transform active:scale-95 ${
                hasExternalOutput ? 'border-[#FF5CB8]/45' : 'border-white/[0.14]'
              }`}
            >
              {hasExternalOutput ? (
                <Headphones className="w-3.5 h-3.5 text-[#FF6EC7]" />
              ) : (
                <Speaker className="w-3.5 h-3.5 text-[#FF6EC7]" />
              )}
              <span className="truncate max-w-[240px]">{outputButtonText}</span>
            </button>
          </div>

          {/* Floating Glass Bottom Navigation Bar: Home · Playlists · Library · Search */}
          <nav
            aria-label="Player navigation"
            className="grid grid-cols-4 gap-1 p-1 rounded-full bg-[#0E0618]/85 border border-white/[0.14] backdrop-blur-2xl shadow-2xl"
          >
            <button
              type="button"
              onClick={() => navigateOrClose('home')}
              className={`min-h-[44px] rounded-full flex flex-col items-center justify-center gap-0.5 text-[10px] font-medium transition-colors ${
                activeTab === 'home'
                  ? 'bg-[#FF2E93]/20 text-white'
                  : 'text-zinc-400 hover:text-white'
              }`}
            >
              <Home className={`w-4 h-4 ${activeTab === 'home' ? 'text-[#FF6EC7]' : ''}`} />
              <span>Home</span>
            </button>

            <button
              type="button"
              onClick={() => navigateOrClose('library')}
              className={`min-h-[44px] rounded-full flex flex-col items-center justify-center gap-0.5 text-[10px] font-medium transition-colors ${
                activeTab === 'library'
                  ? 'bg-[#FF2E93]/20 text-white'
                  : 'text-zinc-400 hover:text-white'
              }`}
            >
              <ListMusic className={`w-4 h-4 ${activeTab === 'library' ? 'text-[#FF6EC7]' : ''}`} />
              <span>Playlists</span>
            </button>

            <button
              type="button"
              onClick={() => navigateOrClose('local')}
              className={`min-h-[44px] rounded-full flex flex-col items-center justify-center gap-0.5 text-[10px] font-medium transition-colors ${
                activeTab === 'local'
                  ? 'bg-[#FF2E93]/20 text-white'
                  : 'text-zinc-400 hover:text-white'
              }`}
            >
              <Library className={`w-4 h-4 ${activeTab === 'local' ? 'text-[#FF6EC7]' : ''}`} />
              <span>Library</span>
            </button>

            <button
              type="button"
              onClick={() => navigateOrClose('search')}
              className={`min-h-[44px] rounded-full flex flex-col items-center justify-center gap-0.5 text-[10px] font-medium transition-colors ${
                activeTab === 'search'
                  ? 'bg-[#FF2E93]/20 text-white'
                  : 'text-zinc-400 hover:text-white'
              }`}
            >
              <Search className={`w-4 h-4 ${activeTab === 'search' ? 'text-[#FF6EC7]' : ''}`} />
              <span>Search</span>
            </button>
          </nav>
        </div>
      </main>

      {/* Dedicated Full Synchronized Lyrics Modal */}
      {showLyricsSheet && (
        <div
          role="dialog"
          aria-modal="true"
          aria-label={`Lyrics for ${song.title}`}
          className="fixed inset-0 z-50 bg-black/85 backdrop-blur-2xl flex items-end sm:items-center justify-center p-3 sm:p-6"
        >
          <div className="w-full max-w-2xl h-[82vh] rounded-3xl border border-white/15 bg-[#0C0514]/95 flex flex-col overflow-hidden shadow-2xl">
            <div className="flex items-center justify-between gap-3 px-5 py-4 border-b border-white/10">
              <div className="flex items-center gap-3 min-w-0">
                <img
                  src={song.artwork}
                  alt={song.album}
                  referrerPolicy="no-referrer"
                  className="w-11 h-11 rounded-xl object-cover border border-white/15 shrink-0"
                />
                <div className="min-w-0">
                  <h3 className="font-display text-base font-semibold text-white truncate">
                    {song.title}
                  </h3>
                  <p className="text-xs text-[#FF6EC7] truncate">
                    {song.artist}
                    {lyrics?.syncedLines.length
                      ? ' · Tap any line to seek'
                      : lyrics?.plainLyrics
                        ? ' · Lyrics'
                        : ''}
                  </p>
                </div>
              </div>
              <div className="flex items-center gap-1.5 shrink-0">
                <button
                  type="button"
                  onClick={handleRetryLyrics}
                  aria-label="Reload lyrics"
                  className="min-h-[44px] min-w-[44px] flex items-center justify-center rounded-full text-zinc-300 hover:text-white hover:bg-white/10"
                >
                  <RefreshCw className={`w-4 h-4 ${lyricsLoading ? 'animate-spin' : ''}`} />
                </button>
                <button
                  type="button"
                  onClick={() => setShowLyricsSheet(false)}
                  aria-label="Close Lyrics"
                  className="min-h-[44px] min-w-[44px] flex items-center justify-center rounded-full text-zinc-300 hover:text-white hover:bg-white/10"
                >
                  <X className="w-5 h-5" />
                </button>
              </div>
            </div>

            <div className="flex-1 overflow-y-auto px-6 py-6">
              {lyricsLoading ? (
                <div className="h-full flex flex-col items-center justify-center text-center gap-3 text-zinc-400">
                  <RefreshCw className="w-6 h-6 animate-spin text-[#FF6EC7]" />
                  <p className="text-sm">Searching synchronized lyrics...</p>
                </div>
              ) : lyrics?.syncedLines.length ? (
                <div className="space-y-3 py-2">
                  {lyrics.syncedLines.map((line, idx) => {
                    const isActive = idx === activeLyricIndex;
                    const isPast = activeLyricIndex >= 0 && idx < activeLyricIndex;
                    return (
                      <button
                        key={`${line.timeMs}-${idx}`}
                        ref={(el) => {
                          if (el) sheetLineRefs.current.set(idx, el);
                          else sheetLineRefs.current.delete(idx);
                        }}
                        type="button"
                        onClick={() => onSeek(line.timeMs / 1000)}
                        className={`w-full text-left py-1.5 rounded-xl transition-all duration-300 ${
                          isActive
                            ? 'text-xl sm:text-2xl font-display font-bold text-[#FF6EC7] scale-[1.01] origin-left'
                            : isPast
                              ? 'text-base sm:text-lg font-medium text-zinc-500 hover:text-zinc-300'
                              : 'text-base sm:text-lg font-medium text-zinc-400 hover:text-zinc-200'
                        }`}
                      >
                        {line.text}
                      </button>
                    );
                  })}
                </div>
              ) : lyrics?.plainLyrics ? (
                <div className="space-y-3 py-2 text-base sm:text-lg leading-relaxed text-zinc-200 whitespace-pre-line">
                  {lyrics.plainLyrics}
                </div>
              ) : lyrics?.instrumental ? (
                <div className="h-full flex flex-col items-center justify-center text-center gap-2 text-zinc-300">
                  <Music2 className="w-8 h-8 text-[#FF6EC7]" />
                  <p className="text-base font-medium">Instrumental Recording</p>
                  <p className="text-xs text-zinc-400">No vocals detected for this track.</p>
                </div>
              ) : (
                <div className="h-full flex flex-col items-center justify-center text-center gap-3">
                  <MessageSquareQuote className="w-8 h-8 text-zinc-500" />
                  <div>
                    <p className="text-sm font-medium text-zinc-200">Lyrics unavailable</p>
                    <p className="text-xs text-zinc-400 mt-1">
                      Tap retry once connected or enjoy another track.
                    </p>
                  </div>
                  <button
                    type="button"
                    onClick={handleRetryLyrics}
                    className="min-h-[44px] px-4 rounded-full bg-[#FF2E93]/20 hover:bg-[#FF2E93]/30 border border-[#FF5CB8]/40 text-xs font-semibold text-[#FF6EC7] inline-flex items-center gap-2"
                  >
                    <RefreshCw className="w-3.5 h-3.5" />
                    <span>Retry Lyrics</span>
                  </button>
                </div>
              )}
            </div>
          </div>
        </div>
      )}

      {/* Audio Output & Equalizer Sheet */}
      {showOutputSheet && (
        <div
          role="dialog"
          aria-modal="true"
          aria-label="Audio Output and Devices"
          className="fixed inset-0 z-50 bg-black/75 backdrop-blur-md flex items-end sm:items-center justify-center p-4"
        >
          <div className="w-full max-w-md max-h-[85vh] overflow-y-auto rounded-3xl border border-white/15 bg-[#0C0514] p-5 space-y-4">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2.5">
                <Cast className="w-5 h-5 text-[#FF6EC7]" />
                <h3 className="font-display text-base font-semibold text-white">Audio Output</h3>
              </div>
              <button
                type="button"
                onClick={() => setShowOutputSheet(false)}
                aria-label="Close audio output options"
                className="min-h-[44px] min-w-[44px] flex items-center justify-center rounded-full hover:bg-white/10"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <div className="space-y-2">
              {outputDevices.map((dev) => {
                const selected = dev.deviceId === activeDeviceId;
                return (
                  <button
                    key={dev.deviceId || 'default'}
                    type="button"
                    onClick={() => void handleChooseOutput(dev)}
                    className={`w-full min-h-[48px] flex items-center justify-between gap-3 px-4 rounded-2xl border text-left transition-colors ${
                      selected
                        ? 'bg-[#FF2E93]/18 border-[#FF5CB8]/45 text-white'
                        : 'bg-white/[0.04] border-white/10 text-zinc-300 hover:bg-white/[0.08]'
                    }`}
                  >
                    <div className="flex items-center gap-3 min-w-0">
                      {dev.isExternal ? (
                        <Headphones className={`w-4 h-4 shrink-0 ${selected ? 'text-[#FF6EC7]' : 'text-zinc-400'}`} />
                      ) : (
                        <Speaker className={`w-4 h-4 shrink-0 ${selected ? 'text-[#FF6EC7]' : 'text-zinc-400'}`} />
                      )}
                      <span className="text-sm font-medium truncate">{dev.label}</span>
                    </div>
                    {selected && <Check className="w-4 h-4 text-[#FF6EC7] shrink-0" />}
                  </button>
                );
              })}
            </div>

            <div className="pt-2 border-t border-white/10 space-y-2">
              <button
                type="button"
                onClick={() => {
                  setShowOutputSheet(false);
                  onOpenEqualizer();
                }}
                className="w-full min-h-[44px] flex items-center justify-between px-4 rounded-2xl bg-white/[0.06] hover:bg-white/[0.10] text-sm font-medium text-white"
              >
                <span className="inline-flex items-center gap-2.5">
                  <SlidersHorizontal className="w-4 h-4 text-[#FF6EC7]" />
                  <span>Open 5-Band Equalizer</span>
                </span>
                <ChevronRight className="w-4 h-4 text-zinc-400" />
              </button>

              {song.sourceKind === 'youtube-music' && onToggleYouTubeVideo && (
                <button
                  type="button"
                  onClick={() => {
                    onToggleYouTubeVideo();
                    setShowOutputSheet(false);
                  }}
                  className="w-full min-h-[44px] flex items-center justify-between px-4 rounded-2xl bg-white/[0.06] hover:bg-white/[0.10] text-sm font-medium text-white"
                >
                  <span className="inline-flex items-center gap-2.5">
                    <Video className="w-4 h-4 text-[#FF6EC7]" />
                    <span>{showYouTubeVideo ? 'Switch to Audio Cover' : 'Show Music Video'}</span>
                  </span>
                  <ChevronRight className="w-4 h-4 text-zinc-400" />
                </button>
              )}
            </div>
          </div>
        </div>
      )}

      {/* More Options Modal (Queue, Appearance, Search, Audio Info, Equalizer, Playlists) */}
      {showMore && (
        <div
          role="dialog"
          aria-label="More options"
          className="fixed inset-0 z-50 bg-black/75 backdrop-blur-md flex items-end sm:items-center justify-center p-4"
        >
          <div className="w-full max-w-md rounded-3xl border border-white/15 bg-[#0C0514] p-5 space-y-2.5 max-h-[85vh] overflow-y-auto">
            <div className="flex items-center justify-between pb-1">
              <h3 className="font-display text-base font-semibold text-white">More Options</h3>
              <button
                type="button"
                onClick={() => setShowMore(false)}
                aria-label="Close options"
                className="min-h-[44px] min-w-[44px] flex items-center justify-center rounded-full hover:bg-white/10"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <button
              type="button"
              onClick={() => {
                setShowMore(false);
                setShowQueue(true);
              }}
              className="w-full min-h-[44px] flex items-center gap-3 px-3.5 rounded-xl bg-white/[0.05] hover:bg-white/10 text-sm text-white"
            >
              <ListMusic className="w-4 h-4 text-[#FF6EC7]" />
              <span>Up Next Queue ({queue.length})</span>
            </button>

            <button
              type="button"
              onClick={() => {
                setShowMore(false);
                onInspectSong(song);
              }}
              className="w-full min-h-[44px] flex items-center gap-3 px-3.5 rounded-xl bg-white/[0.05] hover:bg-white/10 text-sm text-white"
            >
              <Info className="w-4 h-4 text-[#FF6EC7]" />
              <span>Audio File Information</span>
            </button>

            <button
              type="button"
              onClick={() => {
                setShowMore(false);
                onOpenEqualizer();
              }}
              className="w-full min-h-[44px] flex items-center gap-3 px-3.5 rounded-xl bg-white/[0.05] hover:bg-white/10 text-sm text-white"
            >
              <SlidersHorizontal className="w-4 h-4 text-[#FF6EC7]" />
              <span>Equalizer & Audio DSP</span>
            </button>

            {song.sourceKind === 'youtube-music' &&
              (song.youtubeVideoId || song.youtubePlaylistId) && (
                <a
                  href={
                    song.youtubePlaylistId
                      ? `https://music.youtube.com/playlist?list=${encodeURIComponent(song.youtubePlaylistId)}`
                      : `https://music.youtube.com/watch?v=${encodeURIComponent(song.youtubeVideoId ?? '')}`
                  }
                  target="_blank"
                  rel="noopener noreferrer"
                  className="w-full min-h-[44px] flex items-center gap-3 px-3.5 rounded-xl bg-white/[0.05] hover:bg-white/10 text-sm text-white"
                >
                  <ExternalLink className="w-4 h-4 text-[#FF6EC7]" />
                  <span>Open in YouTube Music</span>
                </a>
              )}

            <div className="space-y-1.5 pt-2 border-t border-white/10">
              <p className="text-xs font-medium text-zinc-400 px-1">Add to Playlist</p>
              {playlists.map((pl) => (
                <button
                  key={pl.id}
                  type="button"
                  onClick={() => {
                    onAddToPlaylist(pl.id, song.id);
                    setShowMore(false);
                  }}
                  className="w-full min-h-[44px] flex items-center gap-2.5 px-3.5 rounded-xl hover:bg-white/10 text-sm text-zinc-200"
                >
                  <Plus className="w-4 h-4 text-[#FF6EC7]" />
                  <span className="truncate">{pl.name}</span>
                </button>
              ))}
            </div>
          </div>
        </div>
      )}

      {/* 5-Mode Appearance Selector Modal */}
      {showLayoutPicker && (
        <div
          role="dialog"
          aria-modal="true"
          aria-label="Player Appearance Selector"
          className="fixed inset-0 z-50 bg-black/80 backdrop-blur-xl flex items-center justify-center p-4"
        >
          <div className="w-full max-w-3xl max-h-[88vh] rounded-3xl border border-white/15 bg-[#0C0514] flex flex-col overflow-hidden shadow-2xl">
            <div className="flex items-center justify-between gap-3 px-5 py-4 border-b border-white/10 shrink-0">
              <div className="min-w-0">
                <h3 className="font-display text-lg font-semibold text-white">
                  Player Appearance
                </h3>
                <p className="text-xs text-zinc-400 mt-0.5">
                  Switch between Classic, Vinyl Skins, Retro Cassette, Minimal Focus, and Dynamic
                </p>
              </div>
              <button
                type="button"
                onClick={() => setShowLayoutPicker(false)}
                aria-label="Close appearance selector"
                className="min-h-[44px] min-w-[44px] flex items-center justify-center rounded-full hover:bg-white/10 shrink-0"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <div className="flex-1 overflow-y-auto px-5 py-4 space-y-4">
              <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-3">
              {LAYOUT_OPTIONS.map((opt) => {
                const selected = pendingLayout === opt.id;
                return (
                  <button
                    key={opt.id}
                    type="button"
                    onClick={() => setPendingLayout(opt.id)}
                    aria-pressed={selected}
                    className={`p-3.5 rounded-2xl border text-left transition-all ${
                      selected
                        ? 'border-[#FF5CB8]/65 bg-[#FF2E93]/14'
                        : 'border-white/10 bg-white/[0.03] hover:bg-white/[0.06]'
                    }`}
                  >
                    <div className="h-24 rounded-xl bg-[#05020A] border border-white/10 mb-3 flex items-center justify-center p-2.5 overflow-hidden relative">
                      {opt.id === 'classic' && (
                        <div className="w-full flex items-center justify-between gap-2">
                          <div className="flex-1 flex flex-col items-center gap-1.5">
                            <img
                              src={song.artwork}
                              alt=""
                              className="w-11 h-11 rounded-lg object-cover"
                            />
                            <div className="w-12 h-1 rounded bg-[#FF6EC7]/70" />
                          </div>
                          <div className="flex flex-col gap-1">
                            <span className="w-2.5 h-2.5 rounded-full bg-white/25" />
                            <span className="w-2.5 h-2.5 rounded-full bg-[#FF2E93]" />
                            <span className="w-2.5 h-2.5 rounded-full bg-white/25" />
                          </div>
                        </div>
                      )}
                      {opt.id === 'vinyl' && (
                        <div className="w-full h-full flex flex-col items-center justify-center gap-1.5">
                          <div className="relative w-16 h-14 rounded-xl bg-gradient-to-br from-[#191124] to-[#08040d] border border-white/15 flex items-center justify-center shadow-inner">
                            <div className="w-11 h-11 rounded-full bg-zinc-950 border border-white/20 flex items-center justify-center mr-1">
                              <img
                                src={song.artwork}
                                alt=""
                                className="w-5 h-5 rounded-full object-cover"
                              />
                            </div>
                            <span className="absolute top-2 right-2 w-1.5 h-1.5 rounded-full bg-zinc-300" />
                            <span className="absolute top-2.5 right-2.5 w-0.5 h-6 bg-zinc-400 rotate-[18deg] origin-top rounded-full" />
                          </div>
                        </div>
                      )}
                      {opt.id === 'cassette' && (
                        <div className="w-28 h-16 rounded-lg bg-gradient-to-b from-zinc-800 to-zinc-950 border border-white/20 p-1.5 flex flex-col justify-between">
                          <div className="h-5 rounded bg-amber-100/90 px-1.5 flex items-center justify-between">
                            <span className="w-12 h-1 rounded bg-zinc-900/70" />
                            <span className="text-[7px] font-mono font-bold text-zinc-900">90m</span>
                          </div>
                          <div className="flex items-center justify-center gap-4">
                            <span className="w-4 h-4 rounded-full border-2 border-zinc-300/70 bg-black" />
                            <span className="w-4 h-4 rounded-full border-2 border-zinc-300/70 bg-black" />
                          </div>
                        </div>
                      )}
                      {opt.id === 'minimal' && (
                        <div className="flex flex-col items-center gap-2">
                          <img
                            src={song.artwork}
                            alt=""
                            className="w-11 h-11 rounded-lg object-cover border border-white/15"
                          />
                          <span className="w-16 h-0.5 rounded bg-white/40" />
                        </div>
                      )}
                      {opt.id === 'fullscreen' && (
                        <>
                          <div className="absolute inset-0 bg-gradient-to-b from-[#421048] via-[#170624] to-[#05020A]" />
                          <div className="relative z-10 flex flex-col items-center gap-2 w-full px-2">
                            <div className="w-full h-10 rounded-lg bg-white/10 border border-[#FF5CB8]/40 flex flex-col justify-center px-2 gap-1">
                              <span className="w-3/4 h-1 rounded bg-[#FF6EC7]" />
                              <span className="w-1/2 h-1 rounded bg-white/40" />
                            </div>
                            <div className="flex items-center gap-1.5">
                              <span className="w-2 h-2 rounded-full bg-white/70" />
                              <span className="w-4 h-4 rounded-full bg-[#FF2E93] shadow-[0_0_8px_#FF2E93]" />
                              <span className="w-2 h-2 rounded-full bg-white/70" />
                            </div>
                          </div>
                        </>
                      )}
                    </div>
                    <p className="text-sm font-semibold text-white">{opt.name}</p>
                    <p className="text-xs text-zinc-400 mt-0.5">{opt.description}</p>
                  </button>
                );
              })}
              </div>

              {pendingLayout === 'vinyl' && (
                <div className="p-3.5 rounded-2xl bg-white/[0.03] border border-white/10 space-y-2.5">
                  <p className="text-xs font-medium text-zinc-300">Vinyl Disc Skin</p>
                  <div className="grid grid-cols-2 sm:grid-cols-4 gap-2">
                    {VINYL_SKIN_OPTIONS.map((skin) => (
                      <button
                        key={skin.id}
                        type="button"
                        onClick={() => setPendingVinylSkin(skin.id)}
                        className={`min-h-[40px] px-3 rounded-xl text-xs font-semibold inline-flex items-center justify-center gap-2 border ${
                          pendingVinylSkin === skin.id
                            ? 'bg-white text-black border-white'
                            : 'bg-white/[0.05] text-zinc-300 border-white/10 hover:bg-white/10'
                        }`}
                      >
                        <span
                          aria-hidden="true"
                          className="w-3 h-3 rounded-full border border-white/30 shrink-0"
                          style={{ backgroundColor: skin.swatch }}
                        />
                        <span>{skin.label}</span>
                      </button>
                    ))}
                  </div>
                </div>
              )}
            </div>

            <div className="flex items-center justify-end gap-2 px-5 py-3.5 border-t border-white/10 bg-[#0C0514] shrink-0">
              <button
                type="button"
                onClick={() => setShowLayoutPicker(false)}
                className="min-h-[44px] px-4 rounded-xl text-sm text-zinc-300 hover:bg-white/10"
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={() => {
                  onApplyLayout(pendingLayout);
                  onApplyVinylSkin?.(pendingVinylSkin);
                  setShowLayoutPicker(false);
                }}
                className="min-h-[44px] px-5 rounded-xl text-sm font-semibold bg-[#FF2E93] text-white hover:bg-[#FF5CB8]"
              >
                Apply
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Queue Modal */}
      {showQueue && (
        <div
          role="dialog"
          aria-modal="true"
          aria-label="Playback Queue"
          className="fixed inset-0 z-50 bg-black/80 backdrop-blur-xl flex items-end sm:items-center justify-center p-4"
        >
          <div className="w-full max-w-lg max-h-[80vh] rounded-3xl border border-white/15 bg-[#0C0514] flex flex-col overflow-hidden">
            <div className="flex items-center justify-between px-5 py-4 border-b border-white/10">
              <h3 className="font-display text-base font-semibold text-white">
                Up Next · {queue.length} songs
              </h3>
              <button
                type="button"
                onClick={() => setShowQueue(false)}
                aria-label="Close Queue"
                className="min-h-[44px] min-w-[44px] flex items-center justify-center rounded-full hover:bg-white/10"
              >
                <X className="w-4 h-4" />
              </button>
            </div>
            <div className="overflow-y-auto divide-y divide-white/8">
              {queue.map((qSong, idx) => {
                const active = idx === currentIndex;
                return (
                  <div
                    key={`${qSong.id}-${idx}`}
                    className={`flex items-center gap-3 px-5 py-3 ${
                      active ? 'bg-[#FF2E93]/14' : 'hover:bg-white/[0.04]'
                    }`}
                  >
                    <button
                      type="button"
                      onClick={() => onSelectQueueIndex(idx)}
                      className="flex items-center gap-3 flex-1 min-w-0 text-left min-h-[44px]"
                    >
                      <img
                        src={qSong.artwork}
                        alt={qSong.album}
                        referrerPolicy="no-referrer"
                        className="w-10 h-10 rounded-lg object-cover border border-white/10 shrink-0"
                      />
                      <div className="min-w-0">
                        <p
                          className={`text-sm font-medium truncate ${
                            active ? 'text-[#FF6EC7]' : 'text-white'
                          }`}
                        >
                          {qSong.title}
                        </p>
                        <p className="text-xs text-zinc-400 truncate">{qSong.artist}</p>
                      </div>
                    </button>
                    <button
                      type="button"
                      onClick={() => onRemoveFromQueue(idx)}
                      aria-label={`Remove ${qSong.title} from queue`}
                      className="min-h-[44px] min-w-[44px] flex items-center justify-center rounded-lg text-zinc-400 hover:text-rose-400 hover:bg-white/10"
                    >
                      <Trash2 className="w-4 h-4" />
                    </button>
                  </div>
                );
              })}
            </div>
          </div>
        </div>
      )}
    </div>
  );
};

interface AlbumArtWithReflectionProps {
  artwork: string;
  album: string;
  sizeClass: string;
  glowColor: string;
}

const AlbumArtWithReflection: React.FC<AlbumArtWithReflectionProps> = ({
  artwork,
  album,
  sizeClass,
  glowColor,
}) => (
  <div className={`relative ${sizeClass} flex flex-col items-center`}>
    <div
      aria-hidden="true"
      className="absolute -inset-4 rounded-[36px] opacity-40 blur-2xl pointer-events-none transition-colors duration-700"
      style={{ background: glowColor }}
    />
    <div className="relative w-full aspect-square rounded-3xl overflow-hidden border border-white/15 bg-zinc-950 shadow-[0_26px_70px_rgba(0,0,0,0.88)]">
      <img
        src={artwork}
        alt={`${album} cover`}
        referrerPolicy="no-referrer"
        className="w-full h-full object-cover"
      />
      <div className="absolute inset-0 ring-1 ring-inset ring-white/12 rounded-3xl pointer-events-none" />
    </div>
    <div
      aria-hidden="true"
      className="relative w-[92%] h-7 mt-1 rounded-b-3xl overflow-hidden opacity-25 pointer-events-none select-none"
    >
      <img
        src={artwork}
        alt=""
        referrerPolicy="no-referrer"
        className="w-full h-full object-cover object-bottom scale-y-[-1] blur-[1.5px]"
      />
      <div className="absolute inset-0 bg-gradient-to-b from-black/25 via-black/75 to-black" />
    </div>
  </div>
);

interface VinylTurntableProps {
  artwork: string;
  album: string;
  isPlaying: boolean;
  animationsEnabled: boolean;
  skin: VinylSkin;
  glowColor: string;
  secondaryGlowColor: string;
}

const VinylTurntable: React.FC<VinylTurntableProps> = ({
  artwork,
  album,
  isPlaying,
  animationsEnabled,
  skin,
  glowColor,
  secondaryGlowColor,
}) => {
  const discBg =
    skin === 'gold'
      ? 'radial-gradient(circle at center, #785513 47%, #b88928 49.5%, #5c3f0c 51.5%, transparent 52%), repeating-radial-gradient(circle at center, #6c4d12 0px, #85611a 2.2px, #d4af37 3px, #7b5814 4.2px)'
      : skin === 'ice'
        ? 'radial-gradient(circle at center, rgba(186,230,253,0.22) 47%, rgba(224,242,254,0.35) 49.5%, rgba(125,211,252,0.18) 51.5%, transparent 52%), repeating-radial-gradient(circle at center, rgba(224,242,254,0.12) 0px, rgba(186,230,253,0.20) 2.2px, rgba(255,255,255,0.26) 3px, rgba(186,230,253,0.14) 4.2px)'
        : skin === 'neon'
          ? 'radial-gradient(circle at center, #110617 47%, #2a0a2e 49.5%, #09030d 51.5%, transparent 52%), repeating-radial-gradient(circle at center, #0c0410 0px, #120618 2.2px, #3b1042 3px, #0b0410 4.2px)'
          : 'radial-gradient(circle at center, #09080c 47%, #141118 49.5%, #07060a 51.5%, transparent 52%), repeating-radial-gradient(circle at center, #08070b 0px, #08070b 2.2px, #1a1621 3px, #0a090e 4.2px)';

  const discBorderClass =
    skin === 'neon'
      ? 'border-2 border-[#FF2E93]/85 shadow-[0_0_24px_rgba(255,46,147,0.45)]'
      : skin === 'gold'
        ? 'border border-amber-300/60 shadow-[0_10px_28px_rgba(0,0,0,0.88)]'
        : skin === 'ice'
          ? 'border border-sky-200/55 shadow-[0_10px_28px_rgba(14,165,233,0.28)]'
          : 'border border-white/15 shadow-[0_10px_28px_rgba(0,0,0,0.88)]';

  return (
  <div
    className="relative mx-auto flex items-center justify-center select-none"
    style={{ width: 'min(78vw, 36vh, 336px)', aspectRatio: '1.06 / 1' }}
  >
    {/* Dynamic artwork atmospheric platter halo */}
    <div
      aria-hidden="true"
      className={`absolute -inset-4 rounded-[44px] blur-3xl pointer-events-none transition-opacity duration-700 ${
        isPlaying ? 'opacity-50' : 'opacity-22'
      }`}
      style={{
        background: `radial-gradient(circle at 44% 50%, ${glowColor}, ${secondaryGlowColor} 58%, transparent 80%)`,
      }}
    />

    {/* Brushed Anodized Obsidian Turntable Plinth */}
    <div
      className="relative w-full h-full rounded-[30px] sm:rounded-[34px] border border-white/[0.14] shadow-[0_28px_72px_rgba(0,0,0,0.92),inset_0_1px_0_rgba(255,255,255,0.14)] overflow-hidden"
      style={{
        background:
          skin === 'ice'
            ? 'linear-gradient(145deg, #0f172a 0%, #060913 50%, #0c1424 100%)'
            : 'linear-gradient(145deg, #1b1126 0%, #0b0612 50%, #140b20 100%)',
      }}
    >
      {/* Subtle brushed-metal horizontal grain */}
      <div
        aria-hidden="true"
        className="absolute inset-0 opacity-[0.07] pointer-events-none"
        style={{
          backgroundImage:
            'repeating-linear-gradient(0deg, rgba(255,255,255,0.5) 0px, transparent 1px, transparent 3px)',
        }}
      />

      {/* Precision corner chassis screws */}
      <span aria-hidden="true" className="absolute top-3 left-3 w-1.5 h-1.5 rounded-full bg-white/25 ring-1 ring-black/60" />
      <span aria-hidden="true" className="absolute top-3 right-3 w-1.5 h-1.5 rounded-full bg-white/25 ring-1 ring-black/60" />
      <span aria-hidden="true" className="absolute bottom-3 left-3 w-1.5 h-1.5 rounded-full bg-white/25 ring-1 ring-black/60" />
      <span aria-hidden="true" className="absolute bottom-3 right-3 w-1.5 h-1.5 rounded-full bg-white/25 ring-1 ring-black/60" />

      {/* Speed & Pitch Strobe Indicator (Static solid glow when active, no decorative blink) */}
      <div
        aria-hidden="true"
        className="absolute bottom-3.5 left-4 flex items-center gap-1.5 pointer-events-none"
      >
        <span
          className={`w-1.5 h-3 rounded-full transition-all duration-300 ${
            isPlaying
              ? 'bg-[#FF4FA3] shadow-[0_0_8px_#FF4FA3]'
              : 'bg-zinc-600'
          }`}
        />
        <span className="text-[9px] font-mono tracking-[0.16em] text-zinc-400 uppercase">
          33⅓
        </span>
      </div>

      {/* Machined Stroboscopic Platter Well (centered at 47%, 50%) */}
      <div
        className="absolute top-1/2 -translate-y-1/2 rounded-full flex items-center justify-center shadow-[0_14px_34px_rgba(0,0,0,0.9),inset_0_4px_14px_rgba(0,0,0,0.95)] border border-white/[0.12]"
        style={{
          left: '3.8%',
          width: '81.1%',
          height: '86%',
          background:
            'radial-gradient(circle at center, #060409 76%, #241b2e 94%, #100b17 100%)',
        }}
      >
        {/* Strobe perimeter ticks */}
        <div
          aria-hidden="true"
          className="absolute inset-[2px] rounded-full opacity-55 pointer-events-none"
          style={{
            background:
              'repeating-conic-gradient(from 0deg, rgba(255,255,255,0.28) 0deg 1.4deg, transparent 1.4deg 5deg)',
            WebkitMaskImage:
              'radial-gradient(circle, transparent 67%, black 68%, black 70.5%, transparent 71.5%)',
            maskImage:
              'radial-gradient(circle, transparent 67%, black 68%, black 70.5%, transparent 71.5%)',
          }}
        />

        {/* Spinning Multi-Band Vinyl LP Record */}
        <div
          data-testid="vinyl-disc"
          data-skin={skin}
          data-playing={isPlaying ? 'true' : 'false'}
          className={`relative w-[91%] h-[91%] rounded-full flex items-center justify-center ${discBorderClass} ${
            animationsEnabled ? 'vinyl-disc' : ''
          } ${isPlaying ? 'vinyl-disc-playing' : 'vinyl-disc-paused'}`}
          style={{ background: discBg }}
        >
          {/* Pressed LP track band rings */}
          <div
            aria-hidden="true"
            className="absolute inset-[13%] rounded-full border border-black/80 shadow-[0_0_0_1px_rgba(255,255,255,0.04)] pointer-events-none"
          />
          <div
            aria-hidden="true"
            className="absolute inset-[22%] rounded-full border border-black/80 shadow-[0_0_0_1px_rgba(255,255,255,0.05)] pointer-events-none"
          />

          {/* Anisotropic Dual Light Sheen across grooves */}
          <div
            aria-hidden="true"
            className="absolute inset-0 rounded-full opacity-55 pointer-events-none"
            style={{
              background:
                skin === 'gold'
                  ? 'conic-gradient(from 32deg, transparent 0deg, rgba(254,240,138,0.35) 28deg, rgba(255,255,255,0.24) 44deg, transparent 74deg, transparent 178deg, rgba(255,255,255,0.22) 210deg, rgba(245,158,11,0.28) 230deg, transparent 260deg)'
                  : skin === 'ice'
                    ? 'conic-gradient(from 32deg, transparent 0deg, rgba(186,230,253,0.4) 28deg, rgba(255,255,255,0.35) 44deg, transparent 74deg, transparent 178deg, rgba(255,255,255,0.32) 210deg, rgba(56,189,248,0.3) 230deg, transparent 260deg)'
                    : 'conic-gradient(from 32deg, transparent 0deg, rgba(255,110,199,0.22) 28deg, rgba(255,255,255,0.16) 44deg, transparent 74deg, transparent 178deg, rgba(255,255,255,0.15) 210deg, rgba(255,46,147,0.18) 230deg, transparent 260deg)',
            }}
          />

          {/* Glossy Run-Out Deadwax Zone */}
          <div
            aria-hidden="true"
            className="absolute w-[52%] h-[52%] rounded-full border border-white/[0.06] pointer-events-none"
            style={{
              background:
                skin === 'gold'
                  ? 'radial-gradient(circle, rgba(253,224,71,0.12) 0%, rgba(46,32,6,0.90) 72%, rgba(28,18,3,0.96) 100%)'
                  : skin === 'ice'
                    ? 'radial-gradient(circle, rgba(224,242,254,0.22) 0%, rgba(15,23,42,0.55) 72%, rgba(8,15,30,0.75) 100%)'
                    : 'radial-gradient(circle, rgba(255,255,255,0.05) 0%, rgba(12,10,16,0.92) 72%, rgba(8,7,11,0.98) 100%)',
            }}
          />

          {/* Center Picture Label + Machined Spindle */}
          <div className="relative w-[42%] h-[42%] rounded-full overflow-hidden border-[3px] border-[#191520] shadow-[0_4px_14px_rgba(0,0,0,0.8)]">
            <img
              src={artwork}
              alt={`${album} vinyl center`}
              referrerPolicy="no-referrer"
              className="w-full h-full object-cover"
            />
            <div
              aria-hidden="true"
              className="absolute inset-1.5 rounded-full border border-white/20 pointer-events-none"
            />
            <div
              aria-hidden="true"
              className="absolute inset-0 m-auto w-4 h-4 rounded-full shadow-[0_2px_6px_rgba(0,0,0,0.9)] flex items-center justify-center"
              style={{
                background:
                  'radial-gradient(circle at 35% 35%, #f4f4f5, #a1a1aa 55%, #52525b 100%)',
              }}
            >
              <span className="w-1.5 h-1.5 rounded-full bg-[#09060d] ring-1 ring-[#FF4FA3]/40" />
            </div>
          </div>
        </div>
      </div>

      {/* Arm Rest Cradle Post on Right Plinth */}
      <div
        aria-hidden="true"
        className="absolute pointer-events-none"
        style={{ left: '84.5%', top: '57%', transform: 'translate(-50%, -50%)' }}
      >
        <div className="w-3.5 h-3.5 rounded-full bg-zinc-900 border border-white/25 shadow flex items-center justify-center">
          <span className="w-1.5 h-1.5 rounded-full bg-zinc-500" />
        </div>
      </div>

      {/* Articulated Counterweighted S-Tonearm Assembly (Pivot at 84% x, 17% y) */}
      <svg
        aria-hidden="true"
        viewBox="0 0 106 100"
        className="absolute inset-0 w-full h-full pointer-events-none z-20"
      >
        <defs>
          <linearGradient id="tonearmMetal" x1="0%" y1="0%" x2="100%" y2="0%">
            <stop offset="0%" stopColor="#d4d4d8" />
            <stop offset="45%" stopColor="#fafafa" />
            <stop offset="100%" stopColor="#71717a" />
          </linearGradient>
          <linearGradient id="counterWeightGrad" x1="0%" y1="0%" x2="100%" y2="0%">
            <stop offset="0%" stopColor="#52525b" />
            <stop offset="50%" stopColor="#e4e4e7" />
            <stop offset="100%" stopColor="#3f3f46" />
          </linearGradient>
        </defs>

        {/* Knurled Gimbal Turret Base */}
        <circle cx="89" cy="17" r="8.2" fill="#14111a" stroke="rgba(255,255,255,0.25)" strokeWidth="0.9" />
        <circle cx="89" cy="17" r="5.4" fill="#272230" stroke="rgba(255,255,255,0.16)" strokeWidth="0.6" />

        {/* Rotating Arm Group around Gimbal Pivot (89, 17) */}
        <g
          style={{
            transformOrigin: '89px 17px',
            transformBox: 'view-box',
            transform: isPlaying ? 'rotate(22deg)' : 'rotate(-4deg)',
            transition: animationsEnabled
              ? 'transform 560ms cubic-bezier(0.22, 1, 0.36, 1)'
              : 'none',
          }}
        >
          {/* Rear Brass/Titanium Counterweight */}
          <rect
            x="85.8"
            y="6.2"
            width="6.4"
            height="7.4"
            rx="1.6"
            fill="url(#counterWeightGrad)"
            stroke="rgba(255,255,255,0.28)"
            strokeWidth="0.5"
          />
          <line x1="86" y1="8.5" x2="92" y2="8.5" stroke="#FF4FA3" strokeWidth="0.6" opacity="0.7" />

          {/* S-Curved Metallic Tonearm Tube */}
          <path
            d="M 89 13.5 L 89 27 C 89 34 92 38 91.2 44.5 C 90.6 49.5 89.2 52 89 55"
            fill="none"
            stroke="rgba(0,0,0,0.65)"
            strokeWidth="3.2"
            strokeLinecap="round"
          />
          <path
            d="M 89 13.5 L 89 27 C 89 34 92 38 91.2 44.5 C 90.6 49.5 89.2 52 89 55"
            fill="none"
            stroke="url(#tonearmMetal)"
            strokeWidth="2.1"
            strokeLinecap="round"
          />

          {/* Pivot Bearing Cap */}
          <circle cx="89" cy="17" r="2.7" fill="#e4e4e7" stroke="#18181b" strokeWidth="0.7" />

          {/* Angled Carbon Headshell & Finger Lift */}
          <g transform="translate(89, 55) rotate(12)">
            <line x1="1.8" y1="1.5" x2="5.2" y2="0.2" stroke="#d4d4d8" strokeWidth="0.9" strokeLinecap="round" />
            <rect
              x="-2.5"
              y="-0.5"
              width="5"
              height="8.6"
              rx="1.3"
              fill="#18141f"
              stroke="rgba(255,255,255,0.32)"
              strokeWidth="0.6"
            />
            <circle
              cx="0"
              cy="6"
              r="1.35"
              fill={isPlaying ? '#FF4FA3' : '#71717a'}
            />
          </g>
        </g>
      </svg>
    </div>
  </div>
  );
};

interface RetroCassetteDeckProps {
  song: Song;
  isPlaying: boolean;
  animationsEnabled: boolean;
  progressPct: number;
  duration: number;
  glowColor: string;
}

const RetroCassetteDeck: React.FC<RetroCassetteDeckProps> = ({
  song,
  isPlaying,
  animationsEnabled,
  progressPct,
  duration,
  glowColor,
}) => {
  const leftTapeRatio = Math.max(0.45, 1 - (progressPct / 100) * 0.45);
  const rightTapeRatio = Math.max(0.45, 0.55 + (progressPct / 100) * 0.45);

  return (
    <div
      className="relative mx-auto flex flex-col items-center justify-center select-none w-full"
      style={{ maxWidth: 'min(88vw, 370px)' }}
    >
      <div
        aria-hidden="true"
        className="absolute -inset-6 rounded-[44px] opacity-35 blur-3xl pointer-events-none transition-colors duration-700"
        style={{ background: glowColor }}
      />

      {/* Cassette Chassis */}
      <div
        className="relative w-full aspect-[1.58/1] rounded-2xl border border-white/20 p-3.5 sm:p-4 flex flex-col justify-between shadow-[0_26px_70px_rgba(0,0,0,0.9),inset_0_1px_0_rgba(255,255,255,0.16)] overflow-hidden"
        style={{
          background: 'linear-gradient(155deg, #27272c 0%, #141418 55%, #0c0c10 100%)',
        }}
      >
        <span aria-hidden="true" className="absolute top-2.5 left-2.5 w-2 h-2 rounded-full bg-zinc-700 border border-black/60" />
        <span aria-hidden="true" className="absolute top-2.5 right-2.5 w-2 h-2 rounded-full bg-zinc-700 border border-black/60" />
        <span aria-hidden="true" className="absolute bottom-2.5 left-2.5 w-2 h-2 rounded-full bg-zinc-700 border border-black/60" />
        <span aria-hidden="true" className="absolute bottom-2.5 right-2.5 w-2 h-2 rounded-full bg-zinc-700 border border-black/60" />

        {/* Upper Sticker Label */}
        <div className="relative rounded-xl bg-[#f5efe6] text-zinc-900 px-3 py-2 border border-black/25 shadow-inner flex items-center gap-3 overflow-hidden">
          <img
            src={song.artwork}
            alt={`${song.album} cassette label`}
            referrerPolicy="no-referrer"
            className="w-10 h-10 rounded-lg object-cover border border-black/20 shrink-0"
          />
          <div className="min-w-0 flex-1">
            <div className="flex items-center justify-between gap-2 text-[10px] font-mono font-semibold text-zinc-600 uppercase tracking-wider">
              <span>SIDE A · CHROME TAPE</span>
              <span className="tabular-nums">{formatDuration(duration)}</span>
            </div>
            <p className="font-display text-sm font-bold text-zinc-950 truncate mt-0.5">
              {song.title}
            </p>
            <p className="text-[11px] font-medium text-zinc-700 truncate">{song.artist}</p>
          </div>
        </div>

        {/* Center Translucent Tape Window */}
        <div className="relative mx-auto w-[86%] h-[42%] rounded-xl bg-black/85 border border-white/15 px-4 flex items-center justify-between shadow-[inset_0_4px_14px_rgba(0,0,0,0.95)] overflow-hidden">
          <div className="relative w-14 h-14 flex items-center justify-center">
            <div
              className="absolute inset-0 rounded-full border border-amber-900/50 bg-[#1a110b]"
              style={{ transform: `scale(${leftTapeRatio})` }}
            />
            <div
              className={`relative w-8 h-8 rounded-full border-2 border-zinc-200/80 bg-zinc-900 flex items-center justify-center ${
                animationsEnabled ? 'cassette-reel' : ''
              } ${isPlaying ? 'vinyl-disc-playing' : 'vinyl-disc-paused'}`}
            >
              <span className="w-1 h-5 bg-zinc-300/80 rounded-full" />
              <span className="absolute w-5 h-1 bg-zinc-300/80 rounded-full" />
              <span className="w-2.5 h-2.5 rounded-full bg-black border border-white/30" />
            </div>
          </div>

          <div className="flex-1 mx-2 h-8 rounded-lg bg-zinc-950/90 border border-white/10 flex flex-col justify-center px-2.5 gap-1">
            <div className="w-full h-1 rounded-full bg-white/10 overflow-hidden">
              <div
                className="h-full rounded-full transition-[width] duration-200"
                style={{ width: `${progressPct}%`, backgroundColor: glowColor }}
              />
            </div>
            <div className="flex justify-between text-[9px] font-mono tabular-nums text-zinc-400">
              <span>{isPlaying ? 'PLAY' : 'PAUSE'}</span>
              <span>{Math.round(progressPct)}%</span>
            </div>
          </div>

          <div className="relative w-14 h-14 flex items-center justify-center">
            <div
              className="absolute inset-0 rounded-full border border-amber-900/50 bg-[#1a110b]"
              style={{ transform: `scale(${rightTapeRatio})` }}
            />
            <div
              className={`relative w-8 h-8 rounded-full border-2 border-zinc-200/80 bg-zinc-900 flex items-center justify-center ${
                animationsEnabled ? 'cassette-reel' : ''
              } ${isPlaying ? 'vinyl-disc-playing' : 'vinyl-disc-paused'}`}
            >
              <span className="w-1 h-5 bg-zinc-300/80 rounded-full" />
              <span className="absolute w-5 h-1 bg-zinc-300/80 rounded-full" />
              <span className="w-2.5 h-2.5 rounded-full bg-black border border-white/30" />
            </div>
          </div>
        </div>

        {/* Bottom Magnetic Head Guard */}
        <div className="mx-auto w-[62%] h-5 rounded-t-lg bg-zinc-950/90 border border-b-0 border-white/12 flex items-center justify-around px-6">
          <span aria-hidden="true" className="w-2 h-2 rounded-full bg-zinc-700" />
          <span aria-hidden="true" className="w-6 h-1.5 rounded-sm bg-zinc-700" />
          <span aria-hidden="true" className="w-2 h-2 rounded-full bg-zinc-700" />
        </div>
      </div>
    </div>
  );
};

interface MinimalFocusStageProps {
  artwork: string;
  album: string;
}

const MinimalFocusStage: React.FC<MinimalFocusStageProps> = ({ artwork, album }) => (
  <div className="mx-auto flex items-center justify-center" style={{ width: 'min(74vw, 310px)' }}>
    <div className="w-full aspect-square rounded-2xl overflow-hidden border border-white/12 bg-zinc-950 shadow-[0_24px_64px_rgba(0,0,0,0.75)]">
      <img
        src={artwork}
        alt={`${album} cover`}
        referrerPolicy="no-referrer"
        className="w-full h-full object-cover"
      />
    </div>
  </div>
);

interface VerticalControlRailProps {
  isPlaying: boolean;
  isFavorite: boolean;
  songTitle: string;
  onToggleFavorite: () => void;
  onPrev: () => void;
  onTogglePlay: () => void;
  onNext: () => void;
}

const VerticalControlRail: React.FC<VerticalControlRailProps> = ({
  isPlaying,
  isFavorite,
  songTitle,
  onToggleFavorite,
  onPrev,
  onTogglePlay,
  onNext,
}) => (
  <div className="flex flex-col items-center gap-2.5 p-2 rounded-full bg-[#140A20]/60 border border-white/[0.14] backdrop-blur-2xl shrink-0 shadow-2xl">
    <button
      type="button"
      onClick={onToggleFavorite}
      aria-label={isFavorite ? `Remove ${songTitle} from Favorites` : `Favorite ${songTitle}`}
      className={`min-h-[44px] min-w-[44px] flex items-center justify-center rounded-full transition-transform active:scale-95 ${
        isFavorite
          ? 'bg-[#FF2E93]/25 text-[#FF6EC7]'
          : 'bg-white/[0.08] hover:bg-white/[0.16] text-zinc-200'
      }`}
    >
      <Heart className={`w-4 h-4 ${isFavorite ? 'fill-current' : ''}`} />
    </button>
    <button
      type="button"
      onClick={onPrev}
      aria-label="Previous track"
      className="min-h-[44px] min-w-[44px] flex items-center justify-center rounded-full bg-white/[0.08] hover:bg-white/[0.16] text-[#FF6EC7] transition-transform active:scale-95"
    >
      <SkipBack className="w-4 h-4 fill-current" />
    </button>
    <button
      type="button"
      onClick={onTogglePlay}
      aria-label={isPlaying ? 'Pause playback' : 'Start playback'}
      className="min-h-[48px] min-w-[48px] flex items-center justify-center rounded-full bg-[#FF2E93] text-white hover:bg-[#FF5CB8] transition-transform active:scale-95 shadow-[0_8px_24px_rgba(255,46,147,0.45)]"
    >
      {isPlaying ? (
        <Pause className="w-5 h-5 fill-current" />
      ) : (
        <Play className="w-5 h-5 fill-current ml-0.5" />
      )}
    </button>
    <button
      type="button"
      onClick={onNext}
      aria-label="Next track"
      className="min-h-[44px] min-w-[44px] flex items-center justify-center rounded-full bg-white/[0.08] hover:bg-white/[0.16] text-[#FF6EC7] transition-transform active:scale-95"
    >
      <SkipForward className="w-4 h-4 fill-current" />
    </button>
  </div>
);
