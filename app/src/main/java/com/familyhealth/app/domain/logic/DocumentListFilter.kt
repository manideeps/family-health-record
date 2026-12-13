package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.DocumentType
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** What is wrong with the date range typed into the Documents filter sheet. */
enum class DocumentFilterDateError { InvalidFrom, InvalidTo, Reversed }

/**
 * The filters behind the Documents list's Filter button (DESIGN-V3 slice 5). Applied only when the user taps
 * "Show results", so the count on the button and the chips under the search always describe what the list shows.
 * Dates are kept as typed (`YYYY-MM-DD`) until [dateError] confirms they parse.
 */
data class DocumentListFilter(
    val type: DocumentType? = null,
    val dateFrom: String = "",
    val dateTo: String = "",
    val tag: String = "",
    val doctorId: String? = null,
    val abnormalOnly: Boolean = false,
) {
    private val from get() = dateFrom.trim()
    private val to get() = dateTo.trim()

    val hasDateRange: Boolean get() = from.isNotEmpty() || to.isNotEmpty()
    val hasTag: Boolean get() = tag.isNotBlank()

    /** One per kind of filter: type, date range (from and to count once), tag, doctor, abnormal results only. */
    val activeCount: Int
        get() = listOf(type != null, hasDateRange, hasTag, !doctorId.isNullOrBlank(), abnormalOnly).count { it }

    val isActive: Boolean get() = activeCount > 0

    /** Null when the range is usable (empty, one end, or two ordered ends). */
    fun dateError(): DocumentFilterDateError? {
        val start = from.takeIf { it.isNotEmpty() }?.let { parse(it) ?: return DocumentFilterDateError.InvalidFrom }
        val end = to.takeIf { it.isNotEmpty() }?.let { parse(it) ?: return DocumentFilterDateError.InvalidTo }
        return if (start != null && end != null && start.isAfter(end)) DocumentFilterDateError.Reversed else null
    }

    fun toSearchFilters() = DocumentSearchRules.DocumentSearchFilters(
        type = type,
        dateFrom = from.ifEmpty { null },
        dateTo = to.ifEmpty { null },
        tag = tag.trim().ifEmpty { null },
        doctorId = doctorId?.takeIf { it.isNotBlank() },
        abnormalOnly = abnormalOnly,
    )

    /**
     * The saved-state form: the original five entries first, then "1" when abnormal-only is on. [fromSaved] accepts
     * the older five-entry list, so state saved before this filter existed still restores.
     */
    fun toSaved(): List<String?> = listOf(type?.name, dateFrom, dateTo, tag, doctorId, if (abnormalOnly) "1" else "0")

    private fun parse(text: String): LocalDate? = try {
        LocalDate.parse(text)
    } catch (_: DateTimeParseException) {
        null
    }

    companion object {
        fun fromSaved(saved: List<String?>): DocumentListFilter = DocumentListFilter(
            type = saved.getOrNull(0)?.let(DocumentType::valueOf),
            dateFrom = saved.getOrNull(1).orEmpty(),
            dateTo = saved.getOrNull(2).orEmpty(),
            tag = saved.getOrNull(3).orEmpty(),
            doctorId = saved.getOrNull(4),
            abnormalOnly = saved.getOrNull(5) == "1",
        )
    }
}
