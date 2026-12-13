package com.familyhealth.app.integration.documents

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentStatus
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.integration.drive.DriveRestClient
import java.io.File
import java.net.SocketTimeoutException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DocumentFetcherTest {
    @get:Rule val temp = TemporaryFolder()
    private lateinit var server: MockWebServer
    private lateinit var filesRoot: File
    private val paths = RecordingPaths()

    private class RecordingPaths : DocumentLocalPathStore {
        val original = mutableListOf<Pair<String, String>>()
        val searchable = mutableListOf<Pair<String, String>>()
        override suspend fun recordOriginalPath(documentId: String, path: String) { original += documentId to path }
        override suspend fun recordSearchablePdfPath(documentId: String, path: String) { searchable += documentId to path }
    }

    @Before fun setUp() {
        server = MockWebServer()
        server.start()
        filesRoot = temp.newFolder("files")
    }

    @After fun tearDown() {
        runCatching { server.shutdown() }
    }

    private fun fetcher() = DocumentFetcher(
        filesRoot,
        DriveRestClient(tokenProvider = { "test-token" }, baseUrl = server.url("/").toString()),
        paths,
    )

    private val pdfBytes = "%PDF-1.7\nsample body for a test document\n%%EOF".toByteArray()
    private val photoBytes = ByteArray(64) { (it * 3 + 1).toByte() }

    private fun hash(bytes: ByteArray) = DocumentFetcher.sha256(bytes)

    private fun document(
        id: String = "doc-1",
        bytes: ByteArray = photoBytes,
        mime: String = "image/jpeg",
        originalPath: String = "/data/user/0/example/files/documents/doc-1/original.jpg",
        driveFileId: String? = "drive-1",
        searchablePdfPath: String? = null,
    ) = HealthDocument(
        id = id,
        personId = "person-1",
        type = DocumentType.OTHER,
        title = "Sample",
        documentDate = "2026-01-01",
        source = DocumentSource.FILE_PICKER,
        isBackfill = false,
        status = DocumentStatus.CONFIRMED,
        contentHash = hash(bytes),
        pageCount = 1,
        originalMimeType = mime,
        originalLocalPath = originalPath,
        searchablePdfPath = searchablePdfPath,
        driveFileId = driveFileId,
        audit = AuditStamp(1L, 1L, "other-phone"),
    )

    private fun documentFiles() = File(filesRoot, "documents").walkTopDown().filter { it.isFile }.toList()

    @Test fun `a file that is already on this phone is returned without any download`() = runBlocking {
        val existing = temp.newFile("original.jpg").apply { writeBytes(photoBytes) }

        val result = fetcher().ensureLocalOriginal(document(originalPath = existing.absolutePath))

        assertEquals(OriginalAvailability.Ready(existing, "image/jpeg", true), result)
        assertEquals(0, server.requestCount)
    }

    @Test fun `a path that came from another phone does not count as local`() = runBlocking {
        server.enqueue(MockResponse().setBody(okio.Buffer().write(photoBytes)))
        val remotePath = File(temp.root, "no-such-file.jpg").absolutePath

        val result = fetcher().ensureLocalOriginal(document(originalPath = remotePath))

        assertTrue(result is OriginalAvailability.Ready)
        assertEquals(1, server.requestCount)
    }

    @Test fun `a file at this phone's own location is found without a download`() = runBlocking {
        val own = File(filesRoot, "documents/doc-1/original.jpg").apply { parentFile!!.mkdirs(); writeBytes(photoBytes) }

        val result = fetcher().ensureLocalOriginal(document(originalPath = "/another/phone/path/original.jpg"))

        assertEquals(OriginalAvailability.Ready(own, "image/jpeg", true), result)
        assertEquals(0, server.requestCount)
    }

    @Test fun `a download whose hash matches is stored atomically and its path recorded`() = runBlocking {
        server.enqueue(MockResponse().setBody(okio.Buffer().write(photoBytes)))
        val document = document(originalPath = "/another/phone/path/original.jpg")

        val result = fetcher().ensureLocalOriginal(document) as OriginalAvailability.Ready

        val expected = File(filesRoot, "documents/doc-1/original.jpg")
        assertEquals(expected, result.file)
        assertTrue(result.isOriginal)
        assertEquals("image/jpeg", result.mimeType)
        assertArrayEquals(photoBytes, expected.readBytes())
        assertEquals(listOf(expected), documentFiles())
        assertEquals(listOf("doc-1" to expected.absolutePath), paths.original)
        val request = server.takeRequest()
        assertEquals("media", request.requestUrl!!.queryParameter("alt"))
        assertTrue(request.requestUrl!!.encodedPath.endsWith("/drive/v3/files/drive-1"))
    }

    @Test fun `no path is recorded when the document already names this phone's location`() = runBlocking {
        server.enqueue(MockResponse().setBody(okio.Buffer().write(photoBytes)))
        val own = File(filesRoot, "documents/doc-1/original.jpg")

        fetcher().ensureLocalOriginal(document(originalPath = own.absolutePath))

        assertTrue(own.isFile)
        assertTrue(paths.original.isEmpty())
    }

    @Test fun `the hash check is case-insensitive`() = runBlocking {
        server.enqueue(MockResponse().setBody(okio.Buffer().write(photoBytes)))
        val upper = document().copy(contentHash = hash(photoBytes).uppercase())

        assertTrue(fetcher().ensureLocalOriginal(upper) is OriginalAvailability.Ready)
    }

    @Test fun `a hash mismatch fails and leaves no file behind`() = runBlocking {
        server.enqueue(MockResponse().setBody(okio.Buffer().write(ByteArray(64) { 9 })))

        val result = fetcher().ensureLocalOriginal(document())

        assertEquals(OriginalAvailability.Failed(FetchFailure.Unverified), result)
        assertTrue(documentFiles().isEmpty())
        assertTrue(paths.original.isEmpty())
        assertFalse(File(filesRoot, "documents/doc-1/original.jpg").exists())
    }

    @Test fun `an empty download fails as unverified`() = runBlocking {
        server.enqueue(MockResponse().setBody(""))

        assertEquals(OriginalAvailability.Failed(FetchFailure.Unverified), fetcher().ensureLocalOriginal(document()))
        assertTrue(documentFiles().isEmpty())
    }

    @Test fun `a document without a drive file id waits for the other phone`() = runBlocking {
        assertEquals(OriginalAvailability.WaitingForOtherPhone, fetcher().ensureLocalOriginal(document(driveFileId = null)))
        assertEquals(OriginalAvailability.WaitingForOtherPhone, fetcher().ensureLocalOriginal(document(driveFileId = " ")))
        assertEquals(0, server.requestCount)
        assertTrue(documentFiles().isEmpty())
    }

    @Test fun `an uploaded searchable pdf is kept apart from the original and recorded`() = runBlocking {
        server.enqueue(MockResponse().setBody(okio.Buffer().write(pdfBytes)))
        // The photo's hash is in contentHash, but the other phone uploaded its searchable PDF instead.
        val document = document(bytes = photoBytes, searchablePdfPath = "/another/phone/path/searchable.pdf")

        val result = fetcher().ensureLocalOriginal(document) as OriginalAvailability.Ready

        val expected = File(filesRoot, "documents/doc-1/searchable.pdf")
        assertEquals(OriginalAvailability.Ready(expected, "application/pdf", false), result)
        assertArrayEquals(pdfBytes, expected.readBytes())
        assertFalse(File(filesRoot, "documents/doc-1/original.jpg").exists())
        assertEquals(listOf("doc-1" to expected.absolutePath), paths.searchable)
        assertTrue(paths.original.isEmpty())
    }

    @Test fun `a searchable pdf copy is found again without a second download`() = runBlocking {
        server.enqueue(MockResponse().setBody(okio.Buffer().write(pdfBytes)))
        val document = document(searchablePdfPath = "/another/phone/path/searchable.pdf")
        val subject = fetcher()

        subject.ensureLocalOriginal(document)
        val second = subject.ensureLocalOriginal(document)

        assertTrue(second is OriginalAvailability.Ready && !second.isOriginal)
        assertEquals(1, server.requestCount)
    }

    @Test fun `bytes that are not a pdf are not accepted in place of the original`() = runBlocking {
        server.enqueue(MockResponse().setBody(okio.Buffer().write(ByteArray(64) { 7 })))
        val document = document(searchablePdfPath = "/another/phone/path/searchable.pdf")

        assertEquals(OriginalAvailability.Failed(FetchFailure.Unverified), fetcher().ensureLocalOriginal(document))
        assertTrue(documentFiles().isEmpty())
    }

    @Test fun `a pdf is not accepted for a document that never had a searchable pdf`() = runBlocking {
        server.enqueue(MockResponse().setBody(okio.Buffer().write(pdfBytes)))

        assertEquals(OriginalAvailability.Failed(FetchFailure.Unverified), fetcher().ensureLocalOriginal(document()))
        assertTrue(documentFiles().isEmpty())
    }

    @Test fun `a pdf original is stored with the pdf extension`() = runBlocking {
        server.enqueue(MockResponse().setBody(okio.Buffer().write(pdfBytes)))

        val result = fetcher().ensureLocalOriginal(
            document(bytes = pdfBytes, mime = "application/pdf", originalPath = "/another/phone/path/original.pdf"),
        ) as OriginalAvailability.Ready

        assertEquals(File(filesRoot, "documents/doc-1/original.pdf"), result.file)
        assertEquals("application/pdf", result.mimeType)
    }

    @Test fun `drive failures map to plain reasons and keep nothing`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("{}"))
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":{"message":"File not found"}}"""))
        server.enqueue(MockResponse().setResponseCode(429).setBody("{}"))
        val subject = fetcher()

        assertEquals(OriginalAvailability.Failed(FetchFailure.NeedsDriveSignIn), subject.ensureLocalOriginal(document()))
        assertEquals(OriginalAvailability.Failed(FetchFailure.DriveError), subject.ensureLocalOriginal(document()))
        assertEquals(OriginalAvailability.Failed(FetchFailure.DriveError), subject.ensureLocalOriginal(document()))
        assertTrue(documentFiles().isEmpty())
    }

    @Test fun `an unreachable drive is a network failure`() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))

        assertEquals(OriginalAvailability.Failed(FetchFailure.Network), fetcher().ensureLocalOriginal(document()))
        assertTrue(documentFiles().isEmpty())
    }

    @Test fun `a downloader that throws something unexpected is a network failure`() = runBlocking {
        val subject = DocumentFetcher(filesRoot, DriveFileDownloader { throw SocketTimeoutException("slow") })

        assertEquals(OriginalAvailability.Failed(FetchFailure.Network), subject.ensureLocalOriginal(document()))
    }

    @Test fun `a document id that could escape the documents folder is refused before any download`() = runBlocking {
        val result = fetcher().ensureLocalOriginal(document(id = "../../escape"))

        assertEquals(OriginalAvailability.Failed(FetchFailure.Storage), result)
        assertEquals(0, server.requestCount)
        assertNull(File(filesRoot, "escape").takeIf { it.exists() })
    }

    @Test fun `two opens of the same document download it once`() = runBlocking {
        server.enqueue(MockResponse().setBody(okio.Buffer().write(photoBytes)))
        val subject = fetcher()
        val document = document()

        val results = (1..3).map { async { subject.ensureLocalOriginal(document) } }.awaitAll()

        assertTrue(results.all { it is OriginalAvailability.Ready })
        assertEquals(1, server.requestCount)
    }

    @Test fun `localFile never touches the network`() {
        assertNull(fetcher().localFile(document()))
        assertEquals(0, server.requestCount)
    }
}
