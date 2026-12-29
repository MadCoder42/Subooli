import type {
  ApiKeyItem,
  ApiPoolSettings,
  GeminiModelInfo,
  SubtitleCue,
  TranscriptionCheckpoint,
  TranscriptionConfig,
  TranscriptionProgress,
  WordToken,
} from '../types/subtitle';
import {
  createAbortError,
  DEFAULT_MAX_RETRY_ROUNDS,
  DEFAULT_RETRY_DELAYS_MS,
  executeWithKeyPool,
  isAbortError,
  type KeyPoolCallbacks,
} from './apiKeyPool';
import { extractAudioChunks } from './audioExtractor';

export const DEFAULT_GEMINI_MODEL = 'gemini-4-helium';
export const DEFAULT_CHUNK_DURATION_SEC = 60;

export class TranscriptionPartialError extends Error {
  public readonly checkpoint: TranscriptionCheckpoint;
  public readonly partialCues: SubtitleCue[];
  public readonly aborted: boolean;

  constructor(
    message: string,
    checkpoint: TranscriptionCheckpoint,
    partialCues: SubtitleCue[],
    aborted = false,
  ) {
    super(message);
    this.name = 'TranscriptionPartialError';
    this.checkpoint = checkpoint;
    this.partialCues = partialCues;
    this.aborted = aborted;
  }
}

export interface SupportedLanguageOption {
  code: string;
  nameFa: string;
  nameEn: string;
  nativeName: string;
}

export const SUPPORTED_LANGUAGES: SupportedLanguageOption[] = [
  { code: 'auto', nameFa: 'تشخیص خودکار', nameEn: 'Auto Detect', nativeName: 'Auto' },
  { code: 'fa', nameFa: 'فارسی', nameEn: 'Persian', nativeName: 'فارسی' },
  { code: 'en', nameFa: 'انگلیسی', nameEn: 'English', nativeName: 'English' },
  { code: 'ar', nameFa: 'عربی', nameEn: 'Arabic', nativeName: 'العربية' },
  { code: 'tr', nameFa: 'ترکی', nameEn: 'Turkish', nativeName: 'Türkçe' },
  { code: 'es', nameFa: 'اسپانیایی', nameEn: 'Spanish', nativeName: 'Español' },
  { code: 'fr', nameFa: 'فرانسوی', nameEn: 'French', nativeName: 'Français' },
  { code: 'de', nameFa: 'آلمانی', nameEn: 'German', nativeName: 'Deutsch' },
  { code: 'ru', nameFa: 'روسی', nameEn: 'Russian', nativeName: 'Русский' },
  { code: 'ja', nameFa: 'ژاپنی', nameEn: 'Japanese', nativeName: '日本語' },
  { code: 'ko', nameFa: 'کره‌ای', nameEn: 'Korean', nativeName: '한국어' },
];

const RTL_CHAR_REGEX = /[\u0590-\u08FF\uFB1D-\uFDFF\uFE70-\uFEFF]/g;
const LTR_CHAR_REGEX = /[A-Za-z\u00C0-\u024F\u0400-\u04FF]/g;

/**
 * Detects dominant script direction (RTL for Persian/Arabic/Hebrew, LTR otherwise).
 */
export function detectTextDirection(text: string): 'rtl' | 'ltr' {
  if (!text) return 'ltr';
  const rtlMatches = text.match(RTL_CHAR_REGEX);
  const rtlCount = rtlMatches ? rtlMatches.length : 0;
  if (rtlCount === 0) return 'ltr';

  const ltrMatches = text.match(LTR_CHAR_REGEX);
  const ltrCount = ltrMatches ? ltrMatches.length : 0;
  return rtlCount >= ltrCount ? 'rtl' : 'ltr';
}

function roundTime(seconds: number): number {
  return Math.round(seconds * 1000) / 1000;
}

const MIN_WORD_DURATION = 0.08;

/**
 * Cleans and normalizes raw word-level timestamps:
 * strips empty tokens, applies chunk offset, enforces monotonic order,
 * guarantees minimum duration of 0.08s, and removes overlaps.
 */
