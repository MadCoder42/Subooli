import type {
  AspectRatioMode,
  ExportResolution,
  SubtitleCue,
  SubtitleStyle,
  VideoFitMode,
  WordToken,
} from '../types/subtitle';

export interface SubtitleRenderOptions {
  showSafeZone?: boolean;
  aspectRatio?: AspectRatioMode;
  showSnapGuides?: {
    centerX?: boolean;
    centerY?: boolean;
  };
}

export interface SubtitleBounds {
  x: number;
  y: number;
  width: number;
  height: number;
}

export interface DrawableVideoSample {
  displayWidth: number;
  displayHeight: number;
  draw(
    ctx: CanvasRenderingContext2D | OffscreenCanvasRenderingContext2D,
    dx: number,
    dy: number,
    dWidth?: number,
    dHeight?: number,
  ): void;
}

export type RenderableVideoSource =
  | HTMLVideoElement
  | VideoFrame
  | HTMLCanvasElement
  | OffscreenCanvas
  | ImageBitmap
  | DrawableVideoSample
  | null;

interface CachedTextMetrics {
  width: number;
  ascent: number;
  descent: number;
}

const MAX_TEXT_METRICS_CACHE = 500;
const textMetricsCache = new Map<string, CachedTextMetrics>();

if (
  typeof document !== 'undefined' &&
  'fonts' in document &&
  typeof document.fonts?.addEventListener === 'function'
) {
  document.fonts.addEventListener('loadingdone', () => {
    textMetricsCache.clear();
  });
}

export function clearTextMetricsCache(): void {
  textMetricsCache.clear();
}

let blurBufferCanvas: HTMLCanvasElement | null = null;
let blurBufferCtx: CanvasRenderingContext2D | null = null;

function getBlurBufferContext(
  targetWidth: number,
  targetHeight: number,
): { canvas: HTMLCanvasElement; ctx: CanvasRenderingContext2D } | null {
  if (typeof document === 'undefined') {
    return null;
  }
  const bw = Math.max(48, Math.round(targetWidth / 10));
  const bh = Math.max(48, Math.round(targetHeight / 10));
  if (!blurBufferCanvas) {
    blurBufferCanvas = document.createElement('canvas');
    blurBufferCanvas.width = bw;
    blurBufferCanvas.height = bh;
    blurBufferCtx = blurBufferCanvas.getContext('2d', { alpha: false });
  } else if (blurBufferCanvas.width !== bw || blurBufferCanvas.height !== bh) {
    blurBufferCanvas.width = bw;
    blurBufferCanvas.height = bh;
  }
  if (!blurBufferCtx) {
    return null;
  }
  return { canvas: blurBufferCanvas, ctx: blurBufferCtx };
}

function isDrawableVideoSample(
  source: NonNullable<RenderableVideoSource>,
): source is DrawableVideoSample {
  return (
    typeof (source as DrawableVideoSample).draw === 'function' &&
    typeof (source as DrawableVideoSample).displayWidth === 'number' &&
    typeof (source as DrawableVideoSample).displayHeight === 'number'
  );
}

function getSourceDimensions(
  source: RenderableVideoSource,
): { width: number; height: number } | null {
  if (!source) {
    return null;
  }
  if (typeof HTMLVideoElement !== 'undefined' && source instanceof HTMLVideoElement) {
    if (source.readyState < 2 || source.videoWidth === 0 || source.videoHeight === 0) {
      return null;
    }
    return { width: source.videoWidth, height: source.videoHeight };
  }
  if ('displayWidth' in source && 'displayHeight' in source) {
    const w =
      source.displayWidth || ('codedWidth' in source ? source.codedWidth : 0);
    const h =
      source.displayHeight || ('codedHeight' in source ? source.codedHeight : 0);
    if (!w || !h) {
      return null;
    }
    return { width: w, height: h };
  }
  const w = source.width;
  const h = source.height;
  if (!w || !h) {
    return null;
  }
  return { width: w, height: h };
}

