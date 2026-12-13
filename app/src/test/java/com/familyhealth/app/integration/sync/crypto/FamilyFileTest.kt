package com.familyhealth.app.integration.sync.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class FamilyFileTest {
    private val codec = FamilyFileCodec()
    private val salt = ByteArray(16) { (it * 3).toByte() }
    private val passphrase = "correct horse battery staple"
    private val members = listOf(
        FamilyMember("phoneA", "Owner phone", joinedAt = 1_700_000_000_000L),
        FamilyMember("phoneB", "Second phone", joinedAt = 1_700_000_500_000L, retiredAt = 1_700_009_000_000L),
    )

    private fun key() = FamilyKey.derive(passphrase.toCharArray(), salt)

    @Test fun `derive gives a stable 32 byte key and wipes the passphrase it was given`() {
        val chars = passphrase.toCharArray()

        val first = FamilyKey.derive(chars, salt)
        val second = key()

        assertEquals(32, first.size)
        assertArrayEquals(first, second)
        assertTrue("The passphrase array must be wiped", chars.all { it == '\u0000' })
        assertFalse(first.contentEquals(FamilyKey.derive(passphrase.toCharArray(), ByteArray(16) { 1 })))
    }

    @Test fun `create then unlock with the right passphrase returns the key`() {
        val key = key()
        val file = codec.create("family-1", salt, key, minSchemaVersion = 21, members = members)

        val unlocked = codec.unlock(codec.decode(codec.encode(file)), passphrase.toCharArray())

        assertNotNull(unlocked)
        assertArrayEquals(key, unlocked)
        assertTrue(codec.verifyKey(file, key))
    }

    @Test fun `a wrong passphrase is rejected`() {
        val file = codec.create("family-1", salt, key(), 21)

        assertNull(codec.unlock(file, "wrong passphrase".toCharArray()))
    }

    @Test fun `readable fields stay plain and members are encrypted`() {
        val file = codec.create("family-1", salt, key(), 21, members)
        val text = codec.encode(file).decodeToString()

        assertTrue(text.contains("\"familyId\":\"family-1\""))
        assertTrue(text.contains("\"minSchemaVersion\":21"))
        assertFalse(text.contains("Owner phone"))
        assertFalse(text.contains("phoneA"))
        assertArrayEquals(salt, codec.salt(file))
    }

    @Test fun `members round trip, including retiredAt`() {
        val key = key()
        val file = codec.create("family-1", salt, key, 21, members)

        assertEquals(members, codec.members(codec.decode(codec.encode(file)), key))
        val updated = codec.withMembers(file, key, members + FamilyMember("phoneC", "Third", 1_700_100_000_000L))
        assertEquals(3, codec.members(updated, key).size)
        assertEquals(file.keyCheckB64, updated.keyCheckB64)
    }

    @Test fun `a wrong key cannot read the members`() {
        val file = codec.create("family-1", salt, key(), 21, members)
        val other = ByteArray(32) { 5 }

        assertFalse(codec.verifyKey(file, other))
        try {
            codec.members(file, other)
            fail("Members opened with the wrong key")
        } catch (_: FamilyFileException) {
            // expected
        }
    }

    @Test fun `tampered members are rejected`() {
        val key = key()
        val file = codec.create("family-1", salt, key, 21, members)
        val bytes = java.util.Base64.getDecoder().decode(file.membersB64)
        bytes[bytes.size - 3] = (bytes[bytes.size - 3].toInt() xor 0x20).toByte()
        val tampered = file.copy(membersB64 = java.util.Base64.getEncoder().encodeToString(bytes))

        try {
            codec.members(tampered, key)
            fail("Tampered members accepted")
        } catch (_: FamilyFileException) {
            // expected
        }
    }

    @Test fun `tampered key check or swapped salt fails verification`() {
        val key = key()
        val file = codec.create("family-1", salt, key, 21)
        val check = java.util.Base64.getDecoder().decode(file.keyCheckB64)
        check[0] = (check[0].toInt() xor 1).toByte()

        assertFalse(codec.verifyKey(file.copy(keyCheckB64 = java.util.Base64.getEncoder().encodeToString(check)), key))
        assertFalse(codec.verifyKey(file.copy(keyCheckB64 = "!!not base64!!"), key))
        val swappedSalt = file.copy(saltB64 = java.util.Base64.getEncoder().encodeToString(ByteArray(16) { 9 }))
        assertNull(codec.unlock(swappedSalt, passphrase.toCharArray()))
    }

    @Test fun `the members blob cannot be moved into the key check slot`() {
        val key = key()
        val file = codec.create("family-1", salt, key, 21, members)

        assertFalse(codec.verifyKey(file.copy(keyCheckB64 = file.membersB64), key))
    }

    @Test fun `garbage and unknown format versions are refused`() {
        for (bytes in listOf("not json".toByteArray(), "{}".toByteArray())) {
            try {
                codec.decode(bytes)
                fail("Accepted garbage")
            } catch (_: FamilyFileException) {
                // expected
            }
        }
        val future = codec.encode(codec.create("f", salt, key(), 21)).decodeToString().replace("\"formatVersion\":1", "\"formatVersion\":9")
        try {
            codec.decode(future.toByteArray())
            fail("Accepted a future format")
        } catch (_: FamilyFileException) {
            // expected
        }
    }
}
