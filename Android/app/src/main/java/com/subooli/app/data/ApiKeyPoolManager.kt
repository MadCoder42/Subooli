package com.subooli.app.data

import com.subooli.app.model.ApiKeyItem
import com.subooli.app.model.ApiKeyStatus
import com.subooli.app.model.ApiPoolSettings
import com.subooli.app.model.KeyEventType
import com.subooli.app.model.KeyExecutionEvent
import com.subooli.app.model.KeySelectionMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

data class KeyOperationResult<T>(
    val ok: Boolean,
    val status: Int,
    val retryAfterSec: Int? = null,
    val data: T? = null,
    val error: String? = null,
)

data class RetryCountdownInfo(
    val attempt: Int,
    val maxAttempts: Int,
    val remainingSec: Int,
    val reason: String,
    val status: Int? = null,
)

object ApiKeyPoolManager {

    const val DEFAULT_MAX_RETRY_ROUNDS = 3
    val DEFAULT_RETRY_DELAYS_MS: List<Long> = listOf(2000L, 4000L, 8000L)

    private val TRANSIENT_STATUSES = setOf(0, 408, 429, 500, 502, 503, 504)
    private val INVALID_KEY_400_REGEX = Regex(
        "api[_ ]?key.*invalid|invalid.*api[_ ]?key|api_key_invalid",
        RegexOption.IGNORE_CASE,
    )

    fun createApiKeyItem(
        key: String,
        label: String? = null,
        fallbackIndex: Int = 1,
    ): ApiKeyItem {
        val trimmedKey = key.trim()
        val trimmedLabel = label?.trim()?.takeIf { it.isNotEmpty() } ?: "Key $fallbackIndex"
        return ApiKeyItem(
            id = "key_${UUID.randomUUID().toString().take(8)}",
            label = trimmedLabel,
            key = trimmedKey,
            enabled = true,
            status = ApiKeyStatus.IDLE,
            cooldownUntil = null,
            usageCount = 0,
            lastUsedAt = null,
            lastError = null,
        )
    }

    fun maskApiKey(key: String): String {
        val trimmed = key.trim()
        if (trimmed.length <= 8) return "••••••••"
        return "${trimmed.take(5)}••••${trimmed.takeLast(4)}"
    }

    /**
     * Parses bulk API keys (one per line).
     * Supports `AIza...`, `Label: AIza...`, or `Label | AIza...`.
     * Skips empty lines and `#` / `//` comments, deduplicates against [existing] and itself,
     * and returns only the newly parsed entries.
     */
    fun parseBulkKeys(
        rawText: String,
        existing: List<ApiKeyItem>,
    ): List<ApiKeyItem> {
        val seenKeys = existing.map { it.key.trim() }.toMutableSet()
        val added = mutableListOf<ApiKeyItem>()

        for (rawLine in rawText.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) {
                continue
            }

            var label: String? = null
            var keyValue = line

            val pipeIdx = line.indexOf('|')
            val colonIdx = line.indexOf(':')

            if (pipeIdx > 0) {
                val left = line.substring(0, pipeIdx).trim()
                val right = line.substring(pipeIdx + 1).trim()
                if (right.isNotEmpty()) {
                    label = left.ifEmpty { null }
                    keyValue = right
                }
            } else if (colonIdx > 0) {
                val left = line.substring(0, colonIdx).trim()
                val right = line.substring(colonIdx + 1).trim()
                if (right.isNotEmpty()) {
                    label = left.ifEmpty { null }
                    keyValue = right
                }
            }

            keyValue = keyValue.trim()
            if (keyValue.isEmpty() || !seenKeys.add(keyValue)) {
                continue
            }

            val nextIndex = existing.size + added.size + 1
            added.add(createApiKeyItem(key = keyValue, label = label, fallbackIndex = nextIndex))
        }

