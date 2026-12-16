package com.resic.music.data.remote

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.net.SocketTimeoutException
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import okhttp3.Interceptor
import okhttp3.Response
import okhttp3.logging.HttpLoggingInterceptor

enum class ApiProvider {
    AUDIUS,
    JAMENDO,
    YOUTUBE_MUSIC,
    LRCLIB
}

enum class CircuitState {
    CLOSED,
    OPEN,
    HALF_OPEN
}

enum class ProviderAvailability {
    HEALTHY,
    DEGRADED,
    COOLDOWN
}

enum class ApiProtectionErrorCode {
    RATE_LIMITED,
    CIRCUIT_OPEN,
    OFFLINE,
    UNAUTHORIZED,
    FORBIDDEN,
    NOT_FOUND,
    SERVER_ERROR,
    TIMEOUT,
    INSECURE_URL,
    CLIENT_ERROR,
    NETWORK_ERROR
}

class ApiProtectionException(
    val provider: ApiProvider,
    val code: ApiProtectionErrorCode,
    override val message: String,
    val httpStatus: Int? = null,
    val retryAfterMs: Long = 0L,
    val fromCooldown: Boolean = false
) : IOException(message)

data class ProviderPolicy(
    val minIntervalMs: Long,
    val windowMs: Long,
    val maxRequestsPerWindow: Int,
    val maxConcurrent: Int,
    val failureThreshold: Int,
    val rateLimitThreshold: Int = 3,
    val baseCooldownMs: Long,
    val maxCooldownMs: Long,
    val retryBaseMs: Long,
    val maxAutoRetries: Int = 3,
    val maxRetryAfterMs: Long = 30 * 60_000L
)

data class PersistedProviderState(
    val circuitState: CircuitState = CircuitState.CLOSED,
    val blockedUntilMs: Long = 0L,
    val lastSuccessAtMs: Long? = null,
    val last429AtMs: Long? = null,
    val consecutiveFailures: Int = 0,
    val consecutive429Count: Int = 0,
    val totalRequests: Int = 0,
    val successfulRequests: Int = 0,
    val failedRequests: Int = 0,
    val rateLimitedCount: Int = 0,
    val totalLatencyMs: Long = 0L,
    val latencySamples: Int = 0,
    val lastError: String? = null
)

data class ProviderHealthSnapshot(
    val provider: ApiProvider,
    val availability: ProviderAvailability,
    val circuitState: CircuitState,
    val lastSuccessAtMs: Long?,
    val last429AtMs: Long?,
    val blockedUntilMs: Long,
    val cooldownRemainingMs: Long,
    val consecutiveFailures: Int,
    val consecutive429Count: Int,
    val totalRequests: Int,
    val successfulRequests: Int,
    val failedRequests: Int,
    val rateLimitedCount: Int,
    val successRate: Double,
    val averageLatencyMs: Long,
    val lastError: String?
)

interface ProtectionStorage {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
    fun remove(key: String)
}

class InMemoryProtectionStorage : ProtectionStorage {
    private val map = ConcurrentHashMap<String, String>()
    override fun getString(key: String): String? = map[key]
    override fun putString(key: String, value: String) {
        map[key] = value
    }
    override fun remove(key: String) {
        map.remove(key)
    }
}

class SharedPreferencesProtectionStorage(
    context: Context,
    prefsName: String = "resic_api_protection_v1"
) : ProtectionStorage {
    private val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    override fun getString(key: String): String? = prefs.getString(key, null)
    override fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }
    override fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }
}

interface ProtectionClock {
    fun nowMs(): Long
    suspend fun sleepMs(ms: Long)
}

object SystemProtectionClock : ProtectionClock {
    override fun nowMs(): Long = System.currentTimeMillis()
    override suspend fun sleepMs(ms: Long) {
        if (ms > 0L) delay(ms)
    }
}

object ApiProtectionDefaults {
    const val IMMEDIATE_RETRY_AFTER_THRESHOLD_MS: Long = 10_000L