export function normalizeWordTimestamps(
  words: Array<{ word: string; start: number; end: number }>,
  offsetSec = 0,
  maxDurationSec?: number,
): WordToken[] {
  const cleaned = words
    .map((item) => ({
      word: typeof item.word === 'string' ? item.word.trim() : '',
      start: Number(item.start),
      end: Number(item.end),
    }))
    .filter((item) => item.word.length > 0 && Number.isFinite(item.start));

  const maxEnd =
    typeof maxDurationSec === 'number' && Number.isFinite(maxDurationSec)
      ? offsetSec + maxDurationSec
      : undefined;

  const result: WordToken[] = [];

  for (let i = 0; i < cleaned.length; i++) {
    const raw = cleaned[i];
    let start = Math.max(0, raw.start) + offsetSec;
    let end = Number.isFinite(raw.end) ? Math.max(0, raw.end) + offsetSec : start + MIN_WORD_DURATION;

    if (result.length > 0) {
      const prev = result[result.length - 1];
      if (start < prev.end) {
        // Trim previous word's end if it still stays above minimum duration
        if (start >= prev.start + MIN_WORD_DURATION) {
          prev.end = roundTime(start);
        } else {
          start = prev.end;
        }
      }
    }

    if (end < start + MIN_WORD_DURATION) {
      end = start + MIN_WORD_DURATION;
    }

    if (maxEnd !== undefined && end > maxEnd) {
      if (start + MIN_WORD_DURATION <= maxEnd) {
        end = maxEnd;
      } else {
        end = start + MIN_WORD_DURATION;
      }
    }

    result.push({
      id: `w_${i}_${Math.round(start * 1000)}`,
      word: raw.word,
      start: roundTime(start),
      end: roundTime(end),
    });
  }

  return result;
}

