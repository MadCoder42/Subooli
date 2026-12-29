export type Language = 'fa' | 'en';

export type ThemeMode = 'dark' | 'light';

export type AspectRatioMode = '9:16' | '16:9';

export type VideoFitMode = 'cover' | 'contain' | 'blur';

export type TextDirectionMode = 'auto' | 'rtl' | 'ltr';

export type AnimationPresetId =
  | 'pop-pill'
  | 'hormozi-bold'
  | 'karaoke-sweep'
  | 'neon-glow'
  | 'minimal-clean';

export interface WordToken {
  id: string;
  word: string;
  start: number;
  end: number;
}

export interface SubtitleCue {
  id: string;
  words: WordToken[];
  start: number;
  end: number;
  direction?: 'rtl' | 'ltr';
}

export interface SubtitleStyle {
  presetId: AnimationPresetId;
  fontFamily: string;
  fontSize: number;
  fontWeight: number;
  textColor: string;
  activeWordColor: string;
  upcomingOpacity: number;
  activePillEnabled: boolean;
  activePillColor: string;
  activePillRadius: number;
  activePillPaddingX: number;
  activePillPaddingY: number;
  boxBgEnabled: boolean;
  boxBgColor: string;
  boxBgOpacity: number;
  boxBgRadius: number;
  boxBgPaddingX: number;
  boxBgPaddingY: number;
  strokeEnabled: boolean;
  strokeColor: string;
  strokeWidth: number;
  shadowEnabled: boolean;
  shadowColor: string;
  shadowBlur: number;
  popScale: number;
  maxWordsPerLine: number;
  lineHeight: number;
  uppercase: boolean;
  direction: TextDirectionMode;
  posX: number;
  posY: number;
}

export interface StylePreset {
  id: AnimationPresetId;
  nameFa: string;
  nameEn: string;
  previewColor: string;
  previewAccent: string;
  style: Partial<SubtitleStyle>;
}

export type KeySelectionMode = 'fallback' | 'round-robin';

export type ApiKeyStatus = 'idle' | 'healthy' | 'rate_limited' | 'invalid';

export interface ApiKeyItem {
  id: string;
  label: string;
  key: string;
  enabled: boolean;
  status: ApiKeyStatus;
  cooldownUntil: number | null;
  usageCount: number;
  lastUsedAt: number | null;
  lastError: string | null;
}

export interface ApiPoolSettings {
  mode: KeySelectionMode;
  roundRobinIndex: number;
  cooldownSeconds: number;
}

export interface KeyExecutionEvent {
  type: 'attempt' | 'success' | 'rate_limit' | 'error' | 'fallback' | 'retry';
  keyId: string;
  keyLabel: string;
  message: string;
  status?: number;
}

export interface GeminiModelInfo {
  id: string;
  displayName: string;
  description: string;
  supportedGenerationMethods: string[];
}

export type TranscriptionMode = 'transcribe' | 'translate';

export type TranslationTone = 'colloquial' | 'formal';

export interface TranscriptionConfig {
  model: string;
  mode: TranscriptionMode;
  sourceLanguage: string;
  targetLanguage: string;
  tone: TranslationTone;
  maxWordsPerLine: number;
  chunkDurationSec: number;
}

export interface TranscriptionProgress {
  stage: 'extracting' | 'transcribing' | 'processing' | 'done';
  progress: number;
  chunkIndex?: number;
  totalChunks?: number;
  activeKeyLabel?: string;
  detail?: string;
  retryAttempt?: number;
  maxRetries?: number;
  retryCountdownSec?: number;
  isRetrying?: boolean;
}

export interface TranscriptionCheckpoint {
  completedChunks: number;
  totalChunks: number;
  chunkDurationSec: number;
  words: WordToken[];
  detectedLanguage: string;
  model: string;
  mode: TranscriptionMode;
  sourceLanguage: string;
  targetLanguage: string;
  tone: TranslationTone;
  lastError?: string;
}

export interface CustomFontRecord {
  id: string;
  name: string;
  family: string;
  fileName: string;
  sizeBytes: number;
  format: string;
  addedAt: number;
}

export interface BuiltinFont {
  name: string;
  family: string;
  script: 'fa' | 'en' | 'both';
}

export type ExportResolution = '720p' | '1080p' | 'original';

export type ExportQuality = 'original' | 'high' | 'compact';

export interface SourceVideoMetadata {
  width: number;
  height: number;
  duration: number;
  fps: number;
  videoBitrate: number; // bits/sec
  videoCodec: string | null;
  hasAudio: boolean;
  audioCodec: string | null;
  audioBitrate: number; // bits/sec
  audioSampleRate: number | null;
  audioChannels: number | null;
  fileSize: number;
}

export type ExportEngineKind = 'webcodecs-gpu' | 'webcodecs-cpu' | 'mediarecorder';

export interface ExportCapabilities {
  webCodecsAvailable: boolean;
  h264Gpu: boolean;
  h264Cpu: boolean;
  recommendedEngine: ExportEngineKind;
}

export interface ExportProgress {
  phase: 'preparing' | 'rendering' | 'encoding' | 'finalizing' | 'done';
  progress: number;
  currentFrame: number;
  totalFrames: number;
  etaSeconds?: number;
  engine?: ExportEngineKind;
  fallbackReason?: string;
}
