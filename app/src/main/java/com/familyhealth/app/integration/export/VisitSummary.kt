package com.familyhealth.app.integration.export

/** Same factual content is used by the on-screen view and PDF export. */
data class VisitSummary(
    val personName: String,
    val dateOfBirth: String,
    val generatedDate: String,
    val doctorName: String?,
    val conditions: List<String>,
    val allergies: List<String>,
    val currentMedicines: List<String>,
    val pendingOrders: List<String>,
    val recentResults: List<String>,
    val recentVitals: List<String>,
    val questions: List<String>,
    val shortId: String,
    val appointmentDate: String? = null,
    val period: String = "All recorded history",
    val medicineChanges: List<String> = emptyList(),
    val symptoms: List<String> = emptyList(),
    val medicationSideEffects: List<String> = emptyList(),
    val notes: List<String> = emptyList(),
    val feverEpisodes: List<String> = emptyList(),
    val labTrendCharts: List<VisitSummaryLabChart> = emptyList(),
    val rapid3Trend: String? = null,
    val das28Trend: String? = null,
    val qrPayload: String = "",
    val isSample: Boolean = false,
) {
    fun sections(): List<Pair<String, List<String>>> = buildList {
        add("Conditions" to conditions)
        add("Allergies" to allergies)
        add("Current medicines" to currentMedicines)
        add("Medicine changes" to medicineChanges)
        add("Orders and tests" to pendingOrders)
        add("Recent results" to recentResults)
        add("Recent vitals" to recentVitals)
        add("Fever diary" to feverEpisodes)
        add("Symptoms and side effects" to symptoms)
        rapid3Trend?.let { add("RAPID3 trend" to listOf(it)) }
        das28Trend?.let { add("DAS28 trend" to listOf(it)) }
        add("Medicine side effects" to medicationSideEffects)
        add("Questions for this visit" to questions)
        add("Visit notes" to notes)
    }
}
