export type ProviderId = 'audius' | 'jamendo' | 'youtube_music' | 'lrclib';

export type CircuitState = 'CLOSED' | 'OPEN' | 'HALF_OPEN';

export type ProviderAvailability = 'healthy' | 'degraded' | 'cooldown';

export interface ProviderPolicy {
  minIntervalMs: number;
  windowMs: number;
  maxRequestsPerWindow: number;
  maxConcurrent: number;
  failureThreshold: number;
  rateLimitThreshold: number;
  baseCooldownMs: number;
  maxCooldownMs: number;
  retryBaseMs: number;
  maxAutoRetries: number;
  maxRetryAfterMs: number;
  requestTimeoutMs?: number;
}

export interface ProviderHealthSnapshot {
  provider: ProviderId;
  availability: ProviderAvailability;
  circuitState: CircuitState;
  lastSuccessAt: number | null;
  last429At: number | null;
  blockedUntil: number;
  cooldownRemainingMs: number;
  consecutiveFailures: number;
  consecutive429Count: number;
  totalRequests: number;
  successfulRequests: number;
  failedRequests: number;
  rateLimitedCount: number;
  successRate: number;
  averageLatencyMs: number;
  lastError: string | null;
}

export interface PersistedProviderState {
  circuitState: CircuitState;
  blockedUntil: number;
  lastSuccessAt: number | null;
  last429At: number | null;
  consecutiveFailures: number;
  consecutive429Count: number;
  totalRequests: number;
  successfulRequests: number;
  failedRequests: number;
  rateLimitedCount: number;
  totalLatencyMs: number;
  latencySamples: number;
  lastError: string | null;
}

export interface StorageAdapter {
  getItem(key: string): string | null;
  setItem(key: string, value: string): void;
  removeItem(key: string): void;
}

export interface ProtectionDependencies {
  now?: () => number;
  sleep?: (ms: number, signal?: AbortSignal) => Promise<void>;
  random?: () => number;
  storage?: StorageAdapter;
  isOnline?: () => boolean;
}

export type ProtectionErrorCode =
  | 'RATE_LIMITED'
  | 'CIRCUIT_OPEN'
  | 'OFFLINE'
  | 'UNAUTHORIZED'
  | 'FORBIDDEN'
  | 'NOT_FOUND'
  | 'SERVER_ERROR'
  | 'TIMEOUT'
  | 'INSECURE_URL'
  | 'CLIENT_ERROR'
  | 'NETWORK_ERROR';

export class ApiProtectionError extends Error {
  readonly provider: ProviderId;
  readonly code: ProtectionErrorCode;
  readonly status?: number;
  readonly retryAfterMs: number;
  readonly fromCooldown: boolean;

  constructor(params: {
    provider: ProviderId;
    code: ProtectionErrorCode;
    message: string;
    status?: number;
    retryAfterMs?: number;
    fromCooldown?: boolean;
  }) {
    super(params.message);
    this.name = 'ApiProtectionError';
    this.provider = params.provider;
    this.code = params.code;
    this.status = params.status;
    this.retryAfterMs = Math.max(0, params.retryAfterMs ?? 0);
    this.fromCooldown = Boolean(params.fromCooldown);
  }
}

export const DEFAULT_PROVIDER_POLICIES: Record<ProviderId, ProviderPolicy> = {
  audius: {
    minIntervalMs: 400,
    windowMs: 60_000,
    maxRequestsPerWindow: 45,
    maxConcurrent: 2,
    failureThreshold: 3,
    rateLimitThreshold: 3,
    baseCooldownMs: 60_000,
    maxCooldownMs: 15 * 60_000,
    retryBaseMs: 2_000, // 2s -> 4s -> 8s + jitter
    maxAutoRetries: 3,
    maxRetryAfterMs: 30 * 60_000,
    requestTimeoutMs: 12_000,
  },
  jamendo: {
    minIntervalMs: 500,
    windowMs: 60_000,
    maxRequestsPerWindow: 30,
    maxConcurrent: 2,
    failureThreshold: 3,
    rateLimitThreshold: 3,
    baseCooldownMs: 60_000,
    maxCooldownMs: 15 * 60_000,
    retryBaseMs: 2_000,
    maxAutoRetries: 3,
    maxRetryAfterMs: 30 * 60_000,
    requestTimeoutMs: 12_000,
  },
  youtube_music: {
    minIntervalMs: 750,
    windowMs: 60_000,
    maxRequestsPerWindow: 20,
    maxConcurrent: 2,
    failureThreshold: 3,
    rateLimitThreshold: 3,
    baseCooldownMs: 60_000,
    maxCooldownMs: 15 * 60_000,
    retryBaseMs: 2_000,
    maxAutoRetries: 3,
    maxRetryAfterMs: 30 * 60_000,
    requestTimeoutMs: 12_000,
  },
  lrclib: {
    minIntervalMs: 350,
    windowMs: 60_000,
    maxRequestsPerWindow: 40,
    maxConcurrent: 2,
    failureThreshold: 3,
    rateLimitThreshold: 3,
    baseCooldownMs: 30_000,
    maxCooldownMs: 10 * 60_000,
    retryBaseMs: 2_000,
    maxAutoRetries: 3,
    maxRetryAfterMs: 15 * 60_000,
    requestTimeoutMs: 10_000,
  },
};

