import React, { useEffect, useState } from 'react';
import type { NowPlayingLayout } from '../types/music';
import type { ArtworkPalette } from '../utils/artworkPalette';

interface DynamicCinematicBackdropProps {
  artworkUrl?: string;
  palette: ArtworkPalette;
  mode: NowPlayingLayout;
  dynamicArtworkBg: boolean;
  animationsEnabled: boolean;
}

const SAKURA_PETALS = [
  { left: '8%', size: 11, delay: '0s', duration: '12s', blur: 'blur-[0.3px]' },
  { left: '21%', size: 8, delay: '-4s', duration: '15s', blur: '' },
  { left: '34%', size: 13, delay: '-8s', duration: '13.5s', blur: 'blur-[0.4px]' },
  { left: '49%', size: 9, delay: '-2.5s', duration: '16s', blur: '' },
  { left: '63%', size: 12, delay: '-6s', duration: '14s', blur: '' },
  { left: '77%', size: 8, delay: '-10s', duration: '17s', blur: 'blur-[0.5px]' },
  { left: '89%', size: 11, delay: '-3.5s', duration: '12.5s', blur: '' },
  { left: '94%', size: 9, delay: '-9s', duration: '15.5s', blur: '' },
];

const STARS = [
  { top: '7%', left: '14%', size: 2 },
  { top: '12%', left: '32%', size: 1.5 },
  { top: '9%', left: '58%', size: 2 },
  { top: '18%', left: '76%', size: 1.5 },
  { top: '24%', left: '19%', size: 1.5 },
  { top: '27%', left: '86%', size: 2 },
  { top: '16%', left: '44%', size: 1.5 },
  { top: '29%', left: '64%', size: 1.5 },
];

const SKYLINE_BUILDINGS = [
  { x: 0, w: 32, h: 96, windows: true },
  { x: 30, w: 28, h: 138, windows: true },
  { x: 56, w: 36, h: 112, windows: false },
  { x: 90, w: 26, h: 174, windows: true },
  { x: 114, w: 40, h: 128, windows: true },
  { x: 152, w: 30, h: 156, windows: false },
  { x: 180, w: 42, h: 108, windows: true },
  { x: 220, w: 28, h: 182, windows: true },
  { x: 246, w: 38, h: 134, windows: false },
  { x: 282, w: 34, h: 162, windows: true },
  { x: 314, w: 38, h: 118, windows: true },
  { x: 350, w: 28, h: 146, windows: false },
  { x: 376, w: 26, h: 102, windows: true },
];

