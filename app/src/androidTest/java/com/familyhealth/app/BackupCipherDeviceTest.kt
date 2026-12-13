package com.familyhealth.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.familyhealth.app.integration.drive.PassphraseBackupCipher
import javax.crypto.AEADBadTagException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Regression for the v2 envelope on a real Android runtime. The old argon2-jvm KDF needed JNA natives that Android does
 * not ship, so encrypted backups and sync bundles could not be created at all. The fixtures were written by that old code.
 */
@RunWith(AndroidJUnit4::class)
class BackupCipherDeviceTest {
    private val cipher = PassphraseBackupCipher()

    @Test fun v2EnvelopeEncryptsAndDecryptsOnTheDevice() {
        val plaintext = "device round trip payload".encodeToByteArray()
        val passphrase = "device passphrase".toCharArray()

        val envelope = cipher.encrypt(plaintext, passphrase)

        assertTrue(passphrase.all { it == '\u0000' })
        assertEquals(2, envelope[4].toInt())
        assertArrayEquals(plaintext, cipher.decrypt(envelope, "device passphrase".toCharArray()))
    }

    @Test(expected = AEADBadTagException::class)
    fun aWrongPassphraseFailsOnTheDevice() {
        val envelope = cipher.encrypt("payload".encodeToByteArray(), "right".toCharArray())

        cipher.decrypt(envelope, "wrong".toCharArray())
    }

    @Test fun decryptsAnAsciiEnvelopeWrittenByTheOldImplementation() {
        val restored = cipher.decrypt(asset("backup/argon2-ascii.fhvb"), "fixture-passphrase-one".toCharArray())

        assertEquals(FIXTURE_PLAINTEXT, restored.decodeToString())
    }

    @Test fun decryptsAUnicodeEnvelopeWrittenByTheOldImplementation() {
        val restored = cipher.decrypt(asset("backup/argon2-unicode.fhvb"), UNICODE_PASSPHRASE.toCharArray())

        assertEquals(FIXTURE_PLAINTEXT, restored.decodeToString())
    }

    private fun asset(name: String): ByteArray =
        InstrumentationRegistry.getInstrumentation().context.assets.open(name).use { it.readBytes() }

    private companion object {
        const val FIXTURE_PLAINTEXT = "Fictional fixture payload: Asha Test, 2026-01-01, no real data."

        // The accented, symbol and CJK characters exercise the UTF-8 passphrase encoding; escaped so source encoding cannot change the bytes.
        const val UNICODE_PASSPHRASE = "pässphräse-ünï-✓-日本"
    }
}
