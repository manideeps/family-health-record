package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.MedicationPlan
import java.time.LocalDate

/**
 * Repairs `active` flags written by the replaced-plan bug fixed in a3b8db1, which stored the
 * inverse of the intended value. Selection only; the repository writes the rows.
 *
 * - A: replaced by a plan that has already started, but still `active`: it has ended, so clear the flag.
 * - B: replaced by a future plan, but already inactive: it runs until its end date, so restore the flag.
 *   Only rows whose end date matches what a replacement would have written are restored.
 */
object PlanRepairRules {
    data class Repair(val planId: String, val active: Boolean)

    fun repairs(plans: List<MedicationPlan>, today: LocalDate): List<Repair> {
        val byId = plans.filter { it.audit.deletedAt == null }.associateBy { it.id }
        return byId.values.mapNotNull { plan ->
            val replacement = plan.replacedByPlanId?.let(byId::get) ?: return@mapNotNull null
            val effective = parse(replacement.startDate) ?: return@mapNotNull null
            when {
                plan.active && !effective.isAfter(today) -> Repair(plan.id, active = false)
                !plan.active && effective.isAfter(today) && endsBeforeReplacement(plan, effective) -> Repair(plan.id, active = true)
                else -> null
            }
        }
    }

    private fun endsBeforeReplacement(plan: MedicationPlan, effective: LocalDate): Boolean {
        val start = parse(plan.startDate) ?: return false
        val end = plan.endDate?.let(::parse) ?: return false
        return end == PlanRevisionRules.previousEndDate(start, effective)
    }

    private fun parse(raw: String): LocalDate? = runCatching { LocalDate.parse(raw) }.getOrNull()
}