function drawSourceToContext(
  targetCtx: CanvasRenderingContext2D,
  source: NonNullable<RenderableVideoSource>,
  dx: number,
  dy: number,
  drawW: number,
  drawH: number,
): void {
  if (isDrawableVideoSample(source)) {
    source.draw(targetCtx, dx, dy, drawW, drawH);
  } else {
    targetCtx.drawImage(source, dx, dy, drawW, drawH);
  }
}

const RTL_CHAR_REGEX = /[\u0590-\u08FF\uFB50-\uFDFF\uFE70-\uFEFF]/;

function toEvenDimension(value: number, maxDim = 3840): number {
  const clamped = Math.max(2, Math.min(maxDim, Math.round(value)));
  return clamped % 2 === 0 ? clamped : Math.max(2, clamped - 1);
}

export function getCanvasDimensions(
  aspectRatio: AspectRatioMode,
  resolution: ExportResolution,
  sourceWidth?: number,
  sourceHeight?: number,
): { width: number; height: number } {
  if (resolution === '720p') {
    return aspectRatio === '9:16'
      ? { width: 720, height: 1280 }
      : { width: 1280, height: 720 };
  }

  if (resolution === '1080p') {
    return aspectRatio === '9:16'
      ? { width: 1080, height: 1920 }
      : { width: 1920, height: 1080 };
  }

  // resolution === 'original'
  if (
    sourceWidth &&
    sourceHeight &&
    sourceWidth > 0 &&
    sourceHeight > 0
  ) {
    const targetAspect = aspectRatio === '9:16' ? 9 / 16 : 16 / 9;
    const srcAspect = sourceWidth / sourceHeight;
    const sameOrientation =
      (aspectRatio === '9:16' && sourceHeight >= sourceWidth) ||
      (aspectRatio === '16:9' && sourceWidth >= sourceHeight);
    const withinAspectTolerance =
      Math.abs(srcAspect - targetAspect) / targetAspect <= 0.08;

    if (sameOrientation && withinAspectTolerance) {
      const maxSourceDim = Math.max(sourceWidth, sourceHeight);
      const scaleFactor = maxSourceDim > 3840 ? 3840 / maxSourceDim : 1;
      return {
        width: toEvenDimension(sourceWidth * scaleFactor, 3840),
        height: toEvenDimension(sourceHeight * scaleFactor, 3840),
      };
    }

    // User intentionally converted aspect ratio: preserve native pixel scale up to 3840
    const maxSourceDim = Math.max(sourceWidth, sourceHeight);
    if (aspectRatio === '9:16') {
      const targetHeight = toEvenDimension(Math.max(360, maxSourceDim), 3840);
      const targetWidth = toEvenDimension((targetHeight * 9) / 16, 2160);
      return { width: targetWidth, height: targetHeight };
    }
    const targetWidth = toEvenDimension(Math.max(360, maxSourceDim), 3840);
    const targetHeight = toEvenDimension((targetWidth * 9) / 16, 2160);
    return { width: targetWidth, height: targetHeight };
  }

  return aspectRatio === '9:16'
    ? { width: 1080, height: 1920 }
    : { width: 1920, height: 1080 };
}

function drawRoundedRectPath(
  ctx: CanvasRenderingContext2D,
  x: number,
  y: number,
  width: number,
  height: number,
  radius: number,
): void {
  const r = Math.max(0, Math.min(radius, width / 2, height / 2));
  ctx.beginPath();
  if (typeof ctx.roundRect === 'function') {
    ctx.roundRect(x, y, width, height, r);
    return;
  }
  ctx.moveTo(x + r, y);
  ctx.arcTo(x + width, y, x + width, y + height, r);
  ctx.arcTo(x + width, y + height, x, y + height, r);
  ctx.arcTo(x, y + height, x, y, r);
  ctx.arcTo(x, y, x + width, y, r);
  ctx.closePath();
}

