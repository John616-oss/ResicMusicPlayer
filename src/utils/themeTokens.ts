import type {
  AccentColor,
  CornerShapeStyle,
  FontStyleProfile,
} from '../types/music';
import type { ArtworkPalette } from './artworkPalette';

export interface AccentTokens {
  text: string;
  bg: string;
  bgSoft: string;
  border: string;
  ring: string;
  bar: string;
}

export function getAccentTokens(accent: AccentColor): AccentTokens {
  switch (accent) {
    case 'adaptive':
      return {
        text: 'text-[var(--resic-accent-hi,#a78bfa)]',
        bg: 'bg-[var(--resic-accent,#8b5cf6)] text-[var(--resic-accent-on,#ffffff)] hover:brightness-110',
        bgSoft:
          'bg-[var(--resic-accent-soft,rgba(139,92,246,0.16))] text-[var(--resic-accent-hi,#c4b5fd)] border-[var(--resic-accent-border,rgba(167,139,250,0.40))]',
        border: 'border-[var(--resic-accent-border,rgba(167,139,250,0.45))]',
        ring: 'focus-visible:ring-[var(--resic-accent-hi,#a78bfa)]',
        bar: 'bg-[var(--resic-accent-hi,#a78bfa)]',
      };
    case 'blue':
      return {
        text: 'text-sky-400',
        bg: 'bg-sky-500 text-slate-950 hover:bg-sky-400',
        bgSoft: 'bg-sky-500/15 text-sky-300 border-sky-400/25',
        border: 'border-sky-400/40',
        ring: 'focus-visible:ring-sky-400',
        bar: 'bg-sky-400',
      };
    case 'silver':
      return {
        text: 'text-zinc-200',
        bg: 'bg-zinc-100 text-zinc-950 hover:bg-white',
        bgSoft: 'bg-zinc-200/15 text-zinc-100 border-zinc-300/25',
        border: 'border-zinc-300/40',
        ring: 'focus-visible:ring-zinc-300',
        bar: 'bg-zinc-200',
      };
    case 'violet':
    default:
      return {
        text: 'text-violet-400',
        bg: 'bg-violet-500 text-white hover:bg-violet-400',
        bgSoft: 'bg-violet-500/15 text-violet-300 border-violet-400/25',
        border: 'border-violet-400/40',
        ring: 'focus-visible:ring-violet-400',
        bar: 'bg-violet-400',
      };
  }
}

export function getAccentStrokeHex(
  accent: AccentColor,
  adaptivePalette?: ArtworkPalette | null
): string {
  switch (accent) {
    case 'adaptive':
      return adaptivePalette?.vibrantHighlight ?? '#a78bfa';
    case 'blue':
      return '#38bdf8';
    case 'silver':
      return '#e4e4e7';
    case 'violet':
    default:
      return '#a78bfa';
  }
}

export const FONT_PROFILE_CONFIG: Record<
  FontStyleProfile,
  { label: string; description: string; display: string; sans: string }
> = {
  modern: {
    label: 'Modern Sans',
    description: 'Plus Jakarta Sans & DM Sans',
    display: '"Plus Jakarta Sans", -apple-system, BlinkMacSystemFont, sans-serif',
    sans: '"DM Sans", -apple-system, BlinkMacSystemFont, sans-serif',
  },
  editorial: {
    label: 'Editorial Serif',
    description: 'Fraunces display & Plus Jakarta',
    display: '"Fraunces", Georgia, serif',
    sans: '"Plus Jakarta Sans", -apple-system, BlinkMacSystemFont, sans-serif',
  },
  geometric: {
    label: 'Geometric Neo',
    description: 'Outfit & Manrope',
    display: '"Outfit", -apple-system, BlinkMacSystemFont, sans-serif',
    sans: '"Manrope", -apple-system, BlinkMacSystemFont, sans-serif',
  },
  mono: {
    label: 'Studio Mono',
    description: 'JetBrains Mono audio spec',
    display: '"JetBrains Mono", ui-monospace, SFMono-Regular, monospace',
    sans: '"Plus Jakarta Sans", -apple-system, BlinkMacSystemFont, sans-serif',
  },
};

