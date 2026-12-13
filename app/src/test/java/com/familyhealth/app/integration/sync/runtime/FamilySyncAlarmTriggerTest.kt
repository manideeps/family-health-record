package com.familyhealth.app.integration.sync.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** W7: a dose alarm asks for a sync soon, once a minute at most, and only when sync is set up and running. */
class FamilySyncAlarmTriggerTest {
    private var now = 1_700_000_000_000L
    private var ready = true
    private var suspended = false
    private var requests = 0

    private val triggers = FamilySyncTriggers(
        isReady = { ready },
        isSuspended = { suspended },
        hasUnsentChanges = { false },
        requestSoon = {
            requests++
            true
        },
        clock = { now },
    )

    @Test fun `an alarm requests a sync even with nothing unsent because the pull is the point`() {
        assertTrue(triggers.onDoseAlarm())

        assertEquals(1, requests)
    }

    @Test fun `an alarm requests nothing when family sync is not set up`() {
        ready = false

        assertFalse(triggers.onDoseAlarm())

        assertEquals(0, requests)
    }

    @Test fun `an alarm requests nothing while paused or while a restore is pending`() {
        suspended = true

        assertFalse(triggers.onDoseAlarm())

        assertEquals(0, requests)
    }

    @Test fun `several alarms in the same minute make one request`() {
        assertTrue(triggers.onDoseAlarm())
        repeat(5) {
            now += 5_000
            assertFalse(triggers.onDoseAlarm())
        }

        assertEquals(1, requests)
    }

    @Test fun `the next minute's alarm requests again`() {
        assertTrue(triggers.onDoseAlarm())

        now += FamilySyncTriggers.ALARM_MIN_INTERVAL_MS - 1
        assertFalse(triggers.onDoseAlarm())
        now += 1
        assertTrue(triggers.onDoseAlarm())

        assertEquals(2, requests)
    }

    @Test fun `an alarm that was not requested does not use up the interval`() {
        suspended = true
        assertFalse(triggers.onDoseAlarm())

        suspended = false
        now += 1_000
        assertTrue(triggers.onDoseAlarm())

        assertEquals(1, requests)
    }

    @Test fun `alarms and foreground keep separate intervals`() {
        assertTrue(triggers.onForeground())

        assertTrue(triggers.onDoseAlarm())
        assertEquals(2, requests)
    }
}
