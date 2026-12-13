package com.familyhealth.app.domain.review

import com.familyhealth.app.domain.logic.HighAlertRules
import com.familyhealth.app.domain.model.ScheduleType
import java.time.LocalDate
import java.time.LocalTime

/** Which part of the review a [ReviewBlocker] belongs to. */
enum class ReviewRowType { DOCUMENT, PERSON, MEDICINE, LAB, VITAL, GROWTH, VACCINE, BILL, VISIT }

/**
 * Stable identifiers for the reasons Confirm is not allowed yet. The UI maps each kind to one
 * reason line (see the UI notes in the slice 7 hand-off); the kinds never change meaning.
 */
enum class ReviewBlockerKind {
    DOCUMENT_DATE_INVALID,
    PERSON_NOT_CONFIRMED,
    MEDICINE_UNCHECKED,
    LAB_UNVERIFIED,
    VITAL_UNCHECKED,
    GROWTH_UNCHECKED,
    VACCINE_UNCHECKED,
    BILL_UNCHECKED,
    VISIT_UNCHECKED,
    MEDICINE_NAME_MISSING,

    /** The name says a high-alert medicine (e.g. methotrexate) but the salt that will be stored does not. */
    SALT_MISMATCH,
    TAPER_NOT_SUPPORTED,
    DOSE_INVALID,
    UNIT_MISSING,
    FREQUENCY_UNCLEAR,
    TIMES_MISSING,
    TIMES_INVALID,
    WEEKDAY_INVALID,

    /** A WEEKLY medicine with no weekday chosen. */
    WEEKDAY_MISSING,

    /** A daily frequency (OD, BD, ...) with 1-6 weekdays chosen: "daily" and "some days only" disagree. */
    FREQUENCY_DAYS_MISMATCH,
    DURATION_INVALID,
    COURSE_ENDED,

    /** A current high-alert medicine taken every day, not yet acknowledged. [ReviewBlocker.detail] is the frequency. */
    DAILY_HIGH_ALERT_UNACKNOWLEDGED,
}

/**
 * One reason Confirm is blocked. [rowIndex] is the index within the section's list (the medicine, lab,
 * vital or vaccine row), or -1 for blockers that are not about a specific row.
 */
data class ReviewBlocker(
    val kind: ReviewBlockerKind,
    val rowType: ReviewRowType,
    val rowIndex: Int = -1,
    val detail: String = "",
)

/**
 * Pure readiness rules for the Review screen. The UI enables Confirm only when [blockers] is empty and
 * shows the first blocker as the reason line. `ReviewedExtractionMapper.toCommand` keeps its own
 * `require`s as the backstop; a unit test asserts the two never drift apart.
 */
object ReviewReadiness {
    fun isPersonConfirmed(presentation: ReviewPresentation): Boolean =
        presentation.patientNameMatches.equals("true", ignoreCase = true)

    /**
     * A current (not history, not backfill) medicine whose stored salt is high-alert and that would run
     * every day. Includes WEEKLY with all seven weekdays, which is daily in effect. The salt is the
     * effective one ([HighAlertRules.isHighAlertReviewRow]), never the brand.
     */
    fun requiresDailyHighAlertAck(row: ReviewMedicineField, isBackfill: Boolean): Boolean {
        if (!row.makeCurrent || isBackfill) return false
        if (!HighAlertRules.isHighAlertReviewRow(row.salt, row.name)) return false
        val schedule = ReviewedExtractionMapper.scheduleFor(row.frequency) ?: return false
        val days = ReviewedExtractionMapper.weekdayNumbers(row.daysOfWeek).orEmpty().distinct()
        return when (schedule) {
            ScheduleType.DAILY -> days.size !in 1..6
            ScheduleType.WEEKLY -> days.size == 7
            else -> false
        }
    }

    /** "Every day" frequency (OD, BD, ..., DAILY) with 1-6 weekdays chosen: refused until made consistent. */
    fun dailyWithWeekdaySubset(schedule: ScheduleType, days: List<Int>): Boolean =
        schedule == ScheduleType.DAILY && days.distinct().size in 1..6

