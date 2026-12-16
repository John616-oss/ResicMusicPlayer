import type {
  AppSettings,
  ListeningStats,
  PlaybackHistoryEntry,
  Playlist,
  RepeatMode,
  Song,
  SortField,
} from '../types/music';

export const EQ_FREQUENCIES = [60, 230, 910, 3600, 14000] as const;

export const EQ_PRESETS: Record<string, [number, number, number, number, number]> = {
  Flat: [0, 0, 0, 0, 0],
  'Studio Warm': [3, 2, 0, 1, 2],
  'Deep Bass': [6, 4, 0, -1, 1],
  'Vocal Clarity': [-2, 0, 4, 3, 1],
  'Electronic': [5, 2, -1, 3, 4],
  'Late Night': [2, 1, 0, -2, -3],
};

export function formatDuration(totalSeconds: number): string {
  if (!Number.isFinite(totalSeconds) || totalSeconds < 0) {
    return '0:00';
  }
  const rounded = Math.floor(totalSeconds);
  const hours = Math.floor(rounded / 3600);
  const minutes = Math.floor((rounded % 3600) / 60);
  const seconds = rounded % 60;
  if (hours > 0) {
    return `${hours}:${String(minutes).padStart(2, '0')}:${String(seconds).padStart(2, '0')}`;
  }
  return `${minutes}:${String(seconds).padStart(2, '0')}`;
}

