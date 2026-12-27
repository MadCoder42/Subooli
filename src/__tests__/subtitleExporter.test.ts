import { describe, expect, it, vi } from 'vitest';
import {
  applyPreset,
  DEFAULT_STYLE,
  DEMO_CUES_EN,
  DEMO_CUES_FA,
  STYLE_PRESETS,
} from '../engine/presets';
import {
  formatSrtTime,
  formatVttTime,
  generateSRT,
  generateVTT,
} from '../engine/subtitleExporter';
import {
  clearTextMetricsCache,
  getCanvasDimensions,
  renderSubtitleOverlay,
} from '../engine/subtitleRenderer';
import {
  computeTargetVideoBitrate,
  probeExportCapabilities,
} from '../engine/videoExporter';
import type { SubtitleCue } from '../types/subtitle';

describe('subtitleExporter timestamps', () => {
  it('formats SRT timestamps with comma separator and handles edge cases', () => {
    expect(formatSrtTime(0)).toBe('00:00:00,000');
    expect(formatSrtTime(-2.5)).toBe('00:00:00,000');
    expect(formatSrtTime(1.234)).toBe('00:00:01,234');
    expect(formatSrtTime(59.9996)).toBe('00:01:00,000');
    expect(formatSrtTime(3661.5)).toBe('01:01:01,500');
    expect(formatSrtTime(7322.045)).toBe('02:02:02,045');
  });

  it('formats VTT timestamps with dot separator and handles edge cases', () => {
    expect(formatVttTime(0)).toBe('00:00:00.000');
    expect(formatVttTime(-1)).toBe('00:00:00.000');
    expect(formatVttTime(12.345)).toBe('00:00:12.345');
    expect(formatVttTime(3661.5)).toBe('01:01:01.500');
  });
});

describe('generateSRT & generateVTT', () => {
  const sampleCues: SubtitleCue[] = [
    {
      id: 'c2',
      start: 2.5,
      end: 5.125,
      direction: 'rtl',
      words: [
        { id: 'w3', word: 'ویدیوهای', start: 2.5, end: 3.8 },
        { id: 'w4', word: 'شما', start: 3.8, end: 5.125 },
      ],
    },
    {
      id: 'c1',
      start: 0,
      end: 2.4,
      direction: 'rtl',
      words: [
        { id: 'w1', word: 'سلام', start: 0, end: 1.1 },
        { id: 'w2', word: 'سوبولی', start: 1.1, end: 2.4 },
      ],
    },
    {
      id: 'c-empty',
      start: 6,
      end: 7,
      words: [{ id: 'w-empty', word: '   ', start: 6, end: 7 }],
    },
  ];

  it('generates ordered SRT with Persian text and skips empty cues', () => {
    const srt = generateSRT(sampleCues);
    expect(srt).toBe(
      [
        '1',
        '00:00:00,000 --> 00:00:02,400',
        'سلام سوبولی',
        '',
        '2',
        '00:00:02,500 --> 00:00:05,125',
        'ویدیوهای شما',
        '',
      ].join('\n'),
    );
  });

  it('generates ordered WebVTT with WEBVTT header and Persian text', () => {
    const vtt = generateVTT(sampleCues);
    expect(vtt).toBe(
      [
        'WEBVTT',
        '',
        '00:00:00.000 --> 00:00:02.400',
        'سلام سوبولی',
        '',
        '00:00:02.500 --> 00:00:05.125',
        'ویدیوهای شما',
        '',
      ].join('\n'),
    );
  });

  it('handles empty cue arrays cleanly', () => {
    expect(generateSRT([])).toBe('');
    expect(generateVTT([])).toBe('WEBVTT\n');
  });
});

