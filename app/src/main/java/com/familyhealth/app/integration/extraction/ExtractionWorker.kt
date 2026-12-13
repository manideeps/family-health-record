package com.familyhealth.app.integration.extraction

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.familyhealth.app.domain.repository.ExtractionDraftInput
import com.familyhealth.app.integration.gemini.GeminiFailure
import com.familyhealth.app.platform.BackfillPreferencesStore
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

class ExtractionWorker(
    appContext: Context,
    workerParameters: WorkerParameters,
) : CoroutineWorker(appContext, workerParameters) {
    override suspend fun doWork(): Result {
        val documentId = inputData.getString(KEY_DOCUMENT_ID) ?: return Result.failure()
        val dependencies = runCatching { ExtractionRuntime.require() }.getOrElse {
            return Result.failure(errorData("runtime_not_initialized"))
        }
        val job = dependencies.repository.loadExtractionJob(documentId) ?: return Result.success()
        return try {
            dependencies.repository.markExtracting(documentId)
            val extraction = dependencies.reader.extract(StrongRead.applyTo(dependencies.preparer.prepare(job), inputData))
            // This is deliberately the only persistence call: the result stays a draft and no
            // MedicationPlan, Reminder, Order, or other clinical row is activated here.
            dependencies.repository.storeExtractionDraft(
                ExtractionDraftInput(
                    documentId = documentId,
                    model = extraction.model,
                    modelVersion = extraction.modelVersion,
                    promptVersion = extraction.promptVersion,
                    rawJson = extraction.rawJson,
                    inputTokens = extraction.inputTokens ?: 0,
                    outputTokens = extraction.outputTokens ?: 0,
                    costMicros = extraction.costMicros,
                    fieldConfidence = extraction.fieldConfidence,
                    secondOpinionJson = extraction.secondOpinionJson,
                    disagreements = extraction.disagreements,
                ),
            )
            Result.success()
        } catch (failure: GeminiFailure.Configuration) {
            dependencies.repository.markExtractionFailed(documentId, "configuration")
            Result.failure(errorData("configuration"))
        } catch (failure: GeminiFailure.InvalidRequest) {
            dependencies.repository.markExtractionFailed(documentId, "invalid_request_${failure.status}")
            Result.failure(errorData("invalid_request"))
        } catch (failure: GeminiFailure.Authentication) {
            dependencies.repository.markExtractionFailed(documentId, "authentication_${failure.status}")
            Result.failure(errorData("authentication"))
        } catch (failure: GeminiFailure.Transient) {
            if (runAttemptCount < MAX_WORK_ATTEMPTS - 1) {
                Result.retry()
            } else {
                dependencies.repository.markExtractionFailed(documentId, "transient_${failure.status ?: "network"}")
                Result.failure(errorData("transient"))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            dependencies.repository.markExtractionFailed(documentId, "prepare_or_response")
            Result.failure(errorData("prepare_or_response"))
        }

    }

    companion object {
        const val KEY_DOCUMENT_ID = "document_id"
        const val KEY_ERROR = "error_code"
        private const val MAX_WORK_ATTEMPTS = 3

        private fun uniqueName(documentId: String) = "medical-extraction:$documentId"

        /**
         * Enqueues a stronger-model read unless an earlier run for this document is still queued, running or blocked: the
         * unique work below uses KEEP, so a second request would otherwise be dropped without a word. Returns false then.
         * Blocking: call it off the main thread.
         */
        fun enqueueStrongIfIdle(context: Context, documentId: String, isBackfill: Boolean): Boolean {
            val states = WorkManager.getInstance(context).getWorkInfosForUniqueWork(uniqueName(documentId)).get().map { it.state }
            if (StrongRead.isPending(states)) return false
            enqueue(context, documentId, isBackfill, strong = true)
            return true
        }

        fun enqueue(context: Context, documentId: String, isBackfill: Boolean, strong: Boolean = false) {
            val prefs = BackfillPreferencesStore(context)
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(
                    if (isBackfill && prefs.wifiOnly()) NetworkType.UNMETERED else NetworkType.CONNECTED,
                )
                .setRequiresCharging(!isBackfill || prefs.requiresCharging())
                .build()
            val request = OneTimeWorkRequestBuilder<ExtractionWorker>()
                .setInputData(StrongRead.inputData(strong, documentId))
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .addTag("medical-extraction")
                .addTag("medical-extraction:$documentId")
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                uniqueName(documentId),
                ExistingWorkPolicy.KEEP,
                request,
            )
        }

        private fun errorData(code: String) = Data.Builder().putString(KEY_ERROR, code).build()
    }
}
