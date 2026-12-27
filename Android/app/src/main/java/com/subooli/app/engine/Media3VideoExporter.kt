package com.subooli.app.engine

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.annotation.OptIn
import androidx.core.content.FileProvider
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult as Media3ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.google.common.collect.ImmutableList
import com.subooli.app.model.AspectRatioMode
import com.subooli.app.model.ExportPhase
import com.subooli.app.model.ExportProgress
import com.subooli.app.model.ExportQuality
import com.subooli.app.model.ExportResolution
import com.subooli.app.model.SourceVideoMetadata
import com.subooli.app.model.SubtitleCue
import com.subooli.app.model.SubtitleStyle
import com.subooli.app.model.VideoFitMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

data class ExportResult(
    val savedUri: Uri,
    val fileName: String,
    val sizeBytes: Long,
)

@OptIn(UnstableApi::class)
private class SubtitleBitmapOverlay(
    private val width: Int,
    private val height: Int,
    private val cues: List<SubtitleCue>,
    private val style: SubtitleStyle,
    private val aspectRatio: AspectRatioMode,
    private val typefaceResolver: (String, Int) -> Typeface,
) : BitmapOverlay() {
    private val bitmap: Bitmap = Bitmap.createBitmap(
        width.coerceAtLeast(2),
        height.coerceAtLeast(2),
        Bitmap.Config.ARGB_8888,
    )
    private val canvas: Canvas = Canvas(bitmap)

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        SubtitleCanvasRenderer.renderSubtitleOverlay(
            canvas = canvas,
            cues = cues,
            currentTimeSec = presentationTimeUs.toDouble() / 1_000_000.0,
            style = style,
            width = bitmap.width,
            height = bitmap.height,
            typefaceResolver = typefaceResolver,
            showSafeZone = false,
            aspectRatio = aspectRatio,
        )
        return bitmap
    }

    override fun release() {
        super.release()
        if (!bitmap.isRecycled) {
            bitmap.recycle()
        }
    }
}

object Media3VideoExporter {
    fun computeTargetBitrate(
        width: Int,
        height: Int,
        fps: Double,
        quality: ExportQuality,
        sourceMeta: SourceVideoMetadata?,
    ): Int {
        val outPixels = max(1L, width.toLong() * height.toLong())
        val safeFps = if (fps.isFinite() && fps > 0.0) fps else 30.0
        val clampedFps = min(safeFps, 60.0)

        return when (quality) {
            ExportQuality.HIGH -> {
                (outPixels.toDouble() * clampedFps * 0.20)
                    .roundToLong()
                    .coerceIn(4_000_000L, 45_000_000L)
                    .toInt()
            }

            ExportQuality.COMPACT -> {
                (outPixels.toDouble() * clampedFps * 0.08)
                    .roundToLong()
                    .coerceIn(1_500_000L, 14_000_000L)
                    .toInt()
            }

            ExportQuality.ORIGINAL -> {
                if (sourceMeta != null && sourceMeta.videoBitrate > 0L) {
                    val srcPixels = if (sourceMeta.width > 0 && sourceMeta.height > 0) {
                        sourceMeta.width.toLong() * sourceMeta.height.toLong()
                    } else {
                        outPixels
                    }
                    val scaled = (sourceMeta.videoBitrate.toDouble() * (outPixels.toDouble() / srcPixels.toDouble()))
                        .roundToLong()
                    scaled.coerceIn(1_000_000L, 60_000_000L).toInt()
                } else {
                    (outPixels.toDouble() * clampedFps * 0.14)
                        .roundToLong()
                        .coerceIn(2_000_000L, 60_000_000L)
                        .toInt()
                }
            }
        }
    }

