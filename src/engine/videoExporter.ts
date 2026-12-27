import {
  ALL_FORMATS,
  BlobSource,
  Input,
  VideoSampleSink,
  type VideoSample,
} from 'mediabunny';
import { ArrayBufferTarget, Muxer } from 'mp4-muxer';
import type {
  AspectRatioMode,
  ExportProgress,
  ExportResolution,
  SubtitleCue,
  SubtitleStyle,
  VideoFitMode,
} from '../types/subtitle';
import {
  getCanvasDimensions,
  renderSubtitleOverlay,
  renderVideoFrame,
} from './subtitleRenderer';

export interface ExportVideoOptions {
  videoFile: File;
  cues: SubtitleCue[];
  style: SubtitleStyle;
  aspectRatio: AspectRatioMode;
  fitMode: VideoFitMode;
  resolution: ExportResolution;
  fps?: number;
  onProgress?: (progress: ExportProgress) => void;
  signal?: AbortSignal;
}

export interface ExportVideoResult {
  blob: Blob;
  extension: 'mp4' | 'webm';
  mimeType: string;
}

const PROGRESS_THROTTLE_MS = 80;

function createAbortError(): Error {
  try {
    return new DOMException('Export cancelled', 'AbortError');
  } catch {
    const err = new Error('Export cancelled');
    err.name = 'AbortError';
    return err;
  }
}

function throwIfAborted(signal?: AbortSignal): void {
  if (signal?.aborted) {
    throw createAbortError();
  }
}

async function waitMs(ms: number): Promise<void> {
  return new Promise((resolve) => window.setTimeout(resolve, ms));
}

function computeBitrate(width: number, height: number): number {
  const pixels = width * height;
  if (pixels >= 1920 * 1000) {
    return 7_000_000;
  }
  if (pixels >= 1280 * 700) {
    return 4_000_000;
  }
  return 2_500_000;
}

type AvcVideoEncoderConfig = VideoEncoderConfig & {
  avc?: { format: 'avc' | 'annexb' };
};

async function findSupportedVideoConfig(
  width: number,
  height: number,
  fps: number,
  bitrate: number,
): Promise<AvcVideoEncoderConfig | null> {
  if (
    typeof VideoEncoder === 'undefined' ||
    typeof VideoFrame === 'undefined'
  ) {
    return null;
  }

  const candidateCodecs = [
    'avc1.64002a',
    'avc1.640028',
    'avc1.4d002a',
    'avc1.4d0028',
    'avc1.420028',
    'avc1.42001f',
  ];

  const accelModes: HardwareAcceleration[] = [
    'prefer-hardware',
    'no-preference',
  ];

  for (const hardwareAcceleration of accelModes) {
    for (const codec of candidateCodecs) {
      const config: AvcVideoEncoderConfig = {
        codec,
        width,
        height,
        bitrate,
        framerate: fps,
        hardwareAcceleration,
        avc: { format: 'avc' },
      };

      try {
        const support = await VideoEncoder.isConfigSupported(config);
        if (support.supported) {
          return (support.config as AvcVideoEncoderConfig | undefined) ?? config;
        }
      } catch {
        // Try next codec profile
      }
    }
  }

  return null;
}

async function decodeVideoAudio(file: File): Promise<AudioBuffer | null> {
  const AudioCtx =
    window.AudioContext ||
    (window as unknown as { webkitAudioContext?: typeof AudioContext })
      .webkitAudioContext;

  if (!AudioCtx) {
    return null;
  }

  const audioCtx = new AudioCtx();
  try {
    const rawBuffer = await file.arrayBuffer();
    const decoded = await audioCtx.decodeAudioData(rawBuffer.slice(0));
    return decoded;
  } catch {
    // Video has no audio track or browser cannot decode audio
    return null;
  } finally {
    try {
      await audioCtx.close();
    } catch {
      // Ignore close error
    }
  }
}

