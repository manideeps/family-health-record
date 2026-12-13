package com.familyhealth.app.ui

import android.content.res.Resources
import com.familyhealth.app.R
import java.time.LocalDate
import java.time.Period
import java.time.temporal.ChronoUnit

/**
 * A person's age as the Family list and hub show it: days for a newborn, months up to two years, then whole years.
 * Pure so it is unit-testable; [label] turns it into words from the plurals in `strings_family.xml`.
 */
internal object PersonAge {
    enum class Unit { DAYS, MONTHS, YEARS }

    data class Age(val unit: Unit, val count: Int)

    /** Null for a blank, unparseable or future date of birth: an unknown age is never shown as 0 (P-2). */
    fun of(dateOfBirth: String, today: LocalDate): Age? {
        val born = runCatching { LocalDate.parse(dateOfBirth.trim()) }.getOrNull() ?: return null
        if (born.isAfter(today)) return null
        val period = Period.between(born, today)
        val totalMonths = period.toTotalMonths().toInt()
        return when {
            totalMonths < 1 -> Age(Unit.DAYS, ChronoUnit.DAYS.between(born, today).toInt())
            totalMonths < 24 -> Age(Unit.MONTHS, totalMonths)
            else -> Age(Unit.YEARS, period.years)
        }
    }

    fun label(resources: Resources, age: Age): String = when (age.unit) {
        Unit.DAYS -> resources.getQuantityString(R.plurals.family_age_days, age.count, age.count)
        Unit.MONTHS -> resources.getQuantityString(R.plurals.family_age_months, age.count, age.count)
        Unit.YEARS -> resources.getQuantityString(R.plurals.family_age_years, age.count, age.count)
    }
}
