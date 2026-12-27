package com.subooli.app.viewmodel

import android.app.Application
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.subooli.app.data.ApiKeyPoolManager
import com.subooli.app.data.CustomFontStore
import com.subooli.app.data.GeminiApiClient
import com.subooli.app.data.KeyTestResult
import com.subooli.app.data.SecureKeyStorage
import com.subooli.app.data.SubtitleCacheRepository
import com.subooli.app.data.TranscriptionPartialError
import com.subooli.app.engine.ExportResult
import com.subooli.app.engine.Media3VideoExporter
import com.subooli.app.engine.NativeAudioExtractor
import com.subooli.app.engine.SubtitleFileExporter
import com.subooli.app.engine.SubtitlePresets
import com.subooli.app.model.AnimationPresetId
import com.subooli.app.model.ApiKeyItem
import com.subooli.app.model.ApiKeyStatus
import com.subooli.app.model.ApiPoolSettings
import com.subooli.app.model.AppLanguage
import com.subooli.app.model.AspectRatioMode
import com.subooli.app.model.CachedSubtitleEntry
import com.subooli.app.model.CustomFontRecord
import com.subooli.app.model.ExportPhase
import com.subooli.app.model.ExportProgress
import com.subooli.app.model.ExportQuality
import com.subooli.app.model.ExportResolution
import com.subooli.app.model.GeminiModelInfo
import com.subooli.app.model.KeyExecutionEvent
import com.subooli.app.model.SourceVideoMetadata
import com.subooli.app.model.SubtitleCue
import com.subooli.app.model.SubtitleStyle
import com.subooli.app.model.ThemeMode
import com.subooli.app.model.TranscriptionCheckpoint
import com.subooli.app.model.TranscriptionConfig
import com.subooli.app.model.TranscriptionProgress
import com.subooli.app.model.TranscriptionStage
import com.subooli.app.model.VideoFitMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class StudioTab {
    GENERATE,
    SUBTITLES,
    STYLE,
    FONTS,
}

enum class ToastTone {
    INFO,
    SUCCESS,
    ERROR,
}

data class StudioToast(
    val id: Long,
    val message: String,
    val tone: ToastTone = ToastTone.INFO,
)

data class SeekEvent(
    val timeSec: Double,
    val seq: Long,
)

data class SubooliUiState(
    val language: AppLanguage = AppLanguage.FA,
    val theme: ThemeMode = ThemeMode.DARK,
    val videoUri: Uri? = null,
    val videoFileName: String? = null,
    val videoFileSize: Long = 0L,
    val videoFingerprint: String? = null,
    val videoDurationSec: Double = 8.0,
    val aspectRatio: AspectRatioMode = AspectRatioMode.PORTRAIT_9_16,
    val fitMode: VideoFitMode = VideoFitMode.COVER,
    val showSafeZone: Boolean = false,
    val isFullscreen: Boolean = false,
    val isPanelMinimized: Boolean = false,
    val activeTab: StudioTab = StudioTab.GENERATE,
    val cues: List<SubtitleCue> = SubtitlePresets.DEMO_CUES_FA,
    val hasCustomCues: Boolean = false,
    val style: SubtitleStyle = SubtitlePresets.DEFAULT_STYLE,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val apiKeys: List<ApiKeyItem> = emptyList(),
    val poolSettings: ApiPoolSettings = ApiPoolSettings(),
    val availableModels: List<GeminiModelInfo> = emptyList(),
    val isFetchingModels: Boolean = false,
    val genConfig: TranscriptionConfig = TranscriptionConfig(),
    val isGenerating: Boolean = false,
    val genProgress: TranscriptionProgress? = null,
    val lastKeyEvent: KeyExecutionEvent? = null,
    val genError: String? = null,
    val activeCacheEntry: CachedSubtitleEntry? = null,
    val activeCheckpoint: TranscriptionCheckpoint? = null,
    val customFonts: List<CustomFontRecord> = emptyList(),
    val fontsCacheBytes: Long = 0L,
    val showApiSheet: Boolean = false,
    val showExportSheet: Boolean = false,
    val sourceVideoMetadata: SourceVideoMetadata? = null,
    val isInspectingVideo: Boolean = false,
    val isExporting: Boolean = false,
    val exportProgress: ExportProgress? = null,
    val exportError: String? = null,
    val lastExportedResult: ExportResult? = null,
    val toast: StudioToast? = null,
) {
    val isCurrentVideoCached: Boolean
        get() = videoUri != null &&
            videoFingerprint != null &&
            activeCacheEntry != null &&
            activeCacheEntry.fingerprint == videoFingerprint
}

private data class HistorySnapshot(
    val cues: List<SubtitleCue>,
    val style: SubtitleStyle,
    val aspectRatio: AspectRatioMode,
    val fitMode: VideoFitMode,
)

class SubooliViewModel(application: Application) : AndroidViewModel(application) {

    private val storage = SecureKeyStorage(application)
    private val cacheRepo = SubtitleCacheRepository(
        File(application.filesDir, SubtitleCacheRepository.CACHE_FILE_NAME)
    )
    private val fontStore = CustomFontStore(application)

