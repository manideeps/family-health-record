package com.familyhealth.app.integration.sync.crypto

import com.familyhealth.app.integration.sync.testBundle
import com.familyhealth.app.integration.sync.testKey
import com.familyhealth.app.integration.sync.transport.SyncPaths
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SyncChunkCodecTest {
    private val codec = SyncChunkCodec()
    private val key = testKey()
    private val path = SyncPaths.chunkPath("phoneA", 1, 3)

    private fun reasonOf(block: () -> Unit): SyncEnvelopeException.Reason {
        try {
            block()
        } catch (error: SyncEnvelopeException) {
            return error.reason
        }
        fail("Expected SyncEnvelopeException")
        throw IllegalStateException()
    }

    @Test fun `chunk round trips`() {
        val bundle = testBundle()

        val decoded = codec.decodeChunk(codec.encodeChunk(bundle, key, path), key, path)

        assertEquals(bundle, decoded)
    }

    @Test fun `envelope starts with FHSC magic and version 1 and the plain schema version`() {
        val envelope = codec.encodeChunk(testBundle(schemaVersion = 21), key, path)

        assertEquals("FHSC", String(envelope, 0, 4, Charsets.US_ASCII))
        assertEquals(1, envelope[4].toInt())
        assertEquals(21, java.nio.ByteBuffer.wrap(envelope, 5, 4).int)
    }

    @Test fun `each encryption uses a fresh nonce`() {
        val bundle = testBundle()
        val a = codec.encodeChunk(bundle, key, path)
        val b = codec.encodeChunk(bundle, key, path)

        assertNotEquals(a.toList(), b.toList())
    }

    @Test fun `the payload is not readable in the envelope`() {
        val envelope = codec.encodeChunk(testBundle(), key, path)

        assertFalse(String(envelope, Charsets.ISO_8859_1).contains("Person"))
    }

    @Test fun `decoding under a different path fails`() {
        val envelope = codec.encodeChunk(testBundle(), key, path)

        assertEquals(
            SyncEnvelopeException.Reason.AUTHENTICATION_FAILED,
            reasonOf { codec.decodeChunk(envelope, key, SyncPaths.chunkPath("phoneB", 1, 3)) },
        )
        assertEquals(
            SyncEnvelopeException.Reason.AUTHENTICATION_FAILED,
            reasonOf { codec.decodeChunk(envelope, key, SyncPaths.chunkPath("phoneA", 1, 4)) },
        )
    }

    @Test fun `decoding with a different key fails`() {
        val envelope = codec.encodeChunk(testBundle(), key, path)

        assertEquals(
            SyncEnvelopeException.Reason.AUTHENTICATION_FAILED,
            reasonOf { codec.decodeChunk(envelope, testKey(9), path) },
        )
    }

    @Test fun `any flipped byte is rejected`() {
        val envelope = codec.encodeChunk(testBundle(), key, path)

        for (index in listOf(0, 4, 5, 8, 9, 15, 21, envelope.size / 2, envelope.size - 1)) {
            val tampered = envelope.copyOf().also { it[index] = (it[index].toInt() xor 0x01).toByte() }
            try {
                codec.decodeChunk(tampered, key, path)
                fail("Byte $index flip was accepted")
            } catch (_: SyncEnvelopeException) {
                // expected
            }
        }
    }

    @Test fun `a truncated or foreign file is malformed`() {
        val envelope = codec.encodeChunk(testBundle(), key, path)

        assertEquals(
            SyncEnvelopeException.Reason.MALFORMED,
            reasonOf { codec.decodeChunk(envelope.copyOf(10), key, path) },
        )
        assertEquals(
            SyncEnvelopeException.Reason.AUTHENTICATION_FAILED,
            reasonOf { codec.decodeChunk(envelope.copyOf(envelope.size - 5), key, path) },
        )
        assertEquals(
            SyncEnvelopeException.Reason.MALFORMED,
            reasonOf { codec.decodeChunk(ByteArray(64), key, path) },
        )
    }

    @Test fun `a newer schema is readable from the header without the key and still authenticated`() {
        val envelope = codec.encodeChunk(testBundle(schemaVersion = 30), key, path)

        val header = codec.peekHeader(envelope)

        assertEquals(SyncEnvelopeKind.CHUNK, header.kind)
        assertEquals(30, header.schemaVersion)
        // Editing the plain schema number back to something older breaks authentication.
        val edited = envelope.copyOf().also { java.nio.ByteBuffer.wrap(it, 5, 4).putInt(21) }
        assertEquals(21, codec.peekHeader(edited).schemaVersion)
        assertEquals(
            SyncEnvelopeException.Reason.AUTHENTICATION_FAILED,
            reasonOf { codec.decodeChunk(edited, key, path) },
        )
    }

    @Test fun `unknown format version is reported as unsupported`() {
        val envelope = codec.encodeChunk(testBundle(), key, path).also { it[4] = 2 }

        assertEquals(SyncEnvelopeException.Reason.UNSUPPORTED_VERSION, reasonOf { codec.peekHeader(envelope) })
    }

    @Test fun `checkpoint round trips with FHSP magic and its own path`() {
        val payload = ByteArray(2000) { (it % 251).toByte() }
        val cpPath = SyncPaths.checkpointPath("phoneA", "20261204-020000")

        val envelope = codec.encodeCheckpoint(payload, 21, key, cpPath)

        assertEquals("FHSP", String(envelope, 0, 4, Charsets.US_ASCII))
        assertEquals(SyncEnvelopeKind.CHECKPOINT, codec.peekHeader(envelope).kind)
        assertArrayEquals(payload, codec.decodeCheckpoint(envelope, key, cpPath))
        assertEquals(
            SyncEnvelopeException.Reason.AUTHENTICATION_FAILED,
            reasonOf { codec.decodeCheckpoint(envelope, key, SyncPaths.checkpointPath("phoneA", "20261204-020001")) },
        )
        assertEquals(
            SyncEnvelopeException.Reason.AUTHENTICATION_FAILED,
            reasonOf { codec.decodeCheckpoint(envelope, testKey(1), cpPath) },
        )
    }

    @Test fun `a chunk is not accepted as a checkpoint and vice versa`() {
        val chunk = codec.encodeChunk(testBundle(), key, path)
        val checkpoint = codec.encodeCheckpoint(byteArrayOf(1, 2, 3), 21, key, path)

        assertEquals(SyncEnvelopeException.Reason.MALFORMED, reasonOf { codec.decodeCheckpoint(chunk, key, path) })
        assertEquals(SyncEnvelopeException.Reason.MALFORMED, reasonOf { codec.decodeChunk(checkpoint, key, path) })
    }

    @Test fun `chunk paths are zero padded so lexical order is numeric order`() {
        val names = listOf(SyncPaths.chunkFileName(9, 10), SyncPaths.chunkFileName(100, 120), SyncPaths.chunkFileName(11, 99))

        assertEquals(
            listOf(SyncPaths.chunkFileName(9, 10), SyncPaths.chunkFileName(11, 99), SyncPaths.chunkFileName(100, 120)),
            names.sorted(),
        )
        assertEquals("000000000009-000000000010.fhsync", SyncPaths.chunkFileName(9, 10))
        assertEquals(9L to 10L, SyncPaths.parseChunkFileName("000000000009-000000000010.fhsync"))
        assertEquals(null, SyncPaths.parseChunkFileName("9-10.fhsync"))
        assertTrue(runCatching { SyncPaths.chunkPath("../x", 1, 2) }.isFailure)
    }
}
