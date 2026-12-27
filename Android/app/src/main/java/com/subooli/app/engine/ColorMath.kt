package com.subooli.app.engine

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class HsvColor(
    val h: Float,
    val s: Float,
    val v: Float,
)

data class RgbColor(
    val r: Int,
    val g: Int,
    val b: Int,
)

data class HslColor(
    val h: Int,
    val s: Int,
    val l: Int,
)

object ColorMath {
    fun normalizeHex(input: String, fallback: String = "#FFFFFF"): String {
        val trimmed = input.trim().removePrefix("#")
        val expanded = when (trimmed.length) {
            3 -> buildString(6) {
                for (ch in trimmed) {
                    append(ch)
                    append(ch)
                }
            }
            6 -> trimmed
            8 -> trimmed.substring(2) // Strip leading AA alpha channel
            else -> return fallback.uppercase()
        }
        if (!expanded.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            return fallback.uppercase()
        }
        return "#${expanded.uppercase()}"
    }

    fun hexToRgb(hex: String): RgbColor {
        val normalized = normalizeHex(hex).removePrefix("#")
        val r = normalized.substring(0, 2).toInt(16)
        val g = normalized.substring(2, 4).toInt(16)
        val b = normalized.substring(4, 6).toInt(16)
        return RgbColor(r, g, b)
    }

    fun rgbToHex(rgb: RgbColor): String {
        val r = rgb.r.coerceIn(0, 255)
        val g = rgb.g.coerceIn(0, 255)
        val b = rgb.b.coerceIn(0, 255)
        return String.format(Locale.US, "#%02X%02X%02X", r, g, b)
    }

    fun rgbToHsv(rgb: RgbColor): HsvColor {
        val r = rgb.r.coerceIn(0, 255) / 255f
        val g = rgb.g.coerceIn(0, 255) / 255f
        val b = rgb.b.coerceIn(0, 255) / 255f

        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC

        val h = when {
            delta == 0f -> 0f
            maxC == r -> 60f * (((g - b) / delta) % 6f)
            maxC == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }

        val s = if (maxC == 0f) 0f else delta / maxC
        return HsvColor(h = h, s = s, v = maxC)
    }

    fun hsvToRgb(hsv: HsvColor): RgbColor {
        val h = ((hsv.h % 360f) + 360f) % 360f
        val s = hsv.s.coerceIn(0f, 1f)
        val v = hsv.v.coerceIn(0f, 1f)

        val c = v * s
        val x = c * (1f - abs(((h / 60f) % 2f) - 1f))
        val m = v - c

        val (r1, g1, b1) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }

        return RgbColor(
            r = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255),
            g = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255),
            b = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255),
        )
    }

    fun hexToHsv(hex: String): HsvColor = rgbToHsv(hexToRgb(hex))

    fun hsvToHex(hsv: HsvColor): String = rgbToHex(hsvToRgb(hsv))

    fun rgbToHsl(rgb: RgbColor): HslColor {
        val r = rgb.r.coerceIn(0, 255) / 255f
        val g = rgb.g.coerceIn(0, 255) / 255f
        val b = rgb.b.coerceIn(0, 255) / 255f

        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC
        val l = (maxC + minC) / 2f

        val h = when {
            delta == 0f -> 0f
            maxC == r -> 60f * (((g - b) / delta) % 6f)
            maxC == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }

        val s = if (delta == 0f) 0f else delta / (1f - abs(2f * l - 1f))

        return HslColor(
            h = h.roundToInt().coerceIn(0, 360) % 360,
            s = (s * 100f).roundToInt().coerceIn(0, 100),
            l = (l * 100f).roundToInt().coerceIn(0, 100),
        )
    }

    fun hslToRgb(hsl: HslColor): RgbColor {
        val h = ((hsl.h % 360) + 360) % 360
        val s = hsl.s.coerceIn(0, 100) / 100f
        val l = hsl.l.coerceIn(0, 100) / 100f

        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs(((h / 60f) % 2f) - 1f))
        val m = l - c / 2f

        val (r1, g1, b1) = when {
            h < 60 -> Triple(c, x, 0f)
            h < 120 -> Triple(x, c, 0f)
            h < 180 -> Triple(0f, c, x)
            h < 240 -> Triple(0f, x, c)
            h < 300 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }

        return RgbColor(
            r = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255),
            g = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255),
            b = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255),
        )
    }
}

fun normalizeHex(input: String, fallback: String = "#FFFFFF"): String = ColorMath.normalizeHex(input, fallback)
fun hexToRgb(hex: String): RgbColor = ColorMath.hexToRgb(hex)
fun rgbToHex(rgb: RgbColor): String = ColorMath.rgbToHex(rgb)
fun hexToHsv(hex: String): HsvColor = ColorMath.hexToHsv(hex)
fun hsvToHex(hsv: HsvColor): String = ColorMath.hsvToHex(hsv)
fun hsvToRgb(hsv: HsvColor): RgbColor = ColorMath.hsvToRgb(hsv)
fun rgbToHsv(rgb: RgbColor): HsvColor = ColorMath.rgbToHsv(rgb)
fun rgbToHsl(rgb: RgbColor): HslColor = ColorMath.rgbToHsl(rgb)
fun hslToRgb(hsl: HslColor): RgbColor = ColorMath.hslToRgb(hsl)