    private val _uiState = MutableStateFlow(SubooliUiState())
    val uiState: StateFlow<SubooliUiState> = _uiState.asStateFlow()

    // Separate lightweight flows so playback updates never recompose the entire Studio tree
    private val _editorTimeSec = MutableStateFlow(0.0)
    val editorTimeSec: StateFlow<Double> = _editorTimeSec.asStateFlow()

    private val _seekEvent = MutableStateFlow<SeekEvent?>(null)
    val seekEvent: StateFlow<SeekEvent?> = _seekEvent.asStateFlow()

    @Volatile
    var livePlaybackTimeSec: Double = 0.0
        private set

    // History stack (50 steps, 450ms smart coalescing)
    private val pastStack = ArrayDeque<HistorySnapshot>()
    private val futureStack = ArrayDeque<HistorySnapshot>()
    private var lastHistoryCategory: String? = null
    private var lastHistoryTimeMs: Long = 0L

    private var cacheDebounceJob: Job? = null
    private var toastJob: Job? = null
    private var generationJob: Job? = null
    private var exportJob: Job? = null
    private var videoLoadSeq: Long = 0L
    private var seekSeq: Long = 0L

    init {
        restoreStartupState()
    }

    private fun restoreStartupState() {
        val savedLang = storage.loadLanguage()
        val savedTheme = storage.loadTheme()
        val savedStyle = storage.loadStyle()
        val savedKeys = storage.loadKeys()
        val savedSettings = storage.loadSettings()
        val fonts = fontStore.listCustomFonts()
        val fontsBytes = fontStore.getTotalCacheBytes()

        val lastCached = cacheRepo.getLastActive()
        val incompleteCp = lastCached?.checkpoint?.takeIf {
            it.completedChunks > 0 && it.completedChunks < it.totalChunks
        }
        val hasUsableCache = lastCached != null && (lastCached.cues.isNotEmpty() || incompleteCp != null)

        val initialCues = when {
            hasUsableCache && lastCached!!.cues.isNotEmpty() -> lastCached.cues
            savedLang == AppLanguage.FA -> SubtitlePresets.DEMO_CUES_FA
            else -> SubtitlePresets.DEMO_CUES_EN
        }

        _uiState.value = SubooliUiState(
            language = savedLang,
            theme = savedTheme,
            style = savedStyle,
            apiKeys = savedKeys,
            poolSettings = savedSettings,
            genConfig = TranscriptionConfig(
                model = GeminiApiClient.DEFAULT_GEMINI_MODEL,
                maxWordsPerLine = savedStyle.maxWordsPerLine,
            ),
            customFonts = fonts,
            fontsCacheBytes = fontsBytes,
            cues = initialCues,
            hasCustomCues = hasUsableCache && lastCached!!.cues.isNotEmpty(),
            activeCacheEntry = if (hasUsableCache) lastCached else null,
            activeCheckpoint = incompleteCp,
            aspectRatio = if (hasUsableCache) lastCached!!.aspectRatio else AspectRatioMode.PORTRAIT_9_16,
            fitMode = if (hasUsableCache) lastCached!!.fitMode else VideoFitMode.COVER,
            videoDurationSec = if (hasUsableCache && lastCached!!.duration > 0.0) lastCached.duration else 8.0,
        )

        if (hasUsableCache && lastCached != null) {
            val isFa = savedLang == AppLanguage.FA
            val msg = if (incompleteCp != null) {
                if (isFa) "${incompleteCp.completedChunks} از ${incompleteCp.totalChunks} قطعه برای «${lastCached.fileName}» بازیابی شد"
                else "Restored ${incompleteCp.completedChunks} of ${incompleteCp.totalChunks} chunks for \"${lastCached.fileName}\""
            } else {
                if (isFa) "آخرین زیرنویس‌های «${lastCached.fileName}» بازیابی شد"
                else "Restored last subtitles for \"${lastCached.fileName}\""
            }
            showToast(msg, ToastTone.INFO)
        }
    }

    fun resolveTypeface(family: String, weight: Int): Typeface {
        return fontStore.resolveTypeface(getApplication(), family, weight)
    }

    fun showToast(message: String, tone: ToastTone = ToastTone.INFO) {
        val id = System.currentTimeMillis()
        _uiState.update { it.copy(toast = StudioToast(id, message, tone)) }
        toastJob?.cancel()
        toastJob = viewModelScope.launch {
            delay(3400L)
            _uiState.update { state ->
                if (state.toast?.id == id) state.copy(toast = null) else state
            }
        }
    }

    fun toggleLanguage() {
        val next = if (_uiState.value.language == AppLanguage.FA) AppLanguage.EN else AppLanguage.FA
        storage.saveLanguage(next)
        _uiState.update { state ->
            val updatedCues = if (state.videoUri == null && !state.hasCustomCues) {
                if (next == AppLanguage.FA) SubtitlePresets.DEMO_CUES_FA else SubtitlePresets.DEMO_CUES_EN
            } else {
                state.cues
            }
            state.copy(language = next, cues = updatedCues)
        }
    }

