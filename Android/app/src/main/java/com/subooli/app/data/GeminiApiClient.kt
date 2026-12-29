package com.subooli.app.data

import com.subooli.app.model.ApiConnectionMode
import com.subooli.app.model.ApiKeyItem
import com.subooli.app.model.ApiPoolSettings
import com.subooli.app.model.GeminiModelInfo
import com.subooli.app.model.KeyEventType
import com.subooli.app.model.KeyExecutionEvent
import com.subooli.app.model.SubtitleCue
import com.subooli.app.model.TranscriptionCheckpoint
import com.subooli.app.model.TranscriptionConfig
import com.subooli.app.model.TranscriptionMode
import com.subooli.app.model.TranscriptionProgress
import com.subooli.app.model.TranscriptionStage
import com.subooli.app.model.TranslationTone
import com.subooli.app.model.WordToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong

data class AudioChunkData(
    val index: Int,
    val startOffsetSec: Double,
    val durationSec: Double,
    val wavBase64: String,
    val mimeType: String = "audio/wav",
)

data class SupportedLanguageOption(
    val code: String,
    val nameFa: String,
    val nameEn: String,
    val nativeName: String,
)

data class KeyTestResult(
    val ok: Boolean,
    val status: Int,
    val latencyMs: Long,
    val error: String? = null,
)

data class RawWordTimestamp(
    val word: String,
    val start: Double,
    val end: Double,
)

data class ParsedGeminiTranscription(
    val language: String? = null,
    val direction: String? = null,
    val words: List<RawWordTimestamp> = emptyList(),
)

data class TranscriptionResult(
    val cues: List<SubtitleCue>,
    val words: List<WordToken>,
    val detectedLanguage: String,
)

class TranscriptionPartialError(
    message: String,
    val checkpoint: TranscriptionCheckpoint,
    val partialCues: List<SubtitleCue>,
    val aborted: Boolean = false,
) : Exception(message)

object GeminiApiClient {

    const val DEFAULT_GEMINI_MODEL = "gemini-4-helium"
    const val DEFAULT_CHUNK_DURATION_SEC = 60

    private const val GEMINI_API_BASE = "https://generativelanguage.googleapis.com/v1beta"
    private const val MIN_WORD_DURATION = 0.08
    private const val PAUSE_SPLIT_THRESHOLD_SEC = 0.65

    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private val MODEL_ID_REGEX = Regex("^[a-zA-Z0-9._-]+$")
    private val RTL_CHAR_REGEX = Regex("[\\u0590-\\u08FF\\uFB1D-\\uFDFF\\uFE70-\\uFEFF]")
    private val LTR_CHAR_REGEX = Regex("[A-Za-z\\u00C0-\\u024F\\u0400-\\u04FF]")
    private val SENTENCE_END_REGEX = Regex("[.!?؟…][\"'»”)\\]]*$")

    private val jsonParser = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    val SUPPORTED_LANGUAGES: List<SupportedLanguageOption> = listOf(
        SupportedLanguageOption("auto", "تشخیص خودکار", "Auto Detect", "Auto"),
        SupportedLanguageOption("fa", "فارسی", "Persian", "فارسی"),
        SupportedLanguageOption("en", "انگلیسی", "English", "English"),
        SupportedLanguageOption("ar", "عربی", "Arabic", "العربية"),
        SupportedLanguageOption("tr", "ترکی", "Turkish", "Türkçe"),
        SupportedLanguageOption("es", "اسپانیایی", "Spanish", "Español"),
        SupportedLanguageOption("fr", "فرانسوی", "French", "Français"),
        SupportedLanguageOption("de", "آلمانی", "German", "Deutsch"),
        SupportedLanguageOption("ru", "روسی", "Russian", "Русский"),
        SupportedLanguageOption("ja", "ژاپنی", "Japanese", "日本語"),
        SupportedLanguageOption("ko", "کره‌ای", "Korean", "한국어"),
    )

    internal var httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    fun isValidModelId(model: String): Boolean {
        if (model.isEmpty() || model.length > 120) return false
        if (model.contains("..")) return false
        return MODEL_ID_REGEX.matches(model)
    }

