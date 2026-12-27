import React, { memo } from 'react';
import {
  Smartphone,
  Monitor,
  Sun,
  Moon,
  KeyRound,
  Download,
  Undo2,
  Redo2,
} from 'lucide-react';
import { BrandLogo } from './BrandLogo';
import { useI18n } from '../i18n/LanguageContext';
import type {
  ApiKeyItem,
  AspectRatioMode,
  ThemeMode,
} from '../types/subtitle';
import { isKeyAvailable } from '../services/apiKeyPool';

interface HeaderProps {
  aspectRatio: AspectRatioMode;
  onAspectRatioChange: (ratio: AspectRatioMode) => void;
  theme: ThemeMode;
  onToggleTheme: () => void;
  apiKeys: ApiKeyItem[];
  onOpenApiModal: () => void;
  onOpenExportModal: () => void;
  canUndo: boolean;
  canRedo: boolean;
  onUndo: () => void;
  onRedo: () => void;
  hasCues: boolean;
  hasVideo: boolean;
}

const HeaderInner: React.FC<HeaderProps> = ({
  aspectRatio,
  onAspectRatioChange,
  theme,
  onToggleTheme,
  apiKeys,
  onOpenApiModal,
  onOpenExportModal,
  canUndo,
  canRedo,
  onUndo,
  onRedo,
  hasCues,
  hasVideo,
}) => {
  const { lang, setLang } = useI18n();
  const isFa = lang === 'fa';

  const now = Date.now();
  const enabledKeys = apiKeys.filter((k) => k.enabled);
  const availableKeys = enabledKeys.filter((k) => isKeyAvailable(k, now));
  const hasAnyHealthy = availableKeys.some((k) => k.status === 'healthy');

  let keyDotColor = 'bg-[var(--danger)]';
  let keyTitle = isFa ? 'کلید API تنظیم نشده' : 'No API keys configured';

  if (enabledKeys.length > 0) {
    if (availableKeys.length > 0) {
      keyDotColor = hasAnyHealthy ? 'bg-[var(--success)]' : 'bg-[var(--warning)]';
      keyTitle = isFa
        ? `${availableKeys.length} کلید فعال`
        : `${availableKeys.length} active key${availableKeys.length > 1 ? 's' : ''}`;
    } else {
      keyDotColor = 'bg-[var(--danger)]';
      keyTitle = isFa ? 'کلیدها در انتظار یا نامعتبر' : 'Keys rate-limited or invalid';
    }
  }

  return (
    <header className="h-[52px] lg:h-14 shrink-0 bg-[var(--bg-surface)] border-b border-[var(--border-subtle)] px-2.5 sm:px-3 lg:px-5 flex items-center justify-between gap-1.5 sm:gap-2 z-30 select-none">
      {/* Start: Brand Logo */}
      <div className="flex items-center min-w-0 shrink-0">
        <span className="sm:hidden">
          <BrandLogo compact />
        </span>
        <span className="hidden sm:inline-flex">
          <BrandLogo />
        </span>
      </div>

      {/* Center: Aspect Ratio Segmented Control */}
      <div
        role="group"
        aria-label={isFa ? 'نسبت تصویر ویدیو' : 'Video aspect ratio'}
        className="inline-flex items-center bg-[var(--bg-elevated)] p-0.5 rounded-lg border border-[var(--border-subtle)] shrink-0"
      >
        <button
          type="button"
          onClick={() => onAspectRatioChange('9:16')}
          aria-pressed={aspectRatio === '9:16'}
          className={`flex items-center gap-1 sm:gap-1.5 px-2 sm:px-3 py-1.5 rounded-md text-xs font-medium tabular-nums cursor-pointer transition-[background-color,color] duration-200 ease-[cubic-bezier(0.22,1,0.36,1)] ${
            aspectRatio === '9:16'
              ? 'bg-[var(--bg-surface)] text-[var(--text-primary)] shadow-xs'
              : 'text-[var(--text-secondary)] hover:text-[var(--text-primary)]'
          }`}
        >
          <Smartphone className="w-3.5 h-3.5 shrink-0" />
          <span>9:16</span>
        </button>
        <button
          type="button"
          onClick={() => onAspectRatioChange('16:9')}
          aria-pressed={aspectRatio === '16:9'}
          className={`flex items-center gap-1 sm:gap-1.5 px-2 sm:px-3 py-1.5 rounded-md text-xs font-medium tabular-nums cursor-pointer transition-[background-color,color] duration-200 ease-[cubic-bezier(0.22,1,0.36,1)] ${
            aspectRatio === '16:9'
              ? 'bg-[var(--bg-surface)] text-[var(--text-primary)] shadow-xs'
              : 'text-[var(--text-secondary)] hover:text-[var(--text-primary)]'
          }`}
        >
          <Monitor className="w-3.5 h-3.5 shrink-0" />
          <span>16:9</span>
        </button>
      </div>

      {/* End: Undo/Redo, Controls & Export */}
      <div className="flex items-center gap-1 sm:gap-2 shrink-0">
        {/* Connected Undo / Redo Control Group */}
        <div
          role="group"
          aria-label={isFa ? 'بازگردانی و انجام مجدد' : 'Undo and Redo'}
          dir="ltr"
          className="inline-flex items-center bg-[var(--bg-elevated)] rounded-lg border border-[var(--border-subtle)] overflow-hidden shrink-0"
        >
          <button
            type="button"
            onClick={onUndo}
            disabled={!canUndo}
            title={isFa ? 'بازگردانی (Ctrl+Z)' : 'Undo (Ctrl+Z)'}
            aria-label={isFa ? 'بازگردانی (Ctrl+Z)' : 'Undo (Ctrl+Z)'}
            className="w-7 sm:w-8 h-8 flex items-center justify-center text-[var(--text-secondary)] hover:text-[var(--text-primary)] hover:bg-[var(--bg-hover)] disabled:opacity-35 disabled:cursor-not-allowed disabled:hover:bg-transparent disabled:hover:text-[var(--text-secondary)] cursor-pointer transition-[background-color,color,opacity] duration-150"
          >
            <Undo2 className="w-3.5 h-3.5" />
          </button>
          <span
            className="w-px h-4 bg-[var(--border-subtle)] shrink-0"
            aria-hidden="true"
          />
          <button
            type="button"
            onClick={onRedo}
            disabled={!canRedo}
            title={isFa ? 'انجام مجدد (Ctrl+Shift+Z)' : 'Redo (Ctrl+Shift+Z)'}
            aria-label={isFa ? 'انجام مجدد (Ctrl+Shift+Z)' : 'Redo (Ctrl+Shift+Z)'}
            className="w-7 sm:w-8 h-8 flex items-center justify-center text-[var(--text-secondary)] hover:text-[var(--text-primary)] hover:bg-[var(--bg-hover)] disabled:opacity-35 disabled:cursor-not-allowed disabled:hover:bg-transparent disabled:hover:text-[var(--text-secondary)] cursor-pointer transition-[background-color,color,opacity] duration-150"
          >
            <Redo2 className="w-3.5 h-3.5" />
          </button>
        </div>

        {/* Language Toggle */}
        <button
          type="button"
          onClick={() => setLang(isFa ? 'en' : 'fa')}
          title={isFa ? 'Switch to English' : 'تغییر زبان به فارسی'}
          aria-label={isFa ? 'Switch to English' : 'تغییر زبان به فارسی'}
          className="h-8 px-2 sm:px-2.5 rounded-lg text-xs font-semibold tracking-wide bg-[var(--bg-elevated)] hover:bg-[var(--bg-hover)] text-[var(--text-primary)] border border-[var(--border-subtle)] cursor-pointer transition-[background-color,border-color,color] duration-150"
        >
          {isFa ? 'EN' : 'FA'}
        </button>

        {/* Theme Toggle */}
        <button
          type="button"
          onClick={onToggleTheme}
          title={
            theme === 'dark'
              ? isFa
                ? 'تم روشن'
                : 'Light theme'
              : isFa
                ? 'تم تیره'
                : 'Dark theme'
          }
          aria-label={
            theme === 'dark'
              ? isFa
                ? 'تغییر به تم روشن'
                : 'Switch to light theme'
              : isFa
                ? 'تغییر به تم تیره'
                : 'Switch to dark theme'
          }
          className="w-8 h-8 rounded-lg flex items-center justify-center bg-[var(--bg-elevated)] hover:bg-[var(--bg-hover)] text-[var(--text-secondary)] hover:text-[var(--text-primary)] border border-[var(--border-subtle)] cursor-pointer transition-[background-color,color] duration-150"
        >
          {theme === 'dark' ? (
            <Sun className="w-4 h-4" />
          ) : (
            <Moon className="w-4 h-4" />
          )}
        </button>

        {/* API Keys Button */}
        <button
          type="button"
          onClick={onOpenApiModal}
          title={keyTitle}
          className="relative h-8 px-2 sm:px-2.5 rounded-lg flex items-center gap-1.5 bg-[var(--bg-elevated)] hover:bg-[var(--bg-hover)] text-[var(--text-primary)] border border-[var(--border-subtle)] text-xs font-medium cursor-pointer transition-[background-color,border-color] duration-150"
        >
          <span className="relative flex items-center">
            <KeyRound className="w-3.5 h-3.5 text-[var(--text-secondary)]" />
            <span
              className={`absolute -top-0.5 -end-1 w-2 h-2 rounded-full ring-2 ring-[var(--bg-elevated)] ${keyDotColor}`}
              aria-hidden="true"
            />
          </span>
          <span className="hidden md:inline">
            {isFa ? 'کلیدهای API' : 'API Keys'}
          </span>
        </button>

        {/* Export CTA */}
        <button
          type="button"
          onClick={onOpenExportModal}
          disabled={!hasVideo && !hasCues}
          className="h-8 px-2.5 sm:px-3.5 rounded-lg flex items-center gap-1.5 text-xs font-semibold text-white cursor-pointer disabled:opacity-45 disabled:cursor-not-allowed transition-[opacity,transform] duration-150 active:scale-[0.98]"
          style={{
            background:
              'linear-gradient(135deg, var(--accent) 0%, var(--accent-2) 100%)',
          }}
        >
          <Download className="w-3.5 h-3.5 shrink-0" />
          <span className="hidden sm:inline">
            {isFa ? 'خروجی' : 'Export'}
          </span>
        </button>
      </div>
    </header>
  );
};

export const Header = memo(HeaderInner);
