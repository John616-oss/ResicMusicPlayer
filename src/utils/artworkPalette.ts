export interface ArtworkPalette {
  primary: string;
  secondary: string;
  accent: string;
  vibrantAccent: string;
  vibrantHighlight: string;
  onAccent: '#ffffff' | '#09090b';
}

const FALLBACK_PALETTES: ArtworkPalette[] = [
  {
    primary: '#3E1C2A',
    secondary: '#1B1120',
    accent: '#F4A6B8',
    vibrantAccent: '#E11D74',
    vibrantHighlight: '#FB71A8',
    onAccent: '#ffffff',
  },
  {
    primary: '#2F1D32',
    secondary: '#131122',
    accent: '#E89AB0',
    vibrantAccent: '#8B5CF6',
    vibrantHighlight: '#C4B5FD',
    onAccent: '#ffffff',
  },
  {
    primary: '#442029',
    secondary: '#1D1418',
    accent: '#F2A3B3',
    vibrantAccent: '#F97316',
    vibrantHighlight: '#FDBA74',
    onAccent: '#09090b',
  },
  {
    primary: '#2A2139',
    secondary: '#11131E',
    accent: '#DF9BB3',
    vibrantAccent: '#0EA5E9',
    vibrantHighlight: '#7DD3FC',
    onAccent: '#09090b',
  },
  {
    primary: '#3A1E24',
    secondary: '#1A1116',
    accent: '#F5AEB9',
    vibrantAccent: '#10B981',
    vibrantHighlight: '#6EE7B7',
    onAccent: '#09090b',
  },
];

export function deriveFallbackPalette(seed: string): ArtworkPalette {
  let hash = 0;
  for (let i = 0; i < seed.length; i += 1) {
    hash = (hash * 31 + seed.charCodeAt(i)) | 0;
  }
  const index = Math.abs(hash) % FALLBACK_PALETTES.length;
  return FALLBACK_PALETTES[index];
}

function rgbToHex(r: number, g: number, b: number): string {
  const toHex = (n: number) => Math.max(0, Math.min(255, Math.round(n))).toString(16).padStart(2, '0');
  return `#${toHex(r)}${toHex(g)}${toHex(b)}`;
}

function rgbToHsl(r: number, g: number, b: number): { h: number; s: number; l: number } {
  const rn = r / 255;
  const gn = g / 255;
  const bn = b / 255;
  const max = Math.max(rn, gn, bn);
  const min = Math.min(rn, gn, bn);
  const l = (max + min) / 2;
  if (max === min) return { h: 0, s: 0, l };
  const d = max - min;
  const s = l > 0.5 ? d / (2 - max - min) : d / (max + min);
  let h = 0;
  if (max === rn) h = (gn - bn) / d + (gn < bn ? 6 : 0);
  else if (max === gn) h = (bn - rn) / d + 2;
  else h = (rn - gn) / d + 4;
  return { h: h / 6, s, l };
}

function hslToRgb(h: number, s: number, l: number): { r: number; g: number; b: number } {
  if (s === 0) {
    const v = Math.round(l * 255);
    return { r: v, g: v, b: v };
  }
  const hue2rgb = (p: number, q: number, t: number) => {
    let tt = t;
    if (tt < 0) tt += 1;
    if (tt > 1) tt -= 1;
    if (tt < 1 / 6) return p + (q - p) * 6 * tt;
    if (tt < 1 / 2) return q;
    if (tt < 2 / 3) return p + (q - p) * (2 / 3 - tt) * 6;
    return p;
  };
  const q = l < 0.5 ? l * (1 + s) : l + s - l * s;
  const p = 2 * l - q;
  return {
    r: Math.round(hue2rgb(p, q, h + 1 / 3) * 255),
    g: Math.round(hue2rgb(p, q, h) * 255),
    b: Math.round(hue2rgb(p, q, h - 1 / 3) * 255),
  };
}