export const DynamicCinematicBackdrop: React.FC<DynamicCinematicBackdropProps> = ({
  artworkUrl,
  palette,
  mode,
  dynamicArtworkBg,
  animationsEnabled,
}) => {
  const [artLoadError, setArtLoadError] = useState(false);

  useEffect(() => {
    setArtLoadError(false);
  }, [artworkUrl]);

  const hasArtwork = Boolean(artworkUrl && !artLoadError);
  const isFullDynamic = mode === 'fullscreen';
  const isMinimal = mode === 'minimal';

  return (
    <div aria-hidden="true" className="absolute inset-0 overflow-hidden pointer-events-none select-none">
      {/* Base Deep Midnight Purple & AMOLED Black Atmospheric Gradient */}
      <div
        className="absolute inset-0 transition-all duration-700"
        style={{
          background: isMinimal
            ? 'radial-gradient(circle at 50% 22%, #111116 0%, #060609 58%, #020203 100%)'
            : mode === 'vinyl'
              ? `radial-gradient(circle at 40% 28%, ${palette.primary}66 0%, #12061E 48%, #040208 90%)`
              : mode === 'cassette'
                ? `radial-gradient(circle at 50% 25%, ${palette.primary}55 0%, #160D12 52%, #050306 94%)`
                : `radial-gradient(circle at 68% 20%, rgba(255,46,147,0.30) 0%, ${palette.primary} 32%, #130622 64%, #05020A 95%)`,
        }}
      />

      {/* Enlarged Blurred Album Artwork Layer (Adapts Dynamically to Active Track) */}
      {!isMinimal && (dynamicArtworkBg || isFullDynamic) && hasArtwork && (
        <img
          src={artworkUrl}
          alt=""
          referrerPolicy="no-referrer"
          onError={() => setArtLoadError(true)}
          className={`absolute inset-0 w-full h-full object-cover transition-all duration-700 ${
            isFullDynamic
              ? 'opacity-42 blur-2xl scale-115 saturate-125'
              : mode === 'vinyl' || mode === 'cassette'
                ? 'opacity-18 blur-3xl scale-125'
                : 'opacity-28 blur-3xl scale-120'
          }`}
        />
      )}

      {/* Atmospheric Pink Moon & Nighttime Cityscape (Default Cinematic Wallpaper + Full-Screen Dynamic Overlay) */}
      {!isMinimal && (isFullDynamic || !hasArtwork) && (
        <div className="absolute inset-0">
          {/* Twinkling Night Particles */}
          {STARS.map((star, idx) => (
            <span
              key={idx}
              className="absolute rounded-full bg-pink-100/70"
              style={{
                top: star.top,
                left: star.left,
                width: `${star.size}px`,
                height: `${star.size}px`,
                boxShadow: '0 0 8px rgba(255, 130, 198, 0.7)',
              }}
            />
          ))}

          {/* Glowing Neon Pink Moon */}
          <div
            className={`absolute -top-10 right-[10%] sm:right-[16%] w-52 h-52 sm:w-64 sm:h-64 rounded-full ${
              animationsEnabled ? 'neon-moon-halo' : ''
            }`}
            style={{
              background:
                'radial-gradient(circle, rgba(255,220,238,0.92) 0%, rgba(255,79,163,0.72) 42%, rgba(217,38,140,0.22) 70%, transparent 100%)',
              filter: 'blur(2px)',
              opacity: hasArtwork ? 0.56 : 0.88,
            }}
          />

          {/* Crisp Nocturnal Skyline + Lower Horizon Reflection */}
          <svg
            viewBox="0 0 400 220"
            preserveAspectRatio="xMidYMax slice"
            className="absolute bottom-0 inset-x-0 w-full h-[46%] opacity-70"
          >
            <defs>
              <linearGradient id="resicCityFill" x1="0" y1="0" x2="0" y2="1">
                <stop offset="0%" stopColor="#140724" stopOpacity="0.88" />
                <stop offset="100%" stopColor="#040208" stopOpacity="0.98" />
              </linearGradient>
              <linearGradient id="resicHorizonGlow" x1="0" y1="0" x2="0" y2="1">
                <stop offset="0%" stopColor="#FF2E93" stopOpacity="0.28" />
                <stop offset="100%" stopColor="#05020A" stopOpacity="0" />
              </linearGradient>
            </defs>

            <rect x="0" y="128" width="400" height="92" fill="url(#resicHorizonGlow)" />

            {SKYLINE_BUILDINGS.map((b, idx) => (
              <g key={idx}>
                <rect
                  x={b.x}
                  y={200 - b.h}
                  width={b.w}
                  height={b.h + 20}
                  fill="url(#resicCityFill)"
                />
                {b.windows && (
                  <>
                    <rect
                      x={b.x + 6}
                      y={200 - b.h + 12}
                      width="3"
                      height="5"
                      fill="#FF79C6"
                      opacity="0.45"
                    />
                    <rect
                      x={b.x + b.w - 10}
                      y={200 - b.h + 24}
                      width="3"
                      height="5"
                      fill="#E879F9"
                      opacity="0.35"
                    />
                    <rect
                      x={b.x + 11}
                      y={200 - b.h + 38}
                      width="3"
                      height="5"
                      fill="#FF9AD5"
                      opacity="0.28"
                    />
                  </>
                )}
              </g>
            ))}

            {/* Neon Magenta Horizon Reflection Line */}
            <rect x="0" y="198" width="400" height="1.5" fill="#FF4FA3" opacity="0.38" />
          </svg>
        </div>
      )}

      {/* Floating Sakura Petals (Battery-friendly GPU transform animation) */}
      {!isMinimal &&
        (isFullDynamic || !hasArtwork) &&
        animationsEnabled &&
        SAKURA_PETALS.map((petal, idx) => (
          <span
            key={idx}
            className={`sakura-petal absolute -top-6 rounded-tl-full rounded-br-full ${petal.blur}`}
            style={{
              left: petal.left,
              width: `${petal.size}px`,
              height: `${Math.round(petal.size * 0.72)}px`,
              background:
                'linear-gradient(135deg, rgba(255,214,234,0.92) 0%, rgba(255,79,163,0.72) 100%)',
              boxShadow: '0 0 10px rgba(255, 79, 163, 0.38)',
              animationDelay: petal.delay,
              animationDuration: petal.duration,
            }}
          />
        ))}

      {/* Cinematic Readability Vignette & Dark Scrim */}
      <div
        className="absolute inset-0"
        style={{
          background:
            'linear-gradient(180deg, rgba(6,2,12,0.48) 0%, rgba(8,3,16,0.58) 48%, rgba(3,1,7,0.94) 100%)',
        }}
      />
    </div>
  );
};

