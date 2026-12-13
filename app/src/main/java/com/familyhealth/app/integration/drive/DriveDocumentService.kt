package com.familyhealth.app.integration.drive

import com.familyhealth.app.domain.logic.DriveUploadGuard
import com.familyhealth.app.domain.model.DriveState
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.repository.IntegrationRepository
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class DriveDocumentService(
    private val drive: DriveRestClient,
    private val repository: IntegrationRepository,
    val rootFolderId: String,
) {
    /**
     * Makes sure `Family Health/README.txt` exists (spec 6.17), found by its app property so a renamed or moved copy still
     * counts, and never overwritten: an existing one is left exactly as it is. Returns the file id.
     */
    suspend fun ensureReadme(): String {
        drive.findByAppProperty(README_PROPERTY, README_ROOT, rootFolderId)?.let { return it.id }
        return drive.uploadBytes(
            bytes = README_TEXT.toByteArray(Charsets.UTF_8),
            mimeType = "text/plain",
            name = README_NAME,
            parentId = rootFolderId,
            appProperties = mapOf(README_PROPERTY to README_ROOT),
        ).id
    }

    /**
     * [ensureReadme], at most once per install and root folder, and never a reason to fail the caller. [remembered] is the
     * root id the README was last confirmed for; [remember] records it. Any failure (network, authorization, rate limit) is
     * swallowed and nothing is remembered, so the next upload tries again. Cancellation still propagates. Calls are
     * serialised so two uploads starting together cannot both create one.
     */
    suspend fun ensureReadmeOnce(remembered: () -> String?, remember: (String) -> Unit) {
        if (remembered() == rootFolderId) return
        readmeLock.withLock {
            if (remembered() == rootFolderId) return
            try {
                ensureReadme()
                remember(rootFolderId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Best effort: the README is a courtesy, never the document upload.
            }
        }
    }

    suspend fun uploadToInbox(document: HealthDocument): InboxUpload {
        val inboxId = drive.ensureFolder("Inbox", rootFolderId)
        document.driveFileId?.takeIf { document.driveState == DriveState.INBOX }?.let {
            return InboxUpload(it, inboxId)
        }
        drive.findByAppProperty("documentId", document.id, inboxId)?.let { existing ->
            repository.updateDriveState(
                document.id,
                existing.id,
                "Family Health/Inbox/${existing.name}",
                DriveState.INBOX,
            )
            return InboxUpload(existing.id, inboxId)
        }
        // Recovery for a crash after the remote move succeeded but before FILED was committed locally.
        // The app property is stable across rename/move, so never create a duplicate in this case.
        drive.findByAppProperty("documentId", document.id)?.let { existing ->
            repository.updateDriveState(
                document.id,
                existing.id,
                document.drivePath ?: existing.name,
                DriveState.FILED,
            )
            return InboxUpload(existing.id, existing.parents.firstOrNull() ?: inboxId, alreadyFiled = true)
        }
        val source = document.searchablePdfPath?.let(::File)?.takeIf(File::isFile)
            ?: File(document.originalLocalPath)
        val mimeType = if (source.extension.equals("pdf", ignoreCase = true)) "application/pdf" else document.originalMimeType
        val upload = drive.uploadFile(
            file = source,
            mimeType = mimeType,
            name = "${document.id}.${source.extension.ifBlank { "bin" }}",
            parentId = inboxId,
            appProperties = mapOf("documentId" to document.id, "contentHash" to document.contentHash),
        )
        repository.updateDriveState(document.id, upload.id, "Family Health/Inbox/${upload.name}", DriveState.INBOX)
        return InboxUpload(upload.id, inboxId)
    }

    suspend fun fileFromInbox(document: HealthDocument, personName: String, upload: InboxUpload): DriveFile {
        val personFolder = drive.ensureFolder(DrivePath.personFolder(personName), rootFolderId)
        val categoryParent = if (document.type.name == "VACCINE_CARD") {
            drive.ensureFolder(DrivePath.category(document.type), personFolder)
        } else {
            val yearFolder = drive.ensureFolder(document.documentDate.take(4), personFolder)
            drive.ensureFolder(DrivePath.category(document.type), yearFolder)
        }
        val extension = if (document.searchablePdfPath != null) "pdf" else File(document.originalLocalPath).extension
        val fileName = DrivePath.documentFileName(document.documentDate, document.type, document.title, extension)
        val moved = drive.moveAndRename(upload.fileId, upload.inboxFolderId, categoryParent, fileName)
        val path = if (document.type.name == "VACCINE_CARD") {
            "Family Health/${DrivePath.personFolder(personName)}/${DrivePath.category(document.type)}/$fileName"
        } else {
            "Family Health/${DrivePath.personFolder(personName)}/${document.documentDate.take(4)}/${DrivePath.category(document.type)}/$fileName"
        }
        repository.updateDriveState(document.id, moved.id, path, DriveState.FILED)
        return moved
    }

    /**
     * Files the Drive copy of every deleted document under `Family Health/_Trash/` (spec 6.2 R8: recoverable, never a hard
     * delete and never Drive's own trash). Convergent: either phone may run it, a document already under `_Trash` is not in
     * the repository's list, and a file already in `_Trash` is only recorded. A failure (network, auth, rate limit) stops the
     * sweep and propagates so the worker retries; documents already done stay done.
     *
     * [ownsLocalFile] says whether this phone captured the document. A deleted document with no Drive file recorded is
     * marked done only by the phone that owns its file: that phone is the only one that could have uploaded it, while the
     * other phone may simply not have received the file id yet and must not overwrite it with an empty marker.
     */
    suspend fun trashDeletedDocuments(
        ownsLocalFile: (HealthDocument) -> Boolean = DriveUploadGuard::canUpload,
    ): TrashSweep {
        val candidates = repository.deletedDocumentsAwaitingDriveTrash()
        var moved = 0
        var marked = 0
        var skipped = 0
        var trashId: String? = null
        for (document in candidates) {
            val neverUploaded = document.driveFileId == null && document.driveState == DriveState.PENDING && document.drivePath == null
            if (neverUploaded) {
                if (!ownsLocalFile(document)) {
                    skipped++
                    continue
                }
                markTrashed(document, null, null)
                marked++
                continue
            }
            try {
                // A recorded id is authoritative (a 404 means gone). Without one, the upload may have raced the delete:
                // the app property written at upload time finds the file.
                val file = if (document.driveFileId != null) {
                    drive.getFile(document.driveFileId)
                } else {
                    drive.findByAppProperty("documentId", document.id)
                }
                if (file == null) {
                    // Gone from Drive (or already in Drive's own trash): nothing to move, stop retrying it.
                    markTrashed(document, document.driveFileId, null)
                    marked++
                    continue
                }
                val trash = trashId ?: drive.ensureFolder(TRASH_FOLDER, rootFolderId).also { trashId = it }
                val inTrash = if (trash in file.parents) {
                    file
                } else {
                    drive.moveToFolder(file.id, file.parents, trash).also { moved++ }
                }
                markTrashed(document, file.id, inTrash.name.ifBlank { file.name })
            } catch (failure: DriveFailure.Api) {
                // Rate limits and server errors retry the whole sweep; any other refusal of this one file must not block the rest.
                if (failure.status == 429 || failure.status in 500..599) throw failure
                skipped++
            }
        }
        return TrashSweep(moved = moved, markedWithoutMove = marked, skipped = skipped)
    }

    /** Records where the file is. Keeps the existing id (null would erase it) and the existing state. */
    private suspend fun markTrashed(document: HealthDocument, fileId: String?, fileName: String?) {
        repository.updateDriveState(document.id, fileId, TRASH_PATH + fileName.orEmpty(), document.driveState)
    }

    suspend fun uploadVisitSummary(
        file: File,
        personName: String,
        appointmentDate: String,
        doctorName: String?,
        exportKey: String,
    ): String {
        require(file.isFile && file.length() > 0L)
        val personFolder = drive.ensureFolder(DrivePath.personFolder(personName), rootFolderId)
        val yearFolder = drive.ensureFolder(appointmentDate.take(4).ifBlank { "0000" }, personFolder)
        val summariesFolder = drive.ensureFolder("Summaries", yearFolder)
        drive.findByAppProperty("visitSummaryExport", exportKey, summariesFolder)?.let { existing ->
            return "Family Health/${DrivePath.personFolder(personName)}/${appointmentDate.take(4)}/Summaries/${existing.name}"
        }
        val fileName = DrivePath.visitSummaryFileName(appointmentDate, doctorName)
        val uploaded = drive.uploadFile(
            file = file,
            mimeType = "application/pdf",
            name = fileName,
            parentId = summariesFolder,
            appProperties = mapOf("visitSummaryExport" to exportKey),
        )
        return "Family Health/${DrivePath.personFolder(personName)}/${appointmentDate.take(4)}/Summaries/${uploaded.name}"
    }

    suspend fun uploadFullExportDirectory(exportDir: File, exportDate: String, exportKey: String): String {
        require(exportDir.isDirectory) { "Export directory is missing" }
        val exportsRoot = drive.ensureFolder("_Exports", rootFolderId)
        val dateFolder = drive.ensureFolder(exportDate, exportsRoot)
        uploadTree(exportDir, dateFolder, exportKey, "")
        return "Family Health/_Exports/$exportDate"
    }

    suspend fun uploadPersonCsv(personName: String, fileName: String, csvContent: String): String {
        require(fileName.endsWith(".csv")) { "Person CSV name must end with .csv" }
        require(csvContent.isNotBlank()) { "CSV content is empty" }
        val personFolder = drive.ensureFolder(DrivePath.personFolder(personName), rootFolderId)
        val temp = File.createTempFile("person-csv", ".csv")
        try {
            temp.writeText(csvContent)
            val existing = drive.findByAppProperty("personCsv", fileName, personFolder)
            if (existing != null) {
                drive.updateFileContent(existing.id, temp, "text/csv")
            } else {
                drive.uploadFile(
                    file = temp,
                    mimeType = "text/csv",
                    name = fileName,
                    parentId = personFolder,
                    appProperties = mapOf("personCsv" to fileName),
                )
            }
            return "Family Health/${DrivePath.personFolder(personName)}/$fileName"
        } finally {
            temp.delete()
        }
    }

    private suspend fun uploadTree(source: File, parentId: String, exportKey: String, relativePrefix: String) {
        source.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))?.forEach { entry ->
            val relative = if (relativePrefix.isEmpty()) entry.name else "$relativePrefix/${entry.name}"
            if (entry.isDirectory) {
                val folderId = drive.ensureFolder(entry.name, parentId)
                uploadTree(entry, folderId, exportKey, relative)
            } else {
                val propertyValue = "$exportKey:$relative"
                drive.findByAppProperty("fullExportFile", propertyValue, parentId)?.let { return@forEach }
                val mimeType = when (entry.extension.lowercase()) {
                    "json" -> "application/json"
                    "csv" -> "text/csv"
                    "txt" -> "text/plain"
                    "pdf" -> "application/pdf"
                    "jpg", "jpeg" -> "image/jpeg"
                    "png" -> "image/png"
                    else -> "application/octet-stream"
                }
                drive.uploadFile(
                    file = entry,
                    mimeType = mimeType,
                    name = entry.name,
                    parentId = parentId,
                    appProperties = mapOf("fullExportFile" to propertyValue, "fullExportKey" to exportKey),
                )
            }
        }
    }
}

