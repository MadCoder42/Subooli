import React from 'react';
import { RotateCcw } from 'lucide-react';
import { useI18n } from '../i18n/LanguageContext';
import type {
  AnimationPresetId,
  CustomFontRecord,
  SubtitleStyle,
  TextDirectionMode,
} from '../types/subtitle';
import { STYLE_PRESETS, applyPreset } from '../engine/presets';
import { BUILTIN_FONTS } from '../services/fontStore';

interface StylePanelProps {
  style: SubtitleStyle;
  customFonts: CustomFontRecord[];
  onStyleChange: (next: SubtitleStyle) => void;
  onPatchStyle: (patch: Partial<SubtitleStyle>) => void;
}

const WEIGHT_OPTIONS = [400, 500, 600, 700, 800, 900];

const Switch: React.FC<{
  checked: boolean;
  onChange: (checked: boolean) => void;
  label: string;
}> = ({ checked, onChange, label }) => (
  <button
    type="button"
    role="switch"
    aria-checked={checked}
    aria-label={label}
    onClick={() => onChange(!checked)}
    className={`relative inline-flex h-5 w-9 shrink-0 items-center rounded-full cursor-pointer transition-[background-color] duration-200 ease-[cubic-bezier(0.22,1,0.36,1)] ${
      checked ? 'bg-[var(--accent)]' : 'bg-[var(--bg-hover)]'
    }`}
  >
    <span
      className={`inline-block h-3.5 w-3.5 rounded-full bg-white shadow-xs transition-[transform] duration-200 ease-[cubic-bezier(0.22,1,0.36,1)] ${
        checked
          ? 'ltr:translate-x-[18px] rtl:-translate-x-[18px]'
          : 'ltr:translate-x-[3px] rtl:-translate-x-[3px]'
      }`}
    />
  </button>
);

const ColorSwatchInput: React.FC<{
  label: string;
  value: string;
  onChange: (hex: string) => void;
}> = ({ label, value, onChange }) => (
  <label className="flex items-center justify-between gap-2 text-xs text-[var(--text-secondary)] cursor-pointer">
    <span>{label}</span>
    <span className="flex items-center gap-2 bg-[var(--bg-elevated)] border border-[var(--border-subtle)] rounded-lg px-2 py-1">
      <input
        type="color"
        value={value.startsWith('#') ? value : '#ffffff'}
        onChange={(e) => onChange(e.target.value)}
        className="w-5 h-5 rounded border-0 bg-transparent cursor-pointer p-0"
      />
      <span dir="ltr" className="font-mono text-xs text-[var(--text-primary)] uppercase">
        {value.startsWith('#') ? value : '#FFFFFF'}
      </span>
    </span>
  </label>
);

