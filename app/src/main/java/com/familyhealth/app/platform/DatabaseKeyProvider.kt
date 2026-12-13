package com.familyhealth.app.platform

import android.content.Context
import android.util.Base64
import com.familyhealth.app.integration.security.KeystoreSecretStore
import java.security.SecureRandom

class DatabaseKeyProvider(context: Context) {
    private val secrets = KeystoreSecretStore(context.applicationContext)
    private val random = SecureRandom()

    fun passphraseBytes(): ByteArray {
        val existing = secrets.get(DB_KEY)
        if (existing != null) {
            return Base64.decode(String(existing), Base64.NO_WRAP).also { existing.fill('\u0000') }
        }
        val key = ByteArray(32).also(random::nextBytes)
        secrets.put(DB_KEY, Base64.encodeToString(key, Base64.NO_WRAP).toCharArray())
        return key
    }

    companion object {
        private const val DB_KEY = "room_sqlcipher_key"
    }
}
