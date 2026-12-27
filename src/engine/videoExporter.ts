import {
  ALL_FORMATS,
  AudioBufferSource,
  BlobSource,
  BufferTarget,
  canEncodeAudio,
  EncodedAudioPacketSource,
  EncodedPacket,
  EncodedPacketSink,
  EncodedVideoPacketSource,
  Input,
  Mp4OutputFormat,
  Output,
  VideoSampleSink,
} from 'mediabunny';
import type {
  AspectRatioMode,
  ExportCapabilities,
  ExportEngineKind,
  ExportProgress,
  ExportQuality,
  ExportResolution,
  SourceVideoMetadata,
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
  quality?: ExportQuality;
  fps?: number;
  onProgress?: (progress: ExportProgress) => void;
  signal?: AbortSignal;
}

export interface ExportVideoResult {
  blob: Blob;
  extension: 'mp4' | 'webm';
  mimeType: string;
  engine: ExportEngineKind;
  fallbackReason?: string;
}

const PROGRESS_THROTTLE_MS = 80;

const H264_CODECS_STANDARD = [
  'avc1.64002a',
  'avc1.640028',
  'avc1.4d4028',
  'avc1.42e028',
  'avc1.42e01f',
];

const H264_CODECS_HIGH_RES = [
  'avc1.640034',
  'avc1.640033',
  'avc1.640032',
  'avc1.4d4033',
  'avc1.64002a',
];

async function probeH264Support(
  hardwareAcceleration: 'prefer-hardware' | 'prefer-software',
  options?: {
    width?: number;
    height?: number;
    framerate?: number;
    bitrate?: number;
    codecs?: string[];
  },
): Promise<boolean> {
  const width = options?.width ?? 1280;
  const height = options?.height ?? 720;
  const framerate = options?.framerate ?? 30;
  const bitrate = options?.bitrate ?? 3_000_000;
  const codecs = options?.codecs ?? H264_CODECS_STANDARD;

  for (const codec of codecs) {
    const config: AvcVideoEncoderConfig = {
      codec,
      width,
      height,
      bitrate,
      framerate,
      hardwareAcceleration,
      avc: { format: 'avc' },
    };
    try {
      const support = await VideoEncoder.isConfigSupported(config);
      if (support.supported) {
        return true;
      }
    } catch {
      // Try next profile
    }
  }
  return false;
}

/**
 * Probes browser WebCodecs H.264 GPU and CPU encoding capabilities.
 */
export async function probeExportCapabilities(): Promise<ExportCapabilities> {
  const webCodecsAvailable =
    typeof VideoEncoder !== 'undefined' &&
    typeof VideoDecoder !== 'undefined' &&
    typeof VideoFrame !== 'undefined';

  if (!webCodecsAvailable) {
    return {
      webCodecsAvailable: false,
      h264Gpu: false,
      h264Cpu: false,
      recommendedEngine: 'mediarecorder',
    };
  }

  const [h264Gpu, h264Cpu] = await Promise.all([
    probeH264Support('prefer-hardware'),
    probeH264Support('prefer-software'),
  ]);

  const recommendedEngine: ExportEngineKind = h264Gpu
    ? 'webcodecs-gpu'
    : h264Cpu
      ? 'webcodecs-cpu'
      : 'mediarecorder';

  return {
    webCodecsAvailable: true,
    h264Gpu,
    h264Cpu,
    recommendedEngine,
  };
}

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

function roundEven(value: number): number {
  const rounded = Math.max(2, Math.round(value));
  return rounded % 2 === 0 ? rounded : Math.max(2, rounded - 1);
}

/**
 * Inspects source video & audio container metadata via mediabunny without decoding frames.
 */
