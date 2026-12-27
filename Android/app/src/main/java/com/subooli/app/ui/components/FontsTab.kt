package com.subooli.app.ui.components

import android.graphics.Typeface
import android.net.Uri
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subooli.app.data.CustomFontStore
import com.subooli.app.model.AppLanguage
import com.subooli.app.model.CustomFontRecord
import com.subooli.app.ui.theme.LocalSubooliColors

private fun formatFontBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    if (bytes < 1024L * 1024L) {
        return "${maxOf(1L, bytes / 1024L)} KB"
    }
    return String.format("%.2f MB", bytes / (1024.0 * 1024.0))
}

@Composable
fun FontsTab(
    language: AppLanguage,
    activeFontFamily: String,
    customFonts: List<CustomFontRecord>,
    cacheBytes: Long,
    resolveTypeface: (String, Int) -> Typeface,
    onImportFont: (Uri) -> Unit,
    onSelectFont: (String) -> Unit,
    onDeleteFont: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSubooliColors.current
    val isFa = language == AppLanguage.FA

    val fontPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            onImportFont(uri)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
    ) {
        // Upload area + storage usage meter
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.bgElevated.copy(alpha = 0.65f))
                    .border(1.dp, colors.borderStrong, RoundedCornerShape(12.dp))
                    .clickable {
                        fontPickerLauncher.launch(
                            arrayOf(
                                "font/ttf",
                                "font/otf",
                                "application/x-font-ttf",
                                "application/x-font-otf",
                                "application/octet-stream",
                                "*/*",
                            )
                        )
                    }
                    .padding(vertical = 18.dp, horizontal = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Text(
                    text = if (isFa) "آپلود فونت دلخواه (TTF, OTF)" else "Import Custom Font (TTF, OTF)",
                    color = colors.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = if (isFa) {
                        "فونت در حافظه داخلی اپلیکیشن ذخیره می‌شود"
                    } else {
                        "Fonts are cached locally on your device"
                    },
                    color = colors.textMuted,
                    fontSize = 12.sp,
                )
            }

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
                        imageVector = Icons.Rounded.Storage,
                        contentDescription = null,
                        tint = colors.textMuted,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = if (isFa) "حجم کش فونت‌ها" else "Local font cache",
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                    )
                }
                Text(
                    text = formatFontBytes(cacheBytes),
                    color = colors.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        HorizontalDivider(color = colors.borderSubtle)

        // Custom cached fonts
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
                    text = if (isFa) "فونت‌های ذخیره شده شما" else "Your Cached Fonts",
                    color = colors.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = customFonts.size.toString(),
                    color = colors.textMuted,
                    fontSize = 12.sp,
                )
            }

            if (customFonts.isEmpty()) {
                Text(
                    text = if (isFa) "هنوز فونت اختصاصی وارد نکرده‌اید." else "No custom fonts imported yet.",
                    color = colors.textMuted,
                    fontSize = 12.sp,
                )
            } else {
                customFonts.forEach { font ->
                    val isSelected = activeFontFamily == font.family
                    val previewFamily = remember(font.family) {
                        FontFamily(resolveTypeface(font.family, 700))
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isSelected) colors.accentSoft else colors.bgElevated.copy(alpha = 0.6f))
                            .border(
                                1.dp,
                                if (isSelected) colors.accent.copy(alpha = 0.55f) else colors.borderSubtle,
                                RoundedCornerShape(12.dp),
                            )
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = font.name,
                                    color = colors.textPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = formatFontBytes(font.sizeBytes),
                                    color = colors.textMuted,
                                    fontSize = 11.sp,
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .height(28.dp)
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(if (isSelected) colors.accent else colors.bgSurface)
                                        .border(
                                            1.dp,
                                            if (isSelected) colors.accent else colors.borderSubtle,
                                            RoundedCornerShape(7.dp),
                                        )
                                        .clickable { onSelectFont(font.family) }
                                        .padding(horizontal = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(13.dp),
                                        )
                                    }
                                    Text(
                                        text = if (isSelected) {
                                            if (isFa) "فعال" else "Active"
                                        } else {
                                            if (isFa) "استفاده" else "Use"
                                        },
                                        color = if (isSelected) Color.White else colors.textPrimary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(RoundedCornerShape(7.dp))
                                        .clickable { onDeleteFont(font.id) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = if (isFa) "حذف فونت" else "Delete font",
                                        tint = colors.danger,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }

                        Text(
                            text = "زیرنویس هوشمند Subooli 123",
                            fontFamily = previewFamily,
                            color = colors.textPrimary,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = colors.borderSubtle)

        // Built-in studio fonts
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = if (isFa) "فونت‌های آماده استودیو" else "Built-in Studio Fonts",
                color = colors.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )

            CustomFontStore.BUILTIN_FONTS.forEach { font ->
                val isSelected = activeFontFamily == font.family
                val previewFamily = remember(font.family) {
                    FontFamily(resolveTypeface(font.family, 700))
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isSelected) colors.accentSoft else colors.bgElevated.copy(alpha = 0.5f))
                        .border(
                            1.dp,
                            if (isSelected) colors.accent.copy(alpha = 0.55f) else colors.borderSubtle,
                            RoundedCornerShape(12.dp),
                        )
                        .clickable { onSelectFont(font.family) }
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = font.name,
                            color = colors.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (isSelected) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = colors.accent,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = if (isFa) "فعال" else "Active",
                                    color = colors.accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }

                    Text(
                        text = if (font.script == "en") {
                            "Subooli Word-by-Word Captions 123"
                        } else {
                            "زیرنویس هوشمند Subooli 123"
                        },
                        fontFamily = previewFamily,
                        color = colors.textSecondary,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}
