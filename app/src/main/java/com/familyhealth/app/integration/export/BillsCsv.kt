package com.familyhealth.app.integration.export

import com.familyhealth.app.domain.model.Bill
import com.familyhealth.app.domain.model.BillLineItem
import com.familyhealth.app.domain.model.Facility
import com.familyhealth.app.domain.model.Person

/**
 * The one bills spreadsheet, shared by the claim bundle, the event archive and the full export so they cannot drift.
 * Every cell goes through [ExportCsv] (formula-injection guard). Soft-deleted bills and line items are left out.
 */
object BillsCsv {
    val headers = listOf(
        "date", "person", "facility", "category", "amount", "currency",
        "claim_status", "line_items", "document_id", "bill_id",
    )

    fun table(
        bills: List<Bill>,
        people: List<Person>,
        facilities: List<Facility>,
        lineItems: List<BillLineItem>,
    ): String {
        val peopleById = people.associateBy { it.id }
        val facilitiesById = facilities.associateBy { it.id }
        val linesByBill = lineItems.filter { it.audit.deletedAt == null }
            .groupBy { it.billId }
            .mapValues { (_, lines) -> lines.sortedWith(compareBy({ it.lineIndex }, { it.id })) }
        val rows = bills.filter { it.audit.deletedAt == null }
            .sortedWith(compareBy({ it.date }, { it.id }))
            .map { bill ->
                listOf(
                    bill.date,
                    peopleById[bill.personId]?.name ?: bill.personId,
                    bill.facilityId?.let { facilitiesById[it]?.name }.orEmpty(),
                    bill.category.name,
                    bill.amount.toString(),
                    bill.currency,
                    bill.insuranceClaimStatus.name,
                    linesByBill[bill.id].orEmpty().joinToString("; ") { line ->
                        line.amount?.let { "${line.description}: $it" } ?: line.description
                    },
                    bill.documentId,
                    bill.id,
                )
            }
        return ExportCsv.table(headers, rows)
    }
}