export async function inspectVideoMetadata(
  videoFile: File,
): Promise<SourceVideoMetadata | null> {
  const input = new Input({
    formats: ALL_FORMATS,
    source: new BlobSource(videoFile),
  });

  try {
    const [videoTrack, audioTrack] = await Promise.all([
      input.getPrimaryVideoTrack(),
      input.getPrimaryAudioTrack(),
    ]);

    if (!videoTrack) {
      return null;
    }

    const [
      rawDuration,
      width,
      height,
      videoCodec,
      videoStats,
      metaVideoBitrate,
      fpsMetrics,
    ] = await Promise.all([
      input.computeDuration(),
      videoTrack.getDisplayWidth(),
      videoTrack.getDisplayHeight(),
      videoTrack.getCodec(),
      videoTrack.computePacketStats(),
      videoTrack.getAverageBitrate().catch(() => null),
      videoTrack.computeFrameRateMetrics().catch(() => null),
    ]);

    let audioCodec: string | null = null;
    let audioBitrate = 0;
    let audioSampleRate: number | null = null;
    let audioChannels: number | null = null;

    if (audioTrack) {
      const [codec, sampleRate, channels, audioStats, metaAudioBitrate] =
        await Promise.all([
          audioTrack.getCodec(),
          audioTrack.getSampleRate(),
          audioTrack.getNumberOfChannels(),
          audioTrack.computePacketStats().catch(() => null),
          audioTrack.getAverageBitrate().catch(() => null),
        ]);

      audioCodec = codec;
      audioSampleRate = Number.isFinite(sampleRate) ? sampleRate : null;
      audioChannels = Number.isFinite(channels) ? channels : null;

      if (
        audioStats &&
        Number.isFinite(audioStats.averageBitrate) &&
        audioStats.averageBitrate > 0
      ) {
        audioBitrate = Math.round(audioStats.averageBitrate);
      } else if (
        metaAudioBitrate !== null &&
        Number.isFinite(metaAudioBitrate) &&
        metaAudioBitrate > 0
      ) {
        audioBitrate = Math.round(metaAudioBitrate);
      }
    }

    const duration =
      Number.isFinite(rawDuration) && rawDuration > 0 ? rawDuration : 0;

    let videoBitrate = 0;
    if (
      Number.isFinite(videoStats.averageBitrate) &&
      videoStats.averageBitrate > 0
    ) {
      videoBitrate = Math.round(videoStats.averageBitrate);
    } else if (
      metaVideoBitrate !== null &&
      Number.isFinite(metaVideoBitrate) &&
      metaVideoBitrate > 0
    ) {
      videoBitrate = Math.round(metaVideoBitrate);
    } else if (duration > 0 && videoFile.size > 0) {
      const totalBps = (videoFile.size * 8) / duration;
      videoBitrate = Math.max(0, Math.round(totalBps - audioBitrate));
    }

    const candidateFps =
      fpsMetrics &&
      Number.isFinite(fpsMetrics.bestGuessFrameRate) &&
      fpsMetrics.bestGuessFrameRate > 1 &&
      fpsMetrics.bestGuessFrameRate <= 240
        ? fpsMetrics.bestGuessFrameRate
        : Number.isFinite(videoStats.averagePacketRate) &&
            videoStats.averagePacketRate > 1 &&
            videoStats.averagePacketRate <= 240
          ? videoStats.averagePacketRate
          : 30;

    const fps = Math.round(candidateFps * 100) / 100;

    return {
      width,
      height,
      duration,
      fps,
      videoBitrate,
      videoCodec,
      hasAudio: Boolean(audioTrack),
      audioCodec,
      audioBitrate,
      audioSampleRate,
      audioChannels,
      fileSize: videoFile.size,
    };
  } catch {
    return null;
  } finally {
    try {
      input.dispose();
    } catch {
      // Ignore dispose error
    }
  }
}

/**
 * Computes target H.264 video bitrate in bits/sec matching source quality or chosen preset.
 */
export function computeTargetVideoBitrate(
  width: number,
  height: number,
  fps: number,
  quality: ExportQuality = 'original',
  sourceMeta?: Pick<SourceVideoMetadata, 'width' | 'height' | 'videoBitrate'> | null,
): number {
  const outPixels = Math.max(1, width * height);
  const safeFps = Number.isFinite(fps) && fps > 0 ? fps : 30;
  const clampedFps = Math.min(safeFps, 60);

  if (quality === 'high') {
    const raw = Math.round(outPixels * clampedFps * 0.2);
    return Math.max(4_000_000, Math.min(45_000_000, raw));
  }

  if (quality === 'compact') {
    const raw = Math.round(outPixels * clampedFps * 0.08);
    return Math.max(1_500_000, Math.min(14_000_000, raw));
  }

  // quality === 'original'
  if (sourceMeta && sourceMeta.videoBitrate > 0) {
    const srcPixels =
      sourceMeta.width > 0 && sourceMeta.height > 0
        ? sourceMeta.width * sourceMeta.height
        : outPixels;
    const scaled = Math.round(sourceMeta.videoBitrate * (outPixels / srcPixels));
    return Math.max(1_000_000, Math.min(60_000_000, scaled));
  }

  const fallback = Math.round(outPixels * clampedFps * 0.14);
  return Math.max(2_000_000, Math.min(60_000_000, fallback));
}