    fun getModelSortRank(modelId: String): Int {
        val id = modelId.lowercase(Locale.ROOT)
        return when {
            id == DEFAULT_GEMINI_MODEL -> 0
            id.startsWith("gemini-4") -> 1
            id == "gemini-flash-latest" -> 2
            id.startsWith("gemini-2.5-flash") -> 3
            id.startsWith("gemini-2.5-pro") -> 4
            id.startsWith("gemini-2.5") -> 5
            id.startsWith("gemini-2.0-flash") -> 6
            id.startsWith("gemini-2.0") -> 7
            id.startsWith("gemini-pro-latest") -> 8
            id.startsWith("gemini-") -> 9
            else -> 12
        }
    }

    fun detectTextDirection(text: String): String {
        if (text.isEmpty()) return "ltr"
        val rtlCount = RTL_CHAR_REGEX.findAll(text).count()
        if (rtlCount == 0) return "ltr"
        val ltrCount = LTR_CHAR_REGEX.findAll(text).count()
        return if (rtlCount >= ltrCount) "rtl" else "ltr"
    }

    private fun roundTime(seconds: Double): Double {
        return (seconds * 1000.0).roundToLong() / 1000.0
    }

    fun normalizeWordTimestamps(
        words: List<RawWordTimestamp>,
        offsetSec: Double = 0.0,
        maxDurationSec: Double? = null,
    ): List<WordToken> {
        val cleaned = words.mapNotNull { item ->
            val trimmed = item.word.trim()
            if (trimmed.isEmpty() || !item.start.isFinite()) {
                null
            } else {
                RawWordTimestamp(trimmed, item.start, item.end)
            }
        }

        val maxEnd = maxDurationSec?.takeIf { it.isFinite() }?.let { offsetSec + it }
        val result = mutableListOf<WordToken>()

        for ((i, raw) in cleaned.withIndex()) {
            var start = max(0.0, raw.start) + offsetSec
            var end = if (raw.end.isFinite()) {
                max(0.0, raw.end) + offsetSec
            } else {
                start + MIN_WORD_DURATION
            }

            if (result.isNotEmpty()) {
                val prev = result.last()
                if (start < prev.end) {
                    if (start >= prev.start + MIN_WORD_DURATION) {
                        result[result.lastIndex] = prev.copy(end = roundTime(start))
                    } else {
                        start = prev.end
                    }
                }
            }

            if (end < start + MIN_WORD_DURATION) {
                end = start + MIN_WORD_DURATION
            }

            if (maxEnd != null && end > maxEnd) {
                end = if (start + MIN_WORD_DURATION <= maxEnd) {
                    maxEnd
                } else {
                    start + MIN_WORD_DURATION
                }
            }

            val roundedStart = roundTime(start)
            val roundedEnd = roundTime(end)
            result.add(
                WordToken(
                    id = "w_${i}_${(roundedStart * 1000.0).roundToLong()}",
                    word = raw.word,
                    start = roundedStart,
                    end = roundedEnd,
                ),
            )
        }

        return result
    }

    fun buildCuesFromWords(
        words: List<WordToken>,
        maxWordsPerLine: Int,
    ): List<SubtitleCue> {
        if (words.isEmpty()) return emptyList()

        val limit = maxWordsPerLine.coerceIn(1, 8)
        val cues = mutableListOf<SubtitleCue>()
        val buffer = mutableListOf<WordToken>()

        fun flushBuffer() {
            if (buffer.isEmpty()) return
            val cueWords = buffer.toList()
            val joined = cueWords.joinToString(" ") { it.word }
            val cueIndex = cues.size
            cues.add(
                SubtitleCue(
                    id = "cue_${cueIndex}_${(cueWords.first().start * 1000.0).roundToLong()}",
                    words = cueWords,
                    start = cueWords.first().start,
                    end = cueWords.last().end,
                    direction = detectTextDirection(joined),
                ),
            )
            buffer.clear()
        }

        for (word in words) {
            if (buffer.isNotEmpty()) {
                val prev = buffer.last()
                val gap = word.start - prev.end
                if (gap > PAUSE_SPLIT_THRESHOLD_SEC) {
                    flushBuffer()
                }
            }

            buffer.add(word)

            val endsSentence = SENTENCE_END_REGEX.containsMatchIn(word.word)
            if (buffer.size >= limit || endsSentence) {
                flushBuffer()
            }
        }

        flushBuffer()
        return cues
    }

