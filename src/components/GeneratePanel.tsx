import React, { useState } from 'react';
import {
  Sparkles,
  RefreshCw,
  KeyRound,
  AlertCircle,
  CheckCircle2,
  Languages,
  FileText,
  Clock,
  Square,
  RotateCcw,
  History,
} from 'lucide-react';
import { useI18n } from '../i18n/LanguageContext';
import type {
  ApiKeyItem,
  ApiPoolSettings,
  GeminiModelInfo,
  KeyExecutionEvent,
  TranscriptionCheckpoint,
  TranscriptionConfig,
  TranscriptionProgress,
} from '../types/subtitle';
import {
  DEFAULT_CHUNK_DURATION_SEC,
  DEFAULT_GEMINI_MODEL,
  SUPPORTED_LANGUAGES,
  fetchAvailableModels,
} from '../services/geminiService';

interface GeneratePanelProps {
  hasVideo: boolean;
  isCurrentVideoCached: boolean;
  activeCheckpoint: TranscriptionCheckpoint | null;
  apiKeys: ApiKeyItem[];
  poolSettings: ApiPoolSettings;
  availableModels: GeminiModelInfo[];
  config: TranscriptionConfig;
  isGenerating: boolean;
  progress: TranscriptionProgress | null;
  lastKeyEvent: KeyExecutionEvent | null;
  errorMessage: string | null;
  onConfigChange: (patch: Partial<TranscriptionConfig>) => void;
  onModelsLoaded: (models: GeminiModelInfo[]) => void;
  onApiKeysChange: (keys: ApiKeyItem[]) => void;
  onPoolSettingsChange: (settings: ApiPoolSettings) => void;
  onOpenApiModal: () => void;
  onGenerate: (forceRestart?: boolean) => void;
  onCancelGenerate: () => void;
  onNotify: (msg: string, tone?: 'info' | 'success' | 'error') => void;
}

