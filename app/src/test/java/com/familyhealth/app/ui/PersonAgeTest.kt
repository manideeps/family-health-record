package com.familyhealth.app.ui

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PersonAgeTest {
    private val today = LocalDate.of(2026, 11, 3)

    @Test fun adultsAreInWholeYears() {
        assertEquals(PersonAge.Age(PersonAge.Unit.YEARS, 36), PersonAge.of("1990-03-12", today))
        // The day before the birthday is still the earlier age.
        assertEquals(PersonAge.Age(PersonAge.Unit.YEARS, 35), PersonAge.of("1990-11-04", today))
        assertEquals(PersonAge.Age(PersonAge.Unit.YEARS, 36), PersonAge.of("1990-11-03", today))
    }

    @Test fun toddlersAreInMonthsUntilTwoYears() {
        assertEquals(PersonAge.Age(PersonAge.Unit.MONTHS, 1), PersonAge.of("2026-10-03", today))
        assertEquals(PersonAge.Age(PersonAge.Unit.MONTHS, 23), PersonAge.of("2024-11-04", today))
        assertEquals(PersonAge.Age(PersonAge.Unit.YEARS, 2), PersonAge.of("2024-11-03", today))
    }

    @Test fun newbornsAreInDays() {
        assertEquals(PersonAge.Age(PersonAge.Unit.DAYS, 0), PersonAge.of("2026-11-03", today))
        assertEquals(PersonAge.Age(PersonAge.Unit.DAYS, 29), PersonAge.of("2026-10-05", today))
    }

    @Test fun unknownOrImpossibleDatesGiveNoAgeRatherThanZero() {
        assertNull(PersonAge.of("", today))
        assertNull(PersonAge.of("not a date", today))
        assertNull(PersonAge.of("2026-11-04", today))
    }
}
