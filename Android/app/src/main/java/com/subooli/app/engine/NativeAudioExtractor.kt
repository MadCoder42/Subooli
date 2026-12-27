package com.subooli.app.engine

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Base64
import com.subooli.app.data.AudioChunkData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt

object NativeAudioExtractor {
    private const val TARGET_SAMPLE_RATE = 16000
    private const val TARGET_CHANNELS = 1
    private const val BITS_PER_SAMPLE = 16
    private const val TIMEOUT_US = 10_000L

    fun encodeWavHeader(
        pcmDataLength: Int,
        sampleRate: Int = TARGET_SAMPLE_RATE,
        channels: Int = TARGET_CHANNELS,
        bitsPerSample: Int = BITS_PER_SAMPLE,
    ): ByteArray {
        val byteRate = sampleRate * channels * (bitsPerSample / 8)
        val blockAlign = channels * (bitsPerSample / 8)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)

        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(36 + pcmDataLength)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16) // PCM fmt chunk size
        header.putShort(1) // AudioFormat = 1 (PCM)
        header.putShort(channels.toShort())
        header.putInt(sampleRate)
        header.putInt(byteRate)
        header.putShort(blockAlign.toShort())
        header.putShort(bitsPerSample.toShort())
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(pcmDataLength)

        return header.array()
    }

    private fun wrapPcmAsWavBase64(pcmBytes: ByteArray): String {
        val header = encodeWavHeader(pcmBytes.size)
        val wav = ByteArray(header.size + pcmBytes.size)
        System.arraycopy(header, 0, wav, 0, header.size)
        System.arraycopy(pcmBytes, 0, wav, header.size, pcmBytes.size)
        return Base64.encodeToString(wav, Base64.NO_WRAP)
    }

    suspend fun extractAudioChunks(
        context: Context,
        uri: Uri,
        chunkDurationSec: Int = 180,
        onProgress: (Float) -> Unit = {},
    ): Pair<List<AudioChunkData>, Double> = withContext(Dispatchers.IO) {
        val safeChunkSec = chunkDurationSec.coerceIn(10, 300)
        val maxSamplesPerChunk = safeChunkSec * TARGET_SAMPLE_RATE

        val extractor = MediaExtractor()
        var codec: MediaCodec? = null

        try {
            extractor.setDataSource(context, uri, null)

            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = format
                    break
                }
            }

            if (audioTrackIndex < 0 || audioFormat == null) {
                throw IllegalStateException("No audio track found in the selected video.")
            }

            val mime = audioFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalStateException("Unknown audio MIME type.")
            var srcSampleRate = if (audioFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else {
                44100
            }
            var srcChannels = if (audioFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else {
                2
            }
            val durationUs = if (audioFormat.containsKey(MediaFormat.KEY_DURATION)) {
                audioFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                0L
            }

            extractor.selectTrack(audioTrackIndex)
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(audioFormat, null, null, 0)
            codec.start()

            val chunks = mutableListOf<AudioChunkData>()
            var currentChunkPcm = ByteArrayOutputStream(maxSamplesPerChunk * 2)
            var currentChunkSamples = 0
            var totalOutSamples = 0L

            fun flushCurrentChunk() {
                if (currentChunkSamples <= 0) return
                val pcmBytes = currentChunkPcm.toByteArray()
                val startOffsetSec = (totalOutSamples - currentChunkSamples).toDouble() / TARGET_SAMPLE_RATE.toDouble()
                val durSec = currentChunkSamples.toDouble() / TARGET_SAMPLE_RATE.toDouble()
                chunks.add(
                    AudioChunkData(
                        index = chunks.size,
                        startOffsetSec = startOffsetSec,
                        durationSec = durSec,
                        wavBase64 = wrapPcmAsWavBase64(pcmBytes),
                        mimeType = "audio/wav",
                    ),
                )
                currentChunkPcm = ByteArrayOutputStream(maxSamplesPerChunk * 2)
                currentChunkSamples = 0
            }

            // Streaming linear resampler state across decoded buffers
            var prevMonoSample = 0f
            var hasPrevSample = false
            var resamplePhase = 0.0

            fun appendDecodedPcm(buffer: ByteBuffer, offset: Int, size: Int) {
                if (size <= 0 || srcChannels <= 0 || srcSampleRate <= 0) return
                val dup = buffer.duplicate()
                dup.position(offset)
                dup.limit(offset + size)
                dup.order(ByteOrder.LITTLE_ENDIAN)

                val totalShorts = size / 2
                val frameCount = totalShorts / srcChannels
                if (frameCount <= 0) return

                val mono = FloatArray(frameCount)
                for (f in 0 until frameCount) {
                    var sum = 0f
                    for (c in 0 until srcChannels) {
                        sum += dup.short.toFloat()
                    }
                    mono[f] = sum / srcChannels.toFloat()
                }

                val step = srcSampleRate.toDouble() / TARGET_SAMPLE_RATE.toDouble()
                var pos = resamplePhase

                while (pos < frameCount.toDouble()) {
                    val sampleFloat = if (pos < 0.0) {
                        val frac = (pos + 1.0).toFloat()
                        val prev = if (hasPrevSample) prevMonoSample else mono[0]
                        prev + (mono[0] - prev) * frac
                    } else {
                        val idx0 = floor(pos).toInt()
                        val idx1 = min(idx0 + 1, frameCount - 1)
                        val frac = (pos - idx0.toDouble()).toFloat()
                        mono[idx0] + (mono[idx1] - mono[idx0]) * frac
                    }

                    val clamped = sampleFloat.roundToInt().coerceIn(-32768, 32767)
                    currentChunkPcm.write(clamped and 0xFF)
                    currentChunkPcm.write((clamped ushr 8) and 0xFF)
                    currentChunkSamples += 1
                    totalOutSamples += 1

                    if (currentChunkSamples >= maxSamplesPerChunk) {
                        flushCurrentChunk()
                    }
                    pos += step
                }

                prevMonoSample = mono[frameCount - 1]
                hasPrevSample = true
                resamplePhase = pos - frameCount.toDouble()
            }

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var lastProgressEmitMs = 0L

            onProgress(0.02f)

            while (!outputDone) {
                coroutineContext.ensureActive()

                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inIndex >= 0) {
                        val inputBuffer = codec.getInputBuffer(inIndex)
                        if (inputBuffer != null) {
                            val sampleSize = extractor.readSampleData(inputBuffer, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(
                                    inIndex,
                                    0,
                                    0,
                                    0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                )
                                inputDone = true
                            } else {
                                val ptsUs = extractor.sampleTime.coerceAtLeast(0L)
                                codec.queueInputBuffer(inIndex, 0, sampleSize, ptsUs, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIndex = codec.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
                when {
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            srcSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            srcChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                    }

                    outIndex >= 0 -> {
                        val outBuffer = codec.getOutputBuffer(outIndex)
                        if (outBuffer != null && bufferInfo.size > 0) {
                            appendDecodedPcm(outBuffer, bufferInfo.offset, bufferInfo.size)
                        }
                        codec.releaseOutputBuffer(outIndex, false)

                        val nowMs = System.currentTimeMillis()
                        if (durationUs > 0 && nowMs - lastProgressEmitMs >= 80L) {
                            lastProgressEmitMs = nowMs
                            val frac = (bufferInfo.presentationTimeUs.toFloat() / durationUs.toFloat())
                                .coerceIn(0f, 0.96f)
                            onProgress(frac)
                        }

                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }

            flushCurrentChunk()
            onProgress(1f)

            val totalDurationSec = if (totalOutSamples > 0L) {
                totalOutSamples.toDouble() / TARGET_SAMPLE_RATE.toDouble()
            } else {
                durationUs.toDouble() / 1_000_000.0
            }

            chunks to totalDurationSec
        } finally {
            try {
                codec?.stop()
            } catch (_: Throwable) {
            }
            try {
                codec?.release()
            } catch (_: Throwable) {
            }
            try {
                extractor.release()
            } catch (_: Throwable) {
            }
        }
    }
}
