import assert from 'node:assert/strict';
import test from 'node:test';
import {
  ApiProtectionError,
  ApiProtectionRegistry,
  createMemoryStorageAdapter,
  normalizeQueryKey,
  parseRetryAfterMs,
  sanitizeUrlForLogs,
  type HttpFetcher,
} from './apiProtection';
import {
  fetchYouTubeMusicTracksPage,
  fetchPersonalizedOnlineRecommendations,
  YouTubeDiscoveryError,
} from './youtubeDiscovery';
import { fetchLyricsForSong } from './lyricsService';
import type { Song } from '../types/music';

function createFakeEnv(initialNow = 1_700_000_000_000) {
  let currentNow = initialNow;
  let online = true;
  const storage = createMemoryStorageAdapter();
  const sleepLog: number[] = [];

  const createRegistry = (
    randomVal = 0.5,
    policyOverrides: ConstructorParameters<typeof ApiProtectionRegistry>[1] = {}
  ) =>
    new ApiProtectionRegistry(
      {
        now: () => currentNow,
        sleep: async (ms, signal) => {
          if (signal?.aborted) {
            throw new DOMException('Aborted', 'AbortError');
          }
          sleepLog.push(ms);
          currentNow += ms;
        },
        random: () => randomVal,
        storage,
        isOnline: () => online,
      },
      policyOverrides
    );

  return {
    get now() {
      return currentNow;
    },
    advance(ms: number) {
      currentNow += ms;
    },
    setOnline(value: boolean) {
      online = value;
    },
    storage,
    sleepLog,
    createRegistry,
  };
}

function makeJsonResponse(
  status: number,
  body: unknown,
  headers: Record<string, string> = {}
) {
  const normalizedHeaders = new Map(
    Object.entries(headers).map(([k, v]) => [k.toLowerCase(), v])
  );
  return {
    ok: status >= 200 && status < 300,
    status,
    headers: {
      get: (name: string) => normalizedHeaders.get(name.toLowerCase()) ?? null,
    },
    json: async () => body,
  };
}

const sampleSong: Song = {
  id: 'yt-api-abc123',
  title: 'Arthur Nery - TAKE ALL THE LOVE (Official Audio)',
  artist: 'Arthur Nery - Topic',
  album: 'YouTube Music',
  genre: 'YouTube Music',
  duration: 214,
  artwork: 'https://example.com/art.jpg',
  sourceKind: 'youtube-music',
  youtubeVideoId: 'abc123',
  format: 'YT Music',
  addedAt: 1_700_000_000_000,
  isLocal: false,
};

test('1. HTTP 429 with numeric and HTTP-date Retry-After halts further requests during cooldown', async () => {
  const env = createFakeEnv(1_700_000_000_000);
  const registry = env.createRegistry();
  let networkCalls = 0;

  const fetcher: HttpFetcher = async () => {
    networkCalls += 1;
    return makeJsonResponse(429, { error: { message: 'Too Many Requests' } }, { 'Retry-After': '45' });
  };

  await assert.rejects(
    () =>
      registry.executeHttpJson('youtube_music', {
        url: 'https://www.googleapis.com/youtube/v3/search?q=pop',
        fetcher,
      }),
    (err: unknown) =>
      err instanceof ApiProtectionError &&
      err.code === 'RATE_LIMITED' &&
      err.status === 429 &&
      err.retryAfterMs === 45_000
  );

  assert.equal(networkCalls, 1);
  assert.equal(registry.getHealth('youtube_music').circuitState, 'OPEN');
  assert.equal(registry.getCooldownRemainingMs('youtube_music'), 45_000);

  // Subsequent request from another screen must be blocked WITHOUT calling fetcher
  await assert.rejects(
    () =>
      fetchYouTubeMusicTracksPage('lofi beats', 'songs', 10, {
        registry,
        fetcher,
        apiKey: 'AIzaTestKey',
      }),
    (err: unknown) => err instanceof YouTubeDiscoveryError && err.code === 'QUOTA_OR_BLOCKED'
  );
  assert.equal(networkCalls, 1, 'Zero outbound requests allowed while cooldown is active');

  // Verify HTTP-date Retry-After parsing as well
  const parsedDateMs = parseRetryAfterMs('Tue, 14 Nov 2023 22:14:10 GMT', Date.parse('Tue, 14 Nov 2023 22:13:20 GMT'));
  assert.equal(parsedDateMs, 50_000);
});

