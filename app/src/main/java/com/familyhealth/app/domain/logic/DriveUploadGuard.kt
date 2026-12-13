package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.HealthDocument
import java.io.File

/**
 * Whether this phone may upload a document to the family Drive. A CONFIRMED document that is not FILED yet is queued for
 * upload, but on a second phone the row came from sync and its `originalLocalPath` is a path string from the other phone,
 * so it is never null and never a file here. The phone that captured the document uploads it; this phone uploads only
 * when the file it would send is really here (SYNC-PLAN W6: locality is `File(path).isFile`, not "the path is set").
 *
 * The file sent is the searchable PDF when that exists, otherwise the original (see `DriveDocumentService.uploadToInbox`).
 */
object DriveUploadGuard {
    fun canUpload(document: HealthDocument, isFile: (String) -> Boolean = { File(it).isFile }): Boolean {
        val searchable = document.searchablePdfPath
        if (searchable != null && isFile(searchable)) return true
        return isFile(document.originalLocalPath)
    }
}
