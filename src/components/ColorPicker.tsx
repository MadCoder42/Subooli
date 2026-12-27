import React, { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { Pipette, ChevronsUpDown } from 'lucide-react';

interface ColorPickerFieldProps {
  label: string;
  value: string;
  onChange: (hex: string) => void;
}

type InputMode = 'rgb' | 'hex' | 'hsl';

interface HSV {
  h: number; // 0..360
  s: number; // 0..1
  v: number; // 0..1
}

interface RGB {
  r: number; // 0..255
  g: number; // 0..255
  b: number; // 0..255
}

interface HSL {
  h: number; // 0..360
  s: number; // 0..100
  l: number; // 0..100
}

interface EyeDropperConstructor {
  new (): {
    open: () => Promise<{ sRGBHex: string }>;
  };
}

const QUICK_SWATCHES = [
  '#FFFFFF',
  '#000000',
  '#FF5E3A',
  '#FFD60A',
  '#4ADE80',
  '#38BDF8',
  '#A855F7',
  '#EC4899',
];

function clamp(val: number, min: number, max: number): number {
  return Math.max(min, Math.min(max, val));
}

export function normalizeHex(raw: string): string | null {
  const trimmed = raw.trim().replace(/^#/, '');
  if (/^[0-9a-fA-F]{3}$/.test(trimmed)) {
    const expanded = trimmed
      .split('')
      .map((c) => c + c)
      .join('');
    return `#${expanded.toUpperCase()}`;
  }
  if (/^[0-9a-fA-F]{6}$/.test(trimmed)) {
    return `#${trimmed.toUpperCase()}`;
  }
  return null;
}

export function hexToRgb(hex: string): RGB {
  const norm = normalizeHex(hex) ?? '#FFFFFF';
  return {
    r: parseInt(norm.slice(1, 3), 16),
    g: parseInt(norm.slice(3, 5), 16),
    b: parseInt(norm.slice(5, 7), 16),
  };
}

export function rgbToHex(r: number, g: number, b: number): string {
  const toByte = (n: number) =>
    clamp(Math.round(n), 0, 255).toString(16).padStart(2, '0').toUpperCase();
  return `#${toByte(r)}${toByte(g)}${toByte(b)}`;
}

export function rgbToHsv(r: number, g: number, b: number): HSV {
  const rn = clamp(r, 0, 255) / 255;
  const gn = clamp(g, 0, 255) / 255;
  const bn = clamp(b, 0, 255) / 255;

  const max = Math.max(rn, gn, bn);
  const min = Math.min(rn, gn, bn);
  const d = max - min;

  let h = 0;
  if (d !== 0) {
    if (max === rn) {
      h = 60 * (((gn - bn) / d) % 6);
    } else if (max === gn) {
      h = 60 * ((bn - rn) / d + 2);
    } else {
      h = 60 * ((rn - gn) / d + 4);
    }
  }
  if (h < 0) h += 360;

  const s = max === 0 ? 0 : d / max;
  return { h, s, v: max };
}

export function hsvToRgb(h: number, s: number, v: number): RGB {
  const hn = ((h % 360) + 360) % 360;
  const sn = clamp(s, 0, 1);
  const vn = clamp(v, 0, 1);

  const c = vn * sn;
  const x = c * (1 - Math.abs(((hn / 60) % 2) - 1));
  const m = vn - c;

  let r1 = 0;
  let g1 = 0;
  let b1 = 0;

  if (hn < 60) {
    r1 = c;
    g1 = x;
  } else if (hn < 120) {
    r1 = x;
    g1 = c;
  } else if (hn < 180) {
    g1 = c;
    b1 = x;
  } else if (hn < 240) {
    g1 = x;
    b1 = c;
  } else if (hn < 300) {
    r1 = x;
    b1 = c;
  } else {
    r1 = c;
    b1 = x;
  }

  return {
    r: Math.round((r1 + m) * 255),
    g: Math.round((g1 + m) * 255),
    b: Math.round((b1 + m) * 255),
  };
}

export function hexToHsv(hex: string): HSV {
  const { r, g, b } = hexToRgb(hex);
  return rgbToHsv(r, g, b);
}

export function hsvToHex(h: number, s: number, v: number): string {
  const { r, g, b } = hsvToRgb(h, s, v);
  return rgbToHex(r, g, b);
}

export function rgbToHsl(r: number, g: number, b: number): HSL {
  const rn = clamp(r, 0, 255) / 255;
  const gn = clamp(g, 0, 255) / 255;
  const bn = clamp(b, 0, 255) / 255;

  const max = Math.max(rn, gn, bn);
  const min = Math.min(rn, gn, bn);
  const d = max - min;
  const l = (max + min) / 2;

  let h = 0;
  let s = 0;
  if (d !== 0) {
    s = d / (1 - Math.abs(2 * l - 1));
    if (max === rn) {
      h = 60 * (((gn - bn) / d) % 6);
    } else if (max === gn) {
      h = 60 * ((bn - rn) / d + 2);
    } else {
      h = 60 * ((rn - gn) / d + 4);
    }
  }
  if (h < 0) h += 360;

  return {
    h: Math.round(h) % 360,
    s: Math.round(s * 100),
    l: Math.round(l * 100),
  };
}

export function hslToRgb(h: number, s: number, l: number): RGB {
  const hn = ((h % 360) + 360) % 360;
  const sn = clamp(s, 0, 100) / 100;
  const ln = clamp(l, 0, 100) / 100;

  const c = (1 - Math.abs(2 * ln - 1)) * sn;
  const x = c * (1 - Math.abs(((hn / 60) % 2) - 1));
  const m = ln - c / 2;

  let r1 = 0;
  let g1 = 0;
  let b1 = 0;

  if (hn < 60) {
    r1 = c;
    g1 = x;
  } else if (hn < 120) {
    r1 = x;
    g1 = c;
  } else if (hn < 180) {
    g1 = c;
    b1 = x;
  } else if (hn < 240) {
    g1 = x;
    b1 = c;
  } else if (hn < 300) {
    r1 = x;
    b1 = c;
  } else {
    r1 = c;
    b1 = x;
  }

  return {
    r: Math.round((r1 + m) * 255),
    g: Math.round((g1 + m) * 255),
    b: Math.round((b1 + m) * 255),
  };
}

const POPOVER_WIDTH_DESKTOP = 272;
const POPOVER_HEIGHT_ESTIMATE = 336;
const VIEWPORT_PAD = 12;

export const ColorPickerField: React.FC<ColorPickerFieldProps> = ({
  label,
  value,
  onChange,
}) => {
  const safeHex = normalizeHex(value) ?? '#FFFFFF';

  const [open, setOpen] = useState(false);
  const [hsv, setHsv] = useState<HSV>(() => hexToHsv(safeHex));
  const [inputMode, setInputMode] = useState<InputMode>('rgb');
  const [hexDraft, setHexDraft] = useState(safeHex);
  const [isMobile, setIsMobile] = useState(
    () => typeof window !== 'undefined' && window.innerWidth < 640
  );
  const [desktopPos, setDesktopPos] = useState<{ top: number; left: number }>({
    top: 100,
    left: 100,
  });

  const triggerRef = useRef<HTMLButtonElement | null>(null);
  const popoverRef = useRef<HTMLDivElement | null>(null);
  const svPadRef = useRef<HTMLDivElement | null>(null);
  const hueTrackRef = useRef<HTMLDivElement | null>(null);
  const hsvRef = useRef<HSV>(hsv);
  hsvRef.current = hsv;

  const hasEyeDropper =
    typeof window !== 'undefined' && 'EyeDropper' in window;

  // Keep local HSV synced with external prop updates (presets, undo/redo) while preserving hue in grayscale
  useEffect(() => {
    const currentHex = hsvToHex(hsvRef.current.h, hsvRef.current.s, hsvRef.current.v);
    if (safeHex !== currentHex) {
      const next = hexToHsv(safeHex);
      setHsv((prev) => ({
        h: next.s === 0 ? prev.h : next.h,
        s: next.s,
        v: next.v,
      }));
    }
    setHexDraft(safeHex);
  }, [safeHex]);

  const computePosition = useCallback(() => {
    if (typeof window === 'undefined') return;
    const mobile = window.innerWidth < 640;
    setIsMobile(mobile);
    if (mobile || !triggerRef.current) return;

    const rect = triggerRef.current.getBoundingClientRect();
    const popH = popoverRef.current?.offsetHeight || POPOVER_HEIGHT_ESTIMATE;
    const popW = POPOVER_WIDTH_DESKTOP;

    // Prefer opening below trigger; flip above if near bottom
    let top = rect.bottom + 8;
    if (top + popH + VIEWPORT_PAD > window.innerHeight) {
      top = Math.max(VIEWPORT_PAD, rect.top - popH - 8);
    }

    // Align right edge with trigger right edge, clamped inside viewport
    let left = rect.right - popW;
    if (left < VIEWPORT_PAD) {
      left = Math.min(rect.left, window.innerWidth - popW - VIEWPORT_PAD);
    }
    left = clamp(left, VIEWPORT_PAD, window.innerWidth - popW - VIEWPORT_PAD);
    top = clamp(top, VIEWPORT_PAD, window.innerHeight - popH - VIEWPORT_PAD);

    setDesktopPos({ top, left });
  }, []);

  useLayoutEffect(() => {
    if (!open) return;
    computePosition();
  }, [open, computePosition, inputMode]);

  useEffect(() => {
    if (!open) return;

    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        e.stopPropagation();
        setOpen(false);
      }
    };

    const onPointerDownOutside = (e: PointerEvent) => {
      const target = e.target as Node | null;
      if (!target) return;
      if (popoverRef.current?.contains(target)) return;
      if (triggerRef.current?.contains(target)) return;
      setOpen(false);
    };

    const onResizeOrScroll = () => computePosition();

    window.addEventListener('keydown', onKeyDown);
    document.addEventListener('pointerdown', onPointerDownOutside, true);
    window.addEventListener('resize', onResizeOrScroll);
    window.addEventListener('scroll', onResizeOrScroll, true);

    return () => {
      window.removeEventListener('keydown', onKeyDown);
      document.removeEventListener('pointerdown', onPointerDownOutside, true);
      window.removeEventListener('resize', onResizeOrScroll);
      window.removeEventListener('scroll', onResizeOrScroll, true);
    };
  }, [open, computePosition]);

  const commitHsv = useCallback(
    (next: HSV) => {
      hsvRef.current = next;
      setHsv(next);
      const hex = hsvToHex(next.h, next.s, next.v);
      setHexDraft(hex);
      onChange(hex);
    },
    [onChange]
  );

  // 2D Saturation/Value pointer handling
  const updateSvFromPointer = useCallback(
    (clientX: number, clientY: number) => {
      const pad = svPadRef.current;
      if (!pad) return;
      const rect = pad.getBoundingClientRect();
      if (rect.width <= 0 || rect.height <= 0) return;
      const s = clamp((clientX - rect.left) / rect.width, 0, 1);
      const v = clamp(1 - (clientY - rect.top) / rect.height, 0, 1);
      commitHsv({ h: hsvRef.current.h, s, v });
    },
    [commitHsv]
  );

  const handleSvPointerDown = (e: React.PointerEvent<HTMLDivElement>) => {
    e.preventDefault();
    try {
      e.currentTarget.setPointerCapture(e.pointerId);
    } catch {
      // ignore synthetic events
    }
    updateSvFromPointer(e.clientX, e.clientY);
  };

  const handleSvPointerMove = (e: React.PointerEvent<HTMLDivElement>) => {
    if (e.buttons === 0 && !e.currentTarget.hasPointerCapture(e.pointerId)) {
      return;
    }
    updateSvFromPointer(e.clientX, e.clientY);
  };

  // Rainbow Hue slider pointer handling
  const updateHueFromPointer = useCallback(
    (clientX: number) => {
      const track = hueTrackRef.current;
      if (!track) return;
      const rect = track.getBoundingClientRect();
      if (rect.width <= 0) return;
      const ratio = clamp((clientX - rect.left) / rect.width, 0, 1);
      const h = Math.min(359.99, ratio * 360);
      commitHsv({ h, s: hsvRef.current.s, v: hsvRef.current.v });
    },
    [commitHsv]
  );

  const handleHuePointerDown = (e: React.PointerEvent<HTMLDivElement>) => {
    e.preventDefault();
    try {
      e.currentTarget.setPointerCapture(e.pointerId);
    } catch {
      // ignore synthetic events
    }
    updateHueFromPointer(e.clientX);
  };

  const handleHuePointerMove = (e: React.PointerEvent<HTMLDivElement>) => {
    if (e.buttons === 0 && !e.currentTarget.hasPointerCapture(e.pointerId)) {
      return;
    }
    updateHueFromPointer(e.clientX);
  };

  const handleEyeDropper = async () => {
    if (!hasEyeDropper) return;
    try {
      const EyeDropperCtor = (
        window as unknown as { EyeDropper: EyeDropperConstructor }
      ).EyeDropper;
      const dropper = new EyeDropperCtor();
      const result = await dropper.open();
      const norm = normalizeHex(result.sRGBHex);
      if (norm) {
        const next = hexToHsv(norm);
        commitHsv({
          h: next.s === 0 ? hsvRef.current.h : next.h,
          s: next.s,
          v: next.v,
        });
      }
    } catch {
      // user cancelled eyedropper
    }
  };

  const rgb = hsvToRgb(hsv.h, hsv.s, hsv.v);
  const currentHex = rgbToHex(rgb.r, rgb.g, rgb.b);
  const hsl = rgbToHsl(rgb.r, rgb.g, rgb.b);

  const handleRgbInput = (channel: 'r' | 'g' | 'b', raw: string) => {
    const parsed = parseInt(raw, 10);
    const val = Number.isNaN(parsed) ? 0 : clamp(parsed, 0, 255);
    const nextRgb = { ...rgb, [channel]: val };
    const nextHsv = rgbToHsv(nextRgb.r, nextRgb.g, nextRgb.b);
    commitHsv({
      h: nextHsv.s === 0 ? hsvRef.current.h : nextHsv.h,
      s: nextHsv.s,
      v: nextHsv.v,
    });
  };

  const handleHslInput = (channel: 'h' | 's' | 'l', raw: string) => {
    const parsed = parseInt(raw, 10);
    const max = channel === 'h' ? 360 : 100;
    const val = Number.isNaN(parsed) ? 0 : clamp(parsed, 0, max);
    const nextHsl = { ...hsl, [channel]: val };
    const nextRgb = hslToRgb(nextHsl.h, nextHsl.s, nextHsl.l);
    const nextHsv = rgbToHsv(nextRgb.r, nextRgb.g, nextRgb.b);
    commitHsv({
      h: channel === 'h' ? val : nextHsv.s === 0 ? hsvRef.current.h : nextHsv.h,
      s: nextHsv.s,
      v: nextHsv.v,
    });
  };

  const handleHexInput = (raw: string) => {
    setHexDraft(raw);
    const norm = normalizeHex(raw);
    if (norm) {
      const next = hexToHsv(norm);
      hsvRef.current = {
        h: next.s === 0 ? hsvRef.current.h : next.h,
        s: next.s,
        v: next.v,
      };
      setHsv(hsvRef.current);
      onChange(norm);
    }
  };

  const cycleInputMode = () => {
    setInputMode((m) => (m === 'rgb' ? 'hex' : m === 'hex' ? 'hsl' : 'rgb'));
  };

  const handleSwatchPick = (hex: string) => {
    const next = hexToHsv(hex);
    commitHsv({
      h: next.s === 0 ? hsvRef.current.h : next.h,
      s: next.s,
      v: next.v,
    });
  };

  const popoverContent = (
    <>
      {/* Mobile translucent backdrop (video preview stays visible above) */}
      {isMobile && (
        <div
          className="fixed inset-0 z-40 bg-black/35 animate-fade-in"
          onClick={() => setOpen(false)}
          aria-hidden="true"
        />
      )}

      <div
        ref={popoverRef}
        role="dialog"
        aria-label={label}
        data-color-picker-popover="true"
        style={
          isMobile
            ? undefined
            : {
                top: `${desktopPos.top}px`,
                left: `${desktopPos.left}px`,
                width: `${POPOVER_WIDTH_DESKTOP}px`,
              }
        }
        className={
          isMobile
            ? 'fixed left-1/2 -translate-x-1/2 bottom-3 w-[min(320px,calc(100vw-24px))] z-50 rounded-2xl bg-[var(--bg-surface)] border border-[var(--border-strong)] shadow-2xl overflow-hidden animate-scale-in select-none'
            : 'fixed z-50 rounded-2xl bg-[var(--bg-surface)] border border-[var(--border-strong)] shadow-2xl overflow-hidden animate-scale-in select-none'
        }
      >
        {/* 2D Saturation / Value Spectrum Pad */}
        <div
          ref={svPadRef}
          dir="ltr"
          data-color-sv-pad="true"
          onPointerDown={handleSvPointerDown}
          onPointerMove={handleSvPointerMove}
          className="relative w-full h-36 sm:h-40 touch-none cursor-crosshair overflow-hidden"
          style={{
            backgroundColor: `hsl(${hsv.h}, 100%, 50%)`,
          }}
        >
          <div
            className="absolute inset-0 pointer-events-none"
            style={{
              background:
                'linear-gradient(to right, #ffffff 0%, rgba(255,255,255,0) 100%)',
            }}
          />
          <div
            className="absolute inset-0 pointer-events-none"
            style={{
              background:
                'linear-gradient(to top, #000000 0%, rgba(0,0,0,0) 100%)',
            }}
          />
          <span
            className="pointer-events-none absolute w-4 h-4 -translate-x-1/2 -translate-y-1/2 rounded-full border-2 border-white shadow-[0_0_0_1px_rgba(0,0,0,0.45),0_2px_6px_rgba(0,0,0,0.5)]"
            style={{
              left: `${hsv.s * 100}%`,
              top: `${(1 - hsv.v) * 100}%`,
              backgroundColor: currentHex,
            }}
          />
        </div>

        {/* Picker Body */}
        <div className="p-3.5 space-y-3">
          {/* Controls Row: Eyedropper + Preview Circle + Rainbow Hue Slider */}
          <div dir="ltr" className="flex items-center gap-2.5">
            {hasEyeDropper && (
              <button
                type="button"
                onClick={handleEyeDropper}
                title="Pick color from screen"
                aria-label="Pick color from screen"
                className="w-8 h-8 rounded-lg shrink-0 flex items-center justify-center bg-[var(--bg-elevated)] hover:bg-[var(--bg-hover)] text-[var(--text-secondary)] hover:text-[var(--text-primary)] border border-[var(--border-subtle)] cursor-pointer transition-[background-color,color] duration-150"
              >
                <Pipette className="w-4 h-4" />
              </button>
            )}

            <span
              className="w-8 h-8 rounded-full shrink-0 border border-[var(--border-strong)] shadow-inner"
              style={{ backgroundColor: currentHex }}
              aria-hidden="true"
            />

            {/* Rainbow Hue Slider */}
            <div
              ref={hueTrackRef}
              data-color-hue-slider="true"
              onPointerDown={handleHuePointerDown}
              onPointerMove={handleHuePointerMove}
              className="relative flex-1 h-5 flex items-center touch-none cursor-pointer"
            >
              <div
                className="w-full h-3.5 rounded-full border border-black/15"
                style={{
                  background:
                    'linear-gradient(to right, #ff0000 0%, #ffff00 17%, #00ff00 33%, #00ffff 50%, #0000ff 67%, #ff00ff 83%, #ff0000 100%)',
                }}
              />
              <span
                className="pointer-events-none absolute top-1/2 -translate-y-1/2 -translate-x-1/2 w-4 h-4 rounded-full border-2 border-white shadow-[0_0_0_1px_rgba(0,0,0,0.4),0_1px_4px_rgba(0,0,0,0.45)]"
                style={{
                  left: `${(hsv.h / 360) * 100}%`,
                  backgroundColor: `hsl(${hsv.h}, 100%, 50%)`,
                }}
              />
            </div>
          </div>

          {/* Numeric Inputs Row (RGB / HEX / HSL) + Mode Switcher */}
          <div dir="ltr" className="flex items-start gap-2">
            {inputMode === 'rgb' && (
              <div className="flex-1 grid grid-cols-3 gap-1.5">
                {(
                  [
                    { key: 'r', label: 'R', val: rgb.r },
                    { key: 'g', label: 'G', val: rgb.g },
                    { key: 'b', label: 'B', val: rgb.b },
                  ] as const
                ).map((ch) => (
                  <div key={ch.key} className="space-y-1">
                    <input
                      type="number"
                      inputMode="numeric"
                      min={0}
                      max={255}
                      value={ch.val}
                      onChange={(e) => handleRgbInput(ch.key, e.target.value)}
                      aria-label={ch.label}
                      className="w-full h-8 px-1 rounded-lg bg-[var(--bg-elevated)] border border-[var(--border-subtle)] focus:border-[var(--accent)] focus:outline-none text-center text-xs font-medium tabular-nums text-[var(--text-primary)]"
                    />
                    <span className="block text-center text-[11px] font-medium text-[var(--text-muted)]">
                      {ch.label}
                    </span>
                  </div>
                ))}
              </div>
            )}

            {inputMode === 'hex' && (
              <div className="flex-1 space-y-1">
                <input
                  type="text"
                  value={hexDraft}
                  onChange={(e) => handleHexInput(e.target.value)}
                  onBlur={() => setHexDraft(currentHex)}
                  aria-label="HEX"
                  maxLength={7}
                  className="w-full h-8 px-2.5 rounded-lg bg-[var(--bg-elevated)] border border-[var(--border-subtle)] focus:border-[var(--accent)] focus:outline-none text-center text-xs font-mono font-medium uppercase tabular-nums text-[var(--text-primary)]"
                />
                <span className="block text-center text-[11px] font-medium text-[var(--text-muted)]">
                  HEX
                </span>
              </div>
            )}

            {inputMode === 'hsl' && (
              <div className="flex-1 grid grid-cols-3 gap-1.5">
                {(
                  [
                    { key: 'h', label: 'H', val: hsl.h, max: 360 },
                    { key: 's', label: 'S', val: hsl.s, max: 100 },
                    { key: 'l', label: 'L', val: hsl.l, max: 100 },
                  ] as const
                ).map((ch) => (
                  <div key={ch.key} className="space-y-1">
                    <input
                      type="number"
                      inputMode="numeric"
                      min={0}
                      max={ch.max}
                      value={ch.val}
                      onChange={(e) => handleHslInput(ch.key, e.target.value)}
                      aria-label={ch.label}
                      className="w-full h-8 px-1 rounded-lg bg-[var(--bg-elevated)] border border-[var(--border-subtle)] focus:border-[var(--accent)] focus:outline-none text-center text-xs font-medium tabular-nums text-[var(--text-primary)]"
                    />
                    <span className="block text-center text-[11px] font-medium text-[var(--text-muted)]">
                      {ch.label}
                    </span>
                  </div>
                ))}
              </div>
            )}

            <button
              type="button"
              onClick={cycleInputMode}
              title="Switch RGB / HEX / HSL"
              aria-label="Switch color input mode"
              className="w-8 h-8 rounded-lg shrink-0 flex items-center justify-center bg-[var(--bg-elevated)] hover:bg-[var(--bg-hover)] text-[var(--text-secondary)] hover:text-[var(--text-primary)] border border-[var(--border-subtle)] cursor-pointer transition-[background-color,color] duration-150"
            >
              <ChevronsUpDown className="w-3.5 h-3.5" />
            </button>
          </div>

          {/* Quick Swatches Strip */}
          <div
            dir="ltr"
            className="pt-2 border-t border-[var(--border-subtle)] flex items-center justify-between gap-1.5"
          >
            {QUICK_SWATCHES.map((swatch) => {
              const isSelected = currentHex === swatch;
              return (
                <button
                  key={swatch}
                  type="button"
                  onClick={() => handleSwatchPick(swatch)}
                  aria-label={`Select color ${swatch}`}
                  aria-pressed={isSelected}
                  className={`w-6 h-6 rounded-full border cursor-pointer transition-[transform,border-color] duration-150 active:scale-90 ${
                    isSelected
                      ? 'border-[var(--accent)] ring-2 ring-[var(--accent)]/40 scale-110'
                      : 'border-[var(--border-strong)] hover:scale-110'
                  }`}
                  style={{ backgroundColor: swatch }}
                />
              );
            })}
          </div>
        </div>
      </div>
    </>
  );

  return (
    <div className="flex items-center justify-between gap-2 text-xs text-[var(--text-secondary)]">
      <span>{label}</span>
      <button
        ref={triggerRef}
        type="button"
        onClick={() => setOpen((v) => !v)}
        aria-expanded={open}
        aria-haspopup="dialog"
        className="flex items-center gap-2 bg-[var(--bg-elevated)] hover:bg-[var(--bg-hover)] border border-[var(--border-subtle)] rounded-lg px-2 py-1 cursor-pointer transition-[background-color,border-color] duration-150"
      >
        <span
          className="w-5 h-5 rounded-md border border-[var(--border-strong)] shrink-0"
          style={{ backgroundColor: safeHex }}
          aria-hidden="true"
        />
        <span
          dir="ltr"
          className="font-mono text-xs text-[var(--text-primary)] uppercase tabular-nums"
        >
          {safeHex}
        </span>
      </button>

      {open && typeof document !== 'undefined'
        ? createPortal(popoverContent, document.body)
        : null}
    </div>
  );
};