const COOLDOWN_STORAGE_PREFIX = 'resic_provider_state_v1_';
const MAX_PERSISTED_CACHE_ENTRIES = 80;
const IMMEDIATE_RETRY_AFTER_THRESHOLD_MS = 10_000;

export function getProviderDisplayName(provider: ProviderId): string {
  switch (provider) {
    case 'audius':
      return 'Audius';
    case 'jamendo':
      return 'Jamendo';
    case 'youtube_music':
      return 'YouTube Music';
    case 'lrclib':
      return 'Lyrics service';
  }
}

export function createBrowserStorageAdapter(): StorageAdapter {
  return {
    getItem(key: string): string | null {
      try {
        if (typeof localStorage === 'undefined') return null;
        return localStorage.getItem(key);
      } catch {
        return null;
      }
    },
    setItem(key: string, value: string): void {
      try {
        if (typeof localStorage === 'undefined') return;
        localStorage.setItem(key, value);
      } catch {
        // Ignore storage quota errors
      }
    },
    removeItem(key: string): void {
      try {
        if (typeof localStorage === 'undefined') return;
        localStorage.removeItem(key);
      } catch {
        // Ignore
      }
    },
  };
}

export function createMemoryStorageAdapter(): StorageAdapter {
  const map = new Map<string, string>();
  return {
    getItem: (key) => map.get(key) ?? null,
    setItem: (key, value) => {
      map.set(key, value);
    },
    removeItem: (key) => {
      map.delete(key);
    },
  };
}

export function defaultSleep(ms: number, signal?: AbortSignal): Promise<void> {
  if (ms <= 0) return Promise.resolve();
  return new Promise((resolve, reject) => {
    if (signal?.aborted) {
      reject(new DOMException('Aborted', 'AbortError'));
      return;
    }
    const timer = setTimeout(() => {
      signal?.removeEventListener('abort', onAbort);
      resolve();
    }, ms);
    const onAbort = () => {
      clearTimeout(timer);
      reject(new DOMException('Aborted', 'AbortError'));
    };
    signal?.addEventListener('abort', onAbort, { once: true });
  });
}

export function normalizeQueryKey(raw: string): string {
  return raw.trim().toLowerCase().replace(/\s+/g, ' ');
}

export function sanitizeUrlForLogs(rawUrl: string): string {
  return rawUrl
    .replace(/([?&](?:key|apiKey|client_id|client_secret|token|access_token|secret)=)[^&\s]+/gi, '$1[REDACTED]')
    .replace(/(Bearer\s+)[A-Za-z0-9._-]+/gi, '$1[REDACTED]');
}

export function assertHttpsUrl(rawUrl: string, provider: ProviderId): URL {
  let parsed: URL;
  try {
    parsed = new URL(rawUrl);
  } catch {
    throw new ApiProtectionError({
      provider,
      code: 'CLIENT_ERROR',
      message: `Invalid request URL for ${getProviderDisplayName(provider)}.`,
    });
  }
  if (parsed.protocol !== 'https:') {
    throw new ApiProtectionError({
      provider,
      code: 'INSECURE_URL',
      message: `Blocked insecure non-HTTPS request to ${getProviderDisplayName(provider)}.`,
    });
  }
  return parsed;
}

export function parseRetryAfterMs(
  headerValue: string | null | undefined,
  nowMs: number,
  maxRetryAfterMs = 30 * 60_000
): number | null {
  if (!headerValue) return null;
  const trimmed = headerValue.trim();
  if (!trimmed) return null;

  if (/^\d+(?:\.\d+)?$/.test(trimmed)) {
    const seconds = Number(trimmed);
    if (!Number.isFinite(seconds) || seconds < 0) return null;
    return Math.min(maxRetryAfterMs, Math.max(1_000, Math.round(seconds * 1_000)));
  }

  const parsedDate = Date.parse(trimmed);
  if (!Number.isNaN(parsedDate)) {
    const delta = parsedDate - nowMs;
    return Math.min(maxRetryAfterMs, Math.max(1_000, delta));
  }

  return null;
}

export function formatFriendlyCooldownMessage(provider: ProviderId, retryAfterMs: number): string {
  const label = getProviderDisplayName(provider);
  const secs = Math.max(1, Math.ceil(retryAfterMs / 1_000));
  if (secs >= 60) {
    const mins = Math.ceil(secs / 60);
    return `${label} is temporarily busy due to rate limits. Resuming in about ${mins} min — local music and cached tracks remain playable.`;
  }
  return `${label} is cooling down due to rate limits. Resuming in ${secs}s — local music and cached tracks remain playable.`;
}

