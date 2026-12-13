package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import java.time.*
import java.time.temporal.ChronoUnit
import kotlin.math.max

data class ScheduledDose(val at: Instant, val amount: Double)

object MedicationSchedule {
    fun occurrences(
        plan: MedicationPlan,
        fromInclusive: Instant,
        toExclusive: Instant,
        zoneId: ZoneId,
    ): List<ScheduledDose> {
        require(!toExclusive.isBefore(fromInclusive))
        if (!plan.active || plan.scheduleType == ScheduleType.AS_NEEDED) return emptyList()
        val start = LocalDate.parse(plan.startDate)
        val end = plan.endDate?.let(LocalDate::parse)
        val firstDate = maxOf(start, fromInclusive.atZone(zoneId).toLocalDate().minusDays(1))
        val lastDate = toExclusive.atZone(zoneId).toLocalDate().plusDays(1)
        val times = plan.times.ifEmpty { listOf("08:00") }.map(LocalTime::parse)
        val effectiveBoundary = plan.effectiveTime?.let(LocalTime::parse)

        return generateSequence(firstDate) { it.plusDays(1) }
            .takeWhile { !it.isAfter(lastDate) }
            .filter { date -> end == null || !date.isAfter(end) }
            .filter { date -> occursOnDate(plan, start, date) }
            .flatMap { date ->
                val amount = amountOnDate(plan, date)
                times.asSequence()
                    .filter { time -> includeDoseTime(date, start, end, time, effectiveBoundary) }
                    .map { time -> ScheduledDose(date.atTime(time).atZone(zoneId).toInstant(), amount) }
            }
            .filter { !it.at.isBefore(fromInclusive) && it.at.isBefore(toExclusive) }
            .sortedBy(ScheduledDose::at)
            .toList()
    }

    private fun includeDoseTime(
        date: LocalDate,
        start: LocalDate,
        end: LocalDate?,
        time: LocalTime,
        effectiveBoundary: LocalTime?,
    ): Boolean {
        if (effectiveBoundary == null) return true
        return when {
            end != null && date == end -> time.isBefore(effectiveBoundary)
            date == start -> !time.isBefore(effectiveBoundary)
            else -> true
        }
    }

    private fun occursOnDate(plan: MedicationPlan, start: LocalDate, date: LocalDate): Boolean = when (plan.scheduleType) {
        ScheduleType.DAILY, ScheduleType.COURSE -> !date.isBefore(start) && (plan.daysOfWeek.isEmpty() || date.dayOfWeek.value in plan.daysOfWeek)
        ScheduleType.TAPER -> !date.isBefore(start) && taperStepOnDate(plan, date) != null
        ScheduleType.WEEKLY -> !date.isBefore(start) && date.dayOfWeek.value in plan.daysOfWeek
        ScheduleType.EVERY_N_DAYS -> {
            val interval = requireNotNull(plan.everyNDays) { "everyNDays is required" }
            require(interval > 0) { "everyNDays must be positive" }
            !date.isBefore(start) && ChronoUnit.DAYS.between(start, date) % interval == 0L
        }
        ScheduleType.AS_NEEDED -> false
    }

    private fun amountOnDate(plan: MedicationPlan, date: LocalDate): Double {
        if (plan.scheduleType != ScheduleType.TAPER || plan.taperSteps.isEmpty()) return plan.doseAmount
        return taperStepOnDate(plan, date)?.doseAmount ?: 0.0
    }

    private fun taperStepOnDate(plan: MedicationPlan, date: LocalDate): TaperStep? = plan.taperSteps
        .sortedBy { LocalDate.parse(it.fromDate) }
        .firstOrNull { step ->
            val stepStart = LocalDate.parse(step.fromDate)
            !date.isBefore(stepStart) && date.isBefore(stepStart.plusDays(step.days.toLong()))
        }
}

data class NormalizedLabValue(
    val valueCanonical: Double?,
    val unitCanonical: String?,
    val isUnitKnown: Boolean,
    val flag: LabFlag,
)

