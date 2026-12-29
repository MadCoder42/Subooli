package com.subooli.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subooli.app.data.GeminiApiClient
import com.subooli.app.model.ApiKeyItem
import com.subooli.app.model.AppLanguage
import com.subooli.app.model.GeminiModelInfo
import com.subooli.app.model.KeyEventType
import com.subooli.app.model.KeyExecutionEvent
import com.subooli.app.model.TranscriptionCheckpoint
import com.subooli.app.model.TranscriptionConfig
import com.subooli.app.model.TranscriptionMode
import com.subooli.app.model.TranscriptionProgress
import com.subooli.app.model.TranscriptionStage
import com.subooli.app.model.TranslationTone
import com.subooli.app.ui.theme.LocalSubooliColors
import kotlin.math.roundToInt

@Composable
fun GenerateTab(
    language: AppLanguage,
    hasVideo: Boolean,
    isCurrentVideoCached: Boolean,
    activeCheckpoint: TranscriptionCheckpoint?,
    apiKeys: List<ApiKeyItem>,
    availableModels: List<GeminiModelInfo>,
    isFetchingModels: Boolean,
    config: TranscriptionConfig,
    isGenerating: Boolean,
    progress: TranscriptionProgress?,
    lastKeyEvent: KeyExecutionEvent?,
    errorMessage: String?,
    onConfigChange: (TranscriptionConfig) -> Unit,
    onFetchModels: () -> Unit,
    onOpenApiSheet: () -> Unit,
    onGenerate: (forceRestart: Boolean) -> Unit,
    onCancelGenerate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSubooliColors.current
    val isFa = language == AppLanguage.FA
    val enabledKeysCount = apiKeys.count { it.enabled }

    var customModelMode by remember { mutableStateOf(false) }
    var modelDropdownOpen by remember { mutableStateOf(false) }
    var srcLangOpen by remember { mutableStateOf(false) }
    var targetLangOpen by remember { mutableStateOf(false) }

    val modelOptions = remember(availableModels, isFa) {
        if (availableModels.isNotEmpty()) {
            availableModels
        } else {
            listOf(
                GeminiModelInfo(GeminiApiClient.DEFAULT_GEMINI_MODEL, if (isFa) "پیش‌فرض" else "Default"),
                GeminiModelInfo("gemini-flash-latest", "Gemini Flash Latest"),
                GeminiModelInfo("gemini-2.5-flash", "Gemini 2.5 Flash"),
                GeminiModelInfo("gemini-2.5-pro", "Gemini 2.5 Pro"),
                GeminiModelInfo("gemini-2.0-flash", "Gemini 2.0 Flash"),
            )
        }
    }

    val hasIncompleteCheckpoint = !isGenerating &&
        activeCheckpoint != null &&
        activeCheckpoint.completedChunks > 0 &&
        activeCheckpoint.completedChunks < activeCheckpoint.totalChunks

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
    ) {
        // Missing API Key banner
        if (enabledKeysCount == 0) {
            Box(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.accentSoft)
                        .border(1.dp, colors.accent.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Key,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(18.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isFa) "کلید API جمنای تنظیم نشده است" else "No Gemini API key configured",
                            color = colors.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = if (isFa) "برای تولید زیرنویس حداقل یک کلید اضافه کنید." else "Add at least one API key to generate subtitles.",
                            color = colors.textSecondary,
                            fontSize = 11.sp,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.accent)
                            .clickable(onClick = onOpenApiSheet)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = if (isFa) "تنظیم" else "Add Key",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            HorizontalDivider(color = colors.borderSubtle)
        }

        // Model selection
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (isFa) "مدل هوش مصنوعی Gemini" else "Gemini AI Model",
                    color = colors.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = if (customModelMode) {
                            if (isFa) "لیست" else "List"
                        } else {
                            if (isFa) "مدل دلخواه" else "Custom"
                        },
                        color = colors.textSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { customModelMode = !customModelMode }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                    )

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(colors.bgElevated)
                            .border(1.dp, colors.borderSubtle, RoundedCornerShape(7.dp))
                            .clickable(enabled = !isFetchingModels) {
                                if (enabledKeysCount == 0) onOpenApiSheet() else onFetchModels()
                            }
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (isFetchingModels) {
                            CircularProgressIndicator(
                                strokeWidth = 1.8.dp,
                                color = colors.accent,
                                modifier = Modifier.size(12.dp),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                tint = colors.textSecondary,
                                modifier = Modifier.size(13.dp),
                            )
                        }
                        Text(
                            text = buildString {
                                append(if (isFa) "دریافت مدل‌ها" else "Fetch Models")
                                if (availableModels.isNotEmpty()) append(" (${availableModels.size})")
                            },
                            color = colors.textPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }

            if (customModelMode) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(38.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(colors.bgElevated)
                            .border(1.dp, colors.borderSubtle, RoundedCornerShape(9.dp))
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        BasicTextField(
                            value = config.model,
                            onValueChange = { onConfigChange(config.copy(model = it.trim())) },
                            singleLine = true,
                            cursorBrush = SolidColor(colors.accent),
                            textStyle = TextStyle(
                                color = colors.textPrimary,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            } else {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Box {
                        val selectedLabel = remember(config.model, modelOptions, isFa) {
                            if (config.model == GeminiApiClient.DEFAULT_GEMINI_MODEL) {
                                "${config.model} (${if (isFa) "پیش‌فرض" else "Default"})"
                            } else {
                                val found = modelOptions.firstOrNull { it.id == config.model }
                                if (found != null && found.displayName.isNotBlank() && found.displayName != found.id) {
                                    "${found.id} (${found.displayName})"
                                } else {
                                    config.model
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(38.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(colors.bgElevated)
                                .border(1.dp, colors.borderSubtle, RoundedCornerShape(9.dp))
                                .clickable { modelDropdownOpen = true }
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = selectedLabel,
                                color = colors.textPrimary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = null,
                                tint = colors.textSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                        }

                        DropdownMenu(
                            expanded = modelDropdownOpen,
                            onDismissRequest = { modelDropdownOpen = false },
                            containerColor = colors.bgElevated,
                        ) {
                            modelOptions.forEach { m ->
                                val label = if (m.id == GeminiApiClient.DEFAULT_GEMINI_MODEL) {
                                    "${m.id} (${if (isFa) "پیش‌فرض" else "Default"})"
                                } else if (m.displayName.isNotBlank() && m.displayName != m.id) {
                                    "${m.id} (${m.displayName})"
                                } else {
                                    m.id
                                }
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = label,
                                            color = colors.textPrimary,
                                            fontSize = 12.sp,
                                        )
                                    },
                                    onClick = {
                                        modelDropdownOpen = false
                                        onConfigChange(config.copy(model = m.id))
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = colors.borderSubtle)

        // Mode, Languages, Tone
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Verbatim vs Translate
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (isFa) "حالت تولید زیرنویس" else "Subtitle Mode",
                    color = colors.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(9.dp))
                        .background(colors.bgElevated)
                        .border(1.dp, colors.borderSubtle, RoundedCornerShape(9.dp))
                        .padding(2.dp),
                ) {
                    ModeSegment(
                        label = if (isFa) "عین گفتار" else "Verbatim",
                        icon = Icons.Rounded.Description,
                        selected = config.mode == TranscriptionMode.TRANSCRIBE,
                        onClick = { onConfigChange(config.copy(mode = TranscriptionMode.TRANSCRIBE)) },
                        modifier = Modifier.weight(1f),
                    )
                    ModeSegment(
                        label = if (isFa) "ترجمه هوشمند" else "Translate",
                        icon = Icons.Rounded.Translate,
                        selected = config.mode == TranscriptionMode.TRANSLATE,
                        onClick = { onConfigChange(config.copy(mode = TranscriptionMode.TRANSLATE)) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Source Language, Target Language & Tone when Translate
            if (config.mode == TranscriptionMode.TRANSLATE) {
                LanguageDropdownRow(
                    label = if (isFa) "زبان گفتار ویدیو" else "Spoken Language",
                    selectedCode = config.sourceLanguage,
                    includeAuto = true,
                    isFa = isFa,
                    expanded = srcLangOpen,
                    onExpandedChange = { srcLangOpen = it },
                    onSelect = { code -> onConfigChange(config.copy(sourceLanguage = code)) },
                )

                LanguageDropdownRow(
                    label = if (isFa) "زبان مقصد ترجمه" else "Target Language",
                    selectedCode = config.targetLanguage,
                    includeAuto = false,
                    isFa = isFa,
                    expanded = targetLangOpen,
                    onExpandedChange = { targetLangOpen = it },
                    onSelect = { code -> onConfigChange(config.copy(targetLanguage = code)) },
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = if (isFa) "لحن ترجمه" else "Translation Tone",
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(9.dp))
                            .background(colors.bgElevated)
                            .border(1.dp, colors.borderSubtle, RoundedCornerShape(9.dp))
                            .padding(2.dp),
                    ) {
                        listOf(
                            Triple(TranslationTone.COLLOQUIAL, "محاوره‌ای و روان", "Colloquial"),
                            Triple(TranslationTone.FORMAL, "رسمی و استاندارد", "Formal"),
                        ).forEach { (tone, fa, en) ->
                            val selected = config.tone == tone
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(32.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (selected) colors.bgSurface else Color.Transparent)
                                    .clickable { onConfigChange(config.copy(tone = tone)) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (isFa) fa else en,
                                    color = if (selected) colors.textPrimary else colors.textSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                )
                            }
                        }
                    }
                }
            }

            // Chunk Duration (1 min High -> 2 min Medium -> 3 min Low)
            val chunkMinutes = ((if (config.chunkDurationSec > 0) config.chunkDurationSec else GeminiApiClient.DEFAULT_CHUNK_DURATION_SEC) / 60f)
                .roundToInt()
                .coerceIn(1, 3)
            val (accuracyText, accuracyColor) = when (chunkMinutes) {
                1 -> (if (isFa) "۱ دقیقه · دقت بالا" else "1 min · High accuracy") to colors.success
                2 -> (if (isFa) "۲ دقیقه · دقت متوسط" else "2 min · Medium accuracy") to colors.warning
                else -> (if (isFa) "۳ دقیقه · دقت کم" else "3 min · Low accuracy") to colors.danger
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = if (isFa) "مدت زمان هر قطعه (Chunk)" else "Chunk Duration",
                            color = colors.textSecondary,
                            fontSize = 12.sp,
                        )
                    }
                    Text(
                        text = accuracyText,
                        color = accuracyColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                Slider(
                    value = chunkMinutes.toFloat(),
                    onValueChange = { value ->
                        val nextMin = value.roundToInt().coerceIn(1, 3)
                        onConfigChange(config.copy(chunkDurationSec = nextMin * 60))
                    },
                    valueRange = 1f..3f,
                    steps = 1,
                    colors = SliderDefaults.colors(
                        thumbColor = colors.accent,
                        activeTrackColor = colors.accent,
                        inactiveTrackColor = colors.bgHover,
                    ),
                    modifier = Modifier.height(28.dp),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    listOf(
                        Triple(1, "۱ دقیقه (دقت بالا)", "1m (High)"),
                        Triple(2, "۲ دقیقه (متوسط)", "2m (Medium)"),
                        Triple(3, "۳ دقیقه (دقت کم)", "3m (Low)"),
                    ).forEachIndexed { idx, (minVal, faLabel, enLabel) ->
                        val selected = chunkMinutes == minVal
                        Text(
                            text = if (isFa) faLabel else enLabel,
                            color = if (selected) colors.textPrimary else colors.textMuted,
                            fontSize = 10.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            textAlign = when (idx) {
                                0 -> TextAlign.Start
                                1 -> TextAlign.Center
                                else -> TextAlign.End
                            },
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    onConfigChange(config.copy(chunkDurationSec = minVal * 60))
                                },
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = colors.borderSubtle)

        // CTA, Resumable Checkpoint, Progress & Errors
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Incomplete Checkpoint Banner
            if (hasIncompleteCheckpoint && activeCheckpoint != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.bgElevated)
                        .border(1.dp, colors.borderStrong, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = if (isFa) {
                                "${activeCheckpoint.completedChunks} از ${activeCheckpoint.totalChunks} قطعه ذخیره شده است"
                            } else {
                                "${activeCheckpoint.completedChunks} of ${activeCheckpoint.totalChunks} chunks saved"
                            },
                            color = colors.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    if (!activeCheckpoint.lastError.isNullOrBlank()) {
                        Text(
                            text = activeCheckpoint.lastError,
                            color = colors.textSecondary,
                            fontSize = 11.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!hasVideo) {
                        Text(
                            text = if (isFa) {
                                "برای ادامه تولید، همان ویدیو را دوباره انتخاب کنید."
                            } else {
                                "Re-select the same video to resume generation."
                            },
                            color = colors.textMuted,
                            fontSize = 11.sp,
                        )
                    }
                }
            }

            // Primary CTA + Cancel button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val ctaEnabled = !isGenerating && hasVideo
                val ctaLabel = when {
                    isGenerating -> if (isFa) "در حال تولید زیرنویس..." else "Generating Subtitles..."
                    hasIncompleteCheckpoint && activeCheckpoint != null -> if (isFa) {
                        "ادامه از قطعه ${activeCheckpoint.completedChunks + 1} از ${activeCheckpoint.totalChunks}"
                    } else {
                        "Resume from chunk ${activeCheckpoint.completedChunks + 1} of ${activeCheckpoint.totalChunks}"
                    }
                    isCurrentVideoCached -> if (isFa) "تولید مجدد زیرنویس" else "Regenerate Subtitles"
                    else -> if (isFa) "تولید زیرنویس هوشمند" else "Generate Subtitles"
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .alpha(if (ctaEnabled) 1f else 0.45f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Brush.linearGradient(listOf(colors.accent, colors.accent2)))
                        .clickable(enabled = ctaEnabled) { onGenerate(false) }
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = ctaLabel,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (isGenerating) {
                    Row(
                        modifier = Modifier
                            .height(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.danger.copy(alpha = 0.14f))
                            .border(1.dp, colors.danger.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                            .clickable(onClick = onCancelGenerate)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = null,
                            tint = colors.danger,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = if (isFa) "لغو" else "Cancel",
                            color = colors.danger,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            // Secondary Start Over button when incomplete checkpoint exists
            if (hasIncompleteCheckpoint) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .alpha(if (hasVideo) 1f else 0.4f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = hasVideo) { onGenerate(true) },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(modifier = Modifier.size(4.dp))
                    Text(
                        text = if (isFa) "شروع از ابتدا" else "Start Over",
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            } else if (isCurrentVideoCached && !isGenerating) {
                Text(
                    text = if (isFa) {
                        "زیرنویس‌های کش‌شده برای این ویدیو بارگذاری شده است."
                    } else {
                        "Cached subtitles are already loaded for this video."
                    },
                    color = colors.textSecondary,
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else if (!hasVideo) {
                Text(
                    text = if (isFa) {
                        "ابتدا ویدیوی خود را از نوار بالای پیش‌نمایش انتخاب کنید."
                    } else {
                        "Select a video on the stage above to begin."
                    },
                    color = colors.textMuted,
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // Live Progress Box
            if (progress != null) {
                val pct = (if (progress.progress <= 1f) progress.progress * 100f else progress.progress)
                    .roundToInt()
                    .coerceIn(0, 100)
                val stageText = when (progress.stage) {
                    TranscriptionStage.EXTRACTING -> if (isFa) "استخراج صدای ویدیو..." else "Extracting audio..."
                    TranscriptionStage.TRANSCRIBING -> if (isFa) "در حال پردازش با Gemini..." else "Processing with Gemini..."
                    TranscriptionStage.PROCESSING -> if (isFa) "تنظیم زمان‌بندی کلمه‌به‌کلمه..." else "Aligning word timestamps..."
                    TranscriptionStage.DONE -> if (isFa) "تکمیل شد" else "Complete"
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.bgElevated)
                        .border(1.dp, colors.borderSubtle, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            if (progress.stage == TranscriptionStage.DONE) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = colors.success,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                            Text(
                                text = buildString {
                                    append(stageText)
                                    if (progress.totalChunks != null && progress.totalChunks > 1 && progress.chunkIndex != null) {
                                        append(
                                            if (isFa) " (قطعه ${progress.chunkIndex} از ${progress.totalChunks})"
                                            else " (Chunk ${progress.chunkIndex}/${progress.totalChunks})"
                                        )
                                    }
                                },
                                color = colors.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = "$pct%",
                            color = if (progress.isRetrying) colors.warning else colors.accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    LinearProgressIndicator(
                        progress = { (pct / 100f).coerceIn(0.04f, 1f) },
                        color = if (progress.isRetrying) colors.warning else colors.accent,
                        trackColor = colors.bgSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                    )

                    if (progress.isRetrying) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.warning.copy(alpha = 0.12f))
                                .border(1.dp, colors.warning.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = colors.warning,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = if (isFa) {
                                    "تلاش مجدد (${progress.retryAttempt ?: 1} از ${progress.maxRetries ?: 3}) تا ${progress.retryCountdownSec ?: 0} ثانیه دیگر..."
                                } else {
                                    "Retrying (${progress.retryAttempt ?: 1}/${progress.maxRetries ?: 3}) in ${progress.retryCountdownSec ?: 0}s..."
                                },
                                color = colors.warning,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }

                    if (!progress.activeKeyLabel.isNullOrBlank()) {
                        Text(
                            text = (if (isFa) "کلید فعال: " else "Active key: ") + progress.activeKeyLabel,
                            color = colors.textSecondary,
                            fontSize = 11.sp,
                        )
                    }

                    if (lastKeyEvent != null &&
                        (lastKeyEvent.type == KeyEventType.FALLBACK || lastKeyEvent.type == KeyEventType.RATE_LIMIT)
                    ) {
                        Text(
                            text = "${lastKeyEvent.keyLabel}: ${lastKeyEvent.message}",
                            color = colors.warning,
                            fontSize = 11.sp,
                        )
                    }
                }
            }

            // Error Box
            if (!errorMessage.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.danger.copy(alpha = 0.10f))
                        .border(1.dp, colors.danger.copy(alpha = 0.30f), RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = colors.danger,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = errorMessage,
                        color = colors.danger,
                        fontSize = 12.sp,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun ModeSegment(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSubooliColors.current
    Row(
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(if (selected) colors.bgSurface else Color.Transparent)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) colors.textPrimary else colors.textSecondary,
            modifier = Modifier.size(14.dp),
        )
        Spacer(modifier = Modifier.size(5.dp))
        Text(
            text = label,
            color = if (selected) colors.textPrimary else colors.textSecondary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        )
    }
}

@Composable
private fun LanguageDropdownRow(
    label: String,
    selectedCode: String,
    includeAuto: Boolean,
    isFa: Boolean,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSelect: (String) -> Unit,
) {
    val colors = LocalSubooliColors.current
    val options = remember(includeAuto) {
        if (includeAuto) GeminiApiClient.SUPPORTED_LANGUAGES
        else GeminiApiClient.SUPPORTED_LANGUAGES.filter { it.code != "auto" }
    }
    val selected = options.firstOrNull { it.code == selectedCode } ?: options.first()

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(text = label, color = colors.textSecondary, fontSize = 12.sp)
        Box {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(colors.bgElevated)
                    .border(1.dp, colors.borderSubtle, RoundedCornerShape(9.dp))
                    .clickable { onExpandedChange(true) }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (isFa) selected.nameFa else selected.nameEn,
                    color = colors.textPrimary,
                    fontSize = 12.sp,
                )
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { onExpandedChange(false) },
                containerColor = colors.bgElevated,
            ) {
                options.forEach { langOpt ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = if (isFa) langOpt.nameFa else langOpt.nameEn,
                                color = colors.textPrimary,
                                fontSize = 12.sp,
                            )
                        },
                        onClick = {
                            onExpandedChange(false)
                            onSelect(langOpt.code)
                        },
                    )
                }
            }
        }
    }
}