export function formatFriendlyHttpErrorMessage(
  provider: ProviderId,
  status: number,
  detail?: string
): string {
  const label = getProviderDisplayName(provider);
  switch (status) {
    case 400:
      return `Invalid search or track request sent to ${label}. Try refining your search terms.`;
    case 401:
      return `${label} credentials were rejected (unauthorized). Verify your configuration before retrying.`;
    case 403: {
      const quotaHit = Boolean(
        detail && /quota|rateLimit|userRateLimitExceeded|dailyLimitExceeded/i.test(detail)
      );
      if (quotaHit) {
        return `${label} quota or rate limit was reached — using fallback providers and local library.`;
      }
      return `Access restricted by ${label}. This track or catalog item is not permitted for streaming.`;
    }
    case 404:
      return `Requested track or playlist was not found on ${label}.`;
    case 429:
      return `${label} rate limit reached. Automatically pausing requests briefly while local music stays playable.`;
    case 500:
      return `${label} encountered an internal server error. Please try again in a moment.`;
    case 502:
      return `${label} gateway returned an invalid response (502). Switching to available providers.`;
    case 503:
      return `${label} is temporarily unavailable or under heavy load (503).`;
    default:
      return detail
        ? `${label} could not complete the request (${sanitizeUrlForLogs(detail)}).`
        : `${label} could not complete the request.`;
  }
}

interface CacheEnvelope<T> {
  value: T;
  storedAt: number;
  expiresAt: number;
  staleUntil: number;
}

export class PersistentTtlCache<T> {
  private readonly memory = new Map<string, CacheEnvelope<T>>();
  private hydrated = false;

  constructor(
    private readonly storageKey: string,
    private readonly storage: StorageAdapter,
    private readonly now: () => number,
    private readonly maxEntries = MAX_PERSISTED_CACHE_ENTRIES
  ) {}

  private hydrate(): void {
    if (this.hydrated) return;
    this.hydrated = true;
    const raw = this.storage.getItem(this.storageKey);
    if (!raw) return;
    try {
      const parsed = JSON.parse(raw) as Record<string, CacheEnvelope<T>>;
      const current = this.now();
      for (const [k, entry] of Object.entries(parsed)) {
        if (entry && typeof entry === 'object' && entry.staleUntil > current) {
          this.memory.set(k, entry);
        }
      }
    } catch {
      // Ignore corrupt cache payload
    }
  }

  private persist(): void {
    const current = this.now();
    const sorted = Array.from(this.memory.entries())
      .filter(([, entry]) => entry.staleUntil > current)
      .sort((a, b) => b[1].storedAt - a[1].storedAt)
      .slice(0, this.maxEntries);

    this.memory.clear();
    for (const [k, v] of sorted) {
      this.memory.set(k, v);
    }

    this.storage.setItem(this.storageKey, JSON.stringify(Object.fromEntries(sorted)));
  }

  getFresh(key: string): T | null {
    this.hydrate();
    const entry = this.memory.get(key);
    if (!entry) return null;
    if (entry.expiresAt > this.now()) {
      return entry.value;
    }
    return null;
  }

  getStale(key: string): T | null {
    this.hydrate();
    const entry = this.memory.get(key);
    if (!entry) return null;
    if (entry.staleUntil > this.now()) {
      return entry.value;
    }
    this.memory.delete(key);
    return null;
  }

  set(key: string, value: T, ttlMs: number, staleTtlMs = ttlMs * 6): void {
    this.hydrate();
    const current = this.now();
    this.memory.set(key, {
      value,
      storedAt: current,
      expiresAt: current + ttlMs,
      staleUntil: current + Math.max(ttlMs, staleTtlMs),
    });
    this.persist();
  }

  delete(key: string): void {
    this.hydrate();
    if (this.memory.delete(key)) {
      this.persist();
    }
  }

  clear(): void {
    this.memory.clear();
    this.hydrated = true;
    this.storage.removeItem(this.storageKey);
  }
}

interface HttpResponseLike {
  ok: boolean;
  status: number;
  headers: { get(name: string): string | null };
  json(): Promise<unknown>;
  text?(): Promise<string>;
}

export type HttpFetcher = (url: string, init?: RequestInit) => Promise<HttpResponseLike>;

interface InFlightEntry<T> {
  promise: Promise<T>;
  subscribers: number;
  upstreamController: AbortController;
}

class ProviderGuard {
  private state: PersistedProviderState;
  private requestTimestamps: number[] = [];
  private lastRequestAt = 0;
  private activeCount = 0;
  private halfOpenProbeInFlight = false;
  private queue: Array<() => void> = [];
  private readonly inFlight = new Map<string, InFlightEntry<unknown>>();
  private readonly listeners = new Set<(snapshot: ProviderHealthSnapshot) => void>();

  constructor(
    readonly provider: ProviderId,
    readonly policy: ProviderPolicy,
    private readonly storage: StorageAdapter,
    private readonly now: () => number,
    private readonly sleep: (ms: number, signal?: AbortSignal) => Promise<void>,
    private readonly random: () => number,
    private readonly isOnline: () => boolean
  ) {
    this.state = this.loadState();
  }

