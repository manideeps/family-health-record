package com.familyhealth.app.integration.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Stores only AES-GCM ciphertext in SharedPreferences; key bytes never leave Android Keystore. */
class KeystoreSecretStore(
    context: Context,
    private val preferences: SharedPreferences = context.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    ),
) {
    @Synchronized
    fun put(name: String, value: CharArray) {
        require(name.matches(KEY_NAME)) { "Invalid secret name" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val plaintext = value.concatToString().encodeToByteArray()
        try {
            val encrypted = cipher.doFinal(plaintext)
            val packed = buildString {
                append(FORMAT_VERSION)
                append(':')
                append(Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
                append(':')
                append(Base64.encodeToString(encrypted, Base64.NO_WRAP))
            }
            check(preferences.edit().putString(name, packed).commit()) {
                "Secret could not be persisted"
            }
        } finally {
            plaintext.fill(0)
            value.fill('\u0000')
        }
    }

    @Synchronized
    fun get(name: String): CharArray? {
        val packed = preferences.getString(name, null) ?: return null
        val fields = packed.split(':', limit = 3)
        if (fields.size != 3 || fields[0] != FORMAT_VERSION) return null
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val iv = Base64.decode(fields[1], Base64.NO_WRAP)
            val ciphertext = Base64.decode(fields[2], Base64.NO_WRAP)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_BITS, iv))
            cipher.doFinal(ciphertext).decodeToString().toCharArray()
        }.getOrNull()
    }

    fun remove(name: String) {
        preferences.edit().remove(name).apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER).run {
            init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            generateKey()
        }
    }

    private companion object {
        const val PREFERENCES_NAME = "keystore_ciphertexts"
        const val KEY_ALIAS = "family_health_local_secrets_v1"
        const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
        const val FORMAT_VERSION = "v1"
        val KEY_NAME = Regex("[a-zA-Z0-9_.-]{1,80}")
    }
}
