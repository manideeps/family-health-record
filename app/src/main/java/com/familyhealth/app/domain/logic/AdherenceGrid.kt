package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.DoseEvent
import com.familyhealth.app.domain.model.MedicationPlan
import com.familyhealth.app.domain.model.ScheduleType
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** One cell of the adherence grid (DESIGN-V3 R-11). [NONE] is not scheduled, or not yet due. */
enum class AdherenceCellState { TAKEN, MISSED, SKIPPED, NONE }

/**
 * Adherence as the Medicines card draws it. A [WEEKLY] grid has one cell per week for the last [WEEKLY_CELLS]
 * weeks; a [DAILY] grid has [DAILY_WEEKS] rows of 7 cells that start on Monday, ending with the current week
 * (days after today are [AdherenceCellState.NONE]). Counts cover exactly the cells shown.
 */
data class AdherenceGridModel(
    val layout: Layout,
    val cells: List<AdherenceCellState>,
    val scheduled: Int,
    val taken: Int,
    val skipped: Int,
    val missed: Int,
) {
    enum class Layout { DAILY, WEEKLY }

    val periodWeeks: Int get() = if (layout == Layout.WEEKLY) AdherenceGrid.WEEKLY_CELLS else AdherenceGrid.DAILY_WEEKS
}

object AdherenceGrid {
    const val DAILY_WEEKS = 4
    const val WEEKLY_CELLS = 12

    /** Weekly plans get one cell per week; every other scheduled plan gets one cell per day. */
    fun layoutFor(plan: MedicationPlan): AdherenceGridModel.Layout =
        if (plan.scheduleType == ScheduleType.WEEKLY) AdherenceGridModel.Layout.WEEKLY else AdherenceGridModel.Layout.DAILY

    fun build(plan: MedicationPlan, events: List<DoseEvent>, now: Instant, zone: ZoneId): AdherenceGridModel {
        val layout = layoutFor(plan)
        val weeks = if (layout == AdherenceGridModel.Layout.WEEKLY) WEEKLY_CELLS else DAILY_WEEKS
        val today = now.atZone(zone).toLocalDate()
        val firstMonday = today.with(DayOfWeek.MONDAY).minusWeeks(weeks - 1L)
        val windowDays = ChronoUnit.DAYS.between(firstMonday, today).toInt() + 1
        val report = MedicationAdherence.report(plan, events, windowDays, now, zone)

        fun state(days: List<AdherenceDay>): AdherenceCellState {
            val scheduled = days.sumOf(AdherenceDay::scheduled)
            return when {
                scheduled == 0 -> AdherenceCellState.NONE
                days.sumOf(AdherenceDay::missed) > 0 -> AdherenceCellState.MISSED
                days.sumOf(AdherenceDay::skipped) > 0 -> AdherenceCellState.SKIPPED
                else -> AdherenceCellState.TAKEN
            }
        }

        val cells = if (layout == AdherenceGridModel.Layout.DAILY) {
            (0 until weeks * 7).map { index -> report.daily.getOrNull(index)?.let { state(listOf(it)) } ?: AdherenceCellState.NONE }
        } else {
            (0 until weeks).map { week -> state(report.daily.drop(week * 7).take(7)) }
        }
        return AdherenceGridModel(layout, cells, report.scheduledTotal, report.taken, report.skipped, report.missed)
    }
}