type AvcVideoEncoderConfig = VideoEncoderConfig & {
  avc?: { format: 'avc' | 'annexb' };
};

async function findSupportedVideoConfig(
  width: number,
  height: number,
  fps: number,
  bitrate: number,
  accelMode: 'prefer-hardware' | 'prefer-software',
): Promise<AvcVideoEncoderConfig | null> {
  if (
    typeof VideoEncoder === 'undefined' ||
    typeof VideoFrame === 'undefined'
  ) {
    return null;
  }

  const cleanFps = Math.max(1, Math.min(240, Math.round(fps * 1000) / 1000));
  const isAbove1080p = width * height > 1920 * 1080;
  const candidateCodecs = isAbove1080p
    ? H264_CODECS_HIGH_RES
    : H264_CODECS_STANDARD;

  const accelModes: HardwareAcceleration[] =
    accelMode === 'prefer-hardware'
      ? ['prefer-hardware']
      : ['prefer-software', 'no-preference'];
  const bitrateModes: Array<VideoEncoderBitrateMode | undefined> = [
    'variable',
    undefined,
  ];

  for (const hardwareAcceleration of accelModes) {
    for (const bitrateMode of bitrateModes) {
      for (const codec of candidateCodecs) {
        const config: AvcVideoEncoderConfig = {
          codec,
          width,
          height,
          bitrate,
          framerate: cleanFps,
          hardwareAcceleration,
          ...(bitrateMode ? { bitrateMode } : {}),
          avc: { format: 'avc' },
        };

        try {
          const support = await VideoEncoder.isConfigSupported(config);
          if (support.supported) {
            const resolved =
              (support.config as AvcVideoEncoderConfig | undefined) ?? config;
            return {
              ...resolved,
              hardwareAcceleration,
              ...(bitrateMode && !resolved.bitrateMode ? { bitrateMode } : {}),
            };
          }
        } catch {
          // Try next codec profile
        }
      }
    }
  }

  return null;
}

/**
 * Finds a supported H.264 encoder config, stepping down resolution ONLY as a last resort
 * if the GPU/browser cannot encode >1080p H.264.
 */
