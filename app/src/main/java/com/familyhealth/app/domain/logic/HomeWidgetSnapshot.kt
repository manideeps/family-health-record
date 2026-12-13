package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import com.familyhealth.app.integration.reminder.ReminderCopyBuilder
import com.familyhealth.app.integration.reminder.ReminderCopyText
import com.familyhealth.app.ui.design.Formatters
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * Home-widget content from confirmed records. This object only reads: it builds what the widgets show and never writes.
 * The Today's doses widget does log a dose (DESIGN-V3 R-7), but that write is made by `TakenDoseCallback` through the
 * repository's idempotent `logDose` after it re-validates the dose against the current plan and schedule. No widget
 * creates any other clinical row.
 */
object HomeWidgetSnapshot {
    /**
     * One scheduled dose slot. [planId], [scheduledAt] and [personId] identify the slot for the widget's Taken and Open
     * buttons; [scheduledAt] is exactly what a dose event's `scheduledAt` records. [highAlert] doses never get a one-tap
     * Taken (the app's full card and off-day guard handle them); [weekdayLine] spells out their schedule in words (P-5).
     */
    data class DoseLine(
        val label: String,
        val detail: String,
        val status: DoseLineStatus,
        val planId: String = "",
        val scheduledAt: Long = 0L,
        val personId: String = "",
        val highAlert: Boolean = false,
        val weekdayLine: String? = null,
    )

    /**
     * DUE is "due now" (from 30 minutes before the slot to 60 minutes after, `TodayBoard`); OVERDUE is later than that;
     * LATER is more than 30 minutes ahead. TAKEN and SKIPPED are logged.
     */
    enum class DoseLineStatus { OVERDUE, DUE, LATER, TAKEN, SKIPPED }

    data class TodayDoses(
        val personName: String,
        val progressHeadline: String,
        val progressDetail: String,
        val doses: List<DoseLine>,
        /** Doses beyond the lines shown. */
        val moreCount: Int = 0,
        /** A child's doses are "given" rather than "taken" (same wording rule as the Today tab). */
        val isChild: Boolean = false,
        val emptyMessage: String?,
        val demoLabel: String?,
    )

    data class EmergencyCard(
        val personName: String,
        val bloodGroupLine: String?,
        val allergyLines: List<String>,
        val conditionLines: List<String>,
        val medicineLines: List<String>,
        val contactLine: String?,
        val insuranceLine: String?,
        val notes: String?,
        val emptyMessage: String?,
        val demoLabel: String?,
    )

    fun todayDoses(
        personId: String?,
        people: List<Person>,
        activePlans: List<MedicationPlan>,
        doseEvents: List<DoseEvent>,
        now: Instant,
        zoneId: ZoneId,
        demoLabel: String?,
        maxLines: Int = 6,
        medicines: List<Medicine> = emptyList(),
        /** Wording for the high-alert weekday line; without it a high-alert dose is flagged but has no [DoseLine.weekdayLine]. */
        highAlertText: ReminderCopyText? = null,
        is24Hour: Boolean = false,
        locale: Locale = Locale.getDefault(),
    ): TodayDoses {
        val person = personId?.let { id -> people.firstOrNull { it.id == id } }
        if (person == null) {
            return TodayDoses(
                personName = "Choose a person",
                progressHeadline = "",
                progressDetail = "",
                doses = emptyList(),
                emptyMessage = "Add this widget again and pick who to show.",
                demoLabel = demoLabel,
            )
        }
        val scopedPlans = activePlans.filter { it.personId == person.id && it.scheduleType != ScheduleType.AS_NEEDED }
        val progress = TodayAdherence.doseProgress(scopedPlans, doseEvents, now, zoneId)
        // Overdue first, then due now, then later today, then what is already logged (TodayBoard's own windows).
        // The status words ("taken", "overdue") are the widget's to write, so [DoseLine.detail] is only "amount · time".
        val board = TodayBoard.board(scopedPlans, doseEvents, now, zoneId, person.id)
        val medicinesById = medicines.associateBy { it.id }
        fun line(dose: TodayBoard.Dose, status: DoseLineStatus): DoseLine {
            val plan = dose.plan
            val medicine = medicinesById[plan.medicineId]
            val time = Formatters.time(dose.scheduled.at.atZone(zoneId).toLocalTime(), is24Hour, locale)
            return DoseLine(
                label = plan.label,
                detail = "${formatAmount(dose.scheduled.amount, plan.doseUnit)} · $time",
                status = status,
                planId = plan.id,
                scheduledAt = dose.scheduledAt,
                personId = plan.personId,
                highAlert = HighAlertRules.isHighAlert(medicine),
                weekdayLine = highAlertText?.let { ReminderCopyBuilder.highAlertLine(plan, medicine, locale, it) },
            )
        }
        val ordered = board.overdue.map { line(it, DoseLineStatus.OVERDUE) } +
            board.dueNow.map { line(it, DoseLineStatus.DUE) } +
            board.later.map { line(it, DoseLineStatus.LATER) } +
            board.logged.map { line(it, if (it.terminal?.action == DoseAction.TAKEN) DoseLineStatus.TAKEN else DoseLineStatus.SKIPPED) }
        val lines = ordered.take(maxLines.coerceAtLeast(0))
        val emptyMessage = if (lines.isEmpty()) "No scheduled doses for today." else null
        return TodayDoses(
            personName = person.name,
            progressHeadline = progress.headline,
            progressDetail = progress.detail,
            doses = lines,
            moreCount = ordered.size - lines.size,
            isChild = person.isChildOverride == true,
            emptyMessage = emptyMessage,
            demoLabel = demoLabel,
        )
    }

