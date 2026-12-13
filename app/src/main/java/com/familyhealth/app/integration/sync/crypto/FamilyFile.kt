package com.familyhealth.app.integration.sync.crypto

import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * The content of `_Sync/family.json`. The family id, salt and minimum schema version are readable without the key,
 * so a joining phone can derive the key. [keyCheckB64] lets it tell a wrong passphrase from a right one, and
 * [membersB64] hides who belongs to the family.
 *
 * Both sealed fields are `base64(nonce(12) || AES-GCM ciphertext+tag)`.
 */
@Serializable
data class FamilyFile(
    val formatVersion: Int = CURRENT_FORMAT_VERSION,
    val familyId: String,
    val saltB64: String,
    /** Builds older than this must not write; they show "update the app". Not authenticated: it is only a hint. */
    val minSchemaVersion: Int,
    val keyCheckB64: String,
    val membersB64: String,
) {
    companion object {
        const val CURRENT_FORMAT_VERSION = 1
    }
}

@Serializable
data class FamilyMember(
    val deviceId: String,
    val displayName: String,
    val joinedAt: Long,
    /** Set when the device is removed or its phone was reinstalled under a new device id. */
    val retiredAt: Long? = null,
)

class FamilyFileException(message: String, cause: Throwable? = null) : Exception(message, cause)

class FamilyFileCodec(
    private val random: SecureRandom = SecureRandom(),
    private val json: Json = Json { ignoreUnknownKeys = true; encodeDefaults = true },
) {
    /** A fresh salt for a new family. */
    fun newSalt(): ByteArray = ByteArray(FamilyKey.SALT_BYTES).also(random::nextBytes)

    fun create(
        familyId: String,
        salt: ByteArray,
        key: ByteArray,
        minSchemaVersion: Int,
        members: List<FamilyMember> = emptyList(),
    ): FamilyFile = FamilyFile(
        familyId = familyId,
        saltB64 = b64(salt),
        minSchemaVersion = minSchemaVersion,
        keyCheckB64 = seal(key, KEY_CHECK_AAD, KEY_CHECK_CONSTANT),
        membersB64 = sealMembers(key, members),
    )

    fun encode(file: FamilyFile): ByteArray = json.encodeToString(FamilyFile.serializer(), file).encodeToByteArray()

    fun decode(bytes: ByteArray): FamilyFile {
        val file = try {
            json.decodeFromString(FamilyFile.serializer(), bytes.decodeToString())
        } catch (error: Exception) {
            throw FamilyFileException("family.json is not readable", error)
        }
        if (file.formatVersion != FamilyFile.CURRENT_FORMAT_VERSION) {
            throw FamilyFileException("family.json format ${file.formatVersion} is not supported by this build")
        }
        return file
    }

    fun salt(file: FamilyFile): ByteArray = try {
        unb64(file.saltB64)
    } catch (error: IllegalArgumentException) {
        throw FamilyFileException("family.json salt is malformed", error)
    }

    /** True if [key] is the key this family was created with. */
    fun verifyKey(file: FamilyFile, key: ByteArray): Boolean = try {
        open(key, KEY_CHECK_AAD, file.keyCheckB64).contentEquals(KEY_CHECK_CONSTANT)
    } catch (_: FamilyFileException) {
        false
    }

    /** Decrypts the member list. Throws [FamilyFileException] for a wrong key or a tampered list. */
    fun members(file: FamilyFile, key: ByteArray): List<FamilyMember> {
        val plaintext = open(key, MEMBERS_AAD, file.membersB64)
        return try {
            json.decodeFromString(MEMBER_LIST, plaintext.decodeToString())
        } catch (error: Exception) {
            throw FamilyFileException("family.json member list is malformed", error)
        } finally {
            plaintext.fill(0)
        }
    }

    fun withMembers(file: FamilyFile, key: ByteArray, members: List<FamilyMember>): FamilyFile =
        file.copy(membersB64 = sealMembers(key, members))

    /**
     * Derives the key from [passphrase] and the file's salt and checks it. Returns the key, or null if the passphrase is
     * wrong. **Wipes [passphrase]** (see [FamilyKey.derive]).
     */
    fun unlock(file: FamilyFile, passphrase: CharArray): ByteArray? {
        val key = FamilyKey.derive(passphrase, salt(file))
        return if (verifyKey(file, key)) {
            key
        } else {
            key.fill(0)
            null
        }
    }

    private fun sealMembers(key: ByteArray, members: List<FamilyMember>): String {
        val plaintext = json.encodeToString(MEMBER_LIST, members).encodeToByteArray()
        return try {
            seal(key, MEMBERS_AAD, plaintext)
        } finally {
            plaintext.fill(0)
        }
    }

    private fun seal(key: ByteArray, aad: ByteArray, plaintext: ByteArray): String {
        val nonce = AesGcm.newNonce(random)
        return b64(nonce + AesGcm.encrypt(key, nonce, aad, plaintext))
    }

    private fun open(key: ByteArray, aad: ByteArray, sealedB64: String): ByteArray {
        val sealed = try {
            unb64(sealedB64)
        } catch (error: IllegalArgumentException) {
            throw FamilyFileException("family.json field is malformed", error)
        }
        if (sealed.size <= AesGcm.NONCE_BYTES) throw FamilyFileException("family.json field is too short")
        return try {
            AesGcm.decrypt(key, sealed.copyOfRange(0, AesGcm.NONCE_BYTES), aad, sealed.copyOfRange(AesGcm.NONCE_BYTES, sealed.size))
        } catch (error: GeneralSecurityException) {
            throw FamilyFileException("Wrong family key or family.json was altered", error)
        }
    }

    private companion object {
        fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
        fun unb64(text: String): ByteArray = Base64.getDecoder().decode(text)
        val KEY_CHECK_AAD = "fh-keycheck".encodeToByteArray()
        val MEMBERS_AAD = "family.json/members".encodeToByteArray()
        val KEY_CHECK_CONSTANT = "family-health-key-check-v1".encodeToByteArray()
        val MEMBER_LIST = ListSerializer(FamilyMember.serializer())
    }
}