        return added
    }

    fun isKeyAvailable(
        item: ApiKeyItem,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        if (!item.enabled) return false
        if (item.status == ApiKeyStatus.INVALID) return false
        val cooldown = item.cooldownUntil
        if (cooldown != null && cooldown > nowMs) return false
        return true
    }

    fun isTransientRetryableStatus(status: Int): Boolean {
        return status in TRANSIENT_STATUSES
    }

    /**
     * Returns (orderedCandidates, nextRoundRobinIndex).
     * Supports both [KeySelectionMode.FALLBACK] and [KeySelectionMode.ROUND_ROBIN].
     * If all enabled non-invalid keys are currently in cooldown, returns them sorted
     * by earliest `cooldownUntil` as a last resort so execution is never permanently stuck.
     */
    fun getOrderedCandidateKeys(
        keys: List<ApiKeyItem>,
        settings: ApiPoolSettings,
        nowMs: Long = System.currentTimeMillis(),
    ): Pair<List<ApiKeyItem>, Int> {
        val activePool = keys.filter { it.enabled && it.status != ApiKeyStatus.INVALID }
        if (activePool.isEmpty()) {
            return emptyList<ApiKeyItem>() to 0
        }

        val available = activePool.filter { isKeyAvailable(it, nowMs) }
        val coolingDown = activePool
            .filter { !isKeyAvailable(it, nowMs) }
            .sortedBy { it.cooldownUntil ?: 0L }

        if (available.isEmpty()) {
            val nextIdx = if (settings.mode == KeySelectionMode.ROUND_ROBIN) {
                Math.floorMod(settings.roundRobinIndex + 1, activePool.size)
            } else {
                settings.roundRobinIndex
            }
            return coolingDown to nextIdx
        }

        if (settings.mode == KeySelectionMode.ROUND_ROBIN) {
            val startIdx = Math.floorMod(settings.roundRobinIndex, activePool.size)
            val rotated = activePool.subList(startIdx, activePool.size) + activePool.subList(0, startIdx)
            val rotatedAvailable = rotated.filter { isKeyAvailable(it, nowMs) }
            val firstChosen = rotatedAvailable.first()
            val chosenPoolIdx = activePool.indexOfFirst { it.id == firstChosen.id }
            val nextIdx = if (chosenPoolIdx >= 0) {
                (chosenPoolIdx + 1) % activePool.size
            } else {
                (startIdx + 1) % activePool.size
            }
            return rotatedAvailable to nextIdx
        }

        return available to settings.roundRobinIndex
    }

    private fun isInvalidApiKey400(status: Int, error: String?): Boolean {
        if (status != 400 || error.isNullOrBlank()) return false
        return INVALID_KEY_400_REGEX.containsMatchIn(error)
    }

    private suspend fun sleepWithCountdown(
        delayMs: Long,
        onTick: (Int) -> Unit,
    ) {
        currentCoroutineContext().ensureActive()
        val totalMs = max(0L, delayMs)
        if (totalMs == 0L) return

        var remainingMs = totalMs
        while (remainingMs > 0L) {
            currentCoroutineContext().ensureActive()
            val remainingSec = max(1, ceil(remainingMs / 1000.0).toInt())
            onTick(remainingSec)
            val step = min(1000L, remainingMs)
            delay(step)
            remainingMs -= step
        }
    }

    suspend fun <T> executeWithKeyPool(
        keys: List<ApiKeyItem>,
        settings: ApiPoolSettings,
        maxRetryRounds: Int = DEFAULT_MAX_RETRY_ROUNDS,
        retryDelaysMs: List<Long> = DEFAULT_RETRY_DELAYS_MS,
        onKeysChange: (List<ApiKeyItem>) -> Unit = {},
        onSettingsChange: (ApiPoolSettings) -> Unit = {},
        onEvent: (KeyExecutionEvent) -> Unit = {},
        onRetryCountdown: (RetryCountdownInfo) -> Unit = {},
        operation: suspend (apiKey: String, item: ApiKeyItem) -> KeyOperationResult<T>,
    ): T {
        currentCoroutineContext().ensureActive()

        val safeMaxRetries = max(0, maxRetryRounds)
        val effectiveDelays = retryDelaysMs.ifEmpty { DEFAULT_RETRY_DELAYS_MS }

        var currentKeys = keys.toList()
        var currentSettings = settings

        fun updateKey(id: String, transform: (ApiKeyItem) -> ApiKeyItem) {
            currentKeys = currentKeys.map { if (it.id == id) transform(it) else it }
            onKeysChange(currentKeys)
        }

        var lastError = "All API keys failed"
        var lastStatus: Int? = null
        var lastKeyId = ""
        var lastKeyLabel = ""
        var lastNextRrIndex = currentSettings.roundRobinIndex

        for (round in 0..safeMaxRetries) {
            currentCoroutineContext().ensureActive()
            val nowMs = System.currentTimeMillis()

            // Clear expired cooldowns before selecting candidates
            var expiredCleared = false
            currentKeys = currentKeys.map { item ->
                if (
                    item.status == ApiKeyStatus.RATE_LIMITED &&
                    item.cooldownUntil != null &&
                    item.cooldownUntil <= nowMs
                ) {
                    expiredCleared = true
                    item.copy(status = ApiKeyStatus.IDLE, cooldownUntil = null)
                } else {
                    item
                }
            }
            if (expiredCleared) {
                onKeysChange(currentKeys)
            }

            val (candidates, nextRoundRobinIndex) = getOrderedCandidateKeys(
                keys = currentKeys,
                settings = currentSettings,
                nowMs = nowMs,
            )
            lastNextRrIndex = nextRoundRobinIndex

            if (candidates.isEmpty()) {
                if (round == 0) {
                    throw IllegalStateException(
                        "No enabled valid API keys available. Add or enable a Gemini API key.",
                    )
                }
                break
            }

            var hadRetryableFailure = false

            for (i in candidates.indices) {
                currentCoroutineContext().ensureActive()
                val candidate = candidates[i]
                val hasNext = i < candidates.lastIndex
                lastKeyId = candidate.id
                lastKeyLabel = candidate.label

                onEvent(
                    KeyExecutionEvent(
                        type = KeyEventType.ATTEMPT,
                        keyId = candidate.id,
                        keyLabel = candidate.label,
                        message = "Using key ${candidate.label}",
                    ),
                )

                val result: KeyOperationResult<T> = try {
                    operation(candidate.key, candidate)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    KeyOperationResult(
                        ok = false,
                        status = 0,
                        error = t.message ?: "Network request failed",
                    )
                }

                if (result.ok) {
                    val activePool = currentKeys.filter {
                        it.enabled && it.status != ApiKeyStatus.INVALID
                    }
                    updateKey(candidate.id) { key ->
                        key.copy(
                            status = ApiKeyStatus.HEALTHY,
                            usageCount = key.usageCount + 1,
                            lastUsedAt = System.currentTimeMillis(),
                            cooldownUntil = null,
                            lastError = null,
                        )
                    }

                    if (
                        currentSettings.mode == KeySelectionMode.ROUND_ROBIN &&
                        activePool.isNotEmpty()
                    ) {
                        val usedPoolIdx = activePool.indexOfFirst { it.id == candidate.id }
                        val nextIdx = if (usedPoolIdx >= 0) {
                            (usedPoolIdx + 1) % activePool.size
                        } else {
                            nextRoundRobinIndex
                        }
                        currentSettings = currentSettings.copy(roundRobinIndex = nextIdx)
                        onSettingsChange(currentSettings)
                    }

                    onEvent(
                        KeyExecutionEvent(
                            type = KeyEventType.SUCCESS,
                            keyId = candidate.id,
                            keyLabel = candidate.label,
                            status = result.status,
                            message = "Succeeded with ${candidate.label}",
                        ),
                    )

                    @Suppress("UNCHECKED_CAST")
                    return result.data as T
                }

                val status = result.status
                val errorMsg = result.error?.takeIf { it.isNotBlank() }
                    ?: "Request failed with HTTP $status"
                lastError = errorMsg
                lastStatus = status

                if (status == 429) {
                    hadRetryableFailure = true
                    val cooldownSec = result.retryAfterSec?.takeIf { it > 0 }
                        ?: currentSettings.cooldownSeconds.takeIf { it > 0 }
                        ?: 60
                    val cooldownUntil = System.currentTimeMillis() + cooldownSec * 1000L

                    updateKey(candidate.id) { key ->
                        key.copy(
                            status = ApiKeyStatus.RATE_LIMITED,
                            cooldownUntil = cooldownUntil,
                            lastError = errorMsg,
                        )
                    }

                    onEvent(
                        KeyExecutionEvent(
                            type = KeyEventType.RATE_LIMIT,
                            keyId = candidate.id,
                            keyLabel = candidate.label,
                            status = 429,
                            message = "${candidate.label} hit rate limit (cooldown ${cooldownSec}s)",
                        ),
                    )

                    if (hasNext) {
                        val nextCandidate = candidates[i + 1]
                        onEvent(
                            KeyExecutionEvent(
                                type = KeyEventType.FALLBACK,
                                keyId = nextCandidate.id,
                                keyLabel = nextCandidate.label,
                                status = 429,
                                message = "Switching from ${candidate.label} to ${nextCandidate.label}",
                            ),
                        )
                        continue
                    }
                    break
                }

                if (status == 401 || status == 403 || isInvalidApiKey400(status, errorMsg)) {
                    updateKey(candidate.id) { key ->
                        key.copy(
                            status = ApiKeyStatus.INVALID,
                            cooldownUntil = null,
                            lastError = errorMsg,
                        )
                    }

                    onEvent(
                        KeyExecutionEvent(
                            type = KeyEventType.ERROR,
                            keyId = candidate.id,
                            keyLabel = candidate.label,
                            status = status,
                            message = "${candidate.label} is invalid or unauthorized",
                        ),
                    )

                    if (hasNext) {
                        val nextCandidate = candidates[i + 1]
                        onEvent(
                            KeyExecutionEvent(
                                type = KeyEventType.FALLBACK,
                                keyId = nextCandidate.id,
                                keyLabel = nextCandidate.label,
                                status = status,
                                message = "Switching from ${candidate.label} to ${nextCandidate.label}",
                            ),
                        )
                        continue
                    }
                    break
                }

                if (isTransientRetryableStatus(status)) {
                    hadRetryableFailure = true
                    updateKey(candidate.id) { key ->
                        key.copy(lastError = errorMsg)
                    }

                    onEvent(
                        KeyExecutionEvent(
                            type = KeyEventType.ERROR,
                            keyId = candidate.id,
                            keyLabel = candidate.label,
                            status = status,
                            message = "${candidate.label} received transient error (${if (status == 0) "network" else status})",
                        ),
                    )

                    if (hasNext) {
                        val nextCandidate = candidates[i + 1]
                        onEvent(
                            KeyExecutionEvent(
                                type = KeyEventType.FALLBACK,
                                keyId = nextCandidate.id,
                                keyLabel = nextCandidate.label,
                                status = status,
                                message = "Falling back to ${nextCandidate.label}",
                            ),
                        )
                        continue
                    }
                    break
                }

                // Permanent non-retriable 4xx error
                updateKey(candidate.id) { key -> key.copy(lastError = errorMsg) }
                onEvent(
                    KeyExecutionEvent(
                        type = KeyEventType.ERROR,
                        keyId = candidate.id,
                        keyLabel = candidate.label,
                        status = status,
                        message = errorMsg,
                    ),
                )
                throw IllegalStateException(errorMsg)
            }

            val remainingEnabledValid = currentKeys.any {
                it.enabled && it.status != ApiKeyStatus.INVALID
            }
            if (!hadRetryableFailure || !remainingEnabledValid || round >= safeMaxRetries) {
                break
            }

            val attempt = round + 1
            val delayMs = effectiveDelays.getOrElse(round) { effectiveDelays.last() }
            val initialSec = max(1, ceil(delayMs / 1000.0).toInt())

            onEvent(
                KeyExecutionEvent(
                    type = KeyEventType.RETRY,
                    keyId = lastKeyId,
                    keyLabel = lastKeyLabel,
                    status = lastStatus,
                    message = "Retrying ($attempt/$safeMaxRetries) in ${initialSec}s",
                ),
            )

            sleepWithCountdown(delayMs) { remainingSec ->
                onRetryCountdown(
                    RetryCountdownInfo(
                        attempt = attempt,
                        maxAttempts = safeMaxRetries,
                        remainingSec = remainingSec,
                        reason = lastError,
                        status = lastStatus,
                    ),
                )
            }
        }

        if (currentSettings.mode == KeySelectionMode.ROUND_ROBIN) {
            currentSettings = currentSettings.copy(roundRobinIndex = lastNextRrIndex)
            onSettingsChange(currentSettings)
        }

        throw IllegalStateException(lastError)
    }
}
