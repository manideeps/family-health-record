package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class TodayBoardTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val audit = AuditStamp(1, 1, "device")

    /** Monday 2 November 2026, 20:05 local. */
    private val now = LocalDateTime.of(2026, 11, 2, 20, 5).atZone(zone).toInstant()

    private fun at(day: Int, hour: Int, minute: Int = 0): Long =
        LocalDateTime.of(2026, 11, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun plan(
        id: String,
        time: String,
        personId: String = "meera",
        schedule: ScheduleType = ScheduleType.DAILY,
        days: List<Int> = emptyList(),
        label: String = id,
    ) = MedicationPlan(
        id = id, personId = personId, medicineId = "med-$id", label = label, doseAmount = 1.0, doseUnit = "tablet",
        scheduleType = schedule, times = listOf(time), daysOfWeek = days, startDate = "2026-10-01", audit = audit,
    )

    private fun event(id: String, planId: String, scheduledAt: Long, action: DoseAction, loggedAt: Long = scheduledAt + 60_000) = DoseEvent(
        id = id, planId = planId, personId = "meera", scheduledAt = scheduledAt, loggedAt = loggedAt, action = action,
        amount = 1.0, loggedByDeviceId = "device", loggedByUser = "Tester", idempotencyKey = id,
    )

    private val plans = listOf(
        plan("vitamin", "09:00", personId = "anaya"),
        plan("mtx", "20:00", schedule = ScheduleType.WEEKLY, days = listOf(1)),
        plan("hcq", "21:00"),
        plan("folic", "08:00"),
        plan("asneeded", "08:00").copy(scheduleType = ScheduleType.AS_NEEDED, times = emptyList()),
    )

    @Test fun sortsPendingDosesIntoOverdueDueNowAndLater() {
        val board = TodayBoard.board(plans, listOf(event("e1", "folic", at(2, 8), DoseAction.TAKEN)), now, zone)
        assertEquals(listOf("vitamin"), board.overdue.map { it.plan.id })
        assertEquals(listOf("mtx"), board.dueNow.map { it.plan.id })
        assertEquals(listOf("hcq"), board.later.map { it.plan.id })
        assertEquals(listOf("folic"), board.logged.map { it.plan.id })
        assertEquals(3, board.pendingCount)
        assertFalse(board.isAllClear)
    }

    @Test fun aDoseStaysDueNowForTheGraceHourThenBecomesOverdue() {
        val dose = TodayBoard.Dose(plan("p", "08:00"), ScheduledDose(java.time.Instant.ofEpochMilli(at(2, 19, 5)), 1.0), null)
        assertEquals(TodayBoard.Phase.DUE_NOW, TodayBoard.phase(dose, now))
        val older = TodayBoard.Dose(plan("p", "08:00"), ScheduledDose(java.time.Instant.ofEpochMilli(at(2, 19, 4)), 1.0), null)
        assertEquals(TodayBoard.Phase.OVERDUE, TodayBoard.phase(older, now))
        val soon = TodayBoard.Dose(plan("p", "08:00"), ScheduledDose(java.time.Instant.ofEpochMilli(at(2, 20, 35)), 1.0), null)
        assertEquals(TodayBoard.Phase.DUE_NOW, TodayBoard.phase(soon, now))
        val later = TodayBoard.Dose(plan("p", "08:00"), ScheduledDose(java.time.Instant.ofEpochMilli(at(2, 20, 36)), 1.0), null)
        assertEquals(TodayBoard.Phase.LATER, TodayBoard.phase(later, now))
    }

    @Test fun takenAndSkippedBothCloseTheSlot() {
        val events = listOf(
            event("e1", "vitamin", at(2, 9), DoseAction.SKIPPED),
            event("e2", "mtx", at(2, 20), DoseAction.TAKEN),
            event("e3", "hcq", at(2, 21), DoseAction.TAKEN),
            event("e4", "folic", at(2, 8), DoseAction.TAKEN),
        )
        val board = TodayBoard.board(plans, events, now, zone)
        assertTrue(board.isAllClear)
        assertEquals(4, board.totalCount)
        assertEquals(3, board.taken.size)
        assertEquals(listOf("vitamin"), board.skipped.map { it.plan.id })
    }

    @Test fun aSnoozeDoesNotCloseTheSlot() {
        val board = TodayBoard.board(plans, listOf(event("s", "mtx", at(2, 20), DoseAction.SNOOZED)), now, zone)
        assertEquals(listOf("mtx"), board.dueNow.map { it.plan.id })
    }

    @Test fun anotherPlansLogAtTheSameTimeDoesNotCloseThisSlot() {
        val board = TodayBoard.board(plans, listOf(event("x", "folic", at(2, 20), DoseAction.TAKEN)), now, zone)
        assertEquals(listOf("mtx"), board.dueNow.map { it.plan.id })
    }

    @Test fun scopeLimitsDosesToOnePerson() {
        val board = TodayBoard.board(plans, emptyList(), now, zone, personId = "anaya")
        assertEquals(listOf("vitamin"), board.overdue.map { it.plan.id })
        assertTrue(board.dueNow.isEmpty())
        assertTrue(board.later.isEmpty())
        assertTrue(board.logged.isEmpty())
    }

    @Test fun weeklyPlanOnlyAppearsOnItsWeekday() {
        val tuesday = LocalDateTime.of(2026, 11, 3, 20, 5).atZone(zone).toInstant()
        val board = TodayBoard.board(plans, emptyList(), tuesday, zone)
        assertTrue((board.overdue + board.dueNow + board.later + board.logged).none { it.plan.id == "mtx" })
    }

    @Test fun nextDoseIsTheFirstUnloggedSlotAfterNowAndFindsWeeklyPlans() {
        val allLogged = listOf(
            event("e1", "vitamin", at(2, 9), DoseAction.TAKEN),
            event("e2", "mtx", at(2, 20), DoseAction.TAKEN),
            event("e3", "hcq", at(2, 21), DoseAction.TAKEN),
            event("e4", "folic", at(2, 8), DoseAction.TAKEN),
        )
        val late = LocalDateTime.of(2026, 11, 2, 21, 30).atZone(zone).toInstant()
        val next = TodayBoard.nextDose(plans, allLogged, late, zone)!!
        assertEquals("folic", next.plan.id)
        assertEquals(at(3, 8), next.scheduledAt)

        val weeklyOnly = TodayBoard.nextDose(listOf(plans[1]), allLogged, late, zone)!!
        assertEquals(at(9, 20), weeklyOnly.scheduledAt)
        assertNull(TodayBoard.nextDose(emptyList(), emptyList(), late, zone))
    }

    @Test fun lowStockUsesEachItemsThresholdAndScope() {
        val item = { id: String, person: String, qty: Double, lowDays: Int ->
            InventoryItem(id, person, "med-hcq", "hcq", InventoryUnit.TABLET, qty, 30.0, lowStockDays = lowDays, audit = audit)
        }
        val inventory = listOf(item("a", "meera", 3.0, 7), item("b", "meera", 30.0, 7), item("c", "anaya", 2.0, 7))
        val low = TodayBoard.lowStock(inventory, listOf(plan("hcq", "21:00")), null)
        assertEquals(setOf("a", "c"), low.map { it.first.id }.toSet())
        assertEquals(listOf("a"), TodayBoard.lowStock(inventory, listOf(plan("hcq", "21:00")), "meera").map { it.first.id })
    }
}
