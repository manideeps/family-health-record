package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.DoseAction
import com.familyhealth.app.domain.model.DoseEvent
import com.familyhealth.app.domain.model.MedicationPlan
import com.familyhealth.app.domain.model.ScheduleType
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** DESIGN-V3 R-11: daily plans are week rows of 7 starting Monday, weekly plans are 12 cells, one per week. */
class AdherenceGridTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    // Wednesday 16 Sep 2026, 17:30 local: this week's 08:00 slot has passed.
    private val now = Instant.parse("2026-09-16T12:00:00Z")
    private val audit = AuditStamp(1, 1, "test")

    private fun plan(
        schedule: ScheduleType = ScheduleType.DAILY, days: List<Int> = emptyList(), start: String = "2026-01-01",
    ) = MedicationPlan(
        "plan", "person", medicineId = "medicine", label = "Recorded medicine", doseAmount = 1.0, doseUnit = "tablet",
        scheduleType = schedule, times = listOf("08:00"), daysOfWeek = days, startDate = start, audit = audit,
    )

    private fun slot(date: String) = LocalDate.parse(date).atTime(8, 0).atZone(zone).toInstant().toEpochMilli()

    private fun event(date: String, action: DoseAction) = slot(date).let { at ->
        DoseEvent("e-$date-$action", "plan", "person", at, at + 60_000, action, 1.0, "device", "Tester", idempotencyKey = "e-$date-$action")
    }

    @Test fun dailyPlanIsFourWeekRowsEndingWithTheCurrentWeekAndFutureDaysAreEmpty() {
        val grid = AdherenceGrid.build(plan(), emptyList(), now, zone)
        assertEquals(AdherenceGridModel.Layout.DAILY, grid.layout)
        assertEquals(28, grid.cells.size)
        // Monday 24 Aug .. Wednesday 16 Sep are 24 days, all scheduled and not logged.
        assertEquals(24, grid.scheduled)
        assertEquals(24, grid.missed)
        assertEquals(AdherenceCellState.MISSED, grid.cells[0])
        assertEquals(AdherenceCellState.MISSED, grid.cells[23])
        assertEquals(List(4) { AdherenceCellState.NONE }, grid.cells.subList(24, 28))
    }

    @Test fun takenAndSkippedDosesColourTheirOwnDaysOnly() {
        val grid = AdherenceGrid.build(
            plan(), listOf(event("2026-09-16", DoseAction.TAKEN), event("2026-09-15", DoseAction.SKIPPED)), now, zone,
        )
        assertEquals(AdherenceCellState.TAKEN, grid.cells[23])
        assertEquals(AdherenceCellState.SKIPPED, grid.cells[22])
        assertEquals(AdherenceCellState.MISSED, grid.cells[21])
        assertEquals(1, grid.taken)
        assertEquals(1, grid.skipped)
        assertEquals(22, grid.missed)
    }

    @Test fun daysTheMedicineIsNotScheduledAreEmptyNotMissed() {
        // Daily except Mondays: the first column of every week row is empty.
        val grid = AdherenceGrid.build(plan(days = listOf(2, 3, 4, 5, 6, 7)), emptyList(), now, zone)
        assertEquals(AdherenceCellState.NONE, grid.cells[0])
        assertEquals(AdherenceCellState.NONE, grid.cells[7])
        assertEquals(AdherenceCellState.MISSED, grid.cells[1])
        assertEquals(20, grid.scheduled)
    }

    @Test fun weeklyPlanIsTwelveCellsOneForEachWeek() {
        val taken = listOf(event("2026-09-16", DoseAction.TAKEN), event("2026-09-09", DoseAction.TAKEN))
        val grid = AdherenceGrid.build(plan(ScheduleType.WEEKLY, listOf(3), start = "2026-09-01"), taken, now, zone)
        assertEquals(AdherenceGridModel.Layout.WEEKLY, grid.layout)
        assertEquals(12, grid.cells.size)
        assertEquals(AdherenceCellState.TAKEN, grid.cells[11])
        assertEquals(AdherenceCellState.TAKEN, grid.cells[10])
        // The week of 31 Aug had a Wednesday 2 Sep dose that was never logged; earlier weeks predate the plan.
        assertEquals(AdherenceCellState.MISSED, grid.cells[9])
        assertEquals(AdherenceCellState.NONE, grid.cells[8])
        assertEquals(3, grid.scheduled)
        assertEquals(2, grid.taken)
        assertEquals(12, grid.periodWeeks)
    }

    @Test fun aWeeklyDoseNotYetDueThisWeekIsEmptyRatherThanMissed() {
        val grid = AdherenceGrid.build(plan(ScheduleType.WEEKLY, listOf(5), start = "2026-09-01"), emptyList(), now, zone)
        assertEquals(AdherenceCellState.NONE, grid.cells[11])
    }

    @Test fun layoutFollowsTheScheduleType() {
        assertEquals(AdherenceGridModel.Layout.WEEKLY, AdherenceGrid.layoutFor(plan(ScheduleType.WEEKLY, listOf(1))))
        assertEquals(AdherenceGridModel.Layout.DAILY, AdherenceGrid.layoutFor(plan(ScheduleType.DAILY)))
        assertEquals(AdherenceGridModel.Layout.DAILY, AdherenceGrid.layoutFor(plan(ScheduleType.EVERY_N_DAYS)))
    }
}
