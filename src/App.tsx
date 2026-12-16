import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { ExternalLink, Play, X } from 'lucide-react';
import { FloatingBottomNav } from './components/FloatingBottomNav';
import { FloatingMiniPlayer } from './components/FloatingMiniPlayer';
import { HomeScreen } from './components/HomeScreen';
import { LibraryScreen } from './components/LibraryScreen';
import { LocalMusicScreen } from './components/LocalMusicScreen';
import { NowPlayingModal } from './components/NowPlayingModal';
import { PlaylistDetailModal, SongInfoModal } from './components/Overlays';
import { SearchScreen } from './components/SearchScreen';
import { SettingsModal } from './components/SettingsModal';
import { YouTubePlayerDock, type YouTubePlayerHandle } from './components/YouTubePlayerDock';
import { ARTWORK, INITIAL_PLAYLISTS, INITIAL_SONGS } from './data/catalog';
import { ReSicAudioEngine } from './services/audioEngine';
import {
  clearNonEssentialCache,
  estimateStorageBytes,
  loadFavorites,
  loadLastPlayed,
  loadOnlineRecommendationsCache,
  loadPlaybackHistory,
  loadPlaylists,
  loadRecentlyPlayed,
  loadSearchHistory,
  loadSettings,
  loadYoutubeTracks,
  saveFavorites,
  saveLastPlayed,
  saveOnlineRecommendationsCache,
  savePlaybackHistory,
  savePlaylists,
  saveRecentlyPlayed,
  saveSearchHistory,
  saveSettings,
  saveYoutubeTracks,
  type OnlineRecommendationsCache,
} from './services/persistence';
import {
  apiProtection,
  formatFriendlyCooldownMessage,
} from './services/apiProtection';
import {
  fetchHomeDiscoverRecommendations,
  onlineTrackToSong,
  resolvePlayableSongStream,
} from './services/multiProviderDiscovery';
import type {
  AppSettings,
  NavTab,
  NowPlayingLayout,
  OnlineTrackResult,
  OnlineVideoResult,
  PlaybackHistoryEntry,
  Playlist,
  RepeatMode,
  SearchHistoryItem,
  Song,
} from './types/music';
import {
  computeListeningStats,
  getNextQueueIndex,
  getPreviousQueueIndex,
  parseAudioFilenameMetadata,
  validateBackupPayload,
} from './utils/musicEngine';
import {
  deriveFallbackPalette,
  extractDominantPalette,
  type ArtworkPalette,
} from './utils/artworkPalette';
import { applyWebThemeTokens } from './utils/themeTokens';
import { deriveRecommendationSeeds, onlineResultToSong } from './utils/youtubeMusic';

const RECOMMENDATIONS_TTL_MS = 30 * 60 * 1000;

async function probeAudioDuration(objectUrl: string): Promise<number> {
  return new Promise((resolve) => {
    const audio = new Audio();
    audio.preload = 'metadata';
    const cleanup = () => {
      audio.removeAttribute('src');
    };
    audio.onloadedmetadata = () => {
      const dur = Number.isFinite(audio.duration) && audio.duration > 0 ? audio.duration : 180;
      cleanup();
      resolve(Math.round(dur));
    };
    audio.onerror = () => {
      cleanup();
      resolve(180);
    };
    audio.src = objectUrl;
  });
}

