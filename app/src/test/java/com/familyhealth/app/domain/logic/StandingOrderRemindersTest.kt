package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class StandingOrderRemindersTest {
    private val audit = AuditStamp(1, 1, "device")
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 8, 20)
    private val planStart = LocalDate.of(2026, 6, 1)

    private fun activeOrder(everyDays: Int = 90, lastDoneAt: Long? = null) = StandingOrder(
        id = "order",
        personId = "person",
        planId = "plan",
        labTestCode = "CBC",
        freeText = "CBC",
        everyDays = everyDays,
        suggestedEveryDays = everyDays,
        lastDoneAt = lastDoneAt,
        status = StandingOrderStatus.ACTIVE,
        audit = audit,
    )

    @Test fun suggestedOrdersDoNotScheduleReminders() {
        val suggested = activeOrder().copy(status = StandingOrderStatus.SUGGESTED)
        assertTrue(StandingOrderReminders.create(suggested, planStart, zone, today).isEmpty())
    }

    @Test fun activeOrderSchedulesTestDueStandingReminder() {
        val drafts = StandingOrderReminders.create(activeOrder(), planStart, zone, today)
        assertEquals(1, drafts.size)
        assertEquals(ReminderKind.TEST_DUE_STANDING, drafts.single().kind)
        assertTrue(drafts.single().message.contains("your doctor may want this checked regularly"))
        assertEquals(LocalDate.of(2026, 8, 23), drafts.single().fireAt.atZone(zone).toLocalDate())
    }

    @Test fun lastDoneAtAnchorsNextDueDate() {
        val lastDone = planStart.plusDays(60).atStartOfDay(zone).toInstant().toEpochMilli()
        val drafts = StandingOrderReminders.create(activeOrder(lastDoneAt = lastDone), planStart, zone, today)
        assertEquals(LocalDate.of(2026, 10, 22), drafts.single().fireAt.atZone(zone).toLocalDate())
    }
}
