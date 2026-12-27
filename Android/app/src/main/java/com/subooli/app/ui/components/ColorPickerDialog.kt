package com.subooli.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.subooli.app.engine.ColorMath
import com.subooli.app.engine.HsvColor
import com.subooli.app.ui.theme.LocalSubooliColors

private enum class ColorInputMode { RGB, HEX, HSL }

private val QUICK_SWATCHES = listOf(
    "#FFFFFF",
    "#000000",
    "#FF5E3A",
    "#FFD60A",
    "#4ADE80",
    "#38BDF8",
    "#A855F7",
    "#EC4899",
)

private val HEX_VALID_REGEX = Regex("^#?([0-9a-fA-F]{3}|[0-9a-fA-F]{6})$")

private fun hexToComposeColor(hex: String): Color {
    return try {
        Color(android.graphics.Color.parseColor(ColorMath.normalizeHex(hex)))
    } catch (_: Throwable) {
        Color.White
    }
}

@Composable
fun ColorSwatchRow(
    label: String,
    value: String,
    onColorChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSubooliColors.current
    val safeHex = ColorMath.normalizeHex(value)
    var showDialog by remember { mutableStateOf(false) }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            color = colors.textSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )

        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(colors.bgElevated)
                .border(1.dp, colors.borderSubtle, RoundedCornerShape(8.dp))
                .clickable { showDialog = true }
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(hexToComposeColor(safeHex))
                    .border(1.dp, colors.borderStrong, RoundedCornerShape(5.dp)),
            )
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = safeHex,
                    color = colors.textPrimary,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }

    if (showDialog) {
        ColorPickerDialog(
            initialHex = safeHex,
            onColorChange = onColorChange,
            onDismiss = { showDialog = false },
        )
    }
}

