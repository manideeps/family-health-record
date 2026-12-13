package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.InventoryItem
import com.familyhealth.app.domain.model.InventoryUnit
import com.familyhealth.app.domain.model.MedicationPlan
import com.familyhealth.app.domain.model.ScheduleType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** DESIGN-V3 R-4: low stock is a warning; none left or expired is critical; everything else is plain. */
class MedicineStockTest {
    private val audit = AuditStamp(1, 1, "test")
    private val today = LocalDate.of(2026, 11, 3)
    private val plan = MedicationPlan(
        "plan", "person", medicineId = "medicine", label = "Recorded medicine", doseAmount = 1.0, doseUnit = "tablet",
        scheduleType = ScheduleType.DAILY, times = listOf("08:00"), startDate = "2026-01-01", audit = audit,
    )

    private fun item(quantity: Double, lowStockDays: Int = 7, expiry: String? = null) = InventoryItem(
        "stock", "person", "medicine", planId = "plan", unit = InventoryUnit.TABLET, quantityOnHand = quantity,
        packSize = 30.0, expiryDate = expiry, lowStockDays = lowStockDays, audit = audit,
    )

    @Test fun noInventoryIsUnknownAndDoesNotNeedARefill() {
        val status = MedicineStock.status(null, listOf(plan), today)
        assertEquals(StockState.UNKNOWN, status.state)
        assertNull(status.daysLeft)
        assertFalse(status.needsRefill)
    }

    @Test fun plentyOfStockIsPlain() {
        val status = MedicineStock.status(item(35.0), listOf(plan), today)
        assertEquals(StockState.OK, status.state)
        assertEquals(35.0, status.daysLeft!!, 0.001)
        assertFalse(status.needsRefill)
    }

    @Test fun atOrBelowTheLowStockThresholdIsLow() {
        assertEquals(StockState.LOW, MedicineStock.status(item(7.0), listOf(plan), today).state)
        assertEquals(StockState.LOW, MedicineStock.status(item(4.0), listOf(plan), today).state)
        assertEquals(StockState.OK, MedicineStock.status(item(8.0), listOf(plan), today).state)
        assertTrue(MedicineStock.status(item(4.0), listOf(plan), today).needsRefill)
    }

    @Test fun thePlansOwnThresholdDecidesWhatLowMeans() {
        assertEquals(StockState.OK, MedicineStock.status(item(12.0, lowStockDays = 7), listOf(plan), today).state)
        assertEquals(StockState.LOW, MedicineStock.status(item(12.0, lowStockDays = 14), listOf(plan), today).state)
    }

    @Test fun nothingLeftIsEmptyEvenWhenAlsoExpired() {
        assertEquals(StockState.EMPTY, MedicineStock.status(item(0.0), listOf(plan), today).state)
        assertEquals(StockState.EMPTY, MedicineStock.status(item(0.0, expiry = "2026-01-01"), listOf(plan), today).state)
        assertTrue(MedicineStock.status(item(0.0), listOf(plan), today).needsRefill)
    }

    @Test fun pastExpiryIsCriticalButExpiryTodayIsNot() {
        assertEquals(StockState.EXPIRED, MedicineStock.status(item(30.0, expiry = "2026-11-02"), listOf(plan), today).state)
        assertEquals(StockState.OK, MedicineStock.status(item(30.0, expiry = "2026-11-03"), listOf(plan), today).state)
        assertEquals(StockState.OK, MedicineStock.status(item(30.0, expiry = "not a date"), listOf(plan), today).state)
    }

    @Test fun aNegativeRawSumReadsAsNothingLeftWithZeroDays() {
        // Two phones each spent the last tablet, so the synced sum is below zero; the screen counts from zero.
        val negative = item(-2.0)
        assertEquals(0.0, negative.displayQuantity, 0.0)
        assertEquals(-2.0, negative.quantityOnHand, 0.0)
        val status = MedicineStock.status(negative, listOf(plan), today)
        assertEquals(StockState.EMPTY, status.state)
        assertEquals(0.0, status.daysLeft!!, 0.0)
        assertEquals(0.0, InventoryCalculations.daysLeft(negative, listOf(plan))!!, 0.0)
        assertEquals(5.0, item(5.0).displayQuantity, 0.0)
    }

    @Test fun withoutAnActivePlanDaysLeftIsUnknownSoStockStaysPlain() {
        val status = MedicineStock.status(item(3.0), emptyList(), today)
        assertNull(status.daysLeft)
        assertEquals(StockState.OK, status.state)
    }
}