  private storageKey(): string {
    return `${COOLDOWN_STORAGE_PREFIX}${this.provider}`;
  }

  private emptyState(): PersistedProviderState {
    return {
      circuitState: 'CLOSED',
      blockedUntil: 0,
      lastSuccessAt: null,
      last429At: null,
      consecutiveFailures: 0,
      consecutive429Count: 0,
      totalRequests: 0,
      successfulRequests: 0,
      failedRequests: 0,
      rateLimitedCount: 0,
      totalLatencyMs: 0,
      latencySamples: 0,
      lastError: null,
    };
  }

  private loadState(): PersistedProviderState {
    const raw = this.storage.getItem(this.storageKey());
    if (!raw) return this.emptyState();
    try {
      const parsed = JSON.parse(raw) as Partial<PersistedProviderState>;
      const base = this.emptyState();
      const loaded: PersistedProviderState = {
        ...base,
        ...parsed,
      };
      if (loaded.circuitState === 'HALF_OPEN') {
        loaded.circuitState = loaded.blockedUntil > this.now() ? 'OPEN' : 'CLOSED';
      }
      return loaded;
    } catch {
      return this.emptyState();
    }
  }

  private persistState(): void {
    this.storage.setItem(this.storageKey(), JSON.stringify(this.state));
    const snap = this.getSnapshot();
    for (const listener of this.listeners) {
      listener(snap);
    }
  }

  subscribe(listener: (snapshot: ProviderHealthSnapshot) => void): () => void {
    this.listeners.add(listener);
    listener(this.getSnapshot());
    return () => {
      this.listeners.delete(listener);
    };
  }

  getCooldownRemainingMs(): number {
    const current = this.now();
    if (this.state.blockedUntil > current) {
      return this.state.blockedUntil - current;
    }
    return 0;
  }

  getSnapshot(): ProviderHealthSnapshot {
    const current = this.now();
    const cooldownRemainingMs = Math.max(0, this.state.blockedUntil - current);
    let effectiveCircuit = this.state.circuitState;
    if (effectiveCircuit === 'OPEN' && cooldownRemainingMs === 0) {
      effectiveCircuit = 'HALF_OPEN';
    }

    const availability: ProviderAvailability =
      cooldownRemainingMs > 0 || effectiveCircuit === 'OPEN'
        ? 'cooldown'
        : effectiveCircuit === 'HALF_OPEN' || this.state.consecutiveFailures > 0
        ? 'degraded'
        : 'healthy';

    const successRate =
      this.state.totalRequests > 0
        ? Math.round((this.state.successfulRequests / this.state.totalRequests) * 1000) / 1000
        : 1;

    const averageLatencyMs =
      this.state.latencySamples > 0
        ? Math.round(this.state.totalLatencyMs / this.state.latencySamples)
        : 0;

    return {
      provider: this.provider,
      availability,
      circuitState: effectiveCircuit,
      lastSuccessAt: this.state.lastSuccessAt,
      last429At: this.state.last429At,
      blockedUntil: this.state.blockedUntil,
      cooldownRemainingMs,
      consecutiveFailures: this.state.consecutiveFailures,
      consecutive429Count: this.state.consecutive429Count,
      totalRequests: this.state.totalRequests,
      successfulRequests: this.state.successfulRequests,
      failedRequests: this.state.failedRequests,
      rateLimitedCount: this.state.rateLimitedCount,
      successRate,
      averageLatencyMs,
      lastError: this.state.lastError,
    };
  }

  reloadFromStorage(): void {
    this.state = this.loadState();
    this.halfOpenProbeInFlight = false;
  }

  reset(): void {
    this.state = this.emptyState();
    this.requestTimestamps = [];
    this.lastRequestAt = 0;
    this.halfOpenProbeInFlight = false;
    this.storage.removeItem(this.storageKey());
  }

  private computeJitterFactor(): number {
    // Bounded jitter 1.05x .. 1.25x to break synchronized retry herds
    return 1.05 + Math.min(1, Math.max(0, this.random())) * 0.2;
  }

  private checkCircuitGate(): boolean {
    const current = this.now();
    if (this.state.blockedUntil > current) {
      const rem = this.state.blockedUntil - current;
      throw new ApiProtectionError({
        provider: this.provider,
        code: 'CIRCUIT_OPEN',
        message: formatFriendlyCooldownMessage(this.provider, rem),
        retryAfterMs: rem,
        fromCooldown: true,
      });
    }

    if (this.state.circuitState === 'OPEN') {
      this.state.circuitState = 'HALF_OPEN';
      this.persistState();
    }

    if (this.state.circuitState === 'HALF_OPEN') {
      if (this.halfOpenProbeInFlight) {
        throw new ApiProtectionError({
          provider: this.provider,
          code: 'CIRCUIT_OPEN',
          message: formatFriendlyCooldownMessage(this.provider, 5_000),
          retryAfterMs: 5_000,
          fromCooldown: true,
        });
      }
      this.halfOpenProbeInFlight = true;
      return true;
    }

    return false;
  }