describe('getCanvasDimensions', () => {
  it('returns standard even dimensions for 9:16 and 16:9', () => {
    expect(getCanvasDimensions('9:16', '720p')).toEqual({
      width: 720,
      height: 1280,
    });
    expect(getCanvasDimensions('9:16', '1080p')).toEqual({
      width: 1080,
      height: 1920,
    });
    expect(getCanvasDimensions('16:9', '720p')).toEqual({
      width: 1280,
      height: 720,
    });
    expect(getCanvasDimensions('16:9', '1080p')).toEqual({
      width: 1920,
      height: 1080,
    });
  });

  it('preserves 4K original resolution up to 3840 and handles aspect conversion with even integers', () => {
    const vertical4k = getCanvasDimensions('9:16', 'original', 2160, 3840);
    expect(vertical4k).toEqual({ width: 2160, height: 3840 });

    const landscape4k = getCanvasDimensions('16:9', 'original', 3840, 2160);
    expect(landscape4k).toEqual({ width: 3840, height: 2160 });

    const ultraWideClamped = getCanvasDimensions('16:9', 'original', 5120, 2880);
    expect(ultraWideClamped.width).toBeLessThanOrEqual(3840);
    expect(ultraWideClamped.width % 2).toBe(0);
    expect(ultraWideClamped.height % 2).toBe(0);
    expect(ultraWideClamped).toEqual({ width: 3840, height: 2160 });

    const landscapeOdd = getCanvasDimensions('16:9', 'original', 1441, 811);
    expect(landscapeOdd.width).toBeLessThanOrEqual(3840);
    expect(landscapeOdd.width % 2).toBe(0);
    expect(landscapeOdd.height % 2).toBe(0);
    expect(landscapeOdd).toEqual({ width: 1440, height: 810 });

    // Aspect conversion: 16:9 source -> 9:16 output preserves native pixel scale
    const convertedToVertical = getCanvasDimensions('9:16', 'original', 1920, 1080);
    expect(convertedToVertical).toEqual({ width: 1080, height: 1920 });

    // Aspect conversion: 9:16 source -> 16:9 output preserves native pixel scale
    const convertedToLandscape = getCanvasDimensions('16:9', 'original', 1080, 1920);
    expect(convertedToLandscape).toEqual({ width: 1920, height: 1080 });
  });
});

describe('computeTargetVideoBitrate', () => {
  it('matches source bitrate on original quality and scales by pixel ratio', () => {
    expect(
      computeTargetVideoBitrate(1920, 1080, 24, 'original', {
        width: 1920,
        height: 1080,
        videoBitrate: 18_000_000,
      }),
    ).toBe(18_000_000);

    // Downscaling 4K 32 Mbps -> 1080p scales by 1/4 pixel area -> 8 Mbps
    expect(
      computeTargetVideoBitrate(1920, 1080, 24, 'original', {
        width: 3840,
        height: 2160,
        videoBitrate: 32_000_000,
      }),
    ).toBe(8_000_000);

    // Clamps extreme values cleanly
    expect(
      computeTargetVideoBitrate(1920, 1080, 30, 'original', {
        width: 1920,
        height: 1080,
        videoBitrate: 120_000_000,
      }),
    ).toBe(60_000_000);
  });

  it('computes sensible bitrates for original fallback, high, and compact presets', () => {
    const origFallback = computeTargetVideoBitrate(1920, 1080, 30, 'original', null);
    const high = computeTargetVideoBitrate(1920, 1080, 30, 'high');
    const compact = computeTargetVideoBitrate(1920, 1080, 30, 'compact');

    expect(origFallback).toBeGreaterThan(7_000_000);
    expect(high).toBeGreaterThan(origFallback);
    expect(compact).toBeLessThan(origFallback);
    expect(compact).toBeGreaterThanOrEqual(1_500_000);
    expect(high).toBeLessThanOrEqual(45_000_000);
  });
});

describe('probeExportCapabilities', () => {
  it('returns safe MediaRecorder fallback shape when WebCodecs is unavailable in Node', async () => {
    const caps = await probeExportCapabilities();
    expect(caps).toEqual({
      webCodecsAvailable: false,
      h264Gpu: false,
      h264Cpu: false,
      recommendedEngine: 'mediarecorder',
    });
  });

  it('detects GPU and CPU H.264 capabilities using concise High/Main/Baseline profiles', async () => {
    const origVE = globalThis.VideoEncoder;
    const origVD = globalThis.VideoDecoder;
    const origVF = globalThis.VideoFrame;

    try {
      (globalThis as Record<string, unknown>).VideoDecoder = function () {};
      (globalThis as Record<string, unknown>).VideoFrame = function () {};
      (globalThis as Record<string, unknown>).VideoEncoder = {
        isConfigSupported: vi.fn(async (cfg: VideoEncoderConfig) => {
          const isGpuMatch =
            cfg.hardwareAcceleration === 'prefer-hardware' &&
            cfg.codec === 'avc1.42e028';
          const isCpuMatch =
            cfg.hardwareAcceleration === 'prefer-software' &&
            cfg.codec === 'avc1.64002a';
          return { supported: isGpuMatch || isCpuMatch, config: cfg };
        }),
      };

      const caps = await probeExportCapabilities();
      expect(caps).toEqual({
        webCodecsAvailable: true,
        h264Gpu: true,
        h264Cpu: true,
        recommendedEngine: 'webcodecs-gpu',
      });
    } finally {
      (globalThis as Record<string, unknown>).VideoEncoder = origVE;
      (globalThis as Record<string, unknown>).VideoDecoder = origVD;
      (globalThis as Record<string, unknown>).VideoFrame = origVF;
    }
  });
});

