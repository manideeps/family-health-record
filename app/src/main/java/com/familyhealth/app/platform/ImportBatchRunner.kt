package com.familyhealth.app.platform

import com.familyhealth.app.domain.logic.ImportBatch
import com.familyhealth.app.domain.logic.ImportBatchFile
import com.familyhealth.app.domain.logic.ImportBatchRules
import com.familyhealth.app.domain.logic.ImportBatchSettings
import com.familyhealth.app.domain.logic.ImportFileStatus
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.repository.DocumentImport
import com.familyhealth.app.domain.repository.DocumentImportResult
import com.familyhealth.app.domain.repository.DuplicatePolicy
import com.familyhealth.app.domain.repository.HealthRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Imports a staged batch one file at a time: the repository's atomic import, then the post-capture chain through
 * [afterImport], then the outcome in the manifest, then the staged file is deleted (a failed file keeps its copy for Retry).
 * A file whose outcome is already recorded is not touched again, so a run can be repeated after a restart. Duplicates (same
 * bytes already in the vault) are counted and skipped without asking, except a document an interrupted run of this same
 * batch saved a moment before the process died: that one is counted as imported.
 */
class ImportBatchRunner(
    private val store: ImportBatchStore,
    private val repository: HealthRepository,
    private val afterImport: (HealthDocument) -> Unit = {},
) {
    /**
     * Runs [batchId]. [settings] are saved first when given; otherwise the saved ones are used (a resumed batch).
     * [onProgress] receives (finished, total) after every file. Returns the manifest as it stands at the end.
     */
    suspend fun run(
        batchId: String,
        settings: ImportBatchSettings? = null,
        onProgress: (finished: Int, total: Int) -> Unit = { _, _ -> },
    ): ImportBatch {
        ImportBatchActivity.begin(batchId)
        try {
            var batch = checkNotNull(store.batch(batchId)) { "This import is no longer on this phone." }
            if (settings != null) batch = store.saveSettings(batchId, settings)
            val chosen = checkNotNull(batch.settings) { "Choose the person, type and date before importing." }
            val total = ImportBatchRules.importableCount(batch)
            onProgress(ImportBatchRules.finishedCount(batch), total)
            for (file in batch.stagedFiles) {
                val (status, documentId) = importOne(batch, file, chosen)
                batch = store.recordOutcome(batchId, file.id, status, documentId)
                if (status == ImportFileStatus.IMPORTED || status == ImportFileStatus.DUPLICATE) store.discardFile(batchId, file.id)
                onProgress(ImportBatchRules.finishedCount(batch), total)
            }
            return batch
        } finally {
            ImportBatchActivity.end(batchId)
        }
    }

    private suspend fun importOne(batch: ImportBatch, file: ImportBatchFile, settings: ImportBatchSettings): Pair<ImportFileStatus, String?> {
        val batchId = batch.batchId
        val bytes = try {
            store.read(batchId, file)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return ImportFileStatus.FAILED to null
        }
        val pageCount = if (file.mime == PDF_MIME) {
            withContext(Dispatchers.IO) { PdfPageCounter.count(store.stagedFile(batchId, file.id)) }
        } else 1
        val request = DocumentImport(
            personId = settings.personId,
            type = settings.type,
            title = ImportBatchRules.titleFromFileName(file.displayName),
            documentDate = settings.documentDate,
            documentDateApproximate = settings.documentDateApproximate,
            datePrecision = settings.datePrecision,
            source = file.source,
            isBackfill = settings.isBackfill,
            originalMimeType = file.mime,
            originalBytes = bytes,
            pageCount = pageCount,
            duplicatePolicy = DuplicatePolicy.REJECT,
        )
        return try {
            when (val result = repository.importDocument(request)) {
                is DocumentImportResult.Imported -> {
                    // The chain is queued before the outcome is recorded: if the process dies between the two, the file is
                    // seen again as a duplicate of the saved document and the unique work name keeps the chain from doubling.
                    runCatching { afterImport(result.document) }
                    ImportFileStatus.IMPORTED to result.document.id
                }
                is DocumentImportResult.Duplicate ->
                    if (ImportBatchRules.createdByThisBatch(batch, file, result.existing)) {
                        // The interrupted run saved this file but died before recording it: it is imported, not a duplicate.
                        runCatching { afterImport(result.existing) }
                        ImportFileStatus.IMPORTED to result.existing.id
                    } else {
                        ImportFileStatus.DUPLICATE to result.existing.id
                    }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            ImportFileStatus.FAILED to null
        }
    }

    private companion object {
        const val PDF_MIME = "application/pdf"
    }
}
