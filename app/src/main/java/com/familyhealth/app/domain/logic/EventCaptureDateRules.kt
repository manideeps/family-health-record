package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.DatePrecision
import com.familyhealth.app.domain.repository.DocumentImport
import java.time.LocalDate
import java.time.Year
import java.time.YearMonth

/** Validates and normalizes capture dates, including approximate month/year placeholders. */
object EventCaptureDateRules {
    const val approximateHint =
        "Use approximate when you know the month or year but not the exact day. Review still confirms extracted details later."

    data class ParsedCaptureDate(
        val documentDate: String,
        val documentDateApproximate: Boolean,
        val datePrecision: DatePrecision,
    )

    fun normalize(rawDate: String, approximate: Boolean, precision: DatePrecision, eventScoped: Boolean): ParsedCaptureDate {
        val trimmed = rawDate.trim()
        return when (precision) {
            DatePrecision.DAY -> {
                val day = LocalDate.parse(trimmed)
                ParsedCaptureDate(day.toString(), approximate, DatePrecision.DAY)
            }
            DatePrecision.MONTH -> {
                require(approximate) { "Month precision requires marking the date as approximate." }
                val month = parseYearMonth(trimmed)
                ParsedCaptureDate("%04d-%02d-00".format(month.year, month.monthValue), true, DatePrecision.MONTH)
            }
            DatePrecision.YEAR -> {
                require(approximate) { "Year precision requires marking the date as approximate." }
                val year = parseYear(trimmed)
                ParsedCaptureDate("%04d-00-00".format(year.value), true, DatePrecision.YEAR)
            }
        }
    }

    fun validateImport(request: DocumentImport) {
        normalize(
            rawDate = request.documentDate,
            approximate = request.documentDateApproximate,
            precision = request.datePrecision,
            eventScoped = request.episodeId != null,
        )
    }

    fun isValidInput(rawDate: String, approximate: Boolean, precision: DatePrecision, eventScoped: Boolean): Boolean =
        runCatching { normalize(rawDate, approximate, precision, eventScoped) }.isSuccess

    private fun parseYearMonth(value: String): YearMonth {
        val normalized = value.trim()
        if (normalized.matches(Regex("\\d{4}-\\d{2}"))) {
            val parts = normalized.split('-')
            return YearMonth.of(parts[0].toInt(), parts[1].toInt())
        }
        return YearMonth.from(LocalDate.parse(normalized))
    }

    private fun parseYear(value: String): Year {
        val normalized = value.trim()
        return if (normalized.length == 4 && normalized.all(Char::isDigit)) {
            Year.of(normalized.toInt())
        } else {
            Year.from(LocalDate.parse(normalized))
        }
    }
}