async function findSupportedAudioConfig(
  audioBuffer: AudioBuffer,
): Promise<AudioEncoderConfig | null> {
  if (
    typeof AudioEncoder === 'undefined' ||
    typeof AudioData === 'undefined'
  ) {
    return null;
  }

  const numberOfChannels = Math.min(2, Math.max(1, audioBuffer.numberOfChannels));
  const config: AudioEncoderConfig = {
    codec: 'mp4a.40.2',
    numberOfChannels,
    sampleRate: audioBuffer.sampleRate,
    bitrate: 128_000,
  };

  try {
    const support = await AudioEncoder.isConfigSupported(config);
    if (support.supported) {
      return support.config ?? config;
    }
  } catch {
    return null;
  }

  return null;
}

/**
 * Primary fast-path: sequential WebCodecs demux (mediabunny) + hardware VideoDecoder
 * -> Canvas 2D subtitle composite -> hardware VideoEncoder -> mp4-muxer.
 * Zero per-frame seeking!
 */
async function tryExportWithSequentialWebCodecs(
  options: ExportVideoOptions,
): Promise<ExportVideoResult | null> {
  if (
    typeof VideoEncoder === 'undefined' ||
    typeof VideoDecoder === 'undefined' ||
    typeof VideoFrame === 'undefined'
  ) {
    return null;
  }

  const {
    videoFile,
    cues,
    style,
    aspectRatio,
    fitMode,
    resolution,
    onProgress,
    signal,
  } = options;

  throwIfAborted(signal);

  const input = new Input({
    formats: ALL_FORMATS,
    source: new BlobSource(videoFile),
  });

  let videoEncoder: VideoEncoder | null = null;
  let audioEncoder: AudioEncoder | null = null;

  try {
    const videoTrack = await input.getPrimaryVideoTrack();
    if (!videoTrack || !(await videoTrack.canDecode())) {
      return null;
    }
    throwIfAborted(signal);

    const [rawDuration, rawFirstTs, srcW, srcH, packetStats] = await Promise.all([
      input.computeDuration(),
      videoTrack.getFirstTimestamp(),
      videoTrack.getDisplayWidth(),
      videoTrack.getDisplayHeight(),
      videoTrack.computePacketStats(120),
    ]);
    throwIfAborted(signal);

    const firstTimestamp = Number.isFinite(rawFirstTs) ? Math.max(0, rawFirstTs) : 0;
    const duration = Math.max(0.1, Number.isFinite(rawDuration) ? rawDuration - firstTimestamp : 0.1);

    const sourceFps =
      Number.isFinite(packetStats.averagePacketRate) &&
      packetStats.averagePacketRate >= 5 &&
      packetStats.averagePacketRate <= 240
        ? packetStats.averagePacketRate
        : 30;
    const requestedFps = options.fps ?? 30;
    const targetFps =
      sourceFps >= 10
        ? Math.max(15, Math.min(requestedFps, Math.round(sourceFps)))
        : requestedFps;

    const { width, height } = getCanvasDimensions(
      aspectRatio,
      resolution,
      srcW,
      srcH,
    );
    const bitrate = computeBitrate(width, height);
    const totalFrames = Math.max(1, Math.ceil(duration * targetFps));

    onProgress?.({
      phase: 'preparing',
      progress: 0.03,
      currentFrame: 0,
      totalFrames,
    });

    const [videoConfig, audioBuffer] = await Promise.all([
      findSupportedVideoConfig(width, height, targetFps, bitrate),
      decodeVideoAudio(videoFile),
      typeof document !== 'undefined' && 'fonts' in document
        ? document.fonts.ready
        : Promise.resolve(),
    ]);
    throwIfAborted(signal);

    if (!videoConfig) {
      return null;
    }

    const audioConfig = audioBuffer
      ? await findSupportedAudioConfig(audioBuffer)
      : null;
    throwIfAborted(signal);

    const target = new ArrayBufferTarget();
    const muxer = new Muxer({
      target,
      video: {
        codec: 'avc',
        width,
        height,
      },
      audio: audioConfig
        ? {
            codec: 'aac',
            numberOfChannels: audioConfig.numberOfChannels,
            sampleRate: audioConfig.sampleRate,
          }
        : undefined,
      fastStart: 'in-memory',
      firstTimestampBehavior: 'offset',
    });

    let encoderError: Error | null = null;

    videoEncoder = new VideoEncoder({
      output: (chunk, meta) => {
        muxer.addVideoChunk(chunk, meta);
      },
      error: (err) => {
        encoderError = err instanceof Error ? err : new Error(String(err));
      },
    });
    videoEncoder.configure({
      ...videoConfig,
      bitrate,
      framerate: targetFps,
    });

    if (audioConfig) {
      audioEncoder = new AudioEncoder({
        output: (chunk, meta) => {
          muxer.addAudioChunk(chunk, meta);
        },
        error: (err) => {
          encoderError = err instanceof Error ? err : new Error(String(err));
        },
      });
      audioEncoder.configure(audioConfig);
    }

    const canvas = document.createElement('canvas');
    canvas.width = width;
    canvas.height = height;
    const ctx = canvas.getContext('2d', { alpha: false });
    if (!ctx) {
      throw new Error('Could not initialize 2D export canvas.');
    }

    const sink = new VideoSampleSink(videoTrack, {
      hardwareAcceleration: 'prefer-hardware',
    });

    const frameStep = 1 / targetFps;
    const frameDurationUs = Math.round(1_000_000 / targetFps);
    const renderWeight = audioEncoder ? 0.82 : 0.91;
    const startWallMs = performance.now();
    let lastProgressEmitMs = 0;

    const emitRenderProgress = (completed: number, force = false) => {
      if (!onProgress) return;
      const now = performance.now();
      if (!force && completed < totalFrames && now - lastProgressEmitMs < PROGRESS_THROTTLE_MS) {
        return;
      }
      lastProgressEmitMs = now;
      const elapsedSec = (now - startWallMs) / 1000;
      const rate = completed / Math.max(0.05, elapsedSec);
      const remainingFrames = Math.max(0, totalFrames - completed);
      const etaSeconds =
        completed >= 3 ? Math.max(0, Math.round(remainingFrames / rate)) : undefined;

      onProgress({
        phase: 'rendering',
        progress: 0.05 + renderWeight * Math.min(1, completed / totalFrames),
        currentFrame: completed,
        totalFrames,
        etaSeconds,
      });
    };

    const activeVideoEncoder = videoEncoder;
    const encodeSampleAtFrame = async (sample: VideoSample, idx: number) => {
      throwIfAborted(signal);
      if (encoderError) {
        throw encoderError;
      }

      const timeSec = idx * frameStep;
      renderVideoFrame(ctx, sample, width, height, fitMode);
      renderSubtitleOverlay(ctx, cues, timeSec, style, width, height, {
        aspectRatio,
      });

      while (activeVideoEncoder.encodeQueueSize > 8) {
        throwIfAborted(signal);
        if (encoderError) {
          throw encoderError;
        }
        await waitMs(8);
      }

      const timestampUs = Math.round((idx * 1_000_000) / targetFps);
      const frame = new VideoFrame(canvas, {
        timestamp: timestampUs,
        duration: frameDurationUs,
      });

      try {
        activeVideoEncoder.encode(frame, {
          keyFrame: idx % (targetFps * 2) === 0,
        });
      } finally {
        frame.close();
      }

      emitRenderProgress(idx + 1);
    };

    let frameIndex = 0;
    let lastSample: VideoSample | null = null;
    const sampleIterator = sink.samples();

    try {
      for await (const sample of sampleIterator) {
        throwIfAborted(signal);
        if (encoderError) {
          sample.close();
          throw encoderError;
        }

        const sampleStart = Math.max(0, sample.timestamp - firstTimestamp);

        if (!lastSample) {
          lastSample = sample;
          continue;
        }

        // Encode all target output frames covered by `lastSample` before `sampleStart`
        while (
          frameIndex < totalFrames &&
          frameIndex * frameStep < sampleStart - 1e-4
        ) {
          await encodeSampleAtFrame(lastSample, frameIndex);
          frameIndex += 1;
        }

        lastSample.close();
        lastSample = sample;

        if (frameIndex >= totalFrames) {
          break;
        }
      }

      if (lastSample) {
        while (frameIndex < totalFrames) {
          await encodeSampleAtFrame(lastSample, frameIndex);
          frameIndex += 1;
        }
      }
    } finally {
      if (lastSample) {
        lastSample.close();
        lastSample = null;
      }
      try {
        await sampleIterator.return?.();
      } catch {
        // Ignore iterator teardown error
      }
    }

    if (frameIndex === 0) {
      return null;
    }

    emitRenderProgress(frameIndex, true);

    // Encode audio chunks if audio track is present
    if (audioEncoder && audioBuffer && audioConfig) {
      const channels = audioConfig.numberOfChannels;
      const sampleRate = audioBuffer.sampleRate;
      const totalSamples = audioBuffer.length;
      const chunkFrames = 4096;
      let lastAudioProgressMs = 0;

      const channelData: Float32Array[] = [];
      for (let c = 0; c < channels; c += 1) {
        channelData.push(
          audioBuffer.getChannelData(
            Math.min(c, audioBuffer.numberOfChannels - 1),
          ),
        );
      }

      for (let offset = 0; offset < totalSamples; offset += chunkFrames) {
        throwIfAborted(signal);
        if (encoderError) {
          throw encoderError;
        }

        const frames = Math.min(chunkFrames, totalSamples - offset);
        const planar = new Float32Array(frames * channels);
        for (let c = 0; c < channels; c += 1) {
          planar.set(
            channelData[c].subarray(offset, offset + frames),
            c * frames,
          );
        }

        while (audioEncoder.encodeQueueSize > 16) {
          throwIfAborted(signal);
          if (encoderError) {
            throw encoderError;
          }
          await waitMs(8);
        }

        const audioData = new AudioData({
          format: 'f32-planar',
          sampleRate,
          numberOfFrames: frames,
          numberOfChannels: channels,
          timestamp: Math.round((offset / sampleRate) * 1_000_000),
          data: planar,
        });

        try {
          audioEncoder.encode(audioData);
        } finally {
          audioData.close();
        }

        const now = performance.now();
        const audioFraction = Math.min(1, (offset + frames) / totalSamples);
        if (audioFraction >= 1 || now - lastAudioProgressMs >= PROGRESS_THROTTLE_MS) {
          lastAudioProgressMs = now;
          onProgress?.({
            phase: 'encoding',
            progress: 0.87 + 0.08 * audioFraction,
            currentFrame: totalFrames,
            totalFrames,
            etaSeconds: Math.max(0, Math.round((1 - audioFraction) * 2)),
          });
        }
      }
    }

    onProgress?.({
      phase: 'finalizing',
      progress: 0.96,
      currentFrame: totalFrames,
      totalFrames,
      etaSeconds: 0,
    });

    await videoEncoder.flush();
    if (audioEncoder) {
      await audioEncoder.flush();
    }

    if (encoderError) {
      throw encoderError;
    }

    muxer.finalize();

    const blob = new Blob([target.buffer], { type: 'video/mp4' });
    onProgress?.({
      phase: 'done',
      progress: 1,
      currentFrame: totalFrames,
      totalFrames,
      etaSeconds: 0,
    });

    return {
      blob,
      extension: 'mp4',
      mimeType: 'video/mp4',
    };
  } finally {
    try {
      if (videoEncoder && videoEncoder.state !== 'closed') {
        videoEncoder.close();
      }
    } catch {
      // Ignore close error
    }
    try {
      if (audioEncoder && audioEncoder.state !== 'closed') {
        audioEncoder.close();
      }
    } catch {
      // Ignore close error
    }
    try {
      input.dispose();
    } catch {
      // Ignore dispose error
    }
  }
}

