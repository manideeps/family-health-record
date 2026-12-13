package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.MedicationPlan
import com.familyhealth.app.domain.model.Medicine

/**
 * The one-time "check the weekday" prompt for existing weekly high-alert plans (DESIGN-V3 §6, P-5).
 *
 * Until the Add-medicine weekday field stopped being prefilled with "MON", a stored weekly methotrexate plan
 * could carry the wrong day, and the off-day guard, widget and Today all trust `plan.daysOfWeek`. So each such
 * plan is shown once for the family to confirm against the prescription. A confirmation belongs to the plan
 * **and** the days it was confirmed for, so changing the days asks again. Daily high-alert plans are not
 * asked here: they already carry their own warning (`HighAlertRules.isDailyHighAlert`).
 */
object WeekdayCheckRules {
    /** A plan that needs its weekday confirmed, with the days it is currently restricted to (ISO, 1 = Monday). */
    data class Item(val plan: MedicationPlan, val medicine: Medicine?, val days: List<Int>) {
        val key: String get() = confirmationKey(plan.id, days)
    }

    /** `planId:2` for Tuesdays, `planId:1,4` for Mondays and Thursdays. */
    fun confirmationKey(planId: String, days: Collection<Int>): String =
        "$planId:" + days.filter { it in 1..7 }.distinct().sorted().joinToString(",")

    /**
     * Active high-alert plans restricted to particular days whose current days are not in [confirmed]
     * (the keys from [confirmationKey]). A plan whose medicine is unknown is never high-alert, so it never asks.
     */
    fun plansNeedingCheck(
        plans: List<MedicationPlan>,
        medicines: Map<String, Medicine>,
        confirmed: Set<String>,
    ): List<Item> = plans.mapNotNull { plan ->
        if (!plan.active) return@mapNotNull null
        val medicine = medicines[plan.medicineId]
        if (!HighAlertRules.isHighAlert(medicine)) return@mapNotNull null
        val days = HighAlertRules.scheduledDays(plan)
        if (days.isEmpty()) return@mapNotNull null
        Item(plan, medicine, days).takeIf { it.key !in confirmed }
    }
}
