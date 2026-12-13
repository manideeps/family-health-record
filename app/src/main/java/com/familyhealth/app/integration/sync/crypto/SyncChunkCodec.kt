package com.familyhealth.app.integration.sync.crypto

import com.familyhealth.app.domain.sync.SyncBundle
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipException
import kotlinx.serialization.json.Json

/** What kind of file an envelope is, from its magic. */
enum class SyncEnvelopeKind(internal val magic: ByteArray) {
    /** `FHSC`: a change chunk holding a gzipped JSON [SyncBundle]. */
    CHUNK(byteArrayOf(0x46, 0x48, 0x53, 0x43)),

    /** `FHSP`: a checkpoint. The payload is opaque to this codec. */
    CHECKPOINT(byteArrayOf(0x46, 0x48, 0x53, 0x50)),
}

/** The part of an envelope that is readable without the family key. It is still authenticated (it is part of the AAD). */
data class SyncEnvelopeHeader(val kind: SyncEnvelopeKind, val formatVersion: Int, val schemaVersion: Int)

class SyncEnvelopeException(val reason: Reason, message: String, cause: Throwable? = null) : Exception(message, cause) {
    enum class Reason {
        /** Not a sync file, or truncated. */
        MALFORMED,

        /** A format version this build does not know. */
        UNSUPPORTED_VERSION,

        /** Wrong key, wrong path, or the bytes were altered. */
        AUTHENTICATION_FAILED,
    }
}

/**
 * Encrypts and decrypts sync chunks and checkpoints. Layout:
 *
 * ```
 * magic(4) | version(1) = 1 | schemaVersion(4, big endian) | nonce(12) | AES-256-GCM(ciphertext || tag)
 * ```
 *
 * The AAD is `magic | version | schemaVersion | UTF-8(path)`. Binding the path means a chunk copied or renamed to
 * another place in the tree fails to decrypt. Binding the header means the plain `schemaVersion` cannot be edited
 * without detection, yet a newer-schema chunk can be recognised ([peekHeader]) before the key is even needed.
 *
 * The chunk path is `changes/<origin>/<start>-<end>` with 12-digit zero-padded numbers and no extension
 * ([com.familyhealth.app.integration.sync.transport.SyncPaths.chunkPath]); a checkpoint's is
 * `checkpoints/<device>/<yyyyMMdd-HHmmss>`.
 */