async function resolveEncoderConfigWithStepDown(
  initialWidth: number,
  initialHeight: number,
  fps: number,
  quality: ExportQuality,
  sourceMeta: Pick<SourceVideoMetadata, 'width' | 'height' | 'videoBitrate'> | null,
  accelMode: 'prefer-hardware' | 'prefer-software',
): Promise<{
  width: number;
  height: number;
  bitrate: number;
  config: AvcVideoEncoderConfig;
} | null> {
  const candidates: Array<{ width: number; height: number }> = [
    { width: initialWidth, height: initialHeight },
  ];

  const maxDim = Math.max(initialWidth, initialHeight);
  const stepCaps = [2560, 1920, 1280];
  for (const cap of stepCaps) {
    if (maxDim > cap) {
      const ratio = cap / maxDim;
      candidates.push({
        width: roundEven(initialWidth * ratio),
        height: roundEven(initialHeight * ratio),
      });
    }
  }

  for (const dim of candidates) {
    const bitrate = computeTargetVideoBitrate(
      dim.width,
      dim.height,
      fps,
      quality,
      sourceMeta,
    );
    const config = await findSupportedVideoConfig(
      dim.width,
      dim.height,
      fps,
      bitrate,
      accelMode,
    );
    if (config) {
      return {
        width: dim.width,
        height: dim.height,
        bitrate,
        config,
      };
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
    return null;
  } finally {
    try {
      await audioCtx.close();
    } catch {
      // Ignore close error
    }
  }
}

/**
 * Primary high-fidelity pipeline:
 * - Demuxes original container via mediabunny
 * - Decodes video sequentially with hardware VideoDecoder (zero per-frame seeking)
 * - Encodes 1:1 per original VideoSample using exact original timestamps & durations
 * - Preserves original audio losslessly via direct EncodedPacket passthrough (zero re-encode!)
 * - Falls back to AAC/Opus AudioBufferSource transcoding only for MP4-incompatible audio codecs
 */
async function tryExportWithSequentialWebCodecs(
  options: ExportVideoOptions,
  accelMode: 'prefer-hardware' | 'prefer-software',
  fallbackReason?: string,
): Promise<ExportVideoResult> {
  if (
    typeof VideoEncoder === 'undefined' ||
    typeof VideoDecoder === 'undefined' ||
    typeof VideoFrame === 'undefined'
  ) {
    throw new Error('VideoEncoder/VideoDecoder API unavailable');
  }

  const engine: ExportEngineKind =
    accelMode === 'prefer-hardware' ? 'webcodecs-gpu' : 'webcodecs-cpu';
  const progressMeta = fallbackReason
    ? { engine, fallbackReason }
    : { engine };

  const {
    videoFile,
    cues,
    style,
    aspectRatio,
    fitMode,
    resolution,
    quality = 'original',
    onProgress,
    signal,
  } = options;

  throwIfAborted(signal);

  const input = new Input({
    formats: ALL_FORMATS,
    source: new BlobSource(videoFile),
  });

  let videoEncoder: VideoEncoder | null = null;
  let output: Output<Mp4OutputFormat, BufferTarget> | null = null;

  try {
    const [videoTrack, audioTrack] = await Promise.all([
      input.getPrimaryVideoTrack(),
      input.getPrimaryAudioTrack(),
    ]);

    if (!videoTrack) {
      throw new Error('No video track found in input file');
    }
    if (!(await videoTrack.canDecode())) {
      const inputCodec = await videoTrack.getCodec().catch(() => null);
      throw new Error(
        inputCodec
          ? `Input video codec (${inputCodec}) cannot be decoded by WebCodecs`
          : 'Input video codec cannot be decoded by WebCodecs',
      );
    }
    throwIfAborted(signal);

    const [
      rawDuration,
      rawVideoFirstTs,
      srcW,
      srcH,
      videoStats,
      metaVideoBitrate,
      fpsMetrics,
    ] = await Promise.all([
      input.computeDuration(),
      videoTrack.getFirstTimestamp(),
      videoTrack.getDisplayWidth(),
      videoTrack.getDisplayHeight(),
      videoTrack.computePacketStats(),
      videoTrack.getAverageBitrate().catch(() => null),
      videoTrack.computeFrameRateMetrics().catch(() => null),
    ]);
    throwIfAborted(signal);

    const audioCodec = audioTrack ? await audioTrack.getCodec() : null;
    const [rawAudioFirstTs, audioStats, metaAudioBitrate, audioLanguage] =
      audioTrack
        ? await Promise.all([
            audioTrack.getFirstTimestamp().catch(() => null),
            audioTrack.computePacketStats().catch(() => null),
            audioTrack.getAverageBitrate().catch(() => null),
            audioTrack.getLanguageCode().catch(() => 'und'),
          ])
        : [null, null, null, 'und'];
    throwIfAborted(signal);

    const audioBitrate =
      audioStats &&
      Number.isFinite(audioStats.averageBitrate) &&
      audioStats.averageBitrate > 0
        ? Math.round(audioStats.averageBitrate)
        : metaAudioBitrate !== null &&
            Number.isFinite(metaAudioBitrate) &&
            metaAudioBitrate > 0
          ? Math.round(metaAudioBitrate)
          : 0;

    const videoFirstTs = Number.isFinite(rawVideoFirstTs) ? rawVideoFirstTs : 0;
    const audioFirstTs =
      rawAudioFirstTs !== null && Number.isFinite(rawAudioFirstTs)
        ? rawAudioFirstTs
        : null;
    const minTrackStart =
      audioFirstTs !== null
        ? Math.min(videoFirstTs, audioFirstTs)
        : videoFirstTs;
    const baseTimestamp = minTrackStart > 0 ? minTrackStart : 0;

    const duration = Math.max(
      0.1,
      Number.isFinite(rawDuration) ? rawDuration - baseTimestamp : 0.1,
    );

    const sourceVideoBitrate =
      Number.isFinite(videoStats.averageBitrate) &&
      videoStats.averageBitrate > 0
        ? Math.round(videoStats.averageBitrate)
        : metaVideoBitrate !== null &&
            Number.isFinite(metaVideoBitrate) &&
            metaVideoBitrate > 0
          ? Math.round(metaVideoBitrate)
          : duration > 0 && videoFile.size > 0
            ? Math.max(
                0,
                Math.round((videoFile.size * 8) / duration - audioBitrate),
              )
            : 0;

    const sourceFps =
      fpsMetrics &&
      Number.isFinite(fpsMetrics.bestGuessFrameRate) &&
      fpsMetrics.bestGuessFrameRate > 1 &&
      fpsMetrics.bestGuessFrameRate <= 240
        ? fpsMetrics.bestGuessFrameRate
        : Number.isFinite(videoStats.averagePacketRate) &&
            videoStats.averagePacketRate > 1 &&
            videoStats.averagePacketRate <= 240
          ? videoStats.averagePacketRate
          : options.fps ?? 30;

    const requestedDims = getCanvasDimensions(
      aspectRatio,
      resolution,
      srcW,
      srcH,
    );

    const estimatedTotalFrames = Math.max(
      1,
      videoStats.packetCount > 0
        ? videoStats.packetCount
        : Math.ceil(duration * sourceFps),
    );

    onProgress?.({
      phase: 'preparing',
      progress: 0.03,
      currentFrame: 0,
      totalFrames: estimatedTotalFrames,
      ...progressMeta,
    });

    const sourceMetaForBitrate = {
      width: srcW,
      height: srcH,
      videoBitrate: sourceVideoBitrate,
    };

    const [resolvedEncoder] = await Promise.all([
      resolveEncoderConfigWithStepDown(
        requestedDims.width,
        requestedDims.height,
        sourceFps,
        quality,
        sourceMetaForBitrate,
        accelMode,
      ),
      typeof document !== 'undefined' && 'fonts' in document
        ? document.fonts.ready
        : Promise.resolve(),
    ]);
    throwIfAborted(signal);

    if (!resolvedEncoder) {
      const roundedFps = Math.round(sourceFps * 100) / 100;
      const specLabel = `${requestedDims.width}x${requestedDims.height}@${roundedFps}fps`;
      if (accelMode === 'prefer-hardware') {
        const tinyHwSupported = await probeH264Support('prefer-hardware', {
          width: 640,
          height: 360,
          framerate: 30,
          bitrate: 1_500_000,
          codecs: ['avc1.42e01f'],
        });
        throw new Error(
          tinyHwSupported
            ? `Browser reported no supported hardware H.264 encoder config for ${specLabel} (hardware H.264 works at 640x360@30fps; resolution/fps was rejected)`
            : `Browser reported no supported hardware H.264 encoder config for ${specLabel} (browser/GPU reports no hardware H.264 encode support even at 640x360@30fps)`,
        );
      }
      throw new Error(
        `Browser reported no supported software H.264 encoder config for ${specLabel}`,
      );
    }

    const { width, height, bitrate, config: videoConfig } = resolvedEncoder;

    const format = new Mp4OutputFormat({ fastStart: 'in-memory' });
    const target = new BufferTarget();
    output = new Output({ format, target });

    const videoPacketSource = new EncodedVideoPacketSource('avc');
    output.addVideoTrack(videoPacketSource, {
      averageBitrate: bitrate,
    });

    // Audio track handling: prefer lossless direct packet passthrough
    const supportedMp4Audio = format.getSupportedAudioCodecs();
    const canPassthroughAudio =
      Boolean(audioTrack) &&
      audioCodec !== null &&
      supportedMp4Audio.includes(audioCodec);

    let audioPacketSource: EncodedAudioPacketSource | null = null;
    let audioDecoderConfig: AudioDecoderConfig | null = null;
    let audioBufferSource: AudioBufferSource | null = null;
    let decodedAudioBuffer: AudioBuffer | null = null;

    if (audioTrack && canPassthroughAudio && audioCodec) {
      audioDecoderConfig = await audioTrack.getDecoderConfig();
      audioPacketSource = new EncodedAudioPacketSource(audioCodec);
      output.addAudioTrack(audioPacketSource, {
        languageCode: audioLanguage,
        decoderConfig: audioDecoderConfig ?? undefined,
        averageBitrate: audioBitrate > 0 ? audioBitrate : undefined,
      });
    } else if (audioTrack) {
      // Transcode MP4-incompatible audio codecs (e.g. WebM Vorbis/PCM)
      decodedAudioBuffer = await decodeVideoAudio(videoFile);
      throwIfAborted(signal);
      if (decodedAudioBuffer) {
        const transcodeCodec = (await canEncodeAudio('aac'))
          ? 'aac'
          : (await canEncodeAudio('opus'))
            ? 'opus'
            : null;
        if (transcodeCodec) {
          const targetAudioBitrate = Math.max(
            128_000,
            Math.min(256_000, audioBitrate > 0 ? audioBitrate : 192_000),
          );
          audioBufferSource = new AudioBufferSource({
            codec: transcodeCodec,
            bitrate: targetAudioBitrate,
          });
          output.addAudioTrack(audioBufferSource, {
            languageCode: audioLanguage,
          });
        }
      }
    }

    await output.start();
    throwIfAborted(signal);

    let encoderError: Error | null = null;
    let videoWriteChain = Promise.resolve();

    videoEncoder = new VideoEncoder({
      output: (chunk, meta) => {
        const packet = EncodedPacket.fromEncodedChunk(chunk);
        videoWriteChain = videoWriteChain
          .then(() => videoPacketSource.add(packet, meta))
          .catch((err) => {
            if (!encoderError) {
              encoderError =
                err instanceof Error ? err : new Error(String(err));
            }
          });
      },
      error: (err) => {
        if (!encoderError) {
          encoderError = err instanceof Error ? err : new Error(String(err));
        }
      },
    });
    const cleanFps = Math.max(
      1,
      Math.min(240, Math.round(sourceFps * 1000) / 1000),
    );
    const configurePayload: AvcVideoEncoderConfig = {
      ...videoConfig,
      bitrate,
      framerate: cleanFps,
      hardwareAcceleration: videoConfig.hardwareAcceleration ?? accelMode,
    };

    try {
      videoEncoder.configure(configurePayload);
    } catch (cfgErr) {
      if (configurePayload.bitrateMode) {
        const { bitrateMode: _dropped, ...withoutBitrateMode } =
          configurePayload;
        void _dropped;
        videoEncoder.configure(withoutBitrateMode);
      } else {
        throw cfgErr;
      }
    }

    const canvas = document.createElement('canvas');
    canvas.width = width;
    canvas.height = height;
    const ctx = canvas.getContext('2d', { alpha: false });
    if (!ctx) {
      throw new Error('Could not initialize 2D export canvas.');
    }

    const hasAudioWork = Boolean(audioPacketSource || audioBufferSource);
    const renderWeight = hasAudioWork ? 0.84 : 0.91;
    const startWallMs = performance.now();
    let lastProgressEmitMs = 0;

    const emitRenderProgress = (completed: number, force = false) => {
      if (!onProgress) return;
      const now = performance.now();
      const total = Math.max(estimatedTotalFrames, completed);
      if (
        !force &&
        completed < total &&
        now - lastProgressEmitMs < PROGRESS_THROTTLE_MS
      ) {
        return;
      }
      lastProgressEmitMs = now;
      const elapsedSec = (now - startWallMs) / 1000;
      const rate = completed / Math.max(0.05, elapsedSec);
      const remainingFrames = Math.max(0, total - completed);
      const etaSeconds =
        completed >= 3
          ? Math.max(0, Math.round(remainingFrames / rate))
          : undefined;

      onProgress({
        phase: 'rendering',
        progress: 0.05 + renderWeight * Math.min(1, completed / total),
        currentFrame: completed,
        totalFrames: total,
        etaSeconds,
        ...progressMeta,
      });
    };

    let encodedFrameCount = 0;
    let lastTimestampUs = -1;
    let lastKeyFrameSec = -Infinity;
    const defaultFrameDurationSec = 1 / sourceFps;

    const runDecodeAndEncode = async (
      decodeAccel: 'prefer-hardware' | 'prefer-software' | 'no-preference',
    ) => {
      const sink = new VideoSampleSink(videoTrack, {
        hardwareAcceleration: decodeAccel,
      });
      const sampleIterator = sink.samples();

      try {
        for await (const sample of sampleIterator) {
          try {
            throwIfAborted(signal);
            if (encoderError) {
              throw encoderError;
            }

            const relTimestampSec = Math.max(0, sample.timestamp - baseTimestamp);
            const sampleDurationSec =
              Number.isFinite(sample.duration) && sample.duration > 0
                ? sample.duration
                : defaultFrameDurationSec;

            let timestampUs = Math.round(relTimestampSec * 1_000_000);
            if (timestampUs <= lastTimestampUs) {
              timestampUs = lastTimestampUs + 1;
            }
            lastTimestampUs = timestampUs;

            const durationUs = Math.max(
              1,
              Math.round(sampleDurationSec * 1_000_000),
            );

            renderVideoFrame(ctx, sample, width, height, fitMode);
            renderSubtitleOverlay(
              ctx,
              cues,
              relTimestampSec,
              style,
              width,
              height,
              { aspectRatio },
            );

            while (videoEncoder!.encodeQueueSize > 8) {
              throwIfAborted(signal);
              if (encoderError) {
                throw encoderError;
              }
              await waitMs(8);
            }

            const frame = new VideoFrame(canvas, {
              timestamp: timestampUs,
              duration: durationUs,
            });

            const isKeyFrame =
              encodedFrameCount === 0 ||
              relTimestampSec - lastKeyFrameSec >= 2.0;
            if (isKeyFrame) {
              lastKeyFrameSec = relTimestampSec;
            }

            try {
              videoEncoder!.encode(frame, { keyFrame: isKeyFrame });
            } finally {
              frame.close();
            }

            encodedFrameCount += 1;
            emitRenderProgress(encodedFrameCount);
          } finally {
            sample.close();
          }
        }
      } finally {
        try {
          await sampleIterator.return?.();
        } catch {
          // Ignore iterator teardown error
        }
      }
    };

    try {
      await runDecodeAndEncode(accelMode);
    } catch (decodeErr) {
      if (
        (decodeErr instanceof Error && decodeErr.name === 'AbortError') ||
        encoderError ||
        encodedFrameCount > 0
      ) {
        throw decodeErr;
      }
      // Retry decode with 'no-preference' if decoder rejected explicit accel hint
      await runDecodeAndEncode('no-preference');
    }

    if (encodedFrameCount === 0) {
      await output.cancel().catch(() => {});
      throw new Error('No video frames were decoded by WebCodecs');
    }

    emitRenderProgress(encodedFrameCount, true);

    await videoEncoder.flush();
    await videoWriteChain;
    if (encoderError) {
      throw encoderError;
    }
    videoPacketSource.close();

    // Stream original audio packets losslessly or encode fallback audio buffer
    const finalTotalFrames = Math.max(estimatedTotalFrames, encodedFrameCount);
    if (audioTrack && audioPacketSource) {
      onProgress?.({
        phase: 'encoding',
        progress: 0.9,
        currentFrame: encodedFrameCount,
        totalFrames: finalTotalFrames,
        etaSeconds: 1,
        ...progressMeta,
      });

      const audioPacketSink = new EncodedPacketSink(audioTrack);
      const audioIter = audioPacketSink.packets();
      let isFirstAudioPacket = true;

      try {
        for await (const packet of audioIter) {
          throwIfAborted(signal);
          const outPacket =
            baseTimestamp > 0
              ? packet.clone({ timestamp: packet.timestamp - baseTimestamp })
              : packet;

          await audioPacketSource.add(
            outPacket,
            isFirstAudioPacket && audioDecoderConfig
              ? { decoderConfig: audioDecoderConfig }
              : undefined,
          );
          isFirstAudioPacket = false;
        }
      } finally {
        try {
          await audioIter.return?.();
        } catch {
          // Ignore iterator teardown error
        }
      }

      audioPacketSource.close();
    } else if (audioBufferSource && decodedAudioBuffer) {
      onProgress?.({
        phase: 'encoding',
        progress: 0.9,
        currentFrame: encodedFrameCount,
        totalFrames: finalTotalFrames,
        etaSeconds: 1,
        ...progressMeta,
      });
      await audioBufferSource.add(decodedAudioBuffer);
      audioBufferSource.close();
    }

    onProgress?.({
      phase: 'finalizing',
      progress: 0.96,
      currentFrame: encodedFrameCount,
      totalFrames: finalTotalFrames,
      etaSeconds: 0,
      ...progressMeta,
    });

    await output.finalize();

    if (!target.buffer) {
      throw new Error('MP4 muxing produced an empty buffer.');
    }

    const blob = new Blob([target.buffer], { type: 'video/mp4' });
    onProgress?.({
      phase: 'done',
      progress: 1,
      currentFrame: encodedFrameCount,
      totalFrames: finalTotalFrames,
      etaSeconds: 0,
      ...progressMeta,
    });

    return {
      blob,
      extension: 'mp4',
      mimeType: 'video/mp4',
      engine,
      ...(fallbackReason ? { fallbackReason } : {}),
    };
  } catch (err) {
    if (output && output.state !== 'finalized' && output.state !== 'canceled') {
      await output.cancel().catch(() => {});
    }
    throw err;
  } finally {
    try {
      if (videoEncoder && videoEncoder.state !== 'closed') {
        videoEncoder.close();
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
  fallbackReason?: string,
): Promise<ExportVideoResult> {
  const {
    videoFile,
    cues,
    style,
    aspectRatio,
    fitMode,
    resolution,
    quality = 'original',
    onProgress,
    signal,
  } = options;
  const engine: ExportEngineKind = 'mediarecorder';
  const progressMeta = fallbackReason
    ? { engine, fallbackReason }
    : { engine };

  throwIfAborted(signal);

  onProgress?.({
    phase: 'preparing',
    progress: 0.03,
    currentFrame: 0,
    totalFrames: 1,
    ...progressMeta,
  });

  const sourceMeta = await inspectVideoMetadata(videoFile).catch(() => null);
  const fps = options.fps ?? (sourceMeta && sourceMeta.fps > 1 ? sourceMeta.fps : 30);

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
    const bitrate = computeTargetVideoBitrate(
      width,
      height,
      fps,
      quality,
      sourceMeta,
    );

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

    // Capture audio at full volume via Web Audio API WITHOUT playing to speakers
    let audioCtx: AudioContext | null = null;
    try {
      const AudioCtx =
        window.AudioContext ||
        (window as unknown as { webkitAudioContext?: typeof AudioContext })
          .webkitAudioContext;
      if (AudioCtx) {
        audioCtx = new AudioCtx();
        if (audioCtx.state === 'suspended') {
          await audioCtx.resume().catch(() => {});
        }
        const source = audioCtx.createMediaElementSource(video);
        const destination = audioCtx.createMediaStreamDestination();
        source.connect(destination);
        tracks.push(...destination.stream.getAudioTracks());
      }
    } catch {
      // Fallback to video-only stream if audio graph cannot attach
    }

    const combinedStream = new MediaStream(tracks);
    const audioBitsPerSecond =
      sourceMeta && sourceMeta.audioBitrate > 0
        ? Math.max(128_000, Math.min(320_000, sourceMeta.audioBitrate))
        : 192_000;
    const recorderOptions: MediaRecorderOptions = supported
      ? {
          mimeType,
          videoBitsPerSecond: bitrate,
          audioBitsPerSecond,
        }
      : {
          videoBitsPerSecond: bitrate,
          audioBitsPerSecond,
        };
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
          ...progressMeta,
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
          ...progressMeta,
        });
        resolve({
          blob,
          extension,
          mimeType,
          engine,
          ...(fallbackReason ? { fallbackReason } : {}),
        });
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
          const currentFrame = Math.min(
            totalFrames,
            Math.round(ratio * totalFrames),
          );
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
            ...progressMeta,
          });
        }

        if (!activeVideo.ended && !activeVideo.paused) {
          rafId = requestAnimationFrame(drawLoop);
        }
      };

      // Unmute element so MediaElementAudioSourceNode receives full audio signal
      // (routed only to MediaStreamDestination, never to speakers)
      activeVideo.currentTime = 0;
      activeVideo.muted = false;
      activeVideo.volume = 1;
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

  // Fast check: if WebCodecs APIs are completely absent, go straight to MediaRecorder
  if (
    typeof VideoEncoder === 'undefined' ||
    typeof VideoDecoder === 'undefined' ||
    typeof VideoFrame === 'undefined'
  ) {
    const apiReason = 'VideoEncoder/VideoDecoder API unavailable';
    console.warn(
      '[Subooli Export] WebCodecs unavailable, falling back to MediaRecorder:',
      apiReason,
    );
    return exportWithMediaRecorder(options, apiReason);
  }

  // Stage 1: WebCodecs H.264 GPU (prefer-hardware)
  let gpuReason: string | undefined;
  try {
    return await tryExportWithSequentialWebCodecs(options, 'prefer-hardware');
  } catch (err) {
    if (err instanceof Error && err.name === 'AbortError') {
      throw err;
    }
    gpuReason =
      err instanceof Error && err.message
        ? err.message
        : 'Hardware H.264 encoder unavailable';
  }
  console.warn(
    '[Subooli Export] WebCodecs GPU failed, retrying WebCodecs CPU:',
    gpuReason,
  );

  throwIfAborted(signal);

  // Stage 2: WebCodecs H.264 CPU / Software (preserves 1:1 FPS & lossless audio)
  let cpuReason: string | undefined;
  try {
    return await tryExportWithSequentialWebCodecs(
      options,
      'prefer-software',
      gpuReason,
    );
  } catch (err) {
    if (err instanceof Error && err.name === 'AbortError') {
      throw err;
    }
    cpuReason =
      err instanceof Error && err.message
        ? err.message
        : 'Software H.264 encoder unavailable';
  }
  console.warn(
    '[Subooli Export] WebCodecs CPU failed, falling back to MediaRecorder:',
    cpuReason,
  );

  throwIfAborted(signal);

  // Stage 3: MediaRecorder fallback
  const combinedFallbackReason =
    gpuReason && cpuReason && gpuReason !== cpuReason
      ? `GPU: ${gpuReason}; CPU: ${cpuReason}`
      : cpuReason || gpuReason;

  return exportWithMediaRecorder(options, combinedFallbackReason);
}
