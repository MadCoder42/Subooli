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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subooli.app.data.CustomFontStore
import com.subooli.app.engine.SubtitlePresets
import com.subooli.app.model.AnimationPresetId
import com.subooli.app.model.AppLanguage
import com.subooli.app.model.CustomFontRecord
import com.subooli.app.model.SubtitleStyle
import com.subooli.app.model.TextDirectionMode
import com.subooli.app.ui.theme.LocalSubooliColors
import kotlin.math.roundToInt

private val WEIGHT_OPTIONS = listOf(400, 500, 600, 700, 800, 900)

private fun parsePreviewHex(hex: String, fallback: Color): Color {
    return try {
        Color(android.graphics.Color.parseColor(hex))
    } catch (_: Throwable) {
        fallback
    }
}

@Composable
fun StyleTab(
    language: AppLanguage,
    style: SubtitleStyle,
    customFonts: List<CustomFontRecord>,
    onApplyPreset: (AnimationPresetId) -> Unit,
    onPatchStyle: (coalesceKey: String?, transform: (SubtitleStyle) -> SubtitleStyle) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSubooliColors.current
    val isFa = language == AppLanguage.FA
    var fontDropdownExpanded by remember { mutableStateOf(false) }

    val selectedFontDisplay = remember(style.fontFamily, customFonts) {
        customFonts.firstOrNull { it.family == style.fontFamily }?.name
            ?: CustomFontStore.BUILTIN_FONTS.firstOrNull { it.family == style.fontFamily }?.name
            ?: style.fontFamily
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
    ) {
        // 5 Visual Animation Presets
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SectionTitle(if (isFa) "پریست‌های آماده انیمیشن" else "Animation Presets")

            val rows = SubtitlePresets.STYLE_PRESETS.chunked(2)
            rows.forEach { rowPresets ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rowPresets.forEach { preset ->
                        val isSelected = style.presetId == preset.id
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (isSelected) colors.accentSoft else colors.bgElevated)
                                .border(
                                    1.dp,
                                    if (isSelected) colors.accent else colors.borderSubtle,
                                    RoundedCornerShape(11.dp),
                                )
                                .clickable { onApplyPreset(preset.id) }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(parsePreviewHex(preset.previewColor, Color(0xFF1E212B)))
                                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(7.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 14.dp, height = 7.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(parsePreviewHex(preset.previewAccent, colors.accent)),
                                )
                            }
                            Text(
                                text = if (isFa) preset.nameFa else preset.nameEn,
                                color = if (isSelected) colors.textPrimary else colors.textSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (rowPresets.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        HorizontalDivider(color = colors.borderSubtle)

        // Typography
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionTitle(if (isFa) "تایپوگرافی و چیدمان" else "Typography")

            // Font Dropdown
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (isFa) "فونت زیرنویس" else "Font Family",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                )
                Box {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(38.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(colors.bgElevated)
                            .border(1.dp, colors.borderSubtle, RoundedCornerShape(9.dp))
                            .clickable { fontDropdownExpanded = true }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = selectedFontDisplay,
                            color = colors.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = null,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    DropdownMenu(
                        expanded = fontDropdownExpanded,
                        onDismissRequest = { fontDropdownExpanded = false },
                        containerColor = colors.bgElevated,
                    ) {
                        if (customFonts.isNotEmpty()) {
                            customFonts.forEach { font ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = "${font.name} (${if (isFa) "دلخواه" else "Custom"})",
                                            color = colors.textPrimary,
                                            fontSize = 12.sp,
                                        )
                                    },
                                    onClick = {
                                        fontDropdownExpanded = false
                                        onPatchStyle(null) { it.copy(fontFamily = font.family) }
                                    },
                                )
                            }
                            HorizontalDivider(color = colors.borderSubtle)
                        }
                        CustomFontStore.BUILTIN_FONTS.forEach { font ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = font.name,
                                        color = colors.textPrimary,
                                        fontSize = 12.sp,
                                    )
                                },
                                onClick = {
                                    fontDropdownExpanded = false
                                    onPatchStyle(null) { it.copy(fontFamily = font.family) }
                                },
                            )
                        }
                    }
                }
            }

            // Font Size
            StudioSliderRow(
                label = if (isFa) "اندازه فونت" else "Font Size",
                valueLabel = "${style.fontSize.roundToInt()}px",
                value = style.fontSize,
                valueRange = 24f..96f,
                onValueChange = { v -> onPatchStyle("style:fontSize") { it.copy(fontSize = v) } },
            )

            // Font Weight
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (isFa) "ضخامت فونت" else "Font Weight",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(9.dp))
                            .background(colors.bgElevated)
                            .border(1.dp, colors.borderSubtle, RoundedCornerShape(9.dp))
                            .padding(2.dp),
                    ) {
                        WEIGHT_OPTIONS.forEach { w ->
                            val selected = style.fontWeight == w
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(30.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (selected) colors.bgSurface else Color.Transparent)
                                    .clickable { onPatchStyle(null) { it.copy(fontWeight = w) } },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = w.toString(),
                                    color = if (selected) colors.textPrimary else colors.textSecondary,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                )
                            }
                        }
                    }
                }
            }

            // Words per line
            StudioSliderRow(
                label = if (isFa) "حداکثر کلمه در خط" else "Words / Line",
                valueLabel = style.maxWordsPerLine.toString(),
                value = style.maxWordsPerLine.toFloat(),
                valueRange = 1f..8f,
                steps = 6,
                onValueChange = { v ->
                    onPatchStyle("style:maxWordsPerLine") { it.copy(maxWordsPerLine = v.roundToInt().coerceIn(1, 8)) }
                },
            )

            // Line height
            StudioSliderRow(
                label = if (isFa) "فاصله خطوط" else "Line Height",
                valueLabel = String.format("%.2f", style.lineHeight),
                value = style.lineHeight,
                valueRange = 1.0f..1.8f,
                onValueChange = { v -> onPatchStyle("style:lineHeight") { it.copy(lineHeight = v) } },
            )

            // Direction segmented toggle
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (isFa) "جهت متن" else "Text Direction",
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
                        Triple(TextDirectionMode.AUTO, "خودکار", "Auto"),
                        Triple(TextDirectionMode.RTL, "راست‌به‌چپ", "RTL"),
                        Triple(TextDirectionMode.LTR, "چپ‌به‌راست", "LTR"),
                    ).forEach { (mode, fa, en) ->
                        val selected = style.direction == mode
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(32.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(if (selected) colors.bgSurface else Color.Transparent)
                                .clickable { onPatchStyle(null) { it.copy(direction = mode) } },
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

            // Uppercase switch
            StudioSwitchRow(
                label = if (isFa) "حروف بزرگ انگلیسی (ALL CAPS)" else "Uppercase (ALL CAPS)",
                checked = style.uppercase,
                onCheckedChange = { checked -> onPatchStyle(null) { it.copy(uppercase = checked) } },
            )
        }

        HorizontalDivider(color = colors.borderSubtle)

        // Colors & Highlight
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionTitle(if (isFa) "رنگ‌ها و هایلایت کلمه فعال" else "Colors & Highlight")

            ColorSwatchRow(
                label = if (isFa) "رنگ متن پایه" else "Base Text Color",
                value = style.textColor,
                onColorChange = { hex -> onPatchStyle("style:textColor") { it.copy(textColor = hex) } },
            )
            ColorSwatchRow(
                label = if (isFa) "رنگ کلمه فعال" else "Active Word Color",
                value = style.activeWordColor,
                onColorChange = { hex -> onPatchStyle("style:activeWordColor") { it.copy(activeWordColor = hex) } },
            )

            StudioSliderRow(
                label = if (isFa) "شفافیت کلمات بعدی" else "Upcoming Opacity",
                valueLabel = "${(style.upcomingOpacity * 100).roundToInt()}%",
                value = style.upcomingOpacity,
                valueRange = 0.2f..1.0f,
                onValueChange = { v -> onPatchStyle("style:upcomingOpacity") { it.copy(upcomingOpacity = v) } },
            )

            StudioSliderRow(
                label = if (isFa) "بزرگ‌نمایی کلمه فعال (Pop)" else "Active Pop Scale",
                valueLabel = String.format("%.2fx", style.popScale),
                value = style.popScale,
                valueRange = 1.0f..1.3f,
                onValueChange = { v -> onPatchStyle("style:popScale") { it.copy(popScale = v) } },
            )

            StudioSwitchRow(
                label = if (isFa) "کپسول پشت کلمه فعال" else "Active Highlight Pill",
                checked = style.activePillEnabled,
                onCheckedChange = { checked -> onPatchStyle(null) { it.copy(activePillEnabled = checked) } },
            )

            if (style.activePillEnabled) {
                Column(
                    modifier = Modifier.padding(start = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ColorSwatchRow(
                        label = if (isFa) "رنگ کپسول" else "Pill Color",
                        value = style.activePillColor,
                        onColorChange = { hex -> onPatchStyle("style:activePillColor") { it.copy(activePillColor = hex) } },
                    )
                    StudioSliderRow(
                        label = if (isFa) "گردی گوشه کپسول" else "Pill Radius",
                        valueLabel = "${style.activePillRadius.roundToInt()}px",
                        value = style.activePillRadius,
                        valueRange = 0f..32f,
                        onValueChange = { v -> onPatchStyle("style:activePillRadius") { it.copy(activePillRadius = v) } },
                    )
                }
            }
        }

        HorizontalDivider(color = colors.borderSubtle)

        // Container & Effects
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionTitle(if (isFa) "پس‌زمینه، حاشیه و سایه" else "Container & Effects")

            StudioSwitchRow(
                label = if (isFa) "کادر پس‌زمینه زیرنویس" else "Caption Box Background",
                checked = style.boxBgEnabled,
                onCheckedChange = { checked -> onPatchStyle(null) { it.copy(boxBgEnabled = checked) } },
            )
            if (style.boxBgEnabled) {
                Column(
                    modifier = Modifier.padding(start = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ColorSwatchRow(
                        label = if (isFa) "رنگ کادر" else "Box Color",
                        value = style.boxBgColor,
                        onColorChange = { hex -> onPatchStyle("style:boxBgColor") { it.copy(boxBgColor = hex) } },
                    )
                    StudioSliderRow(
                        label = if (isFa) "شفافیت کادر" else "Box Opacity",
                        valueLabel = "${(style.boxBgOpacity * 100).roundToInt()}%",
                        value = style.boxBgOpacity,
                        valueRange = 0.1f..1.0f,
                        onValueChange = { v -> onPatchStyle("style:boxBgOpacity") { it.copy(boxBgOpacity = v) } },
                    )
                    StudioSliderRow(
                        label = if (isFa) "گردی کادر" else "Box Radius",
                        valueLabel = "${style.boxBgRadius.roundToInt()}px",
                        value = style.boxBgRadius,
                        valueRange = 0f..36f,
                        onValueChange = { v -> onPatchStyle("style:boxBgRadius") { it.copy(boxBgRadius = v) } },
                    )
                }
            }

            StudioSwitchRow(
                label = if (isFa) "خط دور متن (Outline)" else "Text Outline / Stroke",
                checked = style.strokeEnabled,
                onCheckedChange = { checked -> onPatchStyle(null) { it.copy(strokeEnabled = checked) } },
            )
            if (style.strokeEnabled) {
                Column(
                    modifier = Modifier.padding(start = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ColorSwatchRow(
                        label = if (isFa) "رنگ حاشیه" else "Stroke Color",
                        value = style.strokeColor,
                        onColorChange = { hex -> onPatchStyle("style:strokeColor") { it.copy(strokeColor = hex) } },
                    )
                    StudioSliderRow(
                        label = if (isFa) "ضخامت حاشیه" else "Stroke Width",
                        valueLabel = "${style.strokeWidth.roundToInt()}px",
                        value = style.strokeWidth,
                        valueRange = 1f..14f,
                        onValueChange = { v -> onPatchStyle("style:strokeWidth") { it.copy(strokeWidth = v) } },
                    )
                }
            }

            StudioSwitchRow(
                label = if (isFa) "سایه متن (Drop Shadow)" else "Drop Shadow",
                checked = style.shadowEnabled,
                onCheckedChange = { checked -> onPatchStyle(null) { it.copy(shadowEnabled = checked) } },
            )
            if (style.shadowEnabled) {
                Column(modifier = Modifier.padding(start = 12.dp)) {
                    StudioSliderRow(
                        label = if (isFa) "میزان محو سایه" else "Shadow Blur",
                        valueLabel = "${style.shadowBlur.roundToInt()}px",
                        value = style.shadowBlur,
                        valueRange = 0f..32f,
                        onValueChange = { v -> onPatchStyle("style:shadowBlur") { it.copy(shadowBlur = v) } },
                    )
                }
            }
        }

        HorizontalDivider(color = colors.borderSubtle)

        // Position on Canvas
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SectionTitle(if (isFa) "موقعیت روی تصویر" else "Position on Canvas")
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onPatchStyle(null) { it.copy(posX = 0.5f, posY = 0.76f) } }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = if (isFa) "بازنشانی" else "Reset",
                        color = colors.accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }

            StudioSliderRow(
                label = if (isFa) "افقی (X)" else "Horizontal (X)",
                valueLabel = "${(style.posX * 100).roundToInt()}%",
                value = style.posX,
                valueRange = 0.1f..0.9f,
                onValueChange = { v -> onPatchStyle("style:position") { it.copy(posX = v) } },
            )
            StudioSliderRow(
                label = if (isFa) "عمودی (Y)" else "Vertical (Y)",
                valueLabel = "${(style.posY * 100).roundToInt()}%",
                value = style.posY,
                valueRange = 0.08f..0.92f,
                onValueChange = { v -> onPatchStyle("style:position") { it.copy(posY = v) } },
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun SectionTitle(text: String) {
    val colors = LocalSubooliColors.current
    Text(
        text = text,
        color = colors.textPrimary,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun StudioSliderRow(
    label: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    steps: Int = 0,
) {
    val colors = LocalSubooliColors.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = label, color = colors.textSecondary, fontSize = 12.sp)
            Text(
                text = valueLabel,
                color = colors.textPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = colors.accent,
                activeTrackColor = colors.accent,
                inactiveTrackColor = colors.bgHover,
            ),
            modifier = Modifier.height(28.dp),
        )
    }
}

@Composable
private fun StudioSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = LocalSubooliColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = colors.textPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = colors.accent,
                uncheckedThumbColor = colors.textSecondary,
                uncheckedTrackColor = colors.bgHover,
                uncheckedBorderColor = colors.borderSubtle,
            ),
        )
    }
}
