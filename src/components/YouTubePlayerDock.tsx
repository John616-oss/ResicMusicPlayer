import React, { useEffect, useImperativeHandle, useRef } from 'react';
import { Disc3, ExternalLink, X } from 'lucide-react';
import type { Song } from '../types/music';
import {
  describeYouTubeErrorCode,
  mapYouTubeStateCode,
  shouldFlagBlockedPlayback,
  type YouTubePlayerLifecycleState,
} from '../utils/youtubePlaybackGuard';

export interface YouTubePlayerHandle {
  play: () => void;
  pause: () => void;
  seekTo: (seconds: number) => void;
  setPlaybackRate: (rate: number) => void;
  setVolume: (percent0to100: number) => void;
}

interface YouTubePlayerDockProps {
  song: Song | null;
  isPlaying: boolean;
  playbackSpeed: number;
  volume?: number;
  showVideoStage: boolean;
  showBlockedModal: boolean;
  onCloseBlockedModal: () => void;
  onTimeUpdate: (currentSec: number, durationSec: number) => void;
  onPlayStateChange: (playing: boolean) => void;
  onPlaybackBlocked: (reason: string | null) => void;
  onEnded: () => void;
}

interface YTPlayerInstance {
  playVideo: () => void;
  pauseVideo: () => void;
  seekTo: (seconds: number, allowSeekAhead: boolean) => void;
  loadVideoById: (videoId: string) => void;
  loadPlaylist: (opts: { list: string; listType: 'playlist' }) => void;
  setPlaybackRate: (rate: number) => void;
  setVolume: (volume: number) => void;
  unMute?: () => void;
  getCurrentTime: () => number;
  getDuration: () => number;
  destroy: () => void;
}

interface YTGlobal {
  Player: new (
    el: HTMLElement | string,
    opts: {
      height?: string | number;
      width?: string | number;
      videoId?: string;
      host?: string;
      playerVars?: Record<string, string | number>;
      events?: {
        onReady?: () => void;
        onStateChange?: (e: { data: number }) => void;
        onError?: (e: { data: number }) => void;
      };
    }
  ) => YTPlayerInstance;
}

declare global {
  interface Window {
    YT?: YTGlobal;
    onYouTubeIframeAPIReady?: () => void;
  }
}

let ytApiPromise: Promise<YTGlobal> | null = null;

function loadYouTubeIframeApi(): Promise<YTGlobal> {
  if (typeof window === 'undefined') {
    return Promise.reject(new Error('No window'));
  }
  if (window.YT?.Player) {
    return Promise.resolve(window.YT);
  }
  if (!ytApiPromise) {
    ytApiPromise = new Promise<YTGlobal>((resolve) => {
      const prevReady = window.onYouTubeIframeAPIReady;
      window.onYouTubeIframeAPIReady = () => {
        prevReady?.();
        if (window.YT) {
          resolve(window.YT);
        }
      };
      const existing = document.querySelector('script[src="https://www.youtube.com/iframe_api"]');
      if (!existing) {
        const tag = document.createElement('script');
        tag.src = 'https://www.youtube.com/iframe_api';
        tag.async = true;
        document.head.appendChild(tag);
      }
    });
  }
  return ytApiPromise;
}

