package com.subooli.app

import com.subooli.app.engine.ColorMath
import com.subooli.app.engine.HslColor
import com.subooli.app.engine.HsvColor
import com.subooli.app.engine.RgbColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ColorMathTest {
    @Test
    fun normalizesShortLongAndAlphaHexStrings() {
        assertEquals("#FFFFFF", ColorMath.normalizeHex("#fff"))
        assertEquals("#FF5E3A", ColorMath.normalizeHex("ff5e3a"))
        assertEquals("#FF5E3A", ColorMath.normalizeHex("#FFff5e3a"))
        assertEquals("#000000", ColorMath.normalizeHex("not-a-color", "#000000"))
    }

    @Test
    fun roundTripsHexHsvRgbAndHslAccurately() {
        val samples = listOf("#FF5E3A", "#FFD60A", "#38BDF8", "#0E0F13", "#FFFFFF", "#000000", "#22C55E")
        for (hex in samples) {
            val hsv = ColorMath.hexToHsv(hex)
            val backFromHsv = ColorMath.hsvToHex(hsv)
            assertEquals("HEX -> HSV -> HEX mismatch for $hex", hex, backFromHsv)

            val rgb = ColorMath.hexToRgb(hex)
            val hsl = ColorMath.rgbToHsl(rgb)
            val backFromHsl = ColorMath.hslToRgb(hsl)

            // HSL uses integer percentages (0..100), so allow ±3 channel rounding tolerance
            assertTrue("R mismatch for $hex: $rgb vs $backFromHsl", abs(rgb.r - backFromHsl.r) <= 3)
            assertTrue("G mismatch for $hex: $rgb vs $backFromHsl", abs(rgb.g - backFromHsl.g) <= 3)
            assertTrue("B mismatch for $hex: $rgb vs $backFromHsl", abs(rgb.b - backFromHsl.b) <= 3)
        }
    }

    @Test
    fun convertsPrimaryColorsExactly() {
        assertEquals(RgbColor(255, 0, 0), ColorMath.hsvToRgb(HsvColor(0f, 1f, 1f)))
        assertEquals(RgbColor(0, 255, 0), ColorMath.hsvToRgb(HsvColor(120f, 1f, 1f)))
        assertEquals(RgbColor(0, 0, 255), ColorMath.hsvToRgb(HsvColor(240f, 1f, 1f)))

        assertEquals(HslColor(0, 100, 50), ColorMath.rgbToHsl(RgbColor(255, 0, 0)))
        assertEquals(RgbColor(255, 0, 0), ColorMath.hslToRgb(HslColor(0, 100, 50)))
        assertEquals(RgbColor(0, 255, 255), ColorMath.hslToRgb(HslColor(180, 100, 50)))
    }
}
