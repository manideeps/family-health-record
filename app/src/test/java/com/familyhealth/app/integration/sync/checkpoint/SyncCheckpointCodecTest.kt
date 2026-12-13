package com.familyhealth.app.integration.sync.checkpoint

import com.familyhealth.app.integration.sync.crypto.SyncCheckpointCodec
import com.familyhealth.app.integration.sync.crypto.SyncChunkCodec
import com.familyhealth.app.integration.sync.crypto.SyncEnvelopeException
import com.familyhealth.app.integration.sync.crypto.SyncEnvelopeKind
import com.familyhealth.app.integration.sync.testKey
import com.familyhealth.app.integration.sync.transport.SyncPaths
import java.io.ByteArrayOutputStream
import java.util.Random
import java.util.zip.GZIPOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SyncCheckpointCodecTest {
    private val codec = SyncCheckpointCodec()
    private val key = testKey()
    private val path = SyncPaths.checkpointPath("phoneA", "20261205-101500")

    private fun reasonOf(block: () -> Unit): SyncEnvelopeException.Reason {
        try {
            block()
        } catch (error: SyncEnvelopeException) {
            return error.reason
        }
        fail("Expected SyncEnvelopeException")
        throw IllegalStateException()
    }

    @Test fun `checkpoint round trips`() {
        val checkpoint = sampleCheckpoint()

        val decoded = codec.decode(codec.encode(checkpoint, key, path), key, path)

        assertEquals(checkpoint, decoded)
    }

    @Test fun `envelope is an FHSP file carrying the schema version in the plain header`() {
        val envelope = codec.encode(sampleCheckpoint(schemaVersion = 31), key, path)

        assertEquals("FHSP", String(envelope, 0, 4, Charsets.US_ASCII))
        val header = codec.peekHeader(envelope)
        assertEquals(SyncEnvelopeKind.CHECKPOINT, header.kind)
        assertEquals(31, header.schemaVersion)
    }

    @Test fun `newer schema is readable from the header without the key`() {
        val envelope = codec.encode(sampleCheckpoint(schemaVersion = 99), key, path)

        // No key needed to learn that this build must be updated first.
        assertEquals(99, codec.peekHeader(envelope).schemaVersion)
        assertEquals(
            SyncEnvelopeException.Reason.AUTHENTICATION_FAILED,
            reasonOf { codec.decode(envelope, testKey(fill = 1), path) },
        )
    }

    @Test fun `wrong path fails authentication`() {
        val envelope = codec.encode(sampleCheckpoint(), key, path)
        val other = SyncPaths.checkpointPath("phoneA", "20261205-101501")

        assertEquals(SyncEnvelopeException.Reason.AUTHENTICATION_FAILED, reasonOf { codec.decode(envelope, key, other) })
    }

    @Test fun `wrong key fails authentication`() {
        val envelope = codec.encode(sampleCheckpoint(), key, path)

        assertEquals(
            SyncEnvelopeException.Reason.AUTHENTICATION_FAILED,
            reasonOf { codec.decode(envelope, testKey(fill = 9), path) },
        )
    }

    @Test fun `tampered ciphertext fails authentication`() {
        val envelope = codec.encode(sampleCheckpoint(), key, path)
        envelope[envelope.size - 20] = (envelope[envelope.size - 20].toInt() xor 0x01).toByte()

        assertEquals(SyncEnvelopeException.Reason.AUTHENTICATION_FAILED, reasonOf { codec.decode(envelope, key, path) })
    }

    @Test fun `tampered plain schema header fails authentication`() {
        val envelope = codec.encode(sampleCheckpoint(schemaVersion = 23), key, path)
        envelope[8] = 22

        assertEquals(SyncEnvelopeException.Reason.AUTHENTICATION_FAILED, reasonOf { codec.decode(envelope, key, path) })
    }

    @Test fun `a chunk file is not accepted as a checkpoint`() {
        val chunk = SyncChunkCodec().encodeChunk(com.familyhealth.app.integration.sync.testBundle(), key, path)

        assertEquals(SyncEnvelopeException.Reason.MALFORMED, reasonOf { codec.decode(chunk, key, path) })
    }

    @Test fun `a checkpoint whose body disagrees with its header schema is refused`() {
        val body = sampleCheckpoint(schemaVersion = 23)
        val json = kotlinx.serialization.json.Json { encodeDefaults = true }
            .encodeToString(SyncCheckpoint.serializer(), body)
        val gz = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(json.encodeToByteArray()) } }.toByteArray()
        val envelope = SyncChunkCodec().encodeCheckpoint(gz, 22, key, path)

        assertEquals(SyncEnvelopeException.Reason.MALFORMED, reasonOf { codec.decode(envelope, key, path) })
    }

    @Test fun `a checkpoint from a newer format version is unsupported`() {
        val envelope = SyncCheckpointCodec().encode(sampleCheckpoint().copy(formatVersion = 2), key, path)

        assertEquals(SyncEnvelopeException.Reason.UNSUPPORTED_VERSION, reasonOf { codec.decode(envelope, key, path) })
    }

    @Test fun `garbage inside a valid envelope is malformed`() {
        val envelope = SyncChunkCodec().encodeCheckpoint("not gzip".encodeToByteArray(), 23, key, path)

        assertEquals(SyncEnvelopeException.Reason.MALFORMED, reasonOf { codec.decode(envelope, key, path) })
    }

    @Test fun `a decompressed size above the cap is refused`() {
        val big = sampleCheckpoint().copy(rows = (1..200).map { row(id = "m$it", lamport = it + 1L, patch = "x".repeat(2000)) })
        val envelope = codec.encode(big, key, path)
        val strict = SyncCheckpointCodec(maxDecompressedBytes = 50_000)

        assertEquals(SyncEnvelopeException.Reason.MALFORMED, reasonOf { strict.decode(envelope, key, path) })
        // The same file reads fine under the default cap.
        assertEquals(big, codec.decode(envelope, key, path))
    }

    @Test fun `large checkpoint with 20k rows of 2 KB text round trips in the default heap`() {
        val random = Random(42)
        val words = Array(2_000) { index -> "w" + Integer.toString(index * 7919, 36) + random.nextInt(1000) }

        fun text(): String {
            val builder = StringBuilder(2_100)
            while (builder.length < 2_048) builder.append(words[random.nextInt(words.size)]).append(' ')
            return builder.toString()
        }

        val rows = (1..20_000).map { index ->
            row("Document", "doc$index", lamport = index.toLong(), patch = """{"id":"doc$index","ocrText":"${text()}"}""")
        }
        val checkpoint = sampleCheckpoint().copy(rows = rows, events = emptyList(), parked = emptyList())

        val envelope = codec.encode(checkpoint, key, path)
        val decoded = codec.decode(envelope, key, path)

        assertEquals(20_000, decoded.rows.size)
        assertEquals(rows.first(), decoded.rows.first())
        assertEquals(rows.last(), decoded.rows.last())
        assertTrue("sealed size ${envelope.size} should be well below the ~41 MB of JSON", envelope.size < 30_000_000)
        assertEquals(checkpoint.vector, decoded.vector)
    }
}
