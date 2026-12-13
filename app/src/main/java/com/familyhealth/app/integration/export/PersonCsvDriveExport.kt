package com.familyhealth.app.integration.export

import com.familyhealth.app.domain.model.EntityId
import com.familyhealth.app.domain.repository.ConfirmationPayload
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.integration.drive.DriveUploadRuntime

/** Uploads regenerated person CSVs when Drive is already connected. Never starts OAuth. */
object PersonCsvDriveExport {
    suspend fun uploadAfterConfirm(
        repository: HealthRepository,
        personId: EntityId,
        personName: String,
        payload: ConfirmationPayload,
    ) {
        val files = repository.buildPersonCsvAfterConfirm(personId, payload)
        if (files.isEmpty()) return
        val runtime = runCatching { DriveUploadRuntime.require() }.getOrNull() ?: return
        if (!runtime.authorizationRefresher.refreshWithoutUserInteraction()) return
        val service = runtime.documents.get()
        files.forEach { (fileName, content) ->
            service.uploadPersonCsv(personName, fileName, content)
        }
    }
}
