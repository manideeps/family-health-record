package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.Bill
import com.familyhealth.app.domain.model.BillCategory
import com.familyhealth.app.domain.model.DocumentStatus
import com.familyhealth.app.domain.model.HealthDocument

object BillClaimRules {
    fun canUpdateClaimStatus(document: HealthDocument?): Boolean =
        document == null || document.status == DocumentStatus.CONFIRMED

    const val blockedReason = "Confirm this bill in review before updating claim status."
}

object BillSpendSummary {
    data class CategoryTotal(val category: BillCategory, val currency: String, val amount: Double)

    data class YearTotal(
        val year: Int,
        val categories: List<CategoryTotal>,
        val totalsByCurrency: Map<String, Double>,
    )

    fun summarize(bills: List<Bill>): List<YearTotal> =
        bills
            .groupBy { billYear(it.date) }
            .map { (year, rows) ->
                val categories = rows
                    .groupBy { it.category to it.currency }
                    .map { (key, grouped) ->
                        CategoryTotal(key.first, key.second, grouped.sumOf(Bill::amount))
                    }
                    .sortedWith(compareBy({ it.category.name }, { it.currency }))
                val totalsByCurrency = rows.groupBy(Bill::currency).mapValues { (_, grouped) -> grouped.sumOf(Bill::amount) }
                YearTotal(year, categories, totalsByCurrency)
            }
            .sortedByDescending { it.year }

    private fun billYear(date: String): Int = date.take(4).toIntOrNull() ?: 0
}