export function formatBytes(bytes?: number): string {
  if (!bytes || bytes <= 0) return '—';
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

export function sortSongs(songs: Song[], field: SortField, ascending = true): Song[] {
  const copy = [...songs];
  copy.sort((a, b) => {
    let cmp = 0;
    if (field === 'addedAt') {
      cmp = a.addedAt - b.addedAt;
    } else {
      cmp = a[field].localeCompare(b[field], undefined, { sensitivity: 'base' });
    }
    return ascending ? cmp : -cmp;
  });
  return copy;
}

export function filterSongs(
  songs: Song[],
  query: string,
  excludedFolders: string[] = [],
  includedFolders: string[] = []
): Song[] {
  const q = query.trim().toLowerCase();
  const excluded = excludedFolders.map((f) => f.trim().toLowerCase()).filter(Boolean);
  const included = includedFolders.map((f) => f.trim().toLowerCase()).filter(Boolean);

  return songs.filter((song) => {
    const folder = (song.folderPath ?? '').toLowerCase();
    if (excluded.some((ex) => folder.includes(ex))) {
      return false;
    }
    if (included.length > 0 && song.isLocal && !included.some((inc) => folder.includes(inc))) {
      return false;
    }
    if (!q) return true;
    return (
      song.title.toLowerCase().includes(q) ||
      song.artist.toLowerCase().includes(q) ||
      song.album.toLowerCase().includes(q) ||
      song.genre.toLowerCase().includes(q)
    );
  });
}

export function getNextQueueIndex(
  currentIndex: number,
  queueLength: number,
  repeatMode: RepeatMode,
  shuffle: boolean,
  rng: () => number = Math.random
): number | null {
  if (queueLength <= 0) return null;
  if (repeatMode === 'one') {
    return currentIndex >= 0 && currentIndex < queueLength ? currentIndex : 0;
  }
  if (shuffle && queueLength > 1) {
    let next = Math.floor(rng() * queueLength);
    if (next === currentIndex) {
      next = (currentIndex + 1) % queueLength;
    }
    return next;
  }
  const nextIndex = currentIndex + 1;
  if (nextIndex < queueLength) {
    return nextIndex;
  }
  if (repeatMode === 'all') {
    return 0;
  }
  return null;
}

export function getPreviousQueueIndex(
  currentIndex: number,
  queueLength: number,
  currentTimeSec: number,
  repeatMode: RepeatMode
): number {
  if (queueLength <= 0) return 0;
  if (currentTimeSec > 3) {
    return currentIndex >= 0 ? currentIndex : 0;
  }
  if (currentIndex > 0) {
    return currentIndex - 1;
  }
  return repeatMode === 'all' ? queueLength - 1 : 0;
}

export function computeListeningStats(
  history: PlaybackHistoryEntry[],
  songs: Song[]
): ListeningStats {
  const songMap = new Map(songs.map((s) => [s.id, s]));
  let totalSec = 0;
  const artists = new Set<string>();
  const genreCount = new Map<string, number>();
  const artistCount = new Map<string, number>();

  for (const entry of history) {
    totalSec += Math.max(0, entry.durationListenedSec);
    const song = songMap.get(entry.songId);
    if (song) {
      artists.add(song.artist);
      genreCount.set(song.genre, (genreCount.get(song.genre) ?? 0) + 1);
      artistCount.set(song.artist, (artistCount.get(song.artist) ?? 0) + 1);
    }
  }

  let topGenre = '—';
  let maxGenre = 0;
  for (const [g, count] of genreCount.entries()) {
    if (count > maxGenre) {
      maxGenre = count;
      topGenre = g;
    }
  }

  let topArtist = '—';
  let maxArtist = 0;
  for (const [a, count] of artistCount.entries()) {
    if (count > maxArtist) {
      maxArtist = count;
      topArtist = a;
    }
  }

  return {
    totalMinutes: Math.round(totalSec / 60),
    totalSongsPlayed: history.length,
    uniqueArtistsCount: artists.size,
    topGenre,
    topArtist,
  };
}

export function clampEqGain(db: number): number {
  if (!Number.isFinite(db)) return 0;
  return Math.max(-12, Math.min(12, Math.round(db * 10) / 10));
}

export function getEqPresetBands(
  presetName: string
): [number, number, number, number, number] {
  const found = EQ_PRESETS[presetName];
  return found ? [...found] as [number, number, number, number, number] : [0, 0, 0, 0, 0];
}

export function parseAudioFilenameMetadata(fileName: string): {
  title: string;
  artist: string;
  format: string;
} {
  const dotIdx = fileName.lastIndexOf('.');
  const ext = dotIdx > 0 ? fileName.slice(dotIdx + 1).toUpperCase() : 'AUDIO';
  const base = (dotIdx > 0 ? fileName.slice(0, dotIdx) : fileName)
    .replace(/^\d+[\s._-]+/, '')
    .trim();

  const dashParts = base.split(' - ');
  if (dashParts.length >= 2) {
    return {
      artist: dashParts[0].trim() || 'Unknown Artist',
      title: dashParts.slice(1).join(' - ').trim() || base,
      format: ext,
    };
  }
  return {
    title: base || 'Untitled Track',
    artist: 'Local Artist',
    format: ext,
  };
}

export interface BackupPayload {
  version: number;
  exportedAt: number;
  playlists: Playlist[];
  favorites: string[];
  settings: Partial<AppSettings>;
}

export function validateBackupPayload(raw: string): BackupPayload {
  let parsed: unknown;
  try {
    parsed = JSON.parse(raw);
  } catch {
    throw new Error('Invalid JSON backup file.');
  }
  if (!parsed || typeof parsed !== 'object') {
    throw new Error('Backup file must contain a JSON object.');
  }
  const obj = parsed as Record<string, unknown>;
  if (!Array.isArray(obj.playlists)) {
    throw new Error('Backup file is missing a valid playlists array.');
  }
  const playlists: Playlist[] = obj.playlists.filter(
    (p): p is Playlist =>
      Boolean(p) &&
      typeof p === 'object' &&
      typeof (p as Playlist).id === 'string' &&
      typeof (p as Playlist).name === 'string' &&
      Array.isArray((p as Playlist).songIds)
  );
  const favorites = Array.isArray(obj.favorites)
    ? obj.favorites.filter((f): f is string => typeof f === 'string')
    : [];
  const settings =
    obj.settings && typeof obj.settings === 'object'
      ? (obj.settings as Partial<AppSettings>)
      : {};

  return {
    version: typeof obj.version === 'number' ? obj.version : 1,
    exportedAt: typeof obj.exportedAt === 'number' ? obj.exportedAt : Date.now(),
    playlists,
    favorites,
    settings,
  };
}
