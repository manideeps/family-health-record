package com.familyhealth.app.data.sync

import org.junit.Assert.assertEquals
import org.junit.Test

class DoseReminderCompletionTest {
    @Test
    fun reminderIdIsStableForPlanAndSchedule() {
        val first = DoseReminderCompletion.reminderId("plan-1", 1_700_000_000_000L)
        val second = DoseReminderCompletion.reminderId("plan-1", 1_700_000_000_000L)
        assertEquals(first, second)
    }
}
