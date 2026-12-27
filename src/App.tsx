import React, { useCallback, useEffect, useRef, useState } from 'react';
import {
  Sparkles,
  Captions,
  Palette,
  Type,
  CheckCircle2,
  AlertCircle,
  Info,
  ChevronDown,
  ChevronUp,
} from 'lucide-react';
import { useI18n } from './i18n/LanguageContext';
import { Header } from './components/Header';
import { VideoStage } from './components/VideoStage';
import { GeneratePanel } from './components/GeneratePanel';
import { SubtitleEditorPanel } from './components/SubtitleEditorPanel';
import { StylePanel } from './components/StylePanel';
import { FontsPanel } from './components/FontsPanel';
import { ApiSettingsModal } from './components/ApiSettingsModal';
import { ExportModal } from './components/ExportModal';
import type {
  ApiKeyItem,
  ApiPoolSettings,
  AspectRatioMode,
  CustomFontRecord,
  GeminiModelInfo,
  KeyExecutionEvent,
  SubtitleCue,
  SubtitleStyle,
  ThemeMode,
  TranscriptionCheckpoint,
  TranscriptionConfig,
  TranscriptionProgress,
  VideoFitMode,
} from './types/subtitle';
import {
  loadApiKeys,
  loadPoolSettings,
  saveApiKeys,
  savePoolSettings,
} from './services/apiKeyPool';
import {
  DEFAULT_GEMINI_MODEL,
  TranscriptionPartialError,
  transcribeVideoWithGemini,
} from './services/geminiService';
import {
  computeVideoFingerprint,
  deleteCachedSubtitle,
  getCachedSubtitleByFingerprint,
  getLastActiveCachedSubtitle,
  updateCachedSubtitleCues,
  upsertCachedSubtitle,
  type CachedSubtitleEntry,
} from './services/subtitleCache';
import {
  getFontsStorageUsage,
  loadAllCustomFonts,
} from './services/fontStore';
import {
  DEFAULT_STYLE,
  DEMO_CUES_EN,
  DEMO_CUES_FA,
} from './engine/presets';

type InspectorTab = 'generate' | 'subtitles' | 'style' | 'fonts';

interface ToastItem {
  id: number;
  message: string;
  tone: 'info' | 'success' | 'error';
}

interface HistorySnapshot {
  cues: SubtitleCue[];
  style: SubtitleStyle;
  aspectRatio: AspectRatioMode;
  fitMode: VideoFitMode;
}

const THEME_STORAGE_KEY = 'subooli_theme_v1';
const STYLE_STORAGE_KEY = 'subooli_style_v1';
const MAX_HISTORY_ENTRIES = 50;
const COALESCE_WINDOW_MS = 450;

const CONTINUOUS_STYLE_KEYS = new Set<keyof SubtitleStyle>([
  'posX',
  'posY',
  'fontSize',
  'maxWordsPerLine',
  'lineHeight',
  'upcomingOpacity',
  'popScale',
  'activePillRadius',
  'activePillPaddingX',
  'activePillPaddingY',
  'boxBgOpacity',
  'boxBgRadius',
  'boxBgPaddingX',
  'boxBgPaddingY',
  'strokeWidth',
  'shadowBlur',
  'textColor',
  'activeWordColor',
  'activePillColor',
  'boxBgColor',
  'strokeColor',
  'shadowColor',
]);

function loadInitialTheme(): ThemeMode {
  try {
    const saved = localStorage.getItem(THEME_STORAGE_KEY);
    if (saved === 'light' || saved === 'dark') return saved;
  } catch {
    // ignore storage errors
  }
  return 'dark';
}

function loadInitialStyle(): SubtitleStyle {
  try {
    const raw = localStorage.getItem(STYLE_STORAGE_KEY);
    if (raw) {
      const parsed = JSON.parse(raw) as Partial<SubtitleStyle>;
      return { ...DEFAULT_STYLE, ...parsed };
    }
  } catch {
    // ignore storage errors
  }
  return DEFAULT_STYLE;
}

function getIncompleteCheckpoint(
  cp: TranscriptionCheckpoint | null | undefined
): TranscriptionCheckpoint | null {
  if (
    cp &&
    cp.completedChunks > 0 &&
    cp.completedChunks < cp.totalChunks
  ) {
    return cp;
  }
  return null;
}