    fun blockers(
        presentation: ReviewPresentation,
        personConfirmed: Boolean,
        isBackfill: Boolean,
        today: LocalDate = LocalDate.now(),
    ): List<ReviewBlocker> = buildList {
        if (runCatching { LocalDate.parse(presentation.documentDate) }.isFailure) {
            add(ReviewBlocker(ReviewBlockerKind.DOCUMENT_DATE_INVALID, ReviewRowType.DOCUMENT))
        }
        if (!personConfirmed) add(ReviewBlocker(ReviewBlockerKind.PERSON_NOT_CONFIRMED, ReviewRowType.PERSON))
        val visitDate = presentation.growth?.visitDate?.takeIf(String::isNotBlank)
            ?: presentation.visit?.dischargeDate?.takeIf(String::isNotBlank)
            ?: presentation.documentDate
        presentation.medicines.forEachIndexed { index, row -> addAll(medicineBlockers(row, index, isBackfill, visitDate, today)) }
        presentation.labResults.forEachIndexed { index, row ->
            if (!row.verified) add(ReviewBlocker(ReviewBlockerKind.LAB_UNVERIFIED, ReviewRowType.LAB, index))
        }
        presentation.vitals.forEachIndexed { index, row ->
            if (!row.checked) add(ReviewBlocker(ReviewBlockerKind.VITAL_UNCHECKED, ReviewRowType.VITAL, index))
        }
        if (presentation.growth?.checked == false) add(ReviewBlocker(ReviewBlockerKind.GROWTH_UNCHECKED, ReviewRowType.GROWTH))
        presentation.vaccinesGiven.forEachIndexed { index, row ->
            if (!row.checked) add(ReviewBlocker(ReviewBlockerKind.VACCINE_UNCHECKED, ReviewRowType.VACCINE, index))
        }
        if (presentation.bill?.checked == false) add(ReviewBlocker(ReviewBlockerKind.BILL_UNCHECKED, ReviewRowType.BILL))
        if (presentation.visit?.checked == false) add(ReviewBlocker(ReviewBlockerKind.VISIT_UNCHECKED, ReviewRowType.VISIT))
    }

    private fun medicineBlockers(
        row: ReviewMedicineField,
        index: Int,
        isBackfill: Boolean,
        visitDate: String,
        today: LocalDate,
    ): List<ReviewBlocker> = buildList {
        fun block(kind: ReviewBlockerKind, detail: String = "") =
            add(ReviewBlocker(kind, ReviewRowType.MEDICINE, index, detail))
        if (row.name.isBlank() && row.salt.isBlank()) block(ReviewBlockerKind.MEDICINE_NAME_MISSING)
        if (HighAlertRules.nameSaysHighAlertButSaltDoesNot(row.salt, row.name)) block(ReviewBlockerKind.SALT_MISMATCH)
        if (row.makeCurrent && !isBackfill) {
            if (row.hasTaper) block(ReviewBlockerKind.TAPER_NOT_SUPPORTED)
            val amount = row.dose.toDoubleOrNull()
            if (amount == null || !amount.isFinite() || amount <= 0) block(ReviewBlockerKind.DOSE_INVALID)
            if (row.unit.isBlank()) block(ReviewBlockerKind.UNIT_MISSING)
            val schedule = ReviewedExtractionMapper.scheduleFor(row.frequency)
            if (schedule == null) block(ReviewBlockerKind.FREQUENCY_UNCLEAR)
            if (schedule != null && schedule != ScheduleType.AS_NEEDED) {
                val times = ReviewedExtractionMapper.splitList(row.times)
                if (times.isEmpty()) block(ReviewBlockerKind.TIMES_MISSING)
                else if (times.any { runCatching { LocalTime.parse(it) }.isFailure }) block(ReviewBlockerKind.TIMES_INVALID)
            }
            val days = ReviewedExtractionMapper.weekdayNumbers(row.daysOfWeek)
            if (days == null) block(ReviewBlockerKind.WEEKDAY_INVALID)
            else {
                if (schedule == ScheduleType.WEEKLY && days.isEmpty()) block(ReviewBlockerKind.WEEKDAY_MISSING)
                if (schedule != null && dailyWithWeekdaySubset(schedule, days)) {
                    block(ReviewBlockerKind.FREQUENCY_DAYS_MISMATCH, row.frequency.trim().uppercase())
                }
            }
            val duration = row.durationDays.takeIf(String::isNotBlank)?.let { it.toIntOrNull() ?: 0 }
            if (duration != null && duration <= 0) block(ReviewBlockerKind.DURATION_INVALID)
            if (duration != null && duration > 0) {
                val start = runCatching { LocalDate.parse(visitDate) }.getOrNull()
                if (start != null && start.plusDays(duration.toLong() - 1).isBefore(today)) block(ReviewBlockerKind.COURSE_ENDED)
            }
            if (requiresDailyHighAlertAck(row, isBackfill) && !row.dailyHighAlertAcknowledged) {
                block(ReviewBlockerKind.DAILY_HIGH_ALERT_UNACKNOWLEDGED, row.frequency.trim().uppercase())
            }
        }
        if (!row.checked) block(ReviewBlockerKind.MEDICINE_UNCHECKED)
    }
}
