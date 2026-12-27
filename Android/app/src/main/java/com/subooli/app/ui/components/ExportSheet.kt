package com.subooli.app.ui.components

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subooli.app.engine.ExportResult
import com.subooli.app.model.AppLanguage
import com.subooli.app.model.AspectRatioMode
import com.subooli.app.model.ExportPhase
import com.subooli.app.model.ExportProgress
import com.subooli.app.model.ExportQuality
import com.subooli.app.model.ExportResolution
import com.subooli.app.model.SourceVideoMetadata
import com.subooli.app.model.VideoFitMode
import com.subooli.app.ui.theme.LocalSubooliColors
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private fun formatFps(fps: Double): String {
    if (!fps.isFinite() || fps <= 0.0) return "—"
    val rounded = fps.roundToInt()
    return if (abs(fps - rounded) < 0.08) rounded.toString() else String.format(Locale.US, "%.2f", fps)
}

private fun formatBitrate(bps: Long): String {
    if (bps <= 0L) return ""
    return if (bps < 1_000_000L) "${bps / 1000L} kbps"
    else String.format(Locale.US, "%.1f Mbps", bps / 1_000_000.0)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportSheet(
    language: AppLanguage,
    hasVideo: Boolean,
    hasCues: Boolean,
    baseName: String,
    aspectRatio: AspectRatioMode,
    fitMode: VideoFitMode,
    sourceMeta: SourceVideoMetadata?,
    isInspecting: Boolean,
    isExporting: Boolean,
    exportProgress: ExportProgress?,
    exportError: String?,
    lastExportedResult: ExportResult?,
    onDismiss: () -> Unit,
    onStartExport: (ExportResolution, ExportQuality) -> Unit,
    onCancelExport: () -> Unit,
    onGenerateSrt: () -> String,
    onGenerateVtt: () -> String,
    onNotify: (String) -> Unit,
) {
    val colors = LocalSubooliColors.current
    val context = LocalContext.current
    val isFa = language == AppLanguage.FA
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var resolution by remember { mutableStateOf(ExportResolution.ORIGINAL) }
    var quality by remember { mutableStateOf(ExportQuality.ORIGINAL) }

    val srtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/x-subrip"),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(onGenerateSrt().toByteArray(Charsets.UTF_8))
                }
            }.onSuccess {
                onNotify(if (isFa) "فایل SRT ذخیره شد" else "Saved SRT file")
            }
        }
    }

    val vttLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/vtt"),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(onGenerateVtt().toByteArray(Charsets.UTF_8))
                }
            }.onSuccess {
                onNotify(if (isFa) "فایل VTT ذخیره شد" else "Saved VTT file")
            }
        }
    }

    val specSummary = remember(sourceMeta, isFa) {
        if (sourceMeta == null) ""
        else buildList {
            if (sourceMeta.width > 0 && sourceMeta.height > 0) add("${sourceMeta.width}×${sourceMeta.height}")
            if (sourceMeta.fps > 0.0) add("${formatFps(sourceMeta.fps)} fps")
            if (sourceMeta.videoBitrate > 0L) add(formatBitrate(sourceMeta.videoBitrate))
            if (sourceMeta.hasAudio) {
                val codec = (sourceMeta.audioCodec ?: "Audio").uppercase(Locale.US)
                val kbps = if (sourceMeta.audioBitrate > 0L) " ${sourceMeta.audioBitrate / 1000L} kbps" else ""
                add("$codec$kbps")
            } else {
                add(if (isFa) "بدون صدا" else "No audio")
            }
        }.joinToString(" · ")
    }

    val aspectLabel = if (aspectRatio == AspectRatioMode.PORTRAIT_9_16) "9:16" else "16:9"
    val fitLabel = when (fitMode) {
        VideoFitMode.COVER -> if (isFa) "پر" else "Cover"
        VideoFitMode.CONTAIN -> if (isFa) "کامل" else "Fit"
        VideoFitMode.BLUR -> if (isFa) "تار" else "Blur"
    }

    ModalBottomSheet(
        onDismissRequest = { if (!isExporting) onDismiss() },
        sheetState = sheetState,
        containerColor = colors.bgSurface,
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState()),
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (isFa) "خروجی ویدیو و زیرنویس" else "Export Video & Subtitles",
                    color = colors.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .alpha(if (isExporting) 0.35f else 1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = !isExporting, onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = if (isFa) "بستن" else "Close",
                        tint = colors.textSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            HorizontalDivider(color = colors.borderSubtle)

            // Video Export Section
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Movie,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(17.dp),
                        )
                        Text(
                            text = if (isFa) "ویدیو با زیرنویس چسبیده (MP4)" else "Burned-in Video (MP4)",
                            color = colors.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Text(
                        text = "$aspectLabel · $fitLabel",
                        color = colors.textSecondary,
                        fontSize = 11.sp,
                    )
                }

                // Source Specs Row
                if (hasVideo && (isInspecting || specSummary.isNotEmpty())) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(9.dp))
                            .background(colors.bgElevated.copy(alpha = 0.65f))
                            .border(1.dp, colors.borderSubtle, RoundedCornerShape(9.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = colors.textMuted,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = if (isFa) "ویدیوی اصلی" else "Source",
                                color = colors.textMuted,
                                fontSize = 11.sp,
                            )
                        }
                        if (isInspecting) {
                            Text(
                                text = if (isFa) "در حال بررسی..." else "Inspecting...",
                                color = colors.textMuted,
                                fontSize = 11.sp,
                            )
                        } else {
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Text(
                                    text = specSummary,
                                    color = colors.textPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                // Resolution Toggle
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = if (isFa) "رزولوشن خروجی" else "Export Resolution",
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
                            ExportResolution.ORIGINAL to (if (isFa) "اصلی" else "Original"),
                            ExportResolution.P1080 to "1080p",
                            ExportResolution.P720 to "720p",
                        ).forEach { (resOpt, label) ->
                            val selected = resolution == resOpt
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (selected) colors.bgSurface else Color.Transparent)
                                    .clickable(enabled = !isExporting) { resolution = resOpt },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    color = if (selected) colors.textPrimary else colors.textSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                )
                            }
                        }
                    }
                }

                // Quality / Bitrate Toggle
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = if (isFa) "کیفیت و بیت‌ریت" else "Quality & Bitrate",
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
                            ExportQuality.ORIGINAL to (if (isFa) "مطابق اصلی" else "Match Original"),
                            ExportQuality.HIGH to (if (isFa) "بالا" else "High"),
                            ExportQuality.COMPACT to (if (isFa) "کم‌حجم" else "Compact"),
                        ).forEach { (qualOpt, label) ->
                            val selected = quality == qualOpt
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (selected) colors.bgSurface else Color.Transparent)
                                    .clickable(enabled = !isExporting) { quality = qualOpt },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    color = if (selected) colors.textPrimary else colors.textSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                )
                            }
                        }
                    }
                    Text(
                        text = if (isFa) {
                            "نرخ فریم اصلی حفظ می‌شود و صدا بدون افت کیفیت و با بیت‌ریت اصلی کپی می‌شود."
                        } else {
                            "Original frame rate is preserved and audio is copied losslessly without re-encoding."
                        },
                        color = colors.textMuted,
                        fontSize = 11.sp,
                    )
                }

                // Progress bar
                if (exportProgress != null) {
                    val pct = (if (exportProgress.progress <= 1f) exportProgress.progress * 100f else exportProgress.progress)
                        .roundToInt()
                        .coerceIn(0, 100)
                    val phaseLabel = when (exportProgress.phase) {
                        ExportPhase.PREPARING -> if (isFa) "آماده‌سازی ویدیو..." else "Preparing video..."
                        ExportPhase.RENDERING -> if (isFa) "رندر و کدگذاری سخت‌افزاری MP4..." else "Hardware rendering MP4..."
                        ExportPhase.FINALIZING -> if (isFa) "ذخیره در گالری..." else "Saving to Gallery..."
                        ExportPhase.DONE -> if (isFa) "ذخیره شد!" else "Saved to Gallery!"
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
                            ) {
                                if (exportProgress.phase == ExportPhase.DONE) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = colors.success,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                                Text(
                                    text = phaseLabel,
                                    color = colors.textPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                            Text(
                                text = "$pct%",
                                color = colors.accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        LinearProgressIndicator(
                            progress = { (pct / 100f).coerceIn(0.03f, 1f) },
                            color = colors.accent,
                            trackColor = colors.bgSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                        )
                    }
                }

                // Error box
                if (!exportError.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.danger.copy(alpha = 0.10f))
                            .border(1.dp, colors.danger.copy(alpha = 0.30f), RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = colors.danger,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(text = exportError, color = colors.danger, fontSize = 12.sp)
                    }
                }

                // Render CTA + Cancel
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val canStart = hasVideo && !isExporting
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .alpha(if (canStart) 1f else 0.45f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Brush.linearGradient(listOf(colors.accent, colors.accent2)))
                            .clickable(enabled = canStart) { onStartExport(resolution, quality) }
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(
                            text = if (isExporting) {
                                if (isFa) "در حال رندر ویدیو..." else "Rendering Video..."
                            } else {
                                if (isFa) "رندر و ذخیره در گالری (MP4)" else "Render & Save to Gallery (MP4)"
                            },
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    if (isExporting) {
                        Row(
                            modifier = Modifier
                                .height(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.danger.copy(alpha = 0.15f))
                                .border(1.dp, colors.danger.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                                .clickable(onClick = onCancelExport)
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

                // Native Share button once exported
                if (lastExportedResult != null && !isExporting) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(colors.success.copy(alpha = 0.14f))
                            .border(1.dp, colors.success.copy(alpha = 0.35f), RoundedCornerShape(11.dp))
                            .clickable {
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "video/mp4"
                                    putExtra(Intent.EXTRA_STREAM, lastExportedResult.savedUri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(
                                    Intent.createChooser(
                                        shareIntent,
                                        if (isFa) "اشتراک‌گذاری ویدیو" else "Share Video",
                                    )
                                )
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = null,
                            tint = colors.success,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(
                            text = if (isFa) "اشتراک‌گذاری ویدیو" else "Share Video",
                            color = colors.success,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            HorizontalDivider(color = colors.borderSubtle)

            // Subtitle Files Section (SRT / VTT)
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Description,
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = if (isFa) "فایل‌های متنی زیرنویس" else "Subtitle Files",
                        color = colors.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                val safeName = baseName.substringBeforeLast('.').ifBlank { "subooli-subtitles" }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .alpha(if (hasCues) 1f else 0.45f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.bgElevated)
                            .border(1.dp, colors.borderSubtle, RoundedCornerShape(10.dp))
                            .clickable(enabled = hasCues) { srtLauncher.launch("$safeName.srt") },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, tint = colors.accent, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.size(5.dp))
                        Text(text = "SRT (.srt)", color = colors.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .alpha(if (hasCues) 1f else 0.45f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.bgElevated)
                            .border(1.dp, colors.borderSubtle, RoundedCornerShape(10.dp))
                            .clickable(enabled = hasCues) { vttLauncher.launch("$safeName.vtt") },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, tint = colors.accent, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.size(5.dp))
                        Text(text = "VTT (.vtt)", color = colors.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}
