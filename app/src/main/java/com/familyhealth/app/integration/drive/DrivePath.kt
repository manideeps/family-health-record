package com.familyhealth.app.integration.drive

import com.familyhealth.app.domain.model.DocumentType
import java.text.Normalizer

object DrivePath {
    fun documentFileName(date: String, type: DocumentType, detail: String, extension: String): String {
        val datePart = date.takeIf { DATE.matches(it) } ?: "0000-00-00"
        val typePart = type.name.lowercase().split('_').joinToString("-") { word ->
            word.replaceFirstChar(Char::titlecase)
        }
        val cleanDetail = asciiSegment(detail).ifBlank { "Document" }
        val cleanExtension = extension.lowercase().filter(Char::isLetterOrDigit).take(8).ifBlank { "pdf" }
        val stem = "${datePart}_${typePart}_$cleanDetail".take(MAX_NAME - cleanExtension.length - 1).trimEnd('-', '_')
        return "$stem.$cleanExtension"
    }

    fun personFolder(name: String): String = asciiSegment(name).ifBlank { "Person" }

    fun visitSummaryFileName(appointmentDate: String, doctorName: String?): String {
        val datePart = appointmentDate.takeIf { DATE.matches(it) } ?: "0000-00-00"
        val doctorPart = doctorName?.let(::asciiSegment)?.ifBlank { null } ?: "Visit"
        return "${datePart}_Visit-Summary_${doctorPart}.pdf".take(MAX_NAME)
    }

    fun category(type: DocumentType): String = when (type) {
        DocumentType.LAB_REPORT -> "Lab Reports"
        DocumentType.PRESCRIPTION -> "Prescriptions"
        DocumentType.VISIT_SHEET -> "Visit Sheets"
        DocumentType.IMAGING_REPORT -> "Imaging"
        DocumentType.BILL -> "Bills"
        DocumentType.VACCINE_CARD -> "Vaccination"
        DocumentType.GROWTH_SHEET -> "Growth"
        DocumentType.DISCHARGE_SUMMARY -> "Discharge Summaries"
        DocumentType.OTHER -> "Other"
    }

    private fun asciiSegment(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")
        .replace(Regex("[^A-Za-z0-9 ._-]+"), "-")
        .replace(Regex("[ ._-]+"), "-")
        .trim('-')
        .take(80)

    private const val MAX_NAME = 120
    private val DATE = Regex("\\d{4}-\\d{2}-\\d{2}")
}
