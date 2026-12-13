package com.familyhealth.app.integration.export

import com.familyhealth.app.integration.drive.DriveFailure
import com.familyhealth.app.integration.drive.DriveUploadRuntime
import java.io.File

/** Explicit Save to Drive for visit summaries; review/backfill never trigger this path. */
object VisitSummaryDriveExport {
    suspend fun upload(pdf: File, summary: VisitSummary, exportKey: String): Result<String> {
        val runtime = runCatching { DriveUploadRuntime.require() }.getOrElse {
            return Result.failure(IllegalStateException("Connect Google Drive in Settings before saving summaries."))
        }
        return try {
            val path = runtime.documents.get().uploadVisitSummary(
                file = pdf,
                personName = summary.personName,
                appointmentDate = summary.appointmentDate ?: summary.generatedDate,
                doctorName = summary.doctorName,
                exportKey = exportKey,
            )
            Result.success(path)
        } catch (_: DriveFailure.AuthorizationRequired) {
            Result.failure(IllegalStateException("Google Drive authorization is needed. Connect Drive again in Settings."))
        } catch (failure: DriveFailure) {
            Result.failure(IllegalStateException(failure.message ?: "Could not save this summary to Drive."))
        } catch (failure: Exception) {
            Result.failure(IllegalStateException(failure.message ?: "Could not save this summary to Drive."))
        }
    }
}