async function loadVideoElement(
  url: string,
  signal?: AbortSignal,
): Promise<HTMLVideoElement> {
  return new Promise((resolve, reject) => {
    const video = document.createElement('video');
    video.muted = true;
    video.playsInline = true;
    video.preload = 'auto';
    video.crossOrigin = 'anonymous';

    const cleanup = () => {
      video.removeEventListener('loadeddata', onLoaded);
      video.removeEventListener('error', onError);
      signal?.removeEventListener('abort', onAbort);
    };

    const onLoaded = () => {
      cleanup();
      resolve(video);
    };

    const onError = () => {
      cleanup();
      reject(new Error('Failed to load video file for export.'));
    };

    const onAbort = () => {
      cleanup();
      reject(createAbortError());
    };

    if (signal?.aborted) {
      reject(createAbortError());
      return;
    }

    video.addEventListener('loadeddata', onLoaded);
    video.addEventListener('error', onError);
    signal?.addEventListener('abort', onAbort);
    video.src = url;
    video.load();
  });
}

function pickMediaRecorderMimeType(): {
  mimeType: string;
  supported: boolean;
  extension: 'mp4' | 'webm';
} {
  if (typeof MediaRecorder === 'undefined') {
    throw new Error('Video export is not supported in this browser.');
  }

  const candidates: Array<{ mimeType: string; extension: 'mp4' | 'webm' }> = [
    { mimeType: 'video/mp4;codecs=avc1.42E01E,mp4a.40.2', extension: 'mp4' },
    { mimeType: 'video/mp4', extension: 'mp4' },
    { mimeType: 'video/webm;codecs=vp9,opus', extension: 'webm' },
    { mimeType: 'video/webm;codecs=vp8,opus', extension: 'webm' },
    { mimeType: 'video/webm', extension: 'webm' },
  ];

  for (const item of candidates) {
    if (MediaRecorder.isTypeSupported(item.mimeType)) {
      return { ...item, supported: true };
    }
  }

  return { mimeType: 'video/webm', supported: false, extension: 'webm' };
}

