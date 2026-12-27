package com.subooli.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subooli.app.model.AppLanguage
import com.subooli.app.ui.components.ApiSettingsSheet
import com.subooli.app.ui.components.ExportSheet
import com.subooli.app.ui.components.FontsTab
import com.subooli.app.ui.components.GenerateTab
import com.subooli.app.ui.components.StudioHeader
import com.subooli.app.ui.components.StyleTab
import com.subooli.app.ui.components.SubtitleEditorTab
import com.subooli.app.ui.components.VideoStage
import com.subooli.app.ui.theme.LocalSubooliColors
import com.subooli.app.viewmodel.StudioTab
import com.subooli.app.viewmodel.SubooliUiState
import com.subooli.app.viewmodel.SubooliViewModel
import com.subooli.app.viewmodel.ToastTone

@Composable
fun StudioScreen(
    viewModel: SubooliViewModel,
) {
    val uiState by viewModel.uiState.collectAsState()
    val editorTimeSec by viewModel.editorTimeSec.collectAsState()
    val seekEvent by viewModel.seekEvent.collectAsState()
    val colors = LocalSubooliColors.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (uiState.isFullscreen) Color.Black else colors.bgCanvas),
    ) {
        if (uiState.isFullscreen) {
            // Pure edge-to-edge Fullscreen Cinema Stage (zero studio chrome)
            VideoStage(
                language = uiState.language,
                videoUri = uiState.videoUri,
                videoFileName = uiState.videoFileName,
                videoDurationSec = uiState.videoDurationSec,
                cues = uiState.cues,
                style = uiState.style,
                aspectRatio = uiState.aspectRatio,
                fitMode = uiState.fitMode,
                showSafeZone = uiState.showSafeZone,
                isFullscreen = true,
                canUndo = uiState.canUndo,
                canRedo = uiState.canRedo,
                seekEvent = seekEvent,
                resolveTypeface = viewModel::resolveTypeface,
                onVideoSelected = viewModel::onVideoSelected,
                onFitModeChange = viewModel::setFitMode,
                onToggleSafeZone = viewModel::toggleSafeZone,
                onToggleFullscreen = { viewModel.setFullscreen(false) },
                onUndo = viewModel::undo,
                onRedo = viewModel::redo,
                onPositionChange = { x, y ->
                    viewModel.patchStyle("style:position") { it.copy(posX = x, posY = y) }
                },
                onPlaybackTimeChanged = viewModel::onPlaybackTimeChanged,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                val isWideTablet = maxWidth >= 840.dp
                val isCompactHeader = maxWidth < 460.dp

                Column(modifier = Modifier.fillMaxSize()) {
                    // Compact Single-Line Studio Header
                    StudioHeader(
                        aspectRatio = uiState.aspectRatio,
                        language = uiState.language,
                        theme = uiState.theme,
                        apiKeys = uiState.apiKeys,
                        canExport = uiState.videoUri != null || uiState.cues.isNotEmpty(),
                        isCompactWidth = isCompactHeader,
                        onAspectRatioChange = viewModel::setAspectRatio,
                        onToggleLanguage = viewModel::toggleLanguage,
                        onToggleTheme = viewModel::toggleTheme,
                        onOpenApiSheet = { viewModel.setShowApiSheet(true) },
                        onOpenExportSheet = { viewModel.setShowExportSheet(true) },
                    )
                    HorizontalDivider(color = colors.borderSubtle)

                    if (isWideTablet) {
                        // Tablet / Landscape Side-by-Side Layout
                        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            VideoStage(
                                language = uiState.language,
                                videoUri = uiState.videoUri,
                                videoFileName = uiState.videoFileName,
                                videoDurationSec = uiState.videoDurationSec,
                                cues = uiState.cues,
                                style = uiState.style,
                                aspectRatio = uiState.aspectRatio,
                                fitMode = uiState.fitMode,
                                showSafeZone = uiState.showSafeZone,
                                isFullscreen = false,
                                canUndo = uiState.canUndo,
                                canRedo = uiState.canRedo,
                                seekEvent = seekEvent,
                                resolveTypeface = viewModel::resolveTypeface,
                                onVideoSelected = viewModel::onVideoSelected,
                                onFitModeChange = viewModel::setFitMode,
                                onToggleSafeZone = viewModel::toggleSafeZone,
                                onToggleFullscreen = { viewModel.setFullscreen(true) },
                                onUndo = viewModel::undo,
                                onRedo = viewModel::redo,
                                onPositionChange = { x, y ->
                                    viewModel.patchStyle("style:position") { it.copy(posX = x, posY = y) }
                                },
                                onPlaybackTimeChanged = viewModel::onPlaybackTimeChanged,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )

                            VerticalDivider(color = colors.borderSubtle)

                            InspectorPanel(
                                uiState = uiState,
                                editorTimeSec = editorTimeSec,
                                isMobilePortrait = false,
                                viewModel = viewModel,
                                modifier = Modifier
                                    .width(400.dp)
                                    .fillMaxHeight()
                                    .background(colors.bgSurface),
                            )
                        }
                    } else {
                        // Mobile Portrait Layout: Expandable VideoStage + Collapsible Docked Inspector
                        val minimized = uiState.isPanelMinimized

                        VideoStage(
                            language = uiState.language,
                            videoUri = uiState.videoUri,
                            videoFileName = uiState.videoFileName,
                            videoDurationSec = uiState.videoDurationSec,
                            cues = uiState.cues,
                            style = uiState.style,
                            aspectRatio = uiState.aspectRatio,
                            fitMode = uiState.fitMode,
                            showSafeZone = uiState.showSafeZone,
                            isFullscreen = false,
                            canUndo = uiState.canUndo,
                            canRedo = uiState.canRedo,
                            seekEvent = seekEvent,
                            resolveTypeface = viewModel::resolveTypeface,
                            onVideoSelected = viewModel::onVideoSelected,
                            onFitModeChange = viewModel::setFitMode,
                            onToggleSafeZone = viewModel::toggleSafeZone,
                            onToggleFullscreen = { viewModel.setFullscreen(true) },
                            onUndo = viewModel::undo,
                            onRedo = viewModel::redo,
                            onPositionChange = { x, y ->
                                viewModel.patchStyle("style:position") { it.copy(posX = x, posY = y) }
                            },
                            onPlaybackTimeChanged = viewModel::onPlaybackTimeChanged,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(if (minimized) 1f else 0.45f),
                        )

                        HorizontalDivider(color = colors.borderSubtle)

                        InspectorPanel(
                            uiState = uiState,
                            editorTimeSec = editorTimeSec,
                            isMobilePortrait = true,
                            viewModel = viewModel,
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (minimized) Modifier else Modifier.weight(0.55f))
                                .background(colors.bgSurface),
                        )
                    }
                }
            }
        }

        // Bottom Sheets
        if (uiState.showApiSheet) {
            ApiSettingsSheet(
                language = uiState.language,
                apiKeys = uiState.apiKeys,
                poolSettings = uiState.poolSettings,
                onDismiss = { viewModel.setShowApiSheet(false) },
                onApiKeysChange = viewModel::updateApiKeys,
                onPoolSettingsChange = viewModel::updatePoolSettings,
                onAddSingleKey = viewModel::addSingleKey,
                onImportBulkKeys = viewModel::importBulkKeys,
                onTestKey = viewModel::testSingleKey,
            )
        }

        if (uiState.showExportSheet) {
            ExportSheet(
                language = uiState.language,
                hasVideo = uiState.videoUri != null,
                hasCues = uiState.cues.isNotEmpty(),
                baseName = uiState.videoFileName ?: "subooli-subtitles",
                aspectRatio = uiState.aspectRatio,
                fitMode = uiState.fitMode,
                sourceMeta = uiState.sourceVideoMetadata,
                isInspecting = uiState.isInspectingVideo,
                isExporting = uiState.isExporting,
                exportProgress = uiState.exportProgress,
                exportError = uiState.exportError,
                lastExportedResult = uiState.lastExportedResult,
                onDismiss = { viewModel.setShowExportSheet(false) },
                onStartExport = viewModel::startExport,
                onCancelExport = viewModel::cancelExport,
                onGenerateSrt = viewModel::generateSrtContent,
                onGenerateVtt = viewModel::generateVttContent,
                onNotify = { msg -> viewModel.showToast(msg, ToastTone.SUCCESS) },
            )
        }

        // Toast Notification positioned cleanly above mobile docked tab bar
        AnimatedVisibility(
            visible = uiState.toast != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 72.dp, start = 16.dp, end = 16.dp),
        ) {
            val toast = uiState.toast
            if (toast != null) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.bgElevated)
                        .border(1.dp, colors.borderStrong, RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val (icon, tint) = when (toast.tone) {
                        ToastTone.SUCCESS -> Icons.Rounded.CheckCircle to colors.success
                        ToastTone.ERROR -> Icons.Rounded.ErrorOutline to colors.danger
                        ToastTone.INFO -> Icons.Rounded.Info to colors.accent
                    }
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = toast.message,
                        color = colors.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun InspectorPanel(
    uiState: SubooliUiState,
    editorTimeSec: Double,
    isMobilePortrait: Boolean,
    viewModel: SubooliViewModel,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSubooliColors.current
    val density = LocalDensity.current
    val isFa = uiState.language == AppLanguage.FA
    val minimized = isMobilePortrait && uiState.isPanelMinimized
    val swipeThresholdPx = with(density) { 28.dp.toPx() }

    Column(modifier = modifier) {
        // Mobile-only Minimal Centered Grab Handle (swipe down/up or tap to toggle; NO chevron button!)
        if (isMobilePortrait) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(22.dp)
                    .clickable { viewModel.setPanelMinimized(!uiState.isPanelMinimized) }
                    .pointerInput(uiState.isPanelMinimized) {
                        var totalDrag = 0f
                        var handled = false
                        detectVerticalDragGestures(
                            onDragStart = {
                                totalDrag = 0f
                                handled = false
                            },
                            onVerticalDrag = { _, dragAmount ->
                                if (handled) return@detectVerticalDragGestures
                                totalDrag += dragAmount
                                if (totalDrag > swipeThresholdPx && !uiState.isPanelMinimized) {
                                    handled = true
                                    viewModel.setPanelMinimized(true)
                                } else if (totalDrag < -swipeThresholdPx && uiState.isPanelMinimized) {
                                    handled = true
                                    viewModel.setPanelMinimized(false)
                                }
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 36.dp, height = 4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(colors.borderStrong),
                )
            }
        }

        // Full-Width 4-Tab Bar (smart active-tab click minimizes on mobile portrait)
        val tabDefs = listOf(
            Triple(StudioTab.GENERATE, if (isFa) "هوش مصنوعی" else "AI", Icons.Rounded.AutoAwesome),
            Triple(StudioTab.SUBTITLES, if (isFa) "زیرنویس" else "Subtitles", Icons.Rounded.ClosedCaption),
            Triple(StudioTab.STYLE, if (isFa) "استایل" else "Style", Icons.Rounded.Palette),
            Triple(StudioTab.FONTS, if (isFa) "فونت‌ها" else "Fonts", Icons.Rounded.FontDownload),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .background(colors.bgSurface),
        ) {
            tabDefs.forEach { (tab, label, icon) ->
                val isSelected = uiState.activeTab == tab
                InspectorTabItem(
                    label = label,
                    icon = icon,
                    selected = isSelected,
                    minimized = minimized,
                    onClick = {
                        if (isMobilePortrait) {
                            when {
                                uiState.isPanelMinimized -> {
                                    viewModel.setActiveTab(tab)
                                    viewModel.setPanelMinimized(false)
                                }
                                uiState.activeTab == tab -> {
                                    viewModel.setPanelMinimized(true)
                                }
                                else -> {
                                    viewModel.setActiveTab(tab)
                                }
                            }
                        } else {
                            viewModel.setActiveTab(tab)
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (!minimized) {
            HorizontalDivider(color = colors.borderSubtle)

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when (uiState.activeTab) {
                    StudioTab.GENERATE -> GenerateTab(
                        language = uiState.language,
                        hasVideo = uiState.videoUri != null,
                        isCurrentVideoCached = uiState.isCurrentVideoCached,
                        activeCheckpoint = uiState.activeCheckpoint,
                        apiKeys = uiState.apiKeys,
                        availableModels = uiState.availableModels,
                        isFetchingModels = uiState.isFetchingModels,
                        config = uiState.genConfig,
                        isGenerating = uiState.isGenerating,
                        progress = uiState.genProgress,
                        lastKeyEvent = uiState.lastKeyEvent,
                        errorMessage = uiState.genError,
                        onConfigChange = viewModel::updateGenConfig,
                        onFetchModels = viewModel::fetchModels,
                        onOpenApiSheet = { viewModel.setShowApiSheet(true) },
                        onGenerate = viewModel::startGeneration,
                        onCancelGenerate = viewModel::cancelGeneration,
                    )

                    StudioTab.SUBTITLES -> SubtitleEditorTab(
                        language = uiState.language,
                        cues = uiState.cues,
                        currentTimeSec = editorTimeSec,
                        maxWordsPerLine = uiState.style.maxWordsPerLine,
                        activeCacheEntry = uiState.activeCacheEntry,
                        hasVideo = uiState.videoUri != null,
                        onCuesChange = viewModel::updateCues,
                        onSeekTo = viewModel::seekTo,
                        onClearCache = viewModel::clearActiveCache,
                    )

                    StudioTab.STYLE -> StyleTab(
                        language = uiState.language,
                        style = uiState.style,
                        customFonts = uiState.customFonts,
                        onApplyPreset = viewModel::applyStylePreset,
                        onPatchStyle = viewModel::patchStyle,
                    )

                    StudioTab.FONTS -> FontsTab(
                        language = uiState.language,
                        activeFontFamily = uiState.style.fontFamily,
                        customFonts = uiState.customFonts,
                        cacheBytes = uiState.fontsCacheBytes,
                        resolveTypeface = viewModel::resolveTypeface,
                        onImportFont = viewModel::importCustomFont,
                        onSelectFont = { family ->
                            viewModel.patchStyle(null) { it.copy(fontFamily = family) }
                        },
                        onDeleteFont = viewModel::deleteCustomFont,
                    )
                }
            }
        }
    }
}

@Composable
private fun InspectorTabItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    minimized: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSubooliColors.current
    val highlight = selected && !minimized

    Box(
        modifier = modifier
            .fillMaxHeight()
            .background(if (highlight) colors.accentSoft.copy(alpha = 0.35f) else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (highlight) colors.accent else colors.textSecondary,
                modifier = Modifier.size(14.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                color = if (highlight) colors.accent else if (selected) colors.textPrimary else colors.textSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (highlight) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp)
                    .height(2.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(colors.accent),
            )
        }
    }
}
