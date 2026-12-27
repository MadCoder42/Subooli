import React, { useEffect, useRef, useState, useCallback, memo } from 'react';
import {
  Play,
  Pause,
  Volume2,
  VolumeX,
  Upload,
  Shield,
  Film,
  Move,
  Maximize2,
  Minimize2,
  Undo2,
  Redo2,
} from 'lucide-react';
import { useI18n } from '../i18n/LanguageContext';
import type {
  AspectRatioMode,
  SubtitleCue,
  SubtitleStyle,
  VideoFitMode,
} from '../types/subtitle';
import {
  renderSubtitleOverlay,
  renderVideoFrame,
} from '../engine/subtitleRenderer';

interface VideoStageProps {
  videoUrl: string | null;
  videoFileName: string | null;
  cues: SubtitleCue[];
  style: SubtitleStyle;
  aspectRatio: AspectRatioMode;
  fitMode: VideoFitMode;
  showSafeZone: boolean;
  duration: number;
  isPlaying: boolean;
  expandedOnMobile?: boolean;
  liveTimeRef: React.MutableRefObject<number>;
  seekTrigger: { time: number; seq: number } | null;
  onVideoUpload: (file: File) => void;
  onVideoMetadata: (meta: {
    duration: number;
    width: number;
    height: number;
  }) => void;
  onTimeUpdate: (time: number) => void;
  onPlayingChange: (playing: boolean) => void;
  onFitModeChange: (mode: VideoFitMode) => void;
  onToggleSafeZone: () => void;
  onPositionChange: (posX: number, posY: number) => void;
  canUndo: boolean;
  canRedo: boolean;
  onUndo: () => void;
  onRedo: () => void;
}

const SPEED_OPTIONS = [0.75, 1, 1.25, 1.5];
const BLUR_FPS_INTERVAL_MS = 125; // ~8fps for low-res GPU-blurred backdrop
const TIME_NOTIFY_INTERVAL_MS = 250; // throttled React sync (~4Hz max + on cue change)
const FULLSCREEN_AUTOHIDE_MS = 3000;

function formatTimecode(sec: number): string {
  const safe = Math.max(0, Number.isFinite(sec) ? sec : 0);
  const mins = Math.floor(safe / 60);
  const secs = Math.floor(safe % 60);
  const tenths = Math.floor((safe - Math.floor(safe)) * 10);
  return `${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}.${tenths}`;
}

function findActiveCueId(cues: SubtitleCue[], time: number): string | null {
  for (let i = 0; i < cues.length; i++) {
    const c = cues[i];
    if (time >= c.start && time <= c.end) return c.id;
  }
  return null;
}

function drawCoverVideoToBlurCanvas(
  ctx: CanvasRenderingContext2D,
  video: HTMLVideoElement,
  targetW: number,
  targetH: number
) {
  const vw = video.videoWidth;
  const vh = video.videoHeight;
  if (!vw || !vh) return;
  const srcRatio = vw / vh;
  const dstRatio = targetW / targetH;
  let sx = 0;
  let sy = 0;
  let sw = vw;
  let sh = vh;
  if (srcRatio > dstRatio) {
    sw = vh * dstRatio;
    sx = (vw - sw) * 0.5;
  } else {
    sh = vw / dstRatio;
    sy = (vh - sh) * 0.5;
  }
  ctx.drawImage(video, sx, sy, sw, sh, 0, 0, targetW, targetH);
}