test('2. HTTP 429 without Retry-After retries with 2s/4s exponential backoff + random jitter and opens on 3rd 429', async () => {
  const envLow = createFakeEnv();
  const regLow = envLow.createRegistry(0.0, {
    youtube_music: { minIntervalMs: 0 },
  }); // 1.05x jitter
  let lowCalls = 0;
  const fetcher429Low: HttpFetcher = async () => {
    lowCalls += 1;
    return makeJsonResponse(429, {});
  };

  await assert.rejects(
    () =>
      regLow.executeHttpJson('youtube_music', {
        url: 'https://www.googleapis.com/youtube/v3/search?q=jazz',
        fetcher: fetcher429Low,
      }),
    (err: unknown) => err instanceof ApiProtectionError && err.code === 'RATE_LIMITED'
  );
  assert.equal(lowCalls, 3);
  assert.deepEqual(envLow.sleepLog, [2100, 4200]);
  assert.equal(regLow.getHealth('youtube_music').circuitState, 'OPEN');
  const lowCooldown = regLow.getCooldownRemainingMs('youtube_music');
  assert.equal(lowCooldown, Math.round(60_000 * 1.05));

  const envHigh = createFakeEnv();
  const regHigh = envHigh.createRegistry(1.0, {
    youtube_music: { minIntervalMs: 0 },
  }); // 1.25x jitter
  await assert.rejects(() =>
    regHigh.executeHttpJson('youtube_music', {
      url: 'https://www.googleapis.com/youtube/v3/search?q=jazz',
      fetcher: async () => makeJsonResponse(429, {}),
    })
  );
  assert.deepEqual(envHigh.sleepLog, [2500, 5000]);
  const highCooldown = regHigh.getCooldownRemainingMs('youtube_music');
  assert.equal(highCooldown, Math.round(60_000 * 1.25));
  assert.ok(highCooldown > lowCooldown);
});

test('3. Repeated HTTP 429 responses escalate cooldown cleanly and recover after HALF_OPEN probe', async () => {
  const env = createFakeEnv();
  const registry = env.createRegistry(0.0, {
    audius: { minIntervalMs: 0 },
  });
  let calls = 0;

  const fetcher429: HttpFetcher = async () => {
    calls += 1;
    return makeJsonResponse(429, {});
  };

  await assert.rejects(() =>
    registry.executeHttpJson('audius', {
      url: 'https://api.audius.co/v1/tracks/search?query=rock',
      fetcher: fetcher429,
    })
  );
  assert.equal(calls, 3);
  assert.equal(registry.getHealth('audius').consecutive429Count, 3);
  const firstCooldown = registry.getCooldownRemainingMs('audius');
  assert.equal(firstCooldown, 63_000);

  // Advance just past first cooldown so HALF_OPEN single probe runs and gets another 429
  env.advance(firstCooldown + 1);
  assert.equal(registry.getHealth('audius').circuitState, 'HALF_OPEN');
  await assert.rejects(() =>
    registry.executeHttpJson('audius', {
      url: 'https://api.audius.co/v1/tracks/search?query=rock',
      fetcher: fetcher429,
    })
  );
  assert.equal(calls, 4);
  const secondCooldown = registry.getCooldownRemainingMs('audius');
  assert.equal(secondCooldown, 126_000);
  assert.equal(registry.getHealth('audius').consecutive429Count, 4);
});

test('4. Network disconnection preserves cached fallback and skips outbound calls', async () => {
  const env = createFakeEnv();
  const registry = env.createRegistry();
  let calls = 0;

  const onlineFetcher: HttpFetcher = async (url) => {
    calls += 1;
    if (url.includes('/youtube/v3/search')) {
      return makeJsonResponse(200, {
        items: [{ id: { videoId: 'vid1' }, snippet: { title: 'Track 1', channelTitle: 'Artist 1' } }],
      });
    }
    return makeJsonResponse(200, {
      items: [{ id: 'vid1', snippet: { title: 'Track 1', channelTitle: 'Artist 1' }, contentDetails: { duration: 'PT3M10S' } }],
    });
  };

  // Warm cache while online
  const initial = await fetchYouTubeMusicTracksPage('ambient', 'songs', 10, {
    registry,
    fetcher: onlineFetcher,
    apiKey: 'AIzaTest',
  });
  assert.equal(initial.items.length, 1);
  assert.equal(calls, 2);

  // Expire fresh TTL (20m) but stay within stale window (24h), then go offline
  env.advance(25 * 60_000);
  env.setOnline(false);

  const fallback = await fetchYouTubeMusicTracksPage('ambient', 'songs', 10, {
    registry,
    fetcher: onlineFetcher,
    apiKey: 'AIzaTest',
  });
  assert.equal(fallback.fromCache, true);
  assert.equal(fallback.staleFallback, true);
  assert.equal(fallback.items[0].videoId, 'vid1');
  assert.equal(calls, 2, 'Offline stale fallback must not hit network');

  // Uncached query while offline throws OFFLINE without calling fetcher
  await assert.rejects(
    () =>
      fetchYouTubeMusicTracksPage('never searched', 'songs', 10, {
        registry,
        fetcher: onlineFetcher,
        apiKey: 'AIzaTest',
      }),
    (err: unknown) => err instanceof YouTubeDiscoveryError && err.code === 'OFFLINE'
  );
  assert.equal(calls, 2);
});

