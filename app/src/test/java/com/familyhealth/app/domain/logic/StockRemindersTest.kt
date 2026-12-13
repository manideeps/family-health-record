package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class StockRemindersTest {
    private val audit = AuditStamp(1, 1, "device")
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 9, 16)

    private fun plan(
        endDate: String? = null,
        inventoryItemId: String? = "inv",
        scheduleType: ScheduleType = ScheduleType.DAILY,
    ) = MedicationPlan(
        id = "plan",
        personId = "p",
        prescriptionItemId = null,
        medicineId = "m",
        label = "Metformin",
        doseAmount = 1.0,
        doseUnit = "tablet",
        scheduleType = scheduleType,
        times = listOf("08:00", "20:00"),
        daysOfWeek = emptyList(),
        everyNDays = null,
        startDate = "2026-01-01",
        endDate = endDate,
        taperSteps = emptyList(),
        timingRelativeToFood = FoodTiming.ANY,
        instructions = "",
        active = true,
        replacedByPlanId = null,
        inventoryItemId = inventoryItemId,
        audit = audit,
    )

    private fun item(
        quantityOnHand: Double = 30.0,
        lowStockDays: Int = 7,
        expiryDate: String? = "2027-01-01",
    ) = InventoryItem(
        id = "inv",
        personId = "p",
        medicineId = "m",
        planId = "plan",
        unit = InventoryUnit.TABLET,
        quantityOnHand = quantityOnHand,
        packSize = 30.0,
        expiryDate = expiryDate,
        lowStockDays = lowStockDays,
        lastRefillAt = null,
        audit = audit,
    )

    @Test fun stockLowFiresLowStockDaysBeforeRunOutForLongTermPlans() {
        val drafts = StockReminders.create(item(), listOf(plan()), "Metformin", zone, today)
        val stock = drafts.single { it.kind == ReminderKind.STOCK_LOW }
        assertEquals(LocalDate.of(2026, 9, 24), stock.fireAt.atZone(zone).toLocalDate())
    }

    @Test fun stockLowSkippedForShortTermPlans() {
        val shortTermEnd = today.plusDays(20).toString()
        val drafts = StockReminders.create(item(), listOf(plan(endDate = shortTermEnd)), "Metformin", zone, today)
        assertFalse(drafts.any { it.kind == ReminderKind.STOCK_LOW })
    }

    @Test fun stockLowFiresTodayWhenAlreadyBelowThreshold() {
        val drafts = StockReminders.create(item(quantityOnHand = 10.0), listOf(plan()), "Metformin", zone, today)
        val stock = drafts.single { it.kind == ReminderKind.STOCK_LOW }
        assertEquals(today, stock.fireAt.atZone(zone).toLocalDate())
    }

    @Test fun aNegativeRawSumRemindsTodayWithZeroDaysLeft() {
        val drafts = StockReminders.create(item(quantityOnHand = -3.0), listOf(plan()), "Metformin", zone, today)
        val stock = drafts.single { it.kind == ReminderKind.STOCK_LOW }
        assertEquals(today, stock.fireAt.atZone(zone).toLocalDate())
        assertEquals("Metformin running low · about 0 days left", stock.message)
    }

    @Test fun stockLowSkippedWhenOnlyAsNeededPlanLinked() {
        val drafts = StockReminders.create(item(), listOf(plan(scheduleType = ScheduleType.AS_NEEDED)), "Metformin", zone, today)
        assertFalse(drafts.any { it.kind == ReminderKind.STOCK_LOW })
    }

    @Test fun expiryReminderThirtyDaysBeforeExpiryDate() {
        val drafts = StockReminders.create(item(expiryDate = "2027-01-01"), listOf(plan()), "Metformin", zone, today)
        val expiry = drafts.single { it.kind == ReminderKind.EXPIRY }
        assertEquals(LocalDate.of(2026, 12, 2), expiry.fireAt.atZone(zone).toLocalDate())
    }

    @Test fun expiryWithinLeadWindowFiresToday() {
        val drafts = StockReminders.create(item(expiryDate = "2026-10-01"), listOf(plan()), "Metformin", zone, today)
        val expiry = drafts.single { it.kind == ReminderKind.EXPIRY }
        assertEquals(today, expiry.fireAt.atZone(zone).toLocalDate())
    }

    @Test fun pastExpiryDoesNotScheduleReminder() {
        val drafts = StockReminders.create(item(expiryDate = "2026-08-01"), listOf(plan()), "Metformin", zone, today)
        assertFalse(drafts.any { it.kind == ReminderKind.EXPIRY })
    }
}
