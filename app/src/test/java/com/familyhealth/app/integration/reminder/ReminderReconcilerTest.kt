package com.familyhealth.app.integration.reminder

import org.junit.Test
import org.junit.Assert.assertEquals

class ReminderReconcilerTest {
    @Test
    fun keepsLivePastReminderTrackedUntilDoneAndSchedulesWindow() {
        val plan = ReminderIdPlanner.plan(
            previousIds = setOf("past-fired", "cancelled", "still-live"),
            liveIds = setOf("past-fired", "still-live"),
            toScheduleIds = setOf("new-reminder", "still-live"),
        )
        assertEquals(setOf("cancelled"), plan.cancelIds)
        assertEquals(setOf("new-reminder", "still-live"), plan.scheduleIds)
        assertEquals(setOf("past-fired", "still-live", "new-reminder"), plan.trackedIds)
    }

    @Test
    fun sameReminderIdIsRescheduledWhenItsFireTimeChanges() {
        val plan = ReminderIdPlanner.plan(
            previousIds = setOf("appointment-reminder"),
            liveIds = setOf("appointment-reminder"),
            toScheduleIds = setOf("appointment-reminder"),
        )
        assertEquals(emptySet<String>(), plan.cancelIds)
        assertEquals(setOf("appointment-reminder"), plan.scheduleIds)
    }
}