const VideoStageInner: React.FC<VideoStageProps> = ({
  videoUrl,
  videoFileName,
  cues,
  style,
  aspectRatio,
  fitMode,
  showSafeZone,
  duration,
  isPlaying,
  expandedOnMobile = false,
  liveTimeRef,
  seekTrigger,
  onVideoUpload,
  onVideoMetadata,
  onTimeUpdate,
  onPlayingChange,
  onFitModeChange,
  onToggleSafeZone,
  onPositionChange,
  canUndo,
  canRedo,
  onUndo,
  onRedo,
}) => {
  const { lang } = useI18n();
  const isFa = lang === 'fa';

  const fullscreenContainerRef = useRef<HTMLDivElement | null>(null);
  const stageAreaRef = useRef<HTMLDivElement | null>(null);
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const blurCanvasRef = useRef<HTMLCanvasElement | null>(null);
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const fileInputRef = useRef<HTMLInputElement | null>(null);

  // Direct DOM refs for zero-React-rerender playback bar updates
  const timecodeCurrentRef = useRef<HTMLSpanElement | null>(null);
  const scrubberInputRef = useRef<HTMLInputElement | null>(null);
  const scrubberProgressRef = useRef<HTMLSpanElement | null>(null);
  const scrubberThumbRef = useRef<HTMLSpanElement | null>(null);
  const isScrubbingRef = useRef(false);

  const [stageSize, setStageSize] = useState<{ w: number; h: number } | null>(
    null
  );
  const [isMuted, setIsMuted] = useState(false);
  const [playbackRate, setPlaybackRate] = useState(1);
  const [isDragOverFile, setIsDragOverFile] = useState(false);
  const [isDraggingSub, setIsDraggingSub] = useState(false);
  const [isHoveringSub, setIsHoveringSub] = useState(false);
  const [snapGuides, setSnapGuides] = useState<{
    centerX: boolean;
    centerY: boolean;
  }>({ centerX: false, centerY: false });

  // Clean Fullscreen Preview Mode state
  const [isFullscreen, setIsFullscreen] = useState(false);
  const [fsControlsVisible, setFsControlsVisible] = useState(true);
  const isNativeFullscreenRef = useRef(false);
  const fsHideTimerRef = useRef<number | null>(null);

  const clearFsHideTimer = useCallback(() => {
    if (fsHideTimerRef.current !== null) {
      window.clearTimeout(fsHideTimerRef.current);
      fsHideTimerRef.current = null;
    }
  }, []);

  const scheduleFsAutoHide = useCallback(() => {
    clearFsHideTimer();
    if (isFullscreen && isPlaying && fsControlsVisible) {
      fsHideTimerRef.current = window.setTimeout(() => {
        setFsControlsVisible(false);
      }, FULLSCREEN_AUTOHIDE_MS);
    }
  }, [clearFsHideTimer, isFullscreen, isPlaying, fsControlsVisible]);

  // Keep controls visible when paused in fullscreen; auto-hide after 3s while playing
  useEffect(() => {
    if (!isFullscreen) {
      clearFsHideTimer();
      setFsControlsVisible(true);
      return;
    }
    if (!isPlaying) {
      clearFsHideTimer();
      setFsControlsVisible(true);
      return;
    }
    scheduleFsAutoHide();
    return clearFsHideTimer;
  }, [isFullscreen, isPlaying, fsControlsVisible, scheduleFsAutoHide, clearFsHideTimer]);

  const enterFullscreen = useCallback(() => {
    setIsFullscreen(true);
    setFsControlsVisible(true);
    const target = fullscreenContainerRef.current;
    if (target && typeof target.requestFullscreen === 'function') {
      try {
        const res = target.requestFullscreen();
        if (res && typeof res.catch === 'function') {
          res.catch(() => {
            // Automatic fallback to full-viewport cinema overlay (fixed inset-0 z-50 bg-black)
            isNativeFullscreenRef.current = false;
          });
        }
      } catch {
        isNativeFullscreenRef.current = false;
      }
    }
  }, []);

  const exitFullscreen = useCallback(() => {
    clearFsHideTimer();
    if (
      typeof document !== 'undefined' &&
      document.fullscreenElement &&
      typeof document.exitFullscreen === 'function'
    ) {
      document.exitFullscreen().catch(() => {
        // ignore
      });
    }
    isNativeFullscreenRef.current = false;
    setIsFullscreen(false);
    setFsControlsVisible(true);
  }, [clearFsHideTimer]);

  const toggleFullscreen = useCallback(() => {
    if (isFullscreen) {
      exitFullscreen();
    } else {
      enterFullscreen();
    }
  }, [isFullscreen, enterFullscreen, exitFullscreen]);

  // Sync with browser native fullscreenchange & Escape key in fallback overlay mode
  useEffect(() => {
    const onFullscreenChange = () => {
      const target = fullscreenContainerRef.current;
      if (document.fullscreenElement && document.fullscreenElement === target) {
        isNativeFullscreenRef.current = true;
        setIsFullscreen(true);
      } else if (isNativeFullscreenRef.current) {
        isNativeFullscreenRef.current = false;
        setIsFullscreen(false);
        setFsControlsVisible(true);
      }
    };

    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape' && isFullscreen && !document.fullscreenElement) {
        e.preventDefault();
        exitFullscreen();
      }
    };

    document.addEventListener('fullscreenchange', onFullscreenChange);
    window.addEventListener('keydown', onKeyDown);
    return () => {
      document.removeEventListener('fullscreenchange', onFullscreenChange);
      window.removeEventListener('keydown', onKeyDown);
    };
  }, [isFullscreen, exitFullscreen]);

  // Measure available stage area cleanly via ResizeObserver so video + blur + subtitle canvas align 1:1
  useEffect(() => {
    const el = stageAreaRef.current;
    if (!el) return;

    const measure = () => {
      const cs = getComputedStyle(el);
      const padX =
        (parseFloat(cs.paddingLeft) || 0) + (parseFloat(cs.paddingRight) || 0);
      const padY =
        (parseFloat(cs.paddingTop) || 0) + (parseFloat(cs.paddingBottom) || 0);
      const availW = Math.max(64, el.clientWidth - padX);
      const availH = Math.max(64, el.clientHeight - padY);
      setStageSize((prev) =>
        prev &&
        Math.abs(prev.w - availW) < 1 &&
        Math.abs(prev.h - availH) < 1
          ? prev
          : { w: availW, h: availH }
      );
    };

    measure();
    if (typeof ResizeObserver === 'undefined') {
      window.addEventListener('resize', measure);
      return () => window.removeEventListener('resize', measure);
    }

    const observer = new ResizeObserver(measure);
    observer.observe(el);
    return () => observer.disconnect();
  }, [isFullscreen]);

  // Compute exact pixel frame size preserving 9:16 or 16:9 inside stageArea
  const targetRatio = aspectRatio === '9:16' ? 9 / 16 : 16 / 9;
  let frameStyle: React.CSSProperties;
  if (stageSize) {
    let fw: number;
    let fh: number;
    if (stageSize.w / stageSize.h > targetRatio) {
      fh = stageSize.h;
      fw = fh * targetRatio;
    } else {
      fw = stageSize.w;
      fh = fw / targetRatio;
    }
    frameStyle = {
      width: `${Math.floor(fw)}px`,
      height: `${Math.floor(fh)}px`,
    };
  } else {
    frameStyle = {
      aspectRatio: aspectRatio === '9:16' ? '9 / 16' : '16 / 9',
      height: aspectRatio === '9:16' ? '100%' : 'auto',
      width: aspectRatio === '16:9' ? '100%' : 'auto',
    };
  }

  // Canvas logical preview dimensions
  const canvasWidth = aspectRatio === '9:16' ? 720 : 1280;
  const canvasHeight = aspectRatio === '9:16' ? 1280 : 720;
  const blurWidth = aspectRatio === '9:16' ? 96 : 160;
  const blurHeight = aspectRatio === '9:16' ? 170 : 90;

  // Track latest props inside rAF without restarting loop needlessly
  const stateRef = useRef({
    cues,
    style,
    aspectRatio,
    fitMode,
    showSafeZone,
    snapGuides,
    isPlaying,
    isFullscreen,
    duration,
    playbackRate,
    hasVideo: Boolean(videoUrl),
    onTimeUpdate,
  });
  stateRef.current = {
    cues,
    style,
    aspectRatio,
    fitMode,
    showSafeZone,
    snapGuides,
    isPlaying,
    isFullscreen,
    duration,
    playbackRate,
    hasVideo: Boolean(videoUrl),
    onTimeUpdate,
  };

  const boundsRef = useRef<{
    x: number;
    y: number;
    width: number;
    height: number;
  } | null>(null);
  const dragCandidateRef = useRef<{
    pointerId: number;
    startClientX: number;
    startClientY: number;
    dx: number;
    dy: number;
    active: boolean;
  } | null>(null);

  const demoTimeRef = useRef(liveTimeRef.current || 0);
  const lastFrameTsRef = useRef<number | null>(null);
  const forceRedrawRef = useRef(true);
  const forceBlurRedrawRef = useRef(true);

  const updatePlaybackBarDom = useCallback(
    (time: number, effDur: number) => {
      const clamped = Math.max(0, Math.min(time, effDur));
      const pct = effDur > 0 ? Math.min(100, (clamped / effDur) * 100) : 0;

      if (timecodeCurrentRef.current) {
        const formatted = formatTimecode(clamped);
        if (timecodeCurrentRef.current.textContent !== formatted) {
          timecodeCurrentRef.current.textContent = formatted;
        }
      }
      if (scrubberProgressRef.current) {
        scrubberProgressRef.current.style.width = `${pct}%`;
      }
      if (scrubberThumbRef.current) {
        scrubberThumbRef.current.style.left = `${pct}%`;
      }
      if (scrubberInputRef.current && !isScrubbingRef.current) {
        scrubberInputRef.current.value = String(clamped);
      }
    },
    []
  );

  // Force redraw whenever font loading finishes or key display props change
  useEffect(() => {
    forceRedrawRef.current = true;
    forceBlurRedrawRef.current = true;
  }, [
    cues,
    style,
    aspectRatio,
    fitMode,
    showSafeZone,
    snapGuides,
    videoUrl,
    isFullscreen,
  ]);

  useEffect(() => {
    if (typeof document === 'undefined' || !document.fonts) return;
    const onFontsLoaded = () => {
      forceRedrawRef.current = true;
    };
    document.fonts.ready.then(onFontsLoaded);
    document.fonts.addEventListener?.('loadingdone', onFontsLoaded);
    return () => {
      document.fonts.removeEventListener?.('loadingdone', onFontsLoaded);
    };
  }, []);

  // Handle explicit external seeks (from editor word click, keyboard shortcuts, AI generation)
  useEffect(() => {
    if (!seekTrigger) return;
    const effDur =
      videoRef.current && videoUrl && videoRef.current.duration
        ? videoRef.current.duration
        : duration > 0
          ? duration
          : 8;
    const target = Math.max(0, Math.min(seekTrigger.time, effDur));
    if (videoRef.current && videoUrl) {
      videoRef.current.currentTime = target;
    } else {
      demoTimeRef.current = target;
    }
    liveTimeRef.current = target;
    forceRedrawRef.current = true;
    forceBlurRedrawRef.current = true;
    updatePlaybackBarDom(target, effDur);
  }, [seekTrigger, videoUrl, duration, liveTimeRef, updatePlaybackBarDom]);

  // Sync play/pause to native GPU video element (and notify current time immediately on pause)
  useEffect(() => {
    const vid = videoRef.current;
    if (vid && videoUrl) {
      if (isPlaying) {
        vid.play().catch(() => {
          onPlayingChange(false);
        });
      } else {
        vid.pause();
        const t = vid.currentTime;
        liveTimeRef.current = t;
        onTimeUpdate(t);
      }
    } else if (!isPlaying) {
      onTimeUpdate(demoTimeRef.current);
    }
  }, [isPlaying, videoUrl, onPlayingChange, onTimeUpdate, liveTimeRef]);

  // Sync mute & playback speed
  useEffect(() => {
    const vid = videoRef.current;
    if (!vid) return;
    vid.muted = isMuted;
    vid.playbackRate = playbackRate;
  }, [isMuted, playbackRate, videoUrl]);

  // Main lightweight rAF loop
  useEffect(() => {
    let rafId = 0;

    let lastSubDraw = {
      t: -1,
      activeCueId: null as string | null,
      cues: null as SubtitleCue[] | null,
      style: null as SubtitleStyle | null,
      showSafeZone: false,
      snapX: false,
      snapY: false,
      aspectRatio: '9:16' as AspectRatioMode,
      hasVideo: false,
      w: 0,
      h: 0,
    };

    let lastBlurDrawTs = -Infinity;
    let lastBlurVideoTime = -1;
    let lastNotifyTs = -Infinity;
    let lastNotifyCueId: string | null = '__init__';

    const renderLoop = (ts: number) => {
      const canvas = canvasRef.current;
      const vid = videoRef.current;
      const s = stateRef.current;
      const effDur = s.duration > 0 ? s.duration : 8;

      let t = liveTimeRef.current;

      if (s.hasVideo && vid) {
        t = vid.currentTime;
      } else {
        if (s.isPlaying) {
          if (lastFrameTsRef.current !== null) {
            const dt = Math.min(0.1, (ts - lastFrameTsRef.current) / 1000);
            demoTimeRef.current =
              (demoTimeRef.current + dt * s.playbackRate) % effDur;
          }
          lastFrameTsRef.current = ts;
          t = demoTimeRef.current;
        } else {
          lastFrameTsRef.current = null;
          t = demoTimeRef.current;
        }
      }

      liveTimeRef.current = t;

      // 1. Update playback bar directly in DOM (zero React re-renders)
      updatePlaybackBarDom(t, effDur);

      // 2. Throttled App time sync (only on active cue change or every 250ms while playing)
      const activeCueId = findActiveCueId(s.cues, t);
      if (
        activeCueId !== lastNotifyCueId ||
        (s.isPlaying && ts - lastNotifyTs >= TIME_NOTIFY_INTERVAL_MS)
      ) {
        lastNotifyCueId = activeCueId;
        lastNotifyTs = ts;
        s.onTimeUpdate(t);
      }

      // 3. Low-res GPU-blurred backdrop canvas (~8fps, tiny 96x170 / 160x90)
      if (s.hasVideo && s.fitMode === 'blur' && vid && vid.readyState >= 2) {
        const blurCanvas = blurCanvasRef.current;
        const needsBlurDraw =
          forceBlurRedrawRef.current ||
          (s.isPlaying && ts - lastBlurDrawTs >= BLUR_FPS_INTERVAL_MS) ||
          (!s.isPlaying && Math.abs(t - lastBlurVideoTime) > 0.015);
        if (blurCanvas && needsBlurDraw) {
          const bCtx = blurCanvas.getContext('2d', { alpha: false });
          if (bCtx) {
            drawCoverVideoToBlurCanvas(
              bCtx,
              vid,
              blurCanvas.width,
              blurCanvas.height
            );
            lastBlurDrawTs = ts;
            lastBlurVideoTime = t;
            forceBlurRedrawRef.current = false;
          }
        }
      }

      // 4. Dirty-checked transparent subtitle overlay canvas
      if (canvas) {
        const effectiveSafeZone = s.isFullscreen ? false : s.showSafeZone;
        const snapX = s.isFullscreen ? false : Boolean(s.snapGuides.centerX);
        const snapY = s.isFullscreen ? false : Boolean(s.snapGuides.centerY);
        const propsChanged =
          forceRedrawRef.current ||
          lastSubDraw.cues !== s.cues ||
          lastSubDraw.style !== s.style ||
          lastSubDraw.showSafeZone !== effectiveSafeZone ||
          lastSubDraw.snapX !== snapX ||
          lastSubDraw.snapY !== snapY ||
          lastSubDraw.aspectRatio !== s.aspectRatio ||
          lastSubDraw.hasVideo !== s.hasVideo ||
          lastSubDraw.w !== canvas.width ||
          lastSubDraw.h !== canvas.height;

        const timeChanged = Math.abs(t - lastSubDraw.t) >= 0.002;
        const cueActivityChanged = activeCueId !== lastSubDraw.activeCueId;
        const needsSubtitleDraw =
          propsChanged ||
          cueActivityChanged ||
          (timeChanged && activeCueId !== null);

        if (needsSubtitleDraw) {
          const ctx = canvas.getContext('2d');
          if (ctx) {
            if (s.hasVideo) {
              ctx.clearRect(0, 0, canvas.width, canvas.height);
            } else {
              renderVideoFrame(ctx, null, canvas.width, canvas.height, s.fitMode);
            }

            const result = renderSubtitleOverlay(
              ctx,
              s.cues,
              t,
              s.style,
              canvas.width,
              canvas.height,
              {
                showSafeZone: effectiveSafeZone,
                aspectRatio: s.aspectRatio,
                showSnapGuides: s.isFullscreen
                  ? { centerX: false, centerY: false }
                  : s.snapGuides,
              }
            );
            boundsRef.current = result.bounds;

            lastSubDraw = {
              t,
              activeCueId,
              cues: s.cues,
              style: s.style,
              showSafeZone: effectiveSafeZone,
              snapX,
              snapY,
              aspectRatio: s.aspectRatio,
              hasVideo: s.hasVideo,
              w: canvas.width,
              h: canvas.height,
            };
            forceRedrawRef.current = false;
          }
        }
      }

      rafId = requestAnimationFrame(renderLoop);
    };

    rafId = requestAnimationFrame(renderLoop);
    return () => cancelAnimationFrame(rafId);
  }, [liveTimeRef, updatePlaybackBarDom]);

  const handleFileSelected = useCallback(
    (file: File | null | undefined) => {
      if (!file) return;
      if (
        !file.type.startsWith('video/') &&
        !file.name.match(/\.(mp4|mov|webm|mkv|m4v)$/i)
      ) {
        return;
      }
      onVideoUpload(file);
    },
    [onVideoUpload]
  );

  // Drag & Drop video file onto stage
  const handleDragOver = (e: React.DragEvent) => {
    if (isFullscreen) return;
    e.preventDefault();
    e.stopPropagation();
    if (!isDragOverFile) setIsDragOverFile(true);
  };

  const handleDragLeave = (e: React.DragEvent) => {
    if (isFullscreen) return;
    e.preventDefault();
    e.stopPropagation();
    setIsDragOverFile(false);
  };

  const handleDrop = (e: React.DragEvent) => {
    if (isFullscreen) return;
    e.preventDefault();
    e.stopPropagation();
    setIsDragOverFile(false);
    const file = e.dataTransfer.files?.[0];
    handleFileSelected(file);
  };

  // Direct Drag Positioning on Canvas (strictly when pressing & dragging >= 6px on subtitle bounds)
  const getNormalizedCoords = (e: React.PointerEvent<HTMLCanvasElement>) => {
    const canvas = canvasRef.current;
    if (!canvas) return null;
    const rect = canvas.getBoundingClientRect();
    if (rect.width === 0 || rect.height === 0) return null;
    const nx = (e.clientX - rect.left) / rect.width;
    const ny = (e.clientY - rect.top) / rect.height;
    return { nx, ny };
  };

  const isPointerOverSubtitle = (clientX: number, clientY: number): boolean => {
    const canvas = canvasRef.current;
    const bounds = boundsRef.current;
    if (!canvas || !bounds) return false;
    const rect = canvas.getBoundingClientRect();
    if (rect.width <= 0 || rect.height <= 0) return false;

    const scaleX = rect.width / canvasWidth;
    const scaleY = rect.height / canvasHeight;
    const px = clientX - rect.left;
    const py = clientY - rect.top;
    const padPx = 12;

    return (
      px >= bounds.x * scaleX - padPx &&
      px <= (bounds.x + bounds.width) * scaleX + padPx &&
      py >= bounds.y * scaleY - padPx &&
      py <= (bounds.y + bounds.height) * scaleY + padPx
    );
  };

  const handleCanvasPointerDown = (
    e: React.PointerEvent<HTMLCanvasElement>
  ) => {
    if (isFullscreen) return;
    if (!isPointerOverSubtitle(e.clientX, e.clientY)) return;

    const coords = getNormalizedCoords(e);
    if (!coords) return;

    dragCandidateRef.current = {
      pointerId: e.pointerId,
      startClientX: e.clientX,
      startClientY: e.clientY,
      dx: coords.nx - style.posX,
      dy: coords.ny - style.posY,
      active: false,
    };

    try {
      e.currentTarget.setPointerCapture(e.pointerId);
    } catch {
      // ignore synthetic events
    }
  };

  const handleCanvasPointerMove = (
    e: React.PointerEvent<HTMLCanvasElement>
  ) => {
    if (isFullscreen) return;

    const drag = dragCandidateRef.current;
    if (!drag) {
      const over = isPointerOverSubtitle(e.clientX, e.clientY);
      setIsHoveringSub((prev) => (prev === over ? prev : over));
      return;
    }

    if (!drag.active) {
      const dist = Math.hypot(
        e.clientX - drag.startClientX,
        e.clientY - drag.startClientY
      );
      if (dist < 6) return;
      drag.active = true;
      setIsDraggingSub(true);
    }

    const coords = getNormalizedCoords(e);
    if (!coords) return;

    let nextX = Math.max(0.1, Math.min(0.9, coords.nx - drag.dx));
    let nextY = Math.max(0.08, Math.min(0.92, coords.ny - drag.dy));

    const snapX = Math.abs(nextX - 0.5) < 0.022;
    const snapY = Math.abs(nextY - 0.5) < 0.022;

    if (snapX) nextX = 0.5;
    if (snapY) nextY = 0.5;

    setSnapGuides({ centerX: snapX, centerY: snapY });
    onPositionChange(Number(nextX.toFixed(3)), Number(nextY.toFixed(3)));
  };

  const handleCanvasPointerUp = (e: React.PointerEvent<HTMLCanvasElement>) => {
    const drag = dragCandidateRef.current;
    dragCandidateRef.current = null;
    if (drag?.active || isDraggingSub) {
      setIsDraggingSub(false);
      setSnapGuides({ centerX: false, centerY: false });
    }
    try {
      if (e.currentTarget.hasPointerCapture(e.pointerId)) {
        e.currentTarget.releasePointerCapture(e.pointerId);
      }
    } catch {
      // ignore
    }
  };

  const handleCanvasPointerLeave = () => {
    if (!dragCandidateRef.current) {
      setIsHoveringSub(false);
    }
  };

  const handleScrub = (value: number) => {
    const effDur = duration > 0 ? duration : 8;
    const target = Math.max(0, Math.min(value, effDur));
    if (videoRef.current && videoUrl) {
      videoRef.current.currentTime = target;
    } else {
      demoTimeRef.current = target;
    }
    liveTimeRef.current = target;
    forceRedrawRef.current = true;
    forceBlurRedrawRef.current = true;
    updatePlaybackBarDom(target, effDur);
    onTimeUpdate(target);
    if (isFullscreen) scheduleFsAutoHide();
  };

  const cyclePlaybackRate = () => {
    const idx = SPEED_OPTIONS.indexOf(playbackRate);
    const next = SPEED_OPTIONS[(idx + 1) % SPEED_OPTIONS.length];
    setPlaybackRate(next);
    if (isFullscreen) scheduleFsAutoHide();
  };

  const handleFullscreenStageClick = () => {
    if (!isFullscreen) return;
    setFsControlsVisible((visible) => !visible);
  };

  const effectiveDuration = duration > 0 ? duration : 8;

  return (
    <section
      onDragOver={handleDragOver}
      onDragLeave={handleDragLeave}
      onDrop={handleDrop}
      data-video-stage="true"
      className={`relative flex flex-col bg-[var(--bg-canvas)] ${
        expandedOnMobile
          ? 'flex-1 min-h-0'
          : 'h-[44dvh] min-h-[260px] max-h-[420px] shrink-0'
      } lg:h-full lg:max-h-none lg:flex-1 lg:min-h-0 min-w-0 overflow-hidden select-none`}
    >
      {/* Hidden file picker */}
      <input
        ref={fileInputRef}
        type="file"
        accept="video/*,.mp4,.mov,.webm,.mkv"
        className="hidden"
        onChange={(e) => {
          handleFileSelected(e.target.files?.[0]);
          e.target.value = '';
        }}
      />

      {/* Top Slim Stage Toolbar (excluded from fullscreen container) */}
      <div className="shrink-0 h-11 px-2.5 sm:px-3 lg:px-5 flex items-center justify-between gap-1.5 sm:gap-2 border-b border-[var(--border-subtle)] bg-[var(--bg-canvas)]/90">
        <div className="flex items-center gap-2 min-w-0">
          <button
            type="button"
            onClick={() => fileInputRef.current?.click()}
            className="h-7 px-2 sm:px-2.5 rounded-md flex items-center gap-1.5 text-xs font-medium bg-[var(--bg-elevated)] hover:bg-[var(--bg-hover)] text-[var(--text-primary)] border border-[var(--border-subtle)] cursor-pointer transition-[background-color,border-color] duration-150 shrink-0"
          >
            {videoUrl ? (
              <Film className="w-3.5 h-3.5 text-[var(--accent)]" />
            ) : (
              <Upload className="w-3.5 h-3.5 text-[var(--accent)]" />
            )}
            <span>
              {videoUrl
                ? isFa
                  ? 'تغییر ویدیو'
                  : 'Change Video'
                : isFa
                  ? 'آپلود ویدیو'
                  : 'Upload Video'}
            </span>
          </button>

          {videoFileName && (
            <span className="hidden sm:inline-block text-xs text-[var(--text-muted)] truncate max-w-[180px]">
              {videoFileName}
            </span>
          )}
        </div>

        <div className="flex items-center gap-1 sm:gap-1.5 shrink-0">
          {/* Connected Undo / Redo Control Group */}
          <div
            role="group"
            aria-label={isFa ? 'بازگردانی و انجام مجدد' : 'Undo and Redo'}
            dir="ltr"
            className="inline-flex items-center bg-[var(--bg-elevated)] rounded-md border border-[var(--border-subtle)] overflow-hidden shrink-0"
          >
            <button
              type="button"
              onClick={onUndo}
              disabled={!canUndo}
              title={isFa ? 'بازگردانی (Ctrl+Z)' : 'Undo (Ctrl+Z)'}
              aria-label={isFa ? 'بازگردانی (Ctrl+Z)' : 'Undo (Ctrl+Z)'}
              className="w-7 h-7 flex items-center justify-center text-[var(--text-secondary)] hover:text-[var(--text-primary)] hover:bg-[var(--bg-hover)] disabled:opacity-35 disabled:cursor-not-allowed disabled:hover:bg-transparent disabled:hover:text-[var(--text-secondary)] cursor-pointer transition-[background-color,color,opacity] duration-150"
            >
              <Undo2 className="w-3.5 h-3.5" />
            </button>
            <span
              className="w-px h-3.5 bg-[var(--border-subtle)] shrink-0"
              aria-hidden="true"
            />
            <button
              type="button"
              onClick={onRedo}
              disabled={!canRedo}
              title={isFa ? 'انجام مجدد (Ctrl+Shift+Z)' : 'Redo (Ctrl+Shift+Z)'}
              aria-label={
                isFa ? 'انجام مجدد (Ctrl+Shift+Z)' : 'Redo (Ctrl+Shift+Z)'
              }
              className="w-7 h-7 flex items-center justify-center text-[var(--text-secondary)] hover:text-[var(--text-primary)] hover:bg-[var(--bg-hover)] disabled:opacity-35 disabled:cursor-not-allowed disabled:hover:bg-transparent disabled:hover:text-[var(--text-secondary)] cursor-pointer transition-[background-color,color,opacity] duration-150"
            >
              <Redo2 className="w-3.5 h-3.5" />
            </button>
          </div>

          {/* Video Fit Mode Segmented Mini Control */}
          <div
            role="group"
            aria-label={isFa ? 'نحوه نمایش ویدیو' : 'Video fit mode'}
            className="inline-flex items-center bg-[var(--bg-elevated)] p-0.5 rounded-md border border-[var(--border-subtle)]"
          >
            {(
              [
                { id: 'cover', fa: 'پر', en: 'Cover' },
                { id: 'contain', fa: 'کامل', en: 'Fit' },
                { id: 'blur', fa: 'تار', en: 'Blur' },
              ] as const
            ).map((opt) => (
              <button
                key={opt.id}
                type="button"
                onClick={() => onFitModeChange(opt.id)}
                aria-pressed={fitMode === opt.id}
                className={`px-1.5 sm:px-2 py-1 rounded text-xs font-medium cursor-pointer transition-[background-color,color] duration-150 ${
                  fitMode === opt.id
                    ? 'bg-[var(--bg-surface)] text-[var(--text-primary)] shadow-2xs'
                    : 'text-[var(--text-secondary)] hover:text-[var(--text-primary)]'
                }`}
              >
                {isFa ? opt.fa : opt.en}
              </button>
            ))}
          </div>

          {/* Safe-Zone Toggle */}
          <button
            type="button"
            onClick={onToggleSafeZone}
            aria-pressed={showSafeZone}
            title={
              isFa
                ? 'راهنمای ناحیه امن ریلز و تیک‌تاک'
                : 'Toggle Reels / TikTok safe zone'
            }
            className={`h-7 px-2 rounded-md flex items-center gap-1 text-xs font-medium border cursor-pointer transition-[background-color,border-color,color] duration-150 ${
              showSafeZone
                ? 'bg-[var(--accent-soft)] border-[var(--accent)]/40 text-[var(--accent)]'
                : 'bg-[var(--bg-elevated)] hover:bg-[var(--bg-hover)] border-[var(--border-subtle)] text-[var(--text-secondary)] hover:text-[var(--text-primary)]'
            }`}
          >
            <Shield className="w-3.5 h-3.5" />
            <span className="hidden md:inline">
              {isFa ? 'ناحیه امن' : 'Safe Zone'}
            </span>
          </button>
        </div>
      </div>

      {/* Dedicated Fullscreen-Capable Player Container (video + subtitles + playback bar only) */}
      <div
        ref={fullscreenContainerRef}
        data-fullscreen={isFullscreen ? 'true' : 'false'}
        className={
          isFullscreen
            ? 'fixed inset-0 z-50 bg-black flex flex-col overflow-hidden select-none'
            : 'relative flex-1 min-h-0 flex flex-col overflow-hidden'
        }
      >
        {/* Main GPU Video + Transparent Subtitle Canvas Stage */}
        <div
          ref={stageAreaRef}
          onClick={handleFullscreenStageClick}
          className={`relative flex-1 min-h-0 flex items-center justify-center overflow-hidden ${
            isFullscreen ? 'p-0 bg-black cursor-pointer' : 'p-2.5 sm:p-4 lg:p-6'
          }`}
        >
          <div
            className={`relative overflow-hidden bg-[#0A0B0E] max-h-full max-w-full ${
              isFullscreen
                ? 'rounded-none border-0 shadow-none'
                : 'rounded-xl border border-[var(--border-strong)] shadow-2xl'
            }`}
            style={frameStyle}
          >
            {/* Layer 1: Low-res GPU-blurred backdrop canvas (only in Blur mode with loaded video) */}
            {videoUrl && fitMode === 'blur' && (
              <canvas
                ref={blurCanvasRef}
                width={blurWidth}
                height={blurHeight}
                aria-hidden="true"
                className="absolute inset-0 w-full h-full pointer-events-none"
                style={{
                  filter: 'blur(20px) brightness(0.55)',
                  transform: 'scale(1.12)',
                }}
              />
            )}

            {/* Layer 2: Native hardware-decoded GPU <video> element */}
            {videoUrl && (
              <video
                ref={videoRef}
                src={videoUrl}
                playsInline
                preload="auto"
                className={`absolute inset-0 w-full h-full pointer-events-none ${
                  fitMode === 'cover'
                    ? 'object-cover'
                    : fitMode === 'blur'
                      ? 'object-contain drop-shadow-[0_12px_28px_rgba(0,0,0,0.55)]'
                      : 'object-contain'
                }`}
                onLoadedMetadata={(e) => {
                  const vid = e.currentTarget;
                  onVideoMetadata({
                    duration: vid.duration || 0,
                    width: vid.videoWidth || 1080,
                    height: vid.videoHeight || 1920,
                  });
                }}
                onLoadedData={() => {
                  forceBlurRedrawRef.current = true;
                  forceRedrawRef.current = true;
                }}
                onSeeked={() => {
                  forceBlurRedrawRef.current = true;
                  forceRedrawRef.current = true;
                }}
                onEnded={() => {
                  onPlayingChange(false);
                  if (videoRef.current) {
                    onTimeUpdate(videoRef.current.currentTime);
                  }
                }}
              />
            )}

            {/* Layer 3: Transparent subtitle-only (or demo backdrop) interactive Canvas */}
            <canvas
              ref={canvasRef}
              width={canvasWidth}
              height={canvasHeight}
              onPointerDown={handleCanvasPointerDown}
              onPointerMove={handleCanvasPointerMove}
              onPointerUp={handleCanvasPointerUp}
              onPointerCancel={handleCanvasPointerUp}
              onPointerLeave={handleCanvasPointerLeave}
              className={`absolute inset-0 w-full h-full z-10 touch-none ${
                isFullscreen
                  ? 'cursor-pointer'
                  : isDraggingSub
                    ? 'cursor-grabbing'
                    : isHoveringSub
                      ? 'cursor-grab'
                      : 'cursor-default'
              }`}
            />

            {/* Subtle Drag Position Hint on Dragging (hidden in fullscreen) */}
            {!isFullscreen && isDraggingSub && (
              <div className="pointer-events-none absolute top-3 inset-x-0 z-20 flex justify-center">
                <div className="px-2.5 py-1 rounded-md bg-black/75 text-white text-xs tabular-nums flex items-center gap-1.5 backdrop-blur-xs">
                  <Move className="w-3 h-3 text-[var(--accent)]" />
                  <span>
                    X {Math.round(style.posX * 100)}% · Y{' '}
                    {Math.round(style.posY * 100)}%
                  </span>
                </div>
              </div>
            )}

            {/* Unobtrusive Upload Prompt Bar when in Demo Preview Mode (hidden in fullscreen & on small mobile) */}
            {!isFullscreen && !videoUrl && (
              <div className="hidden sm:flex absolute top-3 inset-x-3 z-20 items-center justify-center pointer-events-none">
                <button
                  type="button"
                  onClick={() => fileInputRef.current?.click()}
                  className="pointer-events-auto flex items-center gap-2 px-3 py-1.5 rounded-lg bg-black/65 hover:bg-black/80 text-white border border-white/15 backdrop-blur-md text-xs font-medium leading-snug cursor-pointer transition-[background-color,transform] duration-150 active:scale-[0.98]"
                >
                  <Upload className="w-3.5 h-3.5 text-[var(--accent)] shrink-0" />
                  <span>
                    {isFa
                      ? 'ویدیو را بکشید یا برای آپلود کلیک کنید'
                      : 'Drop a video or click to upload'}
                  </span>
                </button>
              </div>
            )}
          </div>

          {/* Full-Stage Drag Overlay (hidden in fullscreen) */}
          {!isFullscreen && isDragOverFile && (
            <div className="absolute inset-3 rounded-2xl border-2 border-dashed border-[var(--accent)] bg-[var(--bg-canvas)]/90 backdrop-blur-xs flex flex-col items-center justify-center gap-2 z-30 pointer-events-none">
              <div className="w-12 h-12 rounded-xl bg-[var(--accent-soft)] flex items-center justify-center text-[var(--accent)]">
                <Upload className="w-6 h-6" />
              </div>
              <p className="text-sm font-semibold text-[var(--text-primary)]">
                {isFa
                  ? 'فایل ویدیو را اینجا رها کنید'
                  : 'Drop your video file here'}
              </p>
              <p className="text-xs text-[var(--text-secondary)]">
                MP4, MOV, WebM
              </p>
            </div>
          )}
        </div>

        {/* Bottom Playback Bar (transforms smoothly into auto-hiding floating cinema bar in Fullscreen) */}
        <div
          data-fs-controls={
            isFullscreen ? (fsControlsVisible ? 'visible' : 'hidden') : 'docked'
          }
          aria-hidden={isFullscreen && !fsControlsVisible ? true : undefined}
          onClick={(e) => {
            e.stopPropagation();
            if (isFullscreen) scheduleFsAutoHide();
          }}
          onPointerMove={() => {
            if (isFullscreen) scheduleFsAutoHide();
          }}
          onPointerDown={(e) => {
            e.stopPropagation();
            if (isFullscreen) scheduleFsAutoHide();
          }}
          className={
            isFullscreen
              ? `absolute bottom-5 left-1/2 -translate-x-1/2 w-[min(640px,calc(100%-2rem))] z-30 px-3.5 py-2.5 rounded-2xl bg-black/75 backdrop-blur-md border border-white/15 shadow-2xl flex items-center gap-2.5 sm:gap-3 transition-[opacity,transform] duration-200 ease-[cubic-bezier(0.22,1,0.36,1)] ${
                  fsControlsVisible
                    ? 'opacity-100 translate-y-0 pointer-events-auto'
                    : 'opacity-0 translate-y-3 pointer-events-none'
                }`
              : 'shrink-0 px-3 lg:px-5 py-2.5 bg-[var(--bg-surface)] border-t border-[var(--border-subtle)] flex items-center gap-2.5 sm:gap-3'
          }
        >
          {/* Play / Pause */}
          <button
            type="button"
            onClick={() => onPlayingChange(!isPlaying)}
            aria-label={
              isPlaying ? (isFa ? 'توقف' : 'Pause') : isFa ? 'پخش' : 'Play'
            }
            className="w-8 h-8 rounded-lg flex items-center justify-center bg-[var(--accent)] hover:bg-[var(--accent-hover)] text-white shrink-0 cursor-pointer transition-[background-color,transform] duration-150 active:scale-95"
          >
            {isPlaying ? (
              <Pause className="w-4 h-4 fill-current" />
            ) : (
              <Play className="w-4 h-4 fill-current translate-x-[0.5px]" />
            )}
          </button>

          {/* Timecode */}
          <div
            dir="ltr"
            className={`text-xs font-medium tabular-nums shrink-0 whitespace-nowrap ${
              isFullscreen ? 'text-white/75' : 'text-[var(--text-secondary)]'
            }`}
          >
            <span
              ref={timecodeCurrentRef}
              className={
                isFullscreen ? 'text-white' : 'text-[var(--text-primary)]'
              }
            >
              {formatTimecode(liveTimeRef.current)}
            </span>
            <span
              className={`mx-1 ${isFullscreen ? 'text-white/45' : 'text-[var(--text-muted)]'}`}
            >
              /
            </span>
            <span>{formatTimecode(effectiveDuration)}</span>
          </div>

          {/* Scrubber with Cue Markers */}
          <div
            className="relative flex-1 min-w-0 h-7 flex items-center"
            dir="ltr"
          >
            <div
              className={`absolute inset-x-0 top-1/2 -translate-y-1/2 h-1.5 rounded-full overflow-hidden pointer-events-none ${
                isFullscreen ? 'bg-white/20' : 'bg-[var(--bg-elevated)]'
              }`}
            >
              {cues.map((cue) => {
                const leftPct = Math.min(
                  100,
                  (cue.start / effectiveDuration) * 100
                );
                const widthPct = Math.max(
                  0.8,
                  Math.min(
                    100 - leftPct,
                    ((cue.end - cue.start) / effectiveDuration) * 100
                  )
                );
                return (
                  <span
                    key={cue.id}
                    className="absolute top-0 bottom-0 bg-[var(--accent)]/40"
                    style={{ left: `${leftPct}%`, width: `${widthPct}%` }}
                  />
                );
              })}
              <span
                ref={scrubberProgressRef}
                className="absolute top-0 bottom-0 left-0 bg-[var(--accent)]"
                style={{
                  width: `${Math.min(100, (liveTimeRef.current / effectiveDuration) * 100)}%`,
                }}
              />
            </div>

            <input
              ref={scrubberInputRef}
              type="range"
              min={0}
              max={effectiveDuration}
              step={0.02}
              defaultValue={Math.min(liveTimeRef.current, effectiveDuration)}
              onPointerDown={() => {
                isScrubbingRef.current = true;
              }}
              onPointerUp={() => {
                isScrubbingRef.current = false;
              }}
              onPointerCancel={() => {
                isScrubbingRef.current = false;
              }}
              onChange={(e) => handleScrub(parseFloat(e.target.value))}
              aria-label={isFa ? 'موقعیت پخش ویدیو' : 'Video playback timeline'}
              className="relative z-10 w-full h-5 opacity-0 cursor-pointer"
            />

            {/* Thumb indicator */}
            <span
              ref={scrubberThumbRef}
              className="pointer-events-none absolute top-1/2 -translate-y-1/2 -translate-x-1/2 w-3.5 h-3.5 rounded-full bg-white border-2 border-[var(--accent)] shadow-sm"
              style={{
                left: `${Math.min(100, (liveTimeRef.current / effectiveDuration) * 100)}%`,
              }}
            />
          </div>

          {/* Playback Speed */}
          <button
            type="button"
            onClick={cyclePlaybackRate}
            title={isFa ? 'سرعت پخش' : 'Playback speed'}
            className={`h-7 px-2 rounded-md text-xs font-semibold tabular-nums border cursor-pointer transition-[background-color,color] duration-150 shrink-0 ${
              isFullscreen
                ? 'bg-white/10 hover:bg-white/20 text-white border-white/15'
                : 'bg-[var(--bg-elevated)] hover:bg-[var(--bg-hover)] text-[var(--text-secondary)] hover:text-[var(--text-primary)] border-[var(--border-subtle)]'
            }`}
          >
            {playbackRate}x
          </button>

          {/* Mute / Unmute */}
          <button
            type="button"
            onClick={() => {
              setIsMuted((m) => !m);
              if (isFullscreen) scheduleFsAutoHide();
            }}
            aria-label={
              isMuted
                ? isFa
                  ? 'وصل صدا'
                  : 'Unmute'
                : isFa
                  ? 'قطع صدا'
                  : 'Mute'
            }
            className={`w-7 h-7 rounded-md flex items-center justify-center border cursor-pointer transition-[background-color,color] duration-150 shrink-0 ${
              isFullscreen
                ? 'bg-white/10 hover:bg-white/20 text-white border-white/15'
                : 'bg-[var(--bg-elevated)] hover:bg-[var(--bg-hover)] text-[var(--text-secondary)] hover:text-[var(--text-primary)] border-[var(--border-subtle)]'
            }`}
          >
            {isMuted ? (
              <VolumeX className="w-3.5 h-3.5 text-[var(--danger)]" />
            ) : (
              <Volume2 className="w-3.5 h-3.5" />
            )}
          </button>

          {/* Fullscreen Toggle / Exit Fullscreen */}
          <button
            type="button"
            onClick={toggleFullscreen}
            title={
              isFullscreen
                ? isFa
                  ? 'خروج از تمام‌صفحه'
                  : 'Exit fullscreen'
                : isFa
                  ? 'پیش‌نمایش تمام‌صفحه'
                  : 'Fullscreen preview'
            }
            aria-label={
              isFullscreen
                ? isFa
                  ? 'خروج از تمام‌صفحه'
                  : 'Exit fullscreen'
                : isFa
                  ? 'پیش‌نمایش تمام‌صفحه'
                  : 'Fullscreen preview'
            }
            className={`w-7 h-7 rounded-md flex items-center justify-center border cursor-pointer transition-[background-color,color] duration-150 shrink-0 ${
              isFullscreen
                ? 'bg-white/10 hover:bg-white/20 text-white border-white/15'
                : 'bg-[var(--bg-elevated)] hover:bg-[var(--bg-hover)] text-[var(--text-secondary)] hover:text-[var(--text-primary)] border-[var(--border-subtle)]'
            }`}
          >
            {isFullscreen ? (
              <Minimize2 className="w-3.5 h-3.5" />
            ) : (
              <Maximize2 className="w-3.5 h-3.5" />
            )}
          </button>
        </div>
      </div>
    </section>
  );
};

export const VideoStage = memo(VideoStageInner);
