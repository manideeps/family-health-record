package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.DatePrecision
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.EntityId
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.model.HealthEvent
import com.familyhealth.app.domain.repository.DocumentMetadataUpdate

/** Validates explicit post-capture document metadata edits. Never rewrites original bytes or review status. */
object DocumentMetadataRules {
    const val editHint =
        "Edits change title, type, date, tags and health-event links only. Original file bytes and review status stay unchanged until you confirm in review."

    data class ParsedMetadata(
        val title: String,
        val type: DocumentType,
        val documentDate: String,
        val documentDateApproximate: Boolean,
        val datePrecision: DatePrecision,
        val tags: List<String>,
        val episodeId: EntityId?,
    )

    fun prepare(
        update: DocumentMetadataUpdate,
        existing: HealthDocument,
        events: Collection<HealthEvent>,
    ): ParsedMetadata {
        val title = update.title.trim()
        require(title.isNotBlank()) { "Title is required." }
        val normalizedDate = EventCaptureDateRules.normalize(
            rawDate = update.documentDate,
            approximate = update.documentDateApproximate,
            precision = update.datePrecision,
            eventScoped = true,
        )
        validateEventLink(update.episodeId, existing.personId, events)
        return ParsedMetadata(
            title = title,
            type = update.type,
            documentDate = normalizedDate.documentDate,
            documentDateApproximate = normalizedDate.documentDateApproximate,
            datePrecision = normalizedDate.datePrecision,
            tags = normalizeTags(update.tags),
            episodeId = update.episodeId,
        )
    }

    fun apply(existing: HealthDocument, parsed: ParsedMetadata): HealthDocument = existing.copy(
        title = parsed.title,
        type = parsed.type,
        documentDate = parsed.documentDate,
        documentDateApproximate = parsed.documentDateApproximate,
        datePrecision = parsed.datePrecision,
        tags = parsed.tags,
        episodeId = parsed.episodeId,
    )

    fun isValidInput(update: DocumentMetadataUpdate): Boolean =
        runCatching {
            prepare(
                update,
                HealthDocument(
                    id = "draft",
                    personId = "person",
                    type = update.type,
                    title = update.title,
                    documentDate = update.documentDate,
                    documentDateApproximate = update.documentDateApproximate,
                    datePrecision = update.datePrecision,
                    source = com.familyhealth.app.domain.model.DocumentSource.FILE_PICKER,
                    isBackfill = true,
                    status = com.familyhealth.app.domain.model.DocumentStatus.CAPTURED,
                    contentHash = "draft",
                    pageCount = 1,
                    originalMimeType = "application/pdf",
                    originalLocalPath = "/tmp/draft",
                    tags = update.tags,
                    episodeId = update.episodeId,
                    audit = com.familyhealth.app.domain.model.AuditStamp(0, 0, "", ""),
                ),
                emptyList(),
            )
        }.isSuccess

    fun normalizeTags(raw: List<String>): List<String> =
        raw.flatMap { value -> value.split(',') }
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()

    private fun validateEventLink(episodeId: EntityId?, personId: EntityId, events: Collection<HealthEvent>) {
        if (episodeId == null) return
        val event = events.firstOrNull { it.id == episodeId && it.audit.deletedAt == null }
            ?: error("Choose an existing health event.")
        require(event.personId == personId) {
            "A document can only link to a health event for the same person."
        }
    }
}
