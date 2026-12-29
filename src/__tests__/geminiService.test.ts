import { afterEach, describe, expect, it, vi } from 'vitest';
import type {
  ApiKeyItem,
  ApiPoolSettings,
  TranscriptionCheckpoint,
  TranscriptionConfig,
} from '../types/subtitle';
import { createApiKeyItem } from '../services/apiKeyPool';
import * as audioExtractor from '../services/audioExtractor';
import {
  buildCuesFromWords,
  DEFAULT_CHUNK_DURATION_SEC,
  DEFAULT_GEMINI_MODEL,
  detectTextDirection,
  getModelSortRank,
  normalizeWordTimestamps,
  TranscriptionPartialError,
  transcribeVideoWithGemini,
} from '../services/geminiService';

describe('geminiService', () => {
  describe('default model & ranking', () => {
    it('uses gemini-4-helium as default model and ranks it highest', () => {
      expect(DEFAULT_GEMINI_MODEL).toBe('gemini-4-helium');
      expect(getModelSortRank('gemini-4-helium')).toBeLessThan(
        getModelSortRank('gemini-flash-latest'),
      );
      expect(getModelSortRank('gemini-flash-latest')).toBeLessThan(
        getModelSortRank('gemini-2.5-flash'),
      );
    });
  });
  describe('detectTextDirection', () => {
    it('detects Persian and Arabic text as rtl', () => {
      expect(detectTextDirection('سلام به استودیو زیرنویس')).toBe('rtl');
      expect(detectTextDirection('زیرنویس هوشمند Subooli')).toBe('rtl');
      expect(detectTextDirection('مرحبا بالعالم')).toBe('rtl');
    });

    it('detects English and numeric text as ltr', () => {
      expect(detectTextDirection('Hello world from Subooli')).toBe('ltr');
      expect(detectTextDirection('12345')).toBe('ltr');
      expect(detectTextDirection('')).toBe('ltr');
    });
  });

  describe('normalizeWordTimestamps', () => {
    it('strips empty words, applies offset, enforces min duration, and removes overlaps', () => {
      const raw = [
        { word: '   ', start: 0.1, end: 0.2 },
        { word: 'سلام', start: 0.5, end: 0.52 }, // shorter than 0.08s
        { word: 'دنیا', start: 0.55, end: 1.0 }, // overlaps previous after min-duration expansion
        { word: 'خوبی؟', start: 0.9, end: 1.2 }, // overlaps previous start/end
      ];

      const normalized = normalizeWordTimestamps(raw, 10, 5);
      expect(normalized).toHaveLength(3);

      expect(normalized[0].word).toBe('سلام');
      expect(normalized[0].start).toBe(10.5);
      expect(normalized[0].end).toBeGreaterThanOrEqual(10.58);

      // Strictly monotonic and non-overlapping
      for (let i = 1; i < normalized.length; i++) {
        expect(normalized[i].start).toBeGreaterThanOrEqual(normalized[i - 1].end);
        expect(normalized[i].end - normalized[i].start).toBeGreaterThanOrEqual(0.079);
      }
    });
  });

  describe('buildCuesFromWords', () => {
    it('groups Persian RTL words respecting maxWordsPerLine and sentence punctuation', () => {
      const words = normalizeWordTimestamps([
        { word: 'سلام', start: 0.0, end: 0.3 },
        { word: 'دوستان', start: 0.35, end: 0.7 },
        { word: 'عزیز!', start: 0.75, end: 1.0 },
        { word: 'امروز', start: 1.05, end: 1.3 },
        { word: 'قراره', start: 1.35, end: 1.6 },
        { word: 'زیرنویس', start: 1.65, end: 2.0 },
        { word: 'بسازیم', start: 2.05, end: 2.4 },
      ]);

      const cues = buildCuesFromWords(words, 4);
      expect(cues).toHaveLength(2);
      expect(cues[0].direction).toBe('rtl');
      expect(cues[0].words.map((w) => w.word)).toEqual(['سلام', 'دوستان', 'عزیز!']);
      expect(cues[1].direction).toBe('rtl');
      expect(cues[1].words.map((w) => w.word)).toEqual([
        'امروز',
        'قراره',
        'زیرنویس',
        'بسازیم',
      ]);
    });

    it('splits English LTR cues on natural speech pauses (> 0.65s) and maxWordsPerLine', () => {
      const words = normalizeWordTimestamps([
        { word: 'Create', start: 0.0, end: 0.3 },
        { word: 'stunning', start: 0.35, end: 0.7 },
        // 0.9s pause triggers split before reaching maxWordsPerLine=5
        { word: 'word', start: 1.6, end: 1.9 },
        { word: 'by', start: 1.95, end: 2.1 },
        { word: 'word', start: 2.15, end: 2.4 },
        { word: 'captions', start: 2.45, end: 2.8 },
      ]);

      const cues = buildCuesFromWords(words, 3);
      expect(cues).toHaveLength(3);
      expect(cues[0].direction).toBe('ltr');
      expect(cues[0].words.map((w) => w.word)).toEqual(['Create', 'stunning']);
      expect(cues[1].words.map((w) => w.word)).toEqual(['word', 'by', 'word']);
      expect(cues[2].words.map((w) => w.word)).toEqual(['captions']);
      expect(cues[0].start).toBe(0);
      expect(cues[0].end).toBe(0.7);
    });
  });

  describe('resumable chunk checkpointing', () => {
    afterEach(() => {
      vi.restoreAllMocks();
      vi.unstubAllGlobals();
    });

    it('preserves chunk 1 via onChunkComplete + TranscriptionPartialError when chunk 2 fails, then resumes ONLY chunk 2', async () => {
      expect(DEFAULT_CHUNK_DURATION_SEC).toBe(60);

      const extractSpy = vi.spyOn(audioExtractor, 'extractAudioChunks').mockResolvedValue({
        totalDurationSec: 230,
        chunks: [
          {
            index: 0,
            startOffsetSec: 0,
            durationSec: 120,
            wavBase64: 'Q0hVTksx',
            mimeType: 'audio/wav',
          },
          {
            index: 1,
            startOffsetSec: 120,
            durationSec: 50,
            wavBase64: 'Q0hVTksy',
            mimeType: 'audio/wav',
          },
        ],
      });

      const fetchedDataPayloads: string[] = [];
      const fetchedPrompts: string[] = [];
      let failChunk2 = true;

      const mockFetch = vi.fn(async (_url: string, init?: RequestInit) => {
        const body = JSON.parse(String(init?.body ?? '{}')) as {
          contents?: Array<{
            parts?: Array<{ text?: string; inlineData?: { data?: string } }>;
          }>;
        };
        const promptText = body.contents?.[0]?.parts?.[0]?.text ?? '';
        fetchedPrompts.push(promptText);
        const audioData = body.contents?.[0]?.parts?.[1]?.inlineData?.data ?? '';
        fetchedDataPayloads.push(audioData);

        if (audioData === 'Q0hVTksx') {
          return new Response(
            JSON.stringify({
              candidates: [
                {
                  content: {
                    parts: [
                      {
                        text: JSON.stringify({
                          language: 'en',
                          direction: 'ltr',
                          words: [
                            { word: 'Hello', start: 0.5, end: 1.0 },
                            { word: 'world.', start: 1.1, end: 1.6 },
                          ],
                        }),
                      },
                    ],
                  },
                },
              ],
            }),
            { status: 200, headers: { 'Content-Type': 'application/json' } },
          );
        }

        if (failChunk2) {
          return new Response(
            JSON.stringify({ error: { message: 'Upstream 503 overload' } }),
            { status: 503, headers: { 'Content-Type': 'application/json' } },
          );
        }

        return new Response(
          JSON.stringify({
            candidates: [
              {
                content: {
                  parts: [
                    {
                      text: JSON.stringify({
                        language: 'en',
                        direction: 'ltr',
                        words: [
                          { word: 'Second', start: 0.2, end: 0.7 },
                          { word: 'part!', start: 0.8, end: 1.3 },
                        ],
                      }),
                    },
                  ],
                },
              },
            ],
          }),
          { status: 200, headers: { 'Content-Type': 'application/json' } },
        );
      });

      vi.stubGlobal('fetch', mockFetch);

      const file = new File([new Uint8Array(16)], 'long.mp4', { type: 'video/mp4' });
      const config: TranscriptionConfig = {
        model: DEFAULT_GEMINI_MODEL,
        mode: 'transcribe',
        sourceLanguage: 'en',
        targetLanguage: 'fa',
        tone: 'colloquial',
        maxWordsPerLine: 4,
        chunkDurationSec: 120,
      };
      const keys: ApiKeyItem[] = [createApiKeyItem('AIzaTestKey1', 'Key 1')];
      const settings: ApiPoolSettings = {
        mode: 'fallback',
        roundRobinIndex: 0,
        cooldownSeconds: 60,
      };

      const savedCheckpoints: TranscriptionCheckpoint[] = [];
      let partialErr: TranscriptionPartialError | null = null;

      try {
        await transcribeVideoWithGemini(file, config, keys, settings, {
          maxRetryRounds: 1,
          retryDelaysMs: [10],
          onChunkComplete: (cp) => savedCheckpoints.push(cp),
        });
      } catch (err) {
        if (err instanceof TranscriptionPartialError) {
          partialErr = err;
        } else {
          throw err;
        }
      }

      expect(extractSpy).toHaveBeenCalledWith(file, 120, expect.any(Function));
      expect(fetchedPrompts[0]).toContain('Detect the exact spoken language automatically.');
      expect(fetchedPrompts[0]).not.toContain('The spoken language in the audio is English');
      expect(savedCheckpoints).toHaveLength(1);
      expect(savedCheckpoints[0].chunkDurationSec).toBe(120);
      expect(savedCheckpoints[0].completedChunks).toBe(1);
      expect(savedCheckpoints[0].totalChunks).toBe(2);
      expect(partialErr).not.toBeNull();
      expect(partialErr?.aborted).toBe(false);
      expect(partialErr?.checkpoint.completedChunks).toBe(1);
      expect(partialErr?.checkpoint.lastError).toContain('503');
      expect(partialErr?.partialCues).toHaveLength(1);
      expect(partialErr?.partialCues[0].words.map((w) => w.word)).toEqual([
        'Hello',
        'world.',
      ]);

      // Resume: now chunk 2 succeeds, and chunk 1 must NOT be re-fetched!
      fetchedDataPayloads.length = 0;
      failChunk2 = false;

      const resumed = await transcribeVideoWithGemini(file, config, keys, settings, {
        resumeCheckpoint: partialErr!.checkpoint,
        maxRetryRounds: 1,
        retryDelaysMs: [10],
      });

      expect(fetchedDataPayloads).toEqual(['Q0hVTksy']);
      expect(resumed.words.map((w) => w.word)).toEqual([
        'Hello',
        'world.',
        'Second',
        'part!',
      ]);
      expect(resumed.words[2].start).toBeCloseTo(120.2, 2);
      expect(resumed.cues).toHaveLength(2);
    });
  });
});
