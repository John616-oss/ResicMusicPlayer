import test from 'node:test';
import assert from 'node:assert/strict';
import {
  clampEqGain,
  computeListeningStats,
  filterSongs,
  formatDuration,
  getEqPresetBands,
  getNextQueueIndex,
  getPreviousQueueIndex,
  parseAudioFilenameMetadata,
  sortSongs,
  validateBackupPayload,
} from './musicEngine';
import type { PlaybackHistoryEntry, Song } from '../types/music';

const sampleSongs: Song[] = [
  {
    id: 's1',
    title: 'Obsidian Prism',
    artist: 'Kaito Vance',
    album: 'Nocturne Glass',
    genre: 'Ambient',
    duration: 215,
    artwork: '/a.jpg',
    sourceKind: 'synthesized-studio',
    format: 'FLAC',
    folderPath: '/Music/Ambient',
    addedAt: 1000,
    isLocal: true,
  },
  {
    id: 's2',
    title: 'Afterglow Pulse',
    artist: 'Aria Sol',
    album: 'Velvet Static',
    genre: 'Electronic',
    duration: 184,
    artwork: '/b.jpg',
    sourceKind: 'synthesized-studio',
    format: 'MP3',
    folderPath: '/Music/Recordings',
    addedAt: 3000,
    isLocal: true,
  },
  {
    id: 's3',
    title: 'Basalt Horizon',
    artist: 'Kaito Vance',
    album: 'Solaris Drift',
    genre: 'Ambient',
    duration: 242,
    artwork: '/c.jpg',
    sourceKind: 'synthesized-studio',
    format: 'WAV',
    folderPath: '/Podcasts/Archive',
    addedAt: 2000,
    isLocal: true,
  },
];

test('formatDuration formats seconds and hours cleanly', () => {
  assert.equal(formatDuration(0), '0:00');
  assert.equal(formatDuration(65), '1:05');
  assert.equal(formatDuration(3661), '1:01:01');
  assert.equal(formatDuration(-5), '0:00');
});

test('sortSongs sorts by title, artist, and addedAt', () => {
  const byTitle = sortSongs(sampleSongs, 'title', true).map((s) => s.title);
  assert.deepEqual(byTitle, ['Afterglow Pulse', 'Basalt Horizon', 'Obsidian Prism']);

  const byRecent = sortSongs(sampleSongs, 'addedAt', false).map((s) => s.id);
  assert.deepEqual(byRecent, ['s2', 's3', 's1']);
});

test('filterSongs matches query and respects excluded folders', () => {
  const filtered = filterSongs(sampleSongs, 'kaito', ['podcasts']);
  assert.equal(filtered.length, 1);
  assert.equal(filtered[0].id, 's1');
});

test('getNextQueueIndex respects repeat off, all, one, and shuffle', () => {
  assert.equal(getNextQueueIndex(2, 3, 'off', false), null);
  assert.equal(getNextQueueIndex(2, 3, 'all', false), 0);
  assert.equal(getNextQueueIndex(1, 3, 'one', true), 1);
  const shuffled = getNextQueueIndex(1, 3, 'off', true, () => 0.34);
  assert.notEqual(shuffled, 1);
});

test('getPreviousQueueIndex restarts track past 3 seconds and wraps on repeat all', () => {
  assert.equal(getPreviousQueueIndex(1, 3, 5, 'off'), 1);
  assert.equal(getPreviousQueueIndex(1, 3, 2, 'off'), 0);
  assert.equal(getPreviousQueueIndex(0, 3, 1, 'all'), 2);
});

test('computeListeningStats calculates minutes, play count, and top artist/genre', () => {
  const history: PlaybackHistoryEntry[] = [
    { id: 'h1', songId: 's1', playedAt: 100, durationListenedSec: 180 },
    { id: 'h2', songId: 's3', playedAt: 200, durationListenedSec: 120 },
    { id: 'h3', songId: 's2', playedAt: 300, durationListenedSec: 60 },
  ];
  const stats = computeListeningStats(history, sampleSongs);
  assert.equal(stats.totalMinutes, 6);
  assert.equal(stats.totalSongsPlayed, 3);
  assert.equal(stats.uniqueArtistsCount, 2);
  assert.equal(stats.topGenre, 'Ambient');
  assert.equal(stats.topArtist, 'Kaito Vance');
});

test('clampEqGain and getEqPresetBands enforce -12 to +12 dB bounds', () => {
  assert.equal(clampEqGain(18), 12);
  assert.equal(clampEqGain(-20), -12);
  assert.equal(clampEqGain(3.46), 3.5);
  assert.deepEqual(getEqPresetBands('Deep Bass'), [6, 4, 0, -1, 1]);
});

test('parseAudioFilenameMetadata extracts artist, title, and format', () => {
  assert.deepEqual(parseAudioFilenameMetadata('04 - Midnight Echo - Glassworks.flac'), {
    artist: 'Midnight Echo',
    title: 'Glassworks',
    format: 'FLAC',
  });
});

test('validateBackupPayload parses valid JSON and rejects malformed backups', () => {
  const valid = JSON.stringify({
    version: 1,
    exportedAt: 12345,
    playlists: [{ id: 'p1', name: 'Focus', description: '', songIds: ['s1'], createdAt: 1 }],
    favorites: ['s1'],
    settings: { pureBlackAmoled: true },
  });
  const result = validateBackupPayload(valid);
  assert.equal(result.playlists.length, 1);
  assert.equal(result.favorites[0], 's1');

  assert.throws(() => validateBackupPayload('{bad json'), /Invalid JSON/);
  assert.throws(() => validateBackupPayload('{"favorites":[]}'), /missing a valid playlists/);
});
