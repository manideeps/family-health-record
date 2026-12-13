package com.familyhealth.app.integration.drive

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PassphraseBackupCipherTest {
    private val cipher = PassphraseBackupCipher(pbkdf2Iterations = 100_000)

    /** RFC 9106 section 5.3 Argon2id test vector, run through BouncyCastle directly (it uses a secret and associated data). */
    @Test
    fun bouncyCastleMatchesRfc9106Argon2idVector() {
        val parameters = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withIterations(3)
            .withMemoryAsKB(32)
            .withParallelism(4)
            .withSalt(ByteArray(16) { 0x02 })
            .withSecret(ByteArray(8) { 0x03 })
            .withAdditional(ByteArray(12) { 0x04 })
            .build()
        val tag = ByteArray(32)
        Argon2BytesGenerator().apply { init(parameters) }.generateBytes(ByteArray(32) { 0x01 }, tag)

        assertEquals("0d640df58d78766c08c037a34a8b53c9d01ef0452d75b65eb52520e96b01e659", tag.toHex())
    }

    /** The app's KDF wrapper against the reference Argon2id KAT (argon2 CLI: -id -t 2 -m 16 -p 1, "password"/"somesalt"). */
    @Test
    fun appKdfMatchesReferenceArgon2idKnownAnswer() {
        val key = argon2idRaw("password".toCharArray(), "somesalt".encodeToByteArray(), 2, 65536, 1, 32)

        assertEquals("09316115d5cf24ed5a15a31a3ba326e5cf32edc24702987c02b6566f61913cf7", key.toHex())
    }

    @Test
    fun appKdfClearsThePassphrase() {
        val passphrase = "to be wiped".toCharArray()
        argon2idRaw(passphrase, ByteArray(16), 1, 8, 1, 32)

        assertTrue(passphrase.all { it == '\u0000' })
    }

    @Test
    fun decryptsAsciiEnvelopeWrittenByTheOldArgon2JvmImplementation() {
        val restored = cipher.decrypt(resource("/backup/argon2-ascii.fhvb"), "fixture-passphrase-one".toCharArray())

        assertEquals(FIXTURE_PLAINTEXT, restored.decodeToString())
    }

    @Test
    fun decryptsUnicodeEnvelopeWrittenByTheOldArgon2JvmImplementation() {
        val restored = cipher.decrypt(resource("/backup/argon2-unicode.fhvb"), UNICODE_PASSPHRASE.toCharArray())

        assertEquals(FIXTURE_PLAINTEXT, restored.decodeToString())
    }

    @Test(expected = AEADBadTagException::class)
    fun oldImplementationEnvelopeRejectsAWrongPassphrase() {
        cipher.decrypt(resource("/backup/argon2-ascii.fhvb"), "fixture-passphrase-two".toCharArray())
    }

    @Test
    fun v2RoundTripsAndClearsThePassphrase() {
        val plaintext = "round trip payload".encodeToByteArray()
        val passphrase = "round trip passphrase".toCharArray()
        val envelope = cipher.encrypt(plaintext, passphrase)

        assertTrue(passphrase.all { it == '\u0000' })
        assertEquals(2, envelope[4].toInt())
        assertArrayEquals(plaintext, cipher.decrypt(envelope, "round trip passphrase".toCharArray()))
    }

    @Test(expected = AEADBadTagException::class)
    fun v2WrongPassphraseFails() {
        val envelope = cipher.encrypt("payload".encodeToByteArray(), "right".toCharArray())

        cipher.decrypt(envelope, "wrong".toCharArray())
    }

    @Test
    fun v1Pbkdf2EnvelopeStillDecrypts() {
        val plaintext = "legacy v1 payload".encodeToByteArray()
        val envelope = v1Envelope(plaintext, "legacy passphrase".toCharArray(), rounds = 100_000)

        assertArrayEquals(plaintext, cipher.decrypt(envelope, "legacy passphrase".toCharArray()))
    }

    private fun resource(path: String): ByteArray =
        requireNotNull(javaClass.getResourceAsStream(path)) { "Missing test resource $path" }.use { it.readBytes() }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }

    /** Builds a v1 envelope independently of the production code, following the documented header layout. */
    private fun v1Envelope(plaintext: ByteArray, passphrase: CharArray, rounds: Int): ByteArray {
        val magic = byteArrayOf(0x46, 0x48, 0x56, 0x42)
        val salt = ByteArray(16) { (it + 1).toByte() }
        val nonce = ByteArray(12) { (it + 40).toByte() }
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(passphrase, salt, rounds, 256)).encoded
        val gcm = Cipher.getInstance("AES/GCM/NoPadding")
        gcm.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        gcm.updateAAD(magic)
        val ciphertext = gcm.doFinal(plaintext)
        return ByteArrayOutputStream().also { bytes ->
            DataOutputStream(bytes).use { out ->
                out.write(magic)
                out.writeByte(1)
                out.writeInt(rounds)
                out.writeByte(salt.size)
                out.writeByte(nonce.size)
                out.writeInt(ciphertext.size)
                out.write(salt)
                out.write(nonce)
                out.write(ciphertext)
            }
        }.toByteArray()
    }

    private companion object {
        const val FIXTURE_PLAINTEXT = "Fictional fixture payload: Asha Test, 2026-01-01, no real data."

        // "pässphräse-ünï-✓-日本", escaped so source encoding cannot change the bytes.
        const val UNICODE_PASSPHRASE = "pässphräse-ünï-✓-日本"
    }
}