  private async acquireRateLimitSlot(signal?: AbortSignal): Promise<void> {
    while (true) {
      if (signal?.aborted) {
        throw new DOMException('Aborted', 'AbortError');
      }

      if (this.state.blockedUntil > this.now()) {
        const rem = this.state.blockedUntil - this.now();
        throw new ApiProtectionError({
          provider: this.provider,
          code: 'CIRCUIT_OPEN',
          message: formatFriendlyCooldownMessage(this.provider, rem),
          retryAfterMs: rem,
          fromCooldown: true,
        });
      }

      const current = this.now();
      this.requestTimestamps = this.requestTimestamps.filter(
        (ts) => current - ts < this.policy.windowMs
      );

      const hasConcurrencyRoom = this.activeCount < this.policy.maxConcurrent;
      const hasWindowRoom = this.requestTimestamps.length < this.policy.maxRequestsPerWindow;
      const sinceLast = current - this.lastRequestAt;
      const intervalSatisfied = this.lastRequestAt === 0 || sinceLast >= this.policy.minIntervalMs;

      if (hasConcurrencyRoom && hasWindowRoom && intervalSatisfied) {
        this.activeCount += 1;
        this.lastRequestAt = current;
        this.requestTimestamps.push(current);
        return;
      }

      let waitMs = 50;
      if (!intervalSatisfied) {
        waitMs = Math.max(waitMs, this.policy.minIntervalMs - sinceLast);
      }
      if (!hasWindowRoom && this.requestTimestamps.length > 0) {
        const oldest = this.requestTimestamps[0];
        waitMs = Math.max(waitMs, this.policy.windowMs - (current - oldest) + 10);
      }

      if (!hasConcurrencyRoom) {
        await new Promise<void>((resolve, reject) => {
          if (signal?.aborted) {
            reject(new DOMException('Aborted', 'AbortError'));
            return;
          }
          const wake = () => {
            signal?.removeEventListener('abort', onAbort);
            resolve();
          };
          const onAbort = () => {
            this.queue = this.queue.filter((fn) => fn !== wake);
            reject(new DOMException('Aborted', 'AbortError'));
          };
          this.queue.push(wake);
          signal?.addEventListener('abort', onAbort, { once: true });
        });
      } else {
        await this.sleep(waitMs, signal);
      }
    }
  }

  private releaseConcurrencySlot(): void {
    this.activeCount = Math.max(0, this.activeCount - 1);
    const next = this.queue.shift();
    if (next) next();
  }

  private recordSuccess(latencyMs: number): void {
    this.halfOpenProbeInFlight = false;
    this.state.circuitState = 'CLOSED';
    this.state.blockedUntil = 0;
    this.state.consecutiveFailures = 0;
    this.state.consecutive429Count = 0;
    this.state.lastSuccessAt = this.now();
    this.state.totalRequests += 1;
    this.state.successfulRequests += 1;
    this.state.totalLatencyMs += Math.max(0, latencyMs);
    this.state.latencySamples += 1;
    this.state.lastError = null;
    this.persistState();
  }

  private recordTransient429(retryAfterHeader: string | null, reason?: string): number {
    const current = this.now();
    this.state.totalRequests += 1;
    this.state.failedRequests += 1;
    this.state.rateLimitedCount += 1;
    this.state.consecutive429Count += 1;
    this.state.consecutiveFailures += 1;
    this.state.last429At = current;
    this.state.lastError = reason
      ? `${formatFriendlyHttpErrorMessage(this.provider, 429)} (${reason})`
      : formatFriendlyHttpErrorMessage(this.provider, 429);
    const headerWait = parseRetryAfterMs(retryAfterHeader, current, this.policy.maxRetryAfterMs);
    this.persistState();
    return headerWait ?? 0;
  }

  private openCircuitFor429(retryAfterHeader: string | null, reason?: string): ApiProtectionError {
    const current = this.now();
    this.halfOpenProbeInFlight = false;

    const headerWait = parseRetryAfterMs(retryAfterHeader, current, this.policy.maxRetryAfterMs);
    const overThreshold = Math.max(0, this.state.consecutive429Count - this.policy.rateLimitThreshold);
    const backoffFactor = Math.pow(2, Math.min(4, overThreshold));
    const computedWait = Math.min(
      this.policy.maxCooldownMs,
      Math.round(this.policy.baseCooldownMs * backoffFactor * this.computeJitterFactor())
    );
    const finalWaitMs = headerWait !== null ? headerWait : computedWait;

    this.state.circuitState = 'OPEN';
    this.state.blockedUntil = current + finalWaitMs;
    const friendly = formatFriendlyCooldownMessage(this.provider, finalWaitMs);
    this.state.lastError = reason ? `${friendly} (${reason})` : friendly;
    this.persistState();

    return new ApiProtectionError({
      provider: this.provider,
      code: 'RATE_LIMITED',
      status: 429,
      message: friendly,
      retryAfterMs: finalWaitMs,
      fromCooldown: false,
    });
  }

