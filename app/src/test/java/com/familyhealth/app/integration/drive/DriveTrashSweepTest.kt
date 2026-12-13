package com.familyhealth.app.integration.drive

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentStatus
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.DriveState
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.repository.IntegrationRepository
import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The deleted-document sweep against an in-memory Drive behind a MockWebServer, and a fake repository (no Room). */
class DriveTrashSweepTest {
    private lateinit var server: MockWebServer
    private val drive = FakeDrive()
    private val rows = mutableListOf<HealthDocument>()
    private val writes = mutableListOf<HealthDocument>()

    @Before fun setUp() {
        server = MockWebServer()
        server.dispatcher = drive
        server.start()
        drive.files["root"] = FakeFile("root", "Family Health", emptyList())
    }

    @After fun tearDown() {
        runCatching { server.shutdown() }
    }

    private val repository: IntegrationRepository = Proxy.newProxyInstance(
        IntegrationRepository::class.java.classLoader,
        arrayOf(IntegrationRepository::class.java),
    ) { _, method, args ->
        when (method.name) {
            // Mirrors the DAO: deleted rows whose path is not under _Trash.
            "deletedDocumentsAwaitingDriveTrash" -> rows.filter {
                it.audit.deletedAt != null && it.drivePath?.startsWith(TRASH_PATH) != true
            }
            "updateDriveState" -> {
                val id = args[0] as String
                val index = rows.indexOfFirst { it.id == id }
                rows[index] = rows[index].copy(driveFileId = args[1] as String?, drivePath = args[2] as String?, driveState = args[3] as DriveState)
                writes += rows[index]
                Unit
            }
            else -> error("Unexpected repository call ${method.name}")
        }
    } as IntegrationRepository

    private fun service() = DriveDocumentService(
        DriveRestClient(tokenProvider = { "token" }, baseUrl = server.url("/").toString()),
        repository,
        "root",
    )

    private fun document(
        id: String,
        deleted: Boolean = true,
        fileId: String? = null,
        path: String? = null,
        state: DriveState = DriveState.PENDING,
    ) = HealthDocument(
        id = id, personId = "p1", type = DocumentType.LAB_REPORT, title = "Report", documentDate = "2026-10-01",
        source = DocumentSource.FILE_PICKER, isBackfill = false, status = DocumentStatus.CONFIRMED, contentHash = "h-$id",
        pageCount = 1, originalMimeType = "application/pdf", originalLocalPath = "/none/$id.pdf",
        driveFileId = fileId, drivePath = path, driveState = state,
        audit = AuditStamp(1, 2, "device", deletedAt = if (deleted) 3L else null),
    )

    private fun uploaded(id: String, fileId: String, parent: String = "category", name: String = "2026-10-01 Report.pdf"): HealthDocument {
        drive.files[fileId] = FakeFile(fileId, name, listOf(parent), appProperties = mapOf("documentId" to id))
        return document(id, fileId = fileId, path = "Family Health/Person/2026/Labs/$name", state = DriveState.FILED)
    }

    private fun trashFolderId(): String? = drive.files.values.firstOrNull { it.name == "_Trash" && it.folder }?.id

    @Test fun `a deleted uploaded document is moved into _Trash and its path recorded`() = runBlocking {
        rows += uploaded("d1", "f1")

        val sweep = service().trashDeletedDocuments(ownsLocalFile = { true })

        val trash = checkNotNull(trashFolderId())
        assertEquals(listOf("root"), drive.files.getValue(trash).parents)
        assertEquals(listOf(trash), drive.files.getValue("f1").parents)
        assertEquals("2026-10-01 Report.pdf", drive.files.getValue("f1").name)
        assertEquals(TrashSweep(moved = 1, markedWithoutMove = 0, skipped = 0), sweep)
        val row = rows.single()
        assertEquals("f1", row.driveFileId)
        assertEquals("Family Health/_Trash/2026-10-01 Report.pdf", row.drivePath)
        assertEquals(DriveState.FILED, row.driveState)
        assertTrue(row.audit.deletedAt != null)
        // A move (addParents/removeParents), never Drive's own trash flag.
        val patches = drive.requests.filter { it.startsWith("PATCH") }
        assertEquals(1, patches.size)
        assertTrue(patches.single().contains("addParents=$trash") && patches.single().contains("removeParents=category"))
    }

