package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class StandingOrderFulfilmentTest {
    private val audit = AuditStamp(1, 1, "device")
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 8, 20)
    private val planStart = LocalDate.of(2026, 6, 1)

    private fun activeStanding(id: String = "standing", code: String = "CBC", everyDays: Int = 90, lastDoneAt: Long? = null) = StandingOrder(
        id = id,
        personId = "person",
        planId = "plan",
        labTestCode = code,
        freeText = code,
        everyDays = everyDays,
        suggestedEveryDays = everyDays,
        lastDoneAt = lastDoneAt,
        status = StandingOrderStatus.ACTIVE,
        audit = audit,
    )

    private fun plan(active: Boolean = true) = MedicationPlan(
        id = "plan",
        personId = "person",
        medicineId = "med",
        label = "Methotrexate",
        doseAmount = 1.0,
        doseUnit = "tablet",
        scheduleType = ScheduleType.EVERY_N_DAYS,
        everyNDays = 7,
        startDate = planStart.toString(),
        active = active,
        audit = audit,
    )

    private fun appointment(id: String = "appt") = Appointment(
        id = id,
        personId = "person",
        date = "2026-09-01",
        leadDaysForTests = 7,
        audit = audit,
    )

    @Test fun dueDateUsesPlanStartWhenNeverDone() {
        assertEquals(LocalDate.of(2026, 8, 30), StandingOrderFulfilment.dueDate(activeStanding(), planStart, zone))
    }

    @Test fun isDueWithinLeadWindow() {
        assertTrue(StandingOrderFulfilment.isDueForAttachment(activeStanding(), planStart, zone, LocalDate.of(2026, 8, 23)))
    }

    @Test fun isDueWhenOverdue() {
        assertTrue(
            StandingOrderFulfilment.isDueForAttachment(
                activeStanding(),
                planStart,
                zone,
                LocalDate.of(2026, 9, 15),
            ),
        )
    }

    @Test fun notDueBeforeLeadWindow() {
        assertFalse(
            StandingOrderFulfilment.isDueForAttachment(
                activeStanding(),
                planStart,
                zone,
                LocalDate.of(2026, 8, 1),
            ),
        )
    }

    @Test fun attachOrderIdIsStable() {
        val first = StandingOrderFulfilment.attachOrderId("standing", "appt")
        val second = StandingOrderFulfilment.attachOrderId("standing", "appt")
        assertEquals(first, second)
        assertNotEquals(first, StandingOrderFulfilment.attachOrderId("standing", "other"))
    }

    @Test fun proposalsSkipDuplicateMatchKeys() {
        val existing = MedicalOrder(
            StandingOrderFulfilment.attachOrderId("other-standing", "appt"),
            "appt",
            "person",
            OrderKind.LAB_TEST,
            "CBC",
            "CBC",
            audit = audit,
        )
        val proposals = StandingOrderFulfilment.proposals(
            appointment = appointment(),
            standingOrders = listOf(activeStanding()),
            plans = mapOf("plan" to plan()),
            existingOrders = listOf(existing),
            catalog = emptyList(),
            zoneId = zone,
            today = LocalDate.of(2026, 8, 23),
        )
        assertTrue(proposals.isEmpty())
    }

    @Test fun proposalsIncludeDueStandingOrders() {
        val dueToday = LocalDate.of(2026, 8, 23)
        val proposals = StandingOrderFulfilment.proposals(
            appointment = appointment(),
            standingOrders = listOf(activeStanding(), activeStanding("standing-lft", "LFT")),
            plans = mapOf("plan" to plan()),
            existingOrders = emptyList(),
            catalog = listOf(LabTest("CBC", displayName = "CBC", category = "hematology", fastingRequired = false, defaultTurnaroundDays = 1)),
            zoneId = zone,
            today = dueToday,
        )
        assertEquals(2, proposals.size)
        assertEquals(StandingOrderFulfilment.attachOrderId("standing", "appt"), proposals.first().orderId)
    }

    @Test fun standingOrderIdForAttachedOrderResolvesAttachId() {
        val attachId = StandingOrderFulfilment.attachOrderId("standing", "appt")
        assertEquals("standing", StandingOrderFulfilment.standingOrderIdForAttachedOrder(attachId, "appt", listOf(activeStanding())))
    }
}