@Composable
fun ColorPickerDialog(
    initialHex: String,
    onColorChange: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalSubooliColors.current
    val safeInitial = ColorMath.normalizeHex(initialHex)

    var hsv by remember { mutableStateOf(ColorMath.hexToHsv(safeInitial)) }
    var inputMode by remember { mutableStateOf(ColorInputMode.RGB) }
    var hexDraft by remember { mutableStateOf(safeInitial) }

    LaunchedEffect(safeInitial) {
        val currentHex = ColorMath.hsvToHex(hsv)
        if (currentHex != safeInitial) {
            val next = ColorMath.hexToHsv(safeInitial)
            hsv = if (next.s == 0f) next.copy(h = hsv.h) else next
            hexDraft = safeInitial
        }
    }

    fun commitHsv(next: HsvColor) {
        hsv = next
        val hex = ColorMath.hsvToHex(next)
        hexDraft = hex
        onColorChange(hex)
    }

    val rgb = ColorMath.hsvToRgb(hsv)
    val currentHex = ColorMath.hsvToHex(hsv)
    val hsl = ColorMath.rgbToHsl(rgb)
    val currentColor = hexToComposeColor(currentHex)
    val pureHueColor = hexToComposeColor(ColorMath.hsvToHex(HsvColor(hsv.h, 1f, 1f)))

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(onClick = onDismiss)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = false, onClick = {}),
                shape = RoundedCornerShape(18.dp),
                color = colors.bgSurface,
                shadowElevation = 16.dp,
            ) {
                Column(
                    modifier = Modifier
                        .border(1.dp, colors.borderStrong, RoundedCornerShape(18.dp))
                        .clip(RoundedCornerShape(18.dp)),
                ) {
                    // 2D Saturation / Value Spectrum Pad
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(164.dp)
                                .pointerInput(Unit) {
                                    detectTapGestures { offset ->
                                        val s = (offset.x / size.width).coerceIn(0f, 1f)
                                        val v = (1f - offset.y / size.height).coerceIn(0f, 1f)
                                        commitHsv(hsv.copy(s = s, v = v))
                                    }
                                }
                                .pointerInput(Unit) {
                                    detectDragGestures { change, _ ->
                                        change.consume()
                                        val s = (change.position.x / size.width).coerceIn(0f, 1f)
                                        val v = (1f - change.position.y / size.height).coerceIn(0f, 1f)
                                        commitHsv(hsv.copy(s = s, v = v))
                                    }
                                },
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                drawRect(color = pureHueColor)
                                drawRect(
                                    brush = Brush.horizontalGradient(
                                        listOf(Color.White, Color.Transparent)
                                    )
                                )
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        listOf(Color.Transparent, Color.Black)
                                    )
                                )

                                val thumbX = hsv.s * size.width
                                val thumbY = (1f - hsv.v) * size.height
                                val center = Offset(thumbX, thumbY)
                                drawCircle(
                                    color = Color.Black.copy(alpha = 0.45f),
                                    radius = 9.5.dp.toPx(),
                                    center = center,
                                )
                                drawCircle(
                                    color = currentColor,
                                    radius = 7.5.dp.toPx(),
                                    center = center,
                                )
                                drawCircle(
                                    color = Color.White,
                                    radius = 8.dp.toPx(),
                                    center = center,
                                    style = Stroke(width = 2.dp.toPx()),
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // Preview circle + Rainbow Hue slider
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(currentColor)
                                        .border(1.dp, colors.borderStrong, CircleShape),
                                )

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(26.dp)
                                        .pointerInput(Unit) {
                                            detectTapGestures { offset ->
                                                val h = ((offset.x / size.width).coerceIn(0f, 1f) * 359.99f)
                                                commitHsv(hsv.copy(h = h))
                                            }
                                        }
                                        .pointerInput(Unit) {
                                            detectDragGestures { change, _ ->
                                                change.consume()
                                                val h = ((change.position.x / size.width).coerceIn(0f, 1f) * 359.99f)
                                                commitHsv(hsv.copy(h = h))
                                            }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        val barH = 12.dp.toPx()
                                        val barTop = (size.height - barH) / 2f
                                        drawRoundRect(
                                            brush = Brush.horizontalGradient(
                                                colors = listOf(
                                                    Color(0xFFFF0000),
                                                    Color(0xFFFFFF00),
                                                    Color(0xFF00FF00),
                                                    Color(0xFF00FFFF),
                                                    Color(0xFF0000FF),
                                                    Color(0xFFFF00FF),
                                                    Color(0xFFFF0000),
                                                )
                                            ),
                                            topLeft = Offset(0f, barTop),
                                            size = androidx.compose.ui.geometry.Size(size.width, barH),
                                            cornerRadius = CornerRadius(barH / 2f, barH / 2f),
                                        )

                                        val thumbX = ((hsv.h / 360f).coerceIn(0f, 1f)) * size.width
                                        val center = Offset(thumbX, size.height / 2f)
                                        drawCircle(
                                            color = Color.Black.copy(alpha = 0.35f),
                                            radius = 9.5.dp.toPx(),
                                            center = center,
                                        )
                                        drawCircle(
                                            color = pureHueColor,
                                            radius = 7.5.dp.toPx(),
                                            center = center,
                                        )
                                        drawCircle(
                                            color = Color.White,
                                            radius = 8.dp.toPx(),
                                            center = center,
                                            style = Stroke(width = 2.dp.toPx()),
                                        )
                                    }
                                }
                            }

                            // Numeric Inputs Row (RGB / HEX / HSL) + Switcher
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                when (inputMode) {
                                    ColorInputMode.RGB -> {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            ChannelInputBox(
                                                label = "R",
                                                value = rgb.r.toString(),
                                                onValueChange = { raw ->
                                                    val v = raw.toIntOrNull()?.coerceIn(0, 255) ?: 0
                                                    val next = ColorMath.rgbToHsv(rgb.copy(r = v))
                                                    commitHsv(if (next.s == 0f) next.copy(h = hsv.h) else next)
                                                },
                                                modifier = Modifier.weight(1f),
                                            )
                                            ChannelInputBox(
                                                label = "G",
                                                value = rgb.g.toString(),
                                                onValueChange = { raw ->
                                                    val v = raw.toIntOrNull()?.coerceIn(0, 255) ?: 0
                                                    val next = ColorMath.rgbToHsv(rgb.copy(g = v))
                                                    commitHsv(if (next.s == 0f) next.copy(h = hsv.h) else next)
                                                },
                                                modifier = Modifier.weight(1f),
                                            )
                                            ChannelInputBox(
                                                label = "B",
                                                value = rgb.b.toString(),
                                                onValueChange = { raw ->
                                                    val v = raw.toIntOrNull()?.coerceIn(0, 255) ?: 0
                                                    val next = ColorMath.rgbToHsv(rgb.copy(b = v))
                                                    commitHsv(if (next.s == 0f) next.copy(h = hsv.h) else next)
                                                },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }

                                    ColorInputMode.HEX -> {
                                        ChannelInputBox(
                                            label = "HEX",
                                            value = hexDraft,
                                            isHex = true,
                                            onValueChange = { raw ->
                                                hexDraft = raw.take(7)
                                                if (HEX_VALID_REGEX.matches(raw.trim())) {
                                                    val norm = ColorMath.normalizeHex(raw)
                                                    val next = ColorMath.hexToHsv(norm)
                                                    hsv = if (next.s == 0f) next.copy(h = hsv.h) else next
                                                    onColorChange(norm)
                                                }
                                            },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }

                                    ColorInputMode.HSL -> {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            ChannelInputBox(
                                                label = "H",
                                                value = hsl.h.toString(),
                                                onValueChange = { raw ->
                                                    val v = raw.toIntOrNull()?.coerceIn(0, 360) ?: 0
                                                    val nextRgb = ColorMath.hslToRgb(hsl.copy(h = v))
                                                    val next = ColorMath.rgbToHsv(nextRgb)
                                                    commitHsv(next.copy(h = v.toFloat()))
                                                },
                                                modifier = Modifier.weight(1f),
                                            )
                                            ChannelInputBox(
                                                label = "S",
                                                value = hsl.s.toString(),
                                                onValueChange = { raw ->
                                                    val v = raw.toIntOrNull()?.coerceIn(0, 100) ?: 0
                                                    val nextRgb = ColorMath.hslToRgb(hsl.copy(s = v))
                                                    val next = ColorMath.rgbToHsv(nextRgb)
                                                    commitHsv(if (next.s == 0f) next.copy(h = hsv.h) else next)
                                                },
                                                modifier = Modifier.weight(1f),
                                            )
                                            ChannelInputBox(
                                                label = "L",
                                                value = hsl.l.toString(),
                                                onValueChange = { raw ->
                                                    val v = raw.toIntOrNull()?.coerceIn(0, 100) ?: 0
                                                    val nextRgb = ColorMath.hslToRgb(hsl.copy(l = v))
                                                    val next = ColorMath.rgbToHsv(nextRgb)
                                                    commitHsv(if (next.s == 0f) next.copy(h = hsv.h) else next)
                                                },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(colors.bgElevated)
                                        .border(1.dp, colors.borderSubtle, RoundedCornerShape(8.dp))
                                        .clickable {
                                            inputMode = when (inputMode) {
                                                ColorInputMode.RGB -> ColorInputMode.HEX
                                                ColorInputMode.HEX -> ColorInputMode.HSL
                                                ColorInputMode.HSL -> ColorInputMode.RGB
                                            }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.UnfoldMore,
                                        contentDescription = "Switch RGB / HEX / HSL",
                                        tint = colors.textSecondary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }

                            HorizontalDivider(color = colors.borderSubtle)

                            // 8 Quick Creator Swatches
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                QUICK_SWATCHES.forEach { swatchHex ->
                                    val selected = currentHex.equals(swatchHex, ignoreCase = true)
                                    Box(
                                        modifier = Modifier
                                            .size(26.dp)
                                            .clip(CircleShape)
                                            .background(hexToComposeColor(swatchHex))
                                            .border(
                                                width = if (selected) 2.5.dp else 1.dp,
                                                color = if (selected) colors.accent else colors.borderStrong,
                                                shape = CircleShape,
                                            )
                                            .clickable {
                                                val next = ColorMath.hexToHsv(swatchHex)
                                                commitHsv(if (next.s == 0f) next.copy(h = hsv.h) else next)
                                            },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelInputBox(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    isHex: Boolean = false,
) {
    val colors = LocalSubooliColors.current
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.bgElevated)
                .border(1.dp, colors.borderSubtle, RoundedCornerShape(8.dp))
                .padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (isHex) KeyboardType.Ascii else KeyboardType.Number
                ),
                cursorBrush = SolidColor(colors.accent),
                textStyle = TextStyle(
                    color = colors.textPrimary,
                    fontSize = 12.sp,
                    fontFamily = if (isHex) FontFamily.Monospace else FontFamily.Default,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Text(
            text = label,
            color = colors.textMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}
