package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.MedicationPlan
import com.familyhealth.app.domain.model.Medicine
import com.familyhealth.app.domain.model.ScheduleType
import java.util.Locale

/**
 * High-alert medicines (DESIGN-V3 §6). Matched by salt, never by brand or label, so "Folitrax"
 * and "MTX" entries are caught through their recorded salt. The UI never decides this itself.
 */
object HighAlertRules {
    /** Reviewed list of high-alert salts; each entry matches as a whole word inside the recorded salt. */
    private val HIGH_ALERT_SALTS = listOf("methotrexate")

    fun isHighAlertSalt(salt: String?): Boolean {
        val words = salt.orEmpty().lowercase(Locale.ROOT).split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
        return HIGH_ALERT_SALTS.any { it in words }
    }

    /**
     * Any schedule counts: a daily methotrexate plan is itself the classic dosing error, so it must be
     * at least as visible as the intended weekly one.
     */
    fun isHighAlert(medicine: Medicine?): Boolean = isHighAlertSalt(medicine?.salt)

    /**
     * The salt a Review row will be stored with: exactly the `Medicine.salt` that
     * `ReviewedExtractionMapper.toCommand` persists (a blank salt falls back to the name).
     */
    fun effectiveSalt(salt: String, name: String): String = salt.ifBlank { name }

    /** High-alert detection for a Review row, on the effective (to-be-stored) salt only. */
    fun isHighAlertReviewRow(salt: String, name: String): Boolean = isHighAlertSalt(effectiveSalt(salt, name))

    /**
     * The name says a high-alert medicine but the salt that will be stored does not (e.g. brand
     * "Methotrexate 7.5" with salt "folic acid"). Persisting that would silently drop the safeguards.
     */
    fun nameSaysHighAlertButSaltDoesNot(salt: String, name: String): Boolean =
        isHighAlertSalt(name) && !isHighAlertReviewRow(salt, name)

    /** ISO day numbers (1 = Monday) the plan is restricted to, or empty when it runs every day. */
    fun scheduledDays(plan: MedicationPlan): List<Int> = when {
        plan.scheduleType == ScheduleType.WEEKLY -> plan.daysOfWeek.filter { it in 1..7 }.distinct().sorted()
        plan.scheduleType == ScheduleType.DAILY && plan.daysOfWeek.distinct().size in 1..6 ->
            plan.daysOfWeek.filter { it in 1..7 }.distinct().sorted()
        else -> emptyList()
    }

    /** A high-alert plan taken every day is shown as a warning, never silently as routine. */
    fun isDailyHighAlert(plan: MedicationPlan, medicine: Medicine?): Boolean =
        isHighAlert(medicine) && plan.scheduleType == ScheduleType.DAILY && scheduledDays(plan).isEmpty()
}