    fun toggleTheme() {
        val next = if (_uiState.value.theme == ThemeMode.DARK) ThemeMode.LIGHT else ThemeMode.DARK
        storage.saveTheme(next)
        _uiState.update { it.copy(theme = next) }
    }

    fun setActiveTab(tab: StudioTab) {
        _uiState.update { it.copy(activeTab = tab) }
        if (tab == StudioTab.SUBTITLES) {
            _editorTimeSec.value = livePlaybackTimeSec
        }
    }

    fun setPanelMinimized(minimized: Boolean) {
        _uiState.update { it.copy(isPanelMinimized = minimized) }
    }

    fun setFullscreen(fullscreen: Boolean) {
        _uiState.update { it.copy(isFullscreen = fullscreen) }
    }

    fun toggleSafeZone() {
        _uiState.update { it.copy(showSafeZone = !it.showSafeZone) }
    }

    fun setShowApiSheet(show: Boolean) {
        _uiState.update { it.copy(showApiSheet = show) }
    }

    fun setShowExportSheet(show: Boolean) {
        _uiState.update { it.copy(showExportSheet = show, exportError = if (show) null else it.exportError) }
        if (show) {
            val uri = _uiState.value.videoUri
            if (uri != null && _uiState.value.sourceVideoMetadata == null) {
                inspectCurrentVideo(uri)
            }
        }
    }

    fun onPlaybackTimeChanged(timeSec: Double) {
        livePlaybackTimeSec = timeSec
        if (_uiState.value.activeTab == StudioTab.SUBTITLES) {
            _editorTimeSec.value = timeSec
        }
    }

    fun seekTo(timeSec: Double) {
        val safe = maxOf(0.0, timeSec)
        livePlaybackTimeSec = safe
        _editorTimeSec.value = safe
        seekSeq += 1
        _seekEvent.value = SeekEvent(safe, seekSeq)
    }

    // --- History Stack (50 entries, 450ms smart coalescing) ---

    private fun captureSnapshot(): HistorySnapshot {
        val s = _uiState.value
        return HistorySnapshot(
            cues = s.cues.map { c -> c.copy(words = c.words.map { w -> w.copy() }) },
            style = s.style.copy(),
            aspectRatio = s.aspectRatio,
            fitMode = s.fitMode,
        )
    }

    private fun recordHistory(coalesceKey: String? = null) {
        val now = System.currentTimeMillis()
        if (
            coalesceKey != null &&
            lastHistoryCategory == coalesceKey &&
            now - lastHistoryTimeMs < COALESCE_WINDOW_MS &&
            pastStack.isNotEmpty()
        ) {
            lastHistoryTimeMs = now
            if (futureStack.isNotEmpty()) {
                futureStack.clear()
                syncHistoryFlags()
            }
            return
        }

        pastStack.addLast(captureSnapshot())
        while (pastStack.size > MAX_HISTORY) {
            pastStack.removeFirst()
        }
        futureStack.clear()
        lastHistoryCategory = coalesceKey
        lastHistoryTimeMs = now
        syncHistoryFlags()
    }

    private fun clearHistory() {
        pastStack.clear()
        futureStack.clear()
        lastHistoryCategory = null
        lastHistoryTimeMs = 0L
        syncHistoryFlags()
    }

    private fun syncHistoryFlags() {
        _uiState.update {
            it.copy(canUndo = pastStack.isNotEmpty(), canRedo = futureStack.isNotEmpty())
        }
    }

    private fun applySnapshot(snap: HistorySnapshot) {
        storage.saveStyle(snap.style)
        _uiState.update {
            it.copy(
                cues = snap.cues,
                hasCustomCues = true,
                style = snap.style,
                aspectRatio = snap.aspectRatio,
                fitMode = snap.fitMode,
                genConfig = it.genConfig.copy(maxWordsPerLine = snap.style.maxWordsPerLine),
            )
        }
        scheduleCacheSync(snap.cues)
    }

    fun undo() {
        if (pastStack.isEmpty()) return
        val prev = pastStack.removeLast()
        futureStack.addLast(captureSnapshot())
        while (futureStack.size > MAX_HISTORY) futureStack.removeFirst()
        lastHistoryCategory = null
        lastHistoryTimeMs = 0L
        applySnapshot(prev)
        syncHistoryFlags()
    }

    fun redo() {
        if (futureStack.isEmpty()) return
        val next = futureStack.removeLast()
        pastStack.addLast(captureSnapshot())
        while (pastStack.size > MAX_HISTORY) pastStack.removeFirst()
        lastHistoryCategory = null
        lastHistoryTimeMs = 0L
        applySnapshot(next)
        syncHistoryFlags()
    }

    // --- Aspect Ratio, Fit Mode, Style, Cues ---

    fun setAspectRatio(ratio: AspectRatioMode) {
        if (_uiState.value.aspectRatio == ratio) return
        recordHistory()
        _uiState.update { it.copy(aspectRatio = ratio) }
        scheduleCacheSync(_uiState.value.cues)
    }