    @Test fun `the second sweep does nothing`() = runBlocking {
        rows += uploaded("d1", "f1")
        service().trashDeletedDocuments(ownsLocalFile = { true })
        val callsAfterFirst = drive.requests.size
        val writesAfterFirst = writes.size

        val sweep = service().trashDeletedDocuments(ownsLocalFile = { true })

        assertEquals(TrashSweep(0, 0, 0), sweep)
        assertEquals(callsAfterFirst, drive.requests.size)
        assertEquals(writesAfterFirst, writes.size)
    }

    @Test fun `a file already in _Trash is only recorded`() = runBlocking {
        drive.files["trash"] = FakeFile("trash", "_Trash", listOf("root"), folder = true)
        rows += uploaded("d1", "f1", parent = "trash")

        val sweep = service().trashDeletedDocuments(ownsLocalFile = { true })

        assertEquals(TrashSweep(moved = 0, markedWithoutMove = 0, skipped = 0), sweep)
        assertFalse(drive.requests.any { it.startsWith("PATCH") })
        assertEquals("Family Health/_Trash/2026-10-01 Report.pdf", rows.single().drivePath)
    }

    @Test fun `a 404 for the file id counts as done and keeps the id`() = runBlocking {
        rows += document("d1", fileId = "gone", path = "Family Health/Inbox/x.pdf", state = DriveState.INBOX)

        val sweep = service().trashDeletedDocuments(ownsLocalFile = { true })

        assertEquals(TrashSweep(moved = 0, markedWithoutMove = 1, skipped = 0), sweep)
        val row = rows.single()
        assertEquals("gone", row.driveFileId)
        assertEquals("Family Health/_Trash/", row.drivePath)
        assertEquals(DriveState.INBOX, row.driveState)
        assertEquals(0, service().trashDeletedDocuments(ownsLocalFile = { true }).markedWithoutMove)
    }

    @Test fun `without a file id the file is found by its documentId property and moved`() = runBlocking {
        drive.files["late"] = FakeFile("late", "d1.pdf", listOf("inbox"), appProperties = mapOf("documentId" to "d1"))
        rows += document("d1", fileId = null, path = null, state = DriveState.INBOX)

        val sweep = service().trashDeletedDocuments(ownsLocalFile = { true })

        assertEquals(1, sweep.moved)
        assertEquals(listOf(checkNotNull(trashFolderId())), drive.files.getValue("late").parents)
        val row = rows.single()
        assertEquals("late", row.driveFileId)
        assertEquals("Family Health/_Trash/d1.pdf", row.drivePath)
    }

    @Test fun `a never uploaded deleted document is marked done without any Drive call`() = runBlocking {
        rows += document("d1")

        val sweep = service().trashDeletedDocuments(ownsLocalFile = { true })

        assertEquals(TrashSweep(moved = 0, markedWithoutMove = 1, skipped = 0), sweep)
        assertTrue(drive.requests.isEmpty())
        val row = rows.single()
        assertEquals(null, row.driveFileId)
        assertEquals("Family Health/_Trash/", row.drivePath)
        assertEquals(DriveState.PENDING, row.driveState)
        assertTrue(row.audit.deletedAt != null)
        assertTrue(drive.files.values.none { it.id != "root" })
    }

    @Test fun `a never uploaded document is left alone on the phone that does not own its file`() = runBlocking {
        rows += document("d1")

        val sweep = service().trashDeletedDocuments(ownsLocalFile = { false })

        assertEquals(TrashSweep(moved = 0, markedWithoutMove = 0, skipped = 1), sweep)
        assertTrue(drive.requests.isEmpty())
        assertTrue(writes.isEmpty())
    }

    @Test fun `a live document is never touched`() = runBlocking {
        rows += uploaded("live", "f-live").let { it.copy(audit = it.audit.copy(deletedAt = null)) }

        val sweep = service().trashDeletedDocuments(ownsLocalFile = { true })

        assertEquals(TrashSweep(0, 0, 0), sweep)
        assertTrue(drive.requests.isEmpty())
        assertTrue(writes.isEmpty())
        assertEquals(listOf("category"), drive.files.getValue("f-live").parents)
    }