export function renderVideoFrame(
  ctx: CanvasRenderingContext2D,
  video: RenderableVideoSource,
  width: number,
  height: number,
  fitMode: VideoFitMode,
): void {
  ctx.save();
  ctx.fillStyle = '#0A0B0E';
  ctx.fillRect(0, 0, width, height);

  const dims = getSourceDimensions(video);
  if (!video || !dims) {
    // Sleek dark studio gradient canvas with subtle warm ambient glow
    const bgGrad = ctx.createLinearGradient(0, 0, width, height);
    bgGrad.addColorStop(0, '#141720');
    bgGrad.addColorStop(0.55, '#0E1017');
    bgGrad.addColorStop(1, '#090A0E');
    ctx.fillStyle = bgGrad;
    ctx.fillRect(0, 0, width, height);

    const warmGlow = ctx.createRadialGradient(
      width * 0.5,
      height * 0.34,
      0,
      width * 0.5,
      height * 0.34,
      Math.max(width, height) * 0.62,
    );
    warmGlow.addColorStop(0, 'rgba(255, 94, 58, 0.14)');
    warmGlow.addColorStop(0.45, 'rgba(255, 159, 46, 0.05)');
    warmGlow.addColorStop(1, 'rgba(14, 15, 19, 0)');
    ctx.fillStyle = warmGlow;
    ctx.fillRect(0, 0, width, height);

    const vignette = ctx.createRadialGradient(
      width * 0.5,
      height * 0.5,
      Math.min(width, height) * 0.25,
      width * 0.5,
      height * 0.5,
      Math.max(width, height) * 0.78,
    );
    vignette.addColorStop(0, 'rgba(0, 0, 0, 0)');
    vignette.addColorStop(1, 'rgba(0, 0, 0, 0.45)');
    ctx.fillStyle = vignette;
    ctx.fillRect(0, 0, width, height);

    ctx.restore();
    return;
  }

  const srcRatio = dims.width / dims.height;
  const dstRatio = width / height;

  const drawCoverOn = (
    targetCtx: CanvasRenderingContext2D,
    targetW: number,
    targetH: number,
    overscan = 1,
  ) => {
    const targetRatio = targetW / targetH;
    let drawW: number;
    let drawH: number;
    if (srcRatio > targetRatio) {
      drawH = targetH * overscan;
      drawW = drawH * srcRatio;
    } else {
      drawW = targetW * overscan;
      drawH = drawW / srcRatio;
    }
    const dx = (targetW - drawW) / 2;
    const dy = (targetH - drawH) / 2;
    drawSourceToContext(targetCtx, video, dx, dy, drawW, drawH);
  };

  const drawContain = (withShadow: boolean) => {
    let drawW: number;
    let drawH: number;
    if (srcRatio > dstRatio) {
      drawW = width;
      drawH = width / srcRatio;
    } else {
      drawH = height;
      drawW = height * srcRatio;
    }
    const dx = (width - drawW) / 2;
    const dy = (height - drawH) / 2;

    if (withShadow) {
      ctx.save();
      ctx.shadowColor = 'rgba(0, 0, 0, 0.6)';
      ctx.shadowBlur = Math.max(18, Math.min(width, height) * 0.04);
      ctx.shadowOffsetY = 6;
      ctx.fillStyle = '#000000';
      ctx.fillRect(dx, dy, drawW, drawH);
      ctx.restore();
    }
    drawSourceToContext(ctx, video, dx, dy, drawW, drawH);
  };

  if (fitMode === 'cover') {
    drawCoverOn(ctx, width, height, 1);
  } else if (fitMode === 'contain') {
    drawContain(false);
  } else {
    // Downsampled blur backdrop (~1/10th resolution) + sharp centered foreground
    const blurBuf = getBlurBufferContext(width, height);
    if (blurBuf) {
      const { canvas: bCanvas, ctx: bCtx } = blurBuf;
      bCtx.save();
      bCtx.fillStyle = '#0A0B0E';
      bCtx.fillRect(0, 0, bCanvas.width, bCanvas.height);
      bCtx.filter = 'blur(6px) brightness(0.55)';
      drawCoverOn(bCtx, bCanvas.width, bCanvas.height, 1.12);
      bCtx.filter = 'none';
      bCtx.restore();

      ctx.save();
      ctx.imageSmoothingEnabled = true;
      ctx.imageSmoothingQuality = 'high';
      ctx.drawImage(bCanvas, 0, 0, width, height);
      ctx.restore();
    } else {
      ctx.save();
      ctx.filter = 'blur(26px) brightness(0.55)';
      drawCoverOn(ctx, width, height, 1.1);
      ctx.filter = 'none';
      ctx.restore();
    }
    drawContain(true);
  }

  ctx.restore();
}

