export interface AudioChunk {
  index: number;
  startOffsetSec: number;
  durationSec: number;
  wavBase64: string;
  mimeType: 'audio/wav';
}

const TARGET_SAMPLE_RATE = 16000;

function writeAsciiString(view: DataView, offset: number, str: string): void {
  for (let i = 0; i < str.length; i++) {
    view.setUint8(offset + i, str.charCodeAt(i));
  }
}

/**
 * Encodes mono Float32 PCM samples (-1..1) into a standard 16-bit little-endian WAV ArrayBuffer.
 */
export function encodeWavFromFloat32(
  samples: Float32Array,
  sampleRate = TARGET_SAMPLE_RATE,
): ArrayBuffer {
  const numChannels = 1;
  const bitsPerSample = 16;
  const bytesPerSample = bitsPerSample / 8;
  const blockAlign = numChannels * bytesPerSample;
  const byteRate = sampleRate * blockAlign;
  const dataSize = samples.length * bytesPerSample;

  const buffer = new ArrayBuffer(44 + dataSize);
  const view = new DataView(buffer);

  // RIFF chunk descriptor
  writeAsciiString(view, 0, 'RIFF');
  view.setUint32(4, 36 + dataSize, true);
  writeAsciiString(view, 8, 'WAVE');

  // fmt sub-chunk
  writeAsciiString(view, 12, 'fmt ');
  view.setUint32(16, 16, true); // PCM header size
  view.setUint16(20, 1, true); // PCM format
  view.setUint16(22, numChannels, true);
  view.setUint32(24, sampleRate, true);
  view.setUint32(28, byteRate, true);
  view.setUint16(32, blockAlign, true);
  view.setUint16(34, bitsPerSample, true);

  // data sub-chunk
  writeAsciiString(view, 36, 'data');
  view.setUint32(40, dataSize, true);

  let offset = 44;
  for (let i = 0; i < samples.length; i++) {
    const clamped = Math.max(-1, Math.min(1, samples[i]));
    const int16 = clamped < 0 ? Math.round(clamped * 0x8000) : Math.round(clamped * 0x7fff);
    view.setInt16(offset, int16, true);
    offset += 2;
  }

  return buffer;
}

/**
 * Converts an ArrayBuffer to a base64 string without overflowing the call stack on large buffers.
 */
export function arrayBufferToBase64(buffer: ArrayBuffer): string {
  const bytes = new Uint8Array(buffer);
  const chunkSize = 0x8000; // 32 KB chunks
  const parts: string[] = [];

  for (let i = 0; i < bytes.length; i += chunkSize) {
    const slice = bytes.subarray(i, Math.min(i + chunkSize, bytes.length));
    parts.push(String.fromCharCode(...slice));
  }

  return btoa(parts.join(''));
}

function getAudioContextConstructor(): typeof AudioContext {
  const win = globalThis as unknown as {
    AudioContext?: typeof AudioContext;
    webkitAudioContext?: typeof AudioContext;
  };
  const Ctor = win.AudioContext || win.webkitAudioContext;
  if (!Ctor) {
    throw new Error('Web Audio API is not supported in this browser.');
  }
  return Ctor;
}

function getOfflineAudioContextConstructor(): typeof OfflineAudioContext {
  const win = globalThis as unknown as {
    OfflineAudioContext?: typeof OfflineAudioContext;
    webkitOfflineAudioContext?: typeof OfflineAudioContext;
  };
  const Ctor = win.OfflineAudioContext || win.webkitOfflineAudioContext;
  if (!Ctor) {
    throw new Error('OfflineAudioContext is not supported in this browser.');
  }
  return Ctor;
}

/**
 * Extracts audio from a video/audio File, resamples to 16kHz mono PCM,
 * and splits it into base64-encoded WAV chunks for Gemini transcription.
 */
export async function extractAudioChunks(
  file: File,
  chunkDurationSec = 180,
  onProgress?: (p: number) => void,
): Promise<{ chunks: AudioChunk[]; totalDurationSec: number }> {
  onProgress?.(0.05);

  const fileBuffer = await file.arrayBuffer();
  onProgress?.(0.2);

  const AudioCtx = getAudioContextConstructor();
  const audioCtx = new AudioCtx();

  let decoded: AudioBuffer;
  try {
    decoded = await audioCtx.decodeAudioData(fileBuffer.slice(0));
  } catch {
    throw new Error(
      'Could not decode audio track from this file. Make sure the video contains an audio stream.',
    );
  } finally {
    if (typeof audioCtx.close === 'function') {
      await audioCtx.close().catch(() => {});
    }
  }

  onProgress?.(0.45);

  const totalDurationSec = decoded.duration;
  const totalResampledSamples = Math.max(
    1,
    Math.ceil(totalDurationSec * TARGET_SAMPLE_RATE),
  );

  const OfflineCtx = getOfflineAudioContextConstructor();
  const offlineCtx = new OfflineCtx(1, totalResampledSamples, TARGET_SAMPLE_RATE);
  const source = offlineCtx.createBufferSource();
  source.buffer = decoded;
  source.connect(offlineCtx.destination);
  source.start(0);

  const rendered = await offlineCtx.startRendering();
  onProgress?.(0.7);

  const monoSamples = rendered.getChannelData(0);
  const safeChunkSec = Math.max(10, chunkDurationSec);
  const samplesPerChunk = Math.floor(safeChunkSec * TARGET_SAMPLE_RATE);
  const totalChunks = Math.max(1, Math.ceil(monoSamples.length / samplesPerChunk));

  const chunks: AudioChunk[] = [];
  for (let i = 0; i < totalChunks; i++) {
    const startSample = i * samplesPerChunk;
    const endSample = Math.min(startSample + samplesPerChunk, monoSamples.length);
    const slice = monoSamples.subarray(startSample, endSample);

    const wavBuffer = encodeWavFromFloat32(slice, TARGET_SAMPLE_RATE);
    const wavBase64 = arrayBufferToBase64(wavBuffer);

    chunks.push({
      index: i,
      startOffsetSec: startSample / TARGET_SAMPLE_RATE,
      durationSec: slice.length / TARGET_SAMPLE_RATE,
      wavBase64,
      mimeType: 'audio/wav',
    });

    onProgress?.(0.7 + ((i + 1) / totalChunks) * 0.3);
  }

  return { chunks, totalDurationSec };
}
