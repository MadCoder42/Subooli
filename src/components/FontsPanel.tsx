import React, { useRef, useState } from 'react';
import { Upload, Trash2, Check, HardDrive } from 'lucide-react';
import { useI18n } from '../i18n/LanguageContext';
import type { CustomFontRecord } from '../types/subtitle';
import {
  BUILTIN_FONTS,
  uploadCustomFont,
  deleteCustomFont,
} from '../services/fontStore';

interface FontsPanelProps {
  activeFontFamily: string;
  customFonts: CustomFontRecord[];
  storageBytes: number;
  onSelectFont: (fontFamily: string) => void;
  onFontsUpdated: () => Promise<void>;
  onNotify: (msg: string, tone?: 'info' | 'success' | 'error') => void;
}

function formatBytes(bytes: number): string {
  if (bytes <= 0) return '0 KB';
  if (bytes < 1024 * 1024) {
    return `${Math.max(1, Math.round(bytes / 1024))} KB`;
  }
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
}

export const FontsPanel: React.FC<FontsPanelProps> = ({
  activeFontFamily,
  customFonts,
  storageBytes,
  onSelectFont,
  onFontsUpdated,
  onNotify,
}) => {
  const { lang } = useI18n();
  const isFa = lang === 'fa';

  const inputRef = useRef<HTMLInputElement | null>(null);
  const [isDragging, setIsDragging] = useState(false);
  const [isUploading, setIsUploading] = useState(false);

  const handleUploadFiles = async (files: FileList | null) => {
    if (!files || files.length === 0) return;
    setIsUploading(true);
    let lastAdded: CustomFontRecord | null = null;
    try {
      for (const file of Array.from(files)) {
        lastAdded = await uploadCustomFont(file);
      }
      await onFontsUpdated();
      if (lastAdded) {
        onSelectFont(lastAdded.family);
        onNotify(
          isFa
            ? `فونت «${lastAdded.name}» در حافظه مرورگر ذخیره و فعال شد`
            : `Font "${lastAdded.name}" cached in browser and applied`,
          'success'
        );
      }
    } catch (err) {
      const msg = err instanceof Error ? err.message : String(err);
      onNotify(msg, 'error');
    } finally {
      setIsUploading(false);
    }
  };

  const handleDelete = async (font: CustomFontRecord) => {
    try {
      await deleteCustomFont(font.id);
      if (activeFontFamily === font.family) {
        onSelectFont('Vazirmatn');
      }
      await onFontsUpdated();
      onNotify(
        isFa ? `فونت «${font.name}» حذف شد` : `Deleted font "${font.name}"`,
        'info'
      );
    } catch (err) {
      const msg = err instanceof Error ? err.message : String(err);
      onNotify(msg, 'error');
    }
  };

  return (
    <div className="flex flex-col divide-y divide-[var(--border-subtle)]">
      {/* Upload Dropzone & Cache Storage Meter */}
      <div className="p-4 space-y-3">
        <input
          ref={inputRef}
          type="file"
          multiple
          accept=".ttf,.otf,.woff,.woff2"
          className="hidden"
          onChange={(e) => {
            handleUploadFiles(e.target.files);
            e.target.value = '';
          }}
        />

        <button
          type="button"
          onClick={() => inputRef.current?.click()}
          onDragOver={(e) => {
            e.preventDefault();
            setIsDragging(true);
          }}
          onDragLeave={() => setIsDragging(false)}
          onDrop={(e) => {
            e.preventDefault();
            setIsDragging(false);
            handleUploadFiles(e.dataTransfer.files);
          }}
          disabled={isUploading}
          className={`w-full p-5 rounded-xl border border-dashed flex flex-col items-center justify-center gap-2 text-center cursor-pointer transition-[background-color,border-color] duration-150 ${
            isDragging
              ? 'border-[var(--accent)] bg-[var(--accent-soft)]'
              : 'border-[var(--border-strong)] bg-[var(--bg-elevated)]/60 hover:bg-[var(--bg-elevated)]'
          }`}
        >
          <div className="w-9 h-9 rounded-lg bg-[var(--accent-soft)] text-[var(--accent)] flex items-center justify-center">
            <Upload className="w-4 h-4" />
          </div>
          <div className="space-y-0.5">
            <p className="text-xs font-semibold text-[var(--text-primary)]">
              {isUploading
                ? isFa
                  ? 'در حال بارگذاری فونت...'
                  : 'Loading font...'
                : isFa
                  ? 'آپلود فونت دلخواه (TTF, OTF, WOFF2)'
                  : 'Upload Custom Font (TTF, OTF, WOFF2)'}
            </p>
            <p className="text-xs text-[var(--text-muted)]">
              {isFa
                ? 'فایل فونت را بکشید یا کلیک کنید تا در حافظه مرورگر کش شود'
                : 'Drag & drop or click to cache permanently in browser'}
            </p>
          </div>
        </button>

        <div className="flex items-center justify-between text-xs text-[var(--text-secondary)]">
          <span className="flex items-center gap-1.5">
            <HardDrive className="w-3.5 h-3.5 text-[var(--text-muted)]" />
            <span>
              {isFa ? 'حجم کش فونت در مرورگر' : 'Browser font cache'}
            </span>
          </span>
          <span dir="ltr" className="tabular-nums font-medium text-[var(--text-primary)]">
            {formatBytes(storageBytes)}
          </span>
        </div>
      </div>

      {/* Custom Cached Fonts */}
      <div className="p-4 space-y-2.5">
        <div className="flex items-center justify-between">
          <span className="text-xs font-semibold text-[var(--text-primary)]">
            {isFa ? 'فونت‌های ذخیره شده شما' : 'Your Cached Fonts'}
          </span>
          <span className="text-xs tabular-nums text-[var(--text-muted)]">
            {customFonts.length}
          </span>
        </div>

        {customFonts.length === 0 ? (
          <p className="text-xs text-[var(--text-muted)] py-2">
            {isFa
              ? 'هنوز فونت اختصاصی آپلود نکرده‌اید.'
              : 'No custom fonts uploaded yet.'}
          </p>
        ) : (
          <div className="space-y-2">
            {customFonts.map((font) => {
              const isSelected = activeFontFamily === font.family;
              return (
                <div
                  key={font.id}
                  className={`p-3 rounded-xl border transition-[background-color,border-color] duration-150 ${
                    isSelected
                      ? 'bg-[var(--accent-soft)] border-[var(--accent)]/50'
                      : 'bg-[var(--bg-elevated)]/60 border-[var(--border-subtle)]'
                  }`}
                >
                  <div className="flex items-center justify-between gap-2 mb-1.5">
                    <div className="min-w-0">
                      <p className="text-xs font-semibold text-[var(--text-primary)] truncate">
                        {font.name}
                      </p>
                      <p className="text-xs text-[var(--text-muted)] tabular-nums">
                        {font.format.toUpperCase()} · {formatBytes(font.sizeBytes)}
                      </p>
                    </div>
                    <div className="flex items-center gap-1.5 shrink-0">
                      <button
                        type="button"
                        onClick={() => onSelectFont(font.family)}
                        className={`h-7 px-2.5 rounded-md text-xs font-medium flex items-center gap-1 cursor-pointer transition-[background-color,color] duration-150 ${
                          isSelected
                            ? 'bg-[var(--accent)] text-white'
                            : 'bg-[var(--bg-surface)] hover:bg-[var(--bg-hover)] text-[var(--text-primary)] border border-[var(--border-subtle)]'
                        }`}
                      >
                        {isSelected && <Check className="w-3 h-3" />}
                        <span>
                          {isSelected
                            ? isFa
                              ? 'فعال'
                              : 'Active'
                            : isFa
                              ? 'استفاده'
                              : 'Use Font'}
                        </span>
                      </button>
                      <button
                        type="button"
                        onClick={() => handleDelete(font)}
                        title={isFa ? 'حذف فونت' : 'Delete font'}
                        className="w-7 h-7 rounded-md flex items-center justify-center text-[var(--text-muted)] hover:text-[var(--danger)] hover:bg-[var(--danger)]/10 cursor-pointer transition-[background-color,color] duration-150"
                      >
                        <Trash2 className="w-3.5 h-3.5" />
                      </button>
                    </div>
                  </div>
                  <p
                    style={{ fontFamily: `"${font.family}", sans-serif` }}
                    className="text-sm text-[var(--text-primary)] truncate pt-1"
                  >
                    زیرنویس هوشمند Subooli 123
                  </p>
                </div>
              );
            })}
          </div>
        )}
      </div>

      {/* Built-in Studio Fonts */}
      <div className="p-4 space-y-2.5">
        <span className="block text-xs font-semibold text-[var(--text-primary)]">
          {isFa ? 'فونت‌های آماده استودیو' : 'Built-in Studio Fonts'}
        </span>

        <div className="space-y-2">
          {BUILTIN_FONTS.map((font) => {
            const isSelected = activeFontFamily === font.family;
            return (
              <button
                key={font.family}
                type="button"
                onClick={() => onSelectFont(font.family)}
                className={`w-full p-3 rounded-xl border text-start cursor-pointer transition-[background-color,border-color] duration-150 ${
                  isSelected
                    ? 'bg-[var(--accent-soft)] border-[var(--accent)]/50'
                    : 'bg-[var(--bg-elevated)]/50 hover:bg-[var(--bg-elevated)] border-[var(--border-subtle)]'
                }`}
              >
                <div className="flex items-center justify-between gap-2 mb-1">
                  <span className="text-xs font-semibold text-[var(--text-primary)]">
                    {font.name}
                  </span>
                  {isSelected && (
                    <span className="inline-flex items-center gap-1 text-xs font-semibold text-[var(--accent)]">
                      <Check className="w-3.5 h-3.5" />
                      <span>{isFa ? 'فعال' : 'Active'}</span>
                    </span>
                  )}
                </div>
                <p
                  style={{ fontFamily: `"${font.family}", sans-serif` }}
                  className="text-sm text-[var(--text-secondary)] truncate"
                >
                  {font.script === 'en'
                    ? 'Subooli Word-by-Word Captions 123'
                    : 'زیرنویس هوشمند Subooli 123'}
                </p>
              </button>
            );
          })}
        </div>
      </div>
    </div>
  );
};
