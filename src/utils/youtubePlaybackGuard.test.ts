import test from 'node:test';
import assert from 'node:assert/strict';
import {
  describeYouTubeErrorCode,
  mapYouTubeStateCode,
  shouldFlagBlockedPlayback,
} from './youtubePlaybackGuard';

test('mapYouTubeStateCode maps YT.PlayerState codes accurately', () => {
  assert.equal(mapYouTubeStateCode(-1), 'unstarted');
  assert.equal(mapYouTubeStateCode(0), 'ended');
  assert.equal(mapYouTubeStateCode(1), 'playing');
  assert.equal(mapYouTubeStateCode(2), 'paused');
  assert.equal(mapYouTubeStateCode(3), 'buffering');
  assert.equal(mapYouTubeStateCode(5), 'cued');
});

test('shouldFlagBlockedPlayback flags stalls after threshold and clears when playing or buffering', () => {
  assert.equal(
    shouldFlagBlockedPlayback({
      wantsPlay: true,
      lifecycleState: 'unstarted',
      elapsedMs: 1200,
    }),
    false
  );
  assert.equal(
    shouldFlagBlockedPlayback({
      wantsPlay: true,
      lifecycleState: 'unstarted',
      elapsedMs: 3600,
    }),
    true
  );
  assert.equal(
    shouldFlagBlockedPlayback({
      wantsPlay: true,
      lifecycleState: 'playing',
      elapsedMs: 5000,
    }),
    false
  );
  assert.equal(
    shouldFlagBlockedPlayback({
      wantsPlay: true,
      lifecycleState: 'buffering',
      elapsedMs: 5000,
    }),
    false
  );
  assert.equal(
    shouldFlagBlockedPlayback({
      wantsPlay: false,
      lifecycleState: 'unstarted',
      elapsedMs: 5000,
    }),
    false
  );
  assert.equal(
    shouldFlagBlockedPlayback({
      wantsPlay: true,
      lifecycleState: 'error',
      elapsedMs: 0,
    }),
    true
  );
});

test('describeYouTubeErrorCode provides clear human-readable fallback messages', () => {
  assert.ok(describeYouTubeErrorCode(150).includes('YouTube Music'));
  assert.ok(describeYouTubeErrorCode(5).includes('Tap'));
});
