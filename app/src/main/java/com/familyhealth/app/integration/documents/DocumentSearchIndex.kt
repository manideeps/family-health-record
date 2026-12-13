package com.familyhealth.app.integration.documents

import com.familyhealth.app.domain.model.Extraction
import com.familyhealth.app.domain.model.HealthDocument

object DocumentSearchIndex {
    fun bodyText(document: HealthDocument, extraction: Extraction?): String =
        bodyText(document, extraction?.correctedJson, extraction?.rawJson)

    /** The same body from the two extraction fields it uses, for callers that read them straight from the table. */
    fun bodyText(document: HealthDocument, correctedJson: String?, rawJson: String?): String = buildString {
        append(document.title)
        append(' ')
        append(document.type.name.replace('_', ' '))
        append(' ')
        append(document.tags.joinToString(" "))
        append(' ')
        document.ocrText?.let { append(it); append(' ') }
        correctedJson?.let { append(it); append(' ') }
        rawJson?.let { append(it) }
    }.trim()

    fun ftsInsertSql(documentId: String, title: String, body: String): String =
        "INSERT INTO documents_fts(documentId, title, body) VALUES (${quote(documentId)}, ${quote(title)}, ${quote(body)})"

    fun ftsDeleteSql(documentId: String): String =
        "DELETE FROM documents_fts WHERE documentId = ${quote(documentId)}"

    private fun quote(value: String): String =
        "'${value.replace("'", "''")}'"
}
