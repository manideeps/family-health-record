package com.familyhealth.app.integration.drive

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.CharBuffer
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters

/**
 * Pure-Java Argon2id (version 1.3) so it runs on every Android ABI; argon2-jvm needs JNA natives that Android lacks.
 * The passphrase is encoded as UTF-8 through `Charset.encode`, exactly as argon2-jvm's `rawHash(..., CharArray, ...)`
 * did (its DEFAULT_CHARSET is UTF-8), so envelopes written by the old implementation still decrypt.
 * Clears [passphrase] and every intermediate byte array; the returned key is the caller's to wipe.
 */
internal fun argon2idRaw(
    passphrase: CharArray,
    salt: ByteArray,
    iterations: Int,
    memoryKib: Int,
    parallelism: Int,
    outputBytes: Int,
): ByteArray {
    val encoded = StandardCharsets.UTF_8.encode(CharBuffer.wrap(passphrase))
    val passwordBytes = encoded.array().copyOfRange(encoded.position(), encoded.limit())
    val parameters = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
        .withVersion(Argon2Parameters.ARGON2_VERSION_13)
        .withIterations(iterations)
        .withMemoryAsKB(memoryKib)
        .withParallelism(parallelism)
        .withSalt(salt)
        .build()
    val output = ByteArray(outputBytes)
    return try {
        Argon2BytesGenerator().apply { init(parameters) }.generateBytes(passwordBytes, output)
        output
    } finally {
        passwordBytes.fill(0)
        encoded.array().fill(0)
        passphrase.fill('\u0000')
    }
}

/** Versioned authenticated backup envelope. v1 PBKDF2; v2 Argon2id. Passphrases cleared after use. */
class PassphraseBackupCipher(
    private val random: SecureRandom = SecureRandom(),
    private val pbkdf2Iterations: Int = 600_000,
) {
    fun encrypt(plaintext: ByteArray, passphrase: CharArray): ByteArray {
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val key = deriveArgon2id(passphrase.copyOf(), salt)
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
            cipher.updateAAD(MAGIC)
            val ciphertext = cipher.doFinal(plaintext)
            ByteArrayOutputStream().use { bytes ->
                DataOutputStream(bytes).use { output ->
                    output.write(MAGIC)
                    output.writeByte(VERSION_ARGON2)
                    output.writeInt(ARGON2_MEMORY_KIB)
                    output.writeByte(salt.size)
                    output.writeByte(nonce.size)
                    output.writeInt(ciphertext.size)
                    output.write(salt)
                    output.write(nonce)
                    output.write(ciphertext)
                }
                bytes.toByteArray()
            }
        } finally {
            key.fill(0)
            passphrase.fill('\u0000')
        }
    }

    fun decrypt(envelope: ByteArray, passphrase: CharArray): ByteArray {
        val input = DataInputStream(ByteArrayInputStream(envelope))
        val magic = ByteArray(MAGIC.size).also(input::readFully)
        require(magic.contentEquals(MAGIC)) { "Not a Family Health encrypted backup" }
        val version = input.readUnsignedByte()
        return when (version) {
            VERSION_PBKDF2 -> decryptV1(input, passphrase)
            VERSION_ARGON2 -> decryptV2(input, passphrase)
            else -> error("Unsupported backup version")
        }
    }

    private fun decryptV1(input: DataInputStream, passphrase: CharArray): ByteArray {
        val rounds = input.readInt().also { require(it in 100_000..2_000_000) }
        val saltLength = input.readUnsignedByte().also { require(it == SALT_BYTES) }
        val nonceLength = input.readUnsignedByte().also { require(it == NONCE_BYTES) }
        val ciphertextLength = input.readInt().also { require(it in 16..MAX_CIPHERTEXT_BYTES) }
        val salt = ByteArray(saltLength).also(input::readFully)
        val nonce = ByteArray(nonceLength).also(input::readFully)
        val ciphertext = ByteArray(ciphertextLength).also(input::readFully)
        val key = derivePbkdf2(passphrase.copyOf(), salt, rounds)
        return decryptPayload(key, nonce, ciphertext, passphrase)
    }

    private fun decryptV2(input: DataInputStream, passphrase: CharArray): ByteArray {
        val memoryKib = input.readInt().also { require(it in 8_192..1_048_576) }
        val saltLength = input.readUnsignedByte().also { require(it == SALT_BYTES) }
        val nonceLength = input.readUnsignedByte().also { require(it == NONCE_BYTES) }
        val ciphertextLength = input.readInt().also { require(it in 16..MAX_CIPHERTEXT_BYTES) }
        val salt = ByteArray(saltLength).also(input::readFully)
        val nonce = ByteArray(nonceLength).also(input::readFully)
        val ciphertext = ByteArray(ciphertextLength).also(input::readFully)
        val key = deriveArgon2id(passphrase.copyOf(), salt, memoryKib)
        return decryptPayload(key, nonce, ciphertext, passphrase)
    }

    private fun decryptPayload(key: ByteArray, nonce: ByteArray, ciphertext: ByteArray, passphrase: CharArray): ByteArray =
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
            cipher.updateAAD(MAGIC)
            cipher.doFinal(ciphertext)
        } finally {
            key.fill(0)
            passphrase.fill('\u0000')
        }

    private fun derivePbkdf2(passphrase: CharArray, salt: ByteArray, rounds: Int): ByteArray {
        val spec = PBEKeySpec(passphrase, salt, rounds, KEY_BITS)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun deriveArgon2id(passphrase: CharArray, salt: ByteArray, memoryKib: Int = ARGON2_MEMORY_KIB): ByteArray =
        argon2idRaw(passphrase, salt, ARGON2_ITERATIONS, memoryKib, ARGON2_PARALLELISM, KEY_BITS / 8)

    private companion object {
        val MAGIC = byteArrayOf(0x46, 0x48, 0x56, 0x42) // FHVB
        const val VERSION_PBKDF2 = 1
        const val VERSION_ARGON2 = 2
        const val ARGON2_ITERATIONS = 3
        const val ARGON2_MEMORY_KIB = 65536
        const val ARGON2_PARALLELISM = 1
        const val SALT_BYTES = 16
        const val NONCE_BYTES = 12
        const val TAG_BITS = 128
        const val KEY_BITS = 256
        const val MAX_CIPHERTEXT_BYTES = 512 * 1024 * 1024
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
