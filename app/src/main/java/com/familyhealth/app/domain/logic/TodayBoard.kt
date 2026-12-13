package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.DoseAction
import com.familyhealth.app.domain.model.DoseEvent
import com.familyhealth.app.domain.model.InventoryItem
import com.familyhealth.app.domain.model.MedicationPlan
import com.familyhealth.app.domain.model.ScheduleType
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * What the Today tab shows for doses (DESIGN-V3 R-3). The screen only presents this: which scheduled
 * doses are overdue, due now, later today or already logged, the next dose once everything is logged,
 * and which medicines are running low. It reads recorded dose events and never creates any.
 */
object TodayBoard {
    /** A dose within this long before its slot is "due now" rather than "later today". */
    val DUE_LEAD: Duration = Duration.ofMinutes(30)

    /** A dose stays "due now" for this long after its slot; after that it is overdue. */
    val DUE_GRACE: Duration = Duration.ofMinutes(60)

    private const val NEXT_DOSE_HORIZON_DAYS = 8L

    enum class Phase { OVERDUE, DUE_NOW, LATER }

    /** One scheduled slot of one plan today. [terminal] is the taken or skipped event that closed it, if any. */
    data class Dose(val plan: MedicationPlan, val scheduled: ScheduledDose, val terminal: DoseEvent?) {
        val scheduledAt: Long get() = scheduled.at.toEpochMilli()
        val isLogged: Boolean get() = terminal != null
    }

    data class Board(
        val overdue: List<Dose>,
        val dueNow: List<Dose>,
        val later: List<Dose>,
        /** Doses already taken or skipped today, in slot order. */
        val logged: List<Dose>,
    ) {
        val taken: List<Dose> get() = logged.filter { it.terminal?.action == DoseAction.TAKEN }
        val skipped: List<Dose> get() = logged.filter { it.terminal?.action == DoseAction.SKIPPED }
        val pendingCount: Int get() = overdue.size + dueNow.size + later.size

        /** Every scheduled dose today is logged (or there were none). */
        val isAllClear: Boolean get() = pendingCount == 0
        val totalCount: Int get() = pendingCount + logged.size
    }

    fun board(
        plans: List<MedicationPlan>,
        events: List<DoseEvent>,
        now: Instant,
        zone: ZoneId,
        personId: String? = null,
    ): Board {
        val dayStart = now.atZone(zone).toLocalDate().atStartOfDay(zone).toInstant()
        val dayEnd = now.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant()
        val doses = scheduledPlans(plans, personId).flatMap { plan ->
            MedicationSchedule.occurrences(plan, dayStart, dayEnd, zone).map { dose(plan, it, events) }
        }.sortedWith(compareBy({ it.scheduled.at }, { it.plan.label }, { it.plan.id }))
        val (logged, pending) = doses.partition { it.isLogged }
        val byPhase = pending.groupBy { phase(it, now) }
        return Board(
            overdue = byPhase[Phase.OVERDUE].orEmpty(),
            dueNow = byPhase[Phase.DUE_NOW].orEmpty(),
            later = byPhase[Phase.LATER].orEmpty(),
            logged = logged,
        )
    }

    fun phase(dose: Dose, now: Instant): Phase = when {
        dose.scheduled.at.isBefore(now.minus(DUE_GRACE)) -> Phase.OVERDUE
        dose.scheduled.at.isAfter(now.plus(DUE_LEAD)) -> Phase.LATER
        else -> Phase.DUE_NOW
    }

    /** The first scheduled dose from [now] on that is not yet logged, looking a little over a week ahead (weekly plans). */
    fun nextDose(
        plans: List<MedicationPlan>,
        events: List<DoseEvent>,
        now: Instant,
        zone: ZoneId,
        personId: String? = null,
    ): Dose? = scheduledPlans(plans, personId).flatMap { plan ->
        MedicationSchedule.occurrences(plan, now, now.plus(Duration.ofDays(NEXT_DOSE_HORIZON_DAYS)), zone)
            .map { dose(plan, it, events) }
    }.filterNot { it.isLogged }
        .minWithOrNull(compareBy({ it.scheduled.at }, { it.plan.label }, { it.plan.id }))

    /** Stock at or below its own low-stock threshold, with the days left, for the scoped person or everyone. */
    fun lowStock(
        inventory: List<InventoryItem>,
        plans: List<MedicationPlan>,
        personId: String? = null,
    ): List<Pair<InventoryItem, Double>> = inventory
        .filter { personId == null || it.personId == personId }
        .mapNotNull { item ->
            InventoryCalculations.daysLeft(item, plans)?.takeIf { it <= item.lowStockDays }?.let { item to it }
        }
        .sortedBy { it.second }

    private fun scheduledPlans(plans: List<MedicationPlan>, personId: String?): List<MedicationPlan> = plans.filter {
        it.active && it.scheduleType != ScheduleType.AS_NEEDED && (personId == null || it.personId == personId)
    }

    private fun dose(plan: MedicationPlan, scheduled: ScheduledDose, events: List<DoseEvent>): Dose {
        val at = scheduled.at.toEpochMilli()
        val terminal = events
            .filter { it.planId == plan.id && it.scheduledAt == at && (it.action == DoseAction.TAKEN || it.action == DoseAction.SKIPPED) }
            .maxWithOrNull(compareBy<DoseEvent> { it.loggedAt }.thenBy { it.id })
        return Dose(plan, scheduled, terminal)
    }
}
