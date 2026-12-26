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
 * Encrypts a user-provided Hugging Face read token with a device-bound Android Keystore key.
 * The token is only attached to the pinned model download request and is never logged.
 */
class HuggingFaceCredentialStore(context: Context) {
    companion object {
        private const val STORE = "nova_huggingface_credentials"
        private const val ALIAS = "nova_one_huggingface_aes"
        private const val TOKEN_VALUE = "encrypted_token"
        private const val IV_VALUE = "iv"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }

    private val preferences =
        context.applicationContext.getSharedPreferences(STORE, Context.MODE_PRIVATE)

    fun hasToken(): Boolean =
        preferences.contains(TOKEN_VALUE) && preferences.contains(IV_VALUE)

    fun saveToken(token: String) {
        require(token.startsWith("hf_") && token.length in 20..512) {
            "رمز Hugging Face غير صالح. استعمل رمزاً يبدأ بـ hf_ وبصلاحية قراءة فقط."
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(token.toByteArray(StandardCharsets.UTF_8))
        val saved = preferences.edit()
            .putString(TOKEN_VALUE, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString(IV_VALUE, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .commit()
        check(saved) { "تعذر حفظ رمز Hugging Face المشفّر." }
    }

    fun readToken(): String? {
        val encryptedValue = preferences.getString(TOKEN_VALUE, null) ?: return null
        val ivValue = preferences.getString(IV_VALUE, null) ?: return null
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val iv = Base64.decode(ivValue, Base64.NO_WRAP)
            val encrypted = Base64.decode(encryptedValue, Base64.NO_WRAP)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(encrypted), StandardCharsets.UTF_8)
        }.getOrNull()
    }

    fun clearToken() {
        check(preferences.edit().remove(TOKEN_VALUE).remove(IV_VALUE).commit()) {
            "تعذر حذف رمز Hugging Face المحلي."
        }
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (keyStore.containsAlias(ALIAS)) keyStore.deleteEntry(ALIAS)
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
