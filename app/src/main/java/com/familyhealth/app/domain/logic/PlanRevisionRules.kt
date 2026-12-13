package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.MedicationPlan
import java.time.LocalDate
import java.time.LocalTime

/** Plan replacements are explicit user/review actions; backfill never creates active plans. */
object PlanRevisionRules {
    enum class Timing { SAME_DAY, PAST, FUTURE }

    fun parseEffectiveTime(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        LocalTime.parse(trimmed)
        return trimmed
    }

    fun validateEffectiveDate(previous: MedicationPlan, effectiveDate: LocalDate, today: LocalDate) {
        val previousStart = LocalDate.parse(previous.startDate)
        require(!effectiveDate.isBefore(previousStart)) { "Effective date cannot be before the previous plan started" }
        previous.endDate?.let { end ->
            require(!effectiveDate.isAfter(LocalDate.parse(end))) { "Effective date cannot be after the current plan ends" }
        }
    }

    fun timing(effectiveDate: LocalDate, today: LocalDate): Timing = when {
        effectiveDate.isAfter(today) -> Timing.FUTURE
        effectiveDate == today -> Timing.SAME_DAY
        else -> Timing.PAST
    }

    fun previousEndDate(previousStart: LocalDate, effectiveDate: LocalDate): LocalDate =
        if (!effectiveDate.isAfter(previousStart)) effectiveDate else effectiveDate.minusDays(1)

    fun endsPreviousImmediately(timing: Timing): Boolean = timing != Timing.FUTURE

    fun dismissPreviousReminders(timing: Timing): Boolean = timing != Timing.FUTURE

    fun transferInventoryImmediately(timing: Timing): Boolean = timing != Timing.FUTURE
}
