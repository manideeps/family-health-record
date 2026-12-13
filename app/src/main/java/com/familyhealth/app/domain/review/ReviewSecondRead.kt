package com.familyhealth.app.domain.review

/**
 * Where the second read of a handwritten page disagreed with the first (spec 6.3: such fields are highlighted and
 * listed first). Row sets hold the original row index, the same index the mapper keeps for every row, so a sorted
 * display still updates the right row. The single-instance sections are flags: they are badged, never reordered.
 */
data class ReviewSecondRead(
    val medicines: Set<Int> = emptySet(),
    val labResults: Set<Int> = emptySet(),
    val vitals: Set<Int> = emptySet(),
    val vaccinesGiven: Set<Int> = emptySet(),
    val nextVaccines: Set<Int> = emptySet(),
    val growth: Boolean = false,
    val bill: Boolean = false,
    val visit: Boolean = false,
) {
    companion object {
        val None = ReviewSecondRead()
    }
}

/**
 * Maps `Extraction.disagreements` (JSON paths such as `medicines[1].doseAmount`, built by
 * `ExtractionJsonPostProcessor.diffLeaves` against the model's own JSON) onto what the Review screen shows.
 *
 * The first path segment is the model's array name, not the presentation's: medicines are `medicines`, labs are
 * `results`, and vaccines are `entries` (vaccine card) or `vaccinesGivenToday` (growth sheet). The mapper keeps the raw
 * array index for every row it shows, so the index in the path is the row index. A path that points at a row the
 * presentation does not show (for example vitals on a prescription, or a row only the second read returned) is left
 * unmapped and stays a plain warning. A difference in `confidence` or `region` alone is not a disagreement about
 * the content, so it never flags a row.
 */
object ReviewSecondReadMapper {
    class Result(val secondRead: ReviewSecondRead, val unmappedPaths: List<String>)

    private val rowHead = Regex("""^([A-Za-z0-9_]+)\[(\d+)]$""")
    private val growthKeys = setOf("visitDate", "measurements")
    private val billKeys = setOf("date", "invoiceNo", "items", "total", "currency", "category", "paymentMode", "facility")
    private val visitKeys = setOf(
        "complaint", "findings", "advice", "diagnoses", "procedures", "followUp", "diagnosisOrNotes",
        "admissionDate", "dischargeDate",
    )

    fun resolve(
        paths: List<String>,
        medicineCount: Int,
        labCount: Int,
        vitalCount: Int,
        vaccineCount: Int,
        nextVaccineCount: Int,
        hasGrowth: Boolean,
        hasBill: Boolean,
        hasVisit: Boolean,
    ): Result {
        val medicines = sortedSetOf<Int>()
        val labs = sortedSetOf<Int>()
        val vitals = sortedSetOf<Int>()
        val vaccines = sortedSetOf<Int>()
        val nextVaccines = sortedSetOf<Int>()
        var growth = false
        var bill = false
        var visit = false
        val unmapped = mutableListOf<String>()
        paths.forEach { path ->
            val segments = path.split('.')
            val head = segments.first()
            val match = rowHead.matchEntire(head)
            val key = match?.groupValues?.get(1) ?: head
            val index = match?.groupValues?.get(2)?.toIntOrNull()
            val contentless = segments.last() == "confidence" || "region" in segments
            fun hit(rows: MutableSet<Int>, count: Int): Boolean {
                if (index == null || index !in 0 until count) return false
                rows.add(index)
                return true
            }
            val mapped = !contentless && when {
                key == "medicines" -> hit(medicines, medicineCount)
                key == "results" -> hit(labs, labCount)
                key == "vitals" -> hit(vitals, vitalCount)
                key == "entries" || key == "vaccinesGivenToday" -> hit(vaccines, vaccineCount)
                key == "nextVaccines" -> hit(nextVaccines, nextVaccineCount)
                key in growthKeys && hasGrowth -> { growth = true; true }
                key in billKeys && hasBill -> { bill = true; true }
                key in visitKeys && hasVisit -> { visit = true; true }
                else -> false
            }
            if (!mapped) unmapped += path
        }
        return Result(ReviewSecondRead(medicines, labs, vitals, vaccines, nextVaccines, growth, bill, visit), unmapped)
    }
}
