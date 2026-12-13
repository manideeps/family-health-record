package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.DoseAction
import com.familyhealth.app.domain.model.DoseEvent
import com.familyhealth.app.domain.model.MedicationPlan
import com.familyhealth.app.domain.model.ScheduleType
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Today-screen adherence derived only from explicit dose events; review/backfill never create inputs. */
object TodayAdherence {
    const val SNAPSHOT_DAYS = 7
    const val MAX_SNAPSHOT_PLANS = 4

    data class DoseProgress(
        val scheduled: Int,
        val taken: Int,
        val skipped: Int,
    ) {
        val pending: Int get() = (scheduled - taken - skipped).coerceAtLeast(0)

        val headline: String
            get() = when {
                scheduled == 0 -> ""
                taken == scheduled -> "All $scheduled doses logged today"
                else -> "$taken of $scheduled doses logged today"
            }

        val detail: String
            get() = buildString {
                if (skipped > 0) append("$skipped skipped")
                if (pending > 0) {
                    if (isNotEmpty()) append(" · ")
                    append("$pending still due")
                }
            }
    }

    data class PlanSnapshot(
        val plan: MedicationPlan,
        val personName: String,
        val sparkline: PlanAdherenceSparkline,
    )

    fun doseProgress(
        plans: List<MedicationPlan>,
        events: List<DoseEvent>,
        now: Instant,
        zoneId: ZoneId,
    ): DoseProgress {
        val scheduledPlans = plans.filter { it.active && it.scheduleType != ScheduleType.AS_NEEDED }
        if (scheduledPlans.isEmpty()) return DoseProgress(0, 0, 0)
        val dayStart = now.atZone(zoneId).toLocalDate().atStartOfDay(zoneId).toInstant()
        val dayEnd = dayStart.plus(1, ChronoUnit.DAYS)
        val slots = scheduledPlans.flatMap { plan ->
            MedicationSchedule.occurrences(plan, dayStart, dayEnd, zoneId).map { it.at.toEpochMilli() }
        }
        if (slots.isEmpty()) return DoseProgress(0, 0, 0)
        val slotSet = slots.toSet()
        val terminalBySlot = events.asSequence()
            .filter { it.scheduledAt != null && it.scheduledAt in slotSet }
            .filter { it.action == DoseAction.TAKEN || it.action == DoseAction.SKIPPED }
            .groupBy { requireNotNull(it.scheduledAt) }
            .mapValues { (_, values) -> values.maxWith(compareBy<DoseEvent> { it.loggedAt }.thenBy { it.id }) }
        val taken = terminalBySlot.values.count { it.action == DoseAction.TAKEN }
        val skipped = terminalBySlot.values.count { it.action == DoseAction.SKIPPED }
        return DoseProgress(slots.size, taken, skipped)
    }

    fun planSnapshots(
        plans: List<MedicationPlan>,
        events: List<DoseEvent>,
        people: Map<String, String>,
        now: Instant,
        zoneId: ZoneId,
        selectedPersonId: String?,
        days: Int = SNAPSHOT_DAYS,
        limit: Int = MAX_SNAPSHOT_PLANS,
    ): Pair<List<PlanSnapshot>, Int> {
        val eligible = plans.filter { plan ->
            plan.active &&
                plan.scheduleType != ScheduleType.AS_NEEDED &&
                (selectedPersonId == null || plan.personId == selectedPersonId)
        }.sortedWith(compareBy({ people[it.personId].orEmpty() }, { it.label }))
        val snapshots = eligible.take(limit).map { plan ->
            PlanSnapshot(
                plan = plan,
                personName = people[plan.personId].orEmpty().ifBlank { "Household member" },
                sparkline = AdherenceSparkline.build(
                    plan,
                    events.filter { it.planId == plan.id && it.personId == plan.personId },
                    days,
                    now,
                    zoneId,
                ),
            )
        }
        return snapshots to eligible.size
    }
}
