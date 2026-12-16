package com.resic.music

import com.google.gson.Gson
import com.resic.music.data.remote.ApiProtectionCoordinator
import com.resic.music.data.remote.ApiProtectionErrorCode
import com.resic.music.data.remote.ApiProtectionException
import com.resic.music.data.remote.ApiProtectionUtils
import com.resic.music.data.remote.ApiProvider
import com.resic.music.data.remote.CircuitState
import com.resic.music.data.remote.HttpCallResult
import com.resic.music.data.remote.InMemoryProtectionStorage
import com.resic.music.data.remote.PersistentTtlCache
import com.resic.music.data.remote.ProtectionClock
import com.resic.music.data.remote.ProviderPolicy
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiProtectionTest {

    private class FakeClock(var currentMs: Long = 1_700_000_000_000L) : ProtectionClock {
        override fun nowMs(): Long = currentMs
        override suspend fun sleepMs(ms: Long) {
            currentMs += ms
        }
        fun advance(ms: Long) {
            currentMs += ms
        }
    }

    @Test
    fun http429WithRetryAfterOpensCircuitAndBlocksAllRequestsDuringCooldown() = runBlocking {
        val clock = FakeClock()
        val storage = InMemoryProtectionStorage()
        val coordinator = ApiProtectionCoordinator(storage = storage, gson = Gson(), clock = clock)
        val calls = AtomicInteger(0)

        var caught: ApiProtectionException? = null
        try {
            coordinator.execute<String>(ApiProvider.YOUTUBE_MUSIC, flightKey = "search:pop") {
                calls.incrementAndGet()
                HttpCallResult(statusCode = 429, retryAfterHeader = "45", errorMessage = "Too Many Requests")
            }
        } catch (e: ApiProtectionException) {
            caught = e
        }

        assertNotNull(caught)
        assertEquals(ApiProtectionErrorCode.RATE_LIMITED, caught?.code)
        assertEquals(45_000L, caught?.retryAfterMs)
        assertEquals(CircuitState.OPEN, coordinator.getHealth(ApiProvider.YOUTUBE_MUSIC).circuitState)
        assertEquals(1, calls.get())

        // Another request during cooldown must fail locally with 0 HTTP calls
        var blocked: ApiProtectionException? = null
        try {
            coordinator.execute<String>(ApiProvider.YOUTUBE_MUSIC, flightKey = "search:lofi") {
                calls.incrementAndGet()
                HttpCallResult(statusCode = 200, body = "ok")
            }
        } catch (e: ApiProtectionException) {
            blocked = e
        }
        assertEquals(ApiProtectionErrorCode.CIRCUIT_OPEN, blocked?.code)
        assertEquals(1, calls.get())
    }

    @Test
    fun http429WithoutRetryAfterRetriesBackoffAndOpensOnThird429() = runBlocking {
        val clock = FakeClock()
        val storage = InMemoryProtectionStorage()
        val coordinator = ApiProtectionCoordinator(
            storage = storage,
            gson = Gson(),
            clock = clock,
            randomDouble = { 0.0 } // 1.05x deterministic jitter
        )
        val calls = AtomicInteger(0)

        runCatching {
            coordinator.execute<String>(ApiProvider.AUDIUS, null) {
                calls.incrementAndGet()
                HttpCallResult(statusCode = 429)
            }
        }
        assertEquals(3, calls.get())
        assertEquals(CircuitState.OPEN, coordinator.getHealth(ApiProvider.AUDIUS).circuitState)
        assertEquals(3, coordinator.getHealth(ApiProvider.AUDIUS).consecutive429Count)
        val firstWait = coordinator.getCooldownRemainingMs(ApiProvider.AUDIUS)
        assertEquals(63_000L, firstWait)

        clock.advance(firstWait + 1L)
        assertEquals(CircuitState.HALF_OPEN, coordinator.getHealth(ApiProvider.AUDIUS).circuitState)
        runCatching {
            coordinator.execute<String>(ApiProvider.AUDIUS, null) {
                calls.incrementAndGet()
                HttpCallResult(statusCode = 429)
            }
        }
        val secondWait = coordinator.getCooldownRemainingMs(ApiProvider.AUDIUS)
        assertEquals(126_000L, secondWait)
        assertEquals(4, calls.get())
        assertEquals(4, coordinator.getHealth(ApiProvider.AUDIUS).consecutive429Count)
    }

    @Test
    fun networkDisconnectAndHttp403AndHttp500PoliciesEnforced() = runBlocking {
        val clock = FakeClock()
        var online = false
        val storage = InMemoryProtectionStorage()
        val offlineCoord = ApiProtectionCoordinator(
            storage = storage,
            gson = Gson(),
            clock = clock,
            isOnline = { online }
        )

        val offlineCalls = AtomicInteger(0)
        var offlineErr: ApiProtectionException? = null
        try {
            offlineCoord.execute<String>(ApiProvider.YOUTUBE_MUSIC, null) {
                offlineCalls.incrementAndGet()
                HttpCallResult(200, "ok")
            }
        } catch (e: ApiProtectionException) {
            offlineErr = e
        }
        assertEquals(ApiProtectionErrorCode.OFFLINE, offlineErr?.code)
        assertEquals(0, offlineCalls.get())

        // HTTP 500 retries max 3 times (4 attempts total) then opens circuit at failureThreshold
        online = true
        val retryCoord = ApiProtectionCoordinator(
            storage = InMemoryProtectionStorage(),
            gson = Gson(),
            clock = clock,
            randomDouble = { 0.5 },
            customPolicies = mapOf(
                ApiProvider.YOUTUBE_MUSIC to ProviderPolicy(
                    minIntervalMs = 0L,
                    windowMs = 60_000L,
                    maxRequestsPerWindow = 20,
                    maxConcurrent = 2,
                    failureThreshold = 2,
                    baseCooldownMs = 60_000L,
                    maxCooldownMs = 300_000L,
                    retryBaseMs = 100L,
                    maxAutoRetries = 3
                )
            )
        )
        val serverCalls = AtomicInteger(0)
        var serverErr: ApiProtectionException? = null
        try {
            retryCoord.execute<String>(ApiProvider.YOUTUBE_MUSIC, null) {
                serverCalls.incrementAndGet()
                HttpCallResult(statusCode = 500, errorMessage = "Internal Error")
            }
        } catch (e: ApiProtectionException) {
            serverErr = e
        }
        assertEquals(ApiProtectionErrorCode.SERVER_ERROR, serverErr?.code)
        assertEquals(4, serverCalls.get())

        // HTTP 403 quota opens circuit immediately with 1 call
        val calls403 = AtomicInteger(0)
        var err403: ApiProtectionException? = null
        try {
            retryCoord.execute<String>(ApiProvider.LRCLIB, null) {
                calls403.incrementAndGet()
                HttpCallResult(statusCode = 403, errorMessage = "quota exceeded")
            }
        } catch (e: ApiProtectionException) {
            err403 = e
        }
        assertEquals(ApiProtectionErrorCode.RATE_LIMITED, err403?.code)
        assertEquals(1, calls403.get())
        assertEquals(CircuitState.OPEN, retryCoord.getHealth(ApiProvider.LRCLIB).circuitState)
    }

    @Test
    fun concurrentIdenticalSearchesCoalesceAndCachePreventsDuplicates() = runBlocking {
        val clock = FakeClock()
        val storage = InMemoryProtectionStorage()
        val coordinator = ApiProtectionCoordinator(
            storage = storage,
            gson = Gson(),
            clock = clock,
            customPolicies = mapOf(
                ApiProvider.YOUTUBE_MUSIC to ProviderPolicy(
                    minIntervalMs = 0L,
                    windowMs = 60_000L,
                    maxRequestsPerWindow = 20,
                    maxConcurrent = 2,
                    failureThreshold = 3,
                    baseCooldownMs = 60_000L,
                    maxCooldownMs = 300_000L,
                    retryBaseMs = 500L
                )
            )
        )
        val calls = AtomicInteger(0)

        val results = (1..5).map {
            async {
                coordinator.execute(ApiProvider.YOUTUBE_MUSIC, flightKey = "search:${ApiProtectionUtils.normalizeSearchKey("  Lo-Fi   Beats ")}") {
                    calls.incrementAndGet()
                    delay(20)
                    HttpCallResult(statusCode = 200, body = "hits")
                }
            }
        }.awaitAll()

        assertEquals(listOf("hits", "hits", "hits", "hits", "hits"), results)
        assertEquals(1, calls.get())

        // PersistentTtlCache fresh -> stale behavior
        val cache = PersistentTtlCache<String>("test_cache", storage, Gson(), clock, String::class.java)
        cache.put("lofi beats", "cached_ok", ttlMs = 1_000L, staleTtlMs = 10_000L)
        assertEquals("cached_ok", cache.getFresh("lofi beats"))
        clock.advance(2_000L)
        assertNull(cache.getFresh("lofi beats"))
        assertEquals("cached_ok", cache.getStale("lofi beats"))
    }

    @Test
    fun providerRecoveryHalfOpenToClosedAndPersistedCooldownAcrossRestart() = runBlocking {
        val clock = FakeClock()
        val sharedStorage = InMemoryProtectionStorage()
        val firstSession = ApiProtectionCoordinator(
            storage = sharedStorage,
            gson = Gson(),
            clock = clock
        )
        val calls = AtomicInteger(0)

        runCatching {
            firstSession.execute<String>(ApiProvider.YOUTUBE_MUSIC, null) {
                calls.incrementAndGet()
                HttpCallResult(statusCode = 429, retryAfterHeader = "30")
            }
        }
        assertEquals(1, calls.get())

        // Simulate app restart 10 seconds later with brand new coordinator instance reading sharedStorage
        clock.advance(10_000L)
        val restartedSession = ApiProtectionCoordinator(
            storage = sharedStorage,
            gson = Gson(),
            clock = clock
        )
        assertEquals(CircuitState.OPEN, restartedSession.getHealth(ApiProvider.YOUTUBE_MUSIC).circuitState)
        assertEquals(20_000L, restartedSession.getCooldownRemainingMs(ApiProvider.YOUTUBE_MUSIC))

        var blockedAfterRestart: ApiProtectionException? = null
        try {
            restartedSession.execute<String>(ApiProvider.YOUTUBE_MUSIC, null) {
                calls.incrementAndGet()
                HttpCallResult(statusCode = 200, body = "should_not_run")
            }
        } catch (e: ApiProtectionException) {
            blockedAfterRestart = e
        }
        assertEquals(ApiProtectionErrorCode.CIRCUIT_OPEN, blockedAfterRestart?.code)
        assertEquals(1, calls.get())

        // Advance past remaining 20s cooldown -> HALF_OPEN probe succeeds -> CLOSED
        clock.advance(21_000L)
        assertEquals(CircuitState.HALF_OPEN, restartedSession.getHealth(ApiProvider.YOUTUBE_MUSIC).circuitState)

        val recovered = restartedSession.execute<String>(ApiProvider.YOUTUBE_MUSIC, null) {
            calls.incrementAndGet()
            HttpCallResult(statusCode = 200, body = "recovered")
        }
        assertEquals("recovered", recovered)
        assertEquals(2, calls.get())
        assertEquals(CircuitState.CLOSED, restartedSession.getHealth(ApiProvider.YOUTUBE_MUSIC).circuitState)
        assertEquals(0L, restartedSession.getCooldownRemainingMs(ApiProvider.YOUTUBE_MUSIC))
    }

    @Test
    fun sanitizeUrlForLogsRedactsKeysAndRejectsNonHttps() {
        val cleaned = ApiProtectionUtils.sanitizeUrlForLogs(
            "https://www.googleapis.com/youtube/v3/search?q=opm&key=AIzaSecret999"
        )
        assertFalse(cleaned.contains("AIzaSecret999"))
        assertTrue(cleaned.contains("[REDACTED]"))

        val coordinator = ApiProtectionCoordinator()
        var insecureErr: ApiProtectionException? = null
        try {
            coordinator.assertAllowedSync(ApiProvider.YOUTUBE_MUSIC, "http://www.googleapis.com/youtube/v3/search")
        } catch (e: ApiProtectionException) {
            insecureErr = e
        }
        assertEquals(ApiProtectionErrorCode.INSECURE_URL, insecureErr?.code)
    }

    @Test
    fun ioExceptionRetriesUpTo3TimesThenFailsCleanly() = runBlocking {
        val clock = FakeClock()
        val coordinator = ApiProtectionCoordinator(
            clock = clock,
            randomDouble = { 0.0 },
            customPolicies = mapOf(
                ApiProvider.LRCLIB to ProviderPolicy(
                    minIntervalMs = 0L,
                    windowMs = 60_000L,
                    maxRequestsPerWindow = 40,
                    maxConcurrent = 2,
                    failureThreshold = 3,
                    baseCooldownMs = 30_000L,
                    maxCooldownMs = 300_000L,
                    retryBaseMs = 100L,
                    maxAutoRetries = 3
                )
            )
        )
        val attempts = AtomicInteger(0)
        var netErr: ApiProtectionException? = null
        try {
            coordinator.execute<String>(ApiProvider.LRCLIB, null) {
                attempts.incrementAndGet()
                throw IOException("socket timeout")
            }
        } catch (e: ApiProtectionException) {
            netErr = e
        }
        assertEquals(ApiProtectionErrorCode.NETWORK_ERROR, netErr?.code)
        assertEquals(4, attempts.get())
    }
}
