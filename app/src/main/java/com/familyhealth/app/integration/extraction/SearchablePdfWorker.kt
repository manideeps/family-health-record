package com.familyhealth.app.integration.extraction

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.File
import kotlinx.coroutines.CancellationException

class SearchablePdfWorker(appContext: Context, parameters: WorkerParameters) :
    CoroutineWorker(appContext, parameters) {
    override suspend fun doWork(): Result {
        val documentId = inputData.getString(KEY_DOCUMENT_ID) ?: return Result.failure()
        val dependencies = runCatching { SearchablePdfRuntime.require() }.getOrElse { return Result.retry() }
        val job = dependencies.repository.loadExtractionJob(documentId) ?: return Result.success()
        return try {
            val source = File(job.document.originalLocalPath)
            val searchable = dependencies.generator.generate(documentId, source, job.document.originalMimeType)
            dependencies.repository.updateSearchablePdf(
                documentId,
                searchable.file.absolutePath,
                searchable.ocrText,
            )
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Remote durability must not be blocked forever by OCR. After bounded OCR retries,
            // continue the chain so Drive can upload the immutable original to Inbox.
            if (runAttemptCount < 2) Result.retry() else Result.success(
                Data.Builder().putString(KEY_WARNING, "searchable_pdf_failed").build(),
            )
        }
    }

    companion object {
        const val KEY_DOCUMENT_ID = "document_id"
        const val KEY_WARNING = "warning"

        fun request(documentId: String): OneTimeWorkRequest = OneTimeWorkRequestBuilder<SearchablePdfWorker>()
            .setInputData(Data.Builder().putString(KEY_DOCUMENT_ID, documentId).build())
            .addTag("searchable-pdf:$documentId")
            .build()

        fun enqueue(context: Context, documentId: String) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "searchable-pdf:$documentId",
                ExistingWorkPolicy.KEEP,
                request(documentId),
            )
        }
    }
}
