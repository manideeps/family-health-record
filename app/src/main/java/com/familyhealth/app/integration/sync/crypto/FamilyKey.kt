package com.familyhealth.app.integration.sync.crypto

import com.familyhealth.app.integration.drive.argon2idRaw

/**
 * The family key: Argon2id over the family passphrase and the salt stored in `family.json`. Derived once per phone;
 * after that the phone keeps the key, not the passphrase. Every chunk, checkpoint and the member list use it with
 * AES-256-GCM.
 */
object FamilyKey {
    const val KEY_BYTES = 32
    const val SALT_BYTES = 16
    const val ITERATIONS = 3
    const val MEMORY_KIB = 65_536
    const val PARALLELISM = 1

    /**
     * Returns the 32-byte key. **Wipes [passphrase]** (the underlying Argon2 helper clears the array it is given), so
     * pass a copy if the caller still needs it. The returned key is the caller's to wipe.
     */
    fun derive(passphrase: CharArray, salt: ByteArray): ByteArray {
        require(salt.size >= 8) { "Family salt is too short" }
        return argon2idRaw(passphrase, salt, ITERATIONS, MEMORY_KIB, PARALLELISM, KEY_BYTES)
    }
}
