import React from 'react';
import { Pause, Play, SkipForward } from 'lucide-react';
import type { AccentColor, Song } from '../types/music';
import { getAccentTokens } from '../utils/themeTokens';

interface FloatingMiniPlayerProps {
  song: Song | null;
  isPlaying: boolean;
  currentTime: number;
  duration: number;
  accentColor: AccentColor;
  onTogglePlay: () => void;
  onNext: () => void;
  onExpand: () => void;
}

export const FloatingMiniPlayer: React.FC<FloatingMiniPlayerProps> = ({
  song,
  isPlaying,
  currentTime,
  duration,
  accentColor,
  onTogglePlay,
  onNext,
  onExpand,
}) => {
  if (!song) return null;

  const accent = getAccentTokens(accentColor);
  const progressPct = duration > 0 ? Math.min(100, Math.max(0, (currentTime / duration) * 100)) : 0;

  return (
    <div
      role="region"
      aria-label="Mini Player"
      className="fixed bottom-[66px] left-1/2 -translate-x-1/2 z-30 w-[calc(100%-1.25rem)] max-w-md md:max-w-lg"
    >
      <div className="relative overflow-hidden rounded-2xl border border-white/12 bg-zinc-900/85 backdrop-blur-2xl shadow-[0_12px_36px_rgba(0,0,0,0.75)]">
        <div className="flex items-center gap-3 px-3 py-1.5">
          <button
            type="button"
            onClick={onExpand}
            aria-label={`Open Now Playing for ${song.title}`}
            className="flex flex-1 min-w-0 items-center gap-3 text-left group focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-white/40 rounded-xl"
          >
            <img
              src={song.artwork}
              alt={`${song.album} cover`}
              referrerPolicy="no-referrer"
              className="w-10 h-10 rounded-xl object-cover shrink-0 border border-white/10"
            />
            <div className="min-w-0 flex-1">
              <p className="text-sm font-medium text-white truncate group-hover:text-zinc-200 transition-colors">
                {song.title}
              </p>
              <p className="text-xs text-zinc-400 truncate">
                {song.artist}
              </p>
            </div>
          </button>

          <div className="flex items-center gap-1 shrink-0">
            <button
              type="button"
              onClick={onTogglePlay}
              aria-label={isPlaying ? `Pause ${song.title}` : `Play ${song.title}`}
              className="min-h-[40px] min-w-[40px] flex items-center justify-center rounded-full bg-white text-black hover:bg-zinc-200 transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-white"
            >
              {isPlaying ? <Pause className="w-4 h-4 fill-current" /> : <Play className="w-4 h-4 fill-current ml-0.5" />}
            </button>
            <button
              type="button"
              onClick={onNext}
              aria-label="Next track"
              className="min-h-[40px] min-w-[40px] flex items-center justify-center rounded-full text-zinc-300 hover:text-white hover:bg-white/10 transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-white/40"
            >
              <SkipForward className="w-4 h-4" />
            </button>
          </div>
        </div>

        {/* Thin bottom progress track */}
        <div className="h-[2px] w-full bg-white/10">
          <div
            className={`h-full transition-[width] duration-150 ${accent.bar}`}
            style={{ width: `${progressPct}%` }}
          />
        </div>
      </div>
    </div>
  );
};
