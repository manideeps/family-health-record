package com.familyhealth.app.data.sync

import com.familyhealth.app.data.local.HealthDao
import com.familyhealth.app.integration.documents.DocumentLocalPathStore

/**
 * Records where a fetched document file is on this phone. `originalLocalPath` and `searchablePdfPath` are device-local
 * (SYNC-PLAN: "Device-local fields are never truth on another phone"), so this writes the row back as it is, with only that
 * path changed, and appends nothing to the change log: it neither bumps the row's version nor travels to another phone.
 *
 * It uses the existing read and `putDocument` DAO calls. A path-only `UPDATE documents SET originalLocalPath = :path WHERE id = :id`
 * would remove the small window in which a Document applied from sync between the two calls could be overwritten; the DAO
 * does not have one yet.
 */
class DocumentLocalFiles(private val dao: HealthDao) : DocumentLocalPathStore {
    override suspend fun recordOriginalPath(documentId: String, path: String) {
        val row = dao.documentIncludingDeleted(documentId) ?: return
        if (row.originalLocalPath != path) dao.putDocument(row.copy(originalLocalPath = path))
    }

    override suspend fun recordSearchablePdfPath(documentId: String, path: String) {
        val row = dao.documentIncludingDeleted(documentId) ?: return
        if (row.searchablePdfPath != path) dao.putDocument(row.copy(searchablePdfPath = path))
    }
}
