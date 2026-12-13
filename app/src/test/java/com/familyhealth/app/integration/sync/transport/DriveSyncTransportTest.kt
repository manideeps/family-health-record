package com.familyhealth.app.integration.sync.transport

import com.familyhealth.app.integration.drive.DriveRestClient
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class DriveSyncTransportTest {
    private lateinit var server: MockWebServer

    @Before fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After fun tearDown() {
        runCatching { server.shutdown() }
    }

    private fun transport() = DriveSyncTransport(
        drive = DriveRestClient(tokenProvider = { "t" }, baseUrl = server.url("/").toString()),
        rootFolderId = { "root" },
    )

    private fun json(body: String, code: Int = 200) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    private fun folderHit(id: String) = json("""{"files":[{"id":"$id","name":"x","mimeType":"application/vnd.google-apps.folder"}]}""")
    private val empty get() = json("""{"files":[]}""")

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

    private val chunkName = "000000000001-000000000003.fhsync"

    @Test fun `listChunks paginates, parses names, ignores strangers and sorts`() = runBlocking {
        server.enqueue(folderHit("syncF"))
        server.enqueue(folderHit("changesF"))
        server.enqueue(folderHit("originF"))
        server.enqueue(json("""{"nextPageToken":"n2","files":[
            {"id":"f2","name":"000000000004-000000000009.fhsync"},
            {"id":"junk","name":"notes.txt"}]}"""))
        server.enqueue(json("""{"files":[
            {"id":"f1","name":"$chunkName"},
            {"id":"f1dup","name":"$chunkName"},
            {"id":"f3","name":"000000000010-000000000010.fhsync"}]}"""))

        val chunks = transport().listChunks("phoneA")

        assertEquals(listOf("f1", "f2", "f3"), chunks.map { it.id })
        assertEquals(listOf(1L to 3L, 4L to 9L, 10L to 10L), chunks.map { it.seqStart to it.seqEnd })
        assertTrue(chunks.all { it.origin == "phoneA" })
        assertEquals("changes/phoneA/000000000001-000000000003", chunks.first().path)
        assertEquals(5, server.requestCount)
    }

    @Test fun `listChunks of an origin that has no folder is empty and creates nothing`() = runBlocking {
        server.enqueue(empty)

        assertTrue(transport().listChunks("phoneA").isEmpty())
        assertEquals(1, server.requestCount)
        assertEquals("GET", server.takeRequest().method)
    }

    @Test fun `listOrigins returns only folders sorted`() = runBlocking {
        server.enqueue(folderHit("syncF"))
        server.enqueue(folderHit("changesF"))
        server.enqueue(json("""{"files":[
            {"id":"1","name":"phoneB","mimeType":"application/vnd.google-apps.folder"},
            {"id":"2","name":"stray.txt","mimeType":"text/plain"},
            {"id":"3","name":"phoneA","mimeType":"application/vnd.google-apps.folder"}]}"""))

        assertEquals(listOf("phoneA", "phoneB"), transport().listOrigins())
    }

    @Test fun `uploadChunk is a no-op success when the name already exists`() = runBlocking {
        server.enqueue(folderHit("syncF"))
        server.enqueue(folderHit("changesF"))
        server.enqueue(folderHit("originF"))
        server.enqueue(json("""{"files":[{"id":"existing","name":"$chunkName"}]}"""))

        val created = transport().uploadChunk("phoneA", 1, 3, byteArrayOf(1, 2, 3))

        assertFalse(created)
        assertEquals(4, server.requestCount)
        val methods = generateSequence { server.takeRequest(0, java.util.concurrent.TimeUnit.MILLISECONDS) }.map { it.method }.toList()
        assertTrue("No upload may be issued: $methods", methods.none { it == "POST" || it == "PATCH" })
    }

    @Test fun `uploadChunk creates the folders on demand and uploads the bytes`() = runBlocking {
        server.enqueue(empty) // _Sync lookup
        server.enqueue(json("""{"id":"syncF"}""")) // create _Sync
        server.enqueue(empty) // changes lookup
        server.enqueue(json("""{"id":"changesF"}"""))
        server.enqueue(empty) // origin lookup
        server.enqueue(json("""{"id":"originF"}"""))
        server.enqueue(empty) // existing chunk lookup
        server.enqueue(json("""{"id":"fileNew","name":"$chunkName","parents":["originF"]}"""))
        val payload = byteArrayOf(10, 20, 30)

        val created = transport().uploadChunk("phoneA", 1, 3, payload)

        assertTrue(created)
        assertEquals(8, server.requestCount)
        val requests = (1..8).map { server.takeRequest() }
        assertEquals("POST", requests[1].method)
        assertTrue(requests[1].body.readUtf8().contains("\"name\":\"_Sync\""))
        val upload = requests.last()
        assertEquals("POST", upload.method)
        assertEquals("/upload/drive/v3/files", upload.requestUrl!!.encodedPath)
        val body = String(upload.body.readByteArray(), Charsets.ISO_8859_1)
        assertTrue(body.contains("\"name\":\"$chunkName\""))
        assertTrue(body.contains("\"parents\":[\"originF\"]"))
    }

    @Test fun `folder ids are cached across calls`() = runBlocking {
        server.enqueue(folderHit("syncF"))
        server.enqueue(folderHit("changesF"))
        server.enqueue(folderHit("originF"))
        server.enqueue(json("""{"files":[]}"""))
        server.enqueue(json("""{"files":[]}"""))
        val transport = transport()

        transport.listChunks("phoneA")
        transport.listChunks("phoneA")

        assertEquals(5, server.requestCount) // 3 folder lookups once, then one listing per call
    }

    @Test fun `download fetches the file content by id`() = runBlocking {
        val payload = ByteArray(1024) { it.toByte() }
        server.enqueue(MockResponse().setBody(okio.Buffer().write(payload)))

        val bytes = transport().download(ChunkRef("fileX", "phoneA", 1, 3))

        assertArrayEquals(payload, bytes)
        val request = server.takeRequest()
        assertEquals("/drive/v3/files/fileX", request.requestUrl!!.encodedPath)
        assertEquals("media", request.requestUrl!!.queryParameter("alt"))
    }

    @Test fun `accountEmail comes from about`() = runBlocking {
        server.enqueue(json("""{"user":{"emailAddress":"family@example.test"}}"""))

        assertEquals("family@example.test", transport().accountEmail())
    }

    @Test fun `family file reads as null when the sync folder does not exist`() = runBlocking {
        server.enqueue(empty)

        assertNull(transport().readFamilyFile())
    }

    @Test fun `createFamilyFileIfAbsent does not overwrite an existing file`() = runBlocking {
        server.enqueue(folderHit("syncF"))
        server.enqueue(json("""{"files":[{"id":"fam","name":"family.json"}]}"""))

        assertFalse(transport().createFamilyFileIfAbsent(byteArrayOf(1)))
        assertEquals(2, server.requestCount)
    }

    @Test fun `rate limited 403 is transient and 401 is auth required`() = runBlocking {
        server.enqueue(
            json("""{"error":{"code":403,"message":"slow down","errors":[{"reason":"userRateLimitExceeded"}]}}""", 403),
        )
        server.enqueue(json("""{"error":{"code":401,"message":"expired"}}""", 401))
        server.enqueue(json("""{"error":{"code":404,"message":"gone"}}""", 404))
        server.enqueue(MockResponse().setResponseCode(500))
        val transport = transport()

        val rateLimited = assertFails<SyncTransportFailure.Transient> { transport.accountEmail() }
        assertTrue(rateLimited.retryable)
        val auth = assertFails<SyncTransportFailure.AuthRequired> { transport.accountEmail() }
        assertFalse(auth.retryable)
        assertFails<SyncTransportFailure.NotFound> { transport.download(ChunkRef("gone", "a", 1, 1)) }
        assertFails<SyncTransportFailure.Transient> { transport.accountEmail() }
        Unit
    }

    @Test fun `trash treats an already deleted file as success`() = runBlocking {
        server.enqueue(json("""{"error":{"code":404,"message":"gone"}}""", 404))

        transport().trash(ChunkRef("gone", "a", 1, 1))
        assertEquals("PATCH", server.takeRequest().method)
    }

    @Test fun `listCheckpoints lists per device folder newest last`() = runBlocking {
        server.enqueue(folderHit("syncF"))
        server.enqueue(folderHit("cpF"))
        server.enqueue(folderHit("devF"))
        server.enqueue(json("""{"files":[
            {"id":"c2","name":"20261204-020000.fhsnap"},
            {"id":"c1","name":"20261203-020000.fhsnap"},
            {"id":"x","name":"readme.txt"}]}"""))

        val result = transport().listCheckpoints("phoneA")

        assertEquals(listOf("20261203-020000", "20261204-020000"), result.map { it.name })
        assertEquals("checkpoints/phoneA/20261203-020000", result.first().path)
    }
}
