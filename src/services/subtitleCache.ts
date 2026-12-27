import type {
  AspectRatioMode,
  SubtitleCue,
  TranscriptionCheckpoint,
  TranscriptionMode,
  TranslationTone,
  VideoFitMode,
} from '../types/subtitle';

export const SUBTITLE_CACHE_STORAGE_KEY = 'subooli_subtitle_cache_v1';
export const MAX_CACHED_SUBTITLES = 30;

const FINGERPRINT_SLICE_BYTES = 64 * 1024; // 64 KB head + 64 KB tail

export interface CachedSubtitleEntry {
  fingerprint: string;
  fileName: string;
  fileSize: number;
  duration: number;
  cues: SubtitleCue[];
  model: string;
  mode: TranscriptionMode;
  targetLanguage: string;
  tone: TranslationTone;
  aspectRatio: AspectRatioMode;
  fitMode: VideoFitMode;
  checkpoint?: TranscriptionCheckpoint | null;
  createdAt: number;
  updatedAt: number;
}

export interface SubtitleCacheStore {
  lastActiveFingerprint: string | null;
  entries: Record<string, CachedSubtitleEntry>;
}

function getSafeStorage(): Storage | null {
  try {
    if (typeof localStorage === 'undefined') return null;
    return localStorage;
  } catch {
    return null;
  }
}

function bytesToHex(bytes: Uint8Array): string {
  let out = '';
  for (let i = 0; i < bytes.length; i++) {
    out += bytes[i].toString(16).padStart(2, '0');
  }
  return out;
}

/**
 * Deterministic pure-JS 64-bit FNV-1a fallback when crypto.subtle is unavailable
 * (e.g., insecure HTTP context or stripped runtime).
 */
function fnv1a64Hex(bytes: Uint8Array): string {
  let h1 = 0x811c9dc5;
  let h2 = 0x050c5d1f;
  for (let i = 0; i < bytes.length; i++) {
    const b = bytes[i];
    h1 ^= b;
    h1 = Math.imul(h1, 0x01000193) >>> 0;
    h2 ^= b ^ (i & 0xff);
    h2 = Math.imul(h2, 0x01000193) >>> 0;
  }
  return (
    h1.toString(16).padStart(8, '0') +
    h2.toString(16).padStart(8, '0')
  );
}

/**
 * Computes a fast (<5ms even for multi-GB videos) content fingerprint combining
 * file.size + SHA-256 of the first 64KB and last 64KB of the file.
 * Does NOT depend on file.name so renamed copies of the same video still match.
 */
export async function computeVideoFingerprint(file: File): Promise<string> {
  const size = file.size;
  let sampleBytes: Uint8Array;

  if (size <= FINGERPRINT_SLICE_BYTES * 2) {
    const fullBuffer = await file.arrayBuffer();
    sampleBytes = new Uint8Array(fullBuffer);
  } else {
    const [headBuffer, tailBuffer] = await Promise.all([
      file.slice(0, FINGERPRINT_SLICE_BYTES).arrayBuffer(),
      file.slice(size - FINGERPRINT_SLICE_BYTES, size).arrayBuffer(),
    ]);
    const head = new Uint8Array(headBuffer);
    const tail = new Uint8Array(tailBuffer);
    sampleBytes = new Uint8Array(head.length + tail.length);
    sampleBytes.set(head, 0);
    sampleBytes.set(tail, head.length);
  }

  let digestHex: string;
  if (
    typeof crypto !== 'undefined' &&
    crypto.subtle &&
    typeof crypto.subtle.digest === 'function'
  ) {
    try {
      const digestInput = sampleBytes.slice();
      const hashBuffer = await crypto.subtle.digest('SHA-256', digestInput);
      digestHex = bytesToHex(new Uint8Array(hashBuffer));
    } catch {
      digestHex = fnv1a64Hex(sampleBytes);
    }
  } else {
    digestHex = fnv1a64Hex(sampleBytes);
  }

  return `v1_${size}_${digestHex}`;
}

function isValidCachedEntry(raw: unknown): raw is CachedSubtitleEntry {
  if (!raw || typeof raw !== 'object') return false;
  const obj = raw as Partial<CachedSubtitleEntry>;
  return (
    typeof obj.fingerprint === 'string' &&
    obj.fingerprint.length > 0 &&
    typeof obj.fileName === 'string' &&
    Array.isArray(obj.cues)
  );
}

export function loadSubtitleCache(): SubtitleCacheStore {
  const storage = getSafeStorage();
  if (!storage) {
    return { lastActiveFingerprint: null, entries: {} };
  }

  try {
    const raw = storage.getItem(SUBTITLE_CACHE_STORAGE_KEY);
    if (!raw) {
      return { lastActiveFingerprint: null, entries: {} };
    }
    const parsed = JSON.parse(raw) as Partial<SubtitleCacheStore>;
    const rawEntries =
      parsed && parsed.entries && typeof parsed.entries === 'object'
        ? parsed.entries
        : {};

    const cleanEntries: Record<string, CachedSubtitleEntry> = {};
    for (const [key, value] of Object.entries(rawEntries)) {
      if (isValidCachedEntry(value)) {
        cleanEntries[key] = value;
      }
    }

    const lastActive =
      typeof parsed.lastActiveFingerprint === 'string' &&
      cleanEntries[parsed.lastActiveFingerprint]
        ? parsed.lastActiveFingerprint
        : null;

    return {
      lastActiveFingerprint: lastActive,
      entries: cleanEntries,
    };
  } catch {
    return { lastActiveFingerprint: null, entries: {} };
  }
}

