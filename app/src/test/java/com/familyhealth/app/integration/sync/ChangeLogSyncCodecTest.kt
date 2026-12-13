package com.familyhealth.app.integration.sync

import com.familyhealth.app.domain.sync.SyncBundle
import com.familyhealth.app.domain.sync.SyncChangeRecord
import com.familyhealth.app.domain.sync.SyncCompatibility
import com.familyhealth.app.domain.sync.SyncFormat
import com.familyhealth.app.integration.drive.PassphraseBackupCipher
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ChangeLogSyncCodecTest {
    private val cipher = PassphraseBackupCipher(pbkdf2Iterations = 100_000)
    private val codec = ChangeLogSyncCodec(cipher)
    private val secret = "correct horse battery staple".toCharArray()

    @Test
    fun roundTripsEncryptedBundle() {
        val bundle = SyncBundle(
            schemaVersion = SyncFormat.CURRENT_SCHEMA_VERSION,
            deviceId = "phone-a",
            deviceDisplayName = "Alice phone",
            exportedAt = 42,
            seqStart = 1,
            seqEnd = 2,
            changes = listOf(
                SyncChangeRecord(1, "phone-a", "Alice phone", "Person", "p1", "UPSERT", """{"id":"p1"}""", 10, 10),
                SyncChangeRecord(2, "phone-a", "Alice phone", "DoseEvent", "d1", "UPSERT", """{"id":"d1"}""", 11, 11),
            ),
        )
        val encrypted = codec.encode(bundle, secret.copyOf())
        val restored = codec.decode(encrypted, secret.copyOf())
        assertEquals(bundle, restored)
        assertEquals(2, restored.formatVersion)
        assertEquals(SyncFormat.CURRENT_SCHEMA_VERSION, restored.schemaVersion)
    }

    @Test
    fun newBundlesAreFormatTwoAtTheCurrentSchema() {
        assertEquals(2, SyncBundle.CURRENT_FORMAT_VERSION)
        assertEquals(28, SyncFormat.CURRENT_SCHEMA_VERSION)
    }

    @Test
    fun decodesVersionOneBundleAsSchemaTwenty() {
        val v1 = """
            {"formatVersion":1,"deviceId":"phone-old","deviceDisplayName":"Old phone","exportedAt":99,"seqStart":5,"seqEnd":6,
             "changes":[
               {"sequence":5,"deviceId":"phone-old","deviceDisplayName":"Old phone","entityType":"Person","entityId":"p9","operation":"UPSERT","fieldPatchJson":"{}","at":7,"lamport":8},
               {"sequence":6,"deviceId":"phone-old","deviceDisplayName":"Old phone","entityType":"Person","entityId":"p9","operation":"DELETE","fieldPatchJson":"{}","at":9,"lamport":10}
             ]}
        """.trimIndent()
        val restored = codec.decode(encrypt(v1), secret.copyOf())
        assertEquals(1, restored.formatVersion)
        assertEquals(20, restored.schemaVersion)
        assertEquals("phone-old", restored.deviceId)
        assertEquals(5L, restored.seqStart)
        assertEquals(listOf(5L, 6L), restored.changes.map { it.sequence })
    }

    @Test
    fun rejectsUnknownFormatVersions() {
        val v3 = """{"formatVersion":3,"schemaVersion":22,"deviceId":"d","deviceDisplayName":"D","exportedAt":1,"seqStart":1,"seqEnd":1,"changes":[]}"""
        try {
            codec.decode(encrypt(v3), secret.copyOf())
            fail("expected an unsupported-version failure")
        } catch (expected: IllegalArgumentException) {
            assertEquals("Unsupported sync bundle version", expected.message)
        }
    }

    @Test
    fun versionTwoBundleWithoutSchemaVersionIsRejected() {
        val broken = """{"formatVersion":2,"deviceId":"d","deviceDisplayName":"D","exportedAt":1,"seqStart":1,"seqEnd":1,"changes":[]}"""
        try {
            codec.decode(encrypt(broken), secret.copyOf())
            fail("expected a missing-field failure")
        } catch (expected: kotlinx.serialization.SerializationException) {
            assertTrue(expected.message.orEmpty().contains("schemaVersion"))
        }
    }

    @Test
    fun canApplyOnlyWhenBundleSchemaIsNotNewerThanLocal() {
        assertTrue(SyncCompatibility.canApply(bundleSchema = 21, localSchema = 21))
        assertTrue(SyncCompatibility.canApply(bundleSchema = 20, localSchema = 21))
        assertFalse(SyncCompatibility.canApply(bundleSchema = 22, localSchema = 21))
        assertTrue(SyncCompatibility.canApply(SyncFormat.LEGACY_SCHEMA_VERSION, SyncFormat.CURRENT_SCHEMA_VERSION))
    }

    private fun encrypt(plainJson: String): ByteArray {
        val compressed = ByteArrayOutputStream().use { output ->
            GZIPOutputStream(output).use { gzip -> gzip.write(plainJson.encodeToByteArray()) }
            output.toByteArray()
        }
        return cipher.encrypt(compressed, secret.copyOf())
    }
}