function detectCueRtl(cue: SubtitleCue): 'rtl' | 'ltr' {
  const joined = cue.words.map((w) => w.word).join(' ');
  return RTL_CHAR_REGEX.test(joined) ? 'rtl' : 'ltr';
}

function easeOutBackClamp(t: number): number {
  const clamped = Math.max(0, Math.min(1, t));
  const attack = Math.min(1, clamped / 0.45);
  const c1 = 1.70158;
  const c3 = c1 + 1;
  return 1 + c3 * Math.pow(attack - 1, 3) + c1 * Math.pow(attack - 1, 2);
}

function findActiveCue(
  cues: SubtitleCue[],
  currentTime: number,
): SubtitleCue | null {
  let fallbackCue: SubtitleCue | null = null;
  for (let i = 0; i < cues.length; i += 1) {
    const cue = cues[i];
    if (currentTime >= cue.start && currentTime <= cue.end) {
      return cue;
    }
    if (currentTime >= cue.start && currentTime <= cue.end + 0.08) {
      fallbackCue = cue;
    }
  }
  return fallbackCue;
}

interface MeasuredWord {
  token: WordToken;
  displayText: string;
  width: number;
  ascent: number;
  descent: number;
}

interface MeasuredLine {
  words: MeasuredWord[];
  totalWidth: number;
}

function getOpticalVerticalMetrics(
  metrics: TextMetrics,
  fontSize: number,
): { ascent: number; descent: number } {
  const ascent = metrics.actualBoundingBoxAscent;
  const descent = metrics.actualBoundingBoxDescent;
  if (
    Number.isFinite(ascent) &&
    Number.isFinite(descent) &&
    ascent + descent > 0
  ) {
    return { ascent, descent };
  }
  return { ascent: fontSize * 0.44, descent: fontSize * 0.44 };
}

function measureTextCached(
  ctx: CanvasRenderingContext2D,
  fontCacheKey: string,
  dir: 'rtl' | 'ltr',
  text: string,
  fontSize: number,
): CachedTextMetrics {
  const key = `${fontCacheKey}\u0000${dir}\u0000${text}`;
  const cached = textMetricsCache.get(key);
  if (cached) {
    return cached;
  }

  const raw = ctx.measureText(text);
  const { ascent, descent } = getOpticalVerticalMetrics(raw, fontSize);
  const entry: CachedTextMetrics = {
    width: raw.width,
    ascent,
    descent,
  };

  if (textMetricsCache.size >= MAX_TEXT_METRICS_CACHE) {
    const oldestKey = textMetricsCache.keys().next().value;
    if (oldestKey !== undefined) {
      textMetricsCache.delete(oldestKey);
    }
  }
  textMetricsCache.set(key, entry);
  return entry;
}

function wrapMeasuredWords(
  words: MeasuredWord[],
  wordGap: number,
  maxLineWidth: number,
): MeasuredLine[] {
  const lines: MeasuredLine[] = [];
  let currentWords: MeasuredWord[] = [];
  let currentWidth = 0;

  for (const item of words) {
    const nextWidth =
      currentWords.length === 0
        ? item.width
        : currentWidth + wordGap + item.width;

    if (currentWords.length > 0 && nextWidth > maxLineWidth) {
      lines.push({ words: currentWords, totalWidth: currentWidth });
      currentWords = [item];
      currentWidth = item.width;
    } else {
      currentWords.push(item);
      currentWidth = nextWidth;
    }
  }

  if (currentWords.length > 0) {
    lines.push({ words: currentWords, totalWidth: currentWidth });
  }

  return lines;
}