function enforceLruCap(
  store: SubtitleCacheStore,
  maxEntries: number,
): SubtitleCacheStore {
  const list = Object.values(store.entries);
  if (list.length <= maxEntries) {
    return store;
  }

  list.sort((a, b) => (b.updatedAt || 0) - (a.updatedAt || 0));
  const kept = list.slice(0, maxEntries);
  const nextEntries: Record<string, CachedSubtitleEntry> = {};
  for (const item of kept) {
    nextEntries[item.fingerprint] = item;
  }

  return {
    lastActiveFingerprint:
      store.lastActiveFingerprint && nextEntries[store.lastActiveFingerprint]
        ? store.lastActiveFingerprint
        : null,
    entries: nextEntries,
  };
}

function persistSubtitleCache(store: SubtitleCacheStore): void {
  const storage = getSafeStorage();
  if (!storage) return;

  let working = enforceLruCap(store, MAX_CACHED_SUBTITLES);

  while (true) {
    try {
      storage.setItem(SUBTITLE_CACHE_STORAGE_KEY, JSON.stringify(working));
      return;
    } catch {
      // Gracefully prune oldest entry on QuotaExceededError and retry
      const list = Object.values(working.entries);
      if (list.length <= 1) {
        try {
          if (list.length === 1) {
            storage.setItem(
              SUBTITLE_CACHE_STORAGE_KEY,
              JSON.stringify({ lastActiveFingerprint: null, entries: {} }),
            );
          }
        } catch {
          // Give up silently if storage is completely unusable
        }
        return;
      }

      // Sort oldest first; prefer evicting non-active entries first
      list.sort((a, b) => {
        const aIsActive = a.fingerprint === working.lastActiveFingerprint ? 1 : 0;
        const bIsActive = b.fingerprint === working.lastActiveFingerprint ? 1 : 0;
        if (aIsActive !== bIsActive) return aIsActive - bIsActive;
        return (a.updatedAt || 0) - (b.updatedAt || 0);
      });

      const victim = list[0];
      const nextEntries = { ...working.entries };
      delete nextEntries[victim.fingerprint];
      working = {
        lastActiveFingerprint:
          working.lastActiveFingerprint === victim.fingerprint
            ? null
            : working.lastActiveFingerprint,
        entries: nextEntries,
      };
    }
  }
}

export function getLastActiveCachedSubtitle(): CachedSubtitleEntry | null {
  const store = loadSubtitleCache();
  if (!store.lastActiveFingerprint) return null;
  return store.entries[store.lastActiveFingerprint] ?? null;
}

export function getCachedSubtitleByFingerprint(
  fingerprint: string,
): CachedSubtitleEntry | null {
  if (!fingerprint) return null;
  const store = loadSubtitleCache();
  return store.entries[fingerprint] ?? null;
}

export function upsertCachedSubtitle(
  entry: CachedSubtitleEntry,
  setAsLastActive = true,
): void {
  if (!entry.fingerprint) return;
  const store = loadSubtitleCache();
  const now = Date.now();
  const existing = store.entries[entry.fingerprint];

  const merged: CachedSubtitleEntry = {
    ...entry,
    createdAt: existing?.createdAt ?? entry.createdAt ?? now,
    updatedAt: entry.updatedAt ?? now,
  };

  store.entries[entry.fingerprint] = merged;
  if (setAsLastActive) {
    store.lastActiveFingerprint = entry.fingerprint;
  }

  persistSubtitleCache(store);
}

export function updateCachedSubtitleCues(
  fingerprint: string,
  cues: SubtitleCue[],
  extras?: Partial<
    Pick<CachedSubtitleEntry, 'aspectRatio' | 'fitMode' | 'duration' | 'checkpoint'>
  >,
): void {
  if (!fingerprint) return;
  const store = loadSubtitleCache();
  const existing = store.entries[fingerprint];
  if (!existing) return;

  store.entries[fingerprint] = {
    ...existing,
    ...(extras ?? {}),
    cues,
    updatedAt: Date.now(),
  };

  persistSubtitleCache(store);
}

export function deleteCachedSubtitle(fingerprint: string): void {
  if (!fingerprint) return;
  const store = loadSubtitleCache();
  if (!store.entries[fingerprint]) return;

  delete store.entries[fingerprint];

  if (store.lastActiveFingerprint === fingerprint) {
    const remaining = Object.values(store.entries).sort(
      (a, b) => (b.updatedAt || 0) - (a.updatedAt || 0),
    );
    store.lastActiveFingerprint = remaining[0]?.fingerprint ?? null;
  }

  persistSubtitleCache(store);
}

export function clearAllSubtitleCache(): void {
  const storage = getSafeStorage();
  if (!storage) return;
  try {
    storage.removeItem(SUBTITLE_CACHE_STORAGE_KEY);
  } catch {
    // ignore storage errors
  }
}