  private recordFailure(params: {
    code: ProtectionErrorCode;
    status?: number;
    message: string;
    openImmediately?: boolean;
    cooldownMs?: number;
  }): ApiProtectionError {
    const current = this.now();
    this.halfOpenProbeInFlight = false;
    this.state.totalRequests += 1;
    this.state.failedRequests += 1;
    this.state.consecutiveFailures += 1;
    this.state.lastError = sanitizeUrlForLogs(params.message);

    const shouldOpen =
      params.openImmediately ||
      this.state.circuitState === 'HALF_OPEN' ||
      this.state.consecutiveFailures >= this.policy.failureThreshold;

    let waitMs = params.cooldownMs ?? 0;
    if (shouldOpen) {
      const exponent = Math.max(0, this.state.consecutiveFailures - this.policy.failureThreshold);
      waitMs =
        params.cooldownMs ??
        Math.min(
          this.policy.maxCooldownMs,
          Math.round(this.policy.baseCooldownMs * Math.pow(2, Math.min(4, exponent)) * this.computeJitterFactor())
        );
      this.state.circuitState = 'OPEN';
      this.state.blockedUntil = current + waitMs;
    }

    this.persistState();

    return new ApiProtectionError({
      provider: this.provider,
      code: params.code,
      status: params.status,
      message: sanitizeUrlForLogs(params.message),
      retryAfterMs: waitMs,
      fromCooldown: false,
    });
  }

  async runSingleFlight<T>(
    flightKey: string,
    signal: AbortSignal | undefined,
    task: (sharedSignal: AbortSignal) => Promise<T>
  ): Promise<T> {
    if (signal?.aborted) {
      throw new DOMException('Aborted', 'AbortError');
    }

    let entry = this.inFlight.get(flightKey) as InFlightEntry<T> | undefined;
    if (!entry) {
      const upstreamController = new AbortController();
      const promise = task(upstreamController.signal).finally(() => {
        if (this.inFlight.get(flightKey) === entry) {
          this.inFlight.delete(flightKey);
        }
      });
      entry = {
        promise,
        subscribers: 0,
        upstreamController,
      };
      this.inFlight.set(flightKey, entry as InFlightEntry<unknown>);
    }

    entry.subscribers += 1;
    const currentEntry = entry;

    return await new Promise<T>((resolve, reject) => {
      let settled = false;
      const cleanup = () => {
        signal?.removeEventListener('abort', onCallerAbort);
      };

      const onCallerAbort = () => {
        if (settled) return;
        settled = true;
        cleanup();
        currentEntry.subscribers = Math.max(0, currentEntry.subscribers - 1);
        if (currentEntry.subscribers === 0) {
          currentEntry.upstreamController.abort();
        }
        reject(new DOMException('Aborted', 'AbortError'));
      };

      signal?.addEventListener('abort', onCallerAbort, { once: true });

      currentEntry.promise.then(
        (val) => {
          if (settled) return;
          settled = true;
          cleanup();
          currentEntry.subscribers = Math.max(0, currentEntry.subscribers - 1);
          resolve(val);
        },
        (err) => {
          if (settled) return;
          settled = true;
          cleanup();
          currentEntry.subscribers = Math.max(0, currentEntry.subscribers - 1);
          reject(err);
        }
      );
    });
  }

