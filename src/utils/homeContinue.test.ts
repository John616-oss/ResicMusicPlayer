import test from 'node:test';
import assert from 'node:assert/strict';
import { resolveHomeHeroState } from './homeContinue';
import type { OnlineVideoResult, Song } from '../types/music';

const onlineItem: OnlineVideoResult = {
  id: 'yt-api-abc',
  videoId: 'abc',
  title: 'Online Hit Track',
  channelTitle: 'Official Artist',
  thumbnail: 'https://i.ytimg.com/vi/abc/hqdefault.jpg',
  publishedAt: '2025-01-01',
  durationLabel: '3:20',
  category: 'Song',
  description: '',
  isYouTubeMusicTrack: true,
};

const ytSong: Song = {
  id: 'yt-api-abc',
  title: 'Online Hit Track',
  artist: 'Official Artist',
  album: 'YouTube Music',
  genre: 'YouTube Music',
  duration: 200,
  artwork: '',
  sourceKind: 'youtube-music',
  youtubeVideoId: 'abc',
  format: 'YouTube Music',
  addedAt: 1000,
  isLocal: false,
};

const importedLocalSong: Song = {
  id: 'local-1',
  title: 'My Imported Song.mp3',
  artist: 'Local Artist',
  album: 'My Folder',
  genre: 'Local Audio',
  duration: 180,
  artwork: '',
  sourceKind: 'local-file',
  audioUrl: 'blob:123',
  format: 'MP3',
  addedAt: 1000,
  isLocal: true,
};

test('resolveHomeHeroState prefers online picks or empty when no local music imported and nothing played', () => {
  const offlineFresh = resolveHomeHeroState({
    localSongs: [],
    recentSongs: [],
    recommendedOnline: [],
  });
  assert.equal(offlineFresh.mode, 'empty');
  assert.equal(offlineFresh.continueSong, null);
  assert.equal(offlineFresh.onlinePick, null);
  assert.equal(offlineFresh.featuredLocalSongs.length, 0);

  const onlineFresh = resolveHomeHeroState({
    localSongs: [],
    recentSongs: [],
    recommendedOnline: [onlineItem],
  });
  assert.equal(onlineFresh.mode, 'online');
  assert.equal(onlineFresh.continueSong, null);
  assert.equal(onlineFresh.onlinePick?.videoId, 'abc');
});

test('resolveHomeHeroState switches to played when user plays YouTube Music or imported local song', () => {
  const afterYtPlay = resolveHomeHeroState({
    localSongs: [],
    recentSongs: [ytSong],
    recommendedOnline: [onlineItem],
  });
  assert.equal(afterYtPlay.mode, 'played');
  assert.equal(afterYtPlay.continueSong?.id, 'yt-api-abc');
  assert.equal(afterYtPlay.featuredLocalSongs.length, 0);

  const afterImportOnly = resolveHomeHeroState({
    localSongs: [importedLocalSong],
    recentSongs: [],
    recommendedOnline: [onlineItem],
  });
  assert.equal(afterImportOnly.mode, 'local');
  assert.equal(afterImportOnly.continueSong, null);
  assert.equal(afterImportOnly.featuredLocalSongs.length, 1);
});
