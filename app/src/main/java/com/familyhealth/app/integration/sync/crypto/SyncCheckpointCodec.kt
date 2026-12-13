package com.familyhealth.app.integration.sync.crypto

import com.familyhealth.app.integration.sync.checkpoint.SyncCheckpoint
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream

/**
 * Writes and reads checkpoints inside the `FHSP` envelope of [SyncChunkCodec] (AAD = `checkpoints/<device>/<name>`).
 *
 * The checkpoint JSON is streamed straight into a gzip stream, and read back the same way, so a vault with long
 * document texts never exists as one uncompressed String. The envelope API works on byte arrays, so the compressed
 * bytes are held in memory (and the sealed copy beside them); that is the compressed size, not the JSON size.
 *
 * A decoded checkpoint larger than [maxDecompressedBytes] is refused while it is being read.
 */
@OptIn(ExperimentalSerializationApi::class)
class SyncCheckpointCodec(
    private val envelopes: SyncChunkCodec = SyncChunkCodec(),
    private val json: Json = Json { ignoreUnknownKeys = true; encodeDefaults = true },
    private val maxDecompressedBytes: Long = MAX_DECOMPRESSED_BYTES,
) {
    fun encode(checkpoint: SyncCheckpoint, key: ByteArray, path: String): ByteArray {
        val compressed = ByteArrayOutputStream().use { output ->
            GZIPOutputStream(output).use { gzip -> json.encodeToStream(SyncCheckpoint.serializer(), checkpoint, gzip) }
            output.toByteArray()
        }
        return try {
            envelopes.encodeCheckpoint(compressed, checkpoint.schemaVersion, key, path)
        } finally {
            compressed.fill(0)
        }
    }

    /** The plain, key-less header: enough to skip a newer-schema checkpoint before decrypting it. */
    fun peekHeader(envelope: ByteArray): SyncEnvelopeHeader = envelopes.peekHeader(envelope)

    fun decode(envelope: ByteArray, key: ByteArray, path: String): SyncCheckpoint {
        val header = envelopes.peekHeader(envelope)
        val compressed = envelopes.decodeCheckpoint(envelope, key, path)
        val limited = LimitedInputStream.Holder()
        try {
            val checkpoint = GZIPInputStream(compressed.inputStream()).use { gzip ->
                json.decodeFromStream(SyncCheckpoint.serializer(), LimitedInputStream(gzip, maxDecompressedBytes, limited))
            }
            if (checkpoint.formatVersion > SyncCheckpoint.CURRENT_FORMAT_VERSION || checkpoint.formatVersion < 1) {
                throw SyncEnvelopeException(
                    SyncEnvelopeException.Reason.UNSUPPORTED_VERSION,
                    "Checkpoint format ${checkpoint.formatVersion} is not supported",
                )
            }
            if (checkpoint.schemaVersion != header.schemaVersion) {
                throw SyncEnvelopeException(SyncEnvelopeException.Reason.MALFORMED, "Checkpoint schema does not match its header")
            }
            return checkpoint
        } catch (error: SyncEnvelopeException) {
            throw error
        } catch (error: Exception) {
            if (limited.exceeded) {
                throw SyncEnvelopeException(SyncEnvelopeException.Reason.MALFORMED, "Checkpoint is implausibly large", error)
            }
            throw SyncEnvelopeException(SyncEnvelopeException.Reason.MALFORMED, "Checkpoint content is not readable", error)
        } finally {
            compressed.fill(0)
        }
    }

    /** Counts bytes handed to the decoder and fails once [limit] is passed. */
    private class LimitedInputStream(
        private val source: InputStream,
        private val limit: Long,
        private val state: Holder,
    ) : InputStream() {
        class Holder {
            var exceeded = false
        }

        private var total = 0L

        override fun read(): Int {
            val value = source.read()
            if (value >= 0) count(1)
            return value
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val read = source.read(buffer, offset, length)
            if (read > 0) count(read)
            return read
        }

        private fun count(bytes: Int) {
            total += bytes
            if (total > limit) {
                state.exceeded = true
                throw IOException("Decompressed checkpoint exceeds $limit bytes")
            }
        }
    }

    companion object {
        const val MAX_DECOMPRESSED_BYTES: Long = 512L * 1024 * 1024
    }
}