    fun setFitMode(mode: VideoFitMode) {
        if (_uiState.value.fitMode == mode) return
        recordHistory()
        _uiState.update { it.copy(fitMode = mode) }
        scheduleCacheSync(_uiState.value.cues)
    }

    fun applyStylePreset(presetId: AnimationPresetId) {
        recordHistory()
        val updated = SubtitlePresets.applyPreset(_uiState.value.style, presetId)
        storage.saveStyle(updated)
        _uiState.update {
            it.copy(
                style = updated,
                genConfig = it.genConfig.copy(maxWordsPerLine = updated.maxWordsPerLine),
            )
        }
    }

    fun patchStyle(coalesceKey: String?, transform: (SubtitleStyle) -> SubtitleStyle) {
        recordHistory(coalesceKey)
        val updated = transform(_uiState.value.style)
        storage.saveStyle(updated)
        _uiState.update {
            it.copy(
                style = updated,
                genConfig = it.genConfig.copy(maxWordsPerLine = updated.maxWordsPerLine),
            )
        }
    }

    fun updateCues(nextCues: List<SubtitleCue>) {
        val prev = _uiState.value.cues
        val sameStructure = prev.size == nextCues.size &&
            prev.indices.all { i ->
                prev[i].id == nextCues[i].id && prev[i].words.size == nextCues[i].words.size
            }
        recordHistory(if (sameStructure) "cues:edit" else null)

        _uiState.update { it.copy(cues = nextCues, hasCustomCues = true) }
        scheduleCacheSync(nextCues)
    }

    private fun scheduleCacheSync(nextCues: List<SubtitleCue>) {
        val state = _uiState.value
        val targetFp = state.videoFingerprint ?: state.activeCacheEntry?.fingerprint ?: return

        if (state.activeCacheEntry?.fingerprint == targetFp) {
            _uiState.update { s ->
                s.copy(
                    activeCacheEntry = s.activeCacheEntry?.copy(
                        cues = nextCues,
                        aspectRatio = s.aspectRatio,
                        fitMode = s.fitMode,
                        updatedAt = System.currentTimeMillis(),
                    )
                )
            }
        }

        cacheDebounceJob?.cancel()
        cacheDebounceJob = viewModelScope.launch(Dispatchers.IO) {
            delay(250L)
            val latest = _uiState.value
            val existing = cacheRepo.getByFingerprint(targetFp)
            if (existing != null) {
                cacheRepo.updateCues(
                    fp = targetFp,
                    cues = nextCues,
                    aspectRatio = latest.aspectRatio,
                    fitMode = latest.fitMode,
                    duration = latest.videoDurationSec,
                )
            } else if (latest.videoUri != null) {
                val now = System.currentTimeMillis()
                val newEntry = CachedSubtitleEntry(
                    fingerprint = targetFp,
                    fileName = latest.videoFileName ?: "video.mp4",
                    fileSize = latest.videoFileSize,
                    duration = latest.videoDurationSec,
                    cues = nextCues,
                    model = latest.genConfig.model,
                    mode = latest.genConfig.mode,
                    targetLanguage = latest.genConfig.targetLanguage,
                    tone = latest.genConfig.tone,
                    aspectRatio = latest.aspectRatio,
                    fitMode = latest.fitMode,
                    createdAt = now,
                    updatedAt = now,
                    checkpoint = latest.activeCheckpoint,
                )
                cacheRepo.upsert(newEntry, setAsLastActive = true)
                _uiState.update { it.copy(activeCacheEntry = newEntry) }
            }
        }
    }

    fun clearActiveCache() {
        recordHistory()
        cacheDebounceJob?.cancel()
        val entry = _uiState.value.activeCacheEntry
        if (entry != null) {
            viewModelScope.launch(Dispatchers.IO) {
                cacheRepo.delete(entry.fingerprint)
            }
        }
        val isFa = _uiState.value.language == AppLanguage.FA
        _uiState.update { state ->
            val resetCues = if (state.videoUri != null) emptyList()
            else if (isFa) SubtitlePresets.DEMO_CUES_FA else SubtitlePresets.DEMO_CUES_EN
            state.copy(
                activeCacheEntry = null,
                activeCheckpoint = null,
                genError = null,
                hasCustomCues = false,
                cues = resetCues,
                videoDurationSec = if (state.videoUri == null) 8.0 else state.videoDurationSec,
            )
        }
        showToast(if (isFa) "کش زیرنویس پاک شد" else "Subtitle cache cleared", ToastTone.INFO)
    }

    // --- Video Selection & Fingerprinting ---