export default function App() {
  const [settings, setSettings] = useState<AppSettings>(() => loadSettings());
  const [songs, setSongs] = useState<Song[]>(() => INITIAL_SONGS);
  const [youtubeTracksById, setYoutubeTracksById] = useState<Record<string, Song>>(() =>
    loadYoutubeTracks()
  );
  const [playlists, setPlaylists] = useState<Playlist[]>(() => loadPlaylists(INITIAL_PLAYLISTS));
  const [favoriteIds, setFavoriteIds] = useState<string[]>(() => loadFavorites());
  const [playbackHistory, setPlaybackHistory] = useState<PlaybackHistoryEntry[]>(() =>
    loadPlaybackHistory()
  );
  const [recentlyPlayedIds, setRecentlyPlayedIds] = useState<string[]>(() => loadRecentlyPlayed());
  const [searchHistory, setSearchHistory] = useState<SearchHistoryItem[]>(() =>
    loadSearchHistory()
  );
  const [recommendationsCache, setRecommendationsCache] =
    useState<OnlineRecommendationsCache | null>(() => loadOnlineRecommendationsCache());
  const [isLoadingRecommendations, setIsLoadingRecommendations] = useState(false);
  const [recommendationNotice, setRecommendationNotice] = useState<string | null>(null);

  const initialPlayback = useMemo(() => {
    const combined = [...INITIAL_SONGS, ...Object.values(loadYoutubeTracks())];
    const last = loadLastPlayed();
    if (!last) return { queue: [] as Song[], index: 0, duration: 0 };
    const localIdx = INITIAL_SONGS.findIndex((s) => s.id === last.songId);
    if (localIdx >= 0) {
      return {
        queue: INITIAL_SONGS,
        index: localIdx,
        duration: INITIAL_SONGS[localIdx].duration,
      };
    }
    const savedTrack = combined.find((s) => s.id === last.songId);
    if (savedTrack) {
      return {
        queue: [savedTrack, ...INITIAL_SONGS],
        index: 0,
        duration: savedTrack.duration,
      };
    }
    return { queue: [] as Song[], index: 0, duration: 0 };
  }, []);

  const [activeTab, setActiveTab] = useState<NavTab>('home');
  const [queue, setQueue] = useState<Song[]>(() => initialPlayback.queue);
  const [currentIndex, setCurrentIndex] = useState<number>(() => initialPlayback.index);

  const [isPlaying, setIsPlaying] = useState(false);
  const [currentTime, setCurrentTime] = useState<number>(() => {
    const last = loadLastPlayed();
    return settings.resumeLastPlayed && last ? last.positionSec : 0;
  });
  const [duration, setDuration] = useState<number>(() => initialPlayback.duration);
  const [shuffle, setShuffle] = useState<boolean>(() => settings.defaultShuffle);
  const [repeatMode, setRepeatMode] = useState<RepeatMode>(() => settings.defaultRepeat);

  const [isNowPlayingOpen, setIsNowPlayingOpen] = useState(false);
  const [showYouTubeVideo, setShowYouTubeVideo] = useState(false);
  const [blockedPlaybackReason, setBlockedPlaybackReason] = useState<string | null>(null);
  const [streamRecoveryNotice, setStreamRecoveryNotice] = useState<string | null>(null);
  const [showBlockedPlayerModal, setShowBlockedPlayerModal] = useState(false);
  const [settingsOpen, setSettingsOpen] = useState<{ open: boolean; section: 'audio' | 'playback' | 'appearance' | 'local' | 'storage' | 'backup' | 'about' }>({
    open: false,
    section: 'audio',
  });
  const [inspectedPlaylistId, setInspectedPlaylistId] = useState<string | null>(null);
  const [inspectedSong, setInspectedSong] = useState<Song | null>(null);
  const [isScanning, setIsScanning] = useState(false);
  const [scanMessage, setScanMessage] = useState<string | null>(null);
  const [storageVersion, setStorageVersion] = useState(0);

  const [volume, setVolume] = useState<number>(() => {
    try {
      const raw = localStorage.getItem('resic_volume_v1');
      if (raw === null || raw.trim() === '') return 0.85;
      const saved = Number(raw);
      return Number.isFinite(saved) && saved > 0.05 && saved <= 1 ? saved : 0.85;
    } catch {
      return 0.85;
    }
  });

  const currentSong = queue[currentIndex] ?? null;
  const streamRetryAttemptedRef = useRef<Set<string>>(new Set());
  const [activePalette, setActivePalette] = useState<ArtworkPalette>(() =>
    deriveFallbackPalette('resic')
  );

  useEffect(() => {
    if (!currentSong) {
      setActivePalette(deriveFallbackPalette('resic'));
      return;
    }
    let cancelled = false;
    const seed = `${currentSong.title} ${currentSong.artist}`;
    setActivePalette(deriveFallbackPalette(seed));
    void extractDominantPalette(currentSong.artwork, seed).then((next) => {
      if (!cancelled) setActivePalette(next);
    });
    return () => {
      cancelled = true;
    };
  }, [currentSong?.id, currentSong?.artwork, currentSong?.title, currentSong?.artist]);

  useEffect(() => {
    applyWebThemeTokens({
      accentColor: settings.accentColor,
      fontStyle: settings.fontStyle,
      cornerStyle: settings.cornerStyle,
      adaptivePalette: activePalette,
    });
  }, [settings.accentColor, settings.fontStyle, settings.cornerStyle, activePalette]);

  useEffect(() => {
    if (currentSong?.sourceKind !== 'youtube-music') {
      setShowYouTubeVideo(false);
      setBlockedPlaybackReason(null);
      setShowBlockedPlayerModal(false);
    }
    setStreamRecoveryNotice(null);
  }, [currentSong?.id, currentSong?.sourceKind]);

  const youtubeDockRef = useRef<YouTubePlayerHandle | null>(null);
  const engineRef = useRef<ReSicAudioEngine | null>(null);
  if (!engineRef.current) {
    engineRef.current = new ReSicAudioEngine(settings.equalizer);
  }

  // Persist changes
  useEffect(() => {
    saveSettings(settings);
    engineRef.current?.applyEqualizer(settings.equalizer);
    setStorageVersion((v) => v + 1);
  }, [settings]);

  useEffect(() => {
    engineRef.current?.setVolume(volume);
    youtubeDockRef.current?.setVolume(Math.round(volume * 100));
    try {
      localStorage.setItem('resic_volume_v1', String(volume));
    } catch {
      // ignore
    }
  }, [volume]);

  useEffect(() => {
    savePlaylists(playlists);
    setStorageVersion((v) => v + 1);
  }, [playlists]);

  useEffect(() => {
    saveFavorites(favoriteIds);
  }, [favoriteIds]);

  useEffect(() => {
    savePlaybackHistory(playbackHistory);
  }, [playbackHistory]);

  useEffect(() => {
    saveRecentlyPlayed(recentlyPlayedIds);
  }, [recentlyPlayedIds]);

  useEffect(() => {
    saveSearchHistory(searchHistory);
  }, [searchHistory]);

  useEffect(() => {
    saveYoutubeTracks(youtubeTracksById);
  }, [youtubeTracksById]);

  const recordSongPlay = useCallback((song: Song) => {
    if (
      song.sourceKind === 'youtube-music' ||
      song.sourceKind === 'audius' ||
      song.sourceKind === 'jamendo'
    ) {
      setYoutubeTracksById((prev) => ({
        ...prev,
        [song.id]: { ...song, addedAt: Date.now() },
      }));
    }
    setRecentlyPlayedIds((prev) => [song.id, ...prev.filter((id) => id !== song.id)].slice(0, 30));
    setPlaybackHistory((prev) => [
      {
        id: `hist-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
        songId: song.id,
        playedAt: Date.now(),
        durationListenedSec: Math.max(30, Math.round(song.duration * 0.75)),
      },
      ...prev,
    ]);
  }, []);

  const playSongAtIndex = useCallback(
    async (targetQueue: Song[], index: number, autoPlay = true) => {
      const target = targetQueue[index];
      if (!target) return;
      if (autoPlay && target.sourceKind !== 'youtube-music') {
        // Synchronously unlock AudioContext & HTMLAudio inside the click/tap gesture before async fetch
        engineRef.current?.unlock();
      }
      setBlockedPlaybackReason(null);
      setStreamRecoveryNotice(null);
      setShowBlockedPlayerModal(false);
      if (target.sourceKind !== 'youtube-music') {
        setShowYouTubeVideo(false);
      }

      let resolvedSong = target;
      let resolvedQueue = targetQueue;

      if (target.sourceKind === 'audius' || target.sourceKind === 'jamendo') {
        try {
          resolvedSong = await resolvePlayableSongStream(target);
          resolvedQueue = targetQueue.map((item, idx) =>
            idx === index ? resolvedSong : item
          );
        } catch (err) {
          setIsPlaying(false);
          setStreamRecoveryNotice(
            err instanceof Error
              ? err.message
              : 'Track stream is currently unavailable.'
          );
          return;
        }
      }

      streamRetryAttemptedRef.current.delete(resolvedSong.id);
      setQueue(resolvedQueue);
      setCurrentIndex(index);
      setCurrentTime(0);
      setDuration(resolvedSong.duration);
      setIsPlaying(autoPlay);
      saveLastPlayed(resolvedSong.id, 0);
      recordSongPlay(resolvedSong);
      if (resolvedSong.sourceKind !== 'youtube-music') {
        const started = await engineRef.current?.loadAndPlay(resolvedSong, 0, autoPlay);
        if (autoPlay && started === false) {
          setIsPlaying(false);
        }
      } else {
        void engineRef.current?.loadAndPlay(resolvedSong, 0, autoPlay);
      }
    },
    [recordSongPlay]
  );

  const handlePlaySong = useCallback(
    (song: Song, customQueue?: Song[]) => {
      const targetQueue = customQueue && customQueue.length > 0 ? customQueue : songs;
      const idx = targetQueue.findIndex((s) => s.id === song.id);
      if (idx >= 0) {
        void playSongAtIndex(targetQueue, idx, true);
      } else {
        const nextQueue = [song, ...targetQueue];
        void playSongAtIndex(nextQueue, 0, true);
      }
    },
    [playSongAtIndex, songs]
  );

  const handlePlayOnlineTrack = useCallback(
    (item: OnlineTrackResult, resultsQueue: OnlineTrackResult[]) => {
      const playableItems = resultsQueue.filter((r) => r.playbackTier !== 'unavailable');
      const queueSource = playableItems.length > 0 ? playableItems : [item];
      const convertedQueue = queueSource.map(onlineTrackToSong);
      setYoutubeTracksById((prev) => {
        const next = { ...prev };
        for (const s of convertedQueue) {
          next[s.id] = s;
        }
        return next;
      });
      const clickedIndex = Math.max(
        0,
        convertedQueue.findIndex((s) => s.id === item.id)
      );
      void playSongAtIndex(convertedQueue, clickedIndex, true);
    },
    [playSongAtIndex]
  );

  const handlePlayYouTubeResult = useCallback(
    (item: OnlineVideoResult, resultsQueue: OnlineVideoResult[]) => {
      const convertedQueue = resultsQueue.map(onlineResultToSong);
      setYoutubeTracksById((prev) => {
        const next = { ...prev };
        for (const s of convertedQueue) {
          next[s.id] = s;
        }
        return next;
      });
      const clickedIndex = Math.max(
        0,
        convertedQueue.findIndex((s) => s.id === item.id)
      );
      void playSongAtIndex(convertedQueue, clickedIndex, true);
    },
    [playSongAtIndex]
  );

  const handlePlayAll = useCallback(
    (targetSongs: Song[], withShuffle: boolean) => {
      if (targetSongs.length === 0) return;
      setShuffle(withShuffle);
      const startIdx = withShuffle ? Math.floor(Math.random() * targetSongs.length) : 0;
      playSongAtIndex(targetSongs, startIdx, true);
    },
    [playSongAtIndex]
  );

  const handleNext = useCallback(() => {
    if (queue.length === 0) return;
    const nextIdx = getNextQueueIndex(currentIndex, queue.length, repeatMode, shuffle);
    if (nextIdx === null) {
      setIsPlaying(false);
      engineRef.current?.pause();
      youtubeDockRef.current?.pause();
      return;
    }
    playSongAtIndex(queue, nextIdx, true);
  }, [currentIndex, queue, repeatMode, shuffle, playSongAtIndex]);

  const handlePrev = useCallback(() => {
    if (queue.length === 0) return;
    const prevIdx = getPreviousQueueIndex(currentIndex, queue.length, currentTime, repeatMode);
    if (prevIdx === currentIndex && currentTime > 3) {
      setCurrentTime(0);
      if (currentSong?.sourceKind === 'youtube-music') {
        youtubeDockRef.current?.seekTo(0);
      } else {
        engineRef.current?.seek(0);
      }
      return;
    }
    playSongAtIndex(queue, prevIdx, true);
  }, [currentIndex, queue, currentTime, repeatMode, playSongAtIndex, currentSong]);

  const handleTogglePlay = useCallback(() => {
    if (!currentSong) return;
    if (isPlaying) {
      if (currentSong.sourceKind === 'youtube-music') {
        youtubeDockRef.current?.pause();
      } else {
        engineRef.current?.pause();
      }
      setIsPlaying(false);
      saveLastPlayed(currentSong.id, currentTime);
    } else {
      if (currentSong.sourceKind === 'youtube-music') {
        youtubeDockRef.current?.play();
        setIsPlaying(true);
      } else {
        engineRef.current?.unlock();
        setIsPlaying(true);
        void (async () => {
          let targetSong = currentSong;
          if (
            (currentSong.sourceKind === 'audius' || currentSong.sourceKind === 'jamendo') &&
            (!currentSong.audioUrl || (currentSong.streamExpiresAt && currentSong.streamExpiresAt <= Date.now()))
          ) {
            try {
              targetSong = await resolvePlayableSongStream(currentSong);
            } catch (err) {
              setIsPlaying(false);
              setStreamRecoveryNotice(
                err instanceof Error ? err.message : 'Track stream is currently unavailable.'
              );
              return;
            }
          }
          const started = await engineRef.current?.loadAndPlay(targetSong, currentTime, true);
          if (started === false) {
            setIsPlaying(false);
          }
        })();
      }
    }
  }, [currentSong, isPlaying, currentTime]);

  const handleSeek = useCallback(
    (seconds: number) => {
      setCurrentTime(seconds);
      if (currentSong?.sourceKind === 'youtube-music') {
        youtubeDockRef.current?.seekTo(seconds);
      } else {
        engineRef.current?.seek(seconds);
      }
      if (currentSong) {
        saveLastPlayed(currentSong.id, seconds);
      }
    },
    [currentSong]
  );

  // Wire audio engine callbacks & MediaSession handlers
  useEffect(() => {
    const engine = engineRef.current;
    if (!engine) return;

    engine.setCallbacks(
      (sec, dur) => {
        setCurrentTime(sec);
        setDuration(dur);
      },
      () => {
        handleNext();
      },
      (failedSong, reason) => {
        // Attempt single clean stream URL refresh if Audius/Jamendo stream expired mid-playback
        if (
          (failedSong.sourceKind === 'audius' || failedSong.sourceKind === 'jamendo') &&
          !streamRetryAttemptedRef.current.has(failedSong.id)
        ) {
          streamRetryAttemptedRef.current.add(failedSong.id);
          void resolvePlayableSongStream(failedSong, { forceRefresh: true })
            .then((refreshed) => {
              setQueue((prev) =>
                prev.map((item) => (item.id === refreshed.id ? refreshed : item))
              );
              setIsPlaying(true);
              void engineRef.current?.loadAndPlay(refreshed, currentTime, true).then((ok) => {
                if (ok === false) setIsPlaying(false);
              });
            })
            .catch(() => {
              setIsPlaying(false);
              setStreamRecoveryNotice(
                `${failedSong.title}: ${reason} Try skipping or playing a local track.`
              );
            });
          return;
        }
        setIsPlaying(false);
        setStreamRecoveryNotice(`${failedSong.title}: ${reason}`);
      }
    );

    engine.registerMediaSessionHandlers({
      onPlay: () => {
        if (!isPlaying) handleTogglePlay();
      },
      onPause: () => {
        if (isPlaying) handleTogglePlay();
      },
      onNext: handleNext,
      onPrev: handlePrev,
      onSeek: handleSeek,
    });
  }, [currentTime, handleNext, handlePrev, handleSeek, handleTogglePlay, isPlaying]);

  // Periodically persist playback position
  useEffect(() => {
    if (!isPlaying || !currentSong) return;
    const id = window.setInterval(() => {
      saveLastPlayed(currentSong.id, currentTime);
    }, 3000);
    return () => window.clearInterval(id);
  }, [isPlaying, currentSong, currentTime]);

  const handleToggleFavorite = useCallback((songId: string) => {
    setFavoriteIds((prev) =>
      prev.includes(songId) ? prev.filter((id) => id !== songId) : [songId, ...prev]
    );
  }, []);

  const handleCreatePlaylist = useCallback((name: string, description: string) => {
    const created: Playlist = {
      id: `pl-${Date.now()}`,
      name,
      description,
      songIds: [],
      artwork: ARTWORK.nocturneGlass,
      createdAt: Date.now(),
    };
    setPlaylists((prev) => [created, ...prev]);
  }, []);

  const handleDeletePlaylist = useCallback((playlistId: string) => {
    setPlaylists((prev) => prev.filter((p) => p.id !== playlistId));
  }, []);

  const handleAddToPlaylist = useCallback((playlistId: string, songId: string) => {
    setPlaylists((prev) =>
      prev.map((pl) => {
        if (pl.id !== playlistId) return pl;
        if (pl.songIds.includes(songId)) return pl;
        return { ...pl, songIds: [...pl.songIds, songId] };
      })
    );
  }, []);

  const handleRemoveFromPlaylist = useCallback((playlistId: string, songId: string) => {
    setPlaylists((prev) =>
      prev.map((pl) =>
        pl.id === playlistId ? { ...pl, songIds: pl.songIds.filter((id) => id !== songId) } : pl
      )
    );
  }, []);

  const handleAddToQueue = useCallback((song: Song) => {
    setQueue((prev) => [...prev, song]);
  }, []);

  const handleRemoveFromQueue = useCallback(
    (index: number) => {
      if (queue.length <= 1) return;
      setQueue((prev) => prev.filter((_, idx) => idx !== index));
      if (index < currentIndex) {
        setCurrentIndex((i) => Math.max(0, i - 1));
      } else if (index === currentIndex) {
        const nextIdx = Math.min(currentIndex, queue.length - 2);
        setCurrentIndex(nextIdx);
      }
    },
    [queue.length, currentIndex]
  );

  const handleScanFiles = useCallback(async (files: FileList) => {
    setIsScanning(true);
    setScanMessage(null);
    const audioExtensions = /\.(mp3|flac|wav|m4a|aac|ogg|opus)$/i;
    const artworkPool = Object.values(ARTWORK);

    const added: Song[] = [];
    for (let i = 0; i < files.length; i += 1) {
      const file = files[i];
      if (!file.type.startsWith('audio/') && !audioExtensions.test(file.name)) {
        continue;
      }
      const objectUrl = URL.createObjectURL(file);
      const dur = await probeAudioDuration(objectUrl);
      const parsed = parseAudioFilenameMetadata(file.name);
      const relPath = (file as File & { webkitRelativePath?: string }).webkitRelativePath;
      const folderPath = relPath ? `/${relPath.split('/').slice(0, -1).join('/')}` : '/Device Storage/Music';

      added.push({
        id: `local-${Date.now()}-${i}-${file.name}`,
        title: parsed.title,
        artist: parsed.artist,
        album: folderPath.split('/').pop() || 'Local Files',
        genre: 'Local Audio',
        duration: dur,
        artwork: artworkPool[i % artworkPool.length],
        sourceKind: 'local-file',
        audioUrl: objectUrl,
        format: parsed.format,
        fileSizeBytes: file.size,
        folderPath,
        addedAt: Date.now() + i,
        isLocal: true,
      });
    }

    if (added.length > 0) {
      setSongs((prev) => [...added, ...prev]);
      setScanMessage(`Added ${added.length} local audio ${added.length === 1 ? 'file' : 'files'} to your library.`);
    } else {
      setScanMessage('No supported audio files (MP3, FLAC, WAV, M4A, AAC, OGG, Opus) were found in the selection.');
    }
    setIsScanning(false);
  }, []);

  const handleRecordSearch = useCallback((query: string) => {
    setSearchHistory((prev) => [
      { id: `sh-${Date.now()}`, query, searchedAt: Date.now() },
      ...prev.filter((item) => item.query.toLowerCase() !== query.toLowerCase()),
    ]);
  }, []);

  const handleExportBackup = useCallback(() => {
    const payload = {
      version: 1,
      exportedAt: Date.now(),
      playlists,
      favorites: favoriteIds,
      settings,
    };
    const blob = new Blob([JSON.stringify(payload, null, 2)], { type: 'application/json' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `resic-backup-${new Date().toISOString().slice(0, 10)}.json`;
    a.click();
    URL.revokeObjectURL(url);
  }, [playlists, favoriteIds, settings]);

  const handleImportBackup = useCallback((jsonText: string) => {
    try {
      const parsed = validateBackupPayload(jsonText);
      setPlaylists(parsed.playlists);
      setFavoriteIds(parsed.favorites);
      setSettings((prev) => ({
        ...prev,
        ...parsed.settings,
        equalizer: {
          ...prev.equalizer,
          ...(parsed.settings.equalizer ?? {}),
        },
      }));
      return {
        ok: true,
        message: `Restored ${parsed.playlists.length} playlists and settings successfully.`,
      };
    } catch (err) {
      return {
        ok: false,
        message: err instanceof Error ? err.message : 'Failed to parse backup file.',
      };
    }
  }, []);

  const allKnownSongs = useMemo(
    () => [...songs, ...Object.values(youtubeTracksById)],
    [songs, youtubeTracksById]
  );

  const recentSongsResolved = useMemo(() => {
    const map = new Map(allKnownSongs.map((s) => [s.id, s]));
    return recentlyPlayedIds
      .map((id) => map.get(id))
      .filter((s): s is Song => Boolean(s));
  }, [recentlyPlayedIds, allKnownSongs]);

  const recommendationSeedPlan = useMemo(
    () => deriveRecommendationSeeds(recentSongsResolved, searchHistory),
    [recentSongsResolved, searchHistory]
  );

  const recRequestSeqRef = useRef(0);
  const recentSongsRef = useRef(recentSongsResolved);
  const searchHistoryRef = useRef(searchHistory);
  const recommendationsCacheRef = useRef(recommendationsCache);
  recentSongsRef.current = recentSongsResolved;
  searchHistoryRef.current = searchHistory;
  recommendationsCacheRef.current = recommendationsCache;

  const recAbortRef = useRef<AbortController | null>(null);

  const refreshOnlineRecommendations = useCallback(async (force = false) => {
    const cached = recommendationsCacheRef.current;
    const plan = deriveRecommendationSeeds(recentSongsRef.current, searchHistoryRef.current);
    const cacheFresh =
      !force &&
      cached &&
      cached.items.length > 0 &&
      cached.seedKey === plan.seedKey &&
      Date.now() - cached.fetchedAt < RECOMMENDATIONS_TTL_MS;

    if (cacheFresh) {
      setRecommendationNotice(null);
      return;
    }

    const audiusCooldown = apiProtection.getCooldownRemainingMs('audius');
    const jamendoCooldown = apiProtection.getCooldownRemainingMs('jamendo');
    if (audiusCooldown > 0 && jamendoCooldown > 0) {
      const msg = formatFriendlyCooldownMessage('audius', audiusCooldown);
      const hasCached = (cached?.items.length ?? 0) > 0;
      setRecommendationNotice(hasCached ? `${msg} Showing cached online picks.` : msg);
      return;
    }

    recAbortRef.current?.abort();
    const controller = new AbortController();
    recAbortRef.current = controller;

    const reqId = ++recRequestSeqRef.current;
    setIsLoadingRecommendations(true);
    setRecommendationNotice(null);

    try {
      const res = await fetchHomeDiscoverRecommendations({
        recentSongs: recentSongsRef.current,
        searchHistory: searchHistoryRef.current,
        limit: 6,
        signal: controller.signal,
      });
      if (reqId !== recRequestSeqRef.current || controller.signal.aborted) return;
      const nextCache: OnlineRecommendationsCache = {
        items: res.items,
        seedKey: res.seedKey,
        seedLabel: res.seedLabel,
        fetchedAt: Date.now(),
      };
      setRecommendationsCache(nextCache);
      saveOnlineRecommendationsCache(nextCache);
      setStorageVersion((v) => v + 1);
    } catch (err) {
      if (reqId !== recRequestSeqRef.current || controller.signal.aborted) return;
      if (err instanceof DOMException && err.name === 'AbortError') return;
      const hasCached = (recommendationsCacheRef.current?.items.length ?? 0) > 0;
      const msg = err instanceof Error ? err.message : 'Unable to fetch online recommendations.';
      setRecommendationNotice(hasCached ? `${msg} Showing cached online picks.` : msg);
    } finally {
      if (reqId === recRequestSeqRef.current) {
        setIsLoadingRecommendations(false);
      }
    }
  }, []);

  useEffect(() => {
    const timer = window.setTimeout(() => {
      void refreshOnlineRecommendations(false);
    }, 500);
    return () => {
      window.clearTimeout(timer);
      recAbortRef.current?.abort();
    };
  }, [recommendationSeedPlan.seedKey, refreshOnlineRecommendations]);

  const stats = useMemo(
    () => computeListeningStats(playbackHistory, allKnownSongs),
    [playbackHistory, allKnownSongs]
  );

  const storageBytes = useMemo(() => {
    void storageVersion;
    return estimateStorageBytes();
  }, [storageVersion]);

  const inspectedPlaylist = useMemo(
    () => playlists.find((p) => p.id === inspectedPlaylistId) ?? null,
    [playlists, inspectedPlaylistId]
  );

  const canvasClass = settings.pureBlackAmoled ? 'bg-black' : 'bg-[#090A0E]';

  return (
    <div className={`min-h-screen ${canvasClass} text-white relative transition-colors duration-300`}>
      {/* Dynamic subtle ambient top glow from current artwork */}
      {settings.dynamicArtworkBackground && currentSong && (
        <div
          aria-hidden="true"
          className="fixed inset-x-0 top-0 h-[420px] pointer-events-none opacity-25 overflow-hidden"
        >
          <img
            src={currentSong.artwork}
            alt=""
            className="w-full h-full object-cover blur-3xl scale-125"
          />
          <div
            className={`absolute inset-0 bg-gradient-to-b from-transparent ${
              settings.pureBlackAmoled ? 'to-black' : 'to-[#090A0E]'
            }`}
          />
        </div>
      )}

      {/* Main Content Container */}
      <main className="relative z-10 max-w-6xl mx-auto px-4 sm:px-8 pt-4">
        {activeTab === 'home' && (
          <HomeScreen
            songs={songs}
            allSongs={allKnownSongs}
            playlists={playlists}
            recentlyPlayedIds={recentlyPlayedIds}
            currentSongId={currentSong?.id ?? null}
            isPlaying={isPlaying}
            accentColor={settings.accentColor}
            glassIntensity={settings.glassIntensity}
            recommendedOnline={recommendationsCache?.items ?? []}
            recommendationLabel={recommendationsCache?.seedLabel || recommendationSeedPlan.label}
            isLoadingRecommendations={isLoadingRecommendations}
            recommendationNotice={recommendationNotice}
            onRefreshRecommendations={() => void refreshOnlineRecommendations(true)}
            onPlaySong={handlePlaySong}
            onPlayOnlineTrack={handlePlayOnlineTrack}
            onPlayYouTubeResult={handlePlayYouTubeResult}
            onOpenPlaylist={(pl) => setInspectedPlaylistId(pl.id)}
            onOpenSettings={() => setSettingsOpen({ open: true, section: 'appearance' })}
            onOpenEqualizer={() => setSettingsOpen({ open: true, section: 'audio' })}
            onNavigateLocal={() => setActiveTab('local')}
            onNavigateSearch={() => setActiveTab('search')}
          />
        )}

        {activeTab === 'library' && (
          <LibraryScreen
            songs={allKnownSongs}
            playlists={playlists}
            favoriteIds={favoriteIds}
            recentlyPlayedIds={recentlyPlayedIds}
            stats={stats}
            accentColor={settings.accentColor}
            glassIntensity={settings.glassIntensity}
            onPlaySong={handlePlaySong}
            onToggleFavorite={handleToggleFavorite}
            onCreatePlaylist={handleCreatePlaylist}
            onDeletePlaylist={handleDeletePlaylist}
            onOpenPlaylist={(pl) => setInspectedPlaylistId(pl.id)}
          />
        )}

        {activeTab === 'local' && (
          <LocalMusicScreen
            songs={songs}
            playlists={playlists}
            favoriteIds={favoriteIds}
            currentSongId={currentSong?.id ?? null}
            excludedFolders={settings.excludedFolders}
            includedFolders={settings.includedFolders}
            accentColor={settings.accentColor}
            glassIntensity={settings.glassIntensity}
            isScanning={isScanning}
            scanMessage={scanMessage}
            onScanFiles={(files) => void handleScanFiles(files)}
            onPlaySong={handlePlaySong}
            onPlayAll={handlePlayAll}
            onToggleFavorite={handleToggleFavorite}
            onAddToQueue={handleAddToQueue}
            onAddToPlaylist={handleAddToPlaylist}
            onInspectSong={(song) => setInspectedSong(song)}
          />
        )}

        {activeTab === 'search' && (
          <SearchScreen
            songs={songs}
            playlists={playlists}
            searchHistory={searchHistory}
            currentSongId={currentSong?.id ?? null}
            accentColor={settings.accentColor}
            glassIntensity={settings.glassIntensity}
            onRecordSearch={handleRecordSearch}
            onClearSearchHistory={() => setSearchHistory([])}
            onPlaySong={handlePlaySong}
            onPlayOnlineTrack={handlePlayOnlineTrack}
            onPlayYouTubeResult={handlePlayYouTubeResult}
            onOpenPlaylist={(pl) => setInspectedPlaylistId(pl.id)}
          />
        )}
      </main>

      {/* Non-blocking recovery banner for expired/unreachable online audio streams */}
      {streamRecoveryNotice && (
        <div
          role="status"
          aria-label="Stream recovery status"
          className={`fixed left-1/2 -translate-x-1/2 w-[calc(100%-1.25rem)] max-w-md md:max-w-lg ${
            isNowPlayingOpen ? 'top-[56px] z-[58]' : 'bottom-[132px] z-[35]'
          }`}
        >
          <div className="flex items-center justify-between gap-2.5 px-3 py-2 rounded-2xl border border-amber-400/25 bg-zinc-950/92 backdrop-blur-2xl shadow-[0_12px_36px_rgba(0,0,0,0.8)]">
            <p className="text-xs text-amber-100 truncate flex-1 min-w-0">
              {streamRecoveryNotice}
            </p>
            <button
              type="button"
              onClick={() => setStreamRecoveryNotice(null)}
              aria-label="Dismiss stream notice"
              className="min-h-[32px] min-w-[32px] flex items-center justify-center rounded-full text-zinc-400 hover:text-white hover:bg-white/10"
            >
              <X className="w-3.5 h-3.5" />
            </button>
          </div>
        </div>
      )}

      {/* Persistent Official YouTube Music Player Dock (Music-Only invisible standby unless Video toggled or blocked) */}
      <YouTubePlayerDock
        ref={youtubeDockRef}
        song={currentSong}
        isPlaying={isPlaying}
        playbackSpeed={settings.equalizer.playbackSpeed}
        volume={volume}
        showVideoStage={
          isNowPlayingOpen &&
          showYouTubeVideo &&
          currentSong?.sourceKind === 'youtube-music'
        }
        showBlockedModal={showBlockedPlayerModal}
        onCloseBlockedModal={() => setShowBlockedPlayerModal(false)}
        onTimeUpdate={(sec, dur) => {
          setCurrentTime(sec);
          setDuration(dur);
        }}
        onPlayStateChange={(playing) => setIsPlaying(playing)}
        onPlaybackBlocked={setBlockedPlaybackReason}
        onEnded={handleNext}
      />

      {/* Compact prompt banner ONLY when YouTube blocks or pauses audio */}
      {currentSong?.sourceKind === 'youtube-music' &&
        blockedPlaybackReason &&
        !showBlockedPlayerModal && (
          <div
            role="status"
            aria-label="YouTube playback prompt"
            className={`fixed left-1/2 -translate-x-1/2 w-[calc(100%-1.25rem)] max-w-md md:max-w-lg ${
              isNowPlayingOpen ? 'top-[56px] z-[58]' : 'bottom-[132px] z-[35]'
            }`}
          >
            <div className="flex items-center justify-between gap-2.5 px-3 py-1.5 rounded-2xl border border-amber-400/25 bg-zinc-950/92 backdrop-blur-2xl shadow-[0_12px_36px_rgba(0,0,0,0.8)]">
              <p className="text-xs text-zinc-200 truncate flex-1 min-w-0">
                {blockedPlaybackReason}
              </p>
              <div className="flex items-center gap-1.5 shrink-0">
                <button
                  type="button"
                  onClick={() => setShowBlockedPlayerModal(true)}
                  className="min-h-[36px] px-3 rounded-full bg-white text-black hover:bg-zinc-200 text-xs font-semibold whitespace-nowrap inline-flex items-center gap-1 transition-colors"
                >
                  <Play className="w-3 h-3 fill-current" />
                  <span>Tap to Play</span>
                </button>
                <a
                  href={
                    currentSong.youtubePlaylistId
                      ? `https://music.youtube.com/playlist?list=${encodeURIComponent(currentSong.youtubePlaylistId)}`
                      : `https://music.youtube.com/watch?v=${encodeURIComponent(currentSong.youtubeVideoId ?? '')}`
                  }
                  target="_blank"
                  rel="noopener noreferrer"
                  aria-label="Open in YouTube Music"
                  className="min-h-[36px] px-2.5 rounded-full bg-white/10 hover:bg-white/20 text-xs font-medium text-white whitespace-nowrap inline-flex items-center gap-1 transition-colors"
                >
                  <span>YT Music</span>
                  <ExternalLink className="w-3 h-3" />
                </a>
                <button
                  type="button"
                  onClick={() => setBlockedPlaybackReason(null)}
                  aria-label="Dismiss playback prompt"
                  className="min-h-[36px] min-w-[36px] flex items-center justify-center rounded-full text-zinc-400 hover:text-white hover:bg-white/10 transition-colors"
                >
                  <X className="w-3.5 h-3.5" />
                </button>
              </div>
            </div>
          </div>
        )}

      {/* Persistent Floating Mini Player + Floating Capsule Bottom Navigation */}
      <FloatingMiniPlayer
        song={currentSong}
        isPlaying={isPlaying}
        currentTime={currentTime}
        duration={duration}
        accentColor={settings.accentColor}
        onTogglePlay={handleTogglePlay}
        onNext={handleNext}
        onExpand={() => setIsNowPlayingOpen(true)}
      />

      <FloatingBottomNav
        activeTab={activeTab}
        onSelectTab={setActiveTab}
        accentColor={settings.accentColor}
      />

      {/* Full-Screen Now Playing */}
      <NowPlayingModal
        isOpen={isNowPlayingOpen}
        activeTab={activeTab}
        song={currentSong}
        queue={queue}
        currentIndex={currentIndex}
        playlists={playlists}
        isPlaying={isPlaying}
        currentTime={currentTime}
        duration={duration}
        shuffle={shuffle}
        repeatMode={repeatMode}
        isFavorite={currentSong ? favoriteIds.includes(currentSong.id) : false}
        layout={settings.nowPlayingLayout}
        vinylSkin={settings.vinylSkin}
        accentColor={settings.accentColor}
        dynamicArtworkBg={settings.dynamicArtworkBackground}
        animationsEnabled={settings.animationsEnabled}
        getFrequencyBands={(count) => engineRef.current?.getFrequencyBands(count) ?? null}
        onSelectOutputDevice={(deviceId: string) =>
          engineRef.current?.setOutputDevice(deviceId) ?? Promise.resolve(false)
        }
        showYouTubeVideo={showYouTubeVideo}
        onToggleYouTubeVideo={() => setShowYouTubeVideo((v) => !v)}
        onNavigateTab={(tab) => {
          setIsNowPlayingOpen(false);
          setShowYouTubeVideo(false);
          setActiveTab(tab);
        }}
        onClose={() => {
          setIsNowPlayingOpen(false);
          setShowYouTubeVideo(false);
        }}
        onTogglePlay={handleTogglePlay}
        onNext={handleNext}
        onPrev={handlePrev}
        onSeek={handleSeek}
        onToggleShuffle={() => setShuffle((v) => !v)}
        onCycleRepeat={() =>
          setRepeatMode((prev) => (prev === 'off' ? 'all' : prev === 'all' ? 'one' : 'off'))
        }
        onToggleFavorite={handleToggleFavorite}
        onApplyLayout={(layout: NowPlayingLayout) =>
          setSettings((prev) => ({ ...prev, nowPlayingLayout: layout }))
        }
        onApplyVinylSkin={(vinylSkin) =>
          setSettings((prev) => ({ ...prev, vinylSkin }))
        }
        onSelectQueueIndex={(idx) => playSongAtIndex(queue, idx, true)}
        onRemoveFromQueue={handleRemoveFromQueue}
        onAddToPlaylist={handleAddToPlaylist}
        onOpenEqualizer={() => {
          setIsNowPlayingOpen(false);
          setShowYouTubeVideo(false);
          setSettingsOpen({ open: true, section: 'audio' });
        }}
        onInspectSong={(song) => setInspectedSong(song)}
      />

      {/* Settings & Audio Equalizer Modal */}
      <SettingsModal
        isOpen={settingsOpen.open}
        initialSection={settingsOpen.section}
        settings={settings}
        adaptivePalette={activePalette}
        currentSong={currentSong}
        storageBytes={storageBytes}
        songsCount={songs.length}
        onClose={() => setSettingsOpen((prev) => ({ ...prev, open: false }))}
        onUpdateSettings={(updater) => setSettings(updater)}
        onRescanLocal={() => {
          setSettingsOpen((prev) => ({ ...prev, open: false }));
          setActiveTab('local');
        }}
        onClearCache={() => {
          clearNonEssentialCache();
          setSearchHistory([]);
          setRecommendationsCache(null);
          setStorageVersion((v) => v + 1);
        }}
        onExportBackup={handleExportBackup}
        onImportBackup={handleImportBackup}
      />

      {/* Playlist Detail & File Info Modals */}
      <PlaylistDetailModal
        playlist={inspectedPlaylist}
        songs={allKnownSongs}
        accentColor={settings.accentColor}
        onClose={() => setInspectedPlaylistId(null)}
        onPlaySong={handlePlaySong}
        onRemoveSong={handleRemoveFromPlaylist}
      />

      <SongInfoModal song={inspectedSong} onClose={() => setInspectedSong(null)} />
    </div>
  );
}
