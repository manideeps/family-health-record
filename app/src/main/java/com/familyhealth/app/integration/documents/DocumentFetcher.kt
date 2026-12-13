package com.familyhealth.app.integration.documents

import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.integration.drive.DriveFailure
import com.familyhealth.app.integration.drive.DriveRestClient
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What this phone has for a document's file right now. */
sealed interface OriginalAvailability {
    /**
     * A file on this phone that can be shown. [isOriginal] is false when only the searchable PDF the other phone uploaded
     * could be fetched: it shows the same pages, but it is not the byte-exact original.
     */
    data class Ready(val file: File, val mimeType: String, val isOriginal: Boolean) : OriginalAvailability

    /** The other phone has not uploaded the file yet (the document has no Drive file id). Try again after it syncs. */
    data object WaitingForOtherPhone : OriginalAvailability

    data class Failed(val reason: FetchFailure) : OriginalAvailability
}

enum class FetchFailure {
    /** Drive needs the owner to authorize again. */
    NeedsDriveSignIn,

    /** Drive could not be reached. */
    Network,

    /** Drive refused or returned something unusable (not found, rate limited, malformed). */
    DriveError,

    /** The bytes that came back are not the document's file. Nothing is kept. */
    Unverified,

    /** The file could not be written on this phone. */
    Storage,
}

fun interface DriveFileDownloader {
    suspend fun download(fileId: String): ByteArray
}

/** Remembers, on this phone only, where a fetched file now is. It must never write a change-log row. */
interface DocumentLocalPathStore {
    suspend fun recordOriginalPath(documentId: String, path: String)

    suspend fun recordSearchablePdfPath(documentId: String, path: String)
}

/**
 * Gets a document's original onto this phone when another phone captured it (SYNC-PLAN W6).
 *
 * Path strings are identical on every phone, so a path from another phone looks local: a file counts as present only if
 * `File.isFile`. The original is the only file that goes to Drive (page files never do), and a downloaded file is trusted only
 * after its SHA-256 matches `contentHash`, the digest the repository computed over the original bytes at import. When the
 * uploader had a searchable PDF it uploaded that instead (`DriveDocumentService.uploadToInbox`), so its bytes cannot match;
 * such a file is accepted as a viewable copy only if it starts with `%PDF-`, and is kept apart from the original.
 *
 * Files are always written under this phone's own `documents/<id>/`: a path that arrived through sync is never written to.
 */
class DocumentFetcher(
    private val filesRoot: File,
    private val downloader: DriveFileDownloader,
    private val localPaths: DocumentLocalPathStore? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    constructor(filesRoot: File, drive: DriveRestClient, localPaths: DocumentLocalPathStore? = null) :
        this(filesRoot, DriveFileDownloader(drive::downloadFile), localPaths)

    private val mutex = Mutex()

    /** The file for [document] if this phone already has it, without any network. Null when it must be fetched. */
    fun localFile(document: HealthDocument): OriginalAvailability.Ready? {
        File(document.originalLocalPath).takeIf { it.isFile }?.let { return OriginalAvailability.Ready(it, document.originalMimeType, true) }
        val id = safeId(document.id) ?: return null
        originalTarget(id, document.originalMimeType).takeIf { it.isFile }
            ?.let { return OriginalAvailability.Ready(it, document.originalMimeType, true) }
        document.searchablePdfPath?.let(::File)?.takeIf { it.isFile }
            ?.let { return OriginalAvailability.Ready(it, PDF_MIME, false) }
        searchableTarget(id).takeIf { it.isFile }?.let { return OriginalAvailability.Ready(it, PDF_MIME, false) }
        return null
    }

    suspend fun ensureLocalOriginal(document: HealthDocument): OriginalAvailability {
        localFile(document)?.let { return it }
        val fileId = document.driveFileId?.takeIf { it.isNotBlank() } ?: return OriginalAvailability.WaitingForOtherPhone
        val id = safeId(document.id) ?: return OriginalAvailability.Failed(FetchFailure.Storage)
        return mutex.withLock {
            // Another call may have finished the same download while this one waited.
            localFile(document)?.let { return@withLock it }
            val bytes = try {
                downloader.download(fileId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: DriveFailure) {
                return@withLock OriginalAvailability.Failed(failure.toFetchFailure())
            } catch (_: Exception) {
                return@withLock OriginalAvailability.Failed(FetchFailure.Network)
            }
            withContext(ioDispatcher) { store(document, id, bytes) }
        }
    }

    private suspend fun store(document: HealthDocument, id: String, bytes: ByteArray): OriginalAvailability {
        if (bytes.isEmpty()) return OriginalAvailability.Failed(FetchFailure.Unverified)
        val isOriginal = sha256(bytes).equals(document.contentHash, ignoreCase = true)
        val asSearchable = !isOriginal && document.searchablePdfPath != null && bytes.startsWithPdfMagic()
        if (!isOriginal && !asSearchable) return OriginalAvailability.Failed(FetchFailure.Unverified)
        val target = if (isOriginal) originalTarget(id, document.originalMimeType) else searchableTarget(id)
        try {
            writeAtomically(target, bytes)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return OriginalAvailability.Failed(FetchFailure.Storage)
        }
        // Only the phone's own bookkeeping: a failure here leaves the file usable, and the next open finds it by its location.
        try {
            if (isOriginal && target.absolutePath != document.originalLocalPath) localPaths?.recordOriginalPath(document.id, target.absolutePath)
            if (asSearchable && target.absolutePath != document.searchablePdfPath) localPaths?.recordSearchablePdfPath(document.id, target.absolutePath)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
        }
        return OriginalAvailability.Ready(target, if (isOriginal) document.originalMimeType else PDF_MIME, isOriginal)
    }

    private fun originalTarget(id: String, mimeType: String): File =
        File(filesRoot, "documents/$id/original.${extensionFor(mimeType)}")

    private fun searchableTarget(id: String): File = File(filesRoot, "documents/$id/searchable.pdf")

    private fun writeAtomically(target: File, bytes: ByteArray) {
        val directory = target.parentFile ?: error("No parent directory")
        check(directory.isDirectory || directory.mkdirs()) { "Cannot create $directory" }
        val temporary = File(directory, ".${target.name}.${System.nanoTime()}.tmp")
        try {
            temporary.outputStream().use { stream ->
                stream.write(bytes)
                stream.fd.sync()
            }
            try {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } catch (_: Exception) {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            temporary.delete()
        }
    }

    private fun DriveFailure.toFetchFailure(): FetchFailure = when (this) {
        DriveFailure.AuthorizationRequired -> FetchFailure.NeedsDriveSignIn
        is DriveFailure.Network -> FetchFailure.Network
        else -> FetchFailure.DriveError
    }

    private fun ByteArray.startsWithPdfMagic(): Boolean =
        size >= PDF_MAGIC.size && PDF_MAGIC.indices.all { this[it] == PDF_MAGIC[it] }

    private fun safeId(documentId: String): String? = documentId.takeIf { it.matches(ID_PATTERN) }

    companion object {
        private const val PDF_MIME = "application/pdf"
        private val PDF_MAGIC = "%PDF-".toByteArray(Charsets.US_ASCII)
        private val ID_PATTERN = Regex("[A-Za-z0-9_-]{1,100}")

        /** The extension the repository gives an original of this MIME type (`writeOriginalAtomically`). */
        internal fun extensionFor(mimeType: String): String = when (mimeType.lowercase()) {
            "application/pdf" -> "pdf"
            "image/png" -> "png"
            "image/jpeg", "image/jpg" -> "jpg"
            else -> "bin"
        }

        internal fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