const SENTENCE_END_REGEX = /[.!?؟…]["'»”)\]]*$/;
const PAUSE_SPLIT_THRESHOLD_SEC = 0.65;

/**
 * Groups word tokens into display cues respecting maxWordsPerLine (1..8),
 * breaking early on natural speech pauses (> 0.65s) or sentence-ending punctuation.
 */
export function buildCuesFromWords(
  words: WordToken[],
  maxWordsPerLine: number,
): SubtitleCue[] {
  if (!words || words.length === 0) return [];

  const limit = Math.max(1, Math.min(8, Math.round(maxWordsPerLine || 4)));
  const cues: SubtitleCue[] = [];
  let buffer: WordToken[] = [];

  const flushBuffer = () => {
    if (buffer.length === 0) return;
    const text = buffer.map((w) => w.word).join(' ');
    const cueIndex = cues.length;
    cues.push({
      id: `cue_${cueIndex}_${Math.round(buffer[0].start * 1000)}`,
      words: buffer,
      start: buffer[0].start,
      end: buffer[buffer.length - 1].end,
      direction: detectTextDirection(text),
    });
    buffer = [];
  };

  for (let i = 0; i < words.length; i++) {
    const word = words[i];
    if (buffer.length > 0) {
      const prev = buffer[buffer.length - 1];
      const gap = word.start - prev.end;
      if (gap > PAUSE_SPLIT_THRESHOLD_SEC) {
        flushBuffer();
      }
    }

    buffer.push(word);

    const endsSentence = SENTENCE_END_REGEX.test(word.word);
    if (buffer.length >= limit || endsSentence) {
      flushBuffer();
    }
  }

  flushBuffer();
  return cues;
}

function parseRetryAfterSeconds(headerValue: string | null): number | undefined {
  if (!headerValue) return undefined;
  const asNum = Number(headerValue);
  if (Number.isFinite(asNum) && asNum > 0) {
    return Math.ceil(asNum);
  }
  const asDate = Date.parse(headerValue);
  if (Number.isFinite(asDate)) {
    const diffSec = Math.ceil((asDate - Date.now()) / 1000);
    return diffSec > 0 ? diffSec : undefined;
  }
  return undefined;
}

function extractApiErrorMessage(body: unknown, fallbackStatus: number): string {
  if (body && typeof body === 'object') {
    const obj = body as { error?: { message?: string } | string };
    if (typeof obj.error === 'string' && obj.error.trim()) {
      return obj.error;
    }
    if (obj.error && typeof obj.error === 'object' && obj.error.message) {
      return obj.error.message;
    }
  }
  return `Gemini API error (HTTP ${fallbackStatus})`;
}

export function getModelSortRank(modelId: string): number {
  const id = modelId.toLowerCase();
  if (id === DEFAULT_GEMINI_MODEL) return 0;
  if (id.startsWith('gemini-4')) return 1;
  if (id === 'gemini-flash-latest') return 2;
  if (id.startsWith('gemini-2.5-flash')) return 3;
  if (id.startsWith('gemini-2.5-pro')) return 4;
  if (id.startsWith('gemini-2.5')) return 5;
  if (id.startsWith('gemini-2.0-flash')) return 6;
  if (id.startsWith('gemini-2.0')) return 7;
  if (id.startsWith('gemini-pro-latest')) return 8;
  if (id.startsWith('gemini-')) return 9;
  return 12;
}

interface RawGeminiModel {
  name?: string;
  displayName?: string;
  description?: string;
  supportedGenerationMethods?: string[];
}

export async function fetchAvailableModels(
  keys: ApiKeyItem[],
  settings: ApiPoolSettings,
  callbacks?: KeyPoolCallbacks,
): Promise<GeminiModelInfo[]> {
  return executeWithKeyPool<GeminiModelInfo[]>(
    keys,
    settings,
    async (apiKey, _item, signal) => {
      const res = await fetch('/api/models', {
        method: 'GET',
        headers: {
          'x-gemini-api-key': apiKey,
        },
        signal,
      });

      const retryAfterSec = parseRetryAfterSeconds(res.headers.get('Retry-After'));
      let body: { models?: RawGeminiModel[]; error?: unknown } = {};
      try {
        body = (await res.json()) as { models?: RawGeminiModel[]; error?: unknown };
      } catch {
        // leave body empty
      }

      if (!res.ok) {
        return {
          ok: false,
          status: res.status,
          retryAfterSec,
          error: extractApiErrorMessage(body, res.status),
        };
      }

      const rawModels = Array.isArray(body.models) ? body.models : [];
      const mapped: GeminiModelInfo[] = rawModels
        .filter((m): m is RawGeminiModel & { name: string } => typeof m.name === 'string')
        .map((m) => {
          const id = m.name.replace(/^models\//, '');
          return {
            id,
            displayName: m.displayName || id,
            description: m.description || '',
            supportedGenerationMethods: Array.isArray(m.supportedGenerationMethods)
              ? m.supportedGenerationMethods
              : [],
          };
        })
        .sort((a, b) => {
          const rankDiff = getModelSortRank(a.id) - getModelSortRank(b.id);
          if (rankDiff !== 0) return rankDiff;
          return a.id.localeCompare(b.id);
        });

      return {
        ok: true,
        status: res.status,
        data: mapped,
      };
    },
    callbacks,
  );
}

function getLanguageEnglishName(code: string): string {
  const found = SUPPORTED_LANGUAGES.find((l) => l.code === code);
  return found ? found.nameEn : code;
}

function buildTranscriptionPrompt(
  config: TranscriptionConfig,
  chunkDurationSec: number,
): string {
  const sourceHint =
    config.mode === 'translate' &&
    config.sourceLanguage &&
    config.sourceLanguage !== 'auto'
      ? `The spoken language in the audio is ${getLanguageEnglishName(config.sourceLanguage)} (${config.sourceLanguage}).`
      : 'Detect the exact spoken language automatically.';

  const durationHint = `This audio clip is ${chunkDurationSec.toFixed(2)} seconds long. Every word's start and end timestamp must be in seconds relative to the start of this clip (0.00 to ${chunkDurationSec.toFixed(2)}).`;

  if (config.mode === 'translate') {
    const targetName = getLanguageEnglishName(config.targetLanguage || 'fa');
    const toneInstruction =
      config.tone === 'colloquial'
        ? config.targetLanguage === 'fa'
          ? 'Use natural, everyday conversational spoken Persian (فارسی محاوره‌ای و روزمره مثل گفتار طبیعی، مثلاً «می‌خوام»، «بگو»، «چطوره») rather than stiff bookish phrasing.'
          : `Use natural, everyday conversational colloquial ${targetName} as spoken in modern social media videos.`
        : config.targetLanguage === 'fa'
          ? 'Use clean, polished formal standard Persian (فارسی رسمی و معیار کتابی، با املا و نیم‌فاصله دقیق).'
          : `Use clean, accurate formal standard ${targetName}.`;

    return [
      'You are an expert audiovisual subtitle translator and word-level timing aligner.',
      sourceHint,
      `Listen carefully to the audio and translate every spoken phrase into ${targetName} (${config.targetLanguage}).`,
      toneInstruction,
      'Output every translated word individually in the `words` array with tight, accurate `start` and `end` timestamps (in seconds) aligned to when the corresponding speech occurs in the audio.',
      'For Persian or Arabic output, use accurate native script, proper spacing and half-space (ZWNJ), never transliterate into Latin characters.',
      'Do not omit spoken content, do not add commentary, and keep timestamps strictly monotonic and non-overlapping.',
      durationHint,
    ].join('\n');
  }

  return [
    'You are an expert speech-to-text transcriber and word-level timestamp aligner.',
    sourceHint,
    'Transcribe the audio verbatim word-by-word in the exact spoken language.',
    'If the spoken language is Persian (Farsi), write accurate Persian script with proper spelling and ZWNJ half-spaces (e.g. «می‌کنم», «می‌شود») and NEVER transliterate Persian into Finglish/Latin.',
    'Output every spoken word individually in the `words` array with precise `start` and `end` timestamps in seconds.',
    'Preserve natural punctuation attached to the end of sentences where appropriate. Do not skip words or hallucinate speech during silence.',
    durationHint,
  ].join('\n');
}

const TRANSCRIPTION_RESPONSE_SCHEMA = {
  type: 'OBJECT',
  properties: {
    language: { type: 'STRING' },
    direction: { type: 'STRING', enum: ['rtl', 'ltr'] },
    words: {
      type: 'ARRAY',
      items: {
        type: 'OBJECT',
        properties: {
          word: { type: 'STRING' },
          start: { type: 'NUMBER' },
          end: { type: 'NUMBER' },
        },
        required: ['word', 'start', 'end'],
      },
    },
  },
  required: ['language', 'direction', 'words'],
};

interface GeminiTranscriptionPayload {
  language?: string;
  direction?: 'rtl' | 'ltr';
  words?: Array<{ word: string; start: number; end: number }>;
}

function parseGeminiJsonOutput(text: string): GeminiTranscriptionPayload {
  const trimmed = text.trim();
  try {
    return JSON.parse(trimmed) as GeminiTranscriptionPayload;
  } catch {
    // Strip markdown code fences if a model wraps JSON in ```json ... ```
    const fenced = trimmed.replace(/^```(?:json)?\s*/i, '').replace(/\s*```$/i, '');
    return JSON.parse(fenced) as GeminiTranscriptionPayload;
  }
}

export interface TranscribeCallbacks extends KeyPoolCallbacks {
  onProgress?: (progress: TranscriptionProgress) => void;
  resumeCheckpoint?: TranscriptionCheckpoint | null;
  signal?: AbortSignal;
  onChunkComplete?: (
    checkpoint: TranscriptionCheckpoint,
    partialCues: SubtitleCue[],
  ) => void;
  maxRetryRounds?: number;
  retryDelaysMs?: number[];
}

export async function transcribeVideoWithGemini(
  file: File,
  config: TranscriptionConfig,
  keys: ApiKeyItem[],
  settings: ApiPoolSettings,
  callbacks?: TranscribeCallbacks,
): Promise<{ cues: SubtitleCue[]; words: WordToken[]; detectedLanguage: string }> {
  const signal = callbacks?.signal;
  if (signal?.aborted) {
    throw createAbortError();
  }

  let latestKeys = keys;
  let latestSettings = settings;
  let activeKeyLabel: string | undefined;

  const emitProgress = (progress: TranscriptionProgress) => {
    callbacks?.onProgress?.({
      ...progress,
      activeKeyLabel: progress.activeKeyLabel ?? activeKeyLabel,
    });
  };

  emitProgress({
    stage: 'extracting',
    progress: 0.02,
    detail: 'Extracting audio track',
  });

  const configuredChunkSec =
    typeof config.chunkDurationSec === 'number' &&
    Number.isFinite(config.chunkDurationSec) &&
    config.chunkDurationSec > 0
      ? config.chunkDurationSec
      : DEFAULT_CHUNK_DURATION_SEC;

  const chunkDurationSec =
    callbacks?.resumeCheckpoint?.chunkDurationSec || configuredChunkSec;

  const { chunks } = await extractAudioChunks(file, chunkDurationSec, (extractP) => {
    emitProgress({
      stage: 'extracting',
      progress: 0.02 + extractP * 0.23,
    });
  });

  if (signal?.aborted) {
    throw createAbortError();
  }

  const resume = callbacks?.resumeCheckpoint ?? null;
  const canResume = Boolean(
    resume &&
      resume.completedChunks > 0 &&
      resume.completedChunks < chunks.length &&
      resume.totalChunks === chunks.length,
  );

  const startChunkIndex = canResume && resume ? resume.completedChunks : 0;
  const allWords: WordToken[] =
    canResume && resume ? resume.words.map((w) => ({ ...w })) : [];

  let detectedLanguage =
    canResume && resume && resume.detectedLanguage
      ? resume.detectedLanguage
      : config.mode === 'translate'
        ? config.targetLanguage
        : 'auto';

  const model = config.model?.trim() || DEFAULT_GEMINI_MODEL;

  let latestCheckpoint: TranscriptionCheckpoint | null =
    canResume && resume
      ? {
          ...resume,
          words: allWords.map((w) => ({ ...w })),
        }
      : null;

  for (let i = startChunkIndex; i < chunks.length; i++) {
    const chunk = chunks[i];
    const baseChunkProgress = 0.25 + (i / chunks.length) * 0.65;

    if (signal?.aborted) {
      if (latestCheckpoint && latestCheckpoint.completedChunks > 0) {
        const partialCues = buildCuesFromWords(allWords, config.maxWordsPerLine);
        throw new TranscriptionPartialError(
          'Transcription cancelled',
          { ...latestCheckpoint, lastError: 'Transcription cancelled' },
          partialCues,
          true,
        );
      }
      throw createAbortError();
    }

    emitProgress({
      stage: 'transcribing',
      progress: baseChunkProgress,
      chunkIndex: i + 1,
      totalChunks: chunks.length,
      isRetrying: false,
    });

    const prompt = buildTranscriptionPrompt(config, chunk.durationSec);

    let parsedChunk: GeminiTranscriptionPayload;
    try {
      parsedChunk = await executeWithKeyPool<GeminiTranscriptionPayload>(
        latestKeys,
        latestSettings,
        async (apiKey, _item, opSignal) => {
          const res = await fetch('/api/transcribe', {
            method: 'POST',
            headers: {
              'Content-Type': 'application/json',
              'x-gemini-api-key': apiKey,
            },
            body: JSON.stringify({
              model,
              contents: [
                {
                  role: 'user',
                  parts: [
                    { text: prompt },
                    {
                      inlineData: {
                        mimeType: chunk.mimeType,
                        data: chunk.wavBase64,
                      },
                    },
                  ],
                },
              ],
              generationConfig: {
                temperature: 0.1,
                responseMimeType: 'application/json',
                responseSchema: TRANSCRIPTION_RESPONSE_SCHEMA,
              },
            }),
            signal: opSignal ?? signal,
          });

          const retryAfterSec = parseRetryAfterSeconds(res.headers.get('Retry-After'));
          let body: {
            candidates?: Array<{
              content?: { parts?: Array<{ text?: string }> };
            }>;
            error?: unknown;
          } = {};

          try {
            body = (await res.json()) as typeof body;
          } catch {
            // leave empty
          }

          if (!res.ok) {
            return {
              ok: false,
              status: res.status,
              retryAfterSec,
              error: extractApiErrorMessage(body, res.status),
            };
          }

          const rawText =
            body.candidates?.[0]?.content?.parts
              ?.map((p) => p.text ?? '')
              .join('')
              .trim() ?? '';

          if (!rawText) {
            return {
              ok: true,
              status: res.status,
              data: { language: detectedLanguage, words: [] },
            };
          }

          try {
            const parsed = parseGeminiJsonOutput(rawText);
            return {
              ok: true,
              status: res.status,
              data: parsed,
            };
          } catch {
            return {
              ok: false,
              status: 502,
              error: 'Gemini returned malformed JSON for subtitle timestamps.',
            };
          }
        },
        {
          onKeysChange: (nextKeys) => {
            latestKeys = nextKeys;
            callbacks?.onKeysChange?.(nextKeys);
          },
          onSettingsChange: (nextSettings) => {
            latestSettings = nextSettings;
            callbacks?.onSettingsChange?.(nextSettings);
          },
          onEvent: (ev) => {
            if (ev.type === 'attempt' || ev.type === 'fallback') {
              activeKeyLabel = ev.keyLabel;
              emitProgress({
                stage: 'transcribing',
                progress: baseChunkProgress,
                chunkIndex: i + 1,
                totalChunks: chunks.length,
                activeKeyLabel: ev.keyLabel,
                isRetrying: false,
                detail: ev.type === 'fallback' ? ev.message : undefined,
              });
            }
            callbacks?.onEvent?.(ev);
          },
        },
        {
          maxRetryRounds: callbacks?.maxRetryRounds ?? DEFAULT_MAX_RETRY_ROUNDS,
          retryDelaysMs: callbacks?.retryDelaysMs ?? DEFAULT_RETRY_DELAYS_MS,
          signal,
          onRetryCountdown: (info) => {
            emitProgress({
              stage: 'transcribing',
              progress: baseChunkProgress,
              chunkIndex: i + 1,
              totalChunks: chunks.length,
              isRetrying: true,
              retryAttempt: info.attempt,
              maxRetries: info.maxAttempts,
              retryCountdownSec: info.remainingSec,
              detail: info.reason,
            });
          },
        },
      );
    } catch (err) {
      const aborted = isAbortError(err) || Boolean(signal?.aborted);
      const message =
        err instanceof Error
          ? err.message
          : aborted
            ? 'Transcription cancelled'
            : 'Transcription failed';

      if (latestCheckpoint && latestCheckpoint.completedChunks > 0) {
        const partialCues = buildCuesFromWords(allWords, config.maxWordsPerLine);
        throw new TranscriptionPartialError(
          message,
          { ...latestCheckpoint, lastError: message },
          partialCues,
          aborted,
        );
      }

      if (aborted) {
        throw createAbortError(message);
      }
      throw err;
    }

    if (parsedChunk.language && detectedLanguage === 'auto') {
      detectedLanguage = parsedChunk.language;
    }

    const chunkWords = normalizeWordTimestamps(
      Array.isArray(parsedChunk.words) ? parsedChunk.words : [],
      chunk.startOffsetSec,
      chunk.durationSec,
    );

    // Ensure seamless monotonic stitching across chunk boundaries
    for (const token of chunkWords) {
      if (allWords.length > 0) {
        const prev = allWords[allWords.length - 1];
        if (token.start < prev.end) {
          token.start = prev.end;
          if (token.end < token.start + MIN_WORD_DURATION) {
            token.end = roundTime(token.start + MIN_WORD_DURATION);
          }
        }
      }
      token.id = `w_${allWords.length}_${Math.round(token.start * 1000)}`;
      allWords.push(token);
    }

    const partialCues = buildCuesFromWords(allWords, config.maxWordsPerLine);
    latestCheckpoint = {
      completedChunks: i + 1,
      totalChunks: chunks.length,
      chunkDurationSec,
      words: allWords.map((w) => ({ ...w })),
      detectedLanguage,
      model,
      mode: config.mode,
      sourceLanguage: config.sourceLanguage,
      targetLanguage: config.targetLanguage,
      tone: config.tone,
    };

    callbacks?.onChunkComplete?.(latestCheckpoint, partialCues);

    emitProgress({
      stage: 'transcribing',
      progress: 0.25 + ((i + 1) / chunks.length) * 0.65,
      chunkIndex: i + 1,
      totalChunks: chunks.length,
      isRetrying: false,
    });
  }

  emitProgress({
    stage: 'processing',
    progress: 0.94,
    isRetrying: false,
  });

  const cues = buildCuesFromWords(allWords, config.maxWordsPerLine);

  emitProgress({
    stage: 'done',
    progress: 1,
    isRetrying: false,
  });

  return {
    cues,
    words: allWords,
    detectedLanguage,
  };
}