export const GeneratePanel: React.FC<GeneratePanelProps> = ({
  hasVideo,
  isCurrentVideoCached,
  activeCheckpoint,
  apiKeys,
  poolSettings,
  availableModels,
  config,
  isGenerating,
  progress,
  lastKeyEvent,
  errorMessage,
  onConfigChange,
  onModelsLoaded,
  onApiKeysChange,
  onPoolSettingsChange,
  onOpenApiModal,
  onGenerate,
  onCancelGenerate,
  onNotify,
}) => {
  const { lang } = useI18n();
  const isFa = lang === 'fa';

  const [isFetchingModels, setIsFetchingModels] = useState(false);
  const [customModelMode, setCustomModelMode] = useState(false);

  const enabledKeysCount = apiKeys.filter((k) => k.enabled).length;

  const modelOptions: GeminiModelInfo[] =
    availableModels.length > 0
      ? availableModels
      : [
          {
            id: DEFAULT_GEMINI_MODEL,
            displayName: isFa ? 'پیش‌فرض' : 'Default',
            description: '',
            supportedGenerationMethods: ['generateContent'],
          },
          {
            id: 'gemini-flash-latest',
            displayName: 'Gemini Flash Latest',
            description: '',
            supportedGenerationMethods: ['generateContent'],
          },
          {
            id: 'gemini-2.5-flash',
            displayName: 'Gemini 2.5 Flash',
            description: '',
            supportedGenerationMethods: ['generateContent'],
          },
          {
            id: 'gemini-2.5-pro',
            displayName: 'Gemini 2.5 Pro',
            description: '',
            supportedGenerationMethods: ['generateContent'],
          },
          {
            id: 'gemini-2.0-flash',
            displayName: 'Gemini 2.0 Flash',
            description: '',
            supportedGenerationMethods: ['generateContent'],
          },
        ];

  const handleFetchModels = async () => {
    if (enabledKeysCount === 0) {
      onOpenApiModal();
      return;
    }
    setIsFetchingModels(true);
    try {
      const models = await fetchAvailableModels(apiKeys, poolSettings, {
        onKeysChange: onApiKeysChange,
        onSettingsChange: onPoolSettingsChange,
      });
      onModelsLoaded(models);
      onNotify(
        isFa
          ? `${models.length} مدل از Gemini دریافت شد`
          : `Loaded ${models.length} models from Gemini`,
        'success'
      );
    } catch (err) {
      const msg = err instanceof Error ? err.message : String(err);
      onNotify(msg, 'error');
    } finally {
      setIsFetchingModels(false);
    }
  };

  const stageLabel = (stage: TranscriptionProgress['stage']) => {
    switch (stage) {
      case 'extracting':
        return isFa ? 'استخراج صدای ویدیو...' : 'Extracting audio...';
      case 'transcribing':
        return isFa ? 'در حال پردازش با Gemini...' : 'Processing with Gemini...';
      case 'processing':
        return isFa ? 'تنظیم زمان‌بندی کلمه‌به‌کلمه...' : 'Aligning word timestamps...';
      case 'done':
        return isFa ? 'تکمیل شد' : 'Complete';
    }
  };

  return (
    <div className="flex flex-col divide-y divide-[var(--border-subtle)]">
      {/* Missing API Key Banner */}
      {enabledKeysCount === 0 && (
        <div className="p-4">
          <div className="flex items-start justify-between gap-3 p-3 rounded-xl bg-[var(--accent-soft)] border border-[var(--accent)]/25">
            <div className="flex items-start gap-2.5 min-w-0">
              <KeyRound className="w-4 h-4 text-[var(--accent)] shrink-0 mt-0.5" />
              <div className="text-xs leading-relaxed text-[var(--text-primary)]">
                <p className="font-semibold">
                  {isFa ? 'کلید API جمنای تنظیم نشده است' : 'No Gemini API key configured'}
                </p>
                <p className="text-[var(--text-secondary)] mt-0.5">
                  {isFa
                    ? 'برای تولید خودکار زیرنویس حداقل یک کلید اضافه کنید.'
                    : 'Add at least one API key to generate AI subtitles.'}
                </p>
              </div>
            </div>
            <button
              type="button"
              onClick={onOpenApiModal}
              className="shrink-0 px-3 py-1.5 rounded-lg text-xs font-semibold bg-[var(--accent)] hover:bg-[var(--accent-hover)] text-white cursor-pointer transition-[background-color] duration-150"
            >
              {isFa ? 'تنظیم کلید' : 'Add Key'}
            </button>
          </div>
        </div>
      )}

      {/* Gemini Model Selection */}
      <div className="p-4 space-y-3">
        <div className="flex items-center justify-between gap-2">
          <label className="text-xs font-semibold text-[var(--text-primary)]">
            {isFa ? 'مدل هوش مصنوعی Gemini' : 'Gemini AI Model'}
          </label>
          <div className="flex items-center gap-1.5">
            <button
              type="button"
              onClick={() => setCustomModelMode((v) => !v)}
              className="text-xs text-[var(--text-secondary)] hover:text-[var(--text-primary)] px-2 py-1 rounded-md hover:bg-[var(--bg-elevated)] cursor-pointer transition-[background-color,color] duration-150"
            >
              {customModelMode
                ? isFa
                  ? 'انتخاب از لیست'
                  : 'Pick from list'
                : isFa
                  ? 'مدل دلخواه'
                  : 'Custom ID'}
            </button>
            <button
              type="button"
              onClick={handleFetchModels}
              disabled={isFetchingModels}
              className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-md text-xs font-medium bg-[var(--bg-elevated)] hover:bg-[var(--bg-hover)] text-[var(--text-primary)] border border-[var(--border-subtle)] cursor-pointer disabled:opacity-50 transition-[background-color] duration-150"
            >
              <RefreshCw
                className={`w-3.5 h-3.5 ${isFetchingModels ? 'animate-spin text-[var(--accent)]' : 'text-[var(--text-secondary)]'}`}
              />
              <span>
                {isFa ? 'دریافت مدل‌ها' : 'Fetch Models'}
                {availableModels.length > 0 ? ` (${availableModels.length})` : ''}
              </span>
            </button>
          </div>
        </div>

        {customModelMode ? (
          <input
            type="text"
            dir="ltr"
            value={config.model}
            onChange={(e) => onConfigChange({ model: e.target.value.trim() })}
            placeholder={DEFAULT_GEMINI_MODEL}
            className="w-full h-9 px-3 rounded-lg bg-[var(--bg-elevated)] border border-[var(--border-subtle)] focus:border-[var(--accent)] focus:outline-none text-xs font-mono text-[var(--text-primary)]"
          />
        ) : (
          <select
            dir="ltr"
            value={config.model}
            onChange={(e) => onConfigChange({ model: e.target.value })}
            className="w-full h-9 px-3 rounded-lg bg-[var(--bg-elevated)] border border-[var(--border-subtle)] focus:border-[var(--accent)] focus:outline-none text-xs text-[var(--text-primary)] cursor-pointer"
          >
            {!modelOptions.some((m) => m.id === config.model) && config.model && (
              <option value={config.model}>{config.model}</option>
            )}
            {modelOptions.map((m) => (
              <option key={m.id} value={m.id}>
                {m.id === DEFAULT_GEMINI_MODEL
                  ? `${m.id} (${isFa ? 'پیش‌فرض' : 'Default'})`
                  : `${m.id}${m.displayName && m.displayName !== m.id ? ` (${m.displayName})` : ''}`}
              </option>
            ))}
          </select>
        )}
      </div>

      {/* Mode: Verbatim vs Translate */}
      <div className="p-4 space-y-4">
        <div className="space-y-2">
          <span className="block text-xs font-semibold text-[var(--text-primary)]">
            {isFa ? 'حالت تولید زیرنویس' : 'Subtitle Mode'}
          </span>
          <div className="grid grid-cols-2 bg-[var(--bg-elevated)] p-0.5 rounded-lg border border-[var(--border-subtle)]">
            <button
              type="button"
              onClick={() => onConfigChange({ mode: 'transcribe' })}
              aria-pressed={config.mode === 'transcribe'}
              className={`h-9 rounded-md flex items-center justify-center gap-1.5 text-xs font-medium cursor-pointer transition-[background-color,color] duration-150 ${
                config.mode === 'transcribe'
                  ? 'bg-[var(--bg-surface)] text-[var(--text-primary)] shadow-xs'
                  : 'text-[var(--text-secondary)] hover:text-[var(--text-primary)]'
              }`}
            >
              <FileText className="w-3.5 h-3.5" />
              <span>{isFa ? 'عین گفتار' : 'Verbatim'}</span>
            </button>
            <button
              type="button"
              onClick={() => onConfigChange({ mode: 'translate' })}
              aria-pressed={config.mode === 'translate'}
              className={`h-9 rounded-md flex items-center justify-center gap-1.5 text-xs font-medium cursor-pointer transition-[background-color,color] duration-150 ${
                config.mode === 'translate'
                  ? 'bg-[var(--bg-surface)] text-[var(--text-primary)] shadow-xs'
                  : 'text-[var(--text-secondary)] hover:text-[var(--text-primary)]'
              }`}
            >
              <Languages className="w-3.5 h-3.5" />
              <span>{isFa ? 'ترجمه هوشمند' : 'Translate'}</span>
            </button>
          </div>
        </div>

        {/* Source Language, Target Language + Tone (only when Translate is active) */}
        {config.mode === 'translate' && (
          <div className="space-y-3 pt-1">
            <div className="space-y-1.5">
              <label className="block text-xs font-medium text-[var(--text-secondary)]">
                {isFa ? 'زبان گفتار ویدیو' : 'Spoken Language'}
              </label>
              <select
                value={config.sourceLanguage}
                onChange={(e) => onConfigChange({ sourceLanguage: e.target.value })}
                className="w-full h-9 px-3 rounded-lg bg-[var(--bg-elevated)] border border-[var(--border-subtle)] focus:border-[var(--accent)] focus:outline-none text-xs text-[var(--text-primary)] cursor-pointer"
              >
                {SUPPORTED_LANGUAGES.map((l) => (
                  <option key={l.code} value={l.code}>
                    {isFa ? l.nameFa : l.nameEn}
                  </option>
                ))}
              </select>
            </div>

            <div className="space-y-1.5">
              <label className="block text-xs font-medium text-[var(--text-secondary)]">
                {isFa ? 'زبان مقصد ترجمه' : 'Target Language'}
              </label>
              <select
                value={config.targetLanguage}
                onChange={(e) => onConfigChange({ targetLanguage: e.target.value })}
                className="w-full h-9 px-3 rounded-lg bg-[var(--bg-elevated)] border border-[var(--border-subtle)] focus:border-[var(--accent)] focus:outline-none text-xs text-[var(--text-primary)] cursor-pointer"
              >
                {SUPPORTED_LANGUAGES.filter((l) => l.code !== 'auto').map((l) => (
                  <option key={l.code} value={l.code}>
                    {isFa ? l.nameFa : l.nameEn}
                  </option>
                ))}
              </select>
            </div>

            <div className="space-y-1.5">
              <span className="block text-xs font-medium text-[var(--text-secondary)]">
                {isFa ? 'لحن ترجمه' : 'Translation Tone'}
              </span>
              <div className="grid grid-cols-2 bg-[var(--bg-elevated)] p-0.5 rounded-lg border border-[var(--border-subtle)]">
                <button
                  type="button"
                  onClick={() => onConfigChange({ tone: 'colloquial' })}
                  aria-pressed={config.tone === 'colloquial'}
                  className={`h-8 rounded-md text-xs font-medium cursor-pointer transition-[background-color,color] duration-150 ${
                    config.tone === 'colloquial'
                      ? 'bg-[var(--bg-surface)] text-[var(--text-primary)] shadow-xs'
                      : 'text-[var(--text-secondary)] hover:text-[var(--text-primary)]'
                  }`}
                >
                  {isFa ? 'محاوره‌ای و روان' : 'Colloquial'}
                </button>
                <button
                  type="button"
                  onClick={() => onConfigChange({ tone: 'formal' })}
                  aria-pressed={config.tone === 'formal'}
                  className={`h-8 rounded-md text-xs font-medium cursor-pointer transition-[background-color,color] duration-150 ${
                    config.tone === 'formal'
                      ? 'bg-[var(--bg-surface)] text-[var(--text-primary)] shadow-xs'
                      : 'text-[var(--text-secondary)] hover:text-[var(--text-primary)]'
                  }`}
                >
                  {isFa ? 'رسمی و استاندارد' : 'Formal'}
                </button>
              </div>
            </div>
          </div>
        )}

        {/* Chunk Duration Slider (1 min High -> 2 min Medium -> 3 min Low) */}
        {(() => {
          const chunkMinutes = Math.max(
            1,
            Math.min(
              3,
              Math.round(
                (config.chunkDurationSec || DEFAULT_CHUNK_DURATION_SEC) / 60
              )
            )
          );
          const accuracyInfo =
            chunkMinutes === 1
              ? {
                  label: isFa ? '۱ دقیقه · دقت بالا' : '1 min · High accuracy',
                  toneClass: 'text-[var(--success)]',
                }
              : chunkMinutes === 2
                ? {
                    label: isFa
                      ? '۲ دقیقه · دقت متوسط'
                      : '2 min · Medium accuracy',
                    toneClass: 'text-[var(--warning)]',
                  }
                : {
                    label: isFa ? '۳ دقیقه · دقت کم' : '3 min · Low accuracy',
                    toneClass: 'text-[var(--danger)]',
                  };

          const stops = [
            {
              min: 1,
              label: isFa ? '۱ دقیقه (دقت بالا)' : '1m (High)',
            },
            {
              min: 2,
              label: isFa ? '۲ دقیقه (متوسط)' : '2m (Medium)',
            },
            {
              min: 3,
              label: isFa ? '۳ دقیقه (دقت کم)' : '3m (Low)',
            },
          ];

          return (
            <div className="space-y-2 pt-1">
              <div className="flex items-center justify-between gap-2 text-xs">
                <span className="font-medium text-[var(--text-secondary)] flex items-center gap-1.5">
                  <Clock className="w-3.5 h-3.5 shrink-0" />
                  <span>
                    {isFa ? 'مدت زمان هر قطعه (Chunk)' : 'Chunk Duration'}
                  </span>
                </span>
                <span
                  className={`font-semibold tabular-nums ${accuracyInfo.toneClass}`}
                >
                  {accuracyInfo.label}
                </span>
              </div>
              <input
                type="range"
                min={1}
                max={3}
                step={1}
                value={chunkMinutes}
                onChange={(e) =>
                  onConfigChange({
                    chunkDurationSec: parseInt(e.target.value, 10) * 60,
                  })
                }
                aria-label={
                  isFa ? 'مدت زمان هر قطعه (Chunk)' : 'Chunk Duration'
                }
                className="w-full"
              />
              <div className="grid grid-cols-3 text-[11px] gap-1">
                {stops.map((stop, idx) => {
                  const isActive = chunkMinutes === stop.min;
                  const alignClass =
                    idx === 0
                      ? 'text-start'
                      : idx === 1
                        ? 'text-center'
                        : 'text-end';
                  return (
                    <button
                      key={stop.min}
                      type="button"
                      onClick={() =>
                        onConfigChange({ chunkDurationSec: stop.min * 60 })
                      }
                      className={`${alignClass} cursor-pointer transition-[color] duration-150 ${
                        isActive
                          ? 'text-[var(--text-primary)] font-semibold'
                          : 'text-[var(--text-muted)] hover:text-[var(--text-secondary)]'
                      }`}
                    >
                      {stop.label}
                    </button>
                  );
                })}
              </div>
            </div>
          );
        })()}
      </div>

      {/* Action CTA, Resumable Checkpoint & Live Progress */}
      <div className="p-4 space-y-3">
        {(() => {
          const hasIncompleteCheckpoint = Boolean(
            !isGenerating &&
              activeCheckpoint &&
              activeCheckpoint.completedChunks > 0 &&
              activeCheckpoint.completedChunks < activeCheckpoint.totalChunks
          );

          return (
            <>
              {/* Resumable Partial Checkpoint Banner */}
              {hasIncompleteCheckpoint && activeCheckpoint && (
                <div className="p-3 rounded-xl bg-[var(--bg-elevated)] border border-[var(--border-strong)] space-y-1.5">
                  <div className="flex items-center gap-2 text-xs font-semibold text-[var(--text-primary)]">
                    <History className="w-3.5 h-3.5 text-[var(--accent)] shrink-0" />
                    <span className="tabular-nums">
                      {isFa
                        ? `${activeCheckpoint.completedChunks} از ${activeCheckpoint.totalChunks} قطعه ذخیره شده است`
                        : `${activeCheckpoint.completedChunks} of ${activeCheckpoint.totalChunks} chunks saved`}
                    </span>
                  </div>
                  {activeCheckpoint.lastError && (
                    <p className="text-xs text-[var(--text-secondary)] leading-relaxed break-words">
                      {activeCheckpoint.lastError}
                    </p>
                  )}
                  {!hasVideo && (
                    <p className="text-xs text-[var(--text-muted)]">
                      {isFa
                        ? 'برای ادامه تولید، همان ویدیو را دوباره انتخاب کنید.'
                        : 'Re-select the same video to resume generation.'}
                    </p>
                  )}
                </div>
              )}

              {/* Primary CTA + Cancel while generating */}
              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={() => onGenerate(false)}
                  disabled={isGenerating || !hasVideo}
                  className="flex-1 h-11 px-3 rounded-xl flex items-center justify-center gap-2 text-sm font-semibold text-white cursor-pointer disabled:opacity-45 disabled:cursor-not-allowed transition-[opacity,transform] duration-150 active:scale-[0.99]"
                  style={{
                    background:
                      'linear-gradient(135deg, var(--accent) 0%, var(--accent-2) 100%)',
                  }}
                >
                  <Sparkles
                    className={`w-4 h-4 shrink-0 ${isGenerating ? 'animate-pulse' : ''}`}
                  />
                  <span className="truncate tabular-nums">
                    {isGenerating
                      ? isFa
                        ? 'در حال تولید زیرنویس...'
                        : 'Generating Subtitles...'
                      : hasIncompleteCheckpoint && activeCheckpoint
                        ? isFa
                          ? `ادامه از قطعه ${activeCheckpoint.completedChunks + 1} از ${activeCheckpoint.totalChunks}`
                          : `Resume from chunk ${activeCheckpoint.completedChunks + 1} of ${activeCheckpoint.totalChunks}`
                        : isCurrentVideoCached
                          ? isFa
                            ? 'تولید مجدد زیرنویس'
                            : 'Regenerate Subtitles'
                          : isFa
                            ? 'تولید زیرنویس هوشمند'
                            : 'Generate Subtitles'}
                  </span>
                </button>

                {isGenerating && (
                  <button
                    type="button"
                    onClick={onCancelGenerate}
                    className="h-11 px-3.5 rounded-xl text-xs font-semibold bg-[var(--danger)]/15 hover:bg-[var(--danger)]/25 text-[var(--danger)] border border-[var(--danger)]/30 flex items-center gap-1.5 cursor-pointer shrink-0 transition-[background-color] duration-150"
                  >
                    <Square className="w-3.5 h-3.5 fill-current" />
                    <span>{isFa ? 'لغو' : 'Cancel'}</span>
                  </button>
                )}
              </div>

              {/* Secondary Start Over Action when an incomplete checkpoint exists */}
              {hasIncompleteCheckpoint && (
                <button
                  type="button"
                  disabled={!hasVideo}
                  onClick={() => onGenerate(true)}
                  className="w-full h-8 rounded-lg flex items-center justify-center gap-1.5 text-xs font-medium text-[var(--text-secondary)] hover:text-[var(--text-primary)] hover:bg-[var(--bg-elevated)] disabled:opacity-40 cursor-pointer transition-[background-color,color] duration-150"
                >
                  <RotateCcw className="w-3.5 h-3.5" />
                  <span>{isFa ? 'شروع از ابتدا' : 'Start Over'}</span>
                </button>
              )}

              {!hasIncompleteCheckpoint && isCurrentVideoCached && !isGenerating && (
                <p className="text-xs text-center text-[var(--text-secondary)]">
                  {isFa
                    ? 'زیرنویس‌های کش‌شده برای این ویدیو بارگذاری شده است.'
                    : 'Cached subtitles are already loaded for this video.'}
                </p>
              )}

              {!hasVideo && !hasIncompleteCheckpoint && (
                <p className="text-xs text-center text-[var(--text-muted)]">
                  {isFa
                    ? 'ابتدا ویدیوی خود را روی صحنه پیش‌نمایش آپلود کنید.'
                    : 'Upload a video on the preview stage to begin.'}
                </p>
              )}
            </>
          );
        })()}

        {/* Live Generation Progress */}
        {progress && (() => {
          const pct = Math.min(
            100,
            Math.max(
              0,
              Math.round(
                progress.progress <= 1
                  ? progress.progress * 100
                  : progress.progress
              )
            )
          );
          return (
            <div className="p-3 rounded-xl bg-[var(--bg-elevated)] border border-[var(--border-subtle)] space-y-2">
              <div className="flex items-center justify-between text-xs gap-2">
                <span className="font-medium text-[var(--text-primary)] flex items-center gap-1.5">
                  {progress.stage === 'done' && (
                    <CheckCircle2 className="w-3.5 h-3.5 text-[var(--success)]" />
                  )}
                  <span>{stageLabel(progress.stage)}</span>
                  {progress.totalChunks &&
                    progress.totalChunks > 1 &&
                    progress.chunkIndex !== undefined && (
                      <span className="text-[var(--text-secondary)] tabular-nums">
                        {isFa
                          ? `(قطعه ${progress.chunkIndex} از ${progress.totalChunks})`
                          : `(Chunk ${progress.chunkIndex}/${progress.totalChunks})`}
                      </span>
                    )}
                </span>
                <span className="tabular-nums font-semibold text-[var(--accent)]">
                  {pct}%
                </span>
              </div>

              <div className="h-1.5 rounded-full bg-[var(--bg-surface)] overflow-hidden">
                <div
                  className="h-full rounded-full transition-[width] duration-200"
                  style={{
                    width: `${Math.max(4, pct)}%`,
                    background: progress.isRetrying
                      ? 'var(--warning)'
                      : 'linear-gradient(90deg, var(--accent) 0%, var(--accent-2) 100%)',
                  }}
                />
              </div>

              {/* Amber Auto-Retry Countdown Indicator */}
              {progress.isRetrying && (
                <div className="px-2.5 py-2 rounded-lg bg-[var(--warning)]/12 border border-[var(--warning)]/35 flex items-center gap-2 text-xs font-medium text-[var(--warning)] tabular-nums">
                  <RefreshCw className="w-3.5 h-3.5 animate-spin shrink-0" />
                  <span>
                    {isFa
                      ? `تلاش مجدد (${progress.retryAttempt ?? 1} از ${progress.maxRetries ?? 3}) تا ${progress.retryCountdownSec ?? 0} ثانیه دیگر...`
                      : `Retrying (${progress.retryAttempt ?? 1}/${progress.maxRetries ?? 3}) in ${progress.retryCountdownSec ?? 0}s...`}
                  </span>
                </div>
              )}

              {(progress.activeKeyLabel || progress.detail || lastKeyEvent) && (
                <div className="text-xs text-[var(--text-secondary)] space-y-0.5">
                  {progress.activeKeyLabel && (
                    <p>
                      {isFa ? 'کلید فعال: ' : 'Active key: '}
                      <span className="text-[var(--text-primary)] font-medium">
                        {progress.activeKeyLabel}
                      </span>
                    </p>
                  )}
                  {lastKeyEvent &&
                    (lastKeyEvent.type === 'fallback' ||
                      lastKeyEvent.type === 'rate_limit') && (
                      <p className="text-[var(--warning)]">
                        {lastKeyEvent.keyLabel}: {lastKeyEvent.message}
                      </p>
                    )}
                  {progress.detail && <p>{progress.detail}</p>}
                </div>
              )}
            </div>
          );
        })()}

        {/* Error Display */}
        {errorMessage && (
          <div className="p-3 rounded-xl bg-[var(--danger)]/10 border border-[var(--danger)]/30 flex items-start gap-2 text-xs text-[var(--danger)]">
            <AlertCircle className="w-4 h-4 shrink-0 mt-0.5" />
            <p className="leading-relaxed break-words">{errorMessage}</p>
          </div>
        )}
      </div>
    </div>
  );
};
