package com.familyhealth.app.integration.sync

import android.content.Context
import com.familyhealth.app.integration.security.KeystoreSecretStore
import com.familyhealth.app.integration.sync.crypto.FamilyKey
import java.util.Base64

/** The family key and id of this phone. The key is a secret: [toString] never shows it. */
class FamilyKeyMaterial(val familyId: String, val key: ByteArray) {
    /** Overwrites the key bytes. Call when the caller is done with this object. */
    fun wipe() = key.fill(0)

    override fun toString(): String = "FamilyKeyMaterial(familyId=$familyId, key=<redacted>)"
}

/**
 * Keeps the 32-byte family key (Base64) and the family id in [KeystoreSecretStore], so both are AES-GCM ciphertext
 * under a hardware-backed Android Keystore key. The passphrase is never stored: the phone derives the key once and
 * keeps only the key. Nothing here logs.
 */
class FamilyKeyStore(private val secrets: KeystoreSecretStore) {
    constructor(context: Context) : this(KeystoreSecretStore(context.applicationContext))

    /** Stores [key] and [familyId]. Does not wipe [key]; the caller still owns it. */
    fun save(familyId: String, key: ByteArray) {
        require(key.size == FamilyKey.KEY_BYTES) { "Family key must be ${FamilyKey.KEY_BYTES} bytes" }
        require(familyId.isNotBlank()) { "Family id must not be blank" }
        // The key goes first: a half-written pair reads as "no key", never as a key without its family.
        secrets.put(KEY_NAME, Base64.getEncoder().encodeToString(key).toCharArray())
        secrets.put(ID_NAME, familyId.toCharArray())
    }

    /** The stored key and family id, or null if either is missing or unreadable. The caller wipes the result. */
    fun load(): FamilyKeyMaterial? {
        val encodedKey = secrets.get(KEY_NAME) ?: return null
        val idChars = secrets.get(ID_NAME)
        try {
            val familyId = idChars?.concatToString()?.takeIf { it.isNotBlank() } ?: return null
            val key = try {
                Base64.getDecoder().decode(encodedKey.concatToString())
            } catch (_: IllegalArgumentException) {
                return null
            }
            if (key.size != FamilyKey.KEY_BYTES) {
                key.fill(0)
                return null
            }
            return FamilyKeyMaterial(familyId, key)
        } finally {
            encodedKey.fill('\u0000')
            idChars?.fill('\u0000')
        }
    }

    fun hasKey(): Boolean = load()?.also(FamilyKeyMaterial::wipe) != null

    fun clear() {
        secrets.remove(KEY_NAME)
        secrets.remove(ID_NAME)
    }

    private companion object {
        // Names match KeystoreSecretStore's [a-zA-Z0-9_.-]{1,80}.
        const val KEY_NAME = "family_sync_key"
        const val ID_NAME = "family_sync_family_id"
    }
}
