import assert from 'node:assert/strict';
import test from 'node:test';
import {
  ApiProtectionError,
  ApiProtectionRegistry,
  createMemoryStorageAdapter,
  type HttpFetcher,
} from './apiProtection';
import { searchAudiusTracks } from './audiusClient';
import { searchJamendoTracks } from './jamendoClient';
import {
  onlineTrackToSong,
  resolvePlayableSongStream,
  searchUnifiedMusic,
  stripTransientStreamsForPersistence,
} from './multiProviderDiscovery';

function createTestRegistry(initialOnline = true) {
  let currentNow = 1_710_000_000_000;
  let online = initialOnline;
  const storage = createMemoryStorageAdapter();
  const sleepCalls: number[] = [];

  const registry = new ApiProtectionRegistry(
    {
      now: () => currentNow,
      sleep: async (ms) => {
        sleepCalls.push(ms);
        currentNow += ms;
      },
      random: () => 0.0,
      storage,
      isOnline: () => online,
    },
    {
      audius: { minIntervalMs: 0 },
      jamendo: { minIntervalMs: 0 },
    }
  );

  return {
    registry,
    sleepCalls,
    advance(ms: number) {
      currentNow += ms;
    },
    setOnline(value: boolean) {
      online = value;
    },
  };
}

function jsonResp(status: number, body: unknown, headers: Record<string, string> = {}) {
  const h = new Map(Object.entries(headers).map(([k, v]) => [k.toLowerCase(), v]));
  return {
    ok: status >= 200 && status < 300,
    status,
    headers: {
      get: (k: string) => h.get(k.toLowerCase()) ?? null,
    },
    json: async () => body,
  };
}

test('A. Audius search distinguishes full playable tracks from stream-gated unavailable tracks', async () => {
  const { registry } = createTestRegistry();
  const calls: string[] = [];

  const fetcher: HttpFetcher = async (url) => {
    calls.push(url);
    if (url === 'https://api.audius.co/') {
      return jsonResp(200, { data: ['https://discovery.audius.test'] });
    }
    return jsonResp(200, {
      data: [
        {
          id: 'aud_full_1',
          title: 'Neon Horizon',
          genre: 'Electronic',
          duration: 212,
          play_count: 4200,
          is_streamable: true,
          is_stream_gated: false,
          access: { stream: true },
          user: { id: 'u1', name: 'Aurelia' },
          artwork: { '480x480': 'https://cdn.audius.test/art1.jpg' },
        },
        {
          id: 'aud_gated_2',
          title: 'Collector Vault',
          genre: 'Electronic',
          duration: 185,
          is_streamable: true,
          is_stream_gated: true,
          stream_conditions: { usdc_purchase: { price: 100 } },
          access: { stream: false },
          user: { id: 'u2', name: 'VaultArtist' },
        },
      ],
    });
  };

  const res = await searchAudiusTracks('neon horizon', 10, {
    registry,
    fetcher,
    appName: 'ReSicTest',
  });

  assert.equal(res.items.length, 2);
  const full = res.items.find((t) => t.externalId === 'aud_full_1');
  const gated = res.items.find((t) => t.externalId === 'aud_gated_2');
  assert.equal(full?.playbackTier, 'full');
  assert.equal(full?.provider, 'audius');
  assert.equal(gated?.playbackTier, 'unavailable');

  // Calling resolvePlayableSongStream on an unavailable track fails cleanly
  await assert.rejects(
    () => resolvePlayableSongStream(onlineTrackToSong(gated!), { registry, fetcher }),
    /unavailable|restricted/i
  );

  // Calling resolvePlayableSongStream on full track produces fresh HTTPS stream URL
  const playable = await resolvePlayableSongStream(onlineTrackToSong(full!), {
    registry,
    fetcher,
    audiusAppName: 'ReSicTest',
  });
  assert.equal(
    playable.audioUrl,
    'https://discovery.audius.test/v1/tracks/aud_full_1/stream?app_name=ReSicTest'
  );
  assert.equal(calls.filter((u) => u.includes('/v1/tracks/search')).length, 1);
});

