package com.subooli.app

import com.subooli.app.engine.Media3VideoExporter
import com.subooli.app.engine.SubtitleCanvasRenderer
import com.subooli.app.engine.SubtitleFileExporter
import com.subooli.app.engine.SubtitlePresets
import com.subooli.app.model.AnimationPresetId
import com.subooli.app.model.AspectRatioMode
import com.subooli.app.model.ExportQuality
import com.subooli.app.model.ExportResolution
import com.subooli.app.model.SourceVideoMetadata
import com.subooli.app.model.SubtitleCue
import com.subooli.app.model.TextDirectionMode
import com.subooli.app.model.WordToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleFileExporterTest {
    @Test
    fun formatsSrtAndVttTimestampsIncludingEdgeCases() {
        assertEquals("00:00:00,000", SubtitleFileExporter.formatSrtTime(0.0))
        assertEquals("00:00:00,000", SubtitleFileExporter.formatSrtTime(-3.2))
        assertEquals("00:00:01,234", SubtitleFileExporter.formatSrtTime(1.234))
        assertEquals("00:01:00,000", SubtitleFileExporter.formatSrtTime(59.9996))
        assertEquals("01:01:01,500", SubtitleFileExporter.formatSrtTime(3661.5))

        assertEquals("00:00:00.000", SubtitleFileExporter.formatVttTime(0.0))
        assertEquals("00:00:12.345", SubtitleFileExporter.formatVttTime(12.345))
        assertEquals("01:01:01.500", SubtitleFileExporter.formatVttTime(3661.5))
    }

    @Test
    fun generatesOrderedSrtAndVttWithPersianTextAndSkipsEmptyCues() {
        val cues = listOf(
            SubtitleCue(
                id = "c2",
                start = 2.5,
                end = 5.125,
                direction = "rtl",
                words = listOf(
                    WordToken("w3", "ویدیوهای", 2.5, 3.8),
                    WordToken("w4", "شما", 3.8, 5.125),
                ),
            ),
            SubtitleCue(
                id = "c1",
                start = 0.0,
                end = 2.4,
                direction = "rtl",
                words = listOf(
                    WordToken("w1", "سلام", 0.0, 1.1),
                    WordToken("w2", "سوبولی", 1.1, 2.4),
                ),
            ),
            SubtitleCue(
                id = "c-empty",
                start = 6.0,
                end = 7.0,
                words = listOf(WordToken("w-empty", "   ", 6.0, 7.0)),
            ),
        )

        val expectedSrt = listOf(
            "1",
            "00:00:00,000 --> 00:00:02,400",
            "سلام سوبولی",
            "",
            "2",
            "00:00:02,500 --> 00:00:05,125",
            "ویدیوهای شما",
            "",
        ).joinToString("\n")
        assertEquals(expectedSrt, SubtitleFileExporter.generateSrt(cues))

        val expectedVtt = listOf(
            "WEBVTT",
            "",
            "00:00:00.000 --> 00:00:02.400",
            "سلام سوبولی",
            "",
            "00:00:02.500 --> 00:00:05.125",
            "ویدیوهای شما",
            "",
        ).joinToString("\n")
        assertEquals(expectedVtt, SubtitleFileExporter.generateVtt(cues))

        assertEquals("", SubtitleFileExporter.generateSrt(emptyList()))
        assertEquals("WEBVTT\n", SubtitleFileExporter.generateVtt(emptyList()))
    }

    @Test
    fun computesOutputDimensionsPreserving4KAndEvenBounds() {
        assertEquals(720 to 1280, SubtitleCanvasRenderer.getOutputDimensions(AspectRatioMode.PORTRAIT_9_16, ExportResolution.P720, 1920, 1080))
        assertEquals(1080 to 1920, SubtitleCanvasRenderer.getOutputDimensions(AspectRatioMode.PORTRAIT_9_16, ExportResolution.P1080, 1920, 1080))
        assertEquals(1280 to 720, SubtitleCanvasRenderer.getOutputDimensions(AspectRatioMode.LANDSCAPE_16_9, ExportResolution.P720, 1080, 1920))
        assertEquals(1920 to 1080, SubtitleCanvasRenderer.getOutputDimensions(AspectRatioMode.LANDSCAPE_16_9, ExportResolution.P1080, 1080, 1920))

        // 4K Original preservation
        assertEquals(3840 to 2160, SubtitleCanvasRenderer.getOutputDimensions(AspectRatioMode.LANDSCAPE_16_9, ExportResolution.ORIGINAL, 3840, 2160))
        assertEquals(2160 to 3840, SubtitleCanvasRenderer.getOutputDimensions(AspectRatioMode.PORTRAIT_9_16, ExportResolution.ORIGINAL, 2160, 3840))

        // Odd dimensions rounded to even
        val oddRes = SubtitleCanvasRenderer.getOutputDimensions(AspectRatioMode.LANDSCAPE_16_9, ExportResolution.ORIGINAL, 1441, 811)
        assertEquals(0, oddRes.first % 2)
        assertEquals(0, oddRes.second % 2)
        assertEquals(1440 to 810, oddRes)

        // Intentional aspect conversion
        assertEquals(1080 to 1920, SubtitleCanvasRenderer.getOutputDimensions(AspectRatioMode.PORTRAIT_9_16, ExportResolution.ORIGINAL, 1920, 1080))
        assertEquals(1920 to 1080, SubtitleCanvasRenderer.getOutputDimensions(AspectRatioMode.LANDSCAPE_16_9, ExportResolution.ORIGINAL, 1080, 1920))
    }

    @Test
    fun computesTargetBitrateMatchingOriginalAndPresets() {
        val source1080 = SourceVideoMetadata(
            width = 1920,
            height = 1080,
            durationSec = 10.0,
            fps = 24.0,
            videoBitrate = 18_000_000L,
            videoCodec = "H.264",
            hasAudio = true,
            audioCodec = "AAC",
            audioBitrate = 128_000L,
            audioSampleRate = 48000,
            audioChannels = 2,
            fileSize = 22_000_000L,
        )
        assertEquals(18_000_000, Media3VideoExporter.computeTargetBitrate(1920, 1080, 24.0, ExportQuality.ORIGINAL, source1080))

        val source4k = source1080.copy(width = 3840, height = 2160, videoBitrate = 32_000_000L)
        assertEquals(8_000_000, Media3VideoExporter.computeTargetBitrate(1920, 1080, 24.0, ExportQuality.ORIGINAL, source4k))

        val origFallback = Media3VideoExporter.computeTargetBitrate(1920, 1080, 30.0, ExportQuality.ORIGINAL, null)
        val high = Media3VideoExporter.computeTargetBitrate(1920, 1080, 30.0, ExportQuality.HIGH, null)
        val compact = Media3VideoExporter.computeTargetBitrate(1920, 1080, 30.0, ExportQuality.COMPACT, null)
        assertTrue(high > origFallback)
        assertTrue(origFallback > compact)
        assertTrue(compact >= 1_500_000)
    }

    @Test
    fun applyPresetPreservesUserLayoutAndFontAcrossAllFivePresets() {
        assertEquals(5, SubtitlePresets.STYLE_PRESETS.size)
        assertEquals(8.0, SubtitlePresets.DEMO_CUES_FA.last().end, 0.001)
        assertEquals(8.0, SubtitlePresets.DEMO_CUES_EN.last().end, 0.001)

        val custom = SubtitlePresets.DEFAULT_STYLE.copy(
            fontFamily = "MyCustomFont",
            posX = 0.42f,
            posY = 0.81f,
            direction = TextDirectionMode.RTL,
            maxWordsPerLine = 3,
        )

        val hormozi = SubtitlePresets.applyPreset(custom, AnimationPresetId.HORMOZI_BOLD)
        assertEquals(AnimationPresetId.HORMOZI_BOLD, hormozi.presetId)
        assertEquals(900, hormozi.fontWeight)
        assertEquals("#FFD60A", hormozi.activeWordColor)
        assertFalse(hormozi.activePillEnabled)
        assertEquals("MyCustomFont", hormozi.fontFamily)
        assertEquals(0.42f, hormozi.posX, 0.0001f)
        assertEquals(0.81f, hormozi.posY, 0.0001f)
        assertEquals(TextDirectionMode.RTL, hormozi.direction)
        assertEquals(3, hormozi.maxWordsPerLine)

        val minimal = SubtitlePresets.applyPreset(hormozi, AnimationPresetId.MINIMAL_CLEAN)
        assertEquals(AnimationPresetId.MINIMAL_CLEAN, minimal.presetId)
        assertTrue(minimal.boxBgEnabled)
        assertFalse(minimal.strokeEnabled)
        assertEquals("MyCustomFont", minimal.fontFamily)
        assertEquals(3, minimal.maxWordsPerLine)
    }
}
