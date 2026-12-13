package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.MedicationPlan
import com.familyhealth.app.domain.model.Medicine
import java.time.LocalDate

enum class MedicationTimelineEventKind { STARTED, DOSE_CHANGED, ENDED }

data class MedicationTimelineMarker(
    val date: LocalDate,
    val label: String,
    val kind: MedicationTimelineEventKind,
    val planId: String,
    val saltKey: String,
)

data class MedicationTimelineSegment(
    val saltKey: String,
    val displayName: String,
    val start: LocalDate,
    val end: LocalDate,
    val doseLabel: String,
    val planId: String,
)

/** Medication change markers and timeline segments from explicit MedicationPlan history only. */
object MedicationTimeline {
    fun markers(plans: List<MedicationPlan>, medicines: List<Medicine>, personId: String): List<MedicationTimelineMarker> {
        val visible = plans.filter { it.personId == personId && it.audit.deletedAt == null }
        val saltOf = saltResolver(medicines)
        return visible.flatMap { plan ->
            val start = parseDate(plan.startDate) ?: return@flatMap emptyList()
            val doseLabel = "${LabNumbers.format(plan.doseAmount)} ${plan.doseUnit}"
            val salt = saltOf(plan)
            val predecessor = visible.firstOrNull { it.replacedByPlanId == plan.id }
            buildList {
                if (predecessor != null) {
                    add(MedicationTimelineMarker(start, "${plan.label} dose → $doseLabel", MedicationTimelineEventKind.DOSE_CHANGED, plan.id, salt))
                } else {
                    add(MedicationTimelineMarker(start, "${plan.label} started · $doseLabel", MedicationTimelineEventKind.STARTED, plan.id, salt))
                }
                if (plan.replacedByPlanId == null) {
                    parseDate(plan.endDate)?.let { end ->
                        add(MedicationTimelineMarker(end, "${plan.label} ended", MedicationTimelineEventKind.ENDED, plan.id, salt))
                    }
                }
            }
        }.sortedWith(compareBy<MedicationTimelineMarker> { it.date }.thenBy { it.label })
    }

    fun segments(
        plans: List<MedicationPlan>,
        medicines: List<Medicine>,
        personId: String,
        today: LocalDate = LocalDate.now(),
    ): List<MedicationTimelineSegment> {
        val visible = plans.filter { it.personId == personId && it.audit.deletedAt == null }
        val saltOf = saltResolver(medicines)
        return visible.mapNotNull { plan ->
            val start = parseDate(plan.startDate) ?: return@mapNotNull null
            val end = parseDate(plan.endDate) ?: if (plan.active) today else start
            MedicationTimelineSegment(
                saltKey = saltOf(plan),
                displayName = plan.label,
                start = start,
                end = end.coerceAtLeast(start),
                doseLabel = "${LabNumbers.format(plan.doseAmount)} ${plan.doseUnit}",
                planId = plan.id,
            )
        }.sortedWith(compareBy<MedicationTimelineSegment> { it.start }.thenBy { it.displayName })
    }

    fun markersInRange(markers: List<MedicationTimelineMarker>, first: LocalDate, last: LocalDate): List<MedicationTimelineMarker> =
        markers.filter { it.date in first..last }

    fun segmentsInRange(segments: List<MedicationTimelineSegment>, first: LocalDate, last: LocalDate): List<MedicationTimelineSegment> =
        segments.filter { it.end >= first && it.start <= last }

    private fun saltResolver(medicines: List<Medicine>): (MedicationPlan) -> String = { plan ->
        medicines.firstOrNull { it.id == plan.medicineId && it.audit.deletedAt == null }
            ?.salt?.takeIf { it.isNotBlank() } ?: plan.label
    }

    private fun parseDate(value: String?): LocalDate? = value?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
}
