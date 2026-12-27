import { describe, expect, it } from 'vitest';
import type {
  ApiKeyItem,
  ApiPoolSettings,
  KeyExecutionEvent,
} from '../types/subtitle';
import {
  createApiKeyItem,
  executeWithKeyPool,
  getOrderedCandidateKeys,
  isAbortError,
  isKeyAvailable,
  isTransientRetryableStatus,
  parseBulkKeys,
  type RetryCountdownInfo,
} from '../services/apiKeyPool';

function makeKey(
  id: string,
  label: string,
  key: string,
  overrides: Partial<ApiKeyItem> = {},
): ApiKeyItem {
  return {
    ...createApiKeyItem(key, label),
    id,
    ...overrides,
  };
}

describe('apiKeyPool', () => {
  describe('parseBulkKeys', () => {
    it('parses plain, colon-labeled, and pipe-labeled lines while deduplicating and skipping comments', () => {
      const existing = [makeKey('k0', 'Existing', 'AIzaExistingKey0001')];
      const raw = `
        # comment line
        // another comment

        AIzaPlainKey0002
        Personal: AIzaColonKey0003
        Work | AIzaPipeKey0004
        Duplicate Existing: AIzaExistingKey0001
        Duplicate Inline: AIzaPlainKey0002
      `;

      const added = parseBulkKeys(raw, existing);
      expect(added).toHaveLength(3);
      expect(added[0].key).toBe('AIzaPlainKey0002');
      expect(added[0].label).toBe('Key 2');
      expect(added[1].label).toBe('Personal');
      expect(added[1].key).toBe('AIzaColonKey0003');
      expect(added[2].label).toBe('Work');
      expect(added[2].key).toBe('AIzaPipeKey0004');
    });
  });

  describe('Sequential Fallback mode', () => {
    it('falls back on 429, marks key rate_limited with cooldown, and succeeds on next key', async () => {
      let keys: ApiKeyItem[] = [
        makeKey('k1', 'Key 1', 'AIzaKey1'),
        makeKey('k2', 'Key 2', 'AIzaKey2'),
      ];
      const settings: ApiPoolSettings = {
        mode: 'fallback',
        roundRobinIndex: 0,
        cooldownSeconds: 45,
      };
      const events: KeyExecutionEvent[] = [];
      const attempted: string[] = [];

      const result = await executeWithKeyPool(
        keys,
        settings,
        async (apiKey) => {
          attempted.push(apiKey);
          if (apiKey === 'AIzaKey1') {
            return { ok: false, status: 429, retryAfterSec: 30, error: 'Quota exceeded' };
          }
          return { ok: true, status: 200, data: 'ok-from-k2' };
        },
        {
          onKeysChange: (next) => {
            keys = next;
          },
          onEvent: (ev) => events.push(ev),
        },
      );

      expect(result).toBe('ok-from-k2');
      expect(attempted).toEqual(['AIzaKey1', 'AIzaKey2']);
      expect(keys[0].status).toBe('rate_limited');
      expect(keys[0].cooldownUntil).not.toBeNull();
      expect(keys[1].status).toBe('healthy');
      expect(keys[1].usageCount).toBe(1);
      expect(events.some((e) => e.type === 'rate_limit' && e.keyId === 'k1')).toBe(true);
      expect(events.some((e) => e.type === 'fallback' && e.keyId === 'k2')).toBe(true);
    });

    it('falls back on 503 without marking key invalid, and marks 401 key invalid', async () => {
      let keys: ApiKeyItem[] = [
        makeKey('k1', 'Key 1', 'AIzaKey1'),
        makeKey('k2', 'Key 2', 'AIzaKey2'),
        makeKey('k3', 'Key 3', 'AIzaKey3'),
      ];
      const settings: ApiPoolSettings = {
        mode: 'fallback',
        roundRobinIndex: 0,
        cooldownSeconds: 60,
      };

      const data = await executeWithKeyPool(
        keys,
        settings,
        async (apiKey) => {
          if (apiKey === 'AIzaKey1') {
            return { ok: false, status: 503, error: 'Service unavailable' };
          }
          if (apiKey === 'AIzaKey2') {
            return { ok: false, status: 401, error: 'Unauthorized' };
          }
          return { ok: true, status: 200, data: 'recovered' };
        },
        {
          onKeysChange: (next) => {
            keys = next;
          },
        },
      );

      expect(data).toBe('recovered');
      expect(keys[0].status).not.toBe('invalid');
      expect(keys[1].status).toBe('invalid');
      expect(keys[2].status).toBe('healthy');
    });
  });

  describe('Round-Robin mode', () => {
    it('rotates across consecutive calls and falls back when the active key hits 429', async () => {
      let keys: ApiKeyItem[] = [
        makeKey('k1', 'Key 1', 'AIzaKey1'),
        makeKey('k2', 'Key 2', 'AIzaKey2'),
        makeKey('k3', 'Key 3', 'AIzaKey3'),
      ];
      let settings: ApiPoolSettings = {
        mode: 'round-robin',
        roundRobinIndex: 0,
        cooldownSeconds: 60,
      };

      const usedOrder: string[] = [];

      // Call 1 -> Key 1
      await executeWithKeyPool(
        keys,
        settings,
        async (apiKey) => {
          usedOrder.push(apiKey);
          return { ok: true, status: 200, data: 1 };
        },
        {
          onKeysChange: (next) => {
            keys = next;
          },
          onSettingsChange: (next) => {
            settings = next;
          },
        },
      );
      expect(settings.roundRobinIndex).toBe(1);

      // Call 2 -> Key 2 hits 429, should fall back to Key 3
      const second = await executeWithKeyPool(
        keys,
        settings,
        async (apiKey) => {
          usedOrder.push(apiKey);
          if (apiKey === 'AIzaKey2') {
            return { ok: false, status: 429, error: 'Too many requests' };
          }
          return { ok: true, status: 200, data: 2 };
        },
        {
          onKeysChange: (next) => {
            keys = next;
          },
          onSettingsChange: (next) => {
            settings = next;
          },
        },
      );

      expect(second).toBe(2);
      expect(usedOrder).toEqual(['AIzaKey1', 'AIzaKey2', 'AIzaKey3']);
      expect(keys[1].status).toBe('rate_limited');
      // After Key 3 succeeded (index 2), next round-robin index wraps to 0 (Key 1)
      expect(settings.roundRobinIndex).toBe(0);
    });
  });

  describe('Cooldown expiry & last-resort ordering', () => {
    it('skips cooling-down keys until cooldown expires, then recovers automatically', () => {
      const now = 1_700_000_000_000;
      const k1 = makeKey('k1', 'Key 1', 'AIzaKey1', {
        status: 'rate_limited',
        cooldownUntil: now + 30_000,
      });
      const k2 = makeKey('k2', 'Key 2', 'AIzaKey2');
      const settings: ApiPoolSettings = {
        mode: 'fallback',
        roundRobinIndex: 0,
        cooldownSeconds: 60,
      };

      expect(isKeyAvailable(k1, now)).toBe(false);
      expect(isKeyAvailable(k1, now + 30_000)).toBe(true);

      const beforeExpiry = getOrderedCandidateKeys([k1, k2], settings, now);
      expect(beforeExpiry.candidates.map((k) => k.id)).toEqual(['k2']);

      const afterExpiry = getOrderedCandidateKeys([k1, k2], settings, now + 31_000);
      expect(afterExpiry.candidates.map((k) => k.id)).toEqual(['k1', 'k2']);
    });

    it('returns cooling-down keys sorted by earliest cooldownUntil if all keys are cooling down', () => {
      const now = 1_700_000_000_000;
      const k1 = makeKey('k1', 'Key 1', 'AIzaKey1', {
        status: 'rate_limited',
        cooldownUntil: now + 50_000,
      });
      const k2 = makeKey('k2', 'Key 2', 'AIzaKey2', {
        status: 'rate_limited',
        cooldownUntil: now + 10_000,
      });
      const settings: ApiPoolSettings = {
        mode: 'fallback',
        roundRobinIndex: 0,
        cooldownSeconds: 60,
      };

      const result = getOrderedCandidateKeys([k1, k2], settings, now);
      expect(result.candidates.map((k) => k.id)).toEqual(['k2', 'k1']);
    });
  });

  describe('Auto-retry with exponential backoff and AbortSignal', () => {
    it('identifies transient retryable HTTP statuses accurately', () => {
      expect(isTransientRetryableStatus(0)).toBe(true);
      expect(isTransientRetryableStatus(408)).toBe(true);
      expect(isTransientRetryableStatus(429)).toBe(true);
      expect(isTransientRetryableStatus(500)).toBe(true);
      expect(isTransientRetryableStatus(502)).toBe(true);
      expect(isTransientRetryableStatus(503)).toBe(true);
      expect(isTransientRetryableStatus(504)).toBe(true);
      expect(isTransientRetryableStatus(400)).toBe(false);
      expect(isTransientRetryableStatus(401)).toBe(false);
      expect(isTransientRetryableStatus(403)).toBe(false);
      expect(isTransientRetryableStatus(404)).toBe(false);
    });

    it('retries across rounds on 503 with backoff and recovers on a later round', async () => {
      const keys = [makeKey('k1', 'Key 1', 'AIzaKey1')];
      const settings: ApiPoolSettings = {
        mode: 'fallback',
        roundRobinIndex: 0,
        cooldownSeconds: 60,
      };
      const events: KeyExecutionEvent[] = [];
      const countdowns: RetryCountdownInfo[] = [];
      let calls = 0;

      const result = await executeWithKeyPool(
        keys,
        settings,
        async () => {
          calls += 1;
          if (calls <= 2) {
            return { ok: false, status: 503, error: 'Model overloaded' };
          }
          return { ok: true, status: 200, data: 'recovered-after-retry' };
        },
        { onEvent: (ev) => events.push(ev) },
        {
          maxRetryRounds: 3,
          retryDelaysMs: [15, 25, 35],
          onRetryCountdown: (info) => countdowns.push(info),
        },
      );

      expect(result).toBe('recovered-after-retry');
      expect(calls).toBe(3);
      expect(events.filter((e) => e.type === 'retry')).toHaveLength(2);
      expect(countdowns.map((c) => c.attempt)).toEqual([1, 2]);
      expect(countdowns[0].maxAttempts).toBe(3);
      expect(countdowns[0].status).toBe(503);
    });

    it('fails immediately without retrying on permanent 401/403 errors', async () => {
      const keys = [
        makeKey('k1', 'Key 1', 'AIzaKey1'),
        makeKey('k2', 'Key 2', 'AIzaKey2'),
      ];
      const settings: ApiPoolSettings = {
        mode: 'fallback',
        roundRobinIndex: 0,
        cooldownSeconds: 60,
      };
      const countdowns: RetryCountdownInfo[] = [];
      let calls = 0;

      await expect(
        executeWithKeyPool(
          keys,
          settings,
          async () => {
            calls += 1;
            return { ok: false, status: 401, error: 'Invalid API key' };
          },
          undefined,
          {
            maxRetryRounds: 3,
            retryDelaysMs: [5000, 10000],
            onRetryCountdown: (info) => countdowns.push(info),
          },
        ),
      ).rejects.toThrow('Invalid API key');

      expect(calls).toBe(2); // Tried each key once, zero retry rounds
      expect(countdowns).toHaveLength(0);
    });

    it('aborts immediately during backoff sleep when AbortSignal fires', async () => {
      const keys = [makeKey('k1', 'Key 1', 'AIzaKey1')];
      const settings: ApiPoolSettings = {
        mode: 'fallback',
        roundRobinIndex: 0,
        cooldownSeconds: 60,
      };
      const controller = new AbortController();
      const startedAt = Date.now();

      const promise = executeWithKeyPool(
        keys,
        settings,
        async () => ({ ok: false, status: 503, error: 'Temporarily unavailable' }),
        undefined,
        {
          maxRetryRounds: 3,
          retryDelaysMs: [10_000, 20_000],
          signal: controller.signal,
          onRetryCountdown: () => {
            // Abort immediately once backoff wait begins
            setTimeout(() => controller.abort(), 20);
          },
        },
      );

      let caught: unknown;
      try {
        await promise;
      } catch (err) {
        caught = err;
      }

      const elapsed = Date.now() - startedAt;
      expect(isAbortError(caught)).toBe(true);
      expect(elapsed).toBeLessThan(1000);
    });
  });
});
