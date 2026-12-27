package com.subooli.app

import com.subooli.app.data.SubtitleCacheRepository
import com.subooli.app.model.AspectRatioMode
import com.subooli.app.model.CachedSubtitleEntry
import com.subooli.app.model.SubtitleCue
import com.subooli.app.model.TranscriptionCheckpoint
import com.subooli.app.model.TranscriptionMode
import com.subooli.app.model.TranslationTone
import com.subooli.app.model.VideoFitMode
import com.subooli.app.model.WordToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SubtitleCacheTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    private fun makeCue(id: String, word: String, start: Double = 0.0, end: Double = 0.5): SubtitleCue {
        return SubtitleCue(
            id = id,
            words = listOf(WordToken("w_$id", word, start, end)),
            start = start,
            end = end,
            direction = "ltr",
        )
    }

    private fun makeEntry(
        fp: String,
        updatedAt: Long = 1_700_000_000_000L,
        checkpoint: TranscriptionCheckpoint? = null,
    ): CachedSubtitleEntry = CachedSubtitleEntry(
        fingerprint = fp,
        fileName = "$fp.mp4",
        fileSize = 2048L,
        duration = 14.2,
        cues = listOf(makeCue("c1", "Hello")),
        model = "gemini-4-helium",
        mode = TranscriptionMode.TRANSCRIBE,
        targetLanguage = "fa",
        tone = TranslationTone.COLLOQUIAL,
        aspectRatio = AspectRatioMode.PORTRAIT_9_16,
        fitMode = VideoFitMode.COVER,
        createdAt = updatedAt,
        updatedAt = updatedAt,
        checkpoint = checkpoint,
    )

    @Test
    fun fingerprint_matchesIdenticalBytesRegardlessOfNameAndDiffersOnContentChange() {
        val head = ByteArray(1024) { (it * 17).toByte() }
        val tail1 = ByteArray(1024) { (it * 31).toByte() }
        val tail2 = tail1.copyOf().also { it[500] = (it[500].toInt() xor 0x55).toByte() }

        val fpA = SubtitleCacheRepository.computeFingerprintFromBytes(250_000L, head, tail1)
        val fpRenamed = SubtitleCacheRepository.computeFingerprintFromBytes(250_000L, head, tail1)
        val fpDifferent = SubtitleCacheRepository.computeFingerprintFromBytes(250_000L, head, tail2)

        assertEquals(fpA, fpRenamed)
        assertNotEquals(fpA, fpDifferent)
    }

    @Test
    fun upsert_getLastActive_andUpdateCuesPreservesCheckpoint() {
        val repo = SubtitleCacheRepository(File(tempFolder.root, "cache.json"))
        val checkpoint = TranscriptionCheckpoint(
            completedChunks = 1,
            totalChunks = 3,
            chunkDurationSec = 60,
            words = listOf(WordToken("w1", "Hello", 0.0, 0.5)),
            detectedLanguage = "en",
            model = "gemini-4-helium",
            mode = TranscriptionMode.TRANSCRIBE,
            sourceLanguage = "auto",
            targetLanguage = "fa",
            tone = TranslationTone.COLLOQUIAL,
            lastError = "HTTP 503",
        )

        repo.upsert(makeEntry("fp_demo", checkpoint = checkpoint), setAsLastActive = true)
        val active = repo.getLastActive()
        assertNotNull(active)
        assertEquals("fp_demo", active?.fingerprint)
        assertEquals(1, active?.checkpoint?.completedChunks)

        // Manual edit preserves checkpoint when clearCheckpoint = false
        repo.updateCues(
            fp = "fp_demo",
            cues = listOf(makeCue("c1", "EditedWord", 0.1, 0.8)),
            aspectRatio = AspectRatioMode.LANDSCAPE_16_9,
            fitMode = VideoFitMode.BLUR,
        )

        val reloaded = repo.getByFingerprint("fp_demo")
        assertEquals("EditedWord", reloaded?.cues?.first()?.words?.first()?.word)
        assertEquals(AspectRatioMode.LANDSCAPE_16_9, reloaded?.aspectRatio)
        assertEquals(VideoFitMode.BLUR, reloaded?.fitMode)
        assertEquals(1, reloaded?.checkpoint?.completedChunks)

        // Explicit clearCheckpoint removes checkpoint
        repo.updateCues(
            fp = "fp_demo",
            cues = listOf(makeCue("c1", "Done")),
            clearCheckpoint = true,
        )
        assertNull(repo.getByFingerprint("fp_demo")?.checkpoint)
    }

    @Test
    fun lruEviction_capsEntriesAt30() {
        val repo = SubtitleCacheRepository(File(tempFolder.root, "lru_cache.json"))
        val baseTime = 1_700_000_000_000L

        for (i in 0 until SubtitleCacheRepository.MAX_CACHED_SUBTITLES + 5) {
            repo.upsert(makeEntry("fp_$i", updatedAt = baseTime + i * 1000L), setAsLastActive = true)
        }

        val store = repo.loadStore()
        assertEquals(SubtitleCacheRepository.MAX_CACHED_SUBTITLES, store.entries.size)
        assertNull(store.entries["fp_0"])
        assertNull(store.entries["fp_4"])
        assertNotNull(store.entries["fp_5"])
        assertEquals("fp_${SubtitleCacheRepository.MAX_CACHED_SUBTITLES + 4}", store.lastActiveFingerprint)
    }

    @Test
    fun deleteAndClearAll_updatesLastActiveCleanly() {
        val repo = SubtitleCacheRepository(File(tempFolder.root, "delete_cache.json"))
        val baseTime = 1_700_000_000_000L

        repo.upsert(makeEntry("fp_1", updatedAt = baseTime + 1000L), setAsLastActive = true)
        repo.upsert(makeEntry("fp_2", updatedAt = baseTime + 2000L), setAsLastActive = true)

        repo.delete("fp_2")
        assertNull(repo.getByFingerprint("fp_2"))
        assertEquals("fp_1", repo.getLastActive()?.fingerprint)

        repo.clearAll()
        assertNull(repo.getLastActive())
        assertEquals(0, repo.loadStore().entries.size)
    }
}
