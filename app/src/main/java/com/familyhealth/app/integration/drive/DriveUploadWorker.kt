package com.familyhealth.app.integration.drive

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.familyhealth.app.domain.logic.DriveUploadGuard
import com.familyhealth.app.domain.model.DocumentStatus
import com.familyhealth.app.domain.model.DriveState
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.repository.IntegrationRepository
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

fun interface DriveAuthorizationRefresher {
    /** May use AuthorizationClient only when it completes without UI. Never launches a resolution from a worker. */
    suspend fun refreshWithoutUserInteraction(): Boolean
}

fun interface DriveDocumentServiceProvider {
    suspend fun get(): DriveDocumentService
}

class RootDriveDocumentServiceProvider(
    private val client: DriveRestClient,
    private val repository: IntegrationRepository,
) : DriveDocumentServiceProvider {
    override suspend fun get(): DriveDocumentService {
        val rootId = client.ensureFolder("Family Health", "root")
        return DriveDocumentService(client, repository, rootId)
    }
}

object DriveUploadRuntime {
    @Volatile private var dependencies: Dependencies? = null

    fun install(
        repository: IntegrationRepository,
        documents: DriveDocumentService,
        authorizationRefresher: DriveAuthorizationRefresher,
    ) = install(repository, DriveDocumentServiceProvider { documents }, authorizationRefresher)

    fun install(
        repository: IntegrationRepository,
        documents: DriveDocumentServiceProvider,
        authorizationRefresher: DriveAuthorizationRefresher,
    ) {
        dependencies = Dependencies(repository, documents, authorizationRefresher)
    }

    fun require(): Dependencies = dependencies ?: error("DriveUploadRuntime must be installed by HealthApplication")

    data class Dependencies(
        val repository: IntegrationRepository,
        val documents: DriveDocumentServiceProvider,
        val authorizationRefresher: DriveAuthorizationRefresher,
    )
}

class DriveUploadWorker(appContext: Context, parameters: WorkerParameters) : CoroutineWorker(appContext, parameters) {
    override suspend fun doWork(): Result {
        val documentId = inputData.getString(KEY_DOCUMENT_ID) ?: return Result.failure()
        val runtime = runCatching { DriveUploadRuntime.require() }.getOrElse { return boundedRetry() }
        val job = runtime.repository.loadExtractionJob(documentId) ?: return Result.success()
        return upload(runtime, job.document, job.person.name)
    }

    private suspend fun upload(
        runtime: DriveUploadRuntime.Dependencies,
        document: HealthDocument,
        personName: String,
    ): Result {
        if (document.driveState == DriveState.FILED) return Result.success()
        // A document that came from another phone has no file here: that phone uploads it. Succeed without retrying.
        if (!DriveUploadGuard.canUpload(document)) return Result.success()
        return try {
            val documents = runtime.documents.get()
            ensureReadme(documents)
            val inbox = documents.uploadToInbox(document)
            if (document.status == DocumentStatus.CONFIRMED && !inbox.alreadyFiled) {
                documents.fileFromInbox(document, personName, inbox)
            }
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: DriveFailure.AuthorizationRequired) {
            if (runtime.authorizationRefresher.refreshWithoutUserInteraction()) {
                return try {
                    val documents = runtime.documents.get()
                    ensureReadme(documents)
                    val inbox = documents.uploadToInbox(document)
                    if (document.status == DocumentStatus.CONFIRMED && !inbox.alreadyFiled) {
                        documents.fileFromInbox(document, personName, inbox)
                    }
                    Result.success()
                } catch (_: Exception) {
                    boundedRetry()
                }
            }
            boundedRetry()
        } catch (failure: DriveFailure.Api) {
            if (failure.status == 429 || failure.status in 500..599) boundedRetry() else Result.failure()
        } catch (_: DriveFailure.Network) {
            boundedRetry()
        } catch (_: Exception) {
            Result.failure()
        }
    }

    /** Best effort, once per install (remembered in the `drive` preferences): a README problem never fails or retries the upload. */
    private suspend fun ensureReadme(documents: DriveDocumentService) {
        val preferences = applicationContext.getSharedPreferences("drive", Context.MODE_PRIVATE)
        documents.ensureReadmeOnce(
            remembered = { preferences.getString(KEY_README_ROOT_ID, null) },
            remember = { rootId -> preferences.edit().putString(KEY_README_ROOT_ID, rootId).apply() },
        )
    }

    private fun boundedRetry(): Result = if (runAttemptCount < MAX_ATTEMPTS - 1) Result.retry() else Result.failure()

    companion object {
        const val KEY_DOCUMENT_ID = "document_id"
        private const val MAX_ATTEMPTS = 3
        private const val KEY_README_ROOT_ID = "readme_root_id"

        fun request(documentId: String): OneTimeWorkRequest = OneTimeWorkRequestBuilder<DriveUploadWorker>()
            .setInputData(Data.Builder().putString(KEY_DOCUMENT_ID, documentId).build())
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag("drive-upload:$documentId")
            .build()

        fun enqueue(context: Context, documentId: String, replace: Boolean = false) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "drive-upload:$documentId",
                if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
                request(documentId),
            )
        }
    }
}

class PendingDriveUploadWorker(appContext: Context, parameters: WorkerParameters) : CoroutineWorker(appContext, parameters) {
    override suspend fun doWork(): Result {
        val runtime = runCatching { DriveUploadRuntime.require() }.getOrElse { return Result.retry() }
        val pending = runtime.repository.documentsPendingDriveUpload(limit = 20)
        pending.filter(DriveUploadGuard::canUpload).forEach { document -> DriveUploadWorker.enqueue(applicationContext, document.id) }
        return Result.success(Data.Builder().putInt("enqueued", pending.size).build())
    }

    companion object {
        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<PendingDriveUploadWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "pending-drive-upload-sweep",
                ExistingWorkPolicy.KEEP,
                request,
            )
        }
    }
}
