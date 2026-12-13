package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.Immunization
import com.familyhealth.app.domain.model.ImmunizationStatus
import java.time.LocalDate

object ImmunizationRules {
    fun preparedForUpsert(immunization: Immunization, dateOfBirth: String?, today: LocalDate = LocalDate.now()): Immunization {
        val code = immunization.code.trim()
        require(code.isNotEmpty()) { "Enter a vaccine name." }
        require(immunization.doseNumber >= 1) { "Dose number must be 1 or higher." }
        val matched = if (IapSchedule.isInstalled()) IapSchedule.matchScheduleEntry(code, immunization.doseNumber) else null
        val canonical = immunization.copy(code = matched?.code ?: code)
        val trimmedReason = canonical.skipReason?.trim()?.takeIf(String::isNotEmpty)
        val dob = dateOfBirth?.trim()?.takeIf(String::isNotEmpty)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        return when (canonical.status) {
            ImmunizationStatus.SKIPPED -> canonical.copy(
                skipReason = requireNotNull(trimmedReason) { "Skip reason is required" },
                dateGiven = null,
            )
            ImmunizationStatus.GIVEN -> {
                val dateGiven = requireNotNull(canonical.dateGiven?.trim()?.takeIf(String::isNotEmpty)) {
                    "Date given is required"
                }
                val givenDate = runCatching { LocalDate.parse(dateGiven) }.getOrElse {
                    error("Use a valid date given, for example 2026-09-17.")
                }
                require(!givenDate.isAfter(today)) { "Date given cannot be in the future" }
                dob?.let { require(!givenDate.isBefore(it)) { "Date given cannot be before date of birth" } }
                canonical.copy(
                    skipReason = null,
                    dateGiven = dateGiven,
                    dueDate = canonical.dueDate.trim().ifBlank { dateGiven },
                    brand = canonical.brand?.trim()?.takeIf(String::isNotEmpty),
                    batchNumber = canonical.batchNumber?.trim()?.takeIf(String::isNotEmpty),
                    site = canonical.site?.trim()?.takeIf(String::isNotEmpty),
                    reactionNotes = canonical.reactionNotes?.trim()?.takeIf(String::isNotEmpty),
                )
            }
            ImmunizationStatus.DUE, ImmunizationStatus.OVERDUE -> {
                val due = runCatching { LocalDate.parse(canonical.dueDate.trim()) }.getOrElse {
                    error("Use a valid due date, for example 2026-09-17.")
                }
                dob?.let { require(!due.isBefore(it)) { "Due date cannot be before date of birth" } }
                val status = if (matched != null && dob != null) {
                    IapSchedule.scheduleStatus(due, matched.dueAgeDaysMax, dob, today)
                } else if (today.isAfter(due.plusDays(30))) {
                    ImmunizationStatus.OVERDUE
                } else {
                    ImmunizationStatus.DUE
                }
                canonical.copy(skipReason = null, dateGiven = null, dueDate = due.toString(), status = status)
            }
        }
    }

    /** @deprecated use preparedForUpsert with dateOfBirth */
    fun preparedForUpsert(immunization: Immunization): Immunization =
        preparedForUpsert(immunization, dateOfBirth = null)
}