test('5. HTTP 403 quota/forbidden opens circuit immediately without retry storm', async () => {
  const env = createFakeEnv();
  const registry = env.createRegistry(0.0);
  let calls = 0;

  const fetcher403: HttpFetcher = async () => {
    calls += 1;
    return makeJsonResponse(403, { error: { message: 'The request cannot be completed because you have exceeded your quota.' } });
  };

  await assert.rejects(
    () =>
      registry.executeHttpJson('youtube_music', {
        url: 'https://www.googleapis.com/youtube/v3/search?q=synth',
        fetcher: fetcher403,
      }),
    (err: unknown) => err instanceof ApiProtectionError && err.code === 'RATE_LIMITED' && err.status === 403
  );
  assert.equal(calls, 1);
  assert.equal(registry.getHealth('youtube_music').circuitState, 'OPEN');
  assert.ok(registry.getCooldownRemainingMs('youtube_music') >= 180_000);

  // Second attempt must be blocked locally
  await assert.rejects(() =>
    registry.executeHttpJson('youtube_music', {
      url: 'https://www.googleapis.com/youtube/v3/search?q=synth2',
      fetcher: fetcher403,
    })
  );
  assert.equal(calls, 1);
});

test('6. HTTP 500 retries at most 3 times with backoff+jitter and opens circuit after threshold', async () => {
  const env = createFakeEnv();
  const registry = env.createRegistry(0.5, {
    youtube_music: { failureThreshold: 2, minIntervalMs: 10 },
  });
  let calls = 0;

  const fetcher500: HttpFetcher = async () => {
    calls += 1;
    return makeJsonResponse(500, { error: { message: 'Internal Server Error' } });
  };

  // First call: 1 initial + 3 auto retries = 4 HTTP calls, then SERVER_ERROR
  await assert.rejects(
    () =>
      registry.executeHttpJson('youtube_music', {
        url: 'https://www.googleapis.com/youtube/v3/search?q=house',
        fetcher: fetcher500,
      }),
    (err: unknown) => err instanceof ApiProtectionError && err.code === 'SERVER_ERROR' && err.status === 500
  );
  assert.equal(calls, 4, '1 initial attempt + max 3 automatic retries = 4 calls');
  assert.equal(registry.getHealth('youtube_music').consecutiveFailures, 1);

  // Second call hits failureThreshold (2) -> opens circuit
  await assert.rejects(() =>
    registry.executeHttpJson('youtube_music', {
      url: 'https://www.googleapis.com/youtube/v3/search?q=house2',
      fetcher: fetcher500,
    })
  );
  assert.equal(registry.getHealth('youtube_music').circuitState, 'OPEN');
});

test('7. Rapid duplicate normalized searches and video metadata cache deduplicate requests', async () => {
  const env = createFakeEnv();
  const registry = env.createRegistry(0.5, { youtube_music: { minIntervalMs: 10 } });
  let searchCalls = 0;
  let detailCalls = 0;

  const fetcher: HttpFetcher = async (url) => {
    if (url.includes('/youtube/v3/search')) {
      searchCalls += 1;
      return makeJsonResponse(200, {
        nextPageToken: 'PAGE_2',
        items: [{ id: { videoId: 'vid99' }, snippet: { title: 'Arthur Nery Song', channelTitle: 'Arthur Nery - Topic' } }],
      });
    }
    detailCalls += 1;
    return makeJsonResponse(200, {
      items: [{ id: 'vid99', snippet: { title: 'Arthur Nery Song', channelTitle: 'Arthur Nery - Topic' }, contentDetails: { duration: 'PT4M00S' } }],
    });
  };

  assert.equal(normalizeQueryKey('  Arthur   Nery  '), 'arthur nery');

  const first = await fetchYouTubeMusicTracksPage('  Arthur Nery ', 'songs', 15, {
    registry,
    fetcher,
    apiKey: 'AIzaTest',
  });
  assert.equal(first.fromCache, false);
  assert.equal(searchCalls, 1);
  assert.equal(detailCalls, 1);

  // Equivalent normalized query hits fresh cache with 0 network calls
  const second = await fetchYouTubeMusicTracksPage('arthur   nery', 'songs', 15, {
    registry,
    fetcher,
    apiKey: 'AIzaTest',
  });
  assert.equal(second.fromCache, true);
  assert.equal(searchCalls, 1);
  assert.equal(detailCalls, 1);

  // Different mode returning the same videoId reuses video metadata cache -> skips /videos call!
  await fetchYouTubeMusicTracksPage('arthur nery', 'all', 15, {
    registry,
    fetcher,
    apiKey: 'AIzaTest',
  });
  assert.equal(searchCalls, 2);
  assert.equal(detailCalls, 1, 'Cached video metadata should eliminate redundant /videos request');
});