function relativeLuminance(r: number, g: number, b: number): number {
  const linear = [r, g, b].map((c) => {
    const s = c / 255;
    return s <= 0.03928 ? s / 12.92 : ((s + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * linear[0] + 0.7152 * linear[1] + 0.0722 * linear[2];
}

export function computeContrastSafeAccent(
  r: number,
  g: number,
  b: number
): Pick<ArtworkPalette, 'vibrantAccent' | 'vibrantHighlight' | 'onAccent'> {
  const { h, s, l } = rgbToHsl(r, g, b);
  // Keep desaturated covers tasteful while popping vibrant covers cleanly on OLED black
  const boostedS = s < 0.14 ? 0.22 : Math.max(0.56, Math.min(0.88, s));
  const accentL = Math.max(0.50, Math.min(0.66, l));
  const hiL = Math.min(0.80, accentL + 0.14);

  const accentRgb = hslToRgb(h, boostedS, accentL);
  const hiRgb = hslToRgb(h, Math.min(0.90, boostedS + 0.04), hiL);

  const lum = relativeLuminance(accentRgb.r, accentRgb.g, accentRgb.b);
  // WCAG threshold (~0.179) chooses dark ink on bright surfaces and white ink on rich hues
  const onAccent: '#ffffff' | '#09090b' = lum > 0.34 ? '#09090b' : '#ffffff';

  return {
    vibrantAccent: rgbToHex(accentRgb.r, accentRgb.g, accentRgb.b),
    vibrantHighlight: rgbToHex(hiRgb.r, hiRgb.g, hiRgb.b),
    onAccent,
  };
}

function darkenForAmoled(r: number, g: number, b: number, factor: number): string {
  // Keep extracted backdrop moody and AMOLED-friendly with a subtle dusty-rose warmth
  const mr = r * factor + 28 * (1 - factor);
  const mg = g * factor + 14 * (1 - factor);
  const mb = b * factor + 22 * (1 - factor);
  return rgbToHex(mr, mg, mb);
}

export function extractPaletteFromRgbSamples(
  samples: Array<{ r: number; g: number; b: number }>,
  seed = ''
): ArtworkPalette {
  if (samples.length === 0) return deriveFallbackPalette(seed);

  let bestScore = -1;
  let domR = 62;
  let domG = 28;
  let domB = 42;

  let avgR = 0;
  let avgG = 0;
  let avgB = 0;

  for (const s of samples) {
    avgR += s.r;
    avgG += s.g;
    avgB += s.b;

    const maxC = Math.max(s.r, s.g, s.b);
    const minC = Math.min(s.r, s.g, s.b);
    const chroma = maxC - minC;
    const lum = 0.299 * s.r + 0.587 * s.g + 0.114 * s.b;
    // Prefer rich mid-tone colors (avoid pure black or pure white glare)
    const lumWeight = lum > 28 && lum < 225 ? 1.0 : 0.25;
    const score = (chroma + 24) * lumWeight;
    if (score > bestScore) {
      bestScore = score;
      domR = s.r;
      domG = s.g;
      domB = s.b;
    }
  }

  avgR /= samples.length;
  avgG /= samples.length;
  avgB /= samples.length;

  const vibrant = computeContrastSafeAccent(domR, domG, domB);

  return {
    primary: darkenForAmoled(domR, domG, domB, 0.42),
    secondary: darkenForAmoled(avgR, avgG, avgB, 0.22),
    accent: '#F4A6B8',
    ...vibrant,
  };
}

const paletteCache = new Map<string, ArtworkPalette>();

export async function extractDominantPalette(
  imageUrl: string,
  seedText = ''
): Promise<ArtworkPalette> {
  const cacheKey = `${imageUrl}::${seedText}`;
  const cached = paletteCache.get(cacheKey);
  if (cached) return cached;

  const fallback = deriveFallbackPalette(seedText || imageUrl);
  if (typeof window === 'undefined' || !imageUrl) {
    return fallback;
  }

  return new Promise((resolve) => {
    const img = new Image();
    img.crossOrigin = 'anonymous';
    img.referrerPolicy = 'no-referrer';

    const finish = (palette: ArtworkPalette) => {
      paletteCache.set(cacheKey, palette);
      resolve(palette);
    };

    const timer = window.setTimeout(() => finish(fallback), 2500);

    img.onload = () => {
      window.clearTimeout(timer);
      try {
        const canvas = document.createElement('canvas');
        const size = 16;
        canvas.width = size;
        canvas.height = size;
        const ctx = canvas.getContext('2d');
        if (!ctx) {
          finish(fallback);
          return;
        }
        ctx.drawImage(img, 0, 0, size, size);
        const data = ctx.getImageData(0, 0, size, size).data;
        const samples: Array<{ r: number; g: number; b: number }> = [];
        for (let i = 0; i < data.length; i += 4) {
          if (data[i + 3] >= 128) {
            samples.push({ r: data[i], g: data[i + 1], b: data[i + 2] });
          }
        }
        finish(extractPaletteFromRgbSamples(samples, seedText || imageUrl));
      } catch {
        // Canvas tainted by CORS on certain hosts -> graceful deterministic fallback
        finish(fallback);
      }
    };

    img.onerror = () => {
      window.clearTimeout(timer);
      finish(fallback);
    };

    img.src = imageUrl;
  });
}