export const CORNER_SHAPE_CONFIG: Record<
  CornerShapeStyle,
  { label: string; xl: string; xxl: string; xxxl: string }
> = {
  sharp: {
    label: 'Sharp',
    xl: '4px',
    xxl: '6px',
    xxxl: '8px',
  },
  balanced: {
    label: 'Balanced',
    xl: '8px',
    xxl: '12px',
    xxxl: '16px',
  },
  rounded: {
    label: 'Rounded',
    xl: '12px',
    xxl: '16px',
    xxxl: '24px',
  },
  ultra: {
    label: 'Ultra Soft',
    xl: '18px',
    xxl: '24px',
    xxxl: '32px',
  },
};

function hexToRgbTuple(hex: string): string {
  const clean = hex.replace('#', '');
  if (clean.length !== 6) return '139, 92, 246';
  const r = parseInt(clean.slice(0, 2), 16);
  const g = parseInt(clean.slice(2, 4), 16);
  const b = parseInt(clean.slice(4, 6), 16);
  if ([r, g, b].some((n) => Number.isNaN(n))) return '139, 92, 246';
  return `${r}, ${g}, ${b}`;
}

export function applyWebThemeTokens(params: {
  accentColor: AccentColor;
  fontStyle: FontStyleProfile;
  cornerStyle: CornerShapeStyle;
  adaptivePalette?: ArtworkPalette | null;
}): void {
  if (typeof document === 'undefined') return;
  const root = document.documentElement;
  const fontCfg = FONT_PROFILE_CONFIG[params.fontStyle] ?? FONT_PROFILE_CONFIG.modern;
  const cornerCfg = CORNER_SHAPE_CONFIG[params.cornerStyle] ?? CORNER_SHAPE_CONFIG.rounded;

  root.dataset.resicFont = params.fontStyle;
  root.dataset.resicCorners = params.cornerStyle;
  root.dataset.resicAccent = params.accentColor;

  root.style.setProperty('--resic-font-display', fontCfg.display);
  root.style.setProperty('--resic-font-sans', fontCfg.sans);
  root.style.setProperty('--resic-radius-xl', cornerCfg.xl);
  root.style.setProperty('--resic-radius-2xl', cornerCfg.xxl);
  root.style.setProperty('--resic-radius-3xl', cornerCfg.xxxl);

  let accentHex = '#8b5cf6';
  let highlightHex = '#a78bfa';
  let onAccent = '#ffffff';

  if (params.accentColor === 'blue') {
    accentHex = '#0ea5e9';
    highlightHex = '#38bdf8';
    onAccent = '#020617';
  } else if (params.accentColor === 'silver') {
    accentHex = '#f4f4f5';
    highlightHex = '#e4e4e7';
    onAccent = '#09090b';
  } else if (params.accentColor === 'adaptive' && params.adaptivePalette) {
    accentHex = params.adaptivePalette.vibrantAccent;
    highlightHex = params.adaptivePalette.vibrantHighlight;
    onAccent = params.adaptivePalette.onAccent;
  }

  const rgb = hexToRgbTuple(accentHex);
  root.style.setProperty('--resic-accent', accentHex);
  root.style.setProperty('--resic-accent-hi', highlightHex);
  root.style.setProperty('--resic-accent-on', onAccent);
  root.style.setProperty('--resic-accent-soft', `rgba(${rgb}, 0.16)`);
  root.style.setProperty('--resic-accent-border', `rgba(${rgb}, 0.44)`);
  root.style.setProperty('--resic-accent-glow', `rgba(${rgb}, 0.48)`);
}

export function getGlassStyle(intensity: number): React.CSSProperties {
  const alpha = (0.03 + (intensity / 100) * 0.06).toFixed(3);
  const blurPx = Math.round(10 + (intensity / 100) * 18);
  return {
    backgroundColor: `rgba(255, 255, 255, ${alpha})`,
    backdropFilter: `blur(${blurPx}px)`,
    WebkitBackdropFilter: `blur(${blurPx}px)`,
  };
}