    @Test fun `one refused file does not stop the others, a server error does`() = runBlocking {
        rows += uploaded("d1", "f1")
        rows += uploaded("d2", "f2")
        drive.forbidden += "f1"

        val sweep = service().trashDeletedDocuments(ownsLocalFile = { true })

        assertEquals(1, sweep.moved)
        assertEquals(1, sweep.skipped)
        assertEquals("Family Health/_Trash/2026-10-01 Report.pdf", rows.first { it.id == "d2" }.drivePath)

        drive.forbidden.clear()
        drive.serverError += "f1"
        val failure = runCatching { service().trashDeletedDocuments(ownsLocalFile = { true }) }.exceptionOrNull()
        assertTrue(failure is DriveFailure.Api && failure.status == 503)
    }

    private data class FakeFile(
        val id: String,
        val name: String,
        val parents: List<String>,
        val folder: Boolean = false,
        val appProperties: Map<String, String> = emptyMap(),
    )

    /** Just enough of Drive v3 for the calls the sweep makes. Every request is recorded as "METHOD /path?query". */
    private class FakeDrive : Dispatcher() {
        val files = linkedMapOf<String, FakeFile>()
        val requests = mutableListOf<String>()
        val forbidden = mutableSetOf<String>()
        val serverError = mutableSetOf<String>()
        private var nextId = 0

        override fun dispatch(request: RecordedRequest): MockResponse = synchronized(this) {
            val url = request.requestUrl!!
            requests += "${request.method} ${url.encodedPath}?${url.encodedQuery.orEmpty()}"
            val path = url.encodedPath.removePrefix("/drive/v3/files").removePrefix("/")
            when {
                request.method == "GET" && path.isEmpty() -> list(url.queryParameter("q").orEmpty())
                request.method == "GET" -> files[path]?.let { json(it.toJson()) } ?: json("""{"error":{"code":404,"message":"File not found"}}""", 404)
                request.method == "POST" && path.isEmpty() -> create(request.body.readUtf8())
                request.method == "PATCH" -> move(path, url.queryParameter("addParents"), url.queryParameter("removeParents"))
                else -> MockResponse().setResponseCode(500)
            }
        }

        private fun list(query: String): MockResponse {
            val property = Regex("""value='([^']*)'""").find(query)?.groupValues?.get(1)
            val name = Regex("""^name = '([^']*)'""").find(query)?.groupValues?.get(1)
            val found = when {
                query.startsWith("appProperties") -> files.values.filter { it.appProperties["documentId"] == property }
                name != null -> files.values.filter { it.name == name && it.folder }
                else -> emptyList()
            }
            return json(buildJsonObject { put("files", JsonArray(found.map { it.toJsonObject() })) }.toString())
        }

        private fun create(body: String): MockResponse {
            val metadata = kotlinx.serialization.json.Json.parseToJsonElement(body) as JsonObject
            val id = "folder-${++nextId}"
            val parents = (metadata["parents"] as JsonArray).map { (it as JsonPrimitive).content }
            files[id] = FakeFile(id, (metadata["name"] as JsonPrimitive).content, parents, folder = true)
            return json("""{"id":"$id"}""")
        }

        private fun move(id: String, add: String?, remove: String?): MockResponse {
            if (id in forbidden) return json("""{"error":{"code":400,"message":"cannot move"}}""", 400)
            if (id in serverError) return json("""{"error":{"code":503,"message":"backend"}}""", 503)
            val file = files[id] ?: return json("""{"error":{"code":404,"message":"File not found"}}""", 404)
            val removed = remove.orEmpty().split(",").filter { it.isNotEmpty() }.toSet()
            val updated = file.copy(parents = file.parents.filterNot { it in removed } + listOfNotNull(add))
            files[id] = updated
            return json(updated.toJson())
        }

        private fun FakeFile.toJsonObject() = buildJsonObject {
            put("id", id)
            put("name", name)
            put("parents", JsonArray(parents.map(::JsonPrimitive)))
        }

        private fun FakeFile.toJson() = toJsonObject().toString()

        private fun json(body: String, code: Int = 200) =
            MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)
    }
}
