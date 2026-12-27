import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { SubtitleCue } from '../types/subtitle';
import {
  clearAllSubtitleCache,
  computeVideoFingerprint,
  deleteCachedSubtitle,
  getCachedSubtitleByFingerprint,
  getLastActiveCachedSubtitle,
  loadSubtitleCache,
  MAX_CACHED_SUBTITLES,
  SUBTITLE_CACHE_STORAGE_KEY,
  updateCachedSubtitleCues,
  upsertCachedSubtitle,
  type CachedSubtitleEntry,
} from '../services/subtitleCache';

class MemoryStorage implements Storage {
  private map = new Map<string, string>();
  public maxBytes: number | null = null;

  get length(): number {
    return this.map.size;
  }

  clear(): void {
    this.map.clear();
  }

  getItem(key: string): string | null {
    return this.map.has(key) ? this.map.get(key)! : null;
  }

  key(index: number): string | null {
    return Array.from(this.map.keys())[index] ?? null;
  }

  removeItem(key: string): void {
    this.map.delete(key);
  }

  setItem(key: string, value: string): void {
    if (this.maxBytes !== null && value.length > this.maxBytes) {
      const err = new Error('QuotaExceededError');
      err.name = 'QuotaExceededError';
      throw err;
    }
    this.map.set(key, value);
  }
}

function makeCue(id: string, word: string, start = 0, end = 0.5): SubtitleCue {
  return {
    id,
    start,
    end,
    direction: 'ltr',
    words: [{ id: `w_${id}`, word, start, end }],
  };
}