interface AudioReactiveVisualizerProps {
  isPlaying: boolean;
  animationsEnabled: boolean;
  getFrequencyBands?: (barCount: number) => number[] | null;
}

const BAR_COUNT = 16;

export const AudioReactiveVisualizer: React.FC<AudioReactiveVisualizerProps> = ({
  isPlaying,
  animationsEnabled,
  getFrequencyBands,
}) => {
  const [levels, setLevels] = useState<number[]>(() =>
    Array.from({ length: BAR_COUNT }, () => 0.16)
  );

  useEffect(() => {
    if (!isPlaying) {
      setLevels(Array.from({ length: BAR_COUNT }, () => 0.14));
      return;
    }

    let rafId = 0;
    let lastSampleMs = 0;

    const tick = (now: number) => {
      if (now - lastSampleMs >= 75) {
        lastSampleMs = now;
        const live = getFrequencyBands?.(BAR_COUNT);
        if (live && live.length === BAR_COUNT) {
          setLevels(live.map((v) => Math.max(0.18, Math.min(1, v * 1.15))));
        } else if (animationsEnabled) {
          const t = now / 180;
          setLevels(
            Array.from({ length: BAR_COUNT }, (_, idx) => {
              const wave =
                0.45 +
                0.32 * Math.sin(t + idx * 0.72) +
                0.18 * Math.cos(t * 1.65 - idx * 0.45);
              return Math.max(0.16, Math.min(0.98, wave));
            })
          );
        }
      }
      rafId = requestAnimationFrame(tick);
    };

    rafId = requestAnimationFrame(tick);
    return () => cancelAnimationFrame(rafId);
  }, [isPlaying, animationsEnabled, getFrequencyBands]);

  return (
    <div
      aria-hidden="true"
      className="flex items-end gap-[3px] h-5 px-1 shrink-0"
    >
      {levels.map((level, idx) => (
        <span
          key={idx}
          className="w-[2.5px] rounded-full transition-transform duration-100 ease-out origin-bottom"
          style={{
            height: '18px',
            transform: `scaleY(${level.toFixed(2)})`,
            background:
              idx % 2 === 0
                ? 'linear-gradient(180deg, #FF79C6 0%, #FF2E93 100%)'
                : 'linear-gradient(180deg, #F5D0FE 0%, #E879F9 100%)',
            opacity: isPlaying ? 0.92 : 0.4,
          }}
        />
      ))}
    </div>
  );
};
