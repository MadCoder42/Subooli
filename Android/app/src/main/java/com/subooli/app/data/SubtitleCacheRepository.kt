package com.subooli.app.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.subooli.app.model.AspectRatioMode
import com.subooli.app.model.CachedSubtitleEntry
import com.subooli.app.model.SubtitleCue
import com.subooli.app.model.TranscriptionCheckpoint
import com.subooli.app.model.VideoFitMode
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlin.math.min

@Serializable
data class SubtitleCacheStore(
    val lastActiveFingerprint: String? = null,
    val entries: Map<String, CachedSubtitleEntry> = emptyMap(),
)

class SubtitleCacheRepository(
    private val cacheFile: File,
) {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, CACHE_FILE_NAME))

    private val lock = Any()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    fun loadStore(): SubtitleCacheStore = synchronized(lock) {
        if (!cacheFile.exists()) return SubtitleCacheStore()
        return runCatching {
            val raw = cacheFile.readText(Charsets.UTF_8)
            val parsed = json.decodeFromString<SubtitleCacheStore>(raw)
            val validLastActive = parsed.lastActiveFingerprint?.takeIf { parsed.entries.containsKey(it) }
            parsed.copy(lastActiveFingerprint = validLastActive)
        }.getOrDefault(SubtitleCacheStore())
    }

    fun getLastActive(): CachedSubtitleEntry? {
        val store = loadStore()
        val fp = store.lastActiveFingerprint ?: return null
        return store.entries[fp]
    }

    fun getByFingerprint(fp: String): CachedSubtitleEntry? {
        if (fp.isBlank()) return null
        return loadStore().entries[fp]
    }

    fun upsert(
        entry: CachedSubtitleEntry,
        setAsLastActive: Boolean = true,
    ) = synchronized(lock) {
        if (entry.fingerprint.isBlank()) return
        val store = loadStore()
        val now = System.currentTimeMillis()
        val existing = store.entries[entry.fingerprint]

        val merged = entry.copy(
            createdAt = existing?.createdAt ?: entry.createdAt.takeIf { it > 0L } ?: now,
            updatedAt = entry.updatedAt.takeIf { it > 0L } ?: now,
        )

        val nextEntries = store.entries.toMutableMap()
        nextEntries[entry.fingerprint] = merged

        val nextLastActive = if (setAsLastActive) entry.fingerprint else store.lastActiveFingerprint
        persistStore(
            SubtitleCacheStore(
                lastActiveFingerprint = nextLastActive,
                entries = nextEntries,
            ),
        )
    }

    fun updateCues(
        fp: String,
        cues: List<SubtitleCue>,
        aspectRatio: AspectRatioMode? = null,
        fitMode: VideoFitMode? = null,
        duration: Double? = null,
        checkpoint: TranscriptionCheckpoint? = null,
        clearCheckpoint: Boolean = false,
    ) = synchronized(lock) {
        if (fp.isBlank()) return
        val store = loadStore()
        val existing = store.entries[fp] ?: return

        val nextCheckpoint = when {
            clearCheckpoint -> null
            checkpoint != null -> checkpoint
            else -> existing.checkpoint
        }

        val updated = existing.copy(
            cues = cues,
            aspectRatio = aspectRatio ?: existing.aspectRatio,
            fitMode = fitMode ?: existing.fitMode,
            duration = duration ?: existing.duration,
            checkpoint = nextCheckpoint,
            updatedAt = System.currentTimeMillis(),
        )

        val nextEntries = store.entries.toMutableMap()
        nextEntries[fp] = updated
        persistStore(store.copy(entries = nextEntries))
    }

    fun delete(fp: String) = synchronized(lock) {
        if (fp.isBlank()) return
        val store = loadStore()
        if (!store.entries.containsKey(fp)) return

        val nextEntries = store.entries.toMutableMap()
        nextEntries.remove(fp)

        val nextLastActive = if (store.lastActiveFingerprint == fp) {
            nextEntries.values.maxByOrNull { it.updatedAt }?.fingerprint
        } else {
            store.lastActiveFingerprint
        }

        persistStore(
            SubtitleCacheStore(
                lastActiveFingerprint = nextLastActive,
                entries = nextEntries,
            ),
        )
    }

    fun clearAll() = synchronized(lock) {
        runCatching {
            if (cacheFile.exists()) cacheFile.delete()
        }
    }

    private fun persistStore(store: SubtitleCacheStore) {
        val capped = enforceLruCap(store, MAX_CACHED_SUBTITLES)
        cacheFile.parentFile?.mkdirs()
        val encoded = json.encodeToString(capped)
        val tmpFile = File(cacheFile.parentFile, "${cacheFile.name}.tmp")
        runCatching {
            tmpFile.writeText(encoded, Charsets.UTF_8)
            if (!tmpFile.renameTo(cacheFile)) {
                cacheFile.writeText(encoded, Charsets.UTF_8)
                tmpFile.delete()
            }
        }
    }

    private fun enforceLruCap(
        store: SubtitleCacheStore,
        maxEntries: Int,
    ): SubtitleCacheStore {
        if (store.entries.size <= maxEntries) return store
        val kept = store.entries.values
            .sortedByDescending { it.updatedAt }
            .take(maxEntries)
            .associateBy { it.fingerprint }
        val lastActive = store.lastActiveFingerprint?.takeIf { kept.containsKey(it) }
        return SubtitleCacheStore(
            lastActiveFingerprint = lastActive,
            entries = kept,
        )
    }

    companion object {
        const val CACHE_FILE_NAME = "subtitle_cache.json"
        const val MAX_CACHED_SUBTITLES = 30
        const val FINGERPRINT_SLICE_BYTES = 64 * 1024

        /**
         * Pure JVM-testable content fingerprint: `v1_<size>_<sha256(head + tail)>`.
         * Filename-independent so renamed copies of the exact same video always match.
         */
        fun computeFingerprintFromBytes(
            size: Long,
            head: ByteArray,
            tail: ByteArray = ByteArray(0),
        ): String {
            val digest = MessageDigest.getInstance("SHA-256")
            if (head.isNotEmpty()) digest.update(head)
            if (tail.isNotEmpty()) digest.update(tail)
            val hex = digest.digest().joinToString("") { "%02x".format(it) }
            return "v1_${size}_$hex"
        }

        /**
         * Fast (<5ms even for multi-GB videos) content fingerprint combining file size
         * and SHA-256 of the first 64KB + last 64KB of the file.
         */
        fun computeVideoFingerprint(context: Context, uri: Uri): Pair<String, Long> {
            val resolver = context.contentResolver

            // Primary fast path: seekable AssetFileDescriptor + FileChannel
            runCatching {
                resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    val declaredLength = afd.length
                    FileInputStream(afd.fileDescriptor).use { fis ->
                        val channel = fis.channel
                        val fileSize = when {
                            declaredLength >= 0L -> declaredLength
                            channel.size() >= 0L -> channel.size()
                            else -> -1L
                        }
                        if (fileSize >= 0L) {
                            val baseOffset = afd.startOffset.coerceAtLeast(0L)
                            if (fileSize <= FINGERPRINT_SLICE_BYTES * 2L) {
                                val allBytes = readChannelSlice(channel, baseOffset, fileSize.toInt())
                                return computeFingerprintFromBytes(fileSize, allBytes) to fileSize
                            } else {
                                val head = readChannelSlice(channel, baseOffset, FINGERPRINT_SLICE_BYTES)
                                val tailOffset = baseOffset + fileSize - FINGERPRINT_SLICE_BYTES
                                val tail = readChannelSlice(channel, tailOffset, FINGERPRINT_SLICE_BYTES)
                                return computeFingerprintFromBytes(fileSize, head, tail) to fileSize
                            }
                        }
                    }
                }
            }

            // Streaming fallback for non-seekable content providers
            var totalBytes = 0L
            val headBytes = ByteArray(FINGERPRINT_SLICE_BYTES)
            var headLen = 0
            val ringTail = ByteArray(FINGERPRINT_SLICE_BYTES)
            var ringPos = 0
            val buffer = ByteArray(16 * 1024)

            resolver.openInputStream(uri)?.use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break

                    if (headLen < FINGERPRINT_SLICE_BYTES) {
                        val copyLen = min(read, FINGERPRINT_SLICE_BYTES - headLen)
                        System.arraycopy(buffer, 0, headBytes, headLen, copyLen)
                        headLen += copyLen
                    }

                    // Keep a rolling 64KB tail window
                    for (idx in 0 until read) {
                        ringTail[ringPos] = buffer[idx]
                        ringPos = (ringPos + 1) % FINGERPRINT_SLICE_BYTES
                    }
                    totalBytes += read
                }
            }

            val resolvedSize = if (totalBytes > 0L) {
                totalBytes
            } else {
                queryOpenableSize(context, uri)
            }

            val headSlice = headBytes.copyOf(headLen)
            val tailSlice = if (totalBytes > FINGERPRINT_SLICE_BYTES * 2L) {
                ByteArray(FINGERPRINT_SLICE_BYTES).also { out ->
                    val firstPart = FINGERPRINT_SLICE_BYTES - ringPos
                    System.arraycopy(ringTail, ringPos, out, 0, firstPart)
                    System.arraycopy(ringTail, 0, out, firstPart, ringPos)
                }
            } else {
                ByteArray(0)
            }

            return computeFingerprintFromBytes(resolvedSize, headSlice, tailSlice) to resolvedSize
        }

        private fun readChannelSlice(
            channel: java.nio.channels.FileChannel,
            position: Long,
            length: Int,
        ): ByteArray {
            if (length <= 0) return ByteArray(0)
            val buffer = ByteBuffer.allocate(length)
            var pos = position
            while (buffer.hasRemaining()) {
                val read = channel.read(buffer, pos)
                if (read <= 0) break
                pos += read
            }
            buffer.flip()
            return ByteArray(buffer.remaining()).also { buffer.get(it) }
        }

        private fun queryOpenableSize(context: Context, uri: Uri): Long {
            return runCatching {
                context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.SIZE),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (idx >= 0 && !cursor.isNull(idx)) cursor.getLong(idx) else 0L
                    } else {
                        0L
                    }
                } ?: 0L
            }.getOrDefault(0L)
        }
    }
}
