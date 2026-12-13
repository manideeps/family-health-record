package com.familyhealth.app.integration

import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.integration.drive.DrivePath
import com.familyhealth.app.integration.drive.PassphraseBackupCipher
import javax.crypto.AEADBadTagException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveSecurityTest {
    @Test
    fun driveNameIsAsciiBoundedAndHumanReadable() {
        val name = DrivePath.documentFileName(
            "2026-09-14",
            DocumentType.PRESCRIPTION,
            "Dr. Kúmār / Rheumatology",
            "PDF",
        )

        assertTrue(name.startsWith("2026-09-14_Prescription_Dr-Kumar-Rheumatology"))
        assertTrue(name.endsWith(".pdf"))
        assertTrue(name.length <= 120)
        assertTrue(name.all { it.code < 128 })
    }

    @Test
    fun passphraseBackupRoundTripsAndDoesNotContainPlaintext() {
        val cipher = PassphraseBackupCipher(pbkdf2Iterations = 100_000)
        val plaintext = "private structured medical history".encodeToByteArray()
        val encrypted = cipher.encrypt(plaintext, "correct horse battery staple".toCharArray())
        val restored = cipher.decrypt(encrypted, "correct horse battery staple".toCharArray())

        assertArrayEquals(plaintext, restored)
        assertFalse(encrypted.decodeToString().contains(plaintext.decodeToString()))
    }

    @Test(expected = AEADBadTagException::class)
    fun wrongPassphraseCannotDecryptBackup() {
        val cipher = PassphraseBackupCipher(pbkdf2Iterations = 100_000)
        val encrypted = cipher.encrypt("medical".encodeToByteArray(), "right-passphrase".toCharArray())

        cipher.decrypt(encrypted, "wrong-passphrase".toCharArray())
    }
}
