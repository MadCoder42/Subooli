import type {
  ApiKeyItem,
  ApiPoolSettings,
  KeyExecutionEvent,
} from '../types/subtitle';

export const API_KEYS_STORAGE_KEY = 'subooli_api_keys_v1';
export const POOL_SETTINGS_STORAGE_KEY = 'subooli_pool_settings_v1';

export const DEFAULT_POOL_SETTINGS: ApiPoolSettings = {
  mode: 'fallback',
  roundRobinIndex: 0,
  cooldownSeconds: 60,
};

export const DEFAULT_MAX_RETRY_ROUNDS = 3;
export const DEFAULT_RETRY_DELAYS_MS = [2000, 4000, 8000];

const TRANSIENT_RETRYABLE_STATUSES = new Set([0, 408, 429, 500, 502, 503, 504]);

export function isTransientRetryableStatus(status: number): boolean {
  return TRANSIENT_RETRYABLE_STATUSES.has(status);
}

export function createAbortError(message = 'Operation cancelled'): Error {
  const err = new Error(message);
  err.name = 'AbortError';
  return err;
}

export function isAbortError(err: unknown): boolean {
  return err instanceof Error && err.name === 'AbortError';
}

function getSafeStorage(): Storage | null {
  try {
    if (typeof localStorage === 'undefined') return null;
    return localStorage;
  } catch {
    return null;
  }
}

function generateKeyId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return `key_${crypto.randomUUID().slice(0, 8)}`;
  }
  return `key_${Date.now().toString(36)}_${Math.random().toString(36).slice(2, 8)}`;
}

export function maskApiKey(key: string): string {
  const trimmed = key.trim();
  if (trimmed.length <= 8) return '••••••••';
  return `${trimmed.slice(0, 5)}••••${trimmed.slice(-4)}`;
}

export function createApiKeyItem(
  key: string,
  label?: string,
  fallbackIndex = 1,
): ApiKeyItem {
  const trimmedKey = key.trim();
  const trimmedLabel = label?.trim() || `Key ${fallbackIndex}`;
  return {
    id: generateKeyId(),
    label: trimmedLabel,
    key: trimmedKey,
    enabled: true,
    status: 'idle',
    cooldownUntil: null,
    usageCount: 0,
    lastUsedAt: null,
    lastError: null,
  };
}

