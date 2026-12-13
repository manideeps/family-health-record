package com.familyhealth.app.integration.extraction

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkManager
import com.familyhealth.app.integration.drive.DriveUploadWorker

object PostCapturePipeline {
    /** OCR is attempted first; its bounded terminal failure still lets the original reach Drive Inbox. */
    fun enqueue(context: Context, documentId: String, isBackfill: Boolean, requestExtraction: Boolean) {
        WorkManager.getInstance(context)
            .beginUniqueWork(
                "post-capture:$documentId",
                ExistingWorkPolicy.KEEP,
                SearchablePdfWorker.request(documentId),
            )
            .then(DriveUploadWorker.request(documentId))
            .enqueue()
        if (requestExtraction) {
            if (isBackfill) BackfillBulkWorker.enqueue(context)
            else ExtractionWorker.enqueue(context, documentId, isBackfill = false)
        }
    }
}
