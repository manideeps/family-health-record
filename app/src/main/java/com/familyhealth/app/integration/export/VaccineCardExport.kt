package com.familyhealth.app.integration.export

/** Same factual content is used by PDF export for school/travel records. */
data class VaccineCardExport(
    val personName: String,
    val dateOfBirth: String,
    val generatedDate: String,
    val doses: List<VaccineCardDose>,
    val shortId: String,
    val isSample: Boolean = false,
)

data class VaccineCardDose(
    val vaccineName: String,
    val doseNumber: Int,
    val dateGiven: String,
    val brand: String? = null,
    val batchNumber: String? = null,
    val site: String? = null,
) {
    fun detailLines(): List<String> = buildList {
        add("Dose $doseNumber · given $dateGiven")
        brand?.let { add("Brand: $it") }
        batchNumber?.let { add("Batch: $it") }
        site?.let { add("Site: $it") }
    }
}