    fun emergencyCard(
        personId: String?,
        people: List<Person>,
        allergies: List<Allergy>,
        conditions: List<HealthCondition>,
        demoLabel: String?,
        activePlans: List<MedicationPlan> = emptyList(),
        doctors: List<Doctor> = emptyList(),
        visits: List<Visit> = emptyList(),
        appointments: List<Appointment> = emptyList(),
        emergencyCards: List<EmergencyCardSettings> = emptyList(),
        emergencyContacts: List<EmergencyContact> = emptyList(),
        maxAllergyLines: Int = 4,
        maxConditionLines: Int = 3,
        maxMedicineLines: Int = 2,
    ): EmergencyCard {
        val person = personId?.let { id -> people.firstOrNull { it.id == id } }
        if (person == null) {
            return EmergencyCard(
                personName = "Choose a person",
                bloodGroupLine = null,
                allergyLines = emptyList(),
                conditionLines = emptyList(),
                medicineLines = emptyList(),
                contactLine = null,
                insuranceLine = null,
                notes = null,
                emptyMessage = "Add this widget again and pick who to show.",
                demoLabel = demoLabel,
            )
        }
        val snapshot = EmergencyCardContent.build(
            HealthState(
                people = people,
                allergies = allergies,
                conditions = conditions,
                activePlans = activePlans,
                doctors = doctors,
                visits = visits,
                appointments = appointments,
                emergencyCards = emergencyCards,
                emergencyContacts = emergencyContacts,
                demoLabel = demoLabel,
            ),
            person.id,
        )
        if (snapshot == null) {
            return EmergencyCard(
                personName = person.name,
                bloodGroupLine = null,
                allergyLines = emptyList(),
                conditionLines = emptyList(),
                medicineLines = emptyList(),
                contactLine = null,
                insuranceLine = null,
                notes = null,
                emptyMessage = "No emergency details recorded yet for ${person.name}.",
                demoLabel = demoLabel,
            )
        }
        val emptyMessage = if (
            snapshot.allergyLines.isEmpty() &&
            snapshot.conditionLines.isEmpty() &&
            snapshot.bloodGroupLine.isNullOrBlank() &&
            snapshot.medicineLines.isEmpty() &&
            snapshot.contactLines.isEmpty() &&
            snapshot.insuranceLine.isNullOrBlank() &&
            snapshot.extraNotes.isNullOrBlank()
        ) {
            "No emergency details recorded yet for ${person.name}."
        } else {
            null
        }
        return EmergencyCard(
            personName = snapshot.personName,
            bloodGroupLine = snapshot.bloodGroupLine,
            allergyLines = snapshot.allergyLines.take(maxAllergyLines),
            conditionLines = snapshot.conditionLines.take(maxConditionLines),
            medicineLines = snapshot.medicineLines.take(maxMedicineLines),
            contactLine = snapshot.contactLines.firstOrNull(),
            insuranceLine = snapshot.insuranceLine,
            notes = snapshot.extraNotes,
            emptyMessage = emptyMessage,
            demoLabel = demoLabel,
        )
    }

    private fun formatAmount(amount: Double, unit: String): String {
        val value = if (amount % 1.0 == 0.0) amount.toInt().toString() else "%.1f".format(Locale.US, amount)
        return "$value $unit"
    }
}