describe('presets & applyPreset', () => {
  it('provides all 5 presets and valid 8-second demo cues', () => {
    expect(STYLE_PRESETS.map((p) => p.id)).toEqual([
      'pop-pill',
      'hormozi-bold',
      'karaoke-sweep',
      'neon-glow',
      'minimal-clean',
    ]);
    expect(DEMO_CUES_FA.length).toBeGreaterThanOrEqual(3);
    expect(DEMO_CUES_EN.length).toBeGreaterThanOrEqual(3);
    expect(DEMO_CUES_FA[DEMO_CUES_FA.length - 1].end).toBe(8);
    expect(DEMO_CUES_EN[DEMO_CUES_EN.length - 1].end).toBe(8);
  });

  it('preserves user layout, fontFamily, direction, and maxWordsPerLine when switching presets', () => {
    const customized = {
      ...DEFAULT_STYLE,
      fontFamily: 'SubooliCustom_MyFont',
      posX: 0.42,
      posY: 0.81,
      direction: 'rtl' as const,
      maxWordsPerLine: 3,
    };

    const hormozi = applyPreset(customized, 'hormozi-bold');
    expect(hormozi.presetId).toBe('hormozi-bold');
    expect(hormozi.fontWeight).toBe(900);
    expect(hormozi.activeWordColor).toBe('#FFD60A');
    expect(hormozi.activePillEnabled).toBe(false);
    expect(hormozi.strokeWidth).toBe(8);
    expect(hormozi.fontFamily).toBe('SubooliCustom_MyFont');
    expect(hormozi.posX).toBe(0.42);
    expect(hormozi.posY).toBe(0.81);
    expect(hormozi.direction).toBe('rtl');
    expect(hormozi.maxWordsPerLine).toBe(3);

    const minimal = applyPreset(hormozi, 'minimal-clean');
    expect(minimal.presetId).toBe('minimal-clean');
    expect(minimal.boxBgEnabled).toBe(true);
    expect(minimal.strokeEnabled).toBe(false);
    expect(minimal.fontFamily).toBe('SubooliCustom_MyFont');
    expect(minimal.posX).toBe(0.42);
    expect(minimal.posY).toBe(0.81);
    expect(minimal.direction).toBe('rtl');
    expect(minimal.maxWordsPerLine).toBe(3);
  });
});

describe('renderSubtitleOverlay text measurement caching', () => {
  it('caches measureText metrics across repeated frames of the same cue', () => {
    clearTextMetricsCache();
    const measureText = vi.fn((text: string) => ({
      width: text.length * 14,
      actualBoundingBoxAscent: 24,
      actualBoundingBoxDescent: 10,
    }));

    const mockCtx = {
      save: vi.fn(),
      restore: vi.fn(),
      translate: vi.fn(),
      scale: vi.fn(),
      beginPath: vi.fn(),
      roundRect: vi.fn(),
      rect: vi.fn(),
      clip: vi.fn(),
      fill: vi.fn(),
      fillText: vi.fn(),
      strokeText: vi.fn(),
      measureText,
      font: '',
      direction: 'ltr',
      textAlign: 'center',
      textBaseline: 'middle',
      fillStyle: '',
      strokeStyle: '',
      globalAlpha: 1,
      lineWidth: 1,
      lineJoin: 'round',
      miterLimit: 2,
      shadowColor: '',
      shadowBlur: 0,
      shadowOffsetX: 0,
      shadowOffsetY: 0,
    } as unknown as CanvasRenderingContext2D;

    const first = renderSubtitleOverlay(
      mockCtx,
      DEMO_CUES_EN,
      0.2,
      DEFAULT_STYLE,
      720,
      1280,
    );
    expect(first.bounds).not.toBeNull();
    const callsAfterFirstFrame = measureText.mock.calls.length;
    expect(callsAfterFirstFrame).toBeGreaterThan(0);

    // Subsequent frames within the same cue should hit the measurement cache
    renderSubtitleOverlay(mockCtx, DEMO_CUES_EN, 0.4, DEFAULT_STYLE, 720, 1280);
    renderSubtitleOverlay(mockCtx, DEMO_CUES_EN, 0.9, DEFAULT_STYLE, 720, 1280);
    expect(measureText.mock.calls.length).toBe(callsAfterFirstFrame);
  });
});
