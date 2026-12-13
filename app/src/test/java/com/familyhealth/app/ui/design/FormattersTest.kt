package com.familyhealth.app.ui.design

import com.familyhealth.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

class FormattersTest {
    private val uk = Locale.UK
    private val today = LocalDate.of(2026, 11, 2)

    @Test fun dayOmitsTheYearOnlyWithinTheCurrentYear() {
        assertEquals("Mon 2 Nov", Formatters.day(today, today, uk))
        assertEquals("Wed 14 Jan", Formatters.day(LocalDate.of(2026, 1, 14), today, uk))
        assertEquals("12 Oct 2025", Formatters.day(LocalDate.of(2025, 10, 12), today, uk))
        assertEquals("3 Jan 2027", Formatters.day(LocalDate.of(2027, 1, 3), today, uk))
    }

    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(date: String, time: String) = LocalDateTime.parse("${date}T$time").atZone(zone).toInstant()
    private val noon = at("2026-11-18", "12:00")

    @Test fun relativeDayNamesTodayAndYesterday() {
        assertEquals(Formatters.RelativeDay(Formatters.DayKind.TODAY, ""), Formatters.relativeDay(at("2026-11-18", "08:30"), noon, zone, uk))
        assertEquals(Formatters.RelativeDay(Formatters.DayKind.YESTERDAY, ""), Formatters.relativeDay(at("2026-11-17", "20:00"), noon, zone, uk))
    }

    @Test fun relativeDayGivesAShortDateWithoutTheYearInTheCurrentYear() {
        assertEquals(Formatters.RelativeDay(Formatters.DayKind.DATE, "Mon 2 Nov"), Formatters.relativeDay(at("2026-11-02", "09:00"), noon, zone, uk))
        assertEquals(Formatters.RelativeDay(Formatters.DayKind.DATE, "Wed 14 Jan"), Formatters.relativeDay(at("2026-01-14", "09:00"), noon, zone, uk))
        // Two days back is a date, not "yesterday".
        assertEquals(Formatters.RelativeDay(Formatters.DayKind.DATE, "Mon 16 Nov"), Formatters.relativeDay(at("2026-11-16", "23:59"), noon, zone, uk))
    }

    @Test fun relativeDayAddsTheYearAndWeekdayForAnEarlierYear() {
        assertEquals(Formatters.RelativeDay(Formatters.DayKind.DATE, "Tue 18 Nov 2025"), Formatters.relativeDay(at("2025-11-18", "12:00"), noon, zone, uk))
        assertEquals(Formatters.RelativeDay(Formatters.DayKind.DATE, "Wed 31 Dec 2025"), Formatters.relativeDay(at("2025-12-31", "23:00"), noon, zone, uk))
    }

    @Test fun relativeDayFollowsTheZoneAroundMidnight() {
        // 23:59 and 00:00 local are different days even a minute apart.
        val justAfterMidnight = at("2026-11-18", "00:01")
        assertEquals(Formatters.DayKind.YESTERDAY, Formatters.relativeDay(at("2026-11-17", "23:59"), justAfterMidnight, zone, uk).kind)
        assertEquals(Formatters.DayKind.TODAY, Formatters.relativeDay(at("2026-11-18", "00:00"), justAfterMidnight, zone, uk).kind)
        // The same instant is "today" in one zone and "yesterday" in another.
        val instant = Instant.parse("2026-11-17T20:00:00Z")
        val now = Instant.parse("2026-11-18T01:00:00Z")
        assertEquals(Formatters.DayKind.YESTERDAY, Formatters.relativeDay(instant, now, ZoneId.of("UTC"), uk).kind)
        assertEquals(Formatters.DayKind.TODAY, Formatters.relativeDay(instant, now, zone, uk).kind)
    }

    @Test fun relativeDayAcrossNewYearIsYesterdayAndTheNewYearsDayAfterIsADate() {
        val newYear = at("2027-01-01", "10:00")
        assertEquals(Formatters.DayKind.YESTERDAY, Formatters.relativeDay(at("2026-12-31", "22:00"), newYear, zone, uk).kind)
        assertEquals(Formatters.RelativeDay(Formatters.DayKind.DATE, "Tue 30 Dec 2025"), Formatters.relativeDay(at("2025-12-30", "10:00"), newYear, zone, uk))
        assertEquals(Formatters.RelativeDay(Formatters.DayKind.DATE, "Wed 30 Dec 2026"), Formatters.relativeDay(at("2026-12-30", "10:00"), newYear, zone, uk))
    }

    @Test fun aFutureMomentIsAPlainDate() {
        assertEquals(Formatters.RelativeDay(Formatters.DayKind.DATE, "Thu 19 Nov"), Formatters.relativeDay(at("2026-11-19", "09:00"), noon, zone, uk))
    }

    @Test fun dateAlwaysCarriesTheYear() {
        assertEquals("12 Oct 2026", Formatters.date(LocalDate.of(2026, 10, 12), uk))
    }

    @Test fun timeFollowsTheTwelveOrTwentyFourHourSetting() {
        val evening = LocalTime.of(20, 0)
        assertEquals("20:00", Formatters.time(evening, is24Hour = true, uk))
        assertEquals("8:00 pm", Formatters.time(evening, is24Hour = false, uk))
        assertEquals("08:05", Formatters.time(LocalTime.of(8, 5), is24Hour = true, uk))
        assertEquals("12:30 am", Formatters.time(LocalTime.of(0, 30), is24Hour = false, uk))
    }

    @Test fun weekdaysAreSortedDeduplicatedAndJoined() {
        assertEquals("Mondays", Formatters.weekdays(listOf(1), uk))
        assertEquals("Mondays and Thursdays", Formatters.weekdays(listOf(4, 1, 4), uk))
        assertEquals("Mondays, Wednesdays and Fridays", Formatters.weekdays(listOf(5, 3, 1), uk))
        assertEquals("", Formatters.weekdays(listOf(0, 8), uk))
    }

    @Test fun amountsDropTrailingZeros() {
        assertEquals("1", Formatters.amount(1.0))
        assertEquals("0.5", Formatters.amount(0.5))
        assertEquals("2.25", Formatters.amount(2.25))
        assertEquals("12", Formatters.amount(12.0))
    }

    @Test fun knownUnitsMapToPluralsWhateverTheirCaseOrNumber() {
        assertEquals(R.plurals.unit_tablet, Formatters.pluralFor("Tablet"))
        assertEquals(R.plurals.unit_tablet, Formatters.pluralFor(" tablets "))
        assertEquals(R.plurals.unit_drop, Formatters.pluralFor("drops"))
        assertNull(Formatters.pluralFor("ml"))
        assertNull(Formatters.pluralFor("mg"))
    }
}