  async executeHttpJson<T>(params: {
    url: string;
    flightKey?: string;
    signal?: AbortSignal;
    fetcher?: HttpFetcher;
    headers?: Record<string, string>;
    allow404AsNull?: boolean;
  }): Promise<T | null> {
    const safeUrl = assertHttpsUrl(params.url, this.provider).toString();
    const fetcher: HttpFetcher =
      params.fetcher ?? ((u, init) => fetch(u, init) as Promise<HttpResponseLike>);

    const executeAttemptChain = async (upstreamSignal: AbortSignal): Promise<T | null> => {
      if (!this.isOnline()) {
        throw new ApiProtectionError({
          provider: this.provider,
          code: 'OFFLINE',
          message: 'You appear to be offline — local music and cached items remain playable.',
        });
      }

      const isHalfOpenProbe = this.checkCircuitGate();
      let retryCount = 0;

      while (true) {
        await this.acquireRateLimitSlot(upstreamSignal);
        const startedAt = this.now();
        const timeoutMs = this.policy.requestTimeoutMs ?? 12_000;
        const attemptController = new AbortController();
        let timedOut = false;
        const onUpstreamAbort = () => attemptController.abort();
        upstreamSignal.addEventListener('abort', onUpstreamAbort, { once: true });
        const timeoutTimer = setTimeout(() => {
          timedOut = true;
          attemptController.abort();
        }, timeoutMs);

        let res: HttpResponseLike;
        try {
          res = await fetcher(safeUrl, {
            method: 'GET',
            signal: attemptController.signal,
            headers: {
              Accept: 'application/json',
              ...(params.headers ?? {}),
            },
          });
        } catch (err) {
          clearTimeout(timeoutTimer);
          upstreamSignal.removeEventListener('abort', onUpstreamAbort);
          this.releaseConcurrencySlot();

          if (upstreamSignal.aborted) {
            if (isHalfOpenProbe) {
              this.halfOpenProbeInFlight = false;
            }
            throw new DOMException('Aborted', 'AbortError');
          }

          if (!this.isOnline()) {
            throw this.recordFailure({
              code: 'OFFLINE',
              message: 'Connection lost — using local music and cached items until back online.',
            });
          }

          if (!isHalfOpenProbe && retryCount < this.policy.maxAutoRetries) {
            retryCount += 1;
            const backoff = Math.round(
              this.policy.retryBaseMs * Math.pow(2, retryCount - 1) * this.computeJitterFactor()
            );
            await this.sleep(backoff, upstreamSignal);
            continue;
          }

          if (timedOut) {
            throw this.recordFailure({
              code: 'TIMEOUT',
              message: `Connection to ${getProviderDisplayName(this.provider)} timed out. Please try again.`,
            });
          }

          throw this.recordFailure({
            code: 'NETWORK_ERROR',
            message: `Unable to reach ${getProviderDisplayName(this.provider)} right now.`,
          });
        }

        clearTimeout(timeoutTimer);
        upstreamSignal.removeEventListener('abort', onUpstreamAbort);
        const latencyMs = Math.max(0, this.now() - startedAt);
        this.releaseConcurrencySlot();

        if (res.ok) {
          const json = (await res.json()) as T;
          this.recordSuccess(latencyMs);
          return json;
        }

        if (params.allow404AsNull && res.status === 404) {
          this.recordSuccess(latencyMs);
          return null;
        }

        let errDetail = `HTTP ${res.status}`;
        try {
          const body = (await res.json()) as {
            error?: { message?: string } | string;
            message?: string;
            headers?: { error_message?: string };
          };
          if (typeof body?.error === 'string') {
            errDetail = sanitizeUrlForLogs(body.error);
          } else if (body?.error?.message) {
            errDetail = sanitizeUrlForLogs(body.error.message);
          } else if (body?.headers?.error_message) {
            errDetail = sanitizeUrlForLogs(body.headers.error_message);
          } else if (body?.message) {
            errDetail = sanitizeUrlForLogs(body.message);
          }
        } catch {
          // Ignore non-JSON error payloads
        }

        // HTTP 429:
        // - Respect Retry-After header when present
        // - If Retry-After >= 10s OR HALF_OPEN probe OR reaches 3 consecutive 429s -> open circuit immediately
        // - Otherwise backoff exponentially (2s -> 4s -> 8s + jitter) up to maxAutoRetries (3)
        if (res.status === 429) {
          const retryAfter = res.headers?.get('Retry-After') ?? null;
          const parsedWait = this.recordTransient429(retryAfter, errDetail);

          const shouldOpenCircuit =
            isHalfOpenProbe ||
            parsedWait >= IMMEDIATE_RETRY_AFTER_THRESHOLD_MS ||
            this.state.consecutive429Count >= this.policy.rateLimitThreshold ||
            retryCount >= this.policy.maxAutoRetries;

          if (shouldOpenCircuit) {
            throw this.openCircuitFor429(retryAfter, errDetail);
          }

          retryCount += 1;
          const expWait = Math.round(
            this.policy.retryBaseMs * Math.pow(2, retryCount - 1) * this.computeJitterFactor()
          );
          const waitMs = Math.max(parsedWait, expWait);
          await this.sleep(waitMs, upstreamSignal);
          continue;
        }

        // HTTP 401: Auth / bad key
        if (res.status === 401) {
          throw this.recordFailure({
            code: 'UNAUTHORIZED',
            status: 401,
            message: formatFriendlyHttpErrorMessage(this.provider, 401, errDetail),
            openImmediately: true,
            cooldownMs: this.policy.baseCooldownMs,
          });
        }

        // HTTP 403 quota / rate limit vs forbidden
        if (res.status === 403) {
          const quotaHit = /quota|rateLimit|userRateLimitExceeded|dailyLimitExceeded/i.test(
            errDetail
          );
          if (quotaHit) {
            throw this.recordFailure({
              code: 'RATE_LIMITED',
              status: 403,
              message: formatFriendlyHttpErrorMessage(this.provider, 403, errDetail),
              openImmediately: true,
              cooldownMs: Math.min(this.policy.maxCooldownMs, this.policy.baseCooldownMs * 3),
            });
          }
          throw this.recordFailure({
            code: 'FORBIDDEN',
            status: 403,
            message: formatFriendlyHttpErrorMessage(this.provider, 403, errDetail),
            openImmediately: true,
            cooldownMs: this.policy.baseCooldownMs,
          });
        }

        if (res.status === 404) {
          throw this.recordFailure({
            code: 'NOT_FOUND',
            status: 404,
            message: formatFriendlyHttpErrorMessage(this.provider, 404, errDetail),
          });
        }

        // Retryable 500/502/503/5xx server failures: exponential backoff + jitter up to maxAutoRetries (3)
        if (res.status >= 500 && res.status <= 599) {
          if (!isHalfOpenProbe && retryCount < this.policy.maxAutoRetries) {
            retryCount += 1;
            const retryAfter = parseRetryAfterMs(
              res.headers?.get('Retry-After'),
              this.now(),
              this.policy.maxCooldownMs
            );
            const backoff =
              retryAfter ??
              Math.round(
                this.policy.retryBaseMs * Math.pow(2, retryCount - 1) * this.computeJitterFactor()
              );
            await this.sleep(backoff, upstreamSignal);
            continue;
          }
          throw this.recordFailure({
            code: 'SERVER_ERROR',
            status: res.status,
            message: formatFriendlyHttpErrorMessage(this.provider, res.status, errDetail),
          });
        }

        // HTTP 400 and other non-retryable 4xx errors
        throw this.recordFailure({
          code: 'CLIENT_ERROR',
          status: res.status,
          message: formatFriendlyHttpErrorMessage(this.provider, res.status, errDetail),
        });
      }
    };

    if (params.flightKey) {
      return this.runSingleFlight(params.flightKey, params.signal, executeAttemptChain);
    }

    const controller = new AbortController();
    const onAbort = () => controller.abort();
    params.signal?.addEventListener('abort', onAbort, { once: true });
    try {
      return await executeAttemptChain(controller.signal);
    } finally {
      params.signal?.removeEventListener('abort', onAbort);
    }
  }
}

