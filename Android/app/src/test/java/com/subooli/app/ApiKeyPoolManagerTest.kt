package com.subooli.app

import com.subooli.app.data.ApiKeyPoolManager
import com.subooli.app.data.KeyOperationResult
import com.subooli.app.data.RetryCountdownInfo
import com.subooli.app.model.ApiKeyItem
import com.subooli.app.model.ApiKeyStatus
import com.subooli.app.model.ApiPoolSettings
import com.subooli.app.model.KeyEventType
import com.subooli.app.model.KeyExecutionEvent
import com.subooli.app.model.KeySelectionMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiKeyPoolManagerTest {

    private fun makeKey(
        id: String,
        label: String,
        key: String,
        enabled: Boolean = true,
        status: ApiKeyStatus = ApiKeyStatus.IDLE,
        cooldownUntil: Long? = null,
    ): ApiKeyItem = ApiKeyItem(
        id = id,
        label = label,
        key = key,
        enabled = enabled,
        status = status,
        cooldownUntil = cooldownUntil,
    )

    @Test
    fun parseBulkKeys_parsesAllFormatsAndDeduplicates() {
        val existing = listOf(makeKey("k0", "Existing", "AIzaExisting0001"))
        val raw = """
            # comment
            // another comment

            AIzaPlain0002
            Personal: AIzaColon0003
            Work | AIzaPipe0004
            Dup1: AIzaExisting0001
            Dup2: AIzaPlain0002
        """.trimIndent()

        val added = ApiKeyPoolManager.parseBulkKeys(raw, existing)
        assertEquals(3, added.size)
        assertEquals("AIzaPlain0002", added[0].key)
        assertEquals("Key 2", added[0].label)
        assertEquals("Personal", added[1].label)
        assertEquals("AIzaColon0003", added[1].key)
        assertEquals("Work", added[2].label)
        assertEquals("AIzaPipe0004", added[2].key)
    }

    @Test
    fun sequentialFallback_handles429CooldownAndFallsBack() = runBlocking {
        var keys = listOf(
            makeKey("k1", "Key 1", "AIzaKey1"),
            makeKey("k2", "Key 2", "AIzaKey2"),
        )
        val settings = ApiPoolSettings(mode = KeySelectionMode.FALLBACK, cooldownSeconds = 45)
        val events = mutableListOf<KeyExecutionEvent>()
        val attempted = mutableListOf<String>()

        val result = ApiKeyPoolManager.executeWithKeyPool(
            keys = keys,
            settings = settings,
            onKeysChange = { keys = it },
            onEvent = { events.add(it) },
        ) { apiKey, _ ->
            attempted.add(apiKey)
            if (apiKey == "AIzaKey1") {
                KeyOperationResult(ok = false, status = 429, retryAfterSec = 30, error = "Quota exceeded")
            } else {
                KeyOperationResult(ok = true, status = 200, data = "ok-from-k2")
            }
        }

        assertEquals("ok-from-k2", result)
        assertEquals(listOf("AIzaKey1", "AIzaKey2"), attempted)
        assertEquals(ApiKeyStatus.RATE_LIMITED, keys[0].status)
        assertNotNull(keys[0].cooldownUntil)
        assertEquals(ApiKeyStatus.HEALTHY, keys[1].status)
        assertEquals(1, keys[1].usageCount)
        assertTrue(events.any { it.type == KeyEventType.RATE_LIMIT && it.keyId == "k1" })
        assertTrue(events.any { it.type == KeyEventType.FALLBACK && it.keyId == "k2" })
    }

    @Test
    fun roundRobin_rotatesAcrossCallsAndFallsBackOn429() = runBlocking {
        var keys = listOf(
            makeKey("k1", "Key 1", "AIzaKey1"),
            makeKey("k2", "Key 2", "AIzaKey2"),
            makeKey("k3", "Key 3", "AIzaKey3"),
        )
        var settings = ApiPoolSettings(mode = KeySelectionMode.ROUND_ROBIN, roundRobinIndex = 0)
        val used = mutableListOf<String>()

        ApiKeyPoolManager.executeWithKeyPool(
            keys = keys,
            settings = settings,
            onKeysChange = { keys = it },
            onSettingsChange = { settings = it },
        ) { apiKey, _ ->
            used.add(apiKey)
            KeyOperationResult(ok = true, status = 200, data = 1)
        }
        assertEquals(1, settings.roundRobinIndex)

        val second = ApiKeyPoolManager.executeWithKeyPool(
            keys = keys,
            settings = settings,
            onKeysChange = { keys = it },
            onSettingsChange = { settings = it },
        ) { apiKey, _ ->
            used.add(apiKey)
            if (apiKey == "AIzaKey2") {
                KeyOperationResult(ok = false, status = 429, error = "Too many requests")
            } else {
                KeyOperationResult(ok = true, status = 200, data = 2)
            }
        }

        assertEquals(2, second)
        assertEquals(listOf("AIzaKey1", "AIzaKey2", "AIzaKey3"), used)
        assertEquals(ApiKeyStatus.RATE_LIMITED, keys[1].status)
        assertEquals(0, settings.roundRobinIndex)
    }

    @Test
    fun cooldownRecoveryAndLastResortOrdering() {
        val now = 1_700_000_000_000L
        val k1 = makeKey("k1", "Key 1", "AIzaKey1", status = ApiKeyStatus.RATE_LIMITED, cooldownUntil = now + 50_000L)
        val k2 = makeKey("k2", "Key 2", "AIzaKey2", status = ApiKeyStatus.RATE_LIMITED, cooldownUntil = now + 10_000L)
        val settings = ApiPoolSettings(mode = KeySelectionMode.FALLBACK)

        assertFalse(ApiKeyPoolManager.isKeyAvailable(k1, now))
        assertTrue(ApiKeyPoolManager.isKeyAvailable(k1, now + 50_000L))

        val (lastResort, _) = ApiKeyPoolManager.getOrderedCandidateKeys(listOf(k1, k2), settings, now)
        assertEquals(listOf("k2", "k1"), lastResort.map { it.id })
    }

    @Test
    fun autoRetry_retries503AcrossRoundsAndRecovers() = runBlocking {
        val keys = listOf(makeKey("k1", "Key 1", "AIzaKey1"))
        val settings = ApiPoolSettings(mode = KeySelectionMode.FALLBACK)
        val events = mutableListOf<KeyExecutionEvent>()
        val countdowns = mutableListOf<RetryCountdownInfo>()
        var attempts = 0

        val result = ApiKeyPoolManager.executeWithKeyPool(
            keys = keys,
            settings = settings,
            maxRetryRounds = 3,
            retryDelaysMs = listOf(15L, 25L, 35L),
            onEvent = { events.add(it) },
            onRetryCountdown = { countdowns.add(it) },
        ) { _, _ ->
            attempts += 1
            if (attempts <= 2) {
                KeyOperationResult(ok = false, status = 503, error = "Model overloaded")
            } else {
                KeyOperationResult(ok = true, status = 200, data = "recovered")
            }
        }

        assertEquals("recovered", result)
        assertEquals(3, attempts)
        assertEquals(2, events.count { it.type == KeyEventType.RETRY })
        assertEquals(listOf(1, 2), countdowns.map { it.attempt })
        assertEquals(503, countdowns.first().status)
    }

    @Test
    fun permanent401_failsImmediatelyWithoutRetry() = runBlocking {
        val keys = listOf(
            makeKey("k1", "Key 1", "AIzaKey1"),
            makeKey("k2", "Key 2", "AIzaKey2"),
        )
        val settings = ApiPoolSettings(mode = KeySelectionMode.FALLBACK)
        val countdowns = mutableListOf<RetryCountdownInfo>()
        var attempts = 0

        var failed = false
        try {
            ApiKeyPoolManager.executeWithKeyPool<String>(
                keys = keys,
                settings = settings,
                maxRetryRounds = 3,
                retryDelaysMs = listOf(5000L, 10000L),
                onRetryCountdown = { countdowns.add(it) },
            ) { _, _ ->
                attempts += 1
                KeyOperationResult(ok = false, status = 401, error = "Unauthorized")
            }
        } catch (_: IllegalStateException) {
            failed = true
        }

        assertTrue(failed)
        assertEquals(2, attempts)
        assertTrue(countdowns.isEmpty())
    }

    @Test
    fun cancellationDuringBackoff_abortsImmediately() = runBlocking {
        val keys = listOf(makeKey("k1", "Key 1", "AIzaKey1"))
        val settings = ApiPoolSettings(mode = KeySelectionMode.FALLBACK)
        val startedAt = System.currentTimeMillis()
        var caughtCancellation = false

        val job = launch {
            try {
                ApiKeyPoolManager.executeWithKeyPool<String>(
                    keys = keys,
                    settings = settings,
                    maxRetryRounds = 3,
                    retryDelaysMs = listOf(10_000L, 20_000L),
                ) { _, _ ->
                    KeyOperationResult(ok = false, status = 503, error = "Overloaded")
                }
            } catch (_: CancellationException) {
                caughtCancellation = true
            }
        }

        delay(40L)
        job.cancel("User cancelled")
        job.join()

        val elapsed = System.currentTimeMillis() - startedAt
        assertTrue(caughtCancellation)
        assertTrue("Expected fast cancellation (<1500ms) but took ${elapsed}ms", elapsed < 1500L)
    }
}
