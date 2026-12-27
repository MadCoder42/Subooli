package com.subooli.app.data

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.core.content.res.ResourcesCompat
import com.subooli.app.model.BuiltinFont
import com.subooli.app.model.CustomFontRecord
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class CustomFontStore(context: Context) {

    private val appContext = context.applicationContext
    private val fontsDir = File(appContext.filesDir, FONTS_DIR_NAME)
    private val metaFile = File(fontsDir, META_FILE_NAME)
    private val lock = Any()
    private val typefaceCache = ConcurrentHashMap<String, Typeface>()

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun listCustomFonts(): List<CustomFontRecord> = synchronized(lock) {
        if (!metaFile.exists()) return emptyList()
        return runCatching {
            val raw = metaFile.readText(Charsets.UTF_8)
            json.decodeFromString<List<CustomFontRecord>>(raw)
                .filter { File(fontsDir, it.fileName).exists() }
                .sortedByDescending { it.addedAt }
        }.getOrDefault(emptyList())
    }

    fun importFont(uri: Uri): CustomFontRecord = importFont(appContext, uri)

    fun importFont(context: Context, uri: Uri): CustomFontRecord = synchronized(lock) {
        val originalName = queryDisplayName(context, uri) ?: "custom_font.ttf"
        val dotIdx = originalName.lastIndexOf('.')
        val ext = if (dotIdx >= 0) {
            originalName.substring(dotIdx + 1).lowercase(Locale.ROOT)
        } else {
            ""
        }

        if (ext !in ALLOWED_EXTENSIONS) {
            throw IllegalArgumentException(
                "Unsupported font format. Please select a .ttf or .otf file.",
            )
        }

        val baseName = if (dotIdx > 0) {
            originalName.substring(0, dotIdx).trim()
        } else {
            originalName.trim()
        }.ifEmpty { "Custom Font" }

        val shortUid = UUID.randomUUID().toString().take(6)
        val id = "font_${System.currentTimeMillis()}_$shortUid"
        val slug = slugifyFontName(baseName)
        val family = "SubooliCustom_${slug}_$shortUid"
        val storedFileName = "${id}.$ext"

        fontsDir.mkdirs()
        val destFile = File(fontsDir, storedFileName)

        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Could not open selected font file.")
            input.use { src ->
                destFile.outputStream().use { dst ->
                    src.copyTo(dst)
                }
            }

            if (destFile.length() <= 0L) {
                destFile.delete()
                throw IllegalArgumentException("Selected font file is empty.")
            }

            // Verify Android can parse this font before saving metadata
            val loaded = Typeface.createFromFile(destFile)
                ?: throw IllegalArgumentException("Invalid or corrupted font file.")
            typefaceCache[family] = loaded

            val record = CustomFontRecord(
                id = id,
                name = baseName,
                family = family,
                fileName = storedFileName,
                sizeBytes = destFile.length(),
                addedAt = System.currentTimeMillis(),
            )

            val updated = listOf(record) + listCustomFonts().filterNot { it.id == id }
            saveMeta(updated)
            record
        } catch (t: Throwable) {
            destFile.delete()
            typefaceCache.remove(family)
            throw t
        }
    }

    fun deleteFont(id: String) = synchronized(lock) {
        val existing = listCustomFonts()
        val target = existing.firstOrNull { it.id == id } ?: return
        File(fontsDir, target.fileName).delete()
        typefaceCache.remove(target.family)
        saveMeta(existing.filterNot { it.id == id })
    }

    fun getTotalCacheBytes(): Long {
        return listCustomFonts().sumOf { it.sizeBytes }
    }

    fun resolveTypeface(family: String, weight: Int): Typeface {
        return resolveTypeface(appContext, family, weight)
    }

    fun resolveTypeface(context: Context, family: String, weight: Int): Typeface {
        val clampedWeight = weight.coerceIn(100, 1000)
        val base = resolveBaseTypeface(context, family)
        return applyWeight(base, clampedWeight)
    }

    private fun resolveBaseTypeface(context: Context, family: String): Typeface {
        typefaceCache[family]?.let { return it }

        // Check uploaded custom fonts first
        val custom = listCustomFonts().firstOrNull { it.family == family }
        if (custom != null) {
            val file = File(fontsDir, custom.fileName)
            if (file.exists()) {
                val loaded = runCatching { Typeface.createFromFile(file) }.getOrNull()
                if (loaded != null) {
                    typefaceCache[family] = loaded
                    return loaded
                }
            }
        }

        // Resolve built-in families
        return when (family.lowercase(Locale.ROOT)) {
            "vazirmatn" -> loadBundledVazirmatn(context) ?: Typeface.SANS_SERIF
            "serif" -> Typeface.SERIF
            "monospace" -> Typeface.MONOSPACE
            "sans-serif", "sans bold", "rubik", "plus jakarta sans", "montserrat", "oswald", "lalezar" ->
                Typeface.SANS_SERIF
            else -> Typeface.SANS_SERIF
        }
    }

    private fun loadBundledVazirmatn(context: Context): Typeface? {
        typefaceCache[VAZIRMATN_CACHE_KEY]?.let { return it }
        val resId = context.resources.getIdentifier(
            "vazirmatn_regular",
            "font",
            context.packageName,
        )
        if (resId == 0) return null
        val loaded = runCatching { ResourcesCompat.getFont(context, resId) }.getOrNull()
        if (loaded != null) {
            typefaceCache[VAZIRMATN_CACHE_KEY] = loaded
        }
        return loaded
    }

    private fun applyWeight(base: Typeface, weight: Int): Typeface {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { Typeface.create(base, weight, false) }.getOrDefault(base)
        } else {
            val style = if (weight >= 600) Typeface.BOLD else Typeface.NORMAL
            Typeface.create(base, style)
        }
    }

    private fun saveMeta(records: List<CustomFontRecord>) {
        fontsDir.mkdirs()
        metaFile.writeText(json.encodeToString(records), Charsets.UTF_8)
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && !cursor.isNull(idx)) {
                        return cursor.getString(idx)
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun slugifyFontName(name: String): String {
        val cleaned = name
            .replace(Regex("[^a-zA-Z0-9]+"), "_")
            .trim('_')
            .take(24)
        return cleaned.ifEmpty { "Font" }
    }

    companion object {
        private const val FONTS_DIR_NAME = "fonts"
        private const val META_FILE_NAME = "fonts_meta.json"
        private const val VAZIRMATN_CACHE_KEY = "__builtin_vazirmatn__"
        private val ALLOWED_EXTENSIONS = setOf("ttf", "otf")

        val BUILTIN_FONTS: List<BuiltinFont> = listOf(
            BuiltinFont(name = "Vazirmatn", family = "Vazirmatn", script = "both"),
            BuiltinFont(name = "Sans Bold", family = "sans-serif", script = "both"),
            BuiltinFont(name = "Serif", family = "serif", script = "both"),
            BuiltinFont(name = "Monospace", family = "monospace", script = "en"),
        )
    }
}
