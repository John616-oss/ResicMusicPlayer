export interface LyricLine {
  timeMs: number;
  text: string;
}

export interface SongLyrics {
  trackName: string;
  artistName: string;
  syncedLines: LyricLine[];
  plainLyrics: string | null;
  instrumental: boolean;
  source: 'lrclib' | 'none';
}

export interface CleanedTrackQuery {
  title: string;
  artist: string;
  fallbackQuery: string;
}

const NOISE_PATTERNS: RegExp[] = [
  /\((?:official\s*)?(?:music\s*)?(?:lyric\s*)?(?:audio|video|visualizer|mv|hd|4k|live|remix|version)\)/gi,
  /\[(?:official\s*)?(?:music\s*)?(?:lyric\s*)?(?:audio|video|visualizer|mv|hd|4k|live|remix|version)\]/gi,
  /\((?:lyrics?|audio\s*only|official)\)/gi,
  /\[(?:lyrics?|audio\s*only|official)\]/gi,
  /\s*[-–|]\s*(?:official\s*(?:music\s*)?(?:video|audio|lyric\s*video)|lyrics?)$/gi,
  /\b(?:ft\.?|feat\.?|featuring)\s+[^()[\]-]+/gi,
];

function stripNoise(value: string): string {
  let out = value;
  for (const pattern of NOISE_PATTERNS) {
    out = out.replace(pattern, ' ');
  }
  return out
    .replace(/\s{2,}/g, ' ')
    .replace(/^[-–|\s]+|[-–|\s]+$/g, '')
    .trim();
}

export function cleanTrackMetadataForLyrics(rawTitle: string, rawArtist: string): CleanedTrackQuery {
  let artist = rawArtist
    .replace(/\s*-\s*Topic$/i, '')
    .replace(/\s*VEVO$/i, '')
    .replace(/\s*Official$/i, '')
    .trim();

  let title = stripNoise(rawTitle);

  // Many YouTube tracks embed "Artist - Song Title" inside the video title
  const separatorMatch = title.match(/^(.+?)\s+[-–—]\s+(.+)$/);
  if (separatorMatch) {
    const left = separatorMatch[1].trim();
    const right = separatorMatch[2].trim();
    const artistLower = artist.toLowerCase();
    if (
      !artist ||
      artistLower === 'youtube music' ||
      artistLower === 'unknown artist' ||
      left.toLowerCase().includes(artistLower) ||
      artistLower.includes(left.toLowerCase()) ||
      artistLower.includes('records') ||
      artistLower.includes('music')
    ) {
      artist = stripNoise(left) || artist;
      title = stripNoise(right) || title;
    }
  }

  artist = stripNoise(artist);
  if (!title) title = rawTitle.trim();
  if (!artist || artist.toLowerCase() === 'unknown artist' || artist.toLowerCase() === 'youtube music') {
    artist = '';
  }

  const fallbackQuery = [artist, title].filter(Boolean).join(' ').trim();
  return { title, artist, fallbackQuery };
}

const TIMESTAMP_TAG_RE = /\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?\]/g;
const OFFSET_TAG_RE = /^\[offset:([+-]?\d+)\]$/i;

export function parseLrcLyrics(rawLrc: string | null | undefined): LyricLine[] {
  if (!rawLrc || !rawLrc.trim()) return [];

  let offsetMs = 0;
  const parsed: LyricLine[] = [];

  for (const rawLine of rawLrc.split(/\r?\n/)) {
    const trimmed = rawLine.trim();
    if (!trimmed) continue;

    const offsetMatch = trimmed.match(OFFSET_TAG_RE);
    if (offsetMatch) {
      offsetMs = Number.parseInt(offsetMatch[1], 10) || 0;
      continue;
    }

    const timestamps: number[] = [];
    TIMESTAMP_TAG_RE.lastIndex = 0;
    let match: RegExpExecArray | null;
    while ((match = TIMESTAMP_TAG_RE.exec(trimmed)) !== null) {
      const mins = Number.parseInt(match[1], 10);
      const secs = Number.parseInt(match[2], 10);
      const fracRaw = match[3] ?? '0';
      const millis =
        fracRaw.length === 1
          ? Number.parseInt(fracRaw, 10) * 100
          : fracRaw.length === 2
            ? Number.parseInt(fracRaw, 10) * 10
            : Number.parseInt(fracRaw.slice(0, 3), 10);
      timestamps.push(Math.max(0, mins * 60_000 + secs * 1000 + millis - offsetMs));
    }

    if (timestamps.length === 0) continue;

    const text = trimmed.replace(TIMESTAMP_TAG_RE, '').trim();
    if (!text) continue;

    for (const timeMs of timestamps) {
      parsed.push({ timeMs, text });
    }
  }

  return parsed.sort((a, b) => a.timeMs - b.timeMs);
}

export function findActiveLyricIndex(lines: LyricLine[], currentTimeSec: number): number {
  if (lines.length === 0) return -1;
  const targetMs = Math.max(0, Math.round(currentTimeSec * 1000) + 180);

  let low = 0;
  let high = lines.length - 1;
  let active = -1;

  while (low <= high) {
    const mid = (low + high) >> 1;
    if (lines[mid].timeMs <= targetMs) {
      active = mid;
      low = mid + 1;
    } else {
      high = mid - 1;
    }
  }

  return active;
}
