import React, { useEffect, useRef, useState } from 'react';
import {
  X,
  Film,
  FileText,
  Download,
  AlertCircle,
  CheckCircle2,
  Square,
} from 'lucide-react';
import { useI18n } from '../i18n/LanguageContext';
import type {
  AspectRatioMode,
  ExportProgress,
  ExportResolution,
  SubtitleCue,
  SubtitleStyle,
  VideoFitMode,
} from '../types/subtitle';
import { exportSubtitledVideo } from '../engine/videoExporter';
import {
  downloadBlob,
  downloadTextFile,
  generateSRT,
  generateVTT,
} from '../engine/subtitleExporter';

interface ExportModalProps {
  open: boolean;
  videoFile: File | null;
  cues: SubtitleCue[];
  style: SubtitleStyle;
  aspectRatio: AspectRatioMode;
  fitMode: VideoFitMode;
  onClose: () => void;
  onNotify: (msg: string, tone?: 'info' | 'success' | 'error') => void;
}

export const ExportModal: React.FC<ExportModalProps> = ({
  open,
  videoFile,
  cues,
  style,
  aspectRatio,
  fitMode,
  onClose,
  onNotify,
}) => {
  const { lang } = useI18n();
  const isFa = lang === 'fa';

  const [resolution, setResolution] = useState<ExportResolution>('1080p');
  const [isExporting, setIsExporting] = useState(false);
  const [progress, setProgress] = useState<ExportProgress | null>(null);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const abortRef = useRef<AbortController | null>(null);

  useEffect(() => {
    if (!open) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape' && !isExporting) onClose();
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [open, isExporting, onClose]);

  if (!open) return null;

  const baseName = videoFile
    ? videoFile.name.replace(/\.[^.]+$/, '')
    : 'subooli-subtitles';

  const handleExportVideo = async () => {
    if (!videoFile) return;
    setIsExporting(true);
    setErrorMsg(null);
    setProgress({
      phase: 'preparing',
      progress: 0,
      currentFrame: 0,
      totalFrames: 0,
    });

    const controller = new AbortController();
    abortRef.current = controller;

    try {
      const result = await exportSubtitledVideo({
        videoFile,
        cues,
        style,
        aspectRatio,
        fitMode,
        resolution,
        fps: 30,
        signal: controller.signal,
        onProgress: (p) => setProgress(p),
      });

      downloadBlob(result.blob, `${baseName}-subooli.${result.extension}`);
      onNotify(
        isFa
          ? `ویدیو با فرمت ${result.extension.toUpperCase()} با موفقیت ذخیره شد`
          : `Exported ${result.extension.toUpperCase()} video successfully`,
        'success'
      );
    } catch (err) {
      if (controller.signal.aborted) {
        onNotify(isFa ? 'خروجی ویدیو لغو شد' : 'Video export cancelled', 'info');
      } else {
        const msg = err instanceof Error ? err.message : String(err);
        setErrorMsg(msg);
      }
    } finally {
      setIsExporting(false);
      abortRef.current = null;
    }
  };

  const handleCancelExport = () => {
    abortRef.current?.abort();
  };

  const handleDownloadSRT = () => {
    const content = generateSRT(cues);
    downloadTextFile(content, `${baseName}.srt`, 'text/plain;charset=utf-8');
    onNotify(isFa ? 'فایل SRT دانلود شد' : 'Downloaded SRT file', 'success');
  };

  const handleDownloadVTT = () => {
    const content = generateVTT(cues);
    downloadTextFile(content, `${baseName}.vtt`, 'text/vtt;charset=utf-8');
    onNotify(isFa ? 'فایل VTT دانلود شد' : 'Downloaded VTT file', 'success');
  };

  const phaseText = (phase: ExportProgress['phase']) => {
    switch (phase) {
      case 'preparing':
        return isFa ? 'آماده‌سازی ویدیو و صدا...' : 'Preparing video & audio...';
      case 'rendering':
        return isFa ? 'رندر فریم‌ها با زیرنویس...' : 'Rendering subtitled frames...';
      case 'encoding':
        return isFa ? 'کدگذاری MP4...' : 'Encoding MP4...';
      case 'finalizing':
        return isFa ? 'نهایی‌سازی فایل ویدیو...' : 'Finalizing video file...';
      case 'done':
        return isFa ? 'آماده دانلود!' : 'Complete!';
    }
  };

  const fitLabel =
    fitMode === 'cover'
      ? isFa
        ? 'پر کردن کادر'
        : 'Cover'
      : fitMode === 'contain'
        ? isFa
          ? 'نمایش کامل'
          : 'Fit'
        : isFa
          ? 'پس‌زمینه تار'
          : 'Blur';

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/60 backdrop-blur-xs animate-fade-in"
      onClick={(e) => {
        if (e.target === e.currentTarget && !isExporting) onClose();
      }}
      role="dialog"
      aria-modal="true"
      aria-labelledby="export-modal-title"
    >
      <div className="w-full max-w-lg rounded-2xl bg-[var(--bg-surface)] border border-[var(--border-strong)] shadow-2xl overflow-hidden animate-scale-in">
        {/* Header */}
        <div className="px-5 py-4 border-b border-[var(--border-subtle)] flex items-center justify-between">
          <h2
            id="export-modal-title"
            className="text-sm font-semibold text-[var(--text-primary)]"
          >
            {isFa ? 'خروجی ویدیو و زیرنویس' : 'Export Video & Subtitles'}
          </h2>
          <button
            type="button"
            disabled={isExporting}
            onClick={onClose}
            aria-label={isFa ? 'بستن' : 'Close'}
            className="w-8 h-8 rounded-lg flex items-center justify-center text-[var(--text-secondary)] hover:text-[var(--text-primary)] hover:bg-[var(--bg-elevated)] disabled:opacity-40 cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <div className="divide-y divide-[var(--border-subtle)]">
          {/* Video Export Section */}
          <div className="p-5 space-y-4">
            <div className="flex items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                <Film className="w-4 h-4 text-[var(--accent)]" />
                <span className="text-xs font-semibold text-[var(--text-primary)]">
                  {isFa ? 'خروجی ویدیو با زیرنویس چسبیده (MP4)' : 'Burned-in Video (MP4)'}
                </span>
              </div>
              <span className="text-xs tabular-nums text-[var(--text-secondary)]">
                {aspectRatio} · {fitLabel}
              </span>
            </div>

            {/* Resolution Selector */}
            <div className="space-y-1.5">
              <span className="block text-xs text-[var(--text-secondary)]">
                {isFa ? 'کیفیت خروجی' : 'Export Resolution'}
              </span>
              <div className="grid grid-cols-3 bg-[var(--bg-elevated)] p-0.5 rounded-lg border border-[var(--border-subtle)]">
                {(
                  [
                    { id: '720p', label: '720p' },
                    { id: '1080p', label: '1080p' },
                    { id: 'original', label: isFa ? 'اصلی' : 'Original' },
                  ] as Array<{ id: ExportResolution; label: string }>
                ).map((opt) => (
                  <button
                    key={opt.id}
                    type="button"
                    disabled={isExporting}
                    onClick={() => setResolution(opt.id)}
                    aria-pressed={resolution === opt.id}
                    className={`h-8 rounded-md text-xs font-medium tabular-nums cursor-pointer transition-[background-color,color] duration-150 ${
                      resolution === opt.id
                        ? 'bg-[var(--bg-surface)] text-[var(--text-primary)] shadow-2xs'
                        : 'text-[var(--text-secondary)] hover:text-[var(--text-primary)]'
                    }`}
                  >
                    {opt.label}
                  </button>
                ))}
              </div>
            </div>

            {/* Progress Bar */}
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
                <div className="flex items-center justify-between text-xs">
                  <span className="font-medium text-[var(--text-primary)] flex items-center gap-1.5">
                    {progress.phase === 'done' && (
                      <CheckCircle2 className="w-3.5 h-3.5 text-[var(--success)]" />
                    )}
                    <span>{phaseText(progress.phase)}</span>
                  </span>
                  <span className="tabular-nums font-semibold text-[var(--accent)]">
                    {pct}%
                  </span>
                </div>

                <div className="h-1.5 rounded-full bg-[var(--bg-surface)] overflow-hidden">
                  <div
                    className="h-full rounded-full transition-[width] duration-150"
                    style={{
                      width: `${Math.max(2, pct)}%`,
                      background:
                        'linear-gradient(90deg, var(--accent) 0%, var(--accent-2) 100%)',
                    }}
                  />
                </div>

                {progress.totalFrames > 0 && (
                  <div className="flex items-center justify-between text-xs text-[var(--text-muted)] tabular-nums">
                    <span>
                      {isFa ? 'فریم' : 'Frame'} {progress.currentFrame} /{' '}
                      {progress.totalFrames}
                    </span>
                    {progress.etaSeconds !== undefined && progress.etaSeconds > 0 && (
                      <span>
                        ~{Math.ceil(progress.etaSeconds)}s{' '}
                        {isFa ? 'باقیمانده' : 'left'}
                      </span>
                    )}
                  </div>
                )}
              </div>
              );
            })()}

            {errorMsg && (
              <div className="p-3 rounded-xl bg-[var(--danger)]/10 border border-[var(--danger)]/30 flex items-start gap-2 text-xs text-[var(--danger)]">
                <AlertCircle className="w-4 h-4 shrink-0 mt-0.5" />
                <p className="break-words">{errorMsg}</p>
              </div>
            )}

            <div className="flex items-center gap-2">
              <button
                type="button"
                disabled={!videoFile || isExporting}
                onClick={handleExportVideo}
                className="flex-1 h-10 rounded-xl text-xs font-semibold text-white flex items-center justify-center gap-2 cursor-pointer disabled:opacity-45 disabled:cursor-not-allowed transition-[opacity,transform] duration-150 active:scale-[0.99]"
                style={{
                  background:
                    'linear-gradient(135deg, var(--accent) 0%, var(--accent-2) 100%)',
                }}
              >
                <Download className="w-4 h-4" />
                <span>
                  {isExporting
                    ? isFa
                      ? 'در حال رندر ویدیو...'
                      : 'Rendering Video...'
                    : isFa
                      ? 'رندر و دانلود MP4'
                      : 'Render & Download MP4'}
                </span>
              </button>

              {isExporting && (
                <button
                  type="button"
                  onClick={handleCancelExport}
                  className="h-10 px-3.5 rounded-xl text-xs font-semibold bg-[var(--danger)]/15 hover:bg-[var(--danger)]/25 text-[var(--danger)] flex items-center gap-1.5 cursor-pointer"
                >
                  <Square className="w-3.5 h-3.5 fill-current" />
                  <span>{isFa ? 'لغو' : 'Cancel'}</span>
                </button>
              )}
            </div>

            {!videoFile && (
              <p className="text-xs text-[var(--text-muted)]">
                {isFa
                  ? 'برای خروجی ویدیو ابتدا یک فایل ویدیو آپلود کنید.'
                  : 'Upload a video file first to render an MP4 export.'}
              </p>
            )}
          </div>

          {/* Subtitle Files Section */}
          <div className="p-5 space-y-3">
            <div className="flex items-center gap-2">
              <FileText className="w-4 h-4 text-[var(--text-secondary)]" />
              <span className="text-xs font-semibold text-[var(--text-primary)]">
                {isFa ? 'فایل‌های متنی زیرنویس' : 'Subtitle Files'}
              </span>
            </div>

            <div className="grid grid-cols-2 gap-2.5">
              <button
                type="button"
                disabled={cues.length === 0}
                onClick={handleDownloadSRT}
                className="h-10 px-3 rounded-xl bg-[var(--bg-elevated)] hover:bg-[var(--bg-hover)] border border-[var(--border-subtle)] text-xs font-semibold text-[var(--text-primary)] flex items-center justify-center gap-2 disabled:opacity-45 cursor-pointer transition-[background-color] duration-150"
              >
                <Download className="w-3.5 h-3.5 text-[var(--accent)]" />
                <span>SRT (.srt)</span>
              </button>

              <button
                type="button"
                disabled={cues.length === 0}
                onClick={handleDownloadVTT}
                className="h-10 px-3 rounded-xl bg-[var(--bg-elevated)] hover:bg-[var(--bg-hover)] border border-[var(--border-subtle)] text-xs font-semibold text-[var(--text-primary)] flex items-center justify-center gap-2 disabled:opacity-45 cursor-pointer transition-[background-color] duration-150"
              >
                <Download className="w-3.5 h-3.5 text-[var(--accent)]" />
                <span>VTT (.vtt)</span>
              </button>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
};