test('8. Multiple concurrent identical searches coalesce via single-flight and survive single caller abort', async () => {
  const env = createFakeEnv();
  const registry = env.createRegistry(0.5, { youtube_music: { minIntervalMs: 0 } });
  let searchCalls = 0;
  let detailCalls = 0;

  const fetcher: HttpFetcher = async (url) => {
    await new Promise((r) => setTimeout(r, 15));
    if (url.includes('/youtube/v3/search')) {
      searchCalls += 1;
      return makeJsonResponse(200, {
        items: [{ id: { videoId: 'sf1' }, snippet: { title: 'Single Flight Hit', channelTitle: 'Artist' } }],
      });
    }
    detailCalls += 1;
    return makeJsonResponse(200, {
      items: [{ id: 'sf1', snippet: { title: 'Single Flight Hit', channelTitle: 'Artist' }, contentDetails: { duration: 'PT2M50S' } }],
    });
  };

  const caller1Abort = new AbortController();
  const p1 = fetchYouTubeMusicTracksPage('single flight', 'songs', 10, {
    registry,
    fetcher,
    apiKey: 'AIzaTest',
    signal: caller1Abort.signal,
  });
  const p2 = fetchYouTubeMusicTracksPage('  SINGLE  FLIGHT ', 'songs', 10, {
    registry,
    fetcher,
    apiKey: 'AIzaTest',
  });
  const p3 = fetchYouTubeMusicTracksPage('single flight', 'songs', 10, {
    registry,
    fetcher,
    apiKey: 'AIzaTest',
  });

  // Abort caller 1 while caller 2 & 3 remain subscribed
  caller1Abort.abort();
  await assert.rejects(() => p1, (e: unknown) => e instanceof DOMException && e.name === 'AbortError');

  const [r2, r3] = await Promise.all([p2, p3]);
  assert.equal(r2.items.length, 1);
  assert.equal(r3.items[0].videoId, 'sf1');
  assert.equal(searchCalls, 1, 'Concurrent identical searches must coalesce into 1 search API call');
  assert.equal(detailCalls, 1);
});

test('9. Cache hits & TTL expiration and provider isolation (youtube_music vs lrclib)', async () => {
  const env = createFakeEnv();
  const registry = env.createRegistry(0.0, {
    youtube_music: { minIntervalMs: 0 },
    lrclib: { minIntervalMs: 0 },
  });
  let ytCalls = 0;
  let lrcCalls = 0;

  const ytFetcher: HttpFetcher = async () => {
    ytCalls += 1;
    return makeJsonResponse(429, {}, { 'Retry-After': '30' });
  };

  const lrcFetcher: HttpFetcher = async (url) => {
    lrcCalls += 1;
    if (url.includes('/api/get')) {
      return makeJsonResponse(200, {
        trackName: 'TAKE ALL THE LOVE',
        artistName: 'Arthur Nery',
        syncedLyrics: '[00:05.00]We could take all the love',
      });
    }
    return makeJsonResponse(200, []);
  };

  // Trigger 429 on youtube_music
  await assert.rejects(() =>
    fetchYouTubeMusicTracksPage('opm', 'songs', 10, {
      registry,
      fetcher: ytFetcher,
      apiKey: 'AIzaTest',
    })
  );
  assert.equal(registry.getHealth('youtube_music').availability, 'cooldown');
  assert.equal(registry.getHealth('lrclib').availability, 'healthy');

  // lrclib continues working independently and caches result
  const lyrics1 = await fetchLyricsForSong(sampleSong, { registry, fetcher: lrcFetcher });
  assert.equal(lyrics1.source, 'lrclib');
  assert.equal(lyrics1.syncedLines.length, 1);
  assert.equal(lrcCalls, 1);

  const lyrics2 = await fetchLyricsForSong(sampleSong, { registry, fetcher: lrcFetcher });
  assert.equal(lyrics2.syncedLines.length, 1);
  assert.equal(lrcCalls, 1, 'Lyrics cache hit must avoid duplicate LRCLIB call');
  assert.equal(ytCalls, 1);
});

