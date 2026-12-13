package com.familyhealth.app.integration.sync

import com.familyhealth.app.domain.sync.SyncBundle
import com.familyhealth.app.domain.sync.SyncFormat
import com.familyhealth.app.integration.drive.PassphraseBackupCipher
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Encrypts/decrypts gzipped changelog bundles for offline phone-to-phone transfer. No network I/O.
 */
class ChangeLogSyncCodec(
    private val cipher: PassphraseBackupCipher = PassphraseBackupCipher(),
    private val json: Json = Json { ignoreUnknownKeys = true; encodeDefaults = true },
) {
    fun encode(bundle: SyncBundle, passphrase: CharArray): ByteArray {
        val plaintext = json.encodeToString(bundle).encodeToByteArray()
        val compressed = ByteArrayOutputStream().use { output ->
            GZIPOutputStream(output).use { gzip -> gzip.write(plaintext) }
            output.toByteArray()
        }
        return try {
            cipher.encrypt(compressed, passphrase)
        } finally {
            compressed.fill(0)
            plaintext.fill(0)
        }
    }

    fun decode(envelope: ByteArray, passphrase: CharArray): SyncBundle {
        val compressed = cipher.decrypt(envelope, passphrase)
        return try {
            val plaintext = GZIPInputStream(ByteArrayInputStream(compressed)).use { it.readBytes() }
            decodeBundle(plaintext.decodeToString()).also {
                require(it.changes.isNotEmpty()) { "Sync bundle has no changes" }
            }
        } finally {
            compressed.fill(0)
        }
    }

    /** Reads format 2, and format 1 (written before `schemaVersion` existed) as schema [SyncFormat.LEGACY_SCHEMA_VERSION]. */
    private fun decodeBundle(text: String): SyncBundle {
        val root = json.parseToJsonElement(text).jsonObject
        val formatVersion = root["formatVersion"]?.jsonPrimitive?.intOrNull
        val normalized = when (formatVersion) {
            SyncBundle.CURRENT_FORMAT_VERSION -> root
            SyncBundle.LEGACY_FORMAT_VERSION -> JsonObject(
                root + ("schemaVersion" to JsonPrimitive(SyncFormat.LEGACY_SCHEMA_VERSION)),
            )
            else -> throw IllegalArgumentException("Unsupported sync bundle version")
        }
        return json.decodeFromJsonElement(SyncBundle.serializer(), normalized)
    }
}
