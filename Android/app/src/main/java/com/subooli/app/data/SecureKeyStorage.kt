package com.subooli.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.subooli.app.model.ApiKeyItem
import com.subooli.app.model.ApiPoolSettings
import com.subooli.app.model.AppLanguage
import com.subooli.app.model.SubtitleStyle
import com.subooli.app.model.ThemeMode
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class SecureKeyStorage(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE,
    )

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    fun loadKeys(): List<ApiKeyItem> {
        val raw = prefs.getString(KEY_API_KEYS, null) ?: return emptyList()
        val decrypted = decryptString(raw) ?: return emptyList()
        return runCatching {
            json.decodeFromString<List<ApiKeyItem>>(decrypted)
        }.getOrDefault(emptyList())
    }

    fun saveKeys(keys: List<ApiKeyItem>) {
        val encoded = json.encodeToString(keys)
        val encrypted = encryptString(encoded)
        prefs.edit().putString(KEY_API_KEYS, encrypted).apply()
    }

    fun loadSettings(): ApiPoolSettings {
        val raw = prefs.getString(KEY_POOL_SETTINGS, null) ?: return ApiPoolSettings()
        return runCatching {
            json.decodeFromString<ApiPoolSettings>(raw)
        }.getOrDefault(ApiPoolSettings())
    }

    fun saveSettings(settings: ApiPoolSettings) {
        val encoded = json.encodeToString(settings)
        prefs.edit().putString(KEY_POOL_SETTINGS, encoded).apply()
    }

    fun loadTheme(): ThemeMode {
        val raw = prefs.getString(KEY_THEME, null) ?: return ThemeMode.DARK
        return runCatching { ThemeMode.valueOf(raw) }.getOrDefault(ThemeMode.DARK)
    }

    fun saveTheme(theme: ThemeMode) {
        prefs.edit().putString(KEY_THEME, theme.name).apply()
    }

    fun loadLanguage(): AppLanguage {
        val raw = prefs.getString(KEY_LANGUAGE, null) ?: return AppLanguage.FA
        return runCatching { AppLanguage.valueOf(raw) }.getOrDefault(AppLanguage.FA)
    }

    fun saveLanguage(language: AppLanguage) {
        prefs.edit().putString(KEY_LANGUAGE, language.name).apply()
    }

    fun loadStyle(): SubtitleStyle {
        val raw = prefs.getString(KEY_STYLE, null) ?: return SubtitleStyle()
        return runCatching {
            json.decodeFromString<SubtitleStyle>(raw)
        }.getOrDefault(SubtitleStyle())
    }

    fun saveStyle(style: SubtitleStyle) {
        val encoded = json.encodeToString(style)
        prefs.edit().putString(KEY_STYLE, encoded).apply()
    }

    private fun getOrCreateSecretKey(): SecretKey? {
        return runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            if (existing != null) return@runCatching existing

            val keyGen = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES,
                ANDROID_KEYSTORE,
            )
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            keyGen.init(spec)
            keyGen.generateKey()
        }.getOrNull()
    }

    private fun encryptString(plainText: String): String {
        val key = getOrCreateSecretKey()
        if (key != null) {
            val encrypted = runCatching {
                val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, key)
                val iv = cipher.iv
                val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
                val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
                val dataB64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
                "$PREFIX_ENC_V1$ivB64:$dataB64"
            }.getOrNull()
            if (encrypted != null) return encrypted
        }
        // Fallback when AndroidKeyStore is unavailable on custom/emulated ROMs
        val fallbackB64 = Base64.encodeToString(
            plainText.toByteArray(Charsets.UTF_8),
            Base64.NO_WRAP,
        )
        return "$PREFIX_PLAIN_V1$fallbackB64"
    }

    private fun decryptString(stored: String): String? {
        return when {
            stored.startsWith(PREFIX_ENC_V1) -> {
                val payload = stored.removePrefix(PREFIX_ENC_V1)
                val parts = payload.split(":", limit = 2)
                if (parts.size != 2) return null
                val key = getOrCreateSecretKey() ?: return null
                runCatching {
                    val iv = Base64.decode(parts[0], Base64.NO_WRAP)
                    val cipherBytes = Base64.decode(parts[1], Base64.NO_WRAP)
                    val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
                    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
                    String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
                }.getOrNull()
            }

            stored.startsWith(PREFIX_PLAIN_V1) -> {
                val payload = stored.removePrefix(PREFIX_PLAIN_V1)
                runCatching {
                    String(Base64.decode(payload, Base64.NO_WRAP), Charsets.UTF_8)
                }.getOrNull()
            }

            else -> stored
        }
    }

    companion object {
        private const val PREFS_NAME = "subooli_secure_prefs"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "subooli_api_keys_aes_v1"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128

        private const val PREFIX_ENC_V1 = "enc_v1:"
        private const val PREFIX_PLAIN_V1 = "plain_v1:"

        private const val KEY_API_KEYS = "subooli_api_keys_v1"
        private const val KEY_POOL_SETTINGS = "subooli_pool_settings_v1"
        private const val KEY_THEME = "subooli_theme_v1"
        private const val KEY_LANGUAGE = "subooli_lang_v1"
        private const val KEY_STYLE = "subooli_style_v1"
    }
}
