package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.Extraction
import com.familyhealth.app.domain.model.HealthDocument
import kotlinx.serialization.json.*

/** Suggest-only near-duplicate detection from explicit extraction JSON. Never auto-merges. */
object NearDuplicateRules {
    const val hint =
        "These look similar to an existing record. Choose merge only when you are sure they are duplicates; keep both if unsure."

    private const val OVERLAP_THRESHOLD = 0.8

    data class Match(
        val document: HealthDocument,
        val overlapRatio: Double,
        val sharedTerms: List<String>,
    ) {
        val summary: String
            get() = sharedTerms.take(4).joinToString(", ").ifBlank { "similar content" }
    }

    fun findMatches(
        source: HealthDocument,
        sourceExtraction: Extraction?,
        candidates: List<HealthDocument>,
        candidateExtractions: Map<String, Extraction>,
    ): List<Match> {
        val sourceTerms = termsFor(source, sourceExtraction)
        if (sourceTerms.isEmpty()) return emptyList()
        return candidates
            .filter { candidate ->
                candidate.id != source.id &&
                    candidate.personId == source.personId &&
                    candidate.documentDate == source.documentDate &&
                    candidate.audit.deletedAt == null &&
                    typesCompatible(source.type, candidate.type)
            }
            .mapNotNull { candidate ->
                val otherTerms = termsFor(candidate, candidateExtractions[candidate.id])
                val overlap = overlapRatio(sourceTerms, otherTerms)
                if (overlap >= OVERLAP_THRESHOLD) {
                    Match(candidate, overlap, sourceTerms.intersect(otherTerms).sorted())
                } else {
                    null
                }
            }
            .sortedByDescending { it.overlapRatio }
    }

    fun captureWarning(
        personId: String,
        type: DocumentType,
        documentDate: String,
        confirmedDocuments: List<HealthDocument>,
        withinDays: Long = 90,
    ): HealthDocument? {
        val cutoff = java.time.LocalDate.parse(documentDate).minusDays(withinDays)
        return confirmedDocuments
            .filter { doc ->
                doc.personId == personId &&
                    doc.type == type &&
                    doc.status == com.familyhealth.app.domain.model.DocumentStatus.CONFIRMED &&
                    doc.audit.deletedAt == null &&
                    !java.time.LocalDate.parse(doc.documentDate).isBefore(cutoff)
            }
            .maxByOrNull { it.documentDate }
    }

    fun validateMerge(keep: HealthDocument, merge: HealthDocument, matches: List<Match>) {
        require(keep.audit.deletedAt == null && merge.audit.deletedAt == null) { "Cannot merge removed documents." }
        require(keep.personId == merge.personId) { "Near-duplicate merge requires the same person." }
        require(matches.any { it.document.id == merge.id }) { "These documents are not similar enough to merge." }
    }

    private fun typesCompatible(left: DocumentType, right: DocumentType): Boolean =
        left == right || (left in labLike && right in labLike)

    private val labLike = setOf(DocumentType.LAB_REPORT, DocumentType.OTHER)

    private fun termsFor(document: HealthDocument, extraction: Extraction?): Set<String> {
        val terms = mutableSetOf<String>()
        terms += document.title.lowercase().split(Regex("""\s+""")).filter { it.length >= 3 }
        terms += document.tags.map { it.lowercase() }
        extraction?.rawJson?.let { json -> terms += extractTerms(json) }
        extraction?.correctedJson?.let { json -> terms += extractTerms(json) }
        return terms.map { it.trim() }.filter { it.length >= 2 }.toSet()
    }

    private fun extractTerms(json: String): Set<String> {
        val root = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return emptySet()
        val terms = mutableSetOf<String>()
        root["medicines"]?.jsonArray?.forEach { entry ->
            entry.jsonObject["name"]?.jsonPrimitive?.contentOrNull?.let { terms += it.lowercase() }
            entry.jsonObject["nameVerbatim"]?.jsonPrimitive?.contentOrNull?.let { terms += it.lowercase() }
        }
        root["labResults"]?.jsonArray?.forEach { entry ->
            entry.jsonObject["code"]?.jsonPrimitive?.contentOrNull?.let { terms += it.lowercase() }
            entry.jsonObject["name"]?.jsonPrimitive?.contentOrNull?.let { terms += it.lowercase() }
        }
        root["orders"]?.jsonArray?.forEach { entry ->
            entry.jsonObject["labTestCode"]?.jsonPrimitive?.contentOrNull?.let { terms += it.lowercase() }
            entry.jsonObject["freeText"]?.jsonPrimitive?.contentOrNull?.let { terms += it.lowercase() }
        }
        return terms.map { it.trim() }.filter { it.length >= 2 }.toSet()
    }

    private fun overlapRatio(left: Set<String>, right: Set<String>): Double {
        if (left.isEmpty() || right.isEmpty()) return 0.0
        val shared = left.intersect(right).size
        val denominator = minOf(left.size, right.size).coerceAtLeast(1)
        return shared.toDouble() / denominator.toDouble()
    }
}