function drawSafeZoneOverlay(
  ctx: CanvasRenderingContext2D,
  width: number,
  height: number,
  aspectRatio: AspectRatioMode,
): void {
  ctx.save();
  const isVertical = aspectRatio === '9:16' || height > width;

  if (isVertical) {
    const topH = height * 0.12;
    const bottomH = height * 0.2;
    const rightW = width * 0.14;
    const safeH = height - topH - bottomH;

    ctx.fillStyle = 'rgba(255, 94, 58, 0.10)';
    // Top header area
    ctx.fillRect(0, 0, width, topH);
    // Bottom caption & controls area
    ctx.fillRect(0, height - bottomH, width, bottomH);
    // Right TikTok/Reels action rail
    ctx.fillRect(width - rightW, topH, rightW, safeH);

    ctx.strokeStyle = 'rgba(255, 255, 255, 0.36)';
    ctx.lineWidth = Math.max(1.5, Math.min(width, height) / 480);
    ctx.setLineDash([8, 6]);
    ctx.strokeRect(
      width * 0.04,
      topH,
      width - rightW - width * 0.04,
      safeH,
    );
  } else {
    const marginX = width * 0.05;
    const marginY = height * 0.05;

    ctx.fillStyle = 'rgba(255, 94, 58, 0.08)';
    ctx.fillRect(0, 0, width, marginY);
    ctx.fillRect(0, height - marginY, width, marginY);
    ctx.fillRect(0, marginY, marginX, height - marginY * 2);
    ctx.fillRect(width - marginX, marginY, marginX, height - marginY * 2);

    ctx.strokeStyle = 'rgba(255, 255, 255, 0.36)';
    ctx.lineWidth = Math.max(1.5, Math.min(width, height) / 480);
    ctx.setLineDash([8, 6]);
    ctx.strokeRect(marginX, marginY, width - marginX * 2, height - marginY * 2);
  }

  ctx.restore();
}

function drawSnapGuides(
  ctx: CanvasRenderingContext2D,
  width: number,
  height: number,
  guides: { centerX?: boolean; centerY?: boolean },
): void {
  if (!guides.centerX && !guides.centerY) {
    return;
  }
  ctx.save();
  ctx.strokeStyle = 'rgba(255, 94, 58, 0.85)';
  ctx.lineWidth = Math.max(1.5, Math.min(width, height) / 480);
  ctx.setLineDash([6, 5]);

  if (guides.centerX) {
    ctx.beginPath();
    ctx.moveTo(width / 2, 0);
    ctx.lineTo(width / 2, height);
    ctx.stroke();
  }
  if (guides.centerY) {
    ctx.beginPath();
    ctx.moveTo(0, height / 2);
    ctx.lineTo(width, height / 2);
    ctx.stroke();
  }
  ctx.restore();
}

function formatFontFamilyCss(fontFamily: string): string {
  const trimmed = fontFamily.trim();
  if (!trimmed) {
    return '"Vazirmatn", "Plus Jakarta Sans", sans-serif';
  }
  if (trimmed.includes(',')) {
    return trimmed;
  }
  return `"${trimmed}", "Vazirmatn", "Plus Jakarta Sans", sans-serif`;
}