object LabCalculations {
    fun normalizeAndFlag(
        value: Double?,
        valueText: String?,
        printedUnit: String?,
        printedReferenceLow: Double?,
        printedReferenceHigh: Double?,
        test: LabTest,
    ): NormalizedLabValue {
        val normalizedUnit = printedUnit?.trim()?.lowercase()
        val canonicalUnit = test.canonicalUnit
        val conversion = when {
            value == null -> null
            canonicalUnit == null -> null
            normalizedUnit == canonicalUnit.trim().lowercase() -> UnitConversion(canonicalUnit, 1.0)
            else -> test.alternateUnits.firstOrNull { it.unit.trim().lowercase() == normalizedUnit }
        }
        val canonicalValue = if (conversion != null) value?.times(conversion.factorToCanonical)?.plus(conversion.offsetToCanonical) else null
        val flag = printedFlag(value, valueText, printedReferenceLow, printedReferenceHigh)
        return NormalizedLabValue(canonicalValue, canonicalUnit.takeIf { conversion != null }, conversion != null, flag)
    }

    fun printedFlag(value: Double?, valueText: String?, low: Double?, high: Double?): LabFlag {
        if (value != null && (low != null || high != null)) {
            if (low != null && value < low) return LabFlag.LOW
            if (high != null && value > high) return LabFlag.HIGH
            return LabFlag.NORMAL
        }
        val text = valueText?.trim()?.lowercase().orEmpty()
        return when {
            text.isEmpty() -> LabFlag.UNKNOWN
            text in setOf("negative", "non-reactive", "not detected", "normal") -> LabFlag.NORMAL
            text in setOf("positive", "reactive", "detected", "abnormal") -> LabFlag.ABNORMAL_TEXT
            else -> LabFlag.UNKNOWN
        }
    }

    fun isOutOfRange(flag: LabFlag): Boolean = flag in setOf(LabFlag.LOW, LabFlag.HIGH, LabFlag.ABNORMAL_TEXT)
}

object LabRangeNotices {
    /** Counts only human-verified results flagged outside the lab's printed range. */
    fun confirmedOutOfRangeCount(results: Iterable<LabResult>): Int =
        results.count { it.verified && LabCalculations.isOutOfRange(it.flag) }

    fun bannerMessage(count: Int): String = when (count) {
        1 -> "1 result outside the lab's range"
        else -> "$count results outside the lab's range"
    }
}

data class ReminderDraft(
    val kind: ReminderKind,
    val refId: EntityId,
    val fireAt: Instant,
    val message: String,
)

object AppointmentReminders {
    fun create(
        appointment: Appointment,
        orders: List<MedicalOrder>,
        zoneId: ZoneId,
    ): List<ReminderDraft> {
        if (appointment.status == AppointmentStatus.CANCELLED || appointment.status == AppointmentStatus.DONE) return emptyList()
        val date = LocalDate.parse(appointment.date)
        val unfinished = orders.filter { it.appointmentId == appointment.id && it.status !in setOf(OrderStatus.DONE, OrderStatus.SKIPPED) }
        if (unfinished.isEmpty()) return listOf(draft(ReminderKind.VISIT_TOMORROW, appointment, date.minusDays(1), LocalTime.of(9, 0), zoneId, "Visit tomorrow; summary ready"))

        val missingNames = unfinished.joinToString { it.labTestCode ?: it.freeText }
        val reminders = mutableListOf(
            draft(ReminderKind.ORDER_PENDING, appointment, date.minusDays(2), LocalTime.of(9, 0), zoneId, "Still needed: $missingNames"),
            draft(ReminderKind.VISIT_TOMORROW, appointment, date.minusDays(1), LocalTime.of(9, 0), zoneId, "Visit tomorrow; carry completed reports"),
        )
        val unbooked = unfinished.filter { it.status == OrderStatus.PENDING }
        if (unbooked.isNotEmpty()) {
            val maxTurnaround = unbooked.maxOfOrNull { it.turnaroundDays } ?: 0
            val names = unbooked.joinToString { it.labTestCode ?: it.freeText }
            reminders += draft(
                ReminderKind.ORDER_BOOK,
                appointment,
                date.minusDays((appointment.leadDaysForTests + maxTurnaround).toLong()),
                LocalTime.of(9, 0),
                zoneId,
                "Book tests for ${appointment.date}: $names",
            )
        }
        unfinished.filter(MedicalOrder::fasting)
            .groupBy { order -> order.bookedFor?.let(LocalDate::parse) ?: date.minusDays(appointment.leadDaysForTests.toLong()) }
            .forEach { (testDate, fastingOrders) ->
                val names = fastingOrders.joinToString { it.labTestCode ?: it.freeText }
                reminders += draft(ReminderKind.ORDER_FASTING, appointment, testDate.minusDays(1), LocalTime.of(20, 0), zoneId, "Fasting test tomorrow: $names. Follow the instructions given for your test.")
            }
        return reminders.sortedBy(ReminderDraft::fireAt)
    }