class SyncChunkCodec(
    private val random: SecureRandom = SecureRandom(),
    private val json: Json = Json { ignoreUnknownKeys = true; encodeDefaults = true },
) {
    fun encodeChunk(bundle: SyncBundle, key: ByteArray, path: String): ByteArray {
        val plaintext = json.encodeToString(SyncBundle.serializer(), bundle).encodeToByteArray()
        val compressed = ByteArrayOutputStream().use { output ->
            GZIPOutputStream(output).use { it.write(plaintext) }
            output.toByteArray()
        }
        return try {
            seal(SyncEnvelopeKind.CHUNK, bundle.schemaVersion, compressed, key, path)
        } finally {
            plaintext.fill(0)
            compressed.fill(0)
        }
    }

    fun decodeChunk(envelope: ByteArray, key: ByteArray, path: String): SyncBundle {
        val compressed = open(SyncEnvelopeKind.CHUNK, envelope, key, path)
        return try {
            val plaintext = gunzip(compressed)
            try {
                json.decodeFromString(SyncBundle.serializer(), plaintext.decodeToString())
            } finally {
                plaintext.fill(0)
            }
        } catch (error: SyncEnvelopeException) {
            throw error
        } catch (error: Exception) {
            throw SyncEnvelopeException(SyncEnvelopeException.Reason.MALFORMED, "Sync chunk content is not readable", error)
        } finally {
            compressed.fill(0)
        }
    }

    fun encodeCheckpoint(payload: ByteArray, schemaVersion: Int, key: ByteArray, path: String): ByteArray =
        seal(SyncEnvelopeKind.CHECKPOINT, schemaVersion, payload, key, path)

    fun decodeCheckpoint(envelope: ByteArray, key: ByteArray, path: String): ByteArray =
        open(SyncEnvelopeKind.CHECKPOINT, envelope, key, path)

    /**
     * Reads the plain header of a chunk or checkpoint without a key. The values are only trustworthy once the file has
     * been decrypted, but they are enough to decide that an unreadable-by-design newer-schema chunk needs an app update.
     */
    fun peekHeader(envelope: ByteArray): SyncEnvelopeHeader {
        if (envelope.size < HEADER_BYTES + AesGcm.NONCE_BYTES) {
            throw SyncEnvelopeException(SyncEnvelopeException.Reason.MALFORMED, "Sync file is too short")
        }
        val kind = SyncEnvelopeKind.entries.firstOrNull { kind ->
            kind.magic.indices.all { envelope[it] == kind.magic[it] }
        } ?: throw SyncEnvelopeException(SyncEnvelopeException.Reason.MALFORMED, "Not a Family Health sync file")
        val version = envelope[MAGIC_BYTES].toInt() and 0xFF
        if (version != VERSION) {
            throw SyncEnvelopeException(SyncEnvelopeException.Reason.UNSUPPORTED_VERSION, "Sync file version $version is not supported")
        }
        val schemaVersion = ByteBuffer.wrap(envelope, MAGIC_BYTES + 1, 4).int
        return SyncEnvelopeHeader(kind, version, schemaVersion)
    }

    private fun seal(kind: SyncEnvelopeKind, schemaVersion: Int, plaintext: ByteArray, key: ByteArray, path: String): ByteArray {
        val header = header(kind, schemaVersion)
        val nonce = AesGcm.newNonce(random)
        val ciphertext = AesGcm.encrypt(key, nonce, aad(header, path), plaintext)
        return header + nonce + ciphertext
    }

    private fun open(kind: SyncEnvelopeKind, envelope: ByteArray, key: ByteArray, path: String): ByteArray {
        val parsed = peekHeader(envelope)
        if (parsed.kind != kind) {
            throw SyncEnvelopeException(SyncEnvelopeException.Reason.MALFORMED, "Expected a ${kind.name.lowercase()} file")
        }
        if (envelope.size < HEADER_BYTES + AesGcm.NONCE_BYTES + TAG_BYTES) {
            throw SyncEnvelopeException(SyncEnvelopeException.Reason.MALFORMED, "Sync file is truncated")
        }
        val header = envelope.copyOfRange(0, HEADER_BYTES)
        val nonce = envelope.copyOfRange(HEADER_BYTES, HEADER_BYTES + AesGcm.NONCE_BYTES)
        val ciphertext = envelope.copyOfRange(HEADER_BYTES + AesGcm.NONCE_BYTES, envelope.size)
        return try {
            AesGcm.decrypt(key, nonce, aad(header, path), ciphertext)
        } catch (error: GeneralSecurityException) {
            throw SyncEnvelopeException(
                SyncEnvelopeException.Reason.AUTHENTICATION_FAILED,
                "Wrong key, wrong location, or the sync file was altered",
                error,
            )
        }
    }

    private fun header(kind: SyncEnvelopeKind, schemaVersion: Int): ByteArray =
        ByteBuffer.allocate(HEADER_BYTES).put(kind.magic).put(VERSION.toByte()).putInt(schemaVersion).array()

    private fun aad(header: ByteArray, path: String): ByteArray = header + path.encodeToByteArray()

    private fun gunzip(compressed: ByteArray): ByteArray {
        try {
            GZIPInputStream(compressed.inputStream()).use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (output.size() + read > MAX_PLAINTEXT_BYTES) {
                        throw SyncEnvelopeException(SyncEnvelopeException.Reason.MALFORMED, "Sync chunk is implausibly large")
                    }
                    output.write(buffer, 0, read)
                }
                return output.toByteArray()
            }
        } catch (error: ZipException) {
            throw SyncEnvelopeException(SyncEnvelopeException.Reason.MALFORMED, "Sync chunk content is not readable", error)
        }
    }

    private companion object {
        const val VERSION = 1
        const val MAGIC_BYTES = 4
        const val HEADER_BYTES = MAGIC_BYTES + 1 + 4
        const val TAG_BYTES = 16
        const val MAX_PLAINTEXT_BYTES = 256 * 1024 * 1024
    }
}
