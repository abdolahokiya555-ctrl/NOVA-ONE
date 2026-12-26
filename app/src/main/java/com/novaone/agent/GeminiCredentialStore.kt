package com.novaone.agent

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores a user-provided Gemini API key encrypted with an AES-GCM key held by Android Keystore.
 * The plaintext key is never written to preferences or logs.
 */
class GeminiCredentialStore(context: Context) {
    companion object {
        private const val STORE = "nova_gemini_credentials"
        private const val ALIAS = "nova_one_gemini_aes"
        private const val KEY_VALUE = "encrypted_key"
        private const val IV_VALUE = "iv"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }

    private val preferences =
        context.applicationContext.getSharedPreferences(STORE, Context.MODE_PRIVATE)

    fun hasApiKey(): Boolean =
        preferences.contains(KEY_VALUE) && preferences.contains(IV_VALUE)

    fun saveApiKey(apiKey: String) {
        require(apiKey.length in 20..256) { "API key length is invalid." }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(apiKey.toByteArray(StandardCharsets.UTF_8))
        val saved = preferences.edit()
            .putString(KEY_VALUE, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString(IV_VALUE, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .commit()
        check(saved) { "Could not save the encrypted API key." }
    }

    fun readApiKey(): String? {
        val encryptedValue = preferences.getString(KEY_VALUE, null) ?: return null
        val ivValue = preferences.getString(IV_VALUE, null) ?: return null
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val iv = Base64.decode(ivValue, Base64.NO_WRAP)
            val encrypted = Base64.decode(encryptedValue, Base64.NO_WRAP)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(encrypted), StandardCharsets.UTF_8)
        }.getOrNull()
    }

    fun clearApiKey() {
        preferences.edit().remove(KEY_VALUE).remove(IV_VALUE).commit()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = keyStore.getKey(ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            "AndroidKeyStore"
        )
        val specification = KeyGenParameterSpec.Builder(
            ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(specification)
        return generator.generateKey()
    }
}
