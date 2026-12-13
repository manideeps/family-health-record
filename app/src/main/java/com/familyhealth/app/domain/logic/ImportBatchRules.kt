package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.DatePrecision
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.HealthDocument
import kotlinx.serialization.Serializable

/** Where one file of a bulk import stands. Only [STAGED] files are still to be imported. */
@Serializable
enum class ImportFileStatus { STAGED, REJECTED, IMPORTED, DUPLICATE, FAILED }

/** Why a picked file was never staged. A rejected file is recorded, not fatal. */
@Serializable
enum class ImportRejection { WRONG_TYPE, TOO_LARGE, EMPTY, UNREADABLE }

/** One picked file. [source] is DRIVE_IMPORT when its picker URI came from the Google Drive provider, else FILE_PICKER. */
@Serializable
data class ImportBatchFile(
    val id: String,
    val displayName: String,
    /** The accepted MIME type, or blank when the file was rejected for its type. */
    val mime: String,
    /** Bytes copied (at least this many for a [ImportRejection.TOO_LARGE] file); 0 when nothing was copied. */
    val size: Long,
    val source: DocumentSource,
    val status: ImportFileStatus,
    val rejection: ImportRejection? = null,
    /** The new document for IMPORTED, the existing one for DUPLICATE. */
    val documentId: String? = null,
)

/** What the owner chose once for the whole batch. Written before the first file is imported so a restart keeps it. */
@Serializable
data class ImportBatchSettings(
    val personId: String,
    val type: DocumentType,
    val documentDate: String,
    val documentDateApproximate: Boolean,
    val datePrecision: DatePrecision,
    val isBackfill: Boolean,
    val readWithAi: Boolean,
)

/** The persisted manifest of one bulk import: the staged files, the batch settings and each file's outcome so far. */
@Serializable
data class ImportBatch(
    val batchId: String,
    val createdAt: Long,
    val files: List<ImportBatchFile> = emptyList(),
    val settings: ImportBatchSettings? = null,
    /** Documents already handed to the reading queue, so a retry or a resume does not queue them twice. */
    val readingQueuedIds: List<String> = emptyList(),
) {
    val stagedFiles: List<ImportBatchFile> get() = files.filter { it.status == ImportFileStatus.STAGED }
    val rejectedFiles: List<ImportBatchFile> get() = files.filter { it.status == ImportFileStatus.REJECTED }
    val failedFiles: List<ImportBatchFile> get() = files.filter { it.status == ImportFileStatus.FAILED }

    /** Settings chosen and nothing left to import: the batch folder can go. */
    val isFinished: Boolean get() = settings != null && stagedFiles.isEmpty()

    fun withSettings(chosen: ImportBatchSettings): ImportBatch = copy(settings = chosen)

    fun withOutcome(fileId: String, status: ImportFileStatus, documentId: String? = null): ImportBatch =
        copy(files = files.map { if (it.id == fileId) it.copy(status = status, documentId = documentId ?: it.documentId) else it })

    fun importedDocumentIds(): List<String> =
        files.filter { it.status == ImportFileStatus.IMPORTED }.mapNotNull { it.documentId }

    /** Imported documents that have not been sent to the reading queue yet. */
    fun documentsToRead(): List<String> = importedDocumentIds().filter { it !in readingQueuedIds }

    fun withReadingQueued(ids: List<String>): ImportBatch = copy(readingQueuedIds = (readingQueuedIds + ids).distinct())

    /** Failed files whose staged copy still exists go back to waiting; the rest stay failed. */
    fun withFailedRetried(copyExists: (ImportBatchFile) -> Boolean): ImportBatch =
        copy(files = files.map { if (it.status == ImportFileStatus.FAILED && copyExists(it)) it.copy(status = ImportFileStatus.STAGED) else it })
}

/** What to do with a batch found on disk at startup. */
enum class LeftoverAction {
    /** Settings were saved and files are still waiting: offer Continue or Discard. */
    RESUME,
    /** Files were copied but the owner never chose person, type and date: reopen the batch sheet. */
    CHOOSE,
    /** Nothing usable is left: delete the folder without asking. */
    DISCARD,
}

/** The [action] for a leftover batch and the manifest [batch] cleaned of anything half-written. */
data class LeftoverPlan(val action: LeftoverAction, val batch: ImportBatch)

/** Counts the owner sees at the end: "Imported N · M duplicates skipped · K could not be read". */
data class ImportSummary(
    val imported: Int,
    val duplicates: Int,
    val unreadable: Int,
    /** True when at least one imported file came from the Google Drive provider. */
    val anyFromDrive: Boolean,
)

object ImportBatchRules {
    /** Exactly what PendingCaptureStore accepts. */
    val ACCEPTED_MIME_TYPES: List<String> = listOf("application/pdf", "image/jpeg", "image/png")
    const val MAX_BYTES: Long = 30L * 1024 * 1024