const val README_NAME = "README.txt"
const val README_PROPERTY = "readme"
const val README_ROOT = "root"
private val readmeLock = Mutex()

/** Plain English for whoever opens the Drive folder: what is in it and what is safe to touch. */
val README_TEXT: String = """
Family Health

This folder is made and kept up to date by the Family Health app on your family's phones. It holds the documents you captured (lab reports, prescriptions, visit sheets and so on) as files you can read from any computer.

How it is organised

  Inbox            New captures wait here until they are confirmed in the app, then move to their place below.
  <Person>/<Year>/<Category>
                   Each person has a folder, then one folder per year, then one per kind of document
                   (Lab Reports, Prescriptions, Visit Sheets, Imaging, Bills and so on).
                   Files are named like 2026-09-10_Lab-Report_Thyrocare_CRP-ESR-CBC.pdf.
  <Person>/Vaccination
                   Vaccination cards are kept together, without a year folder.
  _Exports         Full exports of the family's records, made when you ask for one in the app.
  _Trash           Documents you deleted in the app are moved here, not erased.
  _Sync            Encrypted data the phones use to stay in step with each other. Do not open, edit, move, rename
                   or delete anything in this folder: the phones would stop agreeing with each other.

What is safe

  Opening, downloading, copying and sharing the document files is safe.
  Renaming or moving a single document file is tolerated: the app finds each file by an id of its own, not by its name or place.
  If in doubt, leave files where the app put them.
  Please do not rename the folders. The app files new documents by folder name, so a renamed folder is simply made again beside it.
  To delete a document, delete it in the app.

The app writes this file once and never changes it. You can edit or delete it freely.
""".trimIndent() + "\n"

const val TRASH_FOLDER = "_Trash"
const val TRASH_PATH = "Family Health/_Trash/"

data class TrashSweep(val moved: Int, val markedWithoutMove: Int, val skipped: Int)

data class InboxUpload(
    val fileId: String,
    val inboxFolderId: String,
    val alreadyFiled: Boolean = false,
)