    val policies: Map<ApiProvider, ProviderPolicy> = mapOf(
        ApiProvider.AUDIUS to ProviderPolicy(
            minIntervalMs = 400L,
            windowMs = 60_000L,
            maxRequestsPerWindow = 45,
            maxConcurrent = 2,
            failureThreshold = 3,
            rateLimitThreshold = 3,
            baseCooldownMs = 60_000L,
            maxCooldownMs = 15 * 60_000L,
            retryBaseMs = 2_000L,
            maxAutoRetries = 3,
            maxRetryAfterMs = 30 * 60_000L
        ),
        ApiProvider.JAMENDO to ProviderPolicy(
            minIntervalMs = 500L,
            windowMs = 60_000L,
            maxRequestsPerWindow = 30,
            maxConcurrent = 2,
            failureThreshold = 3,
            rateLimitThreshold = 3,
            baseCooldownMs = 60_000L,
            maxCooldownMs = 15 * 60_000L,
            retryBaseMs = 2_000L,
            maxAutoRetries = 3,
            maxRetryAfterMs = 30 * 60_000L
        ),
        ApiProvider.YOUTUBE_MUSIC to ProviderPolicy(
            minIntervalMs = 750L,
            windowMs = 60_000L,
            maxRequestsPerWindow = 20,
            maxConcurrent = 2,
            failureThreshold = 3,
            rateLimitThreshold = 3,
            baseCooldownMs = 60_000L,
            maxCooldownMs = 15 * 60_000L,
            retryBaseMs = 2_000L,
            maxAutoRetries = 3,
            maxRetryAfterMs = 30 * 60_000L
        ),
        ApiProvider.LRCLIB to ProviderPolicy(
            minIntervalMs = 350L,
            windowMs = 60_000L,
            maxRequestsPerWindow = 40,
            maxConcurrent = 2,
            failureThreshold = 3,
            rateLimitThreshold = 3,
            baseCooldownMs = 30_000L,
            maxCooldownMs = 10 * 60_000L,
            retryBaseMs = 2_000L,
            maxAutoRetries = 3,
            maxRetryAfterMs = 15 * 60_000L
        )
    )
}

object ApiProtectionUtils {
    private val multiSpaceRegex = Regex("\\s+")
    private val secretParamRegex = Regex(
        "([?&](?:key|apiKey|client_id|client_secret|token|access_token|secret)=)[^&\\s]+",
        RegexOption.IGNORE_CASE
    )
    private val bearerRegex = Regex("(Bearer\\s+)[A-Za-z0-9._-]+", RegexOption.IGNORE_CASE)

    fun displayName(provider: ApiProvider): String = when (provider) {
        ApiProvider.AUDIUS -> "Audius"
        ApiProvider.JAMENDO -> "Jamendo"
        ApiProvider.YOUTUBE_MUSIC -> "YouTube Music"
        ApiProvider.LRCLIB -> "Lyrics service"
    }

    fun normalizeSearchKey(raw: String): String =
        raw.trim().lowercase(Locale.ROOT).replace(multiSpaceRegex, " ")

    fun sanitizeUrlForLogs(raw: String): String =
        raw.replace(secretParamRegex, "$1[REDACTED]")
            .replace(bearerRegex, "$1[REDACTED]")

    fun parseRetryAfterMs(
        headerValue: String?,
        nowMs: Long,
        maxRetryAfterMs: Long = 30 * 60_000L
    ): Long? {
        val trimmed = headerValue?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        trimmed.toDoubleOrNull()?.let { seconds ->
            if (!seconds.isFinite() || seconds < 0.0) return null
            return min(maxRetryAfterMs, maxOf(1_000L, (seconds * 1_000.0).roundToLong()))
        }
        return runCatching {
            val instant = ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
            val delta = instant.toEpochMilli() - nowMs
            min(maxRetryAfterMs, maxOf(1_000L, delta))
        }.getOrElse {
            runCatching {
                val instant = Instant.parse(trimmed)
                val delta = instant.toEpochMilli() - nowMs
                min(maxRetryAfterMs, maxOf(1_000L, delta))
            }.getOrNull()
        }
    }

    fun formatFriendlyCooldownMessage(provider: ApiProvider, retryAfterMs: Long): String {
        val label = displayName(provider)
        val secs = maxOf(1L, ceil(retryAfterMs / 1_000.0).toLong())
        return if (secs >= 60L) {
            val mins = ceil(secs / 60.0).toLong()
            "$label is temporarily busy due to rate limits. Resuming in about $mins min — local music and cached tracks remain playable."
        } else {
            "$label is cooling down due to rate limits. Resuming in ${secs}s — local music and cached tracks remain playable."
        }
    }

    fun formatFriendlyHttpErrorMessage(provider: ApiProvider, status: Int, detail: String? = null): String {
        val label = displayName(provider)
        return when (status) {
            400 -> "Invalid search request sent to $label. Try refining your keywords."
            401 -> "$label credentials were rejected (unauthorized). Verify API client configuration."
            403 -> {
                val quotaHit = detail != null && (
                    detail.contains("quota", ignoreCase = true) ||
                        detail.contains("rateLimit", ignoreCase = true) ||
                        detail.contains("dailyLimitExceeded", ignoreCase = true)
                    )
                if (quotaHit) {
                    "$label quota limit reached — switching to available providers and local library."
                } else {
                    "Access restricted by $label. This track may not be permitted for streaming."
                }
            }
            404 -> "Track or playlist could not be found on $label."
            429 -> "$label rate limit reached. Cooling down briefly while local music stays playable."
            500 -> "$label encountered a temporary server error. Please try again shortly."
            502 -> "$label gateway could not be reached right now (502). Switching providers."
            503 -> "$label service is temporarily overloaded (503). Please try again later."
            else -> if (!detail.isNullOrBlank()) {
                "$label could not complete the request (${sanitizeUrlForLogs(detail)})."
            } else {
                "$label could not complete the request."
            }
        }
    }
}