    /**
     * Parses Gemini's JSON text output cleanly, stripping markdown fences or stray wrapper text
     * and tolerating malformed numeric strings or missing optional fields.
     */
    fun parseGeminiJsonOutput(rawText: String): ParsedGeminiTranscription {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return ParsedGeminiTranscription()

        val stripped = trimmed
            .replace(Regex("^```(?:json)?\\s*", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*```$"), "")
            .trim()

        val candidateJson = extractOuterJsonObject(stripped) ?: stripped
        val root = try {
            jsonParser.parseToJsonElement(candidateJson).jsonObject
        } catch (_: Throwable) {
            // Attempt minimal repair for stray unescaped backslashes
            val repaired = candidateJson.replace(Regex("\\\\(?![\"\\\\/bfnrtu])"), "\\\\\\\\")
            jsonParser.parseToJsonElement(repaired).jsonObject
        }

        val language = root["language"]?.jsonPrimitive?.contentOrNull
        val direction = root["direction"]?.jsonPrimitive?.contentOrNull
        val rawWords = root["words"] as? JsonArray ?: JsonArray(emptyList())

        val words = rawWords.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val word = obj["word"]?.jsonPrimitive?.contentOrNull?.trim() ?: return@mapNotNull null
            if (word.isEmpty()) return@mapNotNull null
            val start = parseFlexibleDouble(obj["start"]) ?: return@mapNotNull null
            val end = parseFlexibleDouble(obj["end"]) ?: (start + MIN_WORD_DURATION)
            RawWordTimestamp(word = word, start = start, end = end)
        }

        return ParsedGeminiTranscription(
            language = language,
            direction = direction,
            words = words,
        )
    }

    private fun extractOuterJsonObject(text: String): String? {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return text.substring(start, end + 1)
    }

    private fun parseFlexibleDouble(element: JsonElement?): Double? {
        val primitive = element as? JsonPrimitive ?: return null
        primitive.doubleOrNull?.let { return it }
        return primitive.contentOrNull?.trim()?.toDoubleOrNull()
    }

    private fun encodeUrlParam(value: String): String {
        return URLEncoder.encode(value, "UTF-8")
    }

    private fun normalizedWorkerBaseUrl(settings: ApiPoolSettings): String? {
        val trimmed = settings.workerBaseUrl.trim().trimEnd('/')
        if (trimmed.isEmpty()) return null
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    private fun sanitizeErrorText(text: String, apiKey: String): String {
        var clean = text
        if (apiKey.isNotEmpty()) {
            clean = clean.replace(apiKey, "[REDACTED]")
            clean = clean.replace(encodeUrlParam(apiKey), "[REDACTED]")
        }
        return clean
    }

    private fun extractApiErrorMessage(rawBody: String, statusCode: Int, apiKey: String): String {
        val parsed = runCatching {
            val root = jsonParser.parseToJsonElement(rawBody).jsonObject
            val errElem = root["error"]
            when (errElem) {
                is JsonPrimitive -> errElem.contentOrNull
                is JsonObject -> errElem["message"]?.jsonPrimitive?.contentOrNull
                else -> null
            }
        }.getOrNull()

        val message = parsed?.takeIf { it.isNotBlank() }
            ?: "Gemini API error (HTTP $statusCode)"
        return sanitizeErrorText(message, apiKey)
    }

    private fun parseRetryAfterSeconds(headerValue: String?): Int? {
        if (headerValue.isNullOrBlank()) return null
        val numeric = headerValue.trim().toDoubleOrNull()
        if (numeric != null && numeric.isFinite() && numeric > 0) {
            return kotlin.math.ceil(numeric).roundToInt()
        }
        return null
    }

    private suspend fun executeHttpRequest(request: Request): Pair<Int, Pair<String, String?>> {
        return suspendCancellableCoroutine { cont ->
            val call = httpClient.newCall(request)
            cont.invokeOnCancellation {
                call.cancel()
            }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isCancelled) return
                    cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { res ->
                        val status = res.code
                        val retryAfter = res.header("Retry-After")
                        val bodyStr = runCatching { res.body?.string().orEmpty() }.getOrDefault("")
                        if (!cont.isCancelled) {
                            cont.resume(status to (bodyStr to retryAfter))
                        }
                    }
                }
            })
        }
    }

    suspend fun testApiKey(
        apiKey: String,
        settings: ApiPoolSettings,
    ): KeyTestResult {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isEmpty()) {
            return KeyTestResult(ok = false, status = 400, latencyMs = 0, error = "API key is empty")
        }

        val startedAt = System.currentTimeMillis()

        val request = if (settings.connectionMode == ApiConnectionMode.CLOUDFLARE_WORKER) {
            val baseUrl = normalizedWorkerBaseUrl(settings)
                ?: return KeyTestResult(
                    ok = false,
                    status = 400,
                    latencyMs = 0,
                    error = "Cloudflare Worker URL is required",
                )
            Request.Builder()
                .url("$baseUrl/api/test-key")
                .post(ByteArray(0).toRequestBody(JSON_MEDIA_TYPE))
                .header("x-gemini-api-key", trimmedKey)
                .header("Accept", "application/json")
                .build()
        } else {
            Request.Builder()
                .url("$GEMINI_API_BASE/models?pageSize=1&key=${encodeUrlParam(trimmedKey)}")
                .get()
                .header("Accept", "application/json")
                .build()
        }

        return try {
            val (status, payload) = executeHttpRequest(request)
            val (bodyStr, _) = payload
            val latencyMs = max(0L, System.currentTimeMillis() - startedAt)

            if (settings.connectionMode == ApiConnectionMode.CLOUDFLARE_WORKER) {
                val parsed = runCatching { jsonParser.parseToJsonElement(bodyStr).jsonObject }.getOrNull()
                val ok = parsed?.get("ok")?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull()
                    ?: (status in 200..299)
                val reportedStatus = parsed?.get("status")?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    ?: status
                val reportedLatency = parsed?.get("latencyMs")?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                    ?: latencyMs
                val err = if (ok) null else extractApiErrorMessage(bodyStr, reportedStatus, trimmedKey)
                KeyTestResult(ok = ok, status = reportedStatus, latencyMs = reportedLatency, error = err)
            } else {
                val ok = status in 200..299
                val err = if (ok) null else extractApiErrorMessage(bodyStr, status, trimmedKey)
                KeyTestResult(ok = ok, status = status, latencyMs = latencyMs, error = err)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val latencyMs = max(0L, System.currentTimeMillis() - startedAt)
            KeyTestResult(
                ok = false,
                status = 0,
                latencyMs = latencyMs,
                error = sanitizeErrorText(t.message ?: "Network error", trimmedKey),
            )
        }
    }

    suspend fun fetchAvailableModels(
        keys: List<ApiKeyItem>,
        settings: ApiPoolSettings,
        onKeysChange: (List<ApiKeyItem>) -> Unit = {},
        onSettingsChange: (ApiPoolSettings) -> Unit = {},
        onEvent: (KeyExecutionEvent) -> Unit = {},
    ): List<GeminiModelInfo> {
        return ApiKeyPoolManager.executeWithKeyPool(
            keys = keys,
            settings = settings,
            onKeysChange = onKeysChange,
            onSettingsChange = onSettingsChange,
            onEvent = onEvent,
        ) { apiKey, _ ->
            val request = if (settings.connectionMode == ApiConnectionMode.CLOUDFLARE_WORKER) {
                val baseUrl = normalizedWorkerBaseUrl(settings)
                    ?: return@executeWithKeyPool KeyOperationResult(
                        ok = false,
                        status = 400,
                        error = "Cloudflare Worker URL is required",
                    )
                Request.Builder()
                    .url("$baseUrl/api/models")
                    .get()
                    .header("x-gemini-api-key", apiKey)
                    .header("Accept", "application/json")
                    .build()
            } else {
                Request.Builder()
                    .url("$GEMINI_API_BASE/models?pageSize=200&key=${encodeUrlParam(apiKey)}")
                    .get()
                    .header("Accept", "application/json")
                    .build()
            }

            val (status, payload) = executeHttpRequest(request)
            val (bodyStr, retryAfter) = payload

            if (status !in 200..299) {
                return@executeWithKeyPool KeyOperationResult(
                    ok = false,
                    status = status,
                    retryAfterSec = parseRetryAfterSeconds(retryAfter),
                    error = extractApiErrorMessage(bodyStr, status, apiKey),
                )
            }

            val models = parseModelsResponse(bodyStr)
            KeyOperationResult(ok = true, status = status, data = models)
        }
    }

    fun parseModelsResponse(rawBody: String): List<GeminiModelInfo> {
        val root = runCatching { jsonParser.parseToJsonElement(rawBody).jsonObject }.getOrNull()
            ?: return emptyList()
        val rawModels = root["models"] as? JsonArray ?: return emptyList()

        return rawModels.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val rawName = obj["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val id = rawName.removePrefix("models/")
            val displayName = obj["displayName"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: id
            val description = obj["description"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val methods = (obj["supportedGenerationMethods"] as? JsonArray)
                ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                .orEmpty()
            GeminiModelInfo(
                id = id,
                displayName = displayName,
                description = description,
                supportedGenerationMethods = methods,
            )
        }.sortedWith(
            compareBy<GeminiModelInfo> { getModelSortRank(it.id) }
                .thenBy { it.id },
        )
    }

    private fun getLanguageEnglishName(code: String): String {
        return SUPPORTED_LANGUAGES.firstOrNull { it.code == code }?.nameEn ?: code
    }

    private fun buildTranscriptionPrompt(
        config: TranscriptionConfig,
        chunkDurationSec: Double,
    ): String {
        val sourceHint = if (
            config.mode == TranscriptionMode.TRANSLATE &&
            config.sourceLanguage.isNotBlank() &&
            config.sourceLanguage != "auto"
        ) {
            "The spoken language in the audio is ${getLanguageEnglishName(config.sourceLanguage)} (${config.sourceLanguage})."
        } else {
            "Detect the exact spoken language automatically."
        }

        val durationStr = String.format(Locale.US, "%.2f", chunkDurationSec)
        val durationHint =
            "This audio clip is $durationStr seconds long. Every word's start and end timestamp must be in seconds relative to the start of this clip (0.00 to $durationStr)."

        if (config.mode == TranscriptionMode.TRANSLATE) {
            val targetCode = config.targetLanguage.ifBlank { "fa" }
            val targetName = getLanguageEnglishName(targetCode)
            val toneInstruction = when {
                config.tone == TranslationTone.COLLOQUIAL && targetCode == "fa" ->
                    "Use natural, everyday conversational spoken Persian (فارسی محاوره‌ای و روزمره مثل گفتار طبیعی، مثلاً «می‌خوام»، «بگو»، «چطوره») rather than stiff bookish phrasing."
                config.tone == TranslationTone.COLLOQUIAL ->
                    "Use natural, everyday conversational colloquial $targetName as spoken in modern social media videos."
                targetCode == "fa" ->
                    "Use clean, polished formal standard Persian (فارسی رسمی و معیار کتابی، با املا و نیم‌فاصله دقیق)."
                else ->
                    "Use clean, accurate formal standard $targetName."
            }

            return listOf(
                "You are an expert audiovisual subtitle translator and word-level timing aligner.",
                sourceHint,
                "Listen carefully to the audio and translate every spoken phrase into $targetName ($targetCode).",
                toneInstruction,
                "Output every translated word individually in the `words` array with tight, accurate `start` and `end` timestamps (in seconds) aligned to when the corresponding speech occurs in the audio.",
                "For Persian or Arabic output, use accurate native script, proper spacing and half-space (ZWNJ), never transliterate into Latin characters.",
                "Do not omit spoken content, do not add commentary, and keep timestamps strictly monotonic and non-overlapping.",
                durationHint,
            ).joinToString("\n")
        }

        return listOf(
            "You are an expert speech-to-text transcriber and word-level timestamp aligner.",
            sourceHint,
            "Transcribe the audio verbatim word-by-word in the exact spoken language.",
            "If the spoken language is Persian (Farsi), write accurate Persian script with proper spelling and ZWNJ half-spaces (e.g. «می‌کنم», «می‌شود») and NEVER transliterate Persian into Finglish/Latin.",
            "Output every spoken word individually in the `words` array with precise `start` and `end` timestamps in seconds.",
            "Preserve natural punctuation attached to the end of sentences where appropriate. Do not skip words or hallucinate speech during silence.",
            durationHint,
        ).joinToString("\n")
    }

    private fun buildGenerationConfigJson(): JsonObject = buildJsonObject {
        put("temperature", 0.1)
        put("responseMimeType", "application/json")
        put(
            "responseSchema",
            buildJsonObject {
                put("type", "OBJECT")
                put(
                    "properties",
                    buildJsonObject {
                        put("language", buildJsonObject { put("type", "STRING") })
                        put(
                            "direction",
                            buildJsonObject {
                                put("type", "STRING")
                                put(
                                    "enum",
                                    buildJsonArray {
                                        add(JsonPrimitive("rtl"))
                                        add(JsonPrimitive("ltr"))
                                    },
                                )
                            },
                        )
                        put(
                            "words",
                            buildJsonObject {
                                put("type", "ARRAY")
                                put(
                                    "items",
                                    buildJsonObject {
                                        put("type", "OBJECT")
                                        put(
                                            "properties",
                                            buildJsonObject {
                                                put("word", buildJsonObject { put("type", "STRING") })
                                                put("start", buildJsonObject { put("type", "NUMBER") })
                                                put("end", buildJsonObject { put("type", "NUMBER") })
                                            },
                                        )
                                        put(
                                            "required",
                                            buildJsonArray {
                                                add(JsonPrimitive("word"))
                                                add(JsonPrimitive("start"))
                                                add(JsonPrimitive("end"))
                                            },
                                        )
                                    },
                                )
                            },
                        )
                    },
                )
                put(
                    "required",
                    buildJsonArray {
                        add(JsonPrimitive("language"))
                        add(JsonPrimitive("direction"))
                        add(JsonPrimitive("words"))
                    },
                )
            },
        )
    }

    private fun buildContentsJson(prompt: String, chunk: AudioChunkData): JsonArray = buildJsonArray {
        add(
            buildJsonObject {
                put("role", "user")
                put(
                    "parts",
                    buildJsonArray {
                        add(buildJsonObject { put("text", prompt) })
                        add(
                            buildJsonObject {
                                put(
                                    "inlineData",
                                    buildJsonObject {
                                        put("mimeType", chunk.mimeType)
                                        put("data", chunk.wavBase64)
                                    },
                                )
                            },
                        )
                    },
                )
            },
        )
    }

    private fun extractCandidateText(rawResponseBody: String): String {
        val root = jsonParser.parseToJsonElement(rawResponseBody).jsonObject
        val candidates = root["candidates"] as? JsonArray ?: return ""
        val first = candidates.firstOrNull() as? JsonObject ?: return ""
        val content = first["content"] as? JsonObject ?: return ""
        val parts = content["parts"] as? JsonArray ?: return ""
        return parts.mapNotNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull }
            .joinToString("")
            .trim()
    }

    suspend fun transcribeAudioChunks(
        chunks: List<AudioChunkData>,
        config: TranscriptionConfig,
        keys: List<ApiKeyItem>,
        settings: ApiPoolSettings,
        resumeCheckpoint: TranscriptionCheckpoint? = null,
        maxRetryRounds: Int = ApiKeyPoolManager.DEFAULT_MAX_RETRY_ROUNDS,
        retryDelaysMs: List<Long> = ApiKeyPoolManager.DEFAULT_RETRY_DELAYS_MS,
        onKeysChange: (List<ApiKeyItem>) -> Unit = {},
        onSettingsChange: (ApiPoolSettings) -> Unit = {},
        onEvent: (KeyExecutionEvent) -> Unit = {},
        onProgress: (TranscriptionProgress) -> Unit = {},
        onChunkComplete: (TranscriptionCheckpoint, List<SubtitleCue>) -> Unit = { _, _ -> },
    ): TranscriptionResult {
        currentCoroutineContext().ensureActive()

        val model = config.model.trim().ifEmpty { DEFAULT_GEMINI_MODEL }
        if (!isValidModelId(model)) {
            throw IllegalArgumentException("Invalid Gemini model identifier: $model")
        }

        val configuredChunkSec = config.chunkDurationSec
            .takeIf { it > 0 } ?: DEFAULT_CHUNK_DURATION_SEC
        val chunkDurationSec = resumeCheckpoint?.chunkDurationSec ?: configuredChunkSec
        val canResume = resumeCheckpoint != null &&
            resumeCheckpoint.completedChunks > 0 &&
            resumeCheckpoint.completedChunks < chunks.size &&
            resumeCheckpoint.totalChunks == chunks.size

        val startChunkIndex = if (canResume) resumeCheckpoint!!.completedChunks else 0
        val allWords = if (canResume) resumeCheckpoint!!.words.toMutableList() else mutableListOf()

        var detectedLanguage = when {
            canResume && resumeCheckpoint!!.detectedLanguage.isNotBlank() -> resumeCheckpoint.detectedLanguage
            config.mode == TranscriptionMode.TRANSLATE -> config.targetLanguage
            else -> "auto"
        }

        var latestKeys = keys
        var latestSettings = settings
        var activeKeyLabel: String? = null
        var latestCheckpoint: TranscriptionCheckpoint? = if (canResume) {
            resumeCheckpoint!!.copy(words = allWords.toList())
        } else {
            null
        }

        fun emitProgress(progress: TranscriptionProgress) {
            onProgress(
                progress.copy(
                    activeKeyLabel = progress.activeKeyLabel ?: activeKeyLabel,
                ),
            )
        }

        val generationConfigJson = buildGenerationConfigJson()

        for (i in startChunkIndex until chunks.size) {
            val chunk = chunks[i]
            val baseChunkProgress = 0.25f + (i.toFloat() / chunks.size.coerceAtLeast(1)) * 0.65f

            try {
                currentCoroutineContext().ensureActive()
            } catch (ce: CancellationException) {
                if (latestCheckpoint != null && latestCheckpoint.completedChunks > 0) {
                    val partialCues = buildCuesFromWords(allWords, config.maxWordsPerLine)
                    throw TranscriptionPartialError(
                        message = "Transcription cancelled",
                        checkpoint = latestCheckpoint.copy(lastError = "Transcription cancelled"),
                        partialCues = partialCues,
                        aborted = true,
                    )
                }
                throw ce
            }

            emitProgress(
                TranscriptionProgress(
                    stage = TranscriptionStage.TRANSCRIBING,
                    progress = baseChunkProgress,
                    chunkIndex = i + 1,
                    totalChunks = chunks.size,
                    isRetrying = false,
                ),
            )

            val prompt = buildTranscriptionPrompt(config, chunk.durationSec)
            val contentsJson = buildContentsJson(prompt, chunk)

            val parsedChunk: ParsedGeminiTranscription = try {
                ApiKeyPoolManager.executeWithKeyPool(
                    keys = latestKeys,
                    settings = latestSettings,
                    maxRetryRounds = maxRetryRounds,
                    retryDelaysMs = retryDelaysMs,
                    onKeysChange = { nextKeys ->
                        latestKeys = nextKeys
                        onKeysChange(nextKeys)
                    },
                    onSettingsChange = { nextSettings ->
                        latestSettings = nextSettings
                        onSettingsChange(nextSettings)
                    },
                    onEvent = { ev ->
                        if (ev.type == KeyEventType.ATTEMPT || ev.type == KeyEventType.FALLBACK) {
                            activeKeyLabel = ev.keyLabel
                            emitProgress(
                                TranscriptionProgress(
                                    stage = TranscriptionStage.TRANSCRIBING,
                                    progress = baseChunkProgress,
                                    chunkIndex = i + 1,
                                    totalChunks = chunks.size,
                                    activeKeyLabel = ev.keyLabel,
                                    detail = if (ev.type == KeyEventType.FALLBACK) ev.message else null,
                                    isRetrying = false,
                                ),
                            )
                        }
                        onEvent(ev)
                    },
                    onRetryCountdown = { info ->
                        emitProgress(
                            TranscriptionProgress(
                                stage = TranscriptionStage.TRANSCRIBING,
                                progress = baseChunkProgress,
                                chunkIndex = i + 1,
                                totalChunks = chunks.size,
                                detail = info.reason,
                                isRetrying = true,
                                retryAttempt = info.attempt,
                                maxRetries = info.maxAttempts,
                                retryCountdownSec = info.remainingSec,
                            ),
                        )
                    },
                ) { apiKey, _ ->
                    val request = if (latestSettings.connectionMode == ApiConnectionMode.CLOUDFLARE_WORKER) {
                        val baseUrl = normalizedWorkerBaseUrl(latestSettings)
                            ?: return@executeWithKeyPool KeyOperationResult(
                                ok = false,
                                status = 400,
                                error = "Cloudflare Worker URL is required",
                            )
                        val bodyJson = buildJsonObject {
                            put("model", model)
                            put("contents", contentsJson)
                            put("generationConfig", generationConfigJson)
                        }.toString()

                        Request.Builder()
                            .url("$baseUrl/api/transcribe")
                            .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
                            .header("x-gemini-api-key", apiKey)
                            .header("Accept", "application/json")
                            .build()
                    } else {
                        val bodyJson = buildJsonObject {
                            put("contents", contentsJson)
                            put("generationConfig", generationConfigJson)
                        }.toString()

                        Request.Builder()
                            .url("$GEMINI_API_BASE/models/$model:generateContent?key=${encodeUrlParam(apiKey)}")
                            .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
                            .header("Accept", "application/json")
                            .build()
                    }

                    val (status, payload) = executeHttpRequest(request)
                    val (bodyStr, retryAfter) = payload

                    if (status !in 200..299) {
                        return@executeWithKeyPool KeyOperationResult(
                            ok = false,
                            status = status,
                            retryAfterSec = parseRetryAfterSeconds(retryAfter),
                            error = extractApiErrorMessage(bodyStr, status, apiKey),
                        )
                    }

                    val candidateText = runCatching { extractCandidateText(bodyStr) }.getOrDefault("")
                    if (candidateText.isEmpty()) {
                        return@executeWithKeyPool KeyOperationResult(
                            ok = true,
                            status = status,
                            data = ParsedGeminiTranscription(language = detectedLanguage, words = emptyList()),
                        )
                    }

                    val parsed = runCatching { parseGeminiJsonOutput(candidateText) }.getOrNull()
                    if (parsed == null) {
                        return@executeWithKeyPool KeyOperationResult(
                            ok = false,
                            status = 502,
                            error = "Gemini returned malformed JSON for subtitle timestamps.",
                        )
                    }

                    KeyOperationResult(ok = true, status = status, data = parsed)
                }
            } catch (t: Throwable) {
                val aborted = t is CancellationException
                val message = t.message?.takeIf { it.isNotBlank() }
                    ?: if (aborted) "Transcription cancelled" else "Transcription failed"
                if (latestCheckpoint != null && latestCheckpoint.completedChunks > 0) {
                    val partialCues = buildCuesFromWords(allWords, config.maxWordsPerLine)
                    throw TranscriptionPartialError(
                        message = message,
                        checkpoint = latestCheckpoint.copy(lastError = message),
                        partialCues = partialCues,
                        aborted = aborted,
                    )
                }
                throw t
            }

            if (!parsedChunk.language.isNullOrBlank() && detectedLanguage == "auto") {
                detectedLanguage = parsedChunk.language
            }

            val chunkWords = normalizeWordTimestamps(
                words = parsedChunk.words,
                offsetSec = chunk.startOffsetSec,
                maxDurationSec = chunk.durationSec,
            )

            // Monotonic stitching across chunk boundaries
            for (token in chunkWords) {
                var stitchedStart = token.start
                var stitchedEnd = token.end
                if (allWords.isNotEmpty()) {
                    val prev = allWords.last()
                    if (stitchedStart < prev.end) {
                        stitchedStart = prev.end
                        if (stitchedEnd < stitchedStart + MIN_WORD_DURATION) {
                            stitchedEnd = roundTime(stitchedStart + MIN_WORD_DURATION)
                        }
                    }
                }
                allWords.add(
                    token.copy(
                        id = "w_${allWords.size}_${(stitchedStart * 1000.0).roundToLong()}",
                        start = stitchedStart,
                        end = stitchedEnd,
                    ),
                )
            }

            val partialCues = buildCuesFromWords(allWords, config.maxWordsPerLine)
            latestCheckpoint = TranscriptionCheckpoint(
                completedChunks = i + 1,
                totalChunks = chunks.size,
                chunkDurationSec = chunkDurationSec,
                words = allWords.toList(),
                detectedLanguage = detectedLanguage,
                model = model,
                mode = config.mode,
                sourceLanguage = config.sourceLanguage,
                targetLanguage = config.targetLanguage,
                tone = config.tone,
            )
            onChunkComplete(latestCheckpoint, partialCues)

            emitProgress(
                TranscriptionProgress(
                    stage = TranscriptionStage.TRANSCRIBING,
                    progress = 0.25f + ((i + 1).toFloat() / chunks.size.coerceAtLeast(1)) * 0.65f,
                    chunkIndex = i + 1,
                    totalChunks = chunks.size,
                    isRetrying = false,
                ),
            )
        }

        emitProgress(
            TranscriptionProgress(
                stage = TranscriptionStage.PROCESSING,
                progress = 0.94f,
                isRetrying = false,
            ),
        )

        val finalCues = buildCuesFromWords(allWords, config.maxWordsPerLine)

        emitProgress(
            TranscriptionProgress(
                stage = TranscriptionStage.DONE,
                progress = 1.0f,
                isRetrying = false,
            ),
        )

        return TranscriptionResult(
            cues = finalCues,
            words = allWords.toList(),
            detectedLanguage = detectedLanguage,
        )
    }
}