    fun onVideoSelected(uri: Uri) {
        val seq = ++videoLoadSeq
        clearHistory()
        livePlaybackTimeSec = 0.0
        _editorTimeSec.value = 0.0

        val app = getApplication<Application>()
        val displayName = queryDisplayName(uri) ?: "video.mp4"

        _uiState.update {
            it.copy(
                videoUri = uri,
                videoFileName = displayName,
                videoFingerprint = null,
                sourceVideoMetadata = null,
                isInspectingVideo = true,
                lastExportedResult = null,
                genError = null,
                exportError = null,
            )
        }

        viewModelScope.launch {
            val (meta, fpPair) = withContext(Dispatchers.IO) {
                val inspected = runCatching { Media3VideoExporter.inspectVideoMetadata(app, uri) }.getOrNull()
                val fp = runCatching { SubtitleCacheRepository.computeVideoFingerprint(app, uri) }.getOrNull()
                inspected to fp
            }

            if (videoLoadSeq != seq) return@launch

            val detectedRatio = if (meta != null && meta.width > 0 && meta.height > 0) {
                if (meta.width < meta.height) AspectRatioMode.PORTRAIT_9_16 else AspectRatioMode.LANDSCAPE_16_9
            } else {
                _uiState.value.aspectRatio
            }
            val detectedDuration = if (meta != null && meta.durationSec > 0.0) meta.durationSec else _uiState.value.videoDurationSec
            val fingerprint = fpPair?.first
            val fileSize = fpPair?.second ?: meta?.fileSize ?: 0L

            val isFa = _uiState.value.language == AppLanguage.FA
            val cached = if (fingerprint != null) {
                withContext(Dispatchers.IO) { cacheRepo.getByFingerprint(fingerprint) }
            } else null
            val cachedCp = cached?.checkpoint?.takeIf {
                it.completedChunks > 0 && it.completedChunks < it.totalChunks
            }

            if (cached != null && (cached.cues.isNotEmpty() || cachedCp != null)) {
                val refreshed = cached.copy(
                    fileName = displayName,
                    fileSize = if (fileSize > 0L) fileSize else cached.fileSize,
                    duration = if (detectedDuration > 0.0) detectedDuration else cached.duration,
                    updatedAt = System.currentTimeMillis(),
                )
                withContext(Dispatchers.IO) { cacheRepo.upsert(refreshed, setAsLastActive = true) }
                _uiState.update {
                    it.copy(
                        videoFingerprint = fingerprint,
                        videoFileSize = fileSize,
                        videoDurationSec = detectedDuration,
                        aspectRatio = detectedRatio,
                        sourceVideoMetadata = meta,
                        isInspectingVideo = false,
                        activeCacheEntry = refreshed,
                        activeCheckpoint = cachedCp,
                        cues = if (refreshed.cues.isNotEmpty()) refreshed.cues else it.cues,
                        hasCustomCues = refreshed.cues.isNotEmpty(),
                    )
                }
                val msg = if (cachedCp != null) {
                    if (isFa) "${cachedCp.completedChunks} از ${cachedCp.totalChunks} قطعه برای «$displayName» بازیابی شد"
                    else "Restored ${cachedCp.completedChunks} of ${cachedCp.totalChunks} chunks for \"$displayName\""
                } else {
                    if (isFa) "زیرنویس‌های کش‌شده «$displayName» بازیابی شد"
                    else "Restored cached subtitles for \"$displayName\""
                }
                showToast(msg, ToastTone.SUCCESS)
            } else {
                val hadDifferentCache = _uiState.value.activeCacheEntry != null || _uiState.value.activeCheckpoint != null
                _uiState.update { state ->
                    state.copy(
                        videoFingerprint = fingerprint,
                        videoFileSize = fileSize,
                        videoDurationSec = detectedDuration,
                        aspectRatio = detectedRatio,
                        sourceVideoMetadata = meta,
                        isInspectingVideo = false,
                        activeCacheEntry = null,
                        activeCheckpoint = null,
                        hasCustomCues = if (hadDifferentCache) false else state.hasCustomCues,
                        cues = if (hadDifferentCache) {
                            if (isFa) SubtitlePresets.DEMO_CUES_FA else SubtitlePresets.DEMO_CUES_EN
                        } else {
                            state.cues
                        },
                    )
                }
                showToast(
                    if (isFa) "ویدیو «$displayName» آماده شد" else "Loaded \"$displayName\"",
                    ToastTone.SUCCESS,
                )
            }
        }
    }

    private fun inspectCurrentVideo(uri: Uri) {
        val app = getApplication<Application>()
        _uiState.update { it.copy(isInspectingVideo = true) }
        viewModelScope.launch {
            val meta = withContext(Dispatchers.IO) {
                runCatching { Media3VideoExporter.inspectVideoMetadata(app, uri) }.getOrNull()
            }
            _uiState.update { it.copy(sourceVideoMetadata = meta, isInspectingVideo = false) }
        }
    }

    // --- API Keys & Gemini Models ---

    fun updateApiKeys(next: List<ApiKeyItem>) {
        storage.saveKeys(next)
        _uiState.update { it.copy(apiKeys = next) }
    }

    fun updatePoolSettings(next: ApiPoolSettings) {
        storage.saveSettings(next)
        _uiState.update { it.copy(poolSettings = next) }
    }

