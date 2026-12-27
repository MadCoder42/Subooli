package com.subooli.app

import com.subooli.app.data.GeminiApiClient
import com.subooli.app.data.RawWordTimestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiParserAndCueTest {

    @Test
    fun defaultModelAndRanking_placesGemini4HeliumFirst() {
        assertEquals("gemini-4-helium", GeminiApiClient.DEFAULT_GEMINI_MODEL)
        assertEquals(180, GeminiApiClient.DEFAULT_CHUNK_DURATION_SEC)
        assertTrue(
            GeminiApiClient.getModelSortRank("gemini-4-helium") <
                GeminiApiClient.getModelSortRank("gemini-flash-latest"),
        )
        assertTrue(
            GeminiApiClient.getModelSortRank("gemini-flash-latest") <
                GeminiApiClient.getModelSortRank("gemini-2.5-flash"),
        )

        val rawModelsJson = """
            {
              "models": [
                { "name": "models/gemini-2.5-flash", "displayName": "Gemini 2.5 Flash" },
                { "name": "models/gemini-flash-latest", "displayName": "Gemini Flash Latest" },
                { "name": "models/gemini-4-helium", "displayName": "Gemini 4 Helium" }
              ]
            }
        """.trimIndent()
        val sorted = GeminiApiClient.parseModelsResponse(rawModelsJson)
        assertEquals(
            listOf("gemini-4-helium", "gemini-flash-latest", "gemini-2.5-flash"),
            sorted.map { it.id },
        )
    }

    @Test
    fun isValidModelId_rejectsTraversalAndSpaces() {
        assertTrue(GeminiApiClient.isValidModelId("gemini-4-helium"))
        assertTrue(GeminiApiClient.isValidModelId("gemini-2.5-pro"))
        assertFalse(GeminiApiClient.isValidModelId(""))
        assertFalse(GeminiApiClient.isValidModelId("../secret"))
        assertFalse(GeminiApiClient.isValidModelId("gemini 4 helium"))
    }

    @Test
    fun detectTextDirection_handlesPersianArabicAndEnglish() {
        assertEquals("rtl", GeminiApiClient.detectTextDirection("سلام به استودیو زیرنویس"))
        assertEquals("rtl", GeminiApiClient.detectTextDirection("زیرنویس هوشمند Subooli"))
        assertEquals("rtl", GeminiApiClient.detectTextDirection("مرحبا بالعالم"))
        assertEquals("ltr", GeminiApiClient.detectTextDirection("Hello world from Subooli"))
        assertEquals("ltr", GeminiApiClient.detectTextDirection("12345"))
        assertEquals("ltr", GeminiApiClient.detectTextDirection(""))
    }

    @Test
    fun normalizeWordTimestamps_stripsEmptyAppliesOffsetAndRemovesOverlaps() {
        val raw = listOf(
            RawWordTimestamp("   ", 0.1, 0.2),
            RawWordTimestamp("سلام", 0.5, 0.52), // shorter than 0.08s
            RawWordTimestamp("دنیا", 0.55, 1.0), // overlaps previous after min-duration
            RawWordTimestamp("خوبی؟", 0.9, 1.2), // overlaps previous
        )

        val normalized = GeminiApiClient.normalizeWordTimestamps(
            words = raw,
            offsetSec = 10.0,
            maxDurationSec = 5.0,
        )

        assertEquals(3, normalized.size)
        assertEquals("سلام", normalized[0].word)
        assertEquals(10.5, normalized[0].start, 0.001)
        assertTrue(normalized[0].end >= 10.58)

        for (i in 1 until normalized.size) {
            assertTrue(normalized[i].start >= normalized[i - 1].end)
            assertTrue(normalized[i].end - normalized[i].start >= 0.079)
        }
    }

    @Test
    fun buildCuesFromWords_groupsPersianRtlAndSplitsEnglishOnPauses() {
        val faWords = GeminiApiClient.normalizeWordTimestamps(
            listOf(
                RawWordTimestamp("سلام", 0.0, 0.3),
                RawWordTimestamp("دوستان", 0.35, 0.7),
                RawWordTimestamp("عزیز!", 0.75, 1.0),
                RawWordTimestamp("امروز", 1.05, 1.3),
                RawWordTimestamp("زیرنویس", 1.35, 1.7),
            ),
        )
        val faCues = GeminiApiClient.buildCuesFromWords(faWords, maxWordsPerLine = 4)
        assertEquals(2, faCues.size)
        assertEquals("rtl", faCues[0].direction)
        assertEquals(listOf("سلام", "دوستان", "عزیز!"), faCues[0].words.map { it.word })
        assertEquals("rtl", faCues[1].direction)
        assertEquals(listOf("امروز", "زیرنویس"), faCues[1].words.map { it.word })

        val enWords = GeminiApiClient.normalizeWordTimestamps(
            listOf(
                RawWordTimestamp("Create", 0.0, 0.3),
                RawWordTimestamp("stunning", 0.35, 0.7),
                // 0.9s pause forces a cue split
                RawWordTimestamp("word", 1.6, 1.9),
                RawWordTimestamp("by", 1.95, 2.1),
                RawWordTimestamp("word", 2.15, 2.4),
                RawWordTimestamp("captions", 2.45, 2.8),
            ),
        )
        val enCues = GeminiApiClient.buildCuesFromWords(enWords, maxWordsPerLine = 3)
        assertEquals(3, enCues.size)
        assertEquals("ltr", enCues[0].direction)
        assertEquals(listOf("Create", "stunning"), enCues[0].words.map { it.word })
        assertEquals(listOf("word", "by", "word"), enCues[1].words.map { it.word })
        assertEquals(listOf("captions"), enCues[2].words.map { it.word })
    }

    @Test
    fun parseGeminiJsonOutput_handlesMarkdownFencesAndStringNumbers() {
        val fenced = """
            ```json
            {
              "language": "fa",
              "direction": "rtl",
              "words": [
                { "word": "سلام", "start": 0.1, "end": 0.45 },
                { "word": "دنیا", "start": "0.50", "end": "0.95" }
              ]
            }
            ```
        """.trimIndent()

        val parsed = GeminiApiClient.parseGeminiJsonOutput(fenced)
        assertEquals("fa", parsed.language)
        assertEquals("rtl", parsed.direction)
        assertEquals(2, parsed.words.size)
        assertEquals("سلام", parsed.words[0].word)
        assertEquals(0.50, parsed.words[1].start, 0.001)
        assertEquals(0.95, parsed.words[1].end, 0.001)
    }
}
