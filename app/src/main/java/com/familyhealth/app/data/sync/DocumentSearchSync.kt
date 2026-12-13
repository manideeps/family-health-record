package com.familyhealth.app.data.sync

import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.local.domain
import com.familyhealth.app.integration.documents.DocumentSearchIndex

/** Brings one document's `documents_fts` row in line with the database. Called by [ChangeLogApplier] after a Document or Extraction change. */
internal fun interface DocumentSearchWriter {
    suspend fun refresh(documentId: String)
}

/**
 * Writes `documents_fts` the way the repository's own index path does (`syncSearchIndex`): delete the document's row, and
 * unless the document is gone or soft-deleted insert `(documentId, title, body)` with the body from [DocumentSearchIndex.bodyText]
 * (title, type, tags, OCR text and the newest extraction's JSON). Documents that arrive through sync never went through that
 * path, so without this a second phone could not find them. It runs on the caller's connection, so inside the import
 * transaction it commits or rolls back with the rows it indexes.
 */
internal class DocumentSearchSync(private val database: HealthDatabase) : DocumentSearchWriter {
    private val dao = database.healthDao()

    override suspend fun refresh(documentId: String) {
        val db = database.openHelper.writableDatabase
        db.execSQL("DELETE FROM documents_fts WHERE documentId = ?", arrayOf(documentId))
        val document = dao.document(documentId)?.domain() ?: return
        var corrected: String? = null
        var raw: String? = null
        db.query(
            "SELECT correctedJson, rawJson FROM extractions WHERE documentId = ? AND deletedAt IS NULL ORDER BY runAt DESC LIMIT 1",
            arrayOf(documentId),
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                corrected = if (cursor.isNull(0)) null else cursor.getString(0)
                raw = cursor.getString(1)
            }
        }
        db.execSQL(
            "INSERT INTO documents_fts(documentId, title, body) VALUES (?, ?, ?)",
            arrayOf(documentId, document.title, DocumentSearchIndex.bodyText(document, corrected, raw)),
        )
    }
}