async function exportWithMediaRecorder(
  options: ExportVideoOptions,
): Promise<ExportVideoResult> {
  const {
    videoFile,
    cues,
    style,
    aspectRatio,
    fitMode,
    resolution,
    onProgress,
    signal,
  } = options;
  const fps = options.fps ?? 30;

  throwIfAborted(signal);

  const objectUrl = URL.createObjectURL(videoFile);
  let video: HTMLVideoElement | null = null;

  try {
    video = await loadVideoElement(objectUrl, signal);
    const { width, height } = getCanvasDimensions(
      aspectRatio,
      resolution,
      video.videoWidth,
      video.videoHeight,
    );
    const bitrate = computeBitrate(width, height);

    if (typeof document !== 'undefined' && 'fonts' in document) {
      await document.fonts.ready;
    }
    throwIfAborted(signal);

    const canvas = document.createElement('canvas');
    canvas.width = width;
    canvas.height = height;
    const ctx = canvas.getContext('2d', { alpha: false });
    if (!ctx) {
      throw new Error('Could not initialize 2D canvas for fallback export.');
    }

    const duration = Math.max(0.1, video.duration || 0.1);
    const totalFrames = Math.max(1, Math.ceil(duration * fps));
    const { mimeType, supported, extension } = pickMediaRecorderMimeType();

    const canvasStream = canvas.captureStream(fps);
    const tracks: MediaStreamTrack[] = [...canvasStream.getVideoTracks()];

    let audioCtx: AudioContext | null = null;
    try {
      const AudioCtx =
        window.AudioContext ||
        (window as unknown as { webkitAudioContext?: typeof AudioContext })
          .webkitAudioContext;
      if (AudioCtx) {
        audioCtx = new AudioCtx();
        const source = audioCtx.createMediaElementSource(video);
        const destination = audioCtx.createMediaStreamDestination();
        source.connect(destination);
        tracks.push(...destination.stream.getAudioTracks());
      }
    } catch {
      // Fallback to video-only stream if audio graph cannot attach
    }

    const combinedStream = new MediaStream(tracks);
    const recorderOptions: MediaRecorderOptions = supported
      ? { mimeType, videoBitsPerSecond: bitrate }
      : { videoBitsPerSecond: bitrate };
    const recorder = new MediaRecorder(combinedStream, recorderOptions);

    const chunks: BlobPart[] = [];
    recorder.ondataavailable = (ev) => {
      if (ev.data && ev.data.size > 0) {
        chunks.push(ev.data);
      }
    };

    const activeVideo = video;
    return await new Promise<ExportVideoResult>((resolve, reject) => {
      let rafId = 0;
      let finished = false;
      const startWallMs = performance.now();
      let lastProgressEmitMs = 0;

      const cleanup = () => {
        if (rafId) {
          cancelAnimationFrame(rafId);
        }
        activeVideo.pause();
        tracks.forEach((track) => track.stop());
        signal?.removeEventListener('abort', onAbort);
        activeVideo.removeEventListener('ended', onEnded);
        if (audioCtx) {
          audioCtx.close().catch(() => {});
        }
      };

      const onAbort = () => {
        if (finished) return;
        finished = true;
        try {
          if (recorder.state !== 'inactive') {
            recorder.stop();
          }
        } catch {
          // Ignore
        }
        cleanup();
        reject(createAbortError());
      };

      const onEnded = () => {
        if (finished) return;
        onProgress?.({
          phase: 'finalizing',
          progress: 0.96,
          currentFrame: totalFrames,
          totalFrames,
          etaSeconds: 0,
        });
        if (recorder.state !== 'inactive') {
          recorder.stop();
        }
      };

      recorder.onerror = () => {
        if (finished) return;
        finished = true;
        cleanup();
        reject(new Error('MediaRecorder export failed.'));
      };

      recorder.onstop = () => {
        if (finished) return;
        finished = true;
        cleanup();
        const blob = new Blob(chunks, { type: mimeType });
        onProgress?.({
          phase: 'done',
          progress: 1,
          currentFrame: totalFrames,
          totalFrames,
          etaSeconds: 0,
        });
        resolve({ blob, extension, mimeType });
      };

      signal?.addEventListener('abort', onAbort);
      activeVideo.addEventListener('ended', onEnded);

      const drawLoop = () => {
        if (finished) return;
        const currentTime = activeVideo.currentTime;
        renderVideoFrame(ctx, activeVideo, width, height, fitMode);
        renderSubtitleOverlay(ctx, cues, currentTime, style, width, height, {
          aspectRatio,
        });

        const now = performance.now();
        if (now - lastProgressEmitMs >= PROGRESS_THROTTLE_MS) {
          lastProgressEmitMs = now;
          const ratio = Math.min(1, currentTime / duration);
          const currentFrame = Math.min(totalFrames, Math.round(ratio * totalFrames));
          const elapsedSec = (now - startWallMs) / 1000;
          const etaSeconds =
            ratio > 0.05
              ? Math.max(0, Math.round((elapsedSec / ratio) * (1 - ratio)))
              : Math.max(0, Math.round(duration - currentTime));

          onProgress?.({
            phase: 'rendering',
            progress: 0.05 + 0.9 * ratio,
            currentFrame,
            totalFrames,
            etaSeconds,
          });
        }

        if (!activeVideo.ended && !activeVideo.paused) {
          rafId = requestAnimationFrame(drawLoop);
        }
      };

      activeVideo.currentTime = 0;
      activeVideo.muted = audioCtx ? false : true;
      recorder.start(250);

      activeVideo
        .play()
        .then(() => {
          if (!finished) {
            rafId = requestAnimationFrame(drawLoop);
          }
        })
        .catch((err) => {
          if (!finished) {
            finished = true;
            cleanup();
            reject(
              err instanceof Error
                ? err
                : new Error('Unable to play video for fallback export.'),
            );
          }
        });
    });
  } finally {
    if (video) {
      video.pause();
      video.removeAttribute('src');
      video.load();
    }
    URL.revokeObjectURL(objectUrl);
  }
}

export async function exportSubtitledVideo(
  options: ExportVideoOptions,
): Promise<ExportVideoResult> {
  const { onProgress, signal } = options;

  throwIfAborted(signal);

  onProgress?.({
    phase: 'preparing',
    progress: 0,
    currentFrame: 0,
    totalFrames: 1,
  });

  try {
    const result = await tryExportWithSequentialWebCodecs(options);
    if (result) {
      return result;
    }
  } catch (err) {
    if (err instanceof Error && err.name === 'AbortError') {
      throw err;
    }
    // Automatic fallback to sequential MediaRecorder if format/browser fails WebCodecs demux/decode
  }

  return exportWithMediaRecorder(options);
}
