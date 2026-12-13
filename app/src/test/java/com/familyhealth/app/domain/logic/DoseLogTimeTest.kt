package com.familyhealth.app.domain.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class DoseLogTimeTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val day = LocalDate.of(2026, 11, 2)
    private val now = LocalDateTime.of(2026, 11, 2, 20, 5, 30).atZone(zone).toInstant()

    @Test fun anEarlierTimeTodayIsLoggedAtThatTime() {
        val expected = LocalDateTime.of(2026, 11, 2, 8, 5).atZone(zone).toInstant()
        assertEquals(expected, DoseLogTime.chosen(day, 8, 5, zone, now))
    }

    @Test fun theCurrentMinuteIsAllowedEvenWithSecondsPast() {
        assertEquals(LocalDateTime.of(2026, 11, 2, 20, 5).atZone(zone).toInstant(), DoseLogTime.chosen(day, 20, 5, zone, now))
    }

    @Test fun aTimeLaterThanNowIsRejected() {
        assertNull(DoseLogTime.chosen(day, 20, 6, zone, now))
        assertNull(DoseLogTime.chosen(day, 23, 59, zone, now))
    }

    @Test fun midnightEarlierTodayIsAllowed() {
        assertEquals(LocalDateTime.of(2026, 11, 2, 0, 0).atZone(zone).toInstant(), DoseLogTime.chosen(day, 0, 0, zone, now))
    }
}