    fun addSingleKey(label: String, rawKey: String) {
        val cleaned = rawKey.trim()
        if (cleaned.isEmpty()) return
        val isFa = _uiState.value.language == AppLanguage.FA
        val current = _uiState.value.apiKeys
        if (current.any { it.key == cleaned }) {
            showToast(if (isFa) "این کلید قبلاً اضافه شده است" else "Key already exists", ToastTone.ERROR)
            return
        }
        val effectiveLabel = label.trim().ifEmpty {
            if (isFa) "کلید ${current.size + 1}" else "Key ${current.size + 1}"
        }
        val item = ApiKeyPoolManager.createApiKeyItem(label = effectiveLabel, key = cleaned)
        updateApiKeys(current + item)
        showToast(if (isFa) "کلید API اضافه شد" else "API key added", ToastTone.SUCCESS)
    }

    fun importBulkKeys(rawText: String) {
        val isFa = _uiState.value.language == AppLanguage.FA
        val current = _uiState.value.apiKeys
        val parsed = ApiKeyPoolManager.parseBulkKeys(rawText, current)
        if (parsed.isEmpty()) {
            showToast(if (isFa) "کلید جدیدی یافت نشد" else "No new unique keys found", ToastTone.INFO)
            return
        }
        updateApiKeys(current + parsed)
        showToast(
            if (isFa) "${parsed.size} کلید جدید اضافه شد" else "Added ${parsed.size} new key(s)",
            ToastTone.SUCCESS,
        )
    }

    suspend fun testSingleKey(item: ApiKeyItem): KeyTestResult {
        val settings = _uiState.value.poolSettings
        val result = GeminiApiClient.testApiKey(item.key, settings)
        val updated = _uiState.value.apiKeys.map { k ->
            if (k.id != item.id) k
            else when {
                result.ok -> k.copy(status = ApiKeyStatus.HEALTHY, cooldownUntil = null, lastError = null)
                result.status == 429 -> k.copy(
                    status = ApiKeyStatus.RATE_LIMITED,
                    cooldownUntil = System.currentTimeMillis() + settings.cooldownSeconds * 1000L,
                    lastError = result.error ?: "Rate limited (429)",
                )
                result.status == 401 || result.status == 403 -> k.copy(
                    status = ApiKeyStatus.INVALID,
                    lastError = result.error ?: "Invalid key (${result.status})",
                )
                else -> k.copy(lastError = result.error ?: "HTTP ${result.status}")
            }
        }
        updateApiKeys(updated)
        return result
    }

    fun fetchModels() {
        val state = _uiState.value
        val isFa = state.language == AppLanguage.FA
        if (state.apiKeys.none { it.enabled }) {
            setShowApiSheet(true)
            return
        }
        _uiState.update { it.copy(isFetchingModels = true) }
        viewModelScope.launch {
            try {
                val models = GeminiApiClient.fetchAvailableModels(
                    keys = _uiState.value.apiKeys,
                    settings = _uiState.value.poolSettings,
                    onKeysChange = { updateApiKeys(it) },
                    onSettingsChange = { updatePoolSettings(it) },
                )
                _uiState.update { it.copy(availableModels = models, isFetchingModels = false) }
                showToast(
                    if (isFa) "${models.size} مدل از Gemini دریافت شد" else "Loaded ${models.size} models from Gemini",
                    ToastTone.SUCCESS,
                )
            } catch (err: Throwable) {
                _uiState.update { it.copy(isFetchingModels = false) }
                showToast(err.message ?: "Failed to fetch models", ToastTone.ERROR)
            }
        }
    }

    fun updateGenConfig(config: TranscriptionConfig) {
        val prevWords = _uiState.value.style.maxWordsPerLine
        _uiState.update { state ->
            val nextStyle = if (config.maxWordsPerLine != prevWords) {
                state.style.copy(maxWordsPerLine = config.maxWordsPerLine)
            } else {
                state.style
            }
            if (nextStyle != state.style) storage.saveStyle(nextStyle)
            state.copy(genConfig = config, style = nextStyle)
        }
    }

    // --- AI Generation with Auto-Retry, Cancel & 60s Resumable Checkpoints ---