function makeEntry(
  fingerprint: string,
  overrides: Partial<CachedSubtitleEntry> = {},
): CachedSubtitleEntry {
  const now = 1_700_000_000_000;
  return {
    fingerprint,
    fileName: `${fingerprint}.mp4`,
    fileSize: 1024,
    duration: 12.5,
    cues: [makeCue('c1', 'Hello')],
    model: 'gemini-4-helium',
    mode: 'transcribe',
    targetLanguage: 'fa',
    tone: 'colloquial',
    aspectRatio: '9:16',
    fitMode: 'cover',
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

describe('subtitleCache', () => {
  let memStorage: MemoryStorage;

  beforeEach(() => {
    memStorage = new MemoryStorage();
    vi.stubGlobal('localStorage', memStorage);
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  describe('computeVideoFingerprint', () => {
    it('produces identical fingerprints for identical bytes even when renamed', async () => {
      const bytes = new Uint8Array(200_000);
      for (let i = 0; i < bytes.length; i++) {
        bytes[i] = (i * 31) & 0xff;
      }

      const fileA = new File([bytes], 'clip_original.mp4', { type: 'video/mp4' });
      const fileB = new File([bytes], 'renamed_copy_final.mp4', { type: 'video/mp4' });

      const fpA = await computeVideoFingerprint(fileA);
      const fpB = await computeVideoFingerprint(fileB);

      expect(fpA).toBe(fpB);
      expect(fpA.startsWith('v1_200000_')).toBe(true);
    });

    it('produces distinct fingerprints for different files with the exact same name', async () => {
      const bytes1 = new Uint8Array(150_000).fill(1);
      const bytes2 = new Uint8Array(150_000).fill(1);
      bytes2[bytes2.length - 10] = 99; // difference in tail 64KB

      const file1 = new File([bytes1], 'video.mp4', { type: 'video/mp4' });
      const file2 = new File([bytes2], 'video.mp4', { type: 'video/mp4' });

      const fp1 = await computeVideoFingerprint(file1);
      const fp2 = await computeVideoFingerprint(file2);

      expect(fp1).not.toBe(fp2);
    });
  });

  describe('upsert, lookup, and manual cue updates', () => {
    it('stores entries, tracks lastActive, and persists manual edits', () => {
      const entry = makeEntry('fp_demo');
      upsertCachedSubtitle(entry, true);

      const active = getLastActiveCachedSubtitle();
      expect(active).not.toBeNull();
      expect(active?.fingerprint).toBe('fp_demo');
      expect(active?.cues[0].words[0].word).toBe('Hello');

      const editedCues = [makeCue('c1', 'EditedWord', 0.1, 0.8)];
      updateCachedSubtitleCues('fp_demo', editedCues, {
        aspectRatio: '16:9',
        fitMode: 'blur',
      });

      const reloaded = getCachedSubtitleByFingerprint('fp_demo');
      expect(reloaded?.cues[0].words[0].word).toBe('EditedWord');
      expect(reloaded?.aspectRatio).toBe('16:9');
      expect(reloaded?.fitMode).toBe('blur');
    });
  });

  describe('LRU eviction and QuotaExceededError pruning', () => {
    it('evicts oldest entries beyond MAX_CACHED_SUBTITLES (30)', () => {
      const baseTime = 1_700_000_000_000;
      for (let i = 0; i < MAX_CACHED_SUBTITLES + 5; i++) {
        upsertCachedSubtitle(
          makeEntry(`fp_${i}`, {
            createdAt: baseTime + i * 1000,
            updatedAt: baseTime + i * 1000,
          }),
          true,
        );
      }

      const store = loadSubtitleCache();
      const keys = Object.keys(store.entries);
      expect(keys).toHaveLength(MAX_CACHED_SUBTITLES);
      // Oldest 5 entries (0..4) should be evicted
      expect(store.entries['fp_0']).toBeUndefined();
      expect(store.entries['fp_4']).toBeUndefined();
      // Newest entries remain
      expect(store.entries['fp_5']).toBeDefined();
      expect(store.entries[`fp_${MAX_CACHED_SUBTITLES + 4}`]).toBeDefined();
      expect(store.lastActiveFingerprint).toBe(`fp_${MAX_CACHED_SUBTITLES + 4}`);
    });

    it('prunes oldest entries gracefully when localStorage throws QuotaExceededError', () => {
      const baseTime = 1_700_000_000_000;
      upsertCachedSubtitle(makeEntry('fp_old', { updatedAt: baseTime + 1000 }), false);
      upsertCachedSubtitle(makeEntry('fp_mid', { updatedAt: baseTime + 2000 }), false);

      const twoEntriesSize = memStorage.getItem(SUBTITLE_CACHE_STORAGE_KEY)!.length;
      // Cap storage so 3 entries won't fit, forcing eviction of fp_old
      memStorage.maxBytes = twoEntriesSize + 40;

      upsertCachedSubtitle(makeEntry('fp_new', { updatedAt: baseTime + 3000 }), true);

      const store = loadSubtitleCache();
      expect(store.entries['fp_new']).toBeDefined();
      expect(store.entries['fp_old']).toBeUndefined();
      expect(store.lastActiveFingerprint).toBe('fp_new');
    });
  });

  describe('delete and clear', () => {
    it('deletes an individual entry and falls back lastActive to the next newest entry', () => {
      const baseTime = 1_700_000_000_000;
      upsertCachedSubtitle(makeEntry('fp_1', { updatedAt: baseTime + 1000 }), true);
      upsertCachedSubtitle(makeEntry('fp_2', { updatedAt: baseTime + 2000 }), true);

      deleteCachedSubtitle('fp_2');
      expect(getCachedSubtitleByFingerprint('fp_2')).toBeNull();
      expect(getLastActiveCachedSubtitle()?.fingerprint).toBe('fp_1');

      clearAllSubtitleCache();
      expect(getLastActiveCachedSubtitle()).toBeNull();
      expect(Object.keys(loadSubtitleCache().entries)).toHaveLength(0);
    });

    it('saves, restores, preserves across cue edits, and clears partial checkpoints', () => {
      const checkpoint = {
        completedChunks: 1,
        totalChunks: 3,
        chunkDurationSec: 60,
        words: [{ id: 'w1', word: 'Hello', start: 0, end: 0.5 }],
        detectedLanguage: 'en',
        model: 'gemini-4-helium',
        mode: 'transcribe' as const,
        sourceLanguage: 'auto',
        targetLanguage: 'fa',
        tone: 'colloquial' as const,
        lastError: 'HTTP 503',
      };

      upsertCachedSubtitle(makeEntry('fp_cp', { checkpoint }), true);

      const restored = getLastActiveCachedSubtitle();
      expect(restored?.checkpoint?.completedChunks).toBe(1);
      expect(restored?.checkpoint?.totalChunks).toBe(3);
      expect(restored?.checkpoint?.lastError).toBe('HTTP 503');

      // Manual cue edit without passing checkpoint preserves existing checkpoint
      updateCachedSubtitleCues('fp_cp', [makeCue('c1', 'Edited')]);
      expect(getCachedSubtitleByFingerprint('fp_cp')?.checkpoint?.completedChunks).toBe(1);

      // Explicitly clearing checkpoint sets it to null
      updateCachedSubtitleCues('fp_cp', [makeCue('c1', 'Done')], { checkpoint: null });
      expect(getCachedSubtitleByFingerprint('fp_cp')?.checkpoint).toBeNull();
    });
  });
});
