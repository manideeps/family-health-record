package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class MedicationTimelineTest {
    private val audit = AuditStamp(1, 1, "test")

    private fun plan(
        id: String,
        start: String,
        end: String? = null,
        dose: Double = 15.0,
        active: Boolean = true,
        replacedBy: String? = null,
    ) = MedicationPlan(
        id = id,
        personId = "p",
        medicineId = "med-mtx",
        label = "Methotrexate",
        doseAmount = dose,
        doseUnit = "mg",
        scheduleType = ScheduleType.WEEKLY,
        daysOfWeek = listOf(7),
        times = listOf("20:00"),
        startDate = start,
        endDate = end,
        active = active,
        replacedByPlanId = replacedBy,
        audit = audit,
    )

    private val medicine = Medicine(
        id = "med-mtx",
        salt = "methotrexate",
        brandName = null,
        strength = "15 mg",
        form = MedicineForm.TABLET,
        unitPerDose = "tablet",
        audit = audit,
    )

    @Test fun startMarkerForNewPlan() {
        val markers = MedicationTimeline.markers(listOf(plan("a", "2026-08-01")), listOf(medicine), "p")
        assertEquals(1, markers.size)
        assertEquals(MedicationTimelineEventKind.STARTED, markers.single().kind)
        assertTrue(markers.single().label.contains("started"))
    }

    @Test fun doseChangeMarkerWhenReplaced() {
        val old = plan("old", "2026-08-01", end = "2026-09-14", active = false, replacedBy = "new")
        val newPlan = plan("new", "2026-09-15", dose = 20.0)
        val markers = MedicationTimeline.markers(listOf(old, newPlan), listOf(medicine), "p")
        assertEquals(MedicationTimelineEventKind.DOSE_CHANGED, markers.single { it.planId == "new" }.kind)
        assertNull(markers.singleOrNull { it.planId == "old" && it.kind == MedicationTimelineEventKind.ENDED })
    }

    @Test fun endMarkerWhenStoppedWithoutReplacement() {
        val stopped = plan("s", "2026-08-01", end = "2026-09-01", active = false)
        val markers = MedicationTimeline.markers(listOf(stopped), listOf(medicine), "p")
        assertEquals(MedicationTimelineEventKind.ENDED, markers.last().kind)
    }

    @Test fun markersInRangeClipsToChartWindow() {
        val markers = listOf(
            MedicationTimelineMarker(LocalDate.parse("2026-09-01"), "a", MedicationTimelineEventKind.STARTED, "1", "mtx"),
            MedicationTimelineMarker(LocalDate.parse("2026-10-01"), "b", MedicationTimelineEventKind.DOSE_CHANGED, "2", "mtx"),
        )
        val clipped = MedicationTimeline.markersInRange(markers, LocalDate.parse("2026-09-15"), LocalDate.parse("2026-09-30"))
        assertEquals(0, clipped.size)
    }

    @Test fun segmentsExtendActivePlansThroughToday() {
        val segments = MedicationTimeline.segments(
            listOf(plan("a", "2026-08-01")),
            listOf(medicine),
            "p",
            today = LocalDate.parse("2026-09-16"),
        )
        assertEquals(LocalDate.parse("2026-09-16"), segments.single().end)
    }

    @Test fun excludesOtherPeopleAndDeletedPlans() {
        val other = plan("x", "2026-08-01").copy(personId = "other")
        val deleted = plan("y", "2026-08-01").copy(audit = audit.copy(deletedAt = 2))
        assertTrue(MedicationTimeline.markers(listOf(other, deleted), listOf(medicine), "p").isEmpty())
    }
}