    fun startGeneration(forceRestart: Boolean = false) {
        val state = _uiState.value
        val isFa = state.language == AppLanguage.FA
        val uri = state.videoUri
        if (uri == null) {
            showToast(if (isFa) "ابتدا ویدیو انتخاب کنید" else "Select a video first", ToastTone.ERROR)
            return
        }
        if (state.apiKeys.none { it.enabled }) {
            setShowApiSheet(true)
            return
        }

        val matchingCheckpoint = if (
            !forceRestart &&
            state.activeCheckpoint != null &&
            state.activeCheckpoint.completedChunks > 0 &&
            state.activeCheckpoint.completedChunks < state.activeCheckpoint.totalChunks &&
            (state.activeCacheEntry == null || state.videoFingerprint == null || state.activeCacheEntry.fingerprint == state.videoFingerprint)
        ) {
            state.activeCheckpoint
        } else null

        if (forceRestart) {
            _uiState.update { it.copy(activeCheckpoint = null) }
        }

        generationJob?.cancel()
        generationJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isGenerating = true,
                    genError = null,
                    lastKeyEvent = null,
                    genProgress = TranscriptionProgress(TranscriptionStage.EXTRACTING, 0.04f),
                )
            }

            var recordedHistory = false
            var succeeded = false
            val app = getApplication<Application>()

            try {
                // Ensure fingerprint is ready before starting chunks
                val fp = _uiState.value.videoFingerprint ?: withContext(Dispatchers.IO) {
                    runCatching { SubtitleCacheRepository.computeVideoFingerprint(app, uri).first }.getOrNull()
                }
                if (fp != null && _uiState.value.videoFingerprint == null) {
                    _uiState.update { it.copy(videoFingerprint = fp) }
                }

                val chunkSec = matchingCheckpoint?.chunkDurationSec ?: GeminiApiClient.DEFAULT_CHUNK_DURATION_SEC
                val (chunks, extractedDuration) = NativeAudioExtractor.extractAudioChunks(
                    context = app,
                    uri = uri,
                    chunkDurationSec = chunkSec,
                    onProgress = { extractP ->
                        _uiState.update {
                            it.copy(
                                genProgress = TranscriptionProgress(
                                    stage = TranscriptionStage.EXTRACTING,
                                    progress = 0.04f + extractP * 0.21f,
                                )
                            )
                        }
                    },
                )

                if (extractedDuration > 0.0 && _uiState.value.videoDurationSec <= 8.0) {
                    _uiState.update { it.copy(videoDurationSec = extractedDuration) }
                }

                val result = GeminiApiClient.transcribeAudioChunks(
                    chunks = chunks,
                    config = _uiState.value.genConfig,
                    keys = _uiState.value.apiKeys,
                    settings = _uiState.value.poolSettings,
                    resumeCheckpoint = matchingCheckpoint,
                    onKeysChange = { updateApiKeys(it) },
                    onSettingsChange = { updatePoolSettings(it) },
                    onEvent = { ev -> _uiState.update { it.copy(lastKeyEvent = ev) } },
                    onProgress = { prog -> _uiState.update { it.copy(genProgress = prog) } },
                    onChunkComplete = { checkpoint, partialCues ->
                        if (!recordedHistory) {
                            recordHistory()
                            recordedHistory = true
                        }
                        val incomplete = checkpoint.takeIf {
                            it.completedChunks > 0 && it.completedChunks < it.totalChunks
                        }
                        _uiState.update {
                            it.copy(
                                cues = partialCues,
                                hasCustomCues = true,
                                activeCheckpoint = incomplete,
                            )
                        }
                        if (fp != null) {
                            viewModelScope.launch {
                                persistCacheEntry(fp, partialCues, incomplete)
                            }
                        }
                    },
                )

                if (!recordedHistory) {
                    recordHistory()
                    recordedHistory = true
                }
                succeeded = true
                _uiState.update {
                    it.copy(
                        cues = result.cues,
                        hasCustomCues = true,
                        activeCheckpoint = null,
                        activeTab = StudioTab.SUBTITLES,
                    )
                }
                seekTo(0.0)
                if (fp != null) {
                    persistCacheEntry(fp, result.cues, null)
                }

                showToast(
                    if (isFa) "${result.cues.size} خط زیرنویس با موفقیت تولید شد"
                    else "Generated ${result.cues.size} subtitle cues",
                    ToastTone.SUCCESS,
                )
            } catch (partial: TranscriptionPartialError) {
                val savedCp = partial.checkpoint
                _uiState.update {
                    it.copy(
                        cues = partial.partialCues,
                        hasCustomCues = true,
                        activeCheckpoint = savedCp,
                        genError = if (partial.aborted) null else partial.message,
                    )
                }
                val fp = _uiState.value.videoFingerprint
                if (fp != null) {
                    persistCacheEntry(fp, partial.partialCues, savedCp)
                }
                if (partial.aborted) {
                    showToast(
                        if (isFa) "تولید متوقف شد. ${savedCp.completedChunks} از ${savedCp.totalChunks} قطعه ذخیره شد."
                        else "Cancelled. ${savedCp.completedChunks} of ${savedCp.totalChunks} chunks saved.",
                        ToastTone.INFO,
                    )
                } else {
                    showToast(
                        if (isFa) "${savedCp.completedChunks} از ${savedCp.totalChunks} قطعه ذخیره شد. می‌توانید ادامه دهید."
                        else "${savedCp.completedChunks} of ${savedCp.totalChunks} chunks saved. You can resume cleanly.",
                        ToastTone.ERROR,
                    )
                }
            } catch (_: CancellationException) {
                _uiState.update { it.copy(genError = null) }
                showToast(if (isFa) "تولید زیرنویس لغو شد" else "Subtitle generation cancelled", ToastTone.INFO)
            } catch (err: Throwable) {
                val msg = err.message ?: "Transcription failed"
                _uiState.update { it.copy(genError = msg) }
                showToast(msg, ToastTone.ERROR)
            } finally {
                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        genProgress = if (succeeded) it.genProgress else null,
                    )
                }
            }
        }
    }

    fun cancelGeneration() {
        generationJob?.cancel()
    }

    private suspend fun persistCacheEntry(
        fp: String,
        cues: List<SubtitleCue>,
        checkpoint: TranscriptionCheckpoint?,
    ) {
        val state = _uiState.value
        val now = System.currentTimeMillis()
        val entry = CachedSubtitleEntry(
            fingerprint = fp,
            fileName = state.videoFileName ?: "video.mp4",
            fileSize = state.videoFileSize,
            duration = state.videoDurationSec,
            cues = cues,
            model = state.genConfig.model,
            mode = state.genConfig.mode,
            targetLanguage = state.genConfig.targetLanguage,
            tone = state.genConfig.tone,
            aspectRatio = state.aspectRatio,
            fitMode = state.fitMode,
            createdAt = if (state.activeCacheEntry?.fingerprint == fp) state.activeCacheEntry.createdAt else now,
            updatedAt = now,
            checkpoint = checkpoint,
        )
        withContext(Dispatchers.IO) {
            cacheRepo.upsert(entry, setAsLastActive = true)
        }
        _uiState.update { it.copy(activeCacheEntry = entry) }
    }

    // --- Custom Fonts ---

    fun importCustomFont(uri: Uri) {
        val isFa = _uiState.value.language == AppLanguage.FA
        viewModelScope.launch {
            try {
                val added = withContext(Dispatchers.IO) {
                    fontStore.importFont(getApplication(), uri)
                }
                val list = withContext(Dispatchers.IO) { fontStore.listCustomFonts() }
                val bytes = withContext(Dispatchers.IO) { fontStore.getTotalCacheBytes() }
                _uiState.update { it.copy(customFonts = list, fontsCacheBytes = bytes) }
                patchStyle(null) { it.copy(fontFamily = added.family) }
                showToast(
                    if (isFa) "فونت «${added.name}» ذخیره و فعال شد" else "Font \"${added.name}\" saved & applied",
                    ToastTone.SUCCESS,
                )
            } catch (err: Throwable) {
                showToast(err.message ?: "Failed to import font", ToastTone.ERROR)
            }
        }
    }

    fun deleteCustomFont(id: String) {
        val isFa = _uiState.value.language == AppLanguage.FA
        val target = _uiState.value.customFonts.firstOrNull { it.id == id }
        viewModelScope.launch {
            withContext(Dispatchers.IO) { fontStore.deleteFont(id) }
            val list = withContext(Dispatchers.IO) { fontStore.listCustomFonts() }
            val bytes = withContext(Dispatchers.IO) { fontStore.getTotalCacheBytes() }
            _uiState.update { it.copy(customFonts = list, fontsCacheBytes = bytes) }
            if (target != null && _uiState.value.style.fontFamily == target.family) {
                patchStyle(null) { it.copy(fontFamily = "Vazirmatn") }
            }
            showToast(if (isFa) "فونت حذف شد" else "Font deleted", ToastTone.INFO)
        }
    }

    // --- Media3 Video Export & SRT/VTT ---

    fun startExport(resolution: ExportResolution, quality: ExportQuality) {
        val state = _uiState.value
        val uri = state.videoUri ?: return
        val isFa = state.language == AppLanguage.FA

        exportJob?.cancel()
        exportJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isExporting = true,
                    exportError = null,
                    lastExportedResult = null,
                    exportProgress = ExportProgress(ExportPhase.PREPARING, 0.02f),
                )
            }

            try {
                val res = Media3VideoExporter.exportSubtitledVideo(
                    context = getApplication(),
                    videoUri = uri,
                    baseName = state.videoFileName ?: "subooli",
                    cues = state.cues,
                    style = state.style,
                    aspectRatio = state.aspectRatio,
                    fitMode = state.fitMode,
                    resolution = resolution,
                    quality = quality,
                    typefaceResolver = { fam, weight -> resolveTypeface(fam, weight) },
                    onProgress = { p -> _uiState.update { it.copy(exportProgress = p) } },
                )
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        lastExportedResult = res,
                        exportProgress = ExportProgress(ExportPhase.DONE, 1f),
                    )
                }
                showToast(
                    if (isFa) "ویدیو در گالری (Movies/Subooli) ذخیره شد"
                    else "Saved to Gallery (Movies/Subooli)",
                    ToastTone.SUCCESS,
                )
            } catch (_: CancellationException) {
                _uiState.update { it.copy(isExporting = false, exportProgress = null) }
                showToast(if (isFa) "خروجی ویدیو لغو شد" else "Video export cancelled", ToastTone.INFO)
            } catch (err: Throwable) {
                val msg = err.message ?: "Export failed"
                _uiState.update { it.copy(isExporting = false, exportError = msg) }
                showToast(msg, ToastTone.ERROR)
            }
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
    }

    fun generateSrtContent(): String = SubtitleFileExporter.generateSrt(_uiState.value.cues)

    fun generateVttContent(): String = SubtitleFileExporter.generateVtt(_uiState.value.cues)

    private fun queryDisplayName(uri: Uri): String? {
        runCatching {
            getApplication<Application>().contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && !cursor.isNull(idx)) return cursor.getString(idx)
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    companion object {
        private const val MAX_HISTORY = 50
        private const val COALESCE_WINDOW_MS = 450L
    }
}
