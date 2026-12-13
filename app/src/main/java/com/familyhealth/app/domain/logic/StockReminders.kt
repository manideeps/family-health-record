package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.floor

/** STOCK_LOW and EXPIRY reminders for user-maintained inventory only; never from review/backfill. */
object StockReminders {
    private const val EXPIRY_LEAD_DAYS = 30L
    private const val LONG_TERM_THRESHOLD_DAYS = 30L

    fun isLongTermPlan(plan: MedicationPlan, today: LocalDate): Boolean {
        if (!plan.active) return false
        val endDate = plan.endDate?.let(LocalDate::parse) ?: return true
        return ChronoUnit.DAYS.between(today, endDate) > LONG_TERM_THRESHOLD_DAYS
    }

    fun plansForItem(item: InventoryItem, plans: List<MedicationPlan>): List<MedicationPlan> =
        plans.filter { plan ->
            plan.active &&
                (plan.inventoryItemId == item.id ||
                    (plan.inventoryItemId == null && plan.medicineId == item.medicineId && (item.planId == null || item.planId == plan.id)))
        }

    fun create(
        item: InventoryItem,
        plans: List<MedicationPlan>,
        medicineLabel: String,
        zoneId: ZoneId,
        today: LocalDate,
    ): List<ReminderDraft> {
        val drafts = mutableListOf<ReminderDraft>()
        item.expiryDate?.trim()?.takeIf(String::isNotEmpty)?.let { expiryText ->
            val expiry = LocalDate.parse(expiryText)
            if (!expiry.isBefore(today)) {
                val leadDate = expiry.minusDays(EXPIRY_LEAD_DAYS)
                val fireDate = if (leadDate.isBefore(today)) today else leadDate
                drafts += draft(
                    ReminderKind.EXPIRY,
                    item,
                    fireDate,
                    zoneId,
                    "$medicineLabel expires on $expiryText",
                )
            }
        }
        val longTermPlans = plansForItem(item, plans).filter { isLongTermPlan(it, today) }
        if (longTermPlans.isNotEmpty()) {
            val consumption = longTermPlans.sumOf(InventoryCalculations::averageDailyConsumption)
            if (consumption > 0.0) {
                val daysLeft = item.displayQuantity / consumption
                val daysUntilFire = daysLeft - item.lowStockDays
                val fireDate = when {
                    daysUntilFire <= 0.0 -> today
                    else -> today.plusDays(floor(daysUntilFire).toLong())
                }
                drafts += draft(
                    ReminderKind.STOCK_LOW,
                    item,
                    fireDate,
                    zoneId,
                    "$medicineLabel running low · about ${formatDays(daysLeft)} days left",
                )
            }
        }
        return drafts.sortedBy(ReminderDraft::fireAt)
    }

    private fun formatDays(days: Double): String {
        val rounded = floor(days * 10.0) / 10.0
        return if (rounded == floor(rounded)) rounded.toLong().toString() else rounded.toString()
    }

    private fun draft(kind: ReminderKind, item: InventoryItem, date: LocalDate, zoneId: ZoneId, message: String) =
        ReminderDraft(kind, item.id, date.atTime(LocalTime.of(9, 0)).atZone(zoneId).toInstant(), message)
}