    private fun queryFileSize(context: Context, uri: Uri): Long {
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0 && !cursor.isNull(idx)) {
                        return cursor.getLong(idx)
                    }
                }
            }
        } catch (_: Throwable) {
        }
        return try {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length.coerceAtLeast(0L) } ?: 0L
        } catch (_: Throwable) {
            0L
        }
    }

    private fun friendlyCodecName(mime: String?): String? {
        if (mime.isNullOrBlank()) return null
        return when (mime.lowercase()) {
            "video/avc" -> "H.264"
            "video/hevc" -> "HEVC"
            "video/x-vnd.on2.vp9" -> "VP9"
            "video/x-vnd.on2.vp8" -> "VP8"
            "video/av01" -> "AV1"
            "audio/mp4a-latm" -> "AAC"
            "audio/opus" -> "Opus"
            "audio/mpeg" -> "MP3"
            "audio/vorbis" -> "Vorbis"
            "audio/flac" -> "FLAC"
            else -> mime.substringAfter("/", mime).uppercase()
        }
    }

    fun inspectVideoMetadata(context: Context, uri: Uri): SourceVideoMetadata? {
        val retriever = MediaMetadataRetriever()
        val extractor = MediaExtractor()
        try {
            retriever.setDataSource(context, uri)
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val totalBitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L
            val captureFps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toDoubleOrNull()

            var frameCount = 0L
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                frameCount = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toLongOrNull() ?: 0L
            }

            val isRotated = rotation == 90 || rotation == 270
            var displayW = if (isRotated) rawH else rawW
            var displayH = if (isRotated) rawW else rawH
            val durationSec = durationMs.toDouble() / 1000.0
            val fileSize = queryFileSize(context, uri)

            var videoCodec: String? = null
            var extractorFps: Double? = null
            var videoTrackBitrate = 0L

            var hasAudio = false
            var audioCodec: String? = null
            var audioBitrate = 0L
            var audioSampleRate: Int? = null
            var audioChannels: Int? = null

            try {
                extractor.setDataSource(context, uri, null)
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                    if (mime.startsWith("video/") && videoCodec == null) {
                        videoCodec = friendlyCodecName(mime)
                        if (displayW <= 0 && fmt.containsKey(MediaFormat.KEY_WIDTH)) {
                            val w = fmt.getInteger(MediaFormat.KEY_WIDTH)
                            val h = if (fmt.containsKey(MediaFormat.KEY_HEIGHT)) fmt.getInteger(MediaFormat.KEY_HEIGHT) else 0
                            displayW = if (isRotated) h else w
                            displayH = if (isRotated) w else h
                        }
                        if (fmt.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                            extractorFps = try {
                                fmt.getInteger(MediaFormat.KEY_FRAME_RATE).toDouble()
                            } catch (_: Throwable) {
                                try {
                                    fmt.getFloat(MediaFormat.KEY_FRAME_RATE).toDouble()
                                } catch (_: Throwable) {
                                    null
                                }
                            }
                        }
                        if (fmt.containsKey(MediaFormat.KEY_BIT_RATE)) {
                            videoTrackBitrate = fmt.getInteger(MediaFormat.KEY_BIT_RATE).toLong()
                        }
                    } else if (mime.startsWith("audio/") && !hasAudio) {
                        hasAudio = true
                        audioCodec = friendlyCodecName(mime)
                        if (fmt.containsKey(MediaFormat.KEY_BIT_RATE)) {
                            audioBitrate = fmt.getInteger(MediaFormat.KEY_BIT_RATE).toLong()
                        }
                        if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            audioSampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            audioChannels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                    }
                }
            } catch (_: Throwable) {
            }

            if (displayW <= 0 || displayH <= 0) {
                return null
            }

            val computedFps = when {
                frameCount > 0L && durationSec > 0.1 -> frameCount.toDouble() / durationSec
                extractorFps != null && extractorFps in 1.0..240.0 -> extractorFps
                captureFps != null && captureFps in 1.0..240.0 -> captureFps
                else -> 30.0
            }
            val fps = (computedFps * 100.0).roundToInt() / 100.0

            val resolvedVideoBitrate = when {
                videoTrackBitrate > 0L -> videoTrackBitrate
                totalBitrate > 0L -> max(0L, totalBitrate - audioBitrate)
                durationSec > 0.1 && fileSize > 0L -> max(0L, ((fileSize * 8.0) / durationSec).roundToLong() - audioBitrate)
                else -> 0L
            }

            return SourceVideoMetadata(
                width = displayW,
                height = displayH,
                durationSec = durationSec,
                fps = fps,
                videoBitrate = resolvedVideoBitrate,
                videoCodec = videoCodec,
                hasAudio = hasAudio,
                audioCodec = audioCodec,
                audioBitrate = audioBitrate,
                audioSampleRate = audioSampleRate,
                audioChannels = audioChannels,
                fileSize = fileSize,
            )
        } catch (_: Throwable) {
            return null
        } finally {
            try {
                retriever.release()
            } catch (_: Throwable) {
            }
            try {
                extractor.release()
            } catch (_: Throwable) {
            }
        }
    }

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw
            .substringBeforeLast('.')
            .replace(Regex("[^a-zA-Z0-9\\u0600-\\u06FF._-]"), "_")
            .trim('_')
            .take(48)
        return if (cleaned.isNotEmpty()) cleaned else "video"
    }

    private fun saveToGallery(context: Context, tempFile: File, fileName: String): Uri {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Subooli")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Failed to create MediaStore entry for exported video.")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(tempFile).use { input ->
                        input.copyTo(out)
                    }
                } ?: throw IllegalStateException("Failed to open output stream for MediaStore.")

                val doneValues = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                resolver.update(uri, doneValues, null, null)
                return uri
            } catch (err: Throwable) {
                try {
                    resolver.delete(uri, null, null)
                } catch (_: Throwable) {
                }
                throw err
            }
        }

        // API 26-28 fallback: save into app external Movies/Subooli and expose via FileProvider
        val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir
        val outDir = File(baseDir, "Subooli").apply { mkdirs() }
        val destFile = File(outDir, fileName)
        FileInputStream(tempFile).use { input ->
            FileOutputStream(destFile).use { output ->
                input.copyTo(output)
            }
        }
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            destFile,
        )
    }

    @OptIn(UnstableApi::class)
    suspend fun exportSubtitledVideo(
        context: Context,
        videoUri: Uri,
        baseName: String,
        cues: List<SubtitleCue>,
        style: SubtitleStyle,
        aspectRatio: AspectRatioMode,
        fitMode: VideoFitMode,
        resolution: ExportResolution,
        quality: ExportQuality,
        typefaceResolver: (String, Int) -> Typeface,
        onProgress: (ExportProgress) -> Unit,
    ): ExportResult {
        onProgress(ExportProgress(ExportPhase.PREPARING, 0.02f))

        val sourceMeta = withContext(Dispatchers.IO) {
            inspectVideoMetadata(context, videoUri)
        }
        val srcW = sourceMeta?.width ?: 1080
        val srcH = sourceMeta?.height ?: 1920
        val srcFps = sourceMeta?.fps ?: 30.0
        val (outW, outH) = SubtitleCanvasRenderer.getOutputDimensions(
            aspectRatio = aspectRatio,
            resolution = resolution,
            srcW = srcW,
            srcH = srcH,
        )
        val targetBitrate = computeTargetBitrate(
            width = outW,
            height = outH,
            fps = srcFps,
            quality = quality,
            sourceMeta = sourceMeta,
        )

        val safeBase = sanitizeFileName(baseName)
        val fileName = "$safeBase-subooli.mp4"
        val tempFile = File(context.cacheDir, "subooli_export_${System.currentTimeMillis()}.mp4")
        val mainHandler = Handler(Looper.getMainLooper())

        try {
            withContext(Dispatchers.Main) {
                val layout = when (fitMode) {
                    VideoFitMode.COVER -> Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                    VideoFitMode.CONTAIN, VideoFitMode.BLUR -> Presentation.LAYOUT_SCALE_TO_FIT
                }
                val presentation = Presentation.createForWidthAndHeight(outW, outH, layout)
                val overlay: TextureOverlay = SubtitleBitmapOverlay(
                    width = outW,
                    height = outH,
                    cues = cues,
                    style = style,
                    aspectRatio = aspectRatio,
                    typefaceResolver = typefaceResolver,
                )
                val overlayEffect = OverlayEffect(ImmutableList.of(overlay))

                // Empty audioProcessors tells Media3 Transformer to losslessly copy original audio!
                val editedMediaItem = EditedMediaItem.Builder(MediaItem.fromUri(videoUri))
                    .setEffects(
                        Effects(
                            emptyList(),
                            listOf<Effect>(presentation, overlayEffect),
                        ),
                    )
                    .build()

                val encoderFactory = DefaultEncoderFactory.Builder(context)
                    .setRequestedVideoEncoderSettings(
                        VideoEncoderSettings.Builder()
                            .setBitrate(targetBitrate)
                            .build(),
                    )
                    .build()

                var pollJob: Job? = null

                try {
                    suspendCancellableCoroutine<Unit> { cont ->
                        val transformer = Transformer.Builder(context)
                            .setVideoMimeType(MimeTypes.VIDEO_H264)
                            .setEncoderFactory(encoderFactory)
                            .addListener(
                                object : Transformer.Listener {
                                    override fun onCompleted(
                                        composition: Composition,
                                        exportResult: Media3ExportResult,
                                    ) {
                                        pollJob?.cancel()
                                        if (cont.isActive) {
                                            cont.resume(Unit)
                                        }
                                    }

                                    override fun onError(
                                        composition: Composition,
                                        exportResult: Media3ExportResult,
                                        exportException: ExportException,
                                    ) {
                                        pollJob?.cancel()
                                        if (cont.isActive) {
                                            cont.resumeWithException(exportException)
                                        }
                                    }
                                },
                            )
                            .build()

                        cont.invokeOnCancellation {
                            pollJob?.cancel()
                            mainHandler.post {
                                try {
                                    transformer.cancel()
                                } catch (_: Throwable) {
                                }
                            }
                        }

                        onProgress(ExportProgress(ExportPhase.RENDERING, 0.05f, "${outW}×${outH}"))
                        transformer.start(editedMediaItem, tempFile.absolutePath)

                        val progressHolder = ProgressHolder()
                        pollJob = launch(Dispatchers.Main) {
                            while (isActive && cont.isActive) {
                                delay(100L)
                                val state = transformer.getProgress(progressHolder)
                                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                                    val frac = 0.05f + 0.87f * (progressHolder.progress.coerceIn(0, 100) / 100f)
                                    onProgress(
                                        ExportProgress(
                                            phase = ExportPhase.RENDERING,
                                            progress = frac,
                                            detail = "${outW}×${outH} · ${progressHolder.progress}%",
                                        ),
                                    )
                                }
                            }
                        }
                    }
                } finally {
                    pollJob?.cancel()
                }
            }

            onProgress(ExportProgress(ExportPhase.FINALIZING, 0.95f))
            val savedUri = withContext(Dispatchers.IO) {
                saveToGallery(context, tempFile, fileName)
            }
            val sizeBytes = tempFile.length()

            onProgress(ExportProgress(ExportPhase.DONE, 1f))
            return ExportResult(
                savedUri = savedUri,
                fileName = fileName,
                sizeBytes = sizeBytes,
            )
        } finally {
            try {
                if (tempFile.exists()) {
                    tempFile.delete()
                }
            } catch (_: Throwable) {
            }
        }
    }
}
