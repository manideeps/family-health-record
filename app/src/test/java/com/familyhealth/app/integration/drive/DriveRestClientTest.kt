package com.familyhealth.app.integration.drive

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class DriveRestClientTest {
    private lateinit var server: MockWebServer

    @Before fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After fun tearDown() {
        runCatching { server.shutdown() }
    }

    private fun client() = DriveRestClient(
        tokenProvider = { "test-token" },
        baseUrl = server.url("/").toString(),
    )

    private fun json(body: String, code: Int = 200) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    private fun rateLimitBody(reason: String) =
        """{"error":{"code":403,"message":"Rate Limit Exceeded","errors":[{"domain":"usageLimits","reason":"$reason","message":"x"}]}}"""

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

    @Test fun `listChildren follows nextPageToken until the listing ends`() = runBlocking {
        server.enqueue(json("""{"nextPageToken":"p2","files":[{"id":"a","name":"a.fhsync"},{"id":"b","name":"b.fhsync"}]}"""))
        server.enqueue(json("""{"nextPageToken":"p3","files":[{"id":"c","name":"c.fhsync"}]}"""))
        server.enqueue(json("""{"files":[{"id":"d","name":"d.fhsync"}]}"""))

        val files = client().listChildren("parent1")

        assertEquals(listOf("a", "b", "c", "d"), files.map { it.id })
        assertEquals(3, server.requestCount)
        val first = server.takeRequest()
        assertNull(first.requestUrl!!.queryParameter("pageToken"))
        assertTrue(first.requestUrl!!.queryParameter("fields")!!.contains("nextPageToken"))
        assertEquals("'parent1' in parents and trashed = false", first.requestUrl!!.queryParameter("q"))
        assertEquals("p2", server.takeRequest().requestUrl!!.queryParameter("pageToken"))
        assertEquals("p3", server.takeRequest().requestUrl!!.queryParameter("pageToken"))
        assertEquals("Bearer test-token", first.getHeader("Authorization"))
    }

    @Test fun `downloadFile requests alt media and returns the exact bytes`() = runBlocking {
        val payload = ByteArray(300) { (it * 7).toByte() }
        server.enqueue(MockResponse().setBody(okio.Buffer().write(payload)))

        val bytes = client().downloadFile("file-9")

        assertArrayEquals(payload, bytes)
        val request = server.takeRequest()
        assertEquals("/drive/v3/files/file-9", request.requestUrl!!.encodedPath)
        assertEquals("media", request.requestUrl!!.queryParameter("alt"))
    }

    @Test fun `aboutUserEmail reads the signed in account`() = runBlocking {
        server.enqueue(json("""{"user":{"emailAddress":"family@example.test"}}"""))

        assertEquals("family@example.test", client().aboutUserEmail())
        val request = server.takeRequest()
        assertEquals("/drive/v3/about", request.requestUrl!!.encodedPath)
        assertEquals("user(emailAddress)", request.requestUrl!!.queryParameter("fields"))
    }

    @Test fun `findByName searches one parent by exact name`() = runBlocking {
        server.enqueue(json("""{"files":[{"id":"x","name":"it's.fhsync","parents":["p"]}]}"""))

        val found = client().findByName("it's.fhsync", "p")

        assertEquals("x", found!!.id)
        assertEquals(
            "name = 'it\\'s.fhsync' and 'p' in parents and trashed = false",
            server.takeRequest().requestUrl!!.queryParameter("q"),
        )
    }

    @Test fun `uploadBytes posts a multipart body with metadata and the raw bytes`() = runBlocking {
        server.enqueue(json("""{"id":"new1","name":"n.fhsync","parents":["p"]}"""))
        val payload = byteArrayOf(1, 2, 3, 4, 5)

        val file = client().uploadBytes(payload, "application/octet-stream", "n.fhsync", "p")

        assertEquals("new1", file.id)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/upload/drive/v3/files", request.requestUrl!!.encodedPath)
        val body = request.body.readByteArray()
        assertTrue(String(body, Charsets.ISO_8859_1).contains("\"name\":\"n.fhsync\""))
        assertTrue(body.indexOfSubArray(payload) >= 0)
    }

    @Test fun `401 maps to AuthorizationRequired`() = runBlocking {
        server.enqueue(json("""{"error":{"code":401,"message":"Invalid Credentials"}}""", 401))

        assertFails<DriveFailure.AuthorizationRequired> { client().aboutUserEmail() }
        Unit
    }

    @Test fun `403 rateLimitExceeded is a retryable rate limit not an authorization failure`() = runBlocking {
        server.enqueue(json(rateLimitBody("rateLimitExceeded"), 403))
        server.enqueue(json(rateLimitBody("userRateLimitExceeded"), 403))

        val first = assertFails<DriveFailure.RateLimited> { client().listChildren("p") }
        val second = assertFails<DriveFailure.RateLimited> { client().aboutUserEmail() }

        assertEquals(403, first.httpStatus)
        assertEquals(429, first.status)
        assertEquals(403, second.httpStatus)
        // Existing callers (workers) already retry on Api.status == 429.
    }

    @Test fun `429 is a rate limit`() = runBlocking {
        server.enqueue(json("""{"error":{"code":429,"message":"Too many requests"}}""", 429))

        val failure = assertFails<DriveFailure.RateLimited> { client().downloadFile("f") }
        assertEquals(429, failure.httpStatus)
    }

    @Test fun `plain 403 stays AuthorizationRequired as before`() = runBlocking {
        server.enqueue(json("""{"error":{"code":403,"message":"Forbidden","errors":[{"reason":"insufficientFilePermissions"}]}}""", 403))
        server.enqueue(MockResponse().setResponseCode(403).setBody("not json"))

        assertFails<DriveFailure.AuthorizationRequired> { client().listChildren("p") }
        assertFails<DriveFailure.AuthorizationRequired> { client().downloadFile("f") }
        Unit
    }

    @Test fun `other errors stay Api with the status`() = runBlocking {
        server.enqueue(json("""{"error":{"code":404,"message":"File not found: f."}}""", 404))
        server.enqueue(MockResponse().setResponseCode(503))

        val notFound = assertFails<DriveFailure.Api> { client().downloadFile("f") }
        val unavailable = assertFails<DriveFailure.Api> { client().aboutUserEmail() }

        assertEquals(404, notFound.status)
        assertTrue(notFound.message!!.contains("File not found"))
        assertEquals(503, unavailable.status)
    }

    @Test fun `updateFileBytes patches the media endpoint and maps rate limits`() = runBlocking {
        server.enqueue(json("""{"id":"f"}"""))
        server.enqueue(json(rateLimitBody("rateLimitExceeded"), 403))

        client().updateFileBytes("f", byteArrayOf(9, 9), "application/json")
        val request = server.takeRequest()
        assertEquals("PATCH", request.method)
        assertEquals("/upload/drive/v3/files/f", request.requestUrl!!.encodedPath)
        assertEquals("media", request.requestUrl!!.queryParameter("uploadType"))
        assertFails<DriveFailure.RateLimited> { client().updateFileBytes("f", byteArrayOf(1), "application/json") }
        Unit
    }

    private fun ByteArray.indexOfSubArray(needle: ByteArray): Int {
        outer@ for (i in 0..size - needle.size) {
            for (j in needle.indices) if (this[i + j] != needle[j]) continue@outer
            return i
        }
        return -1
    }
}