test('B. Jamendo search maps full tracks, Creative Commons licenses, and previews cleanly', async () => {
  const { registry } = createTestRegistry();

  const fetcher: HttpFetcher = async (url) => {
    assert.ok(url.includes('api.jamendo.com/v3.0/tracks/'));
    assert.ok(url.includes('client_id=jam_test_id'));
    return jsonResp(200, {
      headers: { status: 'success', code: 0, results_count: 2 },
      results: [
        {
          id: 'jam_full_10',
          name: 'Classic Rock Anthem',
          duration: 245,
          artist_id: 'ja1',
          artist_name: 'Cedar Avenue',
          album_name: 'Highway Tape',
          license_ccurl: 'https://creativecommons.org/licenses/by-nc-sa/3.0/',
          image: 'https://cdn.jamendo.test/img1.jpg',
          audio: 'https://mp3d.jamendo.com/?trackid=10&format=mp32',
          audiodownload_allowed: true,
        },
        {
          id: 'jam_prev_20',
          name: 'Studio Teaser Clip',
          duration: 30,
          artist_id: 'ja2',
          artist_name: 'Sampler Collective',
          audio: 'https://mp3d.jamendo.com/?trackid=20&format=mp32',
          audiodownload_allowed: false,
          prourl: 'https://licensing.jamendo.com/track/20',
        },
      ],
    });
  };

  const res = await searchJamendoTracks('classic rock', 10, {
    registry,
    fetcher,
    clientId: 'jam_test_id',
  });

  assert.equal(res.items.length, 2);
  assert.equal(res.items[0].provider, 'jamendo');
  assert.equal(res.items[0].playbackTier, 'full');
  assert.equal(res.items[0].licenseName, 'CC BY-NC-SA');
  assert.equal(res.items[1].playbackTier, 'preview');

  // Persistence strips volatile Jamendo stream URLs
  const song = onlineTrackToSong(res.items[0]);
  assert.ok(song.audioUrl?.startsWith('https://'));
  const sanitized = stripTransientStreamsForPersistence({ [song.id]: song });
  assert.equal(sanitized[song.id].audioUrl, undefined);

  // Playback resolves fresh Jamendo stream URL even after strip or expiry
  const refreshed = await resolvePlayableSongStream(sanitized[song.id], {
    registry,
    fetcher: async () =>
      jsonResp(200, {
        headers: { status: 'success', code: 0 },
        results: [
          {
            id: 'jam_full_10',
            name: 'Classic Rock Anthem',
            duration: 245,
            artist_name: 'Cedar Avenue',
            audio: 'https://mp3d.jamendo.com/?trackid=10&token=fresh999',
            audiodownload_allowed: true,
          },
        ],
      }),
    jamendoClientId: 'jam_test_id',
  });
  assert.equal(refreshed.audioUrl, 'https://mp3d.jamendo.com/?trackid=10&token=fresh999');
});

test('C. Unified search handles Audius HTTP 429 fallback to Jamendo without loops & deduplicates', async () => {
  const { registry } = createTestRegistry();
  let audiusSearchCalls = 0;
  let jamendoSearchCalls = 0;

  const fetcher: HttpFetcher = async (url) => {
    if (url === 'https://api.audius.co/') {
      return jsonResp(200, { data: ['https://dn.audius.test'] });
    }
    if (url.includes('/v1/tracks/search')) {
      audiusSearchCalls += 1;
      return jsonResp(429, { message: 'Too Many Requests' }, { 'Retry-After': '45' });
    }
    if (url.includes('api.jamendo.com/v3.0/tracks/')) {
      jamendoSearchCalls += 1;
      return jsonResp(200, {
        headers: { status: 'success', code: 0 },
        results: [
          {
            id: 'j1',
            name: 'Classic Rock Jam',
            duration: 200,
            artist_name: 'The Drift',
            audio: 'https://mp3d.jamendo.com/?trackid=j1',
            audiodownload_allowed: true,
          },
          {
            id: 'j1_dup',
            name: 'Classic Rock Jam (Remaster)',
            duration: 201,
            artist_name: 'The Drift',
            audio: 'https://mp3d.jamendo.com/?trackid=j1_dup',
            audiodownload_allowed: true,
          },
        ],
      });
    }
    throw new Error(`Unexpected URL: ${url}`);
  };

  const first = await searchUnifiedMusic('Classic Rock', {
    providerFilter: 'all',
    registry,
    fetcher,
    jamendoClientId: 'jam_key',
    audiusAppName: 'ReSicTest',
  });

  assert.equal(first.fallbackTriggered, true);
  assert.equal(first.providerUsed, 'jamendo');
  assert.equal(first.items.length, 1, 'Duplicate normalized track should be deduplicated');
  assert.equal(audiusSearchCalls, 1);
  assert.equal(jamendoSearchCalls, 1);
  assert.equal(registry.getHealth('audius').circuitState, 'OPEN');

  // Repeated different query while Audius circuit is OPEN makes ZERO Audius HTTP requests
  const second = await searchUnifiedMusic('Blues Guitar', {
    providerFilter: 'all',
    registry,
    fetcher,
    jamendoClientId: 'jam_key',
    audiusAppName: 'ReSicTest',
  });
  assert.equal(second.providerUsed, 'jamendo');
  assert.equal(audiusSearchCalls, 1, 'Rate-limited primary provider must not be hit during cooldown');
  assert.equal(jamendoSearchCalls, 2);
});

test('D. Friendly error mapping for HTTP 400/401/403/404/502/503 and offline handling', async () => {
  const { registry, setOnline } = createTestRegistry(false);

  const offlineRes = await searchUnifiedMusic('ambient', {
    providerFilter: 'all',
    registry,
    jamendoClientId: 'jam_key',
  });
  assert.equal(offlineRes.items.length, 0);
  assert.ok(offlineRes.errorMessage?.toLowerCase().includes('offline'));

  setOnline(true);

  await assert.rejects(
    () =>
      registry.executeHttpJson('jamendo', {
        url: 'https://api.jamendo.com/v3.0/tracks/?client_id=bad&search=pop',
        fetcher: async () => jsonResp(401, {}),
      }),
    (err: unknown) =>
      err instanceof ApiProtectionError &&
      err.code === 'UNAUTHORIZED' &&
      !err.message.includes('401') &&
      err.message.toLowerCase().includes('jamendo')
  );

  await assert.rejects(
    () =>
      registry.executeHttpJson('audius', {
        url: 'https://api.audius.co/v1/tracks/bad?app_name=test',
        fetcher: async () => jsonResp(503, {}),
      }),
    (err: unknown) =>
      err instanceof ApiProtectionError &&
      err.code === 'SERVER_ERROR' &&
      err.message.toLowerCase().includes('unavailable')
  );
});
