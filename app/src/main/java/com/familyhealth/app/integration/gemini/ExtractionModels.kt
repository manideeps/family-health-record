package com.familyhealth.app.integration.gemini

enum class ExtractionDocumentType {
    PRESCRIPTION,
    LAB_REPORT,
    VISIT_SHEET,
    GROWTH_SHEET,
    VACCINE_CARD,
    IMAGING_REPORT,
    DISCHARGE_SUMMARY,
    BILL,
    OTHER,
}

data class GeminiImage(
    val mimeType: String,
    val bytes: ByteArray,
)

data class ExtractionPersonContext(
    val name: String,
    val dateOfBirth: String?,
    val sex: String?,
    val ageToday: String?,
)

data class KnownMedicine(
    val brand: String?,
    val salt: String?,
    val strength: String?,
    val form: String?,
)

data class LabCatalogHint(
    val code: String,
    val displayName: String,
    val aliases: List<String> = emptyList(),
)

data class ExtractionInput(
    val documentId: String,
    val documentType: ExtractionDocumentType,
    val person: ExtractionPersonContext,
    val today: String,
    val visitDate: String? = null,
    val isHandwritten: Boolean,
    val text: String? = null,
    val images: List<GeminiImage> = emptyList(),
    val knownMedicines: List<KnownMedicine> = emptyList(),
    val labCatalog: List<LabCatalogHint> = emptyList(),
    /** "Read again with stronger model": the engine uses the strongest model its provider allows, for every page type. */
    val strongModel: Boolean = false,
) {
    init {
        require(!text.isNullOrBlank() || images.isNotEmpty()) { "Extraction needs text or image input" }
        require(images.all { it.mimeType == "image/jpeg" || it.mimeType == "image/png" })
    }
}

data class GeminiExtractionResult(
    val rawJson: String,
    val model: String,
    val modelVersion: String?,
    val promptVersion: String,
    val inputTokens: Int?,
    val outputTokens: Int?,
    val costMicros: Long? = null,
    val fieldConfidence: Map<String, Double> = emptyMap(),
    val secondOpinionJson: String? = null,
    val disagreements: List<String> = emptyList(),
    val fieldRegions: Map<String, FieldRegion> = emptyMap(),
)

sealed class GeminiFailure(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Configuration(message: String) : GeminiFailure(message)
    class InvalidRequest(val status: Int, message: String) : GeminiFailure(message)
    class Authentication(val status: Int, message: String) : GeminiFailure(message)
    class Transient(val status: Int?, message: String, cause: Throwable? = null) : GeminiFailure(message, cause)
    class Response(message: String) : GeminiFailure(message)
}
