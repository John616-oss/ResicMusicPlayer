import assert from 'node:assert/strict';
import test from 'node:test';
import {
  cleanTrackMetadataForLyrics,
  findActiveLyricIndex,
  parseLrcLyrics,
} from './lyrics';

test('cleanTrackMetadataForLyrics strips Topic, Official Audio, and parses embedded artist-title', () => {
  const yt = cleanTrackMetadataForLyrics(
    'Arthur Nery - TAKE ALL THE LOVE (Official Lyric Video)',
    'Arthur Nery - Topic'
  );
  assert.equal(yt.artist, 'Arthur Nery');
  assert.equal(yt.title, 'TAKE ALL THE LOVE');

  const channelEmbed = cleanTrackMetadataForLyrics(
    'Tomorrow People - Take It Away (Official Video)',
    'Tomorrow People VEVO'
  );
  assert.equal(channelEmbed.artist, 'Tomorrow People');
  assert.equal(channelEmbed.title, 'Take It Away');
});

test('parseLrcLyrics parses mm:ss.xx, repeated timestamps, and offset tags', () => {
  const raw = [
    '[ar:Tomorrow People]',
    '[offset:0]',
    '[00:05.50]First line',
    '[00:12.25][01:02.00]Chorus line',
    '[00:18.005]Third line',
  ].join('\n');

  const lines = parseLrcLyrics(raw);
  assert.equal(lines.length, 4);
  assert.deepEqual(lines[0], { timeMs: 5500, text: 'First line' });
  assert.deepEqual(lines[1], { timeMs: 12250, text: 'Chorus line' });
  assert.deepEqual(lines[2], { timeMs: 18005, text: 'Third line' });
  assert.deepEqual(lines[3], { timeMs: 62000, text: 'Chorus line' });
});

test('findActiveLyricIndex tracks playback timestamp accurately', () => {
  const lines = parseLrcLyrics('[00:05.00]Line 1\n[00:10.00]Line 2\n[00:20.00]Line 3');
  assert.equal(findActiveLyricIndex(lines, 1.0), -1);
  assert.equal(findActiveLyricIndex(lines, 5.0), 0);
  assert.equal(findActiveLyricIndex(lines, 12.4), 1);
  assert.equal(findActiveLyricIndex(lines, 25.0), 2);
});
