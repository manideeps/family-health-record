package com.familyhealth.app.integration.sync.transport

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class InMemorySyncTransportTest {
    private val transport = InMemorySyncTransport()

    private suspend inline fun <reified T : Throwable> assertFails(block: suspend () -> Unit): T {
        try {
            block()
        } catch (error: Throwable) {
            if (error is T) return error
            throw error
        }
        fail("Expected ${T::class.simpleName}")
        throw IllegalStateException()
    }

    @Test fun `chunk upload is idempotent and never overwrites`() = runBlocking {
        assertTrue(transport.uploadChunk("a", 1, 3, byteArrayOf(1)))
        assertFalse(transport.uploadChunk("a", 1, 3, byteArrayOf(2)))

        assertEquals(1, transport.chunksCreated)
        assertEquals(2, transport.chunkUploadCalls)
        assertArrayEquals(byteArrayOf(1), transport.download(transport.listChunks("a").single()))
    }

    @Test fun `chunks list sorted by start and origins are listed`() = runBlocking {
        transport.uploadChunk("b", 10, 12, byteArrayOf(3))
        transport.uploadChunk("b", 1, 9, byteArrayOf(1))
        transport.uploadChunk("a", 1, 1, byteArrayOf(2))

        assertEquals(listOf("a", "b"), transport.listOrigins())
        assertEquals(listOf(1L, 10L), transport.listChunks("b").map { it.seqStart })
        assertTrue(transport.listChunks("nobody").isEmpty())
    }

    @Test fun `the next upload can be failed once, storing nothing`() = runBlocking {
        transport.failNextUpload()

        assertFails<SyncTransportFailure.Transient> { transport.uploadChunk("a", 1, 1, byteArrayOf(1)) }
        assertTrue(transport.listChunks("a").isEmpty())
        assertTrue(transport.uploadChunk("a", 1, 1, byteArrayOf(1)))
    }

    @Test fun `an upload can fail after storing, like a lost response`() = runBlocking {
        transport.failNextUploadAfterStoring()

        assertFails<SyncTransportFailure.Transient> { transport.uploadChunk("a", 1, 1, byteArrayOf(1)) }
        assertEquals(1, transport.listChunks("a").size)
        assertFalse(transport.uploadChunk("a", 1, 1, byteArrayOf(1)))
    }

    @Test fun `family file is created once and updated in place`() = runBlocking {
        assertNull(transport.readFamilyFile())
        assertFails<SyncTransportFailure.NotFound> { transport.updateFamilyFile(byteArrayOf(1)) }
        assertTrue(transport.createFamilyFileIfAbsent(byteArrayOf(1)))
        assertFalse(transport.createFamilyFileIfAbsent(byteArrayOf(2)))
        assertArrayEquals(byteArrayOf(1), transport.readFamilyFile())
        transport.updateFamilyFile(byteArrayOf(3))
        assertArrayEquals(byteArrayOf(3), transport.readFamilyFile())
    }

    @Test fun `checkpoints are stored per device and can be trashed`() = runBlocking {
        val first = transport.uploadCheckpoint("a", "20261203-020000", byteArrayOf(1))
        transport.uploadCheckpoint("a", "20261204-020000", byteArrayOf(2))
        transport.uploadCheckpoint("b", "20261204-030000", byteArrayOf(3))

        assertEquals(2, transport.listCheckpoints("a").size)
        assertEquals(3, transport.listCheckpoints().size)
        assertArrayEquals(byteArrayOf(1), transport.download(first))
        transport.trash(first)
        assertEquals(listOf("20261204-020000"), transport.listCheckpoints("a").map { it.name })
        assertEquals(listOf(first.id), transport.trashedIds)
    }

    @Test fun `download of an unknown file is NotFound and download failures are one shot`() = runBlocking {
        assertFails<SyncTransportFailure.NotFound> { transport.download(ChunkRef("nope", "a", 1, 1)) }
        transport.uploadChunk("a", 1, 1, byteArrayOf(1))
        val ref = transport.listChunks("a").single()
        transport.failNextDownload(SyncTransportFailure.AuthRequired())

        assertFails<SyncTransportFailure.AuthRequired> { transport.download(ref) }
        assertArrayEquals(byteArrayOf(1), transport.download(ref))
    }

    @Test fun `unsafe origin names are refused`() = runBlocking {
        assertTrue(runCatching { transport.uploadChunk("../x", 1, 1, byteArrayOf(1)) }.isFailure)
        Unit
    }
}
