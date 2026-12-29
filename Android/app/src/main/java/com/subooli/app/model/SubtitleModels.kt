package com.subooli.app.model

import kotlinx.serialization.Serializable

@Serializable
enum class AppLanguage {
    FA,
    EN
}

@Serializable
enum class ThemeMode {
    DARK,
    LIGHT
}

@Serializable
enum class AspectRatioMode {
    PORTRAIT_9_16,
    LANDSCAPE_16_9
}

@Serializable
enum class VideoFitMode {
    COVER,
    CONTAIN,
    BLUR
}

@Serializable
enum class TextDirectionMode {
    AUTO,
    RTL,
    LTR
}

@Serializable
enum class AnimationPresetId {
    POP_PILL,
    HORMOZI_BOLD,
    KARAOKE_SWEEP,
    NEON_GLOW,
    MINIMAL_CLEAN
}

@Serializable
data class WordToken(
    val id: String,
    val word: String,
    val start: Double,
    val end: Double
)

@Serializable
data class SubtitleCue(
    val id: String,
    val words: List<WordToken>,
    val start: Double,
    val end: Double,
    val direction: String = "rtl"
)

@Serializable
data class SubtitleStyle(
    val presetId: AnimationPresetId = AnimationPresetId.POP_PILL,
    val fontFamily: String = "Vazirmatn",
    val fontSize: Float = 54f,
    val fontWeight: Int = 800,
    val textColor: String = "#FFFFFF",
    val activeWordColor: String = "#FFFFFF",
    val upcomingOpacity: Float = 0.78f,
    val activePillEnabled: Boolean = true,
    val activePillColor: String = "#FF5E3A",
    val activePillRadius: Float = 14f,
    val activePillPaddingX: Float = 16f,
    val activePillPaddingY: Float = 8f,
    val boxBgEnabled: Boolean = false,
    val boxBgColor: String = "#0E0F13",
    val boxBgOpacity: Float = 0.65f,
    val boxBgRadius: Float = 18f,
    val boxBgPaddingX: Float = 24f,
    val boxBgPaddingY: Float = 14f,
    val strokeEnabled: Boolean = true,
    val strokeColor: String = "#000000",
    val strokeWidth: Float = 5f,
    val shadowEnabled: Boolean = true,
    val shadowColor: String = "#A6000000",
    val shadowBlur: Float = 12f,
    val popScale: Float = 1.12f,
    val maxWordsPerLine: Int = 4,
    val lineHeight: Float = 1.35f,
    val uppercase: Boolean = false,
    val direction: TextDirectionMode = TextDirectionMode.AUTO,
    val posX: Float = 0.5f,
    val posY: Float = 0.76f
)

data class StylePreset(
    val id: AnimationPresetId,
    val nameFa: String,
    val nameEn: String,
    val previewColor: String,
    val previewAccent: String,
    val apply: (SubtitleStyle) -> SubtitleStyle
)

@Serializable
enum class KeySelectionMode {
    FALLBACK,
    ROUND_ROBIN
}

@Serializable
enum class ApiKeyStatus {
    IDLE,
    HEALTHY,
    RATE_LIMITED,
    INVALID
}

@Serializable
enum class ApiConnectionMode {
    DIRECT,
    CLOUDFLARE_WORKER
}

@Serializable
data class ApiKeyItem(
    val id: String,
    val label: String,
    val key: String,
    val enabled: Boolean = true,
    val status: ApiKeyStatus = ApiKeyStatus.IDLE,
    val cooldownUntil: Long? = null,
    val usageCount: Int = 0,
    val lastUsedAt: Long? = null,
    val lastError: String? = null
)

@Serializable
data class ApiPoolSettings(
    val mode: KeySelectionMode = KeySelectionMode.FALLBACK,
    val roundRobinIndex: Int = 0,
    val cooldownSeconds: Int = 60,
    val connectionMode: ApiConnectionMode = ApiConnectionMode.DIRECT,
    val workerBaseUrl: String = ""
)

enum class KeyEventType {
    ATTEMPT,
    SUCCESS,
    RATE_LIMIT,
    ERROR,
    FALLBACK,
    RETRY
}

data class KeyExecutionEvent(
    val type: KeyEventType,
    val keyId: String,
    val keyLabel: String,
    val message: String,
    val status: Int? = null
)

@Serializable
data class GeminiModelInfo(
    val id: String,
    val displayName: String,
    val description: String = "",
    val supportedGenerationMethods: List<String> = emptyList()
)

@Serializable
enum class TranscriptionMode {
    TRANSCRIBE,
    TRANSLATE
}

@Serializable
enum class TranslationTone {
    COLLOQUIAL,
    FORMAL
}

@Serializable
data class TranscriptionConfig(
    val model: String = "gemini-4-helium",
    val mode: TranscriptionMode = TranscriptionMode.TRANSCRIBE,
    val sourceLanguage: String = "auto",
    val targetLanguage: String = "fa",
    val tone: TranslationTone = TranslationTone.COLLOQUIAL,
    val maxWordsPerLine: Int = 4,
    val chunkDurationSec: Int = 60
)

@Serializable
data class TranscriptionCheckpoint(
    val completedChunks: Int,
    val totalChunks: Int,
    val chunkDurationSec: Int,
    val words: List<WordToken>,
    val detectedLanguage: String,
    val model: String,
    val mode: TranscriptionMode,
    val sourceLanguage: String,
    val targetLanguage: String,
    val tone: TranslationTone,
    val lastError: String? = null
)

enum class TranscriptionStage {
    EXTRACTING,
    TRANSCRIBING,
    PROCESSING,
    DONE
}

data class TranscriptionProgress(
    val stage: TranscriptionStage,
    val progress: Float,
    val chunkIndex: Int? = null,
    val totalChunks: Int? = null,
    val activeKeyLabel: String? = null,
    val detail: String? = null,
    val isRetrying: Boolean = false,
    val retryAttempt: Int? = null,
    val maxRetries: Int? = null,
    val retryCountdownSec: Int? = null
)

@Serializable
data class CustomFontRecord(
    val id: String,
    val name: String,
    val family: String,
    val fileName: String,
    val sizeBytes: Long,
    val addedAt: Long
)

data class BuiltinFont(
    val name: String,
    val family: String,
    val script: String
)

@Serializable
data class CachedSubtitleEntry(
    val fingerprint: String,
    val fileName: String,
    val fileSize: Long,
    val duration: Double,
    val cues: List<SubtitleCue>,
    val model: String,
    val mode: TranscriptionMode,
    val targetLanguage: String,
    val tone: TranslationTone,
    val aspectRatio: AspectRatioMode,
    val fitMode: VideoFitMode,
    val createdAt: Long,
    val updatedAt: Long,
    val checkpoint: TranscriptionCheckpoint? = null
)

data class SourceVideoMetadata(
    val width: Int,
    val height: Int,
    val durationSec: Double,
    val fps: Double,
    val videoBitrate: Long,
    val videoCodec: String?,
    val hasAudio: Boolean,
    val audioCodec: String?,
    val audioBitrate: Long,
    val audioSampleRate: Int?,
    val audioChannels: Int?,
    val fileSize: Long
)

enum class ExportResolution {
    ORIGINAL,
    P1080,
    P720
}

enum class ExportQuality {
    ORIGINAL,
    HIGH,
    COMPACT
}

enum class ExportPhase {
    PREPARING,
    RENDERING,
    FINALIZING,
    DONE
}

data class ExportProgress(
    val phase: ExportPhase,
    val progress: Float,
    val detail: String? = null
)