export function App() {
  const { lang } = useI18n();
  const isFa = lang === 'fa';

  // Read last active cached subtitle synchronously once on first render (zero demo flash)
  const initialCacheRef = useRef<CachedSubtitleEntry | null | undefined>(
    undefined
  );
  if (initialCacheRef.current === undefined) {
    const last = getLastActiveCachedSubtitle();
    const hasUsableData = Boolean(
      last && (last.cues.length > 0 || getIncompleteCheckpoint(last.checkpoint))
    );
    initialCacheRef.current = hasUsableData ? last : null;
  }
  const initialCache = initialCacheRef.current;

  // Theme
  const [theme, setTheme] = useState<ThemeMode>(loadInitialTheme);

  // Video & Playback State
  const [videoFile, setVideoFile] = useState<File | null>(null);
  const [videoUrl, setVideoUrl] = useState<string | null>(null);
  const [videoFingerprint, setVideoFingerprint] = useState<string | null>(null);
  const [videoDuration, setVideoDuration] = useState<number>(() =>
    initialCache && initialCache.duration > 0 ? initialCache.duration : 8
  );
  const [isPlaying, setIsPlaying] = useState<boolean>(true);
  const [seekTrigger, setSeekTrigger] = useState<{
    time: number;
    seq: number;
  } | null>(null);

  // Live playback time stored in ref (zero re-renders during playback);
  // editorTime only updates when Subtitles tab is mounted (throttled / on cue change)
  const liveTimeRef = useRef<number>(0);
  const [editorTime, setEditorTime] = useState<number>(0);

  // Canvas & Studio Settings
  const [aspectRatio, setAspectRatio] = useState<AspectRatioMode>(() =>
    initialCache ? initialCache.aspectRatio : '9:16'
  );
  const [fitMode, setFitMode] = useState<VideoFitMode>(() =>
    initialCache ? initialCache.fitMode : 'cover'
  );
  const [showSafeZone, setShowSafeZone] = useState<boolean>(false);

  // Subtitles, Cache & Resumable Checkpoint State
  const [activeCacheEntry, setActiveCacheEntry] =
    useState<CachedSubtitleEntry | null>(() => initialCache);
  const [activeCheckpoint, setActiveCheckpoint] =
    useState<TranscriptionCheckpoint | null>(() =>
      getIncompleteCheckpoint(initialCache?.checkpoint)
    );
  const [hasCustomCues, setHasCustomCues] = useState<boolean>(() =>
    Boolean(initialCache && initialCache.cues.length > 0)
  );
  const [cues, setCues] = useState<SubtitleCue[]>(() =>
    initialCache && initialCache.cues.length > 0
      ? initialCache.cues
      : lang === 'fa'
        ? DEMO_CUES_FA
        : DEMO_CUES_EN
  );
  const [style, setStyle] = useState<SubtitleStyle>(loadInitialStyle);

  // API Keys & Gemini State
  const [apiKeys, setApiKeys] = useState<ApiKeyItem[]>(() => loadApiKeys());
  const [poolSettings, setPoolSettings] = useState<ApiPoolSettings>(() =>
    loadPoolSettings()
  );
  const [availableModels, setAvailableModels] = useState<GeminiModelInfo[]>([]);
  const [genConfig, setGenConfig] = useState<TranscriptionConfig>({
    model: DEFAULT_GEMINI_MODEL,
    mode: 'transcribe',
    sourceLanguage: 'auto',
    targetLanguage: 'fa',
    tone: 'colloquial',
    maxWordsPerLine: style.maxWordsPerLine,
  });
  const [isGenerating, setIsGenerating] = useState<boolean>(false);
  const [genProgress, setGenProgress] = useState<TranscriptionProgress | null>(
    null
  );
  const [lastKeyEvent, setLastKeyEvent] = useState<KeyExecutionEvent | null>(
    null
  );
  const [genError, setGenError] = useState<string | null>(null);
  const genAbortRef = useRef<AbortController | null>(null);

  // Fonts Cache
  const [customFonts, setCustomFonts] = useState<CustomFontRecord[]>([]);
  const [fontsStorageBytes, setFontsStorageBytes] = useState<number>(0);

  // Navigation & Modals
  const [activeTab, setActiveTab] = useState<InspectorTab>('generate');
  const activeTabRef = useRef<InspectorTab>(activeTab);
  activeTabRef.current = activeTab;

  // Mobile collapsible settings drawer state (< lg only; desktop lg: always expanded)
  const [isMobilePanelMinimized, setIsMobilePanelMinimized] =
    useState<boolean>(false);
  const mobileHandleDragRef = useRef<{
    startY: number;
    didSwipe: boolean;
  } | null>(null);

  const [showApiModal, setShowApiModal] = useState<boolean>(false);
  const [showExportModal, setShowExportModal] = useState<boolean>(false);
  const [toast, setToast] = useState<ToastItem | null>(null);

  // Stable refs for async upload / debounced cache persistence
  const uploadSeqRef = useRef(0);
  const videoFileRef = useRef<File | null>(videoFile);
  videoFileRef.current = videoFile;
  const videoFingerprintRef = useRef<string | null>(videoFingerprint);
  videoFingerprintRef.current = videoFingerprint;
  const activeCacheEntryRef = useRef<CachedSubtitleEntry | null>(
    activeCacheEntry
  );
  activeCacheEntryRef.current = activeCacheEntry;
  const activeCheckpointRef = useRef<TranscriptionCheckpoint | null>(
    activeCheckpoint
  );
  activeCheckpointRef.current = activeCheckpoint;
  const cuesRef = useRef<SubtitleCue[]>(cues);
  cuesRef.current = cues;
  const styleRef = useRef<SubtitleStyle>(style);
  styleRef.current = style;
  const aspectRatioRef = useRef<AspectRatioMode>(aspectRatio);
  aspectRatioRef.current = aspectRatio;
  const fitModeRef = useRef<VideoFitMode>(fitMode);
  fitModeRef.current = fitMode;
  const videoDurationRef = useRef<number>(videoDuration);
  videoDurationRef.current = videoDuration;
  const genConfigRef = useRef<TranscriptionConfig>(genConfig);
  genConfigRef.current = genConfig;
  const langRef = useRef(lang);
  langRef.current = lang;

  // Ref-backed Undo/Redo history stack (max 50 entries, smart 450ms coalescing)
  const historyRef = useRef<{
    past: HistorySnapshot[];
    future: HistorySnapshot[];
    lastCategory: string | null;
    lastRecordedAt: number;
  }>({
    past: [],
    future: [],
    lastCategory: null,
    lastRecordedAt: 0,
  });
  const [historyFlags, setHistoryFlags] = useState<{
    canUndo: boolean;
    canRedo: boolean;
  }>({ canUndo: false, canRedo: false });

  const syncHistoryFlags = useCallback(() => {
    const nextUndo = historyRef.current.past.length > 0;
    const nextRedo = historyRef.current.future.length > 0;
    setHistoryFlags((prev) =>
      prev.canUndo === nextUndo && prev.canRedo === nextRedo
        ? prev
        : { canUndo: nextUndo, canRedo: nextRedo }
    );
  }, []);

  const captureSnapshot = useCallback(
    (): HistorySnapshot => ({
      cues: cuesRef.current.map((c) => ({
        ...c,
        words: c.words.map((w) => ({ ...w })),
      })),
      style: { ...styleRef.current },
      aspectRatio: aspectRatioRef.current,
      fitMode: fitModeRef.current,
    }),
    []
  );

  const recordHistory = useCallback(
    (coalesceKey?: string) => {
      const h = historyRef.current;
      const now = Date.now();

      if (
        coalesceKey &&
        h.lastCategory === coalesceKey &&
        now - h.lastRecordedAt < COALESCE_WINDOW_MS &&
        h.past.length > 0
      ) {
        h.lastRecordedAt = now;
        if (h.future.length > 0) {
          h.future = [];
          syncHistoryFlags();
        }
        return;
      }

      h.past.push(captureSnapshot());
      if (h.past.length > MAX_HISTORY_ENTRIES) {
        h.past.shift();
      }
      h.future = [];
      h.lastCategory = coalesceKey ?? null;
      h.lastRecordedAt = now;
      syncHistoryFlags();
    },
    [captureSnapshot, syncHistoryFlags]
  );

  const clearHistory = useCallback(() => {
    historyRef.current = {
      past: [],
      future: [],
      lastCategory: null,
      lastRecordedAt: 0,
    };
    syncHistoryFlags();
  }, [syncHistoryFlags]);

  const cacheSaveTimerRef = useRef<number | null>(null);
  const pendingCuesSaveRef = useRef<{
    fingerprint: string;
    cues: SubtitleCue[];
  } | null>(null);

  const notify = useCallback(
    (message: string, tone: 'info' | 'success' | 'error' = 'info') => {
      const id = Date.now();
      setToast({ id, message, tone });
      window.setTimeout(() => {
        setToast((cur) => (cur && cur.id === id ? null : cur));
      }, 3600);
    },
    []
  );

  // Flush any pending debounced cue edit immediately
  const flushPendingCacheSave = useCallback(() => {
    if (cacheSaveTimerRef.current !== null) {
      window.clearTimeout(cacheSaveTimerRef.current);
      cacheSaveTimerRef.current = null;
    }
    const pending = pendingCuesSaveRef.current;
    if (!pending) return;
    pendingCuesSaveRef.current = null;

    const existing = getCachedSubtitleByFingerprint(pending.fingerprint);
    if (existing) {
      updateCachedSubtitleCues(pending.fingerprint, pending.cues, {
        aspectRatio: aspectRatioRef.current,
        fitMode: fitModeRef.current,
        duration: videoDurationRef.current,
      });
    } else if (videoFileRef.current) {
      const now = Date.now();
      const cfg = genConfigRef.current;
      const newEntry: CachedSubtitleEntry = {
        fingerprint: pending.fingerprint,
        fileName: videoFileRef.current.name,
        fileSize: videoFileRef.current.size,
        duration: videoDurationRef.current,
        cues: pending.cues,
        model: cfg.model,
        mode: cfg.mode,
        targetLanguage: cfg.targetLanguage,
        tone: cfg.tone,
        aspectRatio: aspectRatioRef.current,
        fitMode: fitModeRef.current,
        checkpoint: activeCheckpointRef.current,
        createdAt: now,
        updatedAt: now,
      };
      upsertCachedSubtitle(newEntry, true);
      setActiveCacheEntry(newEntry);
    }
  }, []);

  // Show mount toast when restored from last active subtitle cache
  useEffect(() => {
    if (initialCache) {
      const cp = getIncompleteCheckpoint(initialCache.checkpoint);
      if (cp) {
        notify(
          langRef.current === 'fa'
            ? `${cp.completedChunks} از ${cp.totalChunks} قطعه برای «${initialCache.fileName}» بازیابی شد`
            : `Restored ${cp.completedChunks} of ${cp.totalChunks} chunks for "${initialCache.fileName}"`,
          'info'
        );
      } else {
        notify(
          langRef.current === 'fa'
            ? `آخرین زیرنویس‌های «${initialCache.fileName}» بازیابی شد`
            : `Restored last subtitles for "${initialCache.fileName}"`,
          'info'
        );
      }
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // Flush pending cache writes before unload/unmount
  useEffect(() => {
    const onBeforeUnload = () => flushPendingCacheSave();
    window.addEventListener('beforeunload', onBeforeUnload);
    return () => {
      window.removeEventListener('beforeunload', onBeforeUnload);
      flushPendingCacheSave();
    };
  }, [flushPendingCacheSave]);

  // Apply & persist theme
  useEffect(() => {
    document.documentElement.setAttribute('data-theme', theme);
    try {
      localStorage.setItem(THEME_STORAGE_KEY, theme);
    } catch {
      // ignore
    }
  }, [theme]);

  // Persist style preferences
  useEffect(() => {
    try {
      localStorage.setItem(STYLE_STORAGE_KEY, JSON.stringify(style));
    } catch {
      // ignore
    }
  }, [style]);

  // Keep demo cues synced with UI language until user uploads or edits cues
  useEffect(() => {
    if (!videoFile && !hasCustomCues) {
      setCues(lang === 'fa' ? DEMO_CUES_FA : DEMO_CUES_EN);
    }
  }, [lang, videoFile, hasCustomCues]);

  // Sync editorTime immediately when user switches to Subtitles tab
  useEffect(() => {
    if (activeTab === 'subtitles') {
      setEditorTime(liveTimeRef.current);
    }
  }, [activeTab]);

  // Load cached custom fonts from IndexedDB on mount
  const refreshFonts = useCallback(async () => {
    try {
      const [loaded, usage] = await Promise.all([
        loadAllCustomFonts(),
        getFontsStorageUsage(),
      ]);
      setCustomFonts(loaded);
      setFontsStorageBytes(usage);
    } catch {
      // ignore if IndexedDB is unavailable
    }
  }, []);

  useEffect(() => {
    refreshFonts();
  }, [refreshFonts]);

  // Cleanup blob URL when replaced/unmounted
  useEffect(() => {
    return () => {
      if (videoUrl) URL.revokeObjectURL(videoUrl);
    };
  }, [videoUrl]);

  // Persist API keys & settings
  const handleApiKeysChange = useCallback((next: ApiKeyItem[]) => {
    setApiKeys(next);
    saveApiKeys(next);
  }, []);

  const handlePoolSettingsChange = useCallback((next: ApiPoolSettings) => {
    setPoolSettings(next);
    savePoolSettings(next);
  }, []);

  const handleTimeUpdate = useCallback((time: number) => {
    liveTimeRef.current = time;
    if (activeTabRef.current === 'subtitles') {
      setEditorTime(time);
    }
  }, []);

  const handleSeekTo = useCallback((time: number) => {
    const safe = Math.max(0, time);
    liveTimeRef.current = safe;
    if (activeTabRef.current === 'subtitles') {
      setEditorTime(safe);
    }
    setSeekTrigger((prev) => ({ time: safe, seq: (prev?.seq ?? 0) + 1 }));
  }, []);

  // Schedule debounced cache sync for cue / layout edits (including Undo/Redo)
  const scheduleCacheSync = useCallback(
    (nextCues: SubtitleCue[]) => {
      const targetFp =
        videoFingerprintRef.current ??
        activeCacheEntryRef.current?.fingerprint ??
        null;
      if (!targetFp) return;

      if (activeCacheEntryRef.current?.fingerprint === targetFp) {
        setActiveCacheEntry((prev) =>
          prev ? { ...prev, cues: nextCues, updatedAt: Date.now() } : prev
        );
      }

      pendingCuesSaveRef.current = { fingerprint: targetFp, cues: nextCues };
      if (cacheSaveTimerRef.current !== null) {
        window.clearTimeout(cacheSaveTimerRef.current);
      }
      cacheSaveTimerRef.current = window.setTimeout(() => {
        flushPendingCacheSave();
      }, 250);
    },
    [flushPendingCacheSave]
  );

  const applyHistorySnapshot = useCallback(
    (snap: HistorySnapshot) => {
      cuesRef.current = snap.cues;
      styleRef.current = snap.style;
      aspectRatioRef.current = snap.aspectRatio;
      fitModeRef.current = snap.fitMode;

      setCues(snap.cues);
      setHasCustomCues(true);
      setStyle(snap.style);
      setAspectRatio(snap.aspectRatio);
      setFitMode(snap.fitMode);
      setGenConfig((prev) => ({
        ...prev,
        maxWordsPerLine: snap.style.maxWordsPerLine,
      }));
      scheduleCacheSync(snap.cues);
    },
    [scheduleCacheSync]
  );

  const handleUndo = useCallback(() => {
    const h = historyRef.current;
    if (h.past.length === 0) return;
    const previous = h.past.pop()!;
    h.future.push(captureSnapshot());
    if (h.future.length > MAX_HISTORY_ENTRIES) {
      h.future.shift();
    }
    h.lastCategory = null;
    h.lastRecordedAt = 0;
    applyHistorySnapshot(previous);
    syncHistoryFlags();
  }, [captureSnapshot, applyHistorySnapshot, syncHistoryFlags]);

  const handleRedo = useCallback(() => {
    const h = historyRef.current;
    if (h.future.length === 0) return;
    const next = h.future.pop()!;
    h.past.push(captureSnapshot());
    if (h.past.length > MAX_HISTORY_ENTRIES) {
      h.past.shift();
    }
    h.lastCategory = null;
    h.lastRecordedAt = 0;
    applyHistorySnapshot(next);
    syncHistoryFlags();
  }, [captureSnapshot, applyHistorySnapshot, syncHistoryFlags]);

  // Keyboard shortcuts (Ctrl/Cmd+Z Undo, Ctrl/Cmd+Shift+Z or Ctrl/Cmd+Y Redo, Space play/pause, Left/Right -/+ 2s)
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      const target = e.target as HTMLElement | null;
      if (
        target &&
        (target.tagName === 'INPUT' ||
          target.tagName === 'TEXTAREA' ||
          target.tagName === 'SELECT' ||
          target.isContentEditable)
      ) {
        return;
      }
      if (showApiModal || showExportModal) return;

      if (e.ctrlKey || e.metaKey) {
        const isZ = e.code === 'KeyZ' || e.key.toLowerCase() === 'z';
        const isY = e.code === 'KeyY' || e.key.toLowerCase() === 'y';
        if (isZ) {
          e.preventDefault();
          if (e.shiftKey) {
            handleRedo();
          } else {
            handleUndo();
          }
          return;
        }
        if (isY && !e.shiftKey) {
          e.preventDefault();
          handleRedo();
          return;
        }
      }

      if (e.code === 'Space') {
        e.preventDefault();
        setIsPlaying((p) => !p);
      } else if (e.key === 'ArrowRight') {
        e.preventDefault();
        handleSeekTo(Math.min(videoDuration, liveTimeRef.current + 2));
      } else if (e.key === 'ArrowLeft') {
        e.preventDefault();
        handleSeekTo(Math.max(0, liveTimeRef.current - 2));
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [
    showApiModal,
    showExportModal,
    videoDuration,
    handleSeekTo,
    handleUndo,
    handleRedo,
  ]);

  // Upload video handler with automatic fingerprint lookup & subtitle/checkpoint restore
  const handleVideoUpload = useCallback(
    async (file: File) => {
      flushPendingCacheSave();
      clearHistory();
      const seq = ++uploadSeqRef.current;

      const nextUrl = URL.createObjectURL(file);
      setVideoFile(file);
      setVideoUrl(nextUrl);
      liveTimeRef.current = 0;
      setEditorTime(0);
      setIsPlaying(false);
      setGenError(null);

      try {
        const fingerprint = await computeVideoFingerprint(file);
        if (uploadSeqRef.current !== seq) return;

        setVideoFingerprint(fingerprint);
        videoFingerprintRef.current = fingerprint;

        const cached = getCachedSubtitleByFingerprint(fingerprint);
        const cachedCp = getIncompleteCheckpoint(cached?.checkpoint);
        if (cached && (cached.cues.length > 0 || cachedCp)) {
          const refreshedEntry: CachedSubtitleEntry = {
            ...cached,
            fileName: file.name,
            updatedAt: Date.now(),
          };
          upsertCachedSubtitle(refreshedEntry, true);
          setActiveCacheEntry(refreshedEntry);
          setActiveCheckpoint(cachedCp);
          if (refreshedEntry.cues.length > 0) {
            setCues(refreshedEntry.cues);
            setHasCustomCues(true);
          }
          notify(
            cachedCp
              ? langRef.current === 'fa'
                ? `${cachedCp.completedChunks} از ${cachedCp.totalChunks} قطعه برای «${file.name}» بازیابی شد`
                : `Restored ${cachedCp.completedChunks} of ${cachedCp.totalChunks} chunks for "${file.name}"`
              : langRef.current === 'fa'
                ? `زیرنویس‌های کش‌شده «${file.name}» بازیابی شد`
                : `Restored cached subtitles for "${file.name}"`,
            'success'
          );
          return;
        }

        // Cache miss: clear stale cached entry & checkpoint from any different video
        const hadDifferentCache = Boolean(
          activeCacheEntryRef.current || activeCheckpointRef.current
        );
        setActiveCacheEntry(null);
        setActiveCheckpoint(null);
        if (hadDifferentCache) {
          setHasCustomCues(false);
          setCues(langRef.current === 'fa' ? DEMO_CUES_FA : DEMO_CUES_EN);
        }
        notify(
          langRef.current === 'fa'
            ? `ویدیو «${file.name}» آماده شد`
            : `Loaded "${file.name}"`,
          'success'
        );
      } catch {
        if (uploadSeqRef.current !== seq) return;
        setVideoFingerprint(null);
        videoFingerprintRef.current = null;
        notify(
          langRef.current === 'fa'
            ? `ویدیو «${file.name}» آماده شد`
            : `Loaded "${file.name}"`,
          'success'
        );
      }
    },
    [flushPendingCacheSave, clearHistory, notify]
  );

  // Auto-detect orientation when video metadata loads
  const handleVideoMetadata = useCallback(
    (meta: { duration: number; width: number; height: number }) => {
      if (meta.duration > 0) setVideoDuration(meta.duration);
      const detected: AspectRatioMode =
        meta.width < meta.height ? '9:16' : '16:9';
      setAspectRatio(detected);
    },
    []
  );

  const handleAspectRatioChange = useCallback(
    (next: AspectRatioMode) => {
      if (next === aspectRatioRef.current) return;
      recordHistory();
      aspectRatioRef.current = next;
      setAspectRatio(next);
      scheduleCacheSync(cuesRef.current);
    },
    [recordHistory, scheduleCacheSync]
  );

  const handleFitModeChange = useCallback(
    (next: VideoFitMode) => {
      if (next === fitModeRef.current) return;
      recordHistory();
      fitModeRef.current = next;
      setFitMode(next);
      scheduleCacheSync(cuesRef.current);
    },
    [recordHistory, scheduleCacheSync]
  );

  const handleStyleChange = useCallback(
    (next: SubtitleStyle) => {
      recordHistory();
      styleRef.current = next;
      setStyle(next);
      setGenConfig((prev) => ({
        ...prev,
        maxWordsPerLine: next.maxWordsPerLine,
      }));
    },
    [recordHistory]
  );

  const handlePatchStyle = useCallback(
    (patch: Partial<SubtitleStyle>) => {
      const keys = Object.keys(patch) as Array<keyof SubtitleStyle>;
      const isPositionOnly =
        keys.length > 0 && keys.every((k) => k === 'posX' || k === 'posY');
      const isContinuous =
        keys.length > 0 && keys.every((k) => CONTINUOUS_STYLE_KEYS.has(k));

      const coalesceKey = isPositionOnly
        ? 'style:position'
        : isContinuous
          ? `style:${keys.slice().sort().join(',')}`
          : undefined;

      recordHistory(coalesceKey);
      setStyle((prev) => {
        const next = { ...prev, ...patch };
        styleRef.current = next;
        return next;
      });
      if (patch.maxWordsPerLine !== undefined) {
        setGenConfig((prev) => ({
          ...prev,
          maxWordsPerLine: patch.maxWordsPerLine!,
        }));
      }
    },
    [recordHistory]
  );

  const handlePositionChange = useCallback(
    (posX: number, posY: number) => {
      handlePatchStyle({ posX, posY });
    },
    [handlePatchStyle]
  );

  const handleToggleSafeZone = useCallback(() => {
    setShowSafeZone((v) => !v);
  }, []);

  const handleToggleTheme = useCallback(() => {
    setTheme((t) => (t === 'dark' ? 'light' : 'dark'));
  }, []);

  const handleOpenApiModal = useCallback(() => setShowApiModal(true), []);
  const handleOpenExportModal = useCallback(() => setShowExportModal(true), []);

  // Persist manual cue edits (word text, timings, split, merge, add/delete) with 250ms debounce
  const handleCuesChange = useCallback(
    (nextCues: SubtitleCue[]) => {
      const prevCues = cuesRef.current;
      const sameStructure =
        prevCues.length === nextCues.length &&
        prevCues.every(
          (c, i) =>
            c.id === nextCues[i].id && c.words.length === nextCues[i].words.length
        );
      recordHistory(sameStructure ? 'cues:edit' : undefined);

      cuesRef.current = nextCues;
      setHasCustomCues(true);
      setCues(nextCues);
      scheduleCacheSync(nextCues);
    },
    [recordHistory, scheduleCacheSync]
  );

  // Clear cached subtitles & checkpoint for active entry
  const handleClearCache = useCallback(() => {
    recordHistory();
    if (cacheSaveTimerRef.current !== null) {
      window.clearTimeout(cacheSaveTimerRef.current);
      cacheSaveTimerRef.current = null;
    }
    pendingCuesSaveRef.current = null;

    const entry = activeCacheEntryRef.current;
    if (entry) {
      deleteCachedSubtitle(entry.fingerprint);
    }
    setActiveCacheEntry(null);
    setActiveCheckpoint(null);
    setGenError(null);
    setHasCustomCues(false);
    if (videoFileRef.current) {
      cuesRef.current = [];
      setCues([]);
    } else {
      const fallbackDemo =
        langRef.current === 'fa' ? DEMO_CUES_FA : DEMO_CUES_EN;
      cuesRef.current = fallbackDemo;
      setCues(fallbackDemo);
      setVideoDuration(8);
    }
    notify(
      langRef.current === 'fa'
        ? 'کش زیرنویس پاک شد'
        : 'Subtitle cache cleared',
      'info'
    );
  }, [recordHistory, notify]);

  const handleCancelGenerate = useCallback(() => {
    genAbortRef.current?.abort();
  }, []);

  // Helper to build & persist a CachedSubtitleEntry for the active video
  const saveCacheEntry = useCallback(
    (
      fp: string,
      file: File,
      nextCues: SubtitleCue[],
      checkpoint: TranscriptionCheckpoint | null
    ) => {
      const now = Date.now();
      const cfg = genConfigRef.current;
      const entry: CachedSubtitleEntry = {
        fingerprint: fp,
        fileName: file.name,
        fileSize: file.size,
        duration: videoDurationRef.current,
        cues: nextCues,
        model: cfg.model,
        mode: cfg.mode,
        targetLanguage: cfg.targetLanguage,
        tone: cfg.tone,
        aspectRatio: aspectRatioRef.current,
        fitMode: fitModeRef.current,
        checkpoint,
        createdAt:
          activeCacheEntryRef.current?.fingerprint === fp
            ? activeCacheEntryRef.current.createdAt
            : now,
        updatedAt: now,
      };
      upsertCachedSubtitle(entry, true);
      setActiveCacheEntry(entry);
    },
    []
  );

  // Run AI Subtitle Generation (with auto-retry, cancel & resumable chunk checkpointing)
  const handleGenerateSubtitles = async (forceRestart = false) => {
    if (!videoFile) {
      notify(
        isFa ? 'ابتدا ویدیو آپلود کنید' : 'Please upload a video first',
        'error'
      );
      return;
    }
    if (apiKeys.filter((k) => k.enabled).length === 0) {
      setShowApiModal(true);
      return;
    }

    // Ensure fingerprint is ready before starting so every chunk checkpoint persists immediately
    let fp = videoFingerprintRef.current;
    if (!fp) {
      try {
        fp = await computeVideoFingerprint(videoFile);
        setVideoFingerprint(fp);
        videoFingerprintRef.current = fp;
      } catch {
        fp = null;
      }
    }

    const matchingCheckpoint =
      !forceRestart &&
      activeCheckpoint &&
      activeCheckpoint.completedChunks > 0 &&
      activeCheckpoint.completedChunks < activeCheckpoint.totalChunks &&
      (!activeCacheEntry || !fp || activeCacheEntry.fingerprint === fp)
        ? activeCheckpoint
        : null;

    if (forceRestart) {
      setActiveCheckpoint(null);
    }

    const controller = new AbortController();
    genAbortRef.current = controller;

    setIsGenerating(true);
    setGenError(null);
    setLastKeyEvent(null);
    setGenProgress({ stage: 'extracting', progress: 0.05 });

    let succeeded = false;
    let recordedGenerationHistory = false;

    try {
      const result = await transcribeVideoWithGemini(
        videoFile,
        genConfig,
        apiKeys,
        poolSettings,
        {
          onProgress: (p) => setGenProgress(p),
          onKeysChange: handleApiKeysChange,
          onSettingsChange: handlePoolSettingsChange,
          onEvent: (ev) => setLastKeyEvent(ev),
          resumeCheckpoint: matchingCheckpoint,
          signal: controller.signal,
          onChunkComplete: (checkpoint, partialCues) => {
            if (!recordedGenerationHistory) {
              recordHistory();
              recordedGenerationHistory = true;
            }
            cuesRef.current = partialCues;
            setHasCustomCues(true);
            setCues(partialCues);
            const incomplete = getIncompleteCheckpoint(checkpoint);
            setActiveCheckpoint(incomplete);
            if (fp) {
              try {
                saveCacheEntry(fp, videoFile, partialCues, incomplete);
              } catch {
                // non-fatal
              }
            }
          },
        }
      );

      if (!recordedGenerationHistory) {
        recordHistory();
        recordedGenerationHistory = true;
      }
      succeeded = true;
      cuesRef.current = result.cues;
      setHasCustomCues(true);
      setCues(result.cues);
      setActiveCheckpoint(null);
      setActiveTab('subtitles');
      handleSeekTo(0);

      if (fp) {
        try {
          saveCacheEntry(fp, videoFile, result.cues, null);
        } catch {
          // non-fatal if storage is unavailable
        }
      }

      notify(
        isFa
          ? `${result.cues.length} خط زیرنویس با موفقیت تولید شد`
          : `Generated ${result.cues.length} subtitle cues`,
        'success'
      );
    } catch (err) {
      if (err instanceof TranscriptionPartialError) {
        setHasCustomCues(true);
        setCues(err.partialCues);
        const savedCp = getIncompleteCheckpoint(err.checkpoint) ?? err.checkpoint;
        setActiveCheckpoint(savedCp);
        if (fp) {
          try {
            saveCacheEntry(fp, videoFile, err.partialCues, savedCp);
          } catch {
            // non-fatal
          }
        }

        if (err.aborted) {
          setGenError(null);
          notify(
            isFa
              ? `تولید متوقف شد. ${savedCp.completedChunks} از ${savedCp.totalChunks} قطعه ذخیره شد و می‌توانید ادامه دهید.`
              : `Cancelled. ${savedCp.completedChunks} of ${savedCp.totalChunks} chunks saved so you can resume.`,
            'info'
          );
        } else {
          setGenError(err.message);
          notify(
            isFa
              ? `${savedCp.completedChunks} از ${savedCp.totalChunks} قطعه ذخیره شد. می‌توانید ادامه دهید.`
              : `${savedCp.completedChunks} of ${savedCp.totalChunks} chunks saved. You can resume cleanly.`,
            'error'
          );
        }
      } else if (
        controller.signal.aborted ||
        (err instanceof Error && err.name === 'AbortError')
      ) {
        setGenError(null);
        notify(
          isFa ? 'تولید زیرنویس لغو شد' : 'Subtitle generation cancelled',
          'info'
        );
      } else {
        const msg = err instanceof Error ? err.message : String(err);
        setGenError(msg);
        notify(msg, 'error');
      }
    } finally {
      genAbortRef.current = null;
      setIsGenerating(false);
      if (!succeeded) {
        setGenProgress(null);
      }
    }
  };

  const isCurrentVideoCached = Boolean(
    videoFile &&
      videoFingerprint &&
      activeCacheEntry &&
      activeCacheEntry.fingerprint === videoFingerprint
  );

  const handleTabClick = useCallback(
    (tabId: InspectorTab) => {
      const isMobileViewport =
        typeof window !== 'undefined' &&
        window.matchMedia('(max-width: 1023px)').matches;

      if (isMobileViewport) {
        if (isMobilePanelMinimized) {
          setActiveTab(tabId);
          setIsMobilePanelMinimized(false);
        } else if (activeTab === tabId) {
          setIsMobilePanelMinimized(true);
        } else {
          setActiveTab(tabId);
        }
      } else {
        setActiveTab(tabId);
      }
    },
    [activeTab, isMobilePanelMinimized]
  );

  const handleMobileSheetPointerDown = (
    e: React.PointerEvent<HTMLDivElement>
  ) => {
    mobileHandleDragRef.current = { startY: e.clientY, didSwipe: false };
    try {
      e.currentTarget.setPointerCapture(e.pointerId);
    } catch {
      // ignore if capture is unavailable (e.g., synthetic pointer events)
    }
  };

  const handleMobileSheetPointerMove = (
    e: React.PointerEvent<HTMLDivElement>
  ) => {
    const drag = mobileHandleDragRef.current;
    if (!drag || drag.didSwipe) return;
    const dy = e.clientY - drag.startY;
    if (dy > 28) {
      drag.didSwipe = true;
      setIsMobilePanelMinimized(true);
    } else if (dy < -28) {
      drag.didSwipe = true;
      setIsMobilePanelMinimized(false);
    }
  };

  const handleMobileSheetPointerUp = (
    e: React.PointerEvent<HTMLDivElement>
  ) => {
    const drag = mobileHandleDragRef.current;
    mobileHandleDragRef.current = null;
    try {
      if (e.currentTarget.hasPointerCapture(e.pointerId)) {
        e.currentTarget.releasePointerCapture(e.pointerId);
      }
    } catch {
      // ignore
    }
    if (drag && !drag.didSwipe) {
      const dy = Math.abs(e.clientY - drag.startY);
      if (dy <= 12) {
        setIsMobilePanelMinimized((v) => !v);
      }
    }
  };

  const tabs: Array<{
    id: InspectorTab;
    labelFa: string;
    labelEn: string;
    icon: React.FC<{ className?: string }>;
  }> = [
    { id: 'generate', labelFa: 'هوش مصنوعی', labelEn: 'AI', icon: Sparkles },
    { id: 'subtitles', labelFa: 'زیرنویس', labelEn: 'Subtitles', icon: Captions },
    { id: 'style', labelFa: 'استایل', labelEn: 'Style', icon: Palette },
    { id: 'fonts', labelFa: 'فونت‌ها', labelEn: 'Fonts', icon: Type },
  ];

  return (
    <div className="h-dvh flex flex-col bg-[var(--bg-canvas)] text-[var(--text-primary)] overflow-hidden">
      {/* Compact Studio Header */}
      <Header
        aspectRatio={aspectRatio}
        onAspectRatioChange={handleAspectRatioChange}
        theme={theme}
        onToggleTheme={handleToggleTheme}
        apiKeys={apiKeys}
        onOpenApiModal={handleOpenApiModal}
        onOpenExportModal={handleOpenExportModal}
        hasCues={cues.length > 0}
        hasVideo={Boolean(videoFile)}
      />

      {/* Responsive Studio Workspace: Stacked on Mobile (9:16), Side-by-Side on Desktop (16:9) */}
      <main className="flex-1 min-h-0 flex flex-col lg:flex-row h-[calc(100dvh-52px)] lg:h-[calc(100dvh-56px)]">
        {/* Live GPU Video + Transparent Subtitle Canvas Stage */}
        <VideoStage
          videoUrl={videoUrl}
          videoFileName={videoFile?.name ?? null}
          cues={cues}
          style={style}
          aspectRatio={aspectRatio}
          fitMode={fitMode}
          showSafeZone={showSafeZone}
          duration={videoDuration}
          isPlaying={isPlaying}
          expandedOnMobile={isMobilePanelMinimized}
          liveTimeRef={liveTimeRef}
          seekTrigger={seekTrigger}
          onVideoUpload={handleVideoUpload}
          onVideoMetadata={handleVideoMetadata}
          onTimeUpdate={handleTimeUpdate}
          onPlayingChange={setIsPlaying}
          onFitModeChange={handleFitModeChange}
          onToggleSafeZone={handleToggleSafeZone}
          onPositionChange={handlePositionChange}
          canUndo={historyFlags.canUndo}
          canRedo={historyFlags.canRedo}
          onUndo={handleUndo}
          onRedo={handleRedo}
        />

        {/* Side / Bottom Tabbed Inspector (collapsible on < lg, always open on lg:) */}
        <aside
          data-mobile-minimized={isMobilePanelMinimized ? 'true' : 'false'}
          className={`${
            isMobilePanelMinimized ? 'shrink-0' : 'flex-1 min-h-0'
          } lg:flex-none lg:shrink-0 lg:w-[400px] xl:w-[420px] bg-[var(--bg-surface)] border-t lg:border-t-0 lg:border-s border-[var(--border-subtle)] flex flex-col`}
        >
          {/* Mobile-only Minimal Grab/Swipe Handle Strip */}
          <div
            role="button"
            tabIndex={0}
            data-mobile-sheet-handle="true"
            aria-expanded={!isMobilePanelMinimized}
            aria-label={
              isMobilePanelMinimized
                ? isFa
                  ? 'باز کردن تنظیمات'
                  : 'Expand settings'
                : isFa
                  ? 'کوچک کردن تنظیمات'
                  : 'Minimize settings'
            }
            onPointerDown={handleMobileSheetPointerDown}
            onPointerMove={handleMobileSheetPointerMove}
            onPointerUp={handleMobileSheetPointerUp}
            onPointerCancel={handleMobileSheetPointerUp}
            onKeyDown={(e) => {
              if (e.key === 'Enter' || e.key === ' ') {
                e.preventDefault();
                setIsMobilePanelMinimized((v) => !v);
              }
            }}
            className="lg:hidden shrink-0 h-5 flex items-center justify-center touch-none cursor-grab active:cursor-grabbing select-none hover:bg-[var(--bg-elevated)]/40 transition-[background-color] duration-150"
          >
            <span
              className="w-9 h-1 rounded-full bg-[var(--border-strong)]"
              aria-hidden="true"
            />
          </div>

          {/* 4-Tab Bar + Mobile Minimize/Expand Toggle */}
          <div
            className={`shrink-0 flex items-stretch bg-[var(--bg-surface)] ${
              isMobilePanelMinimized
                ? 'border-b-0 lg:border-b lg:border-[var(--border-subtle)]'
                : 'border-b border-[var(--border-subtle)]'
            }`}
          >
            <nav
              aria-label={isFa ? 'ابزارهای استودیو' : 'Studio Inspector Tabs'}
              className="flex-1 min-w-0 grid grid-cols-4"
            >
              {tabs.map((tab) => {
                const Icon = tab.icon;
                const isActive = activeTab === tab.id;
                return (
                  <button
                    key={tab.id}
                    type="button"
                    onClick={() => handleTabClick(tab.id)}
                    aria-current={isActive ? 'page' : undefined}
                    className={`relative h-11 px-1 flex items-center justify-center gap-1 sm:gap-1.5 text-xs font-semibold cursor-pointer transition-[color,background-color] duration-150 ${
                      isActive
                        ? isMobilePanelMinimized
                          ? 'text-[var(--text-primary)] lg:text-[var(--accent)] lg:bg-[var(--accent-soft)]/35'
                          : 'text-[var(--accent)] bg-[var(--accent-soft)]/35'
                        : 'text-[var(--text-secondary)] hover:text-[var(--text-primary)] hover:bg-[var(--bg-elevated)]/50'
                    }`}
                  >
                    <Icon className="w-3.5 h-3.5 shrink-0" />
                    <span className="truncate">
                      {isFa ? tab.labelFa : tab.labelEn}
                    </span>
                    {isActive && (
                      <span
                        className={`absolute bottom-0 inset-x-2.5 h-0.5 rounded-full bg-[var(--accent)] ${
                          isMobilePanelMinimized ? 'hidden lg:block' : 'block'
                        }`}
                      />
                    )}
                  </button>
                );
              })}
            </nav>

            {/* Mobile-only Minimize / Expand Chevron Button */}
            <button
              type="button"
              data-mobile-panel-toggle="true"
              onClick={() => setIsMobilePanelMinimized((v) => !v)}
              aria-expanded={!isMobilePanelMinimized}
              aria-label={
                isMobilePanelMinimized
                  ? isFa
                    ? 'باز کردن تنظیمات'
                    : 'Expand settings'
                  : isFa
                    ? 'کوچک کردن تنظیمات'
                    : 'Minimize settings'
              }
              title={
                isMobilePanelMinimized
                  ? isFa
                    ? 'باز کردن تنظیمات'
                    : 'Expand settings'
                  : isFa
                    ? 'کوچک کردن تنظیمات'
                    : 'Minimize settings'
              }
              className="lg:hidden shrink-0 w-10 h-11 flex items-center justify-center border-s border-[var(--border-subtle)] text-[var(--text-secondary)] hover:text-[var(--text-primary)] hover:bg-[var(--bg-elevated)]/60 cursor-pointer transition-[background-color,color,transform] duration-150"
            >
              {isMobilePanelMinimized ? (
                <ChevronUp className="w-4 h-4" />
              ) : (
                <ChevronDown className="w-4 h-4" />
              )}
            </button>
          </div>

          {/* Tab Panel Content (collapsed on mobile when minimized, always visible on desktop) */}
          <div
            data-inspector-body="true"
            className={
              isMobilePanelMinimized
                ? 'hidden lg:block lg:flex-1 lg:min-h-0 lg:overflow-y-auto'
                : 'flex-1 min-h-0 overflow-y-auto'
            }
          >
            {activeTab === 'generate' && (
              <GeneratePanel
                hasVideo={Boolean(videoFile)}
                isCurrentVideoCached={isCurrentVideoCached}
                activeCheckpoint={activeCheckpoint}
                apiKeys={apiKeys}
                poolSettings={poolSettings}
                availableModels={availableModels}
                config={genConfig}
                isGenerating={isGenerating}
                progress={genProgress}
                lastKeyEvent={lastKeyEvent}
                errorMessage={genError}
                onConfigChange={(patch) => {
                  setGenConfig((prev) => ({ ...prev, ...patch }));
                  if (patch.maxWordsPerLine !== undefined) {
                    setStyle((prev) => ({
                      ...prev,
                      maxWordsPerLine: patch.maxWordsPerLine!,
                    }));
                  }
                }}
                onModelsLoaded={setAvailableModels}
                onApiKeysChange={handleApiKeysChange}
                onPoolSettingsChange={handlePoolSettingsChange}
                onOpenApiModal={handleOpenApiModal}
                onGenerate={handleGenerateSubtitles}
                onCancelGenerate={handleCancelGenerate}
                onNotify={notify}
              />
            )}

            {activeTab === 'subtitles' && (
              <SubtitleEditorPanel
                cues={cues}
                currentTime={editorTime}
                maxWordsPerLine={style.maxWordsPerLine}
                activeCacheEntry={activeCacheEntry}
                hasVideo={Boolean(videoFile)}
                onCuesChange={handleCuesChange}
                onSeekTo={handleSeekTo}
                onClearCache={handleClearCache}
              />
            )}

            {activeTab === 'style' && (
              <StylePanel
                style={style}
                customFonts={customFonts}
                onStyleChange={handleStyleChange}
                onPatchStyle={handlePatchStyle}
              />
            )}

            {activeTab === 'fonts' && (
              <FontsPanel
                activeFontFamily={style.fontFamily}
                customFonts={customFonts}
                storageBytes={fontsStorageBytes}
                onSelectFont={(fontFamily) => handlePatchStyle({ fontFamily })}
                onFontsUpdated={refreshFonts}
                onNotify={notify}
              />
            )}
          </div>
        </aside>
      </main>

      {/* Modals */}
      <ApiSettingsModal
        open={showApiModal}
        apiKeys={apiKeys}
        poolSettings={poolSettings}
        onClose={() => setShowApiModal(false)}
        onApiKeysChange={handleApiKeysChange}
        onPoolSettingsChange={handlePoolSettingsChange}
        onNotify={notify}
      />

      <ExportModal
        open={showExportModal}
        videoFile={videoFile}
        cues={cues}
        style={style}
        aspectRatio={aspectRatio}
        fitMode={fitMode}
        onClose={() => setShowExportModal(false)}
        onNotify={notify}
      />

      {/* Toast Notification (positioned cleanly above docked mobile tab bar) */}
      {toast && (
        <div
          role="status"
          aria-live="polite"
          className="fixed bottom-16 lg:bottom-4 start-1/2 -translate-x-1/2 rtl:translate-x-1/2 z-50 px-4 py-2.5 rounded-xl bg-[var(--bg-elevated)] border border-[var(--border-strong)] shadow-xl flex items-center gap-2 text-xs font-medium text-[var(--text-primary)] animate-slide-up max-w-[90vw]"
        >
          {toast.tone === 'success' ? (
            <CheckCircle2 className="w-4 h-4 text-[var(--success)] shrink-0" />
          ) : toast.tone === 'error' ? (
            <AlertCircle className="w-4 h-4 text-[var(--danger)] shrink-0" />
          ) : (
            <Info className="w-4 h-4 text-[var(--accent)] shrink-0" />
          )}
          <span className="truncate">{toast.message}</span>
        </div>
      )}
    </div>
  );
}

export default App;