    private fun draft(kind: ReminderKind, appointment: Appointment, date: LocalDate, time: LocalTime, zoneId: ZoneId, message: String) =
        ReminderDraft(kind, appointment.id, date.atTime(time).atZone(zoneId).toInstant(), message)
}

enum class Rapid3Band { NEAR_REMISSION, LOW, MODERATE, HIGH }
data class Rapid3Score(val score: Double, val band: Rapid3Band)

object Rapid3 {
    fun calculate(mdhaqFunctionRaw: Double, pain: Double, patientGlobal: Double): Rapid3Score {
        require(mdhaqFunctionRaw in 0.0..30.0)
        require(pain in 0.0..10.0)
        require(patientGlobal in 0.0..10.0)
        val score = mdhaqFunctionRaw / 3.0 + pain + patientGlobal
        val band = when {
            score <= 3.0 -> Rapid3Band.NEAR_REMISSION
            score <= 6.0 -> Rapid3Band.LOW
            score <= 12.0 -> Rapid3Band.MODERATE
            else -> Rapid3Band.HIGH
        }
        return Rapid3Score(score, band)
    }
}

object Coverage {
    fun byDocumentDate(documents: List<HealthDocument>): List<CoverageMonth> = documents
        .filter { it.audit.deletedAt == null }
        .groupBy { document ->
            val parts = document.documentDate.split('-')
            val year = parts[0].toInt()
            val month = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..12 && document.datePrecision != DatePrecision.YEAR }
            year to month
        }
        .map { (date, docs) -> CoverageMonth(date.first, date.second, docs.groupingBy(HealthDocument::type).eachCount()) }
        .sortedWith(compareByDescending<CoverageMonth> { it.year }.thenByDescending { it.month ?: 0 })
}

object InventoryCalculations {
    fun averageDailyConsumption(plan: MedicationPlan): Double = when (plan.scheduleType) {
        ScheduleType.DAILY, ScheduleType.COURSE -> plan.doseAmount * max(1, plan.times.size) * (if (plan.daysOfWeek.isEmpty()) 1.0 else plan.daysOfWeek.size / 7.0)
        ScheduleType.TAPER -> plan.doseAmount * max(1, plan.times.size)
        ScheduleType.WEEKLY -> plan.doseAmount * max(1, plan.times.size) * plan.daysOfWeek.size / 7.0
        ScheduleType.EVERY_N_DAYS -> plan.doseAmount * max(1, plan.times.size) / (plan.everyNDays ?: 1).toDouble()
        ScheduleType.AS_NEEDED -> 0.0
    }

    fun daysLeft(item: InventoryItem, plans: List<MedicationPlan>): Double? {
        val consumption = plans.filter { it.active && (it.inventoryItemId == item.id || (it.inventoryItemId == null && it.medicineId == item.medicineId)) }
            .sumOf(::averageDailyConsumption)
        return if (consumption > 0.0) item.displayQuantity / consumption else null
    }
}