export function loadApiKeys(): ApiKeyItem[] {
  const storage = getSafeStorage();
  if (!storage) return [];
  try {
    const raw = storage.getItem(API_KEYS_STORAGE_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    if (!Array.isArray(parsed)) return [];
    return parsed.filter(
      (item): item is ApiKeyItem =>
        Boolean(item && typeof item.id === 'string' && typeof item.key === 'string'),
    );
  } catch {
    return [];
  }
}

export function saveApiKeys(keys: ApiKeyItem[]): void {
  const storage = getSafeStorage();
  if (!storage) return;
  try {
    storage.setItem(API_KEYS_STORAGE_KEY, JSON.stringify(keys));
  } catch {
    // ignore storage quota errors
  }
}

export function loadPoolSettings(): ApiPoolSettings {
  const storage = getSafeStorage();
  if (!storage) return { ...DEFAULT_POOL_SETTINGS };
  try {
    const raw = storage.getItem(POOL_SETTINGS_STORAGE_KEY);
    if (!raw) return { ...DEFAULT_POOL_SETTINGS };
    const parsed = JSON.parse(raw) as Partial<ApiPoolSettings>;
    return {
      mode: parsed.mode === 'round-robin' ? 'round-robin' : 'fallback',
      roundRobinIndex:
        typeof parsed.roundRobinIndex === 'number' && Number.isFinite(parsed.roundRobinIndex)
          ? Math.max(0, Math.floor(parsed.roundRobinIndex))
          : 0,
      cooldownSeconds:
        typeof parsed.cooldownSeconds === 'number' && Number.isFinite(parsed.cooldownSeconds)
          ? Math.max(5, Math.min(3600, Math.floor(parsed.cooldownSeconds)))
          : DEFAULT_POOL_SETTINGS.cooldownSeconds,
    };
  } catch {
    return { ...DEFAULT_POOL_SETTINGS };
  }
}

export function savePoolSettings(settings: ApiPoolSettings): void {
  const storage = getSafeStorage();
  if (!storage) return;
  try {
    storage.setItem(POOL_SETTINGS_STORAGE_KEY, JSON.stringify(settings));
  } catch {
    // ignore storage errors
  }
}

/**
 * Parses bulk text of API keys (one per line).
 * Supports `AIza...`, `Label: AIza...`, or `Label | AIza...`.
 * Ignores empty lines and `#` / `//` comments; deduplicates against existingKeys and itself.
 * Returns only the newly added ApiKeyItem entries.
 */
export function parseBulkKeys(
  rawText: string,
  existingKeys: ApiKeyItem[],
): ApiKeyItem[] {
  const seenKeys = new Set(existingKeys.map((item) => item.key.trim()));
  const added: ApiKeyItem[] = [];
  const lines = rawText.split(/\r?\n/);

  for (const rawLine of lines) {
    const line = rawLine.trim();
    if (!line || line.startsWith('#') || line.startsWith('//')) {
      continue;
    }

    let label: string | undefined;
    let keyValue = line;

    const pipeIdx = line.indexOf('|');
    const colonIdx = line.indexOf(':');

    if (pipeIdx > 0) {
      const left = line.slice(0, pipeIdx).trim();
      const right = line.slice(pipeIdx + 1).trim();
      if (right.length > 0) {
        label = left || undefined;
        keyValue = right;
      }
    } else if (colonIdx > 0) {
      const left = line.slice(0, colonIdx).trim();
      const right = line.slice(colonIdx + 1).trim();
      if (right.length > 0) {
        label = left || undefined;
        keyValue = right;
      }
    }

    keyValue = keyValue.trim();
    if (!keyValue || seenKeys.has(keyValue)) {
      continue;
    }

    seenKeys.add(keyValue);
    const nextIndex = existingKeys.length + added.length + 1;
    added.push(createApiKeyItem(keyValue, label, nextIndex));
  }

  return added;
}

export function isKeyAvailable(item: ApiKeyItem, now = Date.now()): boolean {
  if (!item.enabled) return false;
  if (item.status === 'invalid') return false;
  if (item.cooldownUntil !== null && item.cooldownUntil > now) return false;
  return true;
}

export function getOrderedCandidateKeys(
  keys: ApiKeyItem[],
  settings: ApiPoolSettings,
  now = Date.now(),
): { candidates: ApiKeyItem[]; nextRoundRobinIndex: number } {
  const activePool = keys.filter((item) => item.enabled && item.status !== 'invalid');
  if (activePool.length === 0) {
    return { candidates: [], nextRoundRobinIndex: 0 };
  }

  const available = activePool.filter((item) => isKeyAvailable(item, now));
  const coolingDown = activePool
    .filter((item) => !isKeyAvailable(item, now))
    .sort((a, b) => (a.cooldownUntil ?? 0) - (b.cooldownUntil ?? 0));

  if (available.length === 0) {
    return {
      candidates: coolingDown,
      nextRoundRobinIndex:
        settings.mode === 'round-robin'
          ? (settings.roundRobinIndex + 1) % activePool.length
          : settings.roundRobinIndex,
    };
  }

  if (settings.mode === 'round-robin') {
    const startIdx =
      ((Math.floor(settings.roundRobinIndex) % activePool.length) + activePool.length) %
      activePool.length;
    const rotated = [
      ...activePool.slice(startIdx),
      ...activePool.slice(0, startIdx),
    ];
    const rotatedAvailable = rotated.filter((item) => isKeyAvailable(item, now));
    const chosenFirst = rotatedAvailable[0];
    const chosenPoolIdx = activePool.findIndex((item) => item.id === chosenFirst.id);
    const nextRoundRobinIndex =
      chosenPoolIdx >= 0 ? (chosenPoolIdx + 1) % activePool.length : (startIdx + 1) % activePool.length;

    return {
      candidates: rotatedAvailable,
      nextRoundRobinIndex,
    };
  }

  // Sequential fallback mode: always starts from list index 0
  return {
    candidates: available,
    nextRoundRobinIndex: settings.roundRobinIndex,
  };
}

export interface KeyOperationResult<T> {
  ok: boolean;
  status: number;
  retryAfterSec?: number;
  data?: T;
  error?: string;
}

export interface RetryCountdownInfo {
  attempt: number;
  maxAttempts: number;
  remainingSec: number;
  reason: string;
  status?: number;
}

export interface ExecuteWithKeyPoolOptions {
  maxRetryRounds?: number;
  retryDelaysMs?: number[];
  signal?: AbortSignal;
  onRetryCountdown?: (info: RetryCountdownInfo) => void;
}

export interface KeyPoolCallbacks {
  onKeysChange?: (keys: ApiKeyItem[]) => void;
  onSettingsChange?: (settings: ApiPoolSettings) => void;
  onEvent?: (ev: KeyExecutionEvent) => void;
}

function isInvalidApiKey400(status: number, error?: string): boolean {
  if (status !== 400 || !error) return false;
  return /api[_ ]?key.*invalid|invalid.*api[_ ]?key|api_key_invalid/i.test(error);
}

async function sleepWithCountdown(
  delayMs: number,
  signal: AbortSignal | undefined,
  onTick?: (remainingSec: number) => void,
): Promise<void> {
  if (signal?.aborted) {
    throw createAbortError();
  }

  const totalMs = Math.max(0, delayMs);
  if (totalMs === 0) return;

  const endTime = Date.now() + totalMs;
  onTick?.(Math.max(1, Math.ceil(totalMs / 1000)));

  return new Promise<void>((resolve, reject) => {
    let settled = false;
    let finishTimer: ReturnType<typeof setTimeout> | null = null;
    let tickInterval: ReturnType<typeof setInterval> | null = null;

    const cleanup = () => {
      if (finishTimer !== null) clearTimeout(finishTimer);
      if (tickInterval !== null) clearInterval(tickInterval);
      if (signal) signal.removeEventListener('abort', onAbort);
    };

    const onAbort = () => {
      if (settled) return;
      settled = true;
      cleanup();
      reject(createAbortError());
    };

    if (signal) {
      if (signal.aborted) {
        onAbort();
        return;
      }
      signal.addEventListener('abort', onAbort, { once: true });
    }

    if (onTick && totalMs >= 1000) {
      tickInterval = setInterval(() => {
        if (settled) return;
        const remainingMs = endTime - Date.now();
        if (remainingMs > 0) {
          onTick(Math.max(1, Math.ceil(remainingMs / 1000)));
        }
      }, 1000);
    }

    finishTimer = setTimeout(() => {
      if (settled) return;
      settled = true;
      cleanup();
      resolve();
    }, totalMs);
  });
}

export async function executeWithKeyPool<T>(
  keys: ApiKeyItem[],
  settings: ApiPoolSettings,
  operation: (
    apiKey: string,
    item: ApiKeyItem,
    signal?: AbortSignal,
  ) => Promise<KeyOperationResult<T>>,
  callbacks?: KeyPoolCallbacks,
  options?: ExecuteWithKeyPoolOptions,
): Promise<T> {
  const signal = options?.signal;
  if (signal?.aborted) {
    throw createAbortError();
  }

  const maxRetryRounds = Math.max(
    0,
    options?.maxRetryRounds ?? DEFAULT_MAX_RETRY_ROUNDS,
  );
  const retryDelaysMs =
    options?.retryDelaysMs && options.retryDelaysMs.length > 0
      ? options.retryDelaysMs
      : DEFAULT_RETRY_DELAYS_MS;

  let currentKeys = keys.map((item) => ({ ...item }));
  let currentSettings: ApiPoolSettings = { ...settings };

  const updateKey = (id: string, patch: Partial<ApiKeyItem>) => {
    currentKeys = currentKeys.map((k) => (k.id === id ? { ...k, ...patch } : k));
    callbacks?.onKeysChange?.(currentKeys.map((k) => ({ ...k })));
  };

  let lastError = 'All API keys failed';
  let lastStatus: number | undefined;
  let lastKeyId = '';
  let lastKeyLabel = '';
  let lastNextRRIndex = currentSettings.roundRobinIndex;

  for (let round = 0; round <= maxRetryRounds; round++) {
    if (signal?.aborted) {
      throw createAbortError();
    }

    const now = Date.now();

    // Clear expired cooldowns on keys whose cooldown has elapsed
    let expiredCleared = false;
    currentKeys = currentKeys.map((item) => {
      if (
        item.status === 'rate_limited' &&
        item.cooldownUntil !== null &&
        item.cooldownUntil <= now
      ) {
        expiredCleared = true;
        return { ...item, status: 'idle', cooldownUntil: null };
      }
      return item;
    });
    if (expiredCleared) {
      callbacks?.onKeysChange?.(currentKeys.map((k) => ({ ...k })));
    }

    const { candidates, nextRoundRobinIndex } = getOrderedCandidateKeys(
      currentKeys,
      currentSettings,
      now,
    );
    lastNextRRIndex = nextRoundRobinIndex;

    if (candidates.length === 0) {
      if (round === 0) {
        throw new Error(
          'No enabled valid API keys available. Add or enable a Gemini API key.',
        );
      }
      break;
    }

    let hadRetryableFailure = false;

    for (let i = 0; i < candidates.length; i++) {
      if (signal?.aborted) {
        throw createAbortError();
      }

      const candidate = candidates[i];
      const hasNext = i < candidates.length - 1;
      lastKeyId = candidate.id;
      lastKeyLabel = candidate.label;

      callbacks?.onEvent?.({
        type: 'attempt',
        keyId: candidate.id,
        keyLabel: candidate.label,
        message: `Using key ${candidate.label}`,
      });

      let result: KeyOperationResult<T>;
      try {
        result = await operation(candidate.key, candidate, signal);
      } catch (err) {
        if (isAbortError(err) || signal?.aborted) {
          throw createAbortError(
            err instanceof Error ? err.message : 'Operation cancelled',
          );
        }
        result = {
          ok: false,
          status: 0,
          error: err instanceof Error ? err.message : 'Network request failed',
        };
      }

      if (result.ok) {
        const activePool = currentKeys.filter(
          (k) => k.enabled && k.status !== 'invalid',
        );
        updateKey(candidate.id, {
          status: 'healthy',
          usageCount: candidate.usageCount + 1,
          lastUsedAt: Date.now(),
          cooldownUntil: null,
          lastError: null,
        });

        if (currentSettings.mode === 'round-robin' && activePool.length > 0) {
          const usedPoolIdx = activePool.findIndex((k) => k.id === candidate.id);
          const nextIdx =
            usedPoolIdx >= 0
              ? (usedPoolIdx + 1) % activePool.length
              : nextRoundRobinIndex;
          currentSettings = { ...currentSettings, roundRobinIndex: nextIdx };
          callbacks?.onSettingsChange?.({ ...currentSettings });
        }

        callbacks?.onEvent?.({
          type: 'success',
          keyId: candidate.id,
          keyLabel: candidate.label,
          status: result.status,
          message: `Succeeded with ${candidate.label}`,
        });

        return result.data as T;
      }

      const status = result.status;
      const errorMsg = result.error || `Request failed with HTTP ${status}`;
      lastError = errorMsg;
      lastStatus = status;

      if (status === 429) {
        hadRetryableFailure = true;
        const cooldownSec =
          result.retryAfterSec && result.retryAfterSec > 0
            ? result.retryAfterSec
            : currentSettings.cooldownSeconds || DEFAULT_POOL_SETTINGS.cooldownSeconds;
        const cooldownUntil = Date.now() + cooldownSec * 1000;

        updateKey(candidate.id, {
          status: 'rate_limited',
          cooldownUntil,
          lastError: errorMsg,
        });

        callbacks?.onEvent?.({
          type: 'rate_limit',
          keyId: candidate.id,
          keyLabel: candidate.label,
          status: 429,
          message: `${candidate.label} hit rate limit (cooldown ${cooldownSec}s)`,
        });

        if (hasNext) {
          const nextCandidate = candidates[i + 1];
          callbacks?.onEvent?.({
            type: 'fallback',
            keyId: nextCandidate.id,
            keyLabel: nextCandidate.label,
            status: 429,
            message: `Switching from ${candidate.label} to ${nextCandidate.label}`,
          });
          continue;
        }
        break;
      }

      if (status === 401 || status === 403 || isInvalidApiKey400(status, errorMsg)) {
        updateKey(candidate.id, {
          status: 'invalid',
          cooldownUntil: null,
          lastError: errorMsg,
        });

        callbacks?.onEvent?.({
          type: 'error',
          keyId: candidate.id,
          keyLabel: candidate.label,
          status,
          message: `${candidate.label} is invalid or unauthorized`,
        });

        if (hasNext) {
          const nextCandidate = candidates[i + 1];
          callbacks?.onEvent?.({
            type: 'fallback',
            keyId: nextCandidate.id,
            keyLabel: nextCandidate.label,
            status,
            message: `Switching from ${candidate.label} to ${nextCandidate.label}`,
          });
          continue;
        }
        break;
      }

      if (isTransientRetryableStatus(status)) {
        hadRetryableFailure = true;
        updateKey(candidate.id, {
          lastError: errorMsg,
        });

        callbacks?.onEvent?.({
          type: 'error',
          keyId: candidate.id,
          keyLabel: candidate.label,
          status,
          message: `${candidate.label} received transient error (${status || 'network'})`,
        });

        if (hasNext) {
          const nextCandidate = candidates[i + 1];
          callbacks?.onEvent?.({
            type: 'fallback',
            keyId: nextCandidate.id,
            keyLabel: nextCandidate.label,
            status,
            message: `Falling back to ${nextCandidate.label}`,
          });
          continue;
        }
        break;
      }

      // Non-retriable client error (e.g. 400 invalid model / invalid schema)
      updateKey(candidate.id, { lastError: errorMsg });
      callbacks?.onEvent?.({
        type: 'error',
        keyId: candidate.id,
        keyLabel: candidate.label,
        status,
        message: errorMsg,
      });
      throw new Error(errorMsg);
    }

    // Check if we can retry with exponential backoff
    const remainingEnabledValid = currentKeys.some(
      (k) => k.enabled && k.status !== 'invalid',
    );
    if (!hadRetryableFailure || !remainingEnabledValid || round >= maxRetryRounds) {
      break;
    }

    const attempt = round + 1;
    const delayMs =
      retryDelaysMs[round] ??
      retryDelaysMs[retryDelaysMs.length - 1] ??
      2000;
    const initialSec = Math.max(1, Math.ceil(delayMs / 1000));

    callbacks?.onEvent?.({
      type: 'retry',
      keyId: lastKeyId,
      keyLabel: lastKeyLabel,
      status: lastStatus,
      message: `Retrying (${attempt}/${maxRetryRounds}) in ${initialSec}s`,
    });

    await sleepWithCountdown(delayMs, signal, (remainingSec) => {
      options?.onRetryCountdown?.({
        attempt,
        maxAttempts: maxRetryRounds,
        remainingSec,
        reason: lastError,
        status: lastStatus,
      });
    });
  }

  if (currentSettings.mode === 'round-robin') {
    currentSettings = { ...currentSettings, roundRobinIndex: lastNextRRIndex };
    callbacks?.onSettingsChange?.({ ...currentSettings });
  }

  throw new Error(lastError);
}

export async function testApiKey(
  key: string,
): Promise<{ ok: boolean; status: number; latencyMs: number; error?: string }> {
  const trimmed = key.trim();
  if (!trimmed) {
    return { ok: false, status: 400, latencyMs: 0, error: 'API key is empty' };
  }

  const startedAt = Date.now();
  try {
    const res = await fetch('/api/test-key', {
      method: 'POST',
      headers: {
        'x-gemini-api-key': trimmed,
      },
    });
    const data = (await res.json()) as {
      ok?: boolean;
      status?: number;
      latencyMs?: number;
      error?: string;
    };
    return {
      ok: Boolean(data.ok),
      status: typeof data.status === 'number' ? data.status : res.status,
      latencyMs:
        typeof data.latencyMs === 'number'
          ? data.latencyMs
          : Math.max(0, Date.now() - startedAt),
      error: data.error,
    };
  } catch (err) {
    return {
      ok: false,
      status: 0,
      latencyMs: Math.max(0, Date.now() - startedAt),
      error: err instanceof Error ? err.message : 'Network error',
    };
  }
}