export class ApiProtectionRegistry {
  readonly storage: StorageAdapter;
  readonly now: () => number;
  readonly sleep: (ms: number, signal?: AbortSignal) => Promise<void>;
  readonly random: () => number;
  readonly isOnline: () => boolean;

  private readonly guards: Record<ProviderId, ProviderGuard>;

  constructor(
    deps: ProtectionDependencies = {},
    policies: Partial<Record<ProviderId, Partial<ProviderPolicy>>> = {}
  ) {
    this.storage = deps.storage ?? createBrowserStorageAdapter();
    this.now = deps.now ?? (() => Date.now());
    this.sleep = deps.sleep ?? defaultSleep;
    this.random = deps.random ?? (() => Math.random());
    this.isOnline =
      deps.isOnline ??
      (() => (typeof navigator !== 'undefined' ? navigator.onLine !== false : true));

    this.guards = {
      audius: new ProviderGuard(
        'audius',
        { ...DEFAULT_PROVIDER_POLICIES.audius, ...(policies.audius ?? {}) },
        this.storage,
        this.now,
        this.sleep,
        this.random,
        this.isOnline
      ),
      jamendo: new ProviderGuard(
        'jamendo',
        { ...DEFAULT_PROVIDER_POLICIES.jamendo, ...(policies.jamendo ?? {}) },
        this.storage,
        this.now,
        this.sleep,
        this.random,
        this.isOnline
      ),
      youtube_music: new ProviderGuard(
        'youtube_music',
        { ...DEFAULT_PROVIDER_POLICIES.youtube_music, ...(policies.youtube_music ?? {}) },
        this.storage,
        this.now,
        this.sleep,
        this.random,
        this.isOnline
      ),
      lrclib: new ProviderGuard(
        'lrclib',
        { ...DEFAULT_PROVIDER_POLICIES.lrclib, ...(policies.lrclib ?? {}) },
        this.storage,
        this.now,
        this.sleep,
        this.random,
        this.isOnline
      ),
    };
  }

  getGuard(provider: ProviderId): ProviderGuard {
    return this.guards[provider];
  }

  getHealth(provider: ProviderId): ProviderHealthSnapshot {
    return this.guards[provider].getSnapshot();
  }

  getCooldownRemainingMs(provider: ProviderId): number {
    return this.guards[provider].getCooldownRemainingMs();
  }

  subscribe(provider: ProviderId, listener: (snapshot: ProviderHealthSnapshot) => void): () => void {
    return this.guards[provider].subscribe(listener);
  }

  executeHttpJson<T>(
    provider: ProviderId,
    params: {
      url: string;
      flightKey?: string;
      signal?: AbortSignal;
      fetcher?: HttpFetcher;
      headers?: Record<string, string>;
      allow404AsNull?: boolean;
    }
  ): Promise<T | null> {
    return this.guards[provider].executeHttpJson<T>(params);
  }

  runSingleFlight<T>(
    provider: ProviderId,
    flightKey: string,
    signal: AbortSignal | undefined,
    task: (sharedSignal: AbortSignal) => Promise<T>
  ): Promise<T> {
    return this.guards[provider].runSingleFlight(flightKey, signal, task);
  }

  reloadStates(): void {
    (Object.values(this.guards) as ProviderGuard[]).forEach((g) => g.reloadFromStorage());
  }

  resetAll(): void {
    (Object.values(this.guards) as ProviderGuard[]).forEach((g) => g.reset());
  }
}

export const apiProtection = new ApiProtectionRegistry();