export function renderSubtitleOverlay(
  ctx: CanvasRenderingContext2D,
  cues: SubtitleCue[],
  currentTime: number,
  style: SubtitleStyle,
  width: number,
  height: number,
  options?: SubtitleRenderOptions,
): { bounds: SubtitleBounds | null } {
  const inferredAspect: AspectRatioMode =
    options?.aspectRatio ?? (height > width ? '9:16' : '16:9');

  if (options?.showSafeZone) {
    drawSafeZoneOverlay(ctx, width, height, inferredAspect);
  }

  const activeCue = findActiveCue(cues, currentTime);
  if (!activeCue || activeCue.words.length === 0) {
    if (options?.showSnapGuides) {
      drawSnapGuides(ctx, width, height, options.showSnapGuides);
    }
    return { bounds: null };
  }

  const scale = Math.min(width, height) / 720;
  const resolvedDir: 'rtl' | 'ltr' =
    style.direction === 'auto'
      ? activeCue.direction || detectCueRtl(activeCue)
      : style.direction;

  const fontSize = Math.max(12, style.fontSize * scale);
  const fontFamilyCss = formatFontFamilyCss(style.fontFamily);
  const fontCacheKey = `${style.fontWeight}|${Math.round(fontSize * 10)}|${fontFamilyCss}`;

  ctx.save();
  ctx.font = `${style.fontWeight} ${fontSize}px ${fontFamilyCss}`;
  ctx.direction = resolvedDir;
  ctx.textAlign = 'center';
  ctx.textBaseline = 'middle';

  const baseSpaceWidth = Math.max(
    measureTextCached(ctx, fontCacheKey, resolvedDir, ' ', fontSize).width,
    fontSize * 0.26,
  );
  const pillPadX = style.activePillPaddingX * scale;
  const pillPadY = style.activePillPaddingY * scale;
  const strokeLineWidth =
    style.strokeEnabled && style.strokeWidth > 0
      ? style.strokeWidth * scale * 1.65
      : 0;
  const popGapExtra =
    style.popScale > 1 ? (style.popScale - 1) * fontSize * 0.45 : 0;
  const wordGap = style.activePillEnabled
    ? Math.max(
        baseSpaceWidth * 1.25,
        pillPadX * 1.65 + strokeLineWidth * 0.5 + popGapExtra * 0.4,
      )
    : Math.max(baseSpaceWidth, baseSpaceWidth + strokeLineWidth * 0.25);

  const measuredWords: MeasuredWord[] = activeCue.words
    .filter((token) => token.word.trim().length > 0)
    .map((token) => {
      const displayText = style.uppercase
        ? token.word.toUpperCase()
        : token.word;
      const metrics = measureTextCached(
        ctx,
        fontCacheKey,
        resolvedDir,
        displayText,
        fontSize,
      );
      return {
        token,
        displayText,
        width: metrics.width,
        ascent: metrics.ascent,
        descent: metrics.descent,
      };
    });

  if (measuredWords.length === 0) {
    ctx.restore();
    if (options?.showSnapGuides) {
      drawSnapGuides(ctx, width, height, options.showSnapGuides);
    }
    return { bounds: null };
  }

  const maxLineWidth = width * 0.84;
  const lines = wrapMeasuredWords(measuredWords, wordGap, maxLineWidth);
  const lineHeightPx = fontSize * style.lineHeight;
  const totalTextHeight = lines.length * lineHeightPx;
  const maxMeasuredWidth = lines.reduce(
    (max, line) => Math.max(max, line.totalWidth),
    0,
  );

  // If a single long word exceeds 90% of canvas width, shrink uniformly so it never clips
  const fitScale =
    maxMeasuredWidth > width * 0.9 ? (width * 0.9) / maxMeasuredWidth : 1;

  const boxPadX = style.boxBgEnabled
    ? style.boxBgPaddingX * scale
    : style.activePillEnabled
      ? pillPadX + 6 * scale
      : 14 * scale;
  const boxPadY = style.boxBgEnabled
    ? style.boxBgPaddingY * scale
    : style.activePillEnabled
      ? pillPadY + 4 * scale
      : 10 * scale;

  const blockWidth = maxMeasuredWidth * fitScale + boxPadX * 2;
  const blockHeight = totalTextHeight * fitScale + boxPadY * 2;
  const centerX = style.posX * width;
  const centerY = style.posY * height;

  const bounds: SubtitleBounds = {
    x: centerX - blockWidth / 2,
    y: centerY - blockHeight / 2,
    width: blockWidth,
    height: blockHeight,
  };

  // Optional container background box
  if (style.boxBgEnabled && style.boxBgOpacity > 0) {
    ctx.save();
    ctx.globalAlpha = Math.max(0, Math.min(1, style.boxBgOpacity));
    ctx.fillStyle = style.boxBgColor;
    drawRoundedRectPath(
      ctx,
      bounds.x,
      bounds.y,
      bounds.width,
      bounds.height,
      style.boxBgRadius * scale,
    );
    ctx.fill();
    ctx.restore();
  }

  // Apply uniform fitScale around center if needed
  ctx.save();
  ctx.translate(centerX, centerY);
  if (fitScale !== 1) {
    ctx.scale(fitScale, fitScale);
  }

  for (let lineIdx = 0; lineIdx < lines.length; lineIdx += 1) {
    const line = lines[lineIdx];
    const lineY =
      -totalTextHeight / 2 + lineIdx * lineHeightPx + lineHeightPx / 2;

    const lineSampleText = line.words.map((w) => w.displayText).join(' ');
    const lineMetrics = measureTextCached(
      ctx,
      fontCacheKey,
      resolvedDir,
      lineSampleText,
      fontSize,
    );

    let cursorX =
      resolvedDir === 'rtl' ? line.totalWidth / 2 : -line.totalWidth / 2;

    const positionedWords = line.words.map((item) => {
      const { token, width: wordWidth } = item;
      const wordCenterX =
        resolvedDir === 'rtl'
          ? cursorX - wordWidth / 2
          : cursorX + wordWidth / 2;

      if (resolvedDir === 'rtl') {
        cursorX -= wordWidth + wordGap;
      } else {
        cursorX += wordWidth + wordGap;
      }

      const isActive =
        currentTime >= token.start && currentTime <= token.end;
      const isSpoken = currentTime > token.end;
      const wordDuration = Math.max(0.05, token.end - token.start);
      const wordProgress = isActive
        ? Math.max(0, Math.min(1, (currentTime - token.start) / wordDuration))
        : isSpoken
          ? 1
          : 0;

      const popFactor =
        isActive && style.popScale !== 1
          ? 1 + (style.popScale - 1) * easeOutBackClamp(wordProgress)
          : 1;

      const baseAlpha =
        !isActive && !isSpoken
          ? Math.max(0.15, Math.min(1, style.upcomingOpacity))
          : 1;

      return {
        item,
        wordCenterX,
        isActive,
        isSpoken,
        wordProgress,
        popFactor,
        baseAlpha,
      };
    });

    // Pass 1: draw active highlight pill(s) underneath all word glyphs so pills never overlap adjacent letters
    if (style.activePillEnabled) {
      const effectivePillPadY = pillPadY + strokeLineWidth * 0.25;
      const minInkHeight = fontSize * 0.72;

      for (const pw of positionedWords) {
        if (!pw.isActive) continue;
        const { item, wordCenterX, popFactor } = pw;
        const pillW = item.width + pillPadX * 2;

        const topExtent = Math.max(lineMetrics.ascent, item.ascent);
        const bottomExtent = Math.max(lineMetrics.descent, item.descent);
        const extraInk = Math.max(0, minInkHeight - (topExtent + bottomExtent)) / 2;
        const pillTop = -(topExtent + extraInk) - effectivePillPadY;
        const pillH =
          topExtent + bottomExtent + extraInk * 2 + effectivePillPadY * 2;

        ctx.save();
        ctx.translate(wordCenterX, lineY);
        if (popFactor !== 1) {
          ctx.scale(popFactor, popFactor);
        }
        ctx.fillStyle = style.activePillColor;
        if (style.shadowEnabled) {
          ctx.shadowColor = 'rgba(0, 0, 0, 0.35)';
          ctx.shadowBlur = 10 * scale;
          ctx.shadowOffsetY = 3 * scale;
        }
        drawRoundedRectPath(
          ctx,
          -pillW / 2,
          pillTop,
          pillW,
          pillH,
          style.activePillRadius * scale,
        );
        ctx.fill();
        ctx.restore();
      }
    }

    // Pass 2: draw non-active words first, then active word(s) on top
    const orderedWords = [
      ...positionedWords.filter((pw) => !pw.isActive),
      ...positionedWords.filter((pw) => pw.isActive),
    ];

    for (const pw of orderedWords) {
      const {
        item,
        wordCenterX,
        isActive,
        isSpoken,
        wordProgress,
        popFactor,
        baseAlpha,
      } = pw;
      const { displayText, width: wordWidth } = item;

      ctx.save();
      ctx.translate(wordCenterX, lineY);
      if (popFactor !== 1) {
        ctx.scale(popFactor, popFactor);
      }

      const drawTextGlyph = (
        fillColor: string,
        alpha: number,
        glowOverride?: { color: string; blur: number },
      ) => {
        ctx.save();
        ctx.globalAlpha = alpha;
        ctx.font = `${style.fontWeight} ${fontSize}px ${fontFamilyCss}`;
        ctx.direction = resolvedDir;
        ctx.textAlign = 'center';
        ctx.textBaseline = 'middle';

        if (glowOverride) {
          ctx.shadowColor = glowOverride.color;
          ctx.shadowBlur = glowOverride.blur;
          ctx.shadowOffsetX = 0;
          ctx.shadowOffsetY = 0;
        } else if (style.shadowEnabled && style.shadowBlur > 0) {
          ctx.shadowColor = style.shadowColor;
          ctx.shadowBlur = style.shadowBlur * scale;
          ctx.shadowOffsetX = 0;
          ctx.shadowOffsetY = 2 * scale;
        }

        if (strokeLineWidth > 0) {
          ctx.lineJoin = 'round';
          ctx.miterLimit = 2;
          ctx.lineWidth = strokeLineWidth;
          ctx.strokeStyle = style.strokeColor;
          ctx.strokeText(displayText, 0, 0);
          // Prevent double shadow muddying the fill unless neon glow is active
          if (!glowOverride) {
            ctx.shadowColor = 'transparent';
            ctx.shadowBlur = 0;
          }
        }

        ctx.fillStyle = fillColor;
        ctx.fillText(displayText, 0, 0);
        ctx.restore();
      };

      if (style.presetId === 'karaoke-sweep') {
        if (isActive) {
          // Base un-swept glyph
          drawTextGlyph(
            style.textColor,
            Math.max(0.25, Math.min(1, style.upcomingOpacity)),
          );

          // Progressive swept highlight (RTL right-to-left, LTR left-to-right)
          const pad = Math.max(strokeLineWidth, 6 * scale);
          const sweepSpan = wordWidth + pad * 2;
          const sweptWidth = sweepSpan * wordProgress;
          const clipX =
            resolvedDir === 'rtl'
              ? wordWidth / 2 + pad - sweptWidth
              : -wordWidth / 2 - pad;

          ctx.save();
          ctx.beginPath();
          ctx.rect(clipX, -lineHeightPx, sweptWidth, lineHeightPx * 2);
          ctx.clip();
          drawTextGlyph(style.activeWordColor, 1);
          ctx.restore();
        } else if (isSpoken) {
          drawTextGlyph(style.activeWordColor, 1);
        } else {
          drawTextGlyph(style.textColor, baseAlpha);
        }
      } else if (style.presetId === 'neon-glow' && isActive) {
        // Multi-pass luminous neon glow on active word
        const glowBlur = Math.max(18, style.shadowBlur) * scale;
        drawTextGlyph(style.activeWordColor, 1, {
          color: style.activeWordColor,
          blur: glowBlur,
        });
        drawTextGlyph('#FFFFFF', 0.45, {
          color: style.activeWordColor,
          blur: glowBlur * 0.45,
        });
      } else {
        const fillColor = isActive ? style.activeWordColor : style.textColor;
        drawTextGlyph(fillColor, baseAlpha);
      }

      ctx.restore();
    }
  }

  ctx.restore();
  ctx.restore();

  if (options?.showSnapGuides) {
    drawSnapGuides(ctx, width, height, options.showSnapGuides);
  }

  return { bounds };
}