export const StylePanel: React.FC<StylePanelProps> = ({
  style,
  customFonts,
  onStyleChange,
  onPatchStyle,
}) => {
  const { lang } = useI18n();
  const isFa = lang === 'fa';

  const handleSelectPreset = (presetId: AnimationPresetId) => {
    onStyleChange(applyPreset(style, presetId));
  };

  return (
    <div className="flex flex-col divide-y divide-[var(--border-subtle)]">
      {/* Visual 5-Preset Strip */}
      <div className="p-4 space-y-2.5">
        <span className="block text-xs font-semibold text-[var(--text-primary)]">
          {isFa ? 'پریست‌های آماده انیمیشن' : 'Animation Presets'}
        </span>
        <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-2 gap-2">
          {STYLE_PRESETS.map((preset) => {
            const isSelected = style.presetId === preset.id;
            return (
              <button
                key={preset.id}
                type="button"
                onClick={() => handleSelectPreset(preset.id)}
                aria-pressed={isSelected}
                className={`p-2.5 rounded-xl border text-start flex items-center gap-2.5 cursor-pointer transition-[background-color,border-color] duration-150 ${
                  isSelected
                    ? 'bg-[var(--accent-soft)] border-[var(--accent)] text-[var(--text-primary)]'
                    : 'bg-[var(--bg-elevated)] hover:bg-[var(--bg-hover)] border-[var(--border-subtle)] text-[var(--text-secondary)] hover:text-[var(--text-primary)]'
                }`}
              >
                <span
                  className="w-7 h-7 rounded-lg shrink-0 flex items-center justify-center border border-white/10"
                  style={{ backgroundColor: preset.previewColor }}
                >
                  <span
                    className="w-3.5 h-2 rounded-sm"
                    style={{ backgroundColor: preset.previewAccent }}
                  />
                </span>
                <span className="text-xs font-semibold truncate">
                  {isFa ? preset.nameFa : preset.nameEn}
                </span>
              </button>
            );
          })}
        </div>
      </div>

      {/* Typography Section */}
      <div className="p-4 space-y-3.5">
        <span className="block text-xs font-semibold text-[var(--text-primary)]">
          {isFa ? 'تایپوگرافی و چیدمان' : 'Typography'}
        </span>

        {/* Font Family */}
        <div className="space-y-1.5">
          <label className="block text-xs text-[var(--text-secondary)]">
            {isFa ? 'فونت زیرنویس' : 'Font Family'}
          </label>
          <select
            value={style.fontFamily}
            onChange={(e) => onPatchStyle({ fontFamily: e.target.value })}
            className="w-full h-9 px-3 rounded-lg bg-[var(--bg-elevated)] border border-[var(--border-subtle)] focus:border-[var(--accent)] focus:outline-none text-xs text-[var(--text-primary)] cursor-pointer"
          >
            {customFonts.length > 0 && (
              <optgroup label={isFa ? 'فونت‌های آپلودشده' : 'Custom Uploaded Fonts'}>
                {customFonts.map((f) => (
                  <option key={f.id} value={f.family}>
                    {f.name}
                  </option>
                ))}
              </optgroup>
            )}
            <optgroup label={isFa ? 'فونت‌های پیش‌فرض' : 'Built-in Fonts'}>
              {BUILTIN_FONTS.map((f) => (
                <option key={f.family} value={f.family}>
                  {f.name}
                </option>
              ))}
            </optgroup>
          </select>
        </div>

        {/* Font Size */}
        <div className="space-y-1.5">
          <div className="flex items-center justify-between text-xs">
            <span className="text-[var(--text-secondary)]">
              {isFa ? 'اندازه فونت' : 'Font Size'}
            </span>
            <span className="tabular-nums font-semibold text-[var(--text-primary)]">
              {style.fontSize}px
            </span>
          </div>
          <input
            type="range"
            min={24}
            max={96}
            step={1}
            value={style.fontSize}
            onChange={(e) =>
              onPatchStyle({ fontSize: parseInt(e.target.value, 10) })
            }
            className="w-full"
          />
        </div>

        {/* Font Weight */}
        <div className="space-y-1.5">
          <span className="block text-xs text-[var(--text-secondary)]">
            {isFa ? 'ضخامت فونت' : 'Font Weight'}
          </span>
          <div
            dir="ltr"
            className="grid grid-cols-6 bg-[var(--bg-elevated)] p-0.5 rounded-lg border border-[var(--border-subtle)]"
          >
            {WEIGHT_OPTIONS.map((w) => (
              <button
                key={w}
                type="button"
                onClick={() => onPatchStyle({ fontWeight: w })}
                aria-pressed={style.fontWeight === w}
                className={`h-7 rounded text-xs tabular-nums font-medium cursor-pointer transition-[background-color,color] duration-150 ${
                  style.fontWeight === w
                    ? 'bg-[var(--bg-surface)] text-[var(--text-primary)] shadow-2xs'
                    : 'text-[var(--text-secondary)] hover:text-[var(--text-primary)]'
                }`}
              >
                {w}
              </button>
            ))}
          </div>
        </div>

        {/* Max Words per Line & Line Height */}
        <div className="grid grid-cols-2 gap-3">
          <div className="space-y-1.5">
            <div className="flex items-center justify-between text-xs">
              <span className="text-[var(--text-secondary)]">
                {isFa ? 'کلمه در خط' : 'Words / Line'}
              </span>
              <span className="tabular-nums font-semibold text-[var(--text-primary)]">
                {style.maxWordsPerLine}
              </span>
            </div>
            <input
              type="range"
              min={1}
              max={8}
              step={1}
              value={style.maxWordsPerLine}
              onChange={(e) =>
                onPatchStyle({ maxWordsPerLine: parseInt(e.target.value, 10) })
              }
              className="w-full"
            />
          </div>

          <div className="space-y-1.5">
            <div className="flex items-center justify-between text-xs">
              <span className="text-[var(--text-secondary)]">
                {isFa ? 'فاصله خطوط' : 'Line Height'}
              </span>
              <span className="tabular-nums font-semibold text-[var(--text-primary)]">
                {style.lineHeight.toFixed(2)}
              </span>
            </div>
            <input
              type="range"
              min={1.0}
              max={1.8}
              step={0.05}
              value={style.lineHeight}
              onChange={(e) =>
                onPatchStyle({ lineHeight: parseFloat(e.target.value) })
              }
              className="w-full"
            />
          </div>
        </div>

        {/* Text Direction */}
        <div className="space-y-1.5">
          <span className="block text-xs text-[var(--text-secondary)]">
            {isFa ? 'جهت متن' : 'Text Direction'}
          </span>
          <div className="grid grid-cols-3 bg-[var(--bg-elevated)] p-0.5 rounded-lg border border-[var(--border-subtle)]">
            {(
              [
                { id: 'auto', fa: 'خودکار', en: 'Auto' },
                { id: 'rtl', fa: 'راست‌به‌چپ', en: 'RTL' },
                { id: 'ltr', fa: 'چپ‌به‌راست', en: 'LTR' },
              ] as Array<{ id: TextDirectionMode; fa: string; en: string }>
            ).map((opt) => (
              <button
                key={opt.id}
                type="button"
                onClick={() => onPatchStyle({ direction: opt.id })}
                aria-pressed={style.direction === opt.id}
                className={`h-8 rounded-md text-xs font-medium cursor-pointer transition-[background-color,color] duration-150 ${
                  style.direction === opt.id
                    ? 'bg-[var(--bg-surface)] text-[var(--text-primary)] shadow-2xs'
                    : 'text-[var(--text-secondary)] hover:text-[var(--text-primary)]'
                }`}
              >
                {isFa ? opt.fa : opt.en}
              </button>
            ))}
          </div>
        </div>

        {/* Uppercase Toggle */}
        <div className="flex items-center justify-between pt-0.5">
          <span className="text-xs text-[var(--text-secondary)]">
            {isFa ? 'حروف بزرگ انگلیسی (ALL CAPS)' : 'Uppercase (ALL CAPS)'}
          </span>
          <Switch
            checked={style.uppercase}
            onChange={(v) => onPatchStyle({ uppercase: v })}
            label={isFa ? 'حروف بزرگ انگلیسی' : 'Uppercase'}
          />
        </div>
      </div>

      {/* Colors & Highlight Section */}
      <div className="p-4 space-y-3.5">
        <span className="block text-xs font-semibold text-[var(--text-primary)]">
          {isFa ? 'رنگ‌ها و هایلایت کلمه فعال' : 'Colors & Highlight'}
        </span>

        <ColorSwatchInput
          label={isFa ? 'رنگ متن پایه' : 'Base Text Color'}
          value={style.textColor}
          onChange={(v) => onPatchStyle({ textColor: v })}
        />

        <ColorSwatchInput
          label={isFa ? 'رنگ کلمه فعال' : 'Active Word Color'}
          value={style.activeWordColor}
          onChange={(v) => onPatchStyle({ activeWordColor: v })}
        />

        {/* Upcoming Opacity */}
        <div className="space-y-1.5">
          <div className="flex items-center justify-between text-xs">
            <span className="text-[var(--text-secondary)]">
              {isFa ? 'شفافیت کلمات بعدی' : 'Upcoming Word Opacity'}
            </span>
            <span className="tabular-nums font-semibold text-[var(--text-primary)]">
              {Math.round(style.upcomingOpacity * 100)}%
            </span>
          </div>
          <input
            type="range"
            min={0.2}
            max={1}
            step={0.02}
            value={style.upcomingOpacity}
            onChange={(e) =>
              onPatchStyle({ upcomingOpacity: parseFloat(e.target.value) })
            }
            className="w-full"
          />
        </div>

        {/* Pop Scale */}
        <div className="space-y-1.5">
          <div className="flex items-center justify-between text-xs">
            <span className="text-[var(--text-secondary)]">
              {isFa ? 'بزرگ‌نمایی کلمه فعال (Pop)' : 'Active Word Pop Scale'}
            </span>
            <span className="tabular-nums font-semibold text-[var(--text-primary)]">
              {style.popScale.toFixed(2)}x
            </span>
          </div>
          <input
            type="range"
            min={1.0}
            max={1.3}
            step={0.02}
            value={style.popScale}
            onChange={(e) =>
              onPatchStyle({ popScale: parseFloat(e.target.value) })
            }
            className="w-full"
          />
        </div>

        {/* Active Highlight Pill */}
        <div className="pt-1 space-y-3">
          <div className="flex items-center justify-between">
            <span className="text-xs font-medium text-[var(--text-primary)]">
              {isFa ? 'کپسول پشت کلمه فعال' : 'Active Highlight Pill'}
            </span>
            <Switch
              checked={style.activePillEnabled}
              onChange={(v) => onPatchStyle({ activePillEnabled: v })}
              label={isFa ? 'کپسول پشت کلمه فعال' : 'Active Highlight Pill'}
            />
          </div>

          {style.activePillEnabled && (
            <div className="space-y-3 ps-3 border-s border-[var(--border-subtle)]">
              <ColorSwatchInput
                label={isFa ? 'رنگ کپسول' : 'Pill Color'}
                value={style.activePillColor}
                onChange={(v) => onPatchStyle({ activePillColor: v })}
              />
              <div className="space-y-1.5">
                <div className="flex items-center justify-between text-xs">
                  <span className="text-[var(--text-secondary)]">
                    {isFa ? 'گردی گوشه کپسول' : 'Pill Radius'}
                  </span>
                  <span className="tabular-nums font-semibold text-[var(--text-primary)]">
                    {style.activePillRadius}px
                  </span>
                </div>
                <input
                  type="range"
                  min={0}
                  max={32}
                  step={1}
                  value={style.activePillRadius}
                  onChange={(e) =>
                    onPatchStyle({
                      activePillRadius: parseInt(e.target.value, 10),
                    })
                  }
                  className="w-full"
                />
              </div>
            </div>
          )}
        </div>
      </div>

      {/* Container & Effects Section */}
      <div className="p-4 space-y-4">
        <span className="block text-xs font-semibold text-[var(--text-primary)]">
          {isFa ? 'پس‌زمینه، حاشیه و سایه' : 'Container & Effects'}
        </span>

        {/* Caption Box Background */}
        <div className="space-y-3">
          <div className="flex items-center justify-between">
            <span className="text-xs font-medium text-[var(--text-primary)]">
              {isFa ? 'کادر پس‌زمینه زیرنویس' : 'Caption Box Background'}
            </span>
            <Switch
              checked={style.boxBgEnabled}
              onChange={(v) => onPatchStyle({ boxBgEnabled: v })}
              label={isFa ? 'کادر پس‌زمینه زیرنویس' : 'Caption Box Background'}
            />
          </div>

          {style.boxBgEnabled && (
            <div className="space-y-3 ps-3 border-s border-[var(--border-subtle)]">
              <ColorSwatchInput
                label={isFa ? 'رنگ کادر' : 'Box Color'}
                value={style.boxBgColor}
                onChange={(v) => onPatchStyle({ boxBgColor: v })}
              />
              <div className="grid grid-cols-2 gap-3">
                <div className="space-y-1.5">
                  <div className="flex items-center justify-between text-xs">
                    <span className="text-[var(--text-secondary)]">
                      {isFa ? 'شفافیت' : 'Opacity'}
                    </span>
                    <span className="tabular-nums font-semibold text-[var(--text-primary)]">
                      {Math.round(style.boxBgOpacity * 100)}%
                    </span>
                  </div>
                  <input
                    type="range"
                    min={0.1}
                    max={1}
                    step={0.05}
                    value={style.boxBgOpacity}
                    onChange={(e) =>
                      onPatchStyle({ boxBgOpacity: parseFloat(e.target.value) })
                    }
                    className="w-full"
                  />
                </div>
                <div className="space-y-1.5">
                  <div className="flex items-center justify-between text-xs">
                    <span className="text-[var(--text-secondary)]">
                      {isFa ? 'گردی' : 'Radius'}
                    </span>
                    <span className="tabular-nums font-semibold text-[var(--text-primary)]">
                      {style.boxBgRadius}px
                    </span>
                  </div>
                  <input
                    type="range"
                    min={0}
                    max={36}
                    step={1}
                    value={style.boxBgRadius}
                    onChange={(e) =>
                      onPatchStyle({
                        boxBgRadius: parseInt(e.target.value, 10),
                      })
                    }
                    className="w-full"
                  />
                </div>
              </div>
            </div>
          )}
        </div>

        {/* Stroke / Outline */}
        <div className="space-y-3">
          <div className="flex items-center justify-between">
            <span className="text-xs font-medium text-[var(--text-primary)]">
              {isFa ? 'خط دور متن (Outline)' : 'Text Outline / Stroke'}
            </span>
            <Switch
              checked={style.strokeEnabled}
              onChange={(v) => onPatchStyle({ strokeEnabled: v })}
              label={isFa ? 'خط دور متن' : 'Text Outline'}
            />
          </div>

          {style.strokeEnabled && (
            <div className="space-y-3 ps-3 border-s border-[var(--border-subtle)]">
              <ColorSwatchInput
                label={isFa ? 'رنگ حاشیه' : 'Stroke Color'}
                value={style.strokeColor}
                onChange={(v) => onPatchStyle({ strokeColor: v })}
              />
              <div className="space-y-1.5">
                <div className="flex items-center justify-between text-xs">
                  <span className="text-[var(--text-secondary)]">
                    {isFa ? 'ضخامت حاشیه' : 'Stroke Width'}
                  </span>
                  <span className="tabular-nums font-semibold text-[var(--text-primary)]">
                    {style.strokeWidth}px
                  </span>
                </div>
                <input
                  type="range"
                  min={1}
                  max={14}
                  step={1}
                  value={style.strokeWidth}
                  onChange={(e) =>
                    onPatchStyle({
                      strokeWidth: parseInt(e.target.value, 10),
                    })
                  }
                  className="w-full"
                />
              </div>
            </div>
          )}
        </div>

        {/* Drop Shadow */}
        <div className="space-y-3">
          <div className="flex items-center justify-between">
            <span className="text-xs font-medium text-[var(--text-primary)]">
              {isFa ? 'سایه متن (Drop Shadow)' : 'Drop Shadow'}
            </span>
            <Switch
              checked={style.shadowEnabled}
              onChange={(v) => onPatchStyle({ shadowEnabled: v })}
              label={isFa ? 'سایه متن' : 'Drop Shadow'}
            />
          </div>

          {style.shadowEnabled && (
            <div className="space-y-1.5 ps-3 border-s border-[var(--border-subtle)]">
              <div className="flex items-center justify-between text-xs">
                <span className="text-[var(--text-secondary)]">
                  {isFa ? 'میزان محو سایه' : 'Shadow Blur'}
                </span>
                <span className="tabular-nums font-semibold text-[var(--text-primary)]">
                  {style.shadowBlur}px
                </span>
              </div>
              <input
                type="range"
                min={0}
                max={32}
                step={1}
                value={style.shadowBlur}
                onChange={(e) =>
                  onPatchStyle({ shadowBlur: parseInt(e.target.value, 10) })
                }
                className="w-full"
              />
            </div>
          )}
        </div>
      </div>

      {/* Position Section */}
      <div className="p-4 space-y-3">
        <div className="flex items-center justify-between">
          <span className="text-xs font-semibold text-[var(--text-primary)]">
            {isFa ? 'موقعیت روی تصویر' : 'Position on Canvas'}
          </span>
          <button
            type="button"
            onClick={() => onPatchStyle({ posX: 0.5, posY: 0.76 })}
            className="inline-flex items-center gap-1 text-xs text-[var(--text-secondary)] hover:text-[var(--accent)] cursor-pointer transition-[color] duration-150"
          >
            <RotateCcw className="w-3 h-3" />
            <span>{isFa ? 'بازنشانی' : 'Reset'}</span>
          </button>
        </div>

        <div className="grid grid-cols-2 gap-3">
          <div className="space-y-1.5">
            <div className="flex items-center justify-between text-xs">
              <span className="text-[var(--text-secondary)]">
                {isFa ? 'افقی (X)' : 'Horizontal (X)'}
              </span>
              <span className="tabular-nums font-semibold text-[var(--text-primary)]">
                {Math.round(style.posX * 100)}%
              </span>
            </div>
            <input
              type="range"
              min={0.1}
              max={0.9}
              step={0.01}
              value={style.posX}
              onChange={(e) =>
                onPatchStyle({ posX: parseFloat(e.target.value) })
              }
              className="w-full"
            />
          </div>

          <div className="space-y-1.5">
            <div className="flex items-center justify-between text-xs">
              <span className="text-[var(--text-secondary)]">
                {isFa ? 'عمودی (Y)' : 'Vertical (Y)'}
              </span>
              <span className="tabular-nums font-semibold text-[var(--text-primary)]">
                {Math.round(style.posY * 100)}%
              </span>
            </div>
            <input
              type="range"
              min={0.08}
              max={0.92}
              step={0.01}
              value={style.posY}
              onChange={(e) =>
                onPatchStyle({ posY: parseFloat(e.target.value) })
              }
              className="w-full"
            />
          </div>
        </div>
      </div>
    </div>
  );
};
