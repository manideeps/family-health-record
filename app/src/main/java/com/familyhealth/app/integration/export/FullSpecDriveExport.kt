package com.familyhealth.app.integration.export

import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.integration.drive.DriveFailure
import com.familyhealth.app.integration.drive.DriveUploadRuntime
import java.io.File
import java.time.LocalDate

/** Uploads a full-spec export folder to Drive `_Exports/<date>/` when Drive is connected. */
object FullSpecDriveExport {
    suspend fun upload(state: HealthState, cacheDir: File, exportDate: LocalDate = LocalDate.now()): Result<String> {
        runCatching { DriveUploadRuntime.require() }.getOrElse {
            return Result.failure(IllegalStateException("Connect Google Drive in Settings before uploading exports."))
        }
        val tempRoot = File(cacheDir, "exports/drive-upload-${System.currentTimeMillis()}").apply {
            deleteRecursively()
            mkdirs()
        }
        val result = FullSpecExport.writeDirectory(state, tempRoot, exportDate)
        val exportDir = requireNotNull(result.exportDirectory)
        return try {
            val path = DriveUploadRuntime.require().documents.get().uploadFullExportDirectory(
                exportDir = exportDir,
                exportDate = result.exportDate,
                exportKey = result.exportKey,
            )
            Result.success(path)
        } catch (_: DriveFailure.AuthorizationRequired) {
            Result.failure(IllegalStateException("Google Drive authorization is needed. Connect Drive again in Settings."))
        } catch (failure: DriveFailure) {
            Result.failure(IllegalStateException(failure.message ?: "Could not upload this export to Drive."))
        } catch (failure: Exception) {
            Result.failure(IllegalStateException(failure.message ?: "Could not upload this export to Drive."))
        } finally {
            tempRoot.deleteRecursively()
        }
    }
}
