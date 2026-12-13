package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import java.time.LocalDate
import java.time.LocalTime

/** Validates clinician-written manual plans before repository writes. Review/backfill paths stay separate. */
object MedicationPlanAuthoring {
    data class TaperStepDraft(val doseAmount: Double, val days: Int)

    fun parseTimes(raw: String): List<String> {
        val values = raw.split(',').map(String::trim).filter(String::isNotBlank)
        require(values.isNotEmpty()) { "Enter at least one time, for example 08:00." }
        values.forEach { LocalTime.parse(it) }
        return values
    }

    fun taperStepsFromStart(startDate: LocalDate, drafts: List<TaperStepDraft>): List<TaperStep> {
        require(drafts.isNotEmpty()) { "Enter at least one taper step." }
        drafts.forEach { draft ->
            require(draft.days > 0) { "Each taper step needs a positive number of days." }
            require(draft.doseAmount.isFinite() && draft.doseAmount > 0.0) { "Each taper step needs a positive dose." }
        }
        var cursor = startDate
        return drafts.map { draft ->
            val step = TaperStep(cursor.toString(), draft.doseAmount, draft.days)
            cursor = cursor.plusDays(draft.days.toLong())
            step
        }
    }

    fun courseEndDate(startDate: LocalDate, durationDays: Int): String {
        require(durationDays > 0) { "Course length must be at least one day." }
        return startDate.plusDays(durationDays.toLong() - 1).toString()
    }

    fun preparedManualPlan(
        personId: String,
        medicineId: String,
        planId: String,
        label: String,
        doseAmount: Double,
        doseUnit: String,
        scheduleType: ScheduleType,
        timesRaw: String,
        weekdayNumber: Int?,
        everyNDays: Int?,
        courseDurationDays: Int?,
        taperDrafts: List<TaperStepDraft>,
        instructions: String,
        startDate: LocalDate,
        audit: AuditStamp,
        doseMgPerKg: Double? = null,
        concentrationMgPerMl: Double? = null,
        weightDoseDoctorName: String? = null,
        weightDoseNoteDate: String? = null,
        personIsChild: Boolean = false,
    ): MedicationPlan {
        require(label.isNotBlank()) { "Medicine name is required." }
        require(doseAmount.isFinite() && doseAmount > 0.0) { "Enter a positive dose amount." }
        require(doseUnit.isNotBlank()) { "Dose unit is required." }
        val times = when (scheduleType) {
            ScheduleType.AS_NEEDED -> emptyList()
            else -> parseTimes(timesRaw)
        }
        val daysOfWeek = when (scheduleType) {
            ScheduleType.WEEKLY -> listOf(requireNotNull(weekdayNumber) { "Choose a weekday using MON–SUN." })
            else -> emptyList()
        }
        val every = when (scheduleType) {
            ScheduleType.EVERY_N_DAYS -> requireNotNull(everyNDays?.takeIf { it > 0 }) { "Every-N-days schedules need a positive interval." }
            else -> null
        }
        val endDate = when (scheduleType) {
            ScheduleType.COURSE -> courseEndDate(startDate, requireNotNull(courseDurationDays?.takeIf { it > 0 }) { "Enter how many days the course lasts." })
            else -> null
        }
        val taperSteps = when (scheduleType) {
            ScheduleType.TAPER -> taperStepsFromStart(startDate, taperDrafts)
            else -> emptyList()
        }
        if (scheduleType == ScheduleType.WEEKLY) require(daysOfWeek.all { it in 1..7 })
        WeightBasedDoseHelper.validateDraft(
            scheduleType,
            personIsChild,
            doseMgPerKg,
            concentrationMgPerMl,
            weightDoseDoctorName,
            weightDoseNoteDate,
        )
        val displayDose = if (scheduleType == ScheduleType.TAPER) taperSteps.first().doseAmount else doseAmount
        return MedicationPlan(
            id = planId,
            personId = personId,
            medicineId = medicineId,
            label = label.trim(),
            doseAmount = displayDose,
            doseUnit = doseUnit.trim(),
            scheduleType = scheduleType,
            times = times,
            daysOfWeek = daysOfWeek,
            everyNDays = every,
            startDate = startDate.toString(),
            endDate = endDate,
            taperSteps = taperSteps,
            instructions = instructions.trim(),
            doseMgPerKg = doseMgPerKg,
            concentrationMgPerMl = concentrationMgPerMl,
            weightDoseDoctorName = weightDoseDoctorName?.trim()?.ifBlank { null },
            weightDoseNoteDate = weightDoseNoteDate?.trim()?.ifBlank { null },
            audit = audit,
        )
    }

    fun preparedReplacementPlan(
        previous: MedicationPlan,
        replacementId: String,
        doseAmount: Double,
        times: List<String>,
        daysOfWeek: List<Int>,
        everyNDays: Int?,
        courseDurationDays: Int?,
        taperDrafts: List<TaperStepDraft>,
        effectiveDate: LocalDate,
        today: LocalDate,
        effectiveTime: String? = null,
        audit: AuditStamp,
    ): MedicationPlan {
        require(doseAmount.isFinite() && doseAmount > 0.0) { "Enter a positive dose amount." }
        PlanRevisionRules.validateEffectiveDate(previous, effectiveDate, today)
        val parsedEffectiveTime = PlanRevisionRules.parseEffectiveTime(effectiveTime)
        val taperSteps = when (previous.scheduleType) {
            ScheduleType.TAPER -> taperStepsFromStart(effectiveDate, taperDrafts)
            else -> emptyList()
        }
        val endDate = when (previous.scheduleType) {
            ScheduleType.COURSE -> courseEndDate(effectiveDate, requireNotNull(courseDurationDays?.takeIf { it > 0 }) { "Enter how many days the course lasts." })
            else -> previous.endDate
        }
        val displayDose = if (previous.scheduleType == ScheduleType.TAPER) taperSteps.first().doseAmount else doseAmount
        return previous.copy(
            id = replacementId,
            doseAmount = displayDose,
            times = times,
            daysOfWeek = daysOfWeek,
            everyNDays = everyNDays ?: previous.everyNDays,
            startDate = effectiveDate.toString(),
            endDate = endDate,
            effectiveTime = parsedEffectiveTime,
            taperSteps = if (previous.scheduleType == ScheduleType.TAPER) taperSteps else previous.taperSteps,
            active = true,
            replacedByPlanId = null,
            inventoryItemId = if (PlanRevisionRules.transferInventoryImmediately(PlanRevisionRules.timing(effectiveDate, today))) {
                previous.inventoryItemId
            } else {
                null
            },
            audit = audit,
        )
    }
}
