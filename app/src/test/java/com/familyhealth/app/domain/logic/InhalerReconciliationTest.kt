package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class InhalerReconciliationTest {
    private val audit = AuditStamp(1, 1, "device")
    private val plan = MedicationPlan(
        id = "plan",
        personId = "person",
        medicineId = "med",
        label = "Salbutamol inhaler",
        doseAmount = 2.0,
        doseUnit = "puff",
        scheduleType = ScheduleType.AS_NEEDED,
        startDate = "2026-09-01",
        audit = audit,
    )
    private val puffStock = InventoryItem(
        id = "stock",
        personId = plan.personId,
        medicineId = plan.medicineId,
        planId = plan.id,
        unit = InventoryUnit.PUFF,
        quantityOnHand = 120.0,
        packSize = 200.0,
        audit = audit,
    )

    @Test fun eligibleRequiresPuffInventoryForPlan() {
        assertTrue(InhalerReconciliation.eligible(puffStock, plan))
        assertFalse(InhalerReconciliation.eligible(puffStock.copy(unit = InventoryUnit.TABLET), plan))
        assertFalse(InhalerReconciliation.eligible(puffStock.copy(personId = "other"), plan))
    }

    @Test fun syncDeltaMatchesDeviceCounterToAppStock() {
        assertEquals(-25.0, InhalerReconciliation.syncDelta(120.0, 95.0), 0.001)
        assertFalse(InhalerReconciliation.hasMismatch(120.0, 120.0))
        assertTrue(InhalerReconciliation.hasMismatch(120.0, 95.0))
    }

    @Test fun negativeDeviceCounterRejected() {
        assertTrue(runCatching { InhalerReconciliation.validateDeviceCounter(-1.0) }.isFailure)
    }
}