export const YouTubePlayerDock = React.forwardRef<YouTubePlayerHandle, YouTubePlayerDockProps>(
  (
    {
      song,
      isPlaying,
      playbackSpeed,
      volume = 0.85,
      showVideoStage,
      showBlockedModal,
      onCloseBlockedModal,
      onTimeUpdate,
      onPlayStateChange,
      onPlaybackBlocked,
      onEnded,
    },
    ref
  ) => {
    const isYouTubeSong = song?.sourceKind === 'youtube-music';
    const mountRef = useRef<HTMLDivElement | null>(null);
    const playerRef = useRef<YTPlayerInstance | null>(null);
    const readyRef = useRef(false);
    const activeMediaKeyRef = useRef<string | null>(null);
    const lifecycleRef = useRef<YouTubePlayerLifecycleState>('unstarted');
    const playAttemptStartedAtRef = useRef<number>(0);

    const callbacksRef = useRef({
      onTimeUpdate,
      onPlayStateChange,
      onPlaybackBlocked,
      onCloseBlockedModal,
      onEnded,
    });
    const latestStateRef = useRef({ song, isPlaying, playbackSpeed, volume });

    callbacksRef.current = {
      onTimeUpdate,
      onPlayStateChange,
      onPlaybackBlocked,
      onCloseBlockedModal,
      onEnded,
    };
    latestStateRef.current = { song, isPlaying, playbackSpeed, volume };

    useImperativeHandle(ref, () => ({
      play: () => {
        playAttemptStartedAtRef.current = Date.now();
        if (readyRef.current) {
          playerRef.current?.playVideo();
        }
      },
      pause: () => {
        if (readyRef.current) {
          playerRef.current?.pauseVideo();
        }
      },
      seekTo: (seconds: number) => {
        if (readyRef.current) {
          playerRef.current?.seekTo(seconds, true);
        }
      },
      setPlaybackRate: (rate: number) => {
        if (readyRef.current) {
          playerRef.current?.setPlaybackRate(rate);
        }
      },
      setVolume: (percent0to100: number) => {
        if (readyRef.current) {
          const clamped = Math.max(0, Math.min(100, Math.round(percent0to100)));
          if (clamped > 0) {
            playerRef.current?.unMute?.();
          }
          playerRef.current?.setVolume(clamped);
        }
      },
    }));

    // Mount single persistent official YouTube IFrame API player once
    useEffect(() => {
      if (!isYouTubeSong || !mountRef.current || playerRef.current) return;

      let cancelled = false;
      const initialSong = song;
      playAttemptStartedAtRef.current = Date.now();
      lifecycleRef.current = 'unstarted';

      void loadYouTubeIframeApi().then((YT) => {
        if (cancelled || !mountRef.current || playerRef.current) return;

        const playerVars: Record<string, string | number> = {
          autoplay: latestStateRef.current.isPlaying ? 1 : 0,
          rel: 0,
          modestbranding: 1,
          playsinline: 1,
        };
        if (initialSong.youtubePlaylistId) {
          playerVars.listType = 'playlist';
          playerVars.list = initialSong.youtubePlaylistId;
        }

        activeMediaKeyRef.current =
          initialSong.youtubePlaylistId ?? initialSong.youtubeVideoId ?? null;

        // Mount YT.Player on an imperative child node so YT replacing it with <iframe>
        // never corrupts React's own <div ref={mountRef}> node during mode switches.
        const playerHost = document.createElement('div');
        playerHost.style.width = '100%';
        playerHost.style.height = '100%';
        mountRef.current.replaceChildren(playerHost);

        playerRef.current = new YT.Player(playerHost, {
          height: '100%',
          width: '100%',
          host: 'https://www.youtube-nocookie.com',
          videoId: initialSong.youtubeVideoId,
          playerVars,
          events: {
            onReady: () => {
              readyRef.current = true;
              const { song: cur, isPlaying: playing, playbackSpeed: speed, volume: vol } =
                latestStateRef.current;
              if (cur?.sourceKind === 'youtube-music') {
                playerRef.current?.setPlaybackRate(speed);
                if (vol > 0) {
                  playerRef.current?.unMute?.();
                }
                playerRef.current?.setVolume(Math.round(vol * 100));
                if (playing) {
                  playAttemptStartedAtRef.current = Date.now();
                  playerRef.current?.playVideo();
                } else {
                  playerRef.current?.pauseVideo();
                }
              }
            },
            onStateChange: (ev) => {
              if (latestStateRef.current.song?.sourceKind !== 'youtube-music') return;
              const nextState = mapYouTubeStateCode(ev.data);
              lifecycleRef.current = nextState;

              if (nextState === 'ended') {
                callbacksRef.current.onEnded();
              } else if (nextState === 'playing') {
                callbacksRef.current.onPlaybackBlocked(null);
                callbacksRef.current.onCloseBlockedModal();
                callbacksRef.current.onPlayStateChange(true);
              } else if (nextState === 'buffering') {
                callbacksRef.current.onPlaybackBlocked(null);
              } else if (nextState === 'paused') {
                callbacksRef.current.onPlayStateChange(false);
              }
            },
            onError: (ev) => {
              if (latestStateRef.current.song?.sourceKind !== 'youtube-music') return;
              lifecycleRef.current = 'error';
              callbacksRef.current.onPlaybackBlocked(describeYouTubeErrorCode(ev.data));
            },
          },
        });
      });

      return () => {
        cancelled = true;
      };
    }, [isYouTubeSong, song]);

    // Sync track switches without tearing down iframe
    useEffect(() => {
      if (!readyRef.current || !playerRef.current) return;
      if (!isYouTubeSong || !song) {
        playerRef.current.pauseVideo();
        return;
      }

      const nextKey = song.youtubePlaylistId ?? song.youtubeVideoId ?? null;
      if (nextKey && nextKey !== activeMediaKeyRef.current) {
        activeMediaKeyRef.current = nextKey;
        lifecycleRef.current = 'unstarted';
        playAttemptStartedAtRef.current = Date.now();
        callbacksRef.current.onPlaybackBlocked(null);
        if (song.youtubePlaylistId) {
          playerRef.current.loadPlaylist({
            list: song.youtubePlaylistId,
            listType: 'playlist',
          });
        } else if (song.youtubeVideoId) {
          playerRef.current.loadVideoById(song.youtubeVideoId);
        }
        playerRef.current.setPlaybackRate(playbackSpeed);
      }
    }, [isYouTubeSong, song, playbackSpeed]);

    // Sync play/pause, speed & volume
    useEffect(() => {
      if (!readyRef.current || !playerRef.current || !isYouTubeSong) return;
      playerRef.current.setPlaybackRate(playbackSpeed);
      if (volume > 0) {
        playerRef.current.unMute?.();
      }
      playerRef.current.setVolume(Math.round(volume * 100));
      if (isPlaying) {
        playAttemptStartedAtRef.current = Date.now();
        playerRef.current.playVideo();
      } else {
        playerRef.current.pauseVideo();
      }
    }, [isPlaying, isYouTubeSong, playbackSpeed, volume]);

    // Watchdog: show compact prompt ONLY if YouTube blocks or stalls playback
    useEffect(() => {
      if (!isYouTubeSong || !isPlaying) return;
      if (playAttemptStartedAtRef.current === 0) {
        playAttemptStartedAtRef.current = Date.now();
      }
      const timer = window.setInterval(() => {
        if (!latestStateRef.current.isPlaying) return;
        const elapsedMs = Date.now() - playAttemptStartedAtRef.current;
        if (
          shouldFlagBlockedPlayback({
            wantsPlay: true,
            lifecycleState: lifecycleRef.current,
            elapsedMs,
          })
        ) {
          callbacksRef.current.onPlaybackBlocked(
            'YouTube paused audio — tap to verify'
          );
        }
      }, 1000);
      return () => window.clearInterval(timer);
    }, [isYouTubeSong, isPlaying, song?.id]);

    // Poll currentTime & duration when playing
    useEffect(() => {
      if (!isYouTubeSong || !isPlaying) return;
      const timer = window.setInterval(() => {
        if (!readyRef.current || !playerRef.current) return;
        const cur = playerRef.current.getCurrentTime?.() ?? 0;
        const dur = playerRef.current.getDuration?.() ?? 0;
        if (Number.isFinite(cur) && Number.isFinite(dur) && dur > 0) {
          callbacksRef.current.onTimeUpdate(cur, dur);
        }
      }, 500);
      return () => window.clearInterval(timer);
    }, [isYouTubeSong, isPlaying]);

    useEffect(() => {
      const mountEl = mountRef.current;
      return () => {
        readyRef.current = false;
        playerRef.current?.destroy();
        playerRef.current = null;
        mountEl?.replaceChildren();
      };
    }, []);

    if (!isYouTubeSong || !song) return null;

    const externalUrl = song.youtubePlaylistId
      ? `https://music.youtube.com/playlist?list=${encodeURIComponent(song.youtubePlaylistId)}`
      : `https://music.youtube.com/watch?v=${encodeURIComponent(song.youtubeVideoId ?? '')}`;

    // Single unchanging DOM structure styled dynamically across:
    // 1. Blocked verification prompt modal
    // 2. Now Playing Video toggle stage
    // 3. Invisible standby mode (Music-Only default: zero visible video box!)
    return (
      <div
        role={showBlockedModal ? 'dialog' : undefined}
        aria-modal={showBlockedModal ? true : undefined}
        aria-label={
          showBlockedModal
            ? 'Resolve YouTube Playback'
            : showVideoStage
              ? 'Music Video Player Stage'
              : undefined
        }
        aria-hidden={!showBlockedModal && !showVideoStage ? true : undefined}
        className={
          showBlockedModal
            ? 'fixed inset-0 z-[65] bg-black/80 backdrop-blur-xl flex items-center justify-center p-4'
            : showVideoStage
              ? 'fixed inset-x-0 top-[90px] bottom-[260px] z-[55] flex items-center justify-center px-6 pointer-events-none'
              : 'fixed left-2 top-2 w-[200px] h-[113px] opacity-0 pointer-events-none -z-10 overflow-hidden'
        }
      >
        <div
          className={
            showBlockedModal
              ? 'w-full max-w-lg rounded-3xl border border-white/15 bg-zinc-950 overflow-hidden shadow-2xl'
              : showVideoStage
                ? 'pointer-events-auto w-full max-w-[520px] rounded-3xl overflow-hidden border border-white/15 bg-black shadow-[0_24px_70px_rgba(0,0,0,0.85)]'
                : 'w-full h-full'
          }
        >
          <div
            className={
              showBlockedModal
                ? 'flex items-center justify-between gap-3 px-4 py-3 border-b border-white/10'
                : 'hidden'
            }
          >
            <div className="flex items-center gap-2 min-w-0">
              <Disc3 className="w-4 h-4 text-red-400 shrink-0" />
              <span className="text-sm font-semibold text-white truncate">
                YouTube Playback Verification
              </span>
            </div>
            <div className="flex items-center gap-2 shrink-0">
              <a
                href={externalUrl}
                target="_blank"
                rel="noopener noreferrer"
                className="min-h-[36px] inline-flex items-center gap-1.5 px-3 rounded-full bg-white/10 hover:bg-white/20 text-xs font-medium text-white whitespace-nowrap"
              >
                <span>YouTube Music</span>
                <ExternalLink className="w-3.5 h-3.5" />
              </a>
              <button
                type="button"
                onClick={onCloseBlockedModal}
                aria-label="Close playback check"
                className="min-h-[36px] min-w-[36px] flex items-center justify-center rounded-full bg-white/10 hover:bg-white/20 text-white"
              >
                <X className="w-4 h-4" />
              </button>
            </div>
          </div>

          <div
            className={
              showBlockedModal || showVideoStage
                ? 'aspect-video w-full bg-black'
                : 'w-full h-full'
            }
          >
            <div ref={mountRef} className="w-full h-full" />
          </div>
        </div>
      </div>
    );
  }
);

YouTubePlayerDock.displayName = 'YouTubePlayerDock';
