package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.DoseAction
import com.familyhealth.app.domain.model.DoseEvent
import com.familyhealth.app.domain.model.MedicationPlan
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class AdherenceDay(
    val date: LocalDate,
    val scheduled: Int,
    val taken: Int,
    val skipped: Int,
    val missed: Int,
)

data class AdherenceLog(
    val event: DoseEvent,
    /** False for explicit manual/PRN logs; these remain visible but do not alter scheduled adherence. */
    val scheduled: Boolean,
)

data class AdherenceSummary(
    val windowStart: LocalDate,
    val windowEnd: LocalDate,
    val scheduledTotal: Int,
    val taken: Int,
    val skipped: Int,
    val missed: Int,
    val daily: List<AdherenceDay>,
    val recentLogs: List<AdherenceLog>,
)

object MedicationAdherence {
    fun report(
        plan: MedicationPlan,
        events: List<DoseEvent>,
        days: Int,
        now: Instant,
        zoneId: ZoneId,
    ): AdherenceSummary {
        require(days > 0) { "Adherence window must contain at least one day" }
        val endDate = now.atZone(zoneId).toLocalDate()
        val startDate = endDate.minusDays(days.toLong() - 1)
        val from = startDate.atStartOfDay(zoneId).toInstant()
        val occurrences = if (!plan.active && plan.endDate == null) emptyList() else MedicationSchedule.occurrences(
            plan.copy(active = true), from, now.plusNanos(1), zoneId,
        ).filter { !it.at.isAfter(now) }
        val occurrenceMillis = occurrences.associateBy { it.at.toEpochMilli() }
        val relevant = events.asSequence()
            .filter { it.planId == plan.id && it.personId == plan.personId }
            .filter { !Instant.ofEpochMilli(it.loggedAt).isAfter(now) }
            .filter { event ->
                val date = Instant.ofEpochMilli(event.scheduledAt ?: event.loggedAt).atZone(zoneId).toLocalDate()
                !date.isBefore(startDate) && !date.isAfter(endDate)
            }
            .toList()
        val terminalBySlot = relevant.asSequence()
            .filter { it.action != DoseAction.SNOOZED && it.scheduledAt?.let(occurrenceMillis::containsKey) == true }
            .groupBy { requireNotNull(it.scheduledAt) }
            .mapValues { (_, values) -> values.maxWith(compareBy<DoseEvent> { it.loggedAt }.thenBy { it.id }) }

        val daily = (0 until days).map { offset ->
            val date = startDate.plusDays(offset.toLong())
            val slots = occurrences.filter { it.at.atZone(zoneId).toLocalDate() == date }
            val terminal = slots.mapNotNull { terminalBySlot[it.at.toEpochMilli()] }
            val taken = terminal.count { it.action == DoseAction.TAKEN }
            val skipped = terminal.count { it.action == DoseAction.SKIPPED }
            AdherenceDay(date, slots.size, taken, skipped, slots.size - taken - skipped)
        }
        val selectedTerminalIds = terminalBySlot.values.mapTo(mutableSetOf(), DoseEvent::id)
        val logs = relevant.asSequence()
            .filter { it.action != DoseAction.SNOOZED }
            .filter { event -> event.scheduledAt?.let(occurrenceMillis::containsKey) != true || event.id in selectedTerminalIds }
            .sortedWith(compareByDescending<DoseEvent> { it.loggedAt }.thenByDescending { it.id })
            .map { AdherenceLog(it, it.scheduledAt?.let(occurrenceMillis::containsKey) == true) }
            .toList()
        return AdherenceSummary(
            startDate,
            endDate,
            daily.sumOf(AdherenceDay::scheduled),
            daily.sumOf(AdherenceDay::taken),
            daily.sumOf(AdherenceDay::skipped),
            daily.sumOf(AdherenceDay::missed),
            daily,
            logs,
        )
    }
}
