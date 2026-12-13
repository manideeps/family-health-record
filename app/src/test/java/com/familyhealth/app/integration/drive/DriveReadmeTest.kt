package com.familyhealth.app.integration.drive

import com.familyhealth.app.domain.repository.IntegrationRepository
import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The Drive root README: created once, never overwritten, and never a reason for the caller to fail. */
class DriveReadmeTest {
    private lateinit var server: MockWebServer
    private val searches = mutableListOf<String>()
    private val uploads = mutableListOf<String>()
    private var existing: String? = null
    private var failWith: Int? = null

    private val dispatcher = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse = synchronized(this) {
            val url = request.requestUrl!!
            val failure = failWith
            when {
                failure != null -> json("""{"error":{"code":$failure,"message":"backend"}}""", failure)
                request.method == "GET" -> {
                    searches += url.queryParameter("q").orEmpty()
                    val files = existing?.let { """{"files":[{"id":"$it","name":"README.txt","parents":["root"]}]}""" } ?: """{"files":[]}"""
                    json(files)
                }
                request.method == "POST" && url.encodedPath.startsWith("/upload/") -> {
                    uploads += request.body.readUtf8()
                    json("""{"id":"readme-new","name":"README.txt","parents":["root"]}""")
                }
                else -> MockResponse().setResponseCode(500)
            }
        }
    }

    @Before fun setUp() {
        server = MockWebServer()
        server.dispatcher = dispatcher
        server.start()
    }

    @After fun tearDown() {
        runCatching { server.shutdown() }
    }

    private val repository: IntegrationRepository = Proxy.newProxyInstance(
        IntegrationRepository::class.java.classLoader,
        arrayOf(IntegrationRepository::class.java),
    ) { _, method, _ -> error("Unexpected repository call ${method.name}") } as IntegrationRepository

    private fun service(root: String = "root") = DriveDocumentService(
        DriveRestClient(tokenProvider = { "token" }, baseUrl = server.url("/").toString()),
        repository,
        root,
    )

    @Test fun `a missing README is uploaded once as plain text under the root with its app property`() = runBlocking {
        val id = service().ensureReadme()

        assertEquals("readme-new", id)
        assertEquals(1, uploads.size)
        val body = uploads.single()
        assertTrue(body.contains("\"name\":\"README.txt\""))
        assertTrue(body.contains("\"parents\":[\"root\"]"))
        assertTrue(body.contains("\"appProperties\":{\"readme\":\"root\"}"))
        assertTrue(body.contains("text/plain"))
        assertTrue(body.contains(README_TEXT.lineSequence().first()))
        assertTrue(searches.single().contains("key='readme' and value='root'") && searches.single().contains("'root' in parents"))
    }

    @Test fun `an existing README is never overwritten`() = runBlocking {
        existing = "someone-edited-this"

        val id = service().ensureReadme()

        assertEquals("someone-edited-this", id)
        assertTrue(uploads.isEmpty())
    }

    @Test fun `ensureReadmeOnce costs one search and one upload per install, then nothing`() = runBlocking {
        var remembered: String? = null
        val remember: (String) -> Unit = { remembered = it }

        service("root-a").ensureReadmeOnce({ remembered }, remember)
        service("root-a").ensureReadmeOnce({ remembered }, remember)
        service("root-a").ensureReadmeOnce({ remembered }, remember)

        assertEquals("root-a", remembered)
        assertEquals(1, searches.size)
        assertEquals(1, uploads.size)

        // A different Drive root (disconnect and reconnect) is checked again.
        service("root-b").ensureReadmeOnce({ remembered }, remember)
        assertEquals("root-b", remembered)
        assertEquals(2, uploads.size)
    }

    @Test fun `a failing README never propagates and is remembered as not done`() = runBlocking {
        failWith = 503
        var remembered: String? = null

        service().ensureReadmeOnce({ remembered }, { remembered = it })

        assertNull(remembered)
        assertTrue(uploads.isEmpty())

        // Once Drive recovers the next call completes it.
        failWith = null
        service().ensureReadmeOnce({ remembered }, { remembered = it })
        assertEquals("root", remembered)
        assertEquals(1, uploads.size)
    }

    @Test fun `an authorization failure is also swallowed`() = runBlocking {
        failWith = 401

        service().ensureReadmeOnce({ null }, { error("must not be remembered") })
        Unit
    }

    @Test fun `an existing README found by ensureReadmeOnce is remembered without an upload`() = runBlocking {
        existing = "already-there"
        var remembered: String? = null

        service().ensureReadmeOnce({ remembered }, { remembered = it })

        assertEquals("root", remembered)
        assertTrue(uploads.isEmpty())
    }

    private fun json(body: String, code: Int = 200) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)
}