data class HttpCallResult<T>(
    val statusCode: Int,
    val body: T? = null,
    val retryAfterHeader: String? = null,
    val errorMessage: String? = null
)

private class ProviderGuard(
    val provider: ApiProvider,
    val policy: ProviderPolicy,
    private val storage: ProtectionStorage,
    private val gson: Gson,
    private val clock: ProtectionClock,
    private val randomDouble: () -> Double,
    private val isOnline: () -> Boolean
) {
    private val stateMutex = Mutex()
    private val rateMutex = Mutex()
    private val syncLock = Any()
    private val concurrencySemaphore = Semaphore(policy.maxConcurrent)
    private val requestTimestamps = ArrayDeque<Long>()
    private var lastRequestAtMs = 0L

    @Volatile
    private var halfOpenProbeInFlight = false

    @Volatile
    private var state: PersistedProviderState = loadState()

    private val healthState = MutableStateFlow(buildSnapshot(state, clock.nowMs()))
    val healthFlow: StateFlow<ProviderHealthSnapshot> = healthState.asStateFlow()

    private val singleFlightMutex = Mutex()
    private val inFlightCalls = HashMap<String, CompletableDeferred<Any?>>()

    private fun storageKey(): String = "resic_provider_state_v1_${provider.name}"

    private fun loadState(): PersistedProviderState {
        val raw = storage.getString(storageKey()) ?: return PersistedProviderState()
        val loaded = runCatching {
            gson.fromJson(raw, PersistedProviderState::class.java)
        }.getOrNull() ?: PersistedProviderState()
        return if (loaded.circuitState == CircuitState.HALF_OPEN) {
            val normalized = if (loaded.blockedUntilMs > clock.nowMs()) CircuitState.OPEN else CircuitState.CLOSED
            loaded.copy(circuitState = normalized)
        } else {
            loaded
        }
    }

    private fun persistStateLocked(next: PersistedProviderState) {
        state = next
        storage.putString(storageKey(), gson.toJson(next))
        healthState.value = buildSnapshot(next, clock.nowMs())
    }

    private fun buildSnapshot(s: PersistedProviderState, nowMs: Long): ProviderHealthSnapshot {
        val remaining = maxOf(0L, s.blockedUntilMs - nowMs)
        val effectiveCircuit = if (s.circuitState == CircuitState.OPEN && remaining == 0L) {
            CircuitState.HALF_OPEN
        } else {
            s.circuitState
        }
        val availability = when {
            remaining > 0L || effectiveCircuit == CircuitState.OPEN -> ProviderAvailability.COOLDOWN
            effectiveCircuit == CircuitState.HALF_OPEN || s.consecutiveFailures > 0 -> ProviderAvailability.DEGRADED
            else -> ProviderAvailability.HEALTHY
        }
        val successRate = if (s.totalRequests > 0) {
            (s.successfulRequests.toDouble() / s.totalRequests.toDouble())
        } else {
            1.0
        }
        val avgLatency = if (s.latencySamples > 0) {
            s.totalLatencyMs / s.latencySamples
        } else {
            0L
        }
        return ProviderHealthSnapshot(
            provider = provider,
            availability = availability,
            circuitState = effectiveCircuit,
            lastSuccessAtMs = s.lastSuccessAtMs,
            last429AtMs = s.last429AtMs,
            blockedUntilMs = s.blockedUntilMs,
            cooldownRemainingMs = remaining,
            consecutiveFailures = s.consecutiveFailures,
            consecutive429Count = s.consecutive429Count,
            totalRequests = s.totalRequests,
            successfulRequests = s.successfulRequests,
            failedRequests = s.failedRequests,
            rateLimitedCount = s.rateLimitedCount,
            successRate = successRate,
            averageLatencyMs = avgLatency,
            lastError = s.lastError
        )
    }

    fun getSnapshot(): ProviderHealthSnapshot = buildSnapshot(state, clock.nowMs())

    fun getCooldownRemainingMs(): Long = maxOf(0L, state.blockedUntilMs - clock.nowMs())

    fun reloadFromStorage() {
        synchronized(syncLock) {
            halfOpenProbeInFlight = false
            val loaded = loadState()
            state = loaded
            healthState.value = buildSnapshot(loaded, clock.nowMs())
        }
    }

    fun reset() {
        synchronized(syncLock) {
            halfOpenProbeInFlight = false
            requestTimestamps.clear()
            lastRequestAtMs = 0L
            storage.remove(storageKey())
            val empty = PersistedProviderState()
            state = empty
            healthState.value = buildSnapshot(empty, clock.nowMs())
        }
    }

    private fun jitterMultiplier(): Double {
        val bounded = randomDouble().coerceIn(0.0, 1.0)
        return 1.05 + bounded * 0.20
    }

    private suspend fun checkCircuitGate(): Boolean = stateMutex.withLock {
        synchronized(syncLock) {
            val now = clock.nowMs()
            val cur = state
            if (cur.blockedUntilMs > now) {
                val rem = cur.blockedUntilMs - now
                throw ApiProtectionException(
                    provider = provider,
                    code = ApiProtectionErrorCode.CIRCUIT_OPEN,
                    message = ApiProtectionUtils.formatFriendlyCooldownMessage(provider, rem),
                    retryAfterMs = rem,
                    fromCooldown = true
                )
            }
            if (cur.circuitState == CircuitState.OPEN) {
                persistStateLocked(cur.copy(circuitState = CircuitState.HALF_OPEN))
            }
            if (state.circuitState == CircuitState.HALF_OPEN) {
                if (halfOpenProbeInFlight) {
                    throw ApiProtectionException(
                        provider = provider,
                        code = ApiProtectionErrorCode.CIRCUIT_OPEN,
                        message = ApiProtectionUtils.formatFriendlyCooldownMessage(provider, 5_000L),
                        retryAfterMs = 5_000L,
                        fromCooldown = true
                    )
                }
                halfOpenProbeInFlight = true
                return@synchronized true
            }
            false
        }
    }

    fun assertAllowedSync(url: String) {
        if (!url.startsWith("https://", ignoreCase = true)) {
            throw ApiProtectionException(
                provider = provider,
                code = ApiProtectionErrorCode.INSECURE_URL,
                message = "Blocked insecure non-HTTPS request to ${ApiProtectionUtils.displayName(provider)}."
            )
        }
        if (!isOnline()) {
            throw ApiProtectionException(
                provider = provider,
                code = ApiProtectionErrorCode.OFFLINE,
                message = "You appear to be offline — local music and cached items remain playable."
            )
        }
        synchronized(syncLock) {
            val rem = maxOf(0L, state.blockedUntilMs - clock.nowMs())
            if (rem > 0L) {
                throw ApiProtectionException(
                    provider = provider,
                    code = ApiProtectionErrorCode.CIRCUIT_OPEN,
                    message = ApiProtectionUtils.formatFriendlyCooldownMessage(provider, rem),
                    retryAfterMs = rem,
                    fromCooldown = true
                )
            }
        }
    }

    private suspend fun acquireRateLimitSlot() {
        while (true) {
            val rem = getCooldownRemainingMs()
            if (rem > 0L) {
                throw ApiProtectionException(
                    provider = provider,
                    code = ApiProtectionErrorCode.CIRCUIT_OPEN,
                    message = ApiProtectionUtils.formatFriendlyCooldownMessage(provider, rem),
                    retryAfterMs = rem,
                    fromCooldown = true
                )
            }
            var waitMs = 0L
            rateMutex.withLock {
                val now = clock.nowMs()
                while (requestTimestamps.isNotEmpty() && now - requestTimestamps.first() >= policy.windowMs) {
                    requestTimestamps.removeFirst()
                }
                val sinceLast = now - lastRequestAtMs
                val intervalOk = lastRequestAtMs == 0L || sinceLast >= policy.minIntervalMs
                val windowOk = requestTimestamps.size < policy.maxRequestsPerWindow

                if (intervalOk && windowOk) {
                    lastRequestAtMs = now
                    requestTimestamps.addLast(now)
                    waitMs = 0L
                } else {
                    if (!intervalOk) {
                        waitMs = maxOf(waitMs, policy.minIntervalMs - sinceLast)
                    }
                    if (!windowOk && requestTimestamps.isNotEmpty()) {
                        waitMs = maxOf(waitMs, policy.windowMs - (now - requestTimestamps.first()) + 10L)
                    }
                    if (waitMs <= 0L) waitMs = 25L
                }
            }
            if (waitMs == 0L) return
            clock.sleepMs(waitMs)
        }
    }

    fun recordSuccess(latencyMs: Long) {
        synchronized(syncLock) {
            halfOpenProbeInFlight = false
            val cur = state
            persistStateLocked(
                cur.copy(
                    circuitState = CircuitState.CLOSED,
                    blockedUntilMs = 0L,
                    consecutiveFailures = 0,
                    consecutive429Count = 0,
                    lastSuccessAtMs = clock.nowMs(),
                    totalRequests = cur.totalRequests + 1,
                    successfulRequests = cur.successfulRequests + 1,
                    totalLatencyMs = cur.totalLatencyMs + maxOf(0L, latencyMs),
                    latencySamples = cur.latencySamples + 1,
                    lastError = null
                )
            )
        }
    }

    private fun recordTransient429(retryAfterHeader: String?, reason: String? = null): Pair<Long, Int> {
        synchronized(syncLock) {
            val now = clock.nowMs()
            val cur = state
            val next429Count = cur.consecutive429Count + 1
            val headerWait = ApiProtectionUtils.parseRetryAfterMs(
                retryAfterHeader,
                now,
                policy.maxRetryAfterMs
            ) ?: 0L
            val msg = if (!reason.isNullOrBlank()) {
                "${ApiProtectionUtils.formatFriendlyHttpErrorMessage(provider, 429)} ($reason)"
            } else {
                ApiProtectionUtils.formatFriendlyHttpErrorMessage(provider, 429)
            }
            persistStateLocked(
                cur.copy(
                    last429AtMs = now,
                    consecutiveFailures = cur.consecutiveFailures + 1,
                    consecutive429Count = next429Count,
                    totalRequests = cur.totalRequests + 1,
                    failedRequests = cur.failedRequests + 1,
                    rateLimitedCount = cur.rateLimitedCount + 1,
                    lastError = ApiProtectionUtils.sanitizeUrlForLogs(msg)
                )
            )
            return headerWait to next429Count
        }
    }

    private fun openCircuitFor429(retryAfterHeader: String?, reason: String? = null): ApiProtectionException {
        synchronized(syncLock) {
            halfOpenProbeInFlight = false
            val now = clock.nowMs()
            val cur = state
            val headerWait = ApiProtectionUtils.parseRetryAfterMs(
                retryAfterHeader,
                now,
                policy.maxRetryAfterMs
            )
            val overThreshold = maxOf(0, cur.consecutive429Count - policy.rateLimitThreshold)
            val exponent = min(4, overThreshold)
            val backoffWait = min(
                policy.maxCooldownMs,
                (policy.baseCooldownMs * 2.0.pow(exponent) * jitterMultiplier()).roundToLong()
            )
            val waitMs = headerWait ?: backoffWait
            val friendly = ApiProtectionUtils.formatFriendlyCooldownMessage(provider, waitMs)
            val errMsg = if (!reason.isNullOrBlank()) "$friendly ($reason)" else friendly

            persistStateLocked(
                cur.copy(
                    circuitState = CircuitState.OPEN,
                    blockedUntilMs = now + waitMs,
                    lastError = ApiProtectionUtils.sanitizeUrlForLogs(errMsg)
                )
            )

            return ApiProtectionException(
                provider = provider,
                code = ApiProtectionErrorCode.RATE_LIMITED,
                message = friendly,
                httpStatus = 429,
                retryAfterMs = waitMs,
                fromCooldown = false
            )
        }
    }

    fun recordRateLimit(retryAfterHeader: String?, reason: String? = null): ApiProtectionException {
        recordTransient429(retryAfterHeader, reason)
        return openCircuitFor429(retryAfterHeader, reason)
    }

    fun recordFailure(
        code: ApiProtectionErrorCode,
        httpStatus: Int? = null,
        message: String,
        openImmediately: Boolean = false,
        cooldownOverrideMs: Long? = null
    ): ApiProtectionException {
        synchronized(syncLock) {
            halfOpenProbeInFlight = false
            val now = clock.nowMs()
            val cur = state
            val nextFailures = cur.consecutiveFailures + 1
            val shouldOpen = openImmediately ||
                cur.circuitState == CircuitState.HALF_OPEN ||
                nextFailures >= policy.failureThreshold

            var waitMs = cooldownOverrideMs ?: 0L
            var nextCircuit = cur.circuitState
            var nextBlockedUntil = cur.blockedUntilMs

            if (shouldOpen) {
                val exp = min(4, maxOf(0, nextFailures - policy.failureThreshold))
                waitMs = cooldownOverrideMs ?: min(
                    policy.maxCooldownMs,
                    (policy.baseCooldownMs * 2.0.pow(exp) * jitterMultiplier()).roundToLong()
                )
                nextCircuit = CircuitState.OPEN
                nextBlockedUntil = now + waitMs
            }

            persistStateLocked(
                cur.copy(
                    circuitState = nextCircuit,
                    blockedUntilMs = nextBlockedUntil,
                    consecutiveFailures = nextFailures,
                    totalRequests = cur.totalRequests + 1,
                    failedRequests = cur.failedRequests + 1,
                    lastError = ApiProtectionUtils.sanitizeUrlForLogs(message)
                )
            )

            return ApiProtectionException(
                provider = provider,
                code = code,
                message = ApiProtectionUtils.sanitizeUrlForLogs(message),
                httpStatus = httpStatus,
                retryAfterMs = waitMs,
                fromCooldown = false
            )
        }
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun <T> runSingleFlight(
        flightKey: stringNotEmpty,
        block: suspend () -> T
    ): T {
        val (deferred, isOwner) = singleFlightMutex.withLock {
            val existing = inFlightCalls[flightKey]
            if (existing != null && !existing.isCancelled) {
                existing to false
            } else {
                val created = CompletableDeferred<Any?>()
                inFlightCalls[flightKey] = created
                created to true
            }
        }

        if (!isOwner) {
            return deferred.await() as T
        }

        return try {
            val result = block()
            deferred.complete(result)
            result
        } catch (t: Throwable) {
            deferred.completeExceptionally(t)
            throw t
        } finally {
            singleFlightMutex.withLock {
                if (inFlightCalls[flightKey] === deferred) {
                    inFlightCalls.remove(flightKey)
                }
            }
        }
    }

    suspend fun <T> execute(
        flightKey: String?,
        allow404AsNull: Boolean = false,
        block: suspend () -> HttpCallResult<T>
    ): T? {
        val runner: suspend () -> T? = {
            if (!isOnline()) {
                throw ApiProtectionException(
                    provider = provider,
                    code = ApiProtectionErrorCode.OFFLINE,
                    message = "You appear to be offline — local music and cached items remain playable."
                )
            }

            val isHalfOpenProbe = checkCircuitGate()
            var retryCount = 0

            while (true) {
                val startedAt = clock.nowMs()
                val result: HttpCallResult<T> = try {
                    concurrencySemaphore.withPermit {
                        acquireRateLimitSlot()
                        block()
                    }
                } catch (ce: CancellationException) {
                    if (isHalfOpenProbe) halfOpenProbeInFlight = false
                    throw ce
                } catch (ape: ApiProtectionException) {
                    throw ape
                } catch (ioe: IOException) {
                    if (!isOnline()) {
                        throw recordFailure(
                            code = ApiProtectionErrorCode.OFFLINE,
                            message = "Connection lost — local music and cached tracks stay playable."
                        )
                    }
                    if (!isHalfOpenProbe && retryCount < policy.maxAutoRetries) {
                        retryCount += 1
                        val waitMs = (policy.retryBaseMs * 2.0.pow(retryCount - 1) * jitterMultiplier()).roundToLong()
                        clock.sleepMs(waitMs)
                        continue
                    }
                    if (ioe is SocketTimeoutException) {
                        throw recordFailure(
                            code = ApiProtectionErrorCode.TIMEOUT,
                            message = "Connection to ${ApiProtectionUtils.displayName(provider)} timed out. Please try again."
                        )
                    }
                    throw recordFailure(
                        code = ApiProtectionErrorCode.NETWORK_ERROR,
                        message = ioe.message?.let { ApiProtectionUtils.sanitizeUrlForLogs(it) }
                            ?: "Unable to reach ${ApiProtectionUtils.displayName(provider)} right now."
                    )
                }

                val latencyMs = maxOf(0L, clock.nowMs() - startedAt)
                val status = result.statusCode

                if (status in 200..299) {
                    recordSuccess(latencyMs)
                    return@runner result.body
                }

                if (allow404AsNull && status == 404) {
                    recordSuccess(latencyMs)
                    return@runner null
                }

                val detail = ApiProtectionUtils.sanitizeUrlForLogs(result.errorMessage ?: "HTTP $status")

                if (status == 429) {
                    val (parsedWaitMs, consecutive429) = recordTransient429(result.retryAfterHeader, detail)
                    val shouldOpen = isHalfOpenProbe ||
                        parsedWaitMs >= ApiProtectionDefaults.IMMEDIATE_RETRY_AFTER_THRESHOLD_MS ||
                        consecutive429 >= policy.rateLimitThreshold ||
                        retryCount >= policy.maxAutoRetries

                    if (shouldOpen) {
                        throw openCircuitFor429(result.retryAfterHeader, detail)
                    }

                    retryCount += 1
                    val expWait = (policy.retryBaseMs * 2.0.pow(retryCount - 1) * jitterMultiplier()).roundToLong()
                    val waitMs = maxOf(parsedWaitMs, expWait)
                    clock.sleepMs(waitMs)
                    continue
                }

                if (status == 401) {
                    throw recordFailure(
                        code = ApiProtectionErrorCode.UNAUTHORIZED,
                        httpStatus = 401,
                        message = ApiProtectionUtils.formatFriendlyHttpErrorMessage(provider, 401, detail),
                        openImmediately = true,
                        cooldownOverrideMs = policy.baseCooldownMs
                    )
                }

                if (status == 403) {
                    val isQuota = detail.contains("quota", ignoreCase = true) ||
                        detail.contains("rateLimit", ignoreCase = true) ||
                        detail.contains("dailyLimitExceeded", ignoreCase = true)
                    throw recordFailure(
                        code = if (isQuota) ApiProtectionErrorCode.RATE_LIMITED else ApiProtectionErrorCode.FORBIDDEN,
                        httpStatus = 403,
                        message = ApiProtectionUtils.formatFriendlyHttpErrorMessage(provider, 403, detail),
                        openImmediately = true,
                        cooldownOverrideMs = if (isQuota) {
                            min(policy.maxCooldownMs, policy.baseCooldownMs * 3L)
                        } else {
                            policy.baseCooldownMs
                        }
                    )
                }

                if (status == 404) {
                    throw recordFailure(
                        code = ApiProtectionErrorCode.NOT_FOUND,
                        httpStatus = 404,
                        message = ApiProtectionUtils.formatFriendlyHttpErrorMessage(provider, 404, detail)
                    )
                }

                if (status in 500..599) {
                    if (!isHalfOpenProbe && retryCount < policy.maxAutoRetries) {
                        retryCount += 1
                        val headerWait = ApiProtectionUtils.parseRetryAfterMs(
                            result.retryAfterHeader,
                            clock.nowMs(),
                            policy.maxCooldownMs
                        )
                        val waitMs = headerWait ?: (policy.retryBaseMs * 2.0.pow(retryCount - 1) * jitterMultiplier()).roundToLong()
                        clock.sleepMs(waitMs)
                        continue
                    }
                    throw recordFailure(
                        code = ApiProtectionErrorCode.SERVER_ERROR,
                        httpStatus = status,
                        message = ApiProtectionUtils.formatFriendlyHttpErrorMessage(provider, status, detail)
                    )
                }

                throw recordFailure(
                    code = ApiProtectionErrorCode.CLIENT_ERROR,
                    httpStatus = status,
                    message = ApiProtectionUtils.formatFriendlyHttpErrorMessage(provider, status, detail)
                )
            }
        }

        return if (!flightKey.isNullOrBlank()) {
            runSingleFlight(flightKey, runner)
        } else {
            runner()
        }
    }
}

private typealias stringNotEmpty = String

class ApiProtectionCoordinator(
    private val storage: ProtectionStorage = InMemoryProtectionStorage(),
    private val gson: Gson = Gson(),
    private val clock: ProtectionClock = SystemProtectionClock,
    private val randomDouble: () -> Double = { Random.nextDouble() },
    private val isOnline: () -> Boolean = { true },
    customPolicies: Map<ApiProvider, ProviderPolicy> = emptyMap()
) {
    private val guards: Map<ApiProvider, ProviderGuard> = ApiProvider.entries.associateWith { provider ->
        val policy = customPolicies[provider] ?: ApiProtectionDefaults.policies.getValue(provider)
        ProviderGuard(
            provider = provider,
            policy = policy,
            storage = storage,
            gson = gson,
            clock = clock,
            randomDouble = randomDouble,
            isOnline = isOnline
        )
    }

    fun healthFlow(provider: ApiProvider): StateFlow<ProviderHealthSnapshot> =
        guards.getValue(provider).healthFlow

    fun getHealth(provider: ApiProvider): ProviderHealthSnapshot =
        guards.getValue(provider).getSnapshot()

    fun getCooldownRemainingMs(provider: ApiProvider): Long =
        guards.getValue(provider).getCooldownRemainingMs()

    fun reloadFromStorage() {
        guards.values.forEach { it.reloadFromStorage() }
    }

    fun resetAll() {
        guards.values.forEach { it.reset() }
    }

    suspend fun <T> runSingleFlight(
        provider: ApiProvider,
        flightKey: String,
        block: suspend () -> T
    ): T = guards.getValue(provider).runSingleFlight(flightKey, block)

    suspend fun <T> execute(
        provider: ApiProvider,
        flightKey: String?,
        allow404AsNull: Boolean = false,
        block: suspend () -> HttpCallResult<T>
    ): T? = guards.getValue(provider).execute(flightKey, allow404AsNull, block)

    fun assertAllowedSync(provider: ApiProvider, url: String) {
        guards.getValue(provider).assertAllowedSync(url)
    }

    fun recordRawHttpResponse(
        provider: ApiProvider,
        statusCode: Int,
        retryAfterHeader: String?,
        latencyMs: Long,
        errorMessage: String? = null
    ) {
        val guard = guards.getValue(provider)
        when {
            statusCode in 200..299 || statusCode == 404 -> guard.recordSuccess(latencyMs)
            statusCode == 429 -> guard.recordRateLimit(retryAfterHeader, errorMessage)
            statusCode == 401 -> guard.recordFailure(
                code = ApiProtectionErrorCode.UNAUTHORIZED,
                httpStatus = 401,
                message = errorMessage ?: "HTTP 401",
                openImmediately = true
            )
            statusCode == 403 -> guard.recordFailure(
                code = ApiProtectionErrorCode.FORBIDDEN,
                httpStatus = 403,
                message = errorMessage ?: "HTTP 403",
                openImmediately = true
            )
            statusCode in 500..599 -> guard.recordFailure(
                code = ApiProtectionErrorCode.SERVER_ERROR,
                httpStatus = statusCode,
                message = errorMessage ?: "HTTP $statusCode"
            )
        }
    }
}

class PersistentTtlCache<T>(
    private val storageKey: String,
    private val storage: ProtectionStorage,
    private val gson: Gson,
    private val clock: ProtectionClock,
    private val valueType: java.lang.reflect.Type,
    private val maxEntries: Int = 60
) {
    private data class CacheEnvelope(
        val jsonValue: String,
        val storedAtMs: Long,
        val expiresAtMs: Long,
        val staleUntilMs: Long
    )

    private val lock = Any()
    private val memory = LinkedHashMap<String, CacheEnvelope>()
    private var hydrated = false

    private fun hydrateLocked() {
        if (hydrated) return
        hydrated = true
        val raw = storage.getString(storageKey) ?: return
        val type = object : TypeToken<Map<String, CacheEnvelope>>() {}.type
        val parsed = runCatching { gson.fromJson<Map<String, CacheEnvelope>>(raw, type) }.getOrNull() ?: return
        val now = clock.nowMs()
        parsed.forEach { (k, v) ->
            if (v.staleUntilMs > now) {
                memory[k] = v
            }
        }
    }

    private fun persistLocked() {
        val now = clock.nowMs()
        val kept = memory.entries
            .filter { it.value.staleUntilMs > now }
            .sortedByDescending { it.value.storedAtMs }
            .take(maxEntries)
        memory.clear()
        kept.forEach { memory[it.key] = it.value }
        storage.putString(storageKey, gson.toJson(memory))
    }

    fun getFresh(key: String): T? = synchronized(lock) {
        hydrateLocked()
        val env = memory[key] ?: return null
        if (env.expiresAtMs > clock.nowMs()) {
            runCatching { gson.fromJson<T>(env.jsonValue, valueType) }.getOrNull()
        } else {
            null
        }
    }

    fun getStale(key: String): T? = synchronized(lock) {
        hydrateLocked()
        val env = memory[key] ?: return null
        if (env.staleUntilMs > clock.nowMs()) {
            runCatching { gson.fromJson<T>(env.jsonValue, valueType) }.getOrNull()
        } else {
            memory.remove(key)
            null
        }
    }

    fun put(key: String, value: T, ttlMs: Long, staleTtlMs: Long = ttlMs * 6L) = synchronized(lock) {
        hydrateLocked()
        val now = clock.nowMs()
        memory[key] = CacheEnvelope(
            jsonValue = gson.toJson(value),
            storedAtMs = now,
            expiresAtMs = now + ttlMs,
            staleUntilMs = now + maxOf(ttlMs, staleTtlMs)
        )
        persistLocked()
    }

    fun clear() = synchronized(lock) {
        memory.clear()
        hydrated = true
        storage.remove(storageKey)
    }
}

class ApiProtectionInterceptor(
    private val coordinator: ApiProtectionCoordinator
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val host = request.url.host.lowercase(Locale.ROOT)
        val provider = when {
            host == "api.audius.co" || host.contains("audius") -> ApiProvider.AUDIUS
            host.contains("jamendo.com") -> ApiProvider.JAMENDO
            host.contains("googleapis.com") -> ApiProvider.YOUTUBE_MUSIC
            host.contains("lrclib.net") -> ApiProvider.LRCLIB
            else -> null
        } ?: return chain.proceed(request)

        coordinator.assertAllowedSync(provider, request.url.toString())
        return chain.proceed(request)
    }
}

fun createSanitizedHttpLoggingInterceptor(): HttpLoggingInterceptor =
    HttpLoggingInterceptor { message ->
        Log.d("ReSicHttp", ApiProtectionUtils.sanitizeUrlForLogs(message))
    }.apply {
        level = HttpLoggingInterceptor.Level.BASIC
    }

@Singleton
class ApiProtectionManager @Inject constructor(
    @ApplicationContext private val context: Context,
    val gson: Gson
) {
    val storage: ProtectionStorage = SharedPreferencesProtectionStorage(context)

    val coordinator: ApiProtectionCoordinator = ApiProtectionCoordinator(
        storage = storage,
        gson = gson,
        clock = SystemProtectionClock,
        isOnline = { isNetworkConnected() }
    )

    private fun isNetworkConnected(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun <T> createCache(storageKey: String, valueType: java.lang.reflect.Type, maxEntries: Int = 60): PersistentTtlCache<T> =
        PersistentTtlCache(
            storageKey = storageKey,
            storage = storage,
            gson = gson,
            clock = SystemProtectionClock,
            valueType = valueType,
            maxEntries = maxEntries
        )
}
