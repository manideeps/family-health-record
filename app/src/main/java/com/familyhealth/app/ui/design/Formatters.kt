package com.familyhealth.app.ui.design

import android.content.res.Resources
import com.familyhealth.app.R
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * One way to write dates, times and quantities (DESIGN-V3 VIS-07). Pure functions take the
 * clock-derived `today` and the system 12/24 h setting as arguments so they are unit-testable.
 */
object Formatters {
    /** "Mon 2 Nov" within [today]'s year, otherwise "12 Oct 2026". */
    fun day(date: LocalDate, today: LocalDate, locale: Locale = Locale.getDefault()): String =
        if (date.year == today.year) DateTimeFormatter.ofPattern("EEE d MMM", locale).format(date) else date(date, locale)

    /** How [relativeDay] reads: [TODAY] and [YESTERDAY] are words the caller localises; [DATE] carries its own text. */
    enum class DayKind { TODAY, YESTERDAY, DATE }

    /** [text] is the short date for [DayKind.DATE] ("Wed 18 Nov", "Tue 18 Nov 2025") and empty for the two words. */
    data class RelativeDay(val kind: DayKind, val text: String)

    /**
     * Which day [at] falls on in [zone], compared with [now] in the same zone: today, yesterday, or a short date with
     * the weekday ("Wed 18 Nov"), plus the year when it is not [now]'s year. A moment in the future is a plain date.
     */
    fun relativeDay(at: Instant, now: Instant, zone: ZoneId, locale: Locale = Locale.getDefault()): RelativeDay {
        val date = at.atZone(zone).toLocalDate()
        val today = now.atZone(zone).toLocalDate()
        return when (date) {
            today -> RelativeDay(DayKind.TODAY, "")
            today.minusDays(1) -> RelativeDay(DayKind.YESTERDAY, "")
            else -> RelativeDay(
                DayKind.DATE,
                if (date.year == today.year) day(date, today, locale)
                else DateTimeFormatter.ofPattern("EEE d MMM yyyy", locale).format(date),
            )
        }
    }

    /** Always with the year: "12 Oct 2026". */
    fun date(date: LocalDate, locale: Locale = Locale.getDefault()): String =
        DateTimeFormatter.ofPattern("d MMM yyyy", locale).format(date)

    /** "20:00" or "8:00 pm", following the system setting passed as [is24Hour]. */
    fun time(time: LocalTime, is24Hour: Boolean, locale: Locale = Locale.getDefault()): String =
        if (is24Hour) DateTimeFormatter.ofPattern("HH:mm", locale).format(time)
        else DateTimeFormatter.ofPattern("h:mm a", locale).format(time).lowercase(locale)

    /** "Mondays", "Mondays and Thursdays", "Mondays, Wednesdays and Fridays"; ISO 1..7 day numbers. */
    fun weekdays(days: Collection<Int>, locale: Locale = Locale.getDefault()): String {
        val names = days.filter { it in 1..7 }.distinct().sorted()
            .map { DayOfWeek.of(it).getDisplayName(TextStyle.FULL, locale) + "s" }
        return when (names.size) {
            0 -> ""
            1 -> names.single()
            else -> names.dropLast(1).joinToString(", ") + " and " + names.last()
        }
    }

    /** Dose and stock amounts without trailing zeros: 1.0 → "1", 0.5 → "0.5", 2.25 → "2.25". */
    fun amount(value: Double): String = BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()

    /** "1 tablet", "5 tablets", "0.5 tablets", "2.5 ml"; units without a plural entry are left as written. */
    fun quantity(resources: Resources, value: Double, unit: String): String {
        val text = amount(value)
        // A no-break space keeps the amount and its unit on one line, as the plural resources do.
        val plural = pluralFor(unit) ?: return if (unit.isBlank()) text else "$text ${unit.trim()}"
        val count = if (value == Math.floor(value) && value <= Int.MAX_VALUE) value.toInt() else Int.MAX_VALUE
        return resources.getQuantityString(plural, count, text)
    }

    /** Whole counts use the plural rules; fractional amounts take the "other" form, as CLDR does for decimals. */
    internal fun pluralFor(unit: String): Int? = when (unit.trim().lowercase(Locale.ROOT).removeSuffix("s")) {
        "tablet", "tab" -> R.plurals.unit_tablet
        "capsule", "cap" -> R.plurals.unit_capsule
        "drop" -> R.plurals.unit_drop
        "puff" -> R.plurals.unit_puff
        "sachet" -> R.plurals.unit_sachet
        "dose" -> R.plurals.unit_dose
        else -> null
    }
}