test('10. Provider recovery OPEN -> HALF_OPEN (single probe) -> CLOSED after cooldown expires', async () => {
  const env = createFakeEnv();
  const registry = env.createRegistry(0.0, {
    youtube_music: { minIntervalMs: 0 },
  });
  let shouldReturn429 = true;
  let calls = 0;

  const fetcher: HttpFetcher = async () => {
    calls += 1;
    if (shouldReturn429) {
      return makeJsonResponse(429, {}, { 'Retry-After': '20' });
    }
    return makeJsonResponse(200, { items: [{ id: { videoId: 'rec1' }, snippet: { title: 'Recovered', channelTitle: 'Artist' } }] });
  };

  await assert.rejects(() =>
    registry.executeHttpJson('youtube_music', {
      url: 'https://www.googleapis.com/youtube/v3/search?q=recover',
      fetcher,
    })
  );
  assert.equal(registry.getHealth('youtube_music').circuitState, 'OPEN');

  // Advance past 20s cooldown -> health transitions to HALF_OPEN
  env.advance(20_500);
  assert.equal(registry.getHealth('youtube_music').circuitState, 'HALF_OPEN');

  shouldReturn429 = false;
  const ok = await registry.executeHttpJson<{ items: unknown[] }>('youtube_music', {
    url: 'https://www.googleapis.com/youtube/v3/search?q=recover',
    fetcher,
  });
  assert.equal(ok?.items.length, 1);
  assert.equal(calls, 2);

  const snap = registry.getHealth('youtube_music');
  assert.equal(snap.circuitState, 'CLOSED');
  assert.equal(snap.availability, 'healthy');
  assert.equal(snap.consecutiveFailures, 0);
  assert.equal(snap.consecutive429Count, 0);
  assert.equal(snap.cooldownRemainingMs, 0);
});

test('11. App restart during active cooldown preserves cooldown state and sends zero requests', async () => {
  const env = createFakeEnv(1_700_000_000_000);
  const registryBeforeRestart = env.createRegistry(0.0);
  let calls = 0;

  const fetcher: HttpFetcher = async () => {
    calls += 1;
    return makeJsonResponse(429, {}, { 'Retry-After': '120' });
  };

  await assert.rejects(() =>
    fetchYouTubeMusicTracksPage('chill', 'songs', 10, {
      registry: registryBeforeRestart,
      fetcher,
      apiKey: 'AIzaTest',
    })
  );
  assert.equal(calls, 1);

  // Simulate app restart 30 seconds later with a brand new registry instance using same storage
  env.advance(30_000);
  const registryAfterRestart = env.createRegistry(0.0);
  assert.equal(registryAfterRestart.getHealth('youtube_music').circuitState, 'OPEN');
  assert.equal(registryAfterRestart.getCooldownRemainingMs('youtube_music'), 90_000);

  // Personalized Home recommendations and Search must both respect persisted cooldown with ZERO requests
  await assert.rejects(
    () =>
      fetchPersonalizedOnlineRecommendations({
        recentSongs: [sampleSong],
        searchHistory: [],
        registry: registryAfterRestart,
        fetcher,
        apiKey: 'AIzaTest',
      }),
    (err: unknown) => err instanceof YouTubeDiscoveryError && err.code === 'QUOTA_OR_BLOCKED'
  );
  assert.equal(calls, 1, 'Restarted app must not send any request during persisted cooldown');
});

test('12. Security & compliance: HTTPS-only guard and API key log sanitization', async () => {
  const env = createFakeEnv();
  const registry = env.createRegistry();

  await assert.rejects(
    () =>
      registry.executeHttpJson('youtube_music', {
        url: 'http://www.googleapis.com/youtube/v3/search?q=test',
      }),
    (err: unknown) => err instanceof ApiProtectionError && err.code === 'INSECURE_URL'
  );

  const sanitized = sanitizeUrlForLogs(
    'GET https://www.googleapis.com/youtube/v3/search?q=pop&key=AIzaSuperSecret123 Authorization: Bearer tok_abc'
  );
  assert.ok(!sanitized.includes('AIzaSuperSecret123'));
  assert.ok(!sanitized.includes('tok_abc'));
  assert.ok(sanitized.includes('[REDACTED]'));
});