    /** The Google Drive app's document providers (current and legacy). */
    private val driveAuthorities = setOf(
        "com.google.android.apps.docs.storage",
        "com.google.android.apps.docs.storage.legacy",
    )

    fun sourceFor(authority: String?): DocumentSource =
        if (authority != null && authority.lowercase() in driveAuthorities) DocumentSource.DRIVE_IMPORT else DocumentSource.FILE_PICKER

    /**
     * The accepted MIME type for a picked file, or null when it is not a PDF, JPEG or PNG. A provider that reports no type
     * (or a generic one) is judged by the file name's extension.
     */
    fun acceptedMime(reported: String?, displayName: String?): String? {
        val type = reported?.trim()?.lowercase()?.substringBefore(';')?.trim()
        if (!type.isNullOrEmpty() && type != "application/octet-stream" && type != "*/*") {
            return when (type) {
                "image/jpg", "image/pjpeg" -> "image/jpeg"
                in ACCEPTED_MIME_TYPES -> type
                else -> null
            }
        }
        return when (displayName?.substringAfterLast('.', "")?.lowercase()) {
            "pdf" -> "application/pdf"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            else -> null
        }
    }

    /** The file name without its last extension; a blank result falls back to [FALLBACK_TITLE]. */
    fun titleFromFileName(name: String?): String {
        val trimmed = name?.trim().orEmpty()
        val dot = trimmed.lastIndexOf('.')
        val stem = if (dot > 0 && trimmed.length - dot - 1 in 1..5) trimmed.substring(0, dot) else trimmed
        return stem.trim().ifEmpty { FALLBACK_TITLE }
    }

    const val FALLBACK_TITLE = "Imported record"

    fun summarize(batch: ImportBatch): ImportSummary = ImportSummary(
        imported = batch.files.count { it.status == ImportFileStatus.IMPORTED },
        duplicates = batch.files.count { it.status == ImportFileStatus.DUPLICATE },
        unreadable = batch.files.count { it.status == ImportFileStatus.REJECTED || it.status == ImportFileStatus.FAILED },
        anyFromDrive = batch.files.any { it.status == ImportFileStatus.IMPORTED && it.source == DocumentSource.DRIVE_IMPORT },
    )

    /**
     * Classifies a batch left on disk by a restart. [copyExists] says whether a file's staged copy is on disk.
     *  - No settings (the process died while copying or before Save): a file whose copy is missing was half-written and is
     *    dropped; the fully copied rest are usable and the sheet reopens, or nothing is left and the batch is discarded.
     *  - Settings saved: a waiting file whose copy is gone can only fail; a failed file whose copy is still there waits again
     *    (the summary that offered Retry never got dismissed). Files still waiting mean Continue/Discard.
     */
    fun planLeftover(batch: ImportBatch, copyExists: (ImportBatchFile) -> Boolean): LeftoverPlan {
        val chosen = batch.settings != null
        val files = batch.files.mapNotNull { file ->
            when {
                file.status == ImportFileStatus.STAGED && !copyExists(file) -> if (chosen) file.copy(status = ImportFileStatus.FAILED) else null
                file.status == ImportFileStatus.FAILED && copyExists(file) -> file.copy(status = ImportFileStatus.STAGED)
                else -> file
            }
        }
        val cleaned = batch.copy(files = files)
        val action = when {
            cleaned.stagedFiles.isEmpty() -> LeftoverAction.DISCARD
            chosen -> LeftoverAction.RESUME
            else -> LeftoverAction.CHOOSE
        }
        return LeftoverPlan(action, cleaned)
    }

    /**
     * True when [existing], which the repository reported as a duplicate of [file], is the document an earlier, interrupted run
     * of this same batch already saved for it (the process died after the import and before the outcome was recorded). Every
     * detail must agree: created at or after the batch began, same source, same title, person, type and old-record flag, and no
     * other file of the batch already owns it. A real duplicate (older, different, or claimed by another file) stays a duplicate.
     */
    fun createdByThisBatch(batch: ImportBatch, file: ImportBatchFile, existing: HealthDocument): Boolean {
        val chosen = batch.settings ?: return false
        if (batch.files.any { it.id != file.id && it.documentId == existing.id }) return false
        return existing.audit.createdAt >= batch.createdAt &&
            existing.audit.deletedAt == null &&
            existing.source == file.source &&
            existing.title == titleFromFileName(file.displayName) &&
            existing.personId == chosen.personId &&
            existing.type == chosen.type &&
            existing.isBackfill == chosen.isBackfill
    }

    /** Files that were copied and wait for (or are going through) the import, i.e. the progress total. */
    fun importableCount(batch: ImportBatch): Int = batch.files.count { it.status != ImportFileStatus.REJECTED }

    /** Files already finished one way or another, i.e. the progress numerator. */
    fun finishedCount(batch: ImportBatch): Int =
        batch.files.count { it.status != ImportFileStatus.REJECTED && it.status != ImportFileStatus.STAGED }
}
