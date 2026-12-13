package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.Bill
import com.familyhealth.app.domain.model.BillCategory
import com.familyhealth.app.domain.model.EntityId
import com.familyhealth.app.domain.model.InventoryEventReason

/** Refill bill links are created only through explicit stock adjustment; review/backfill never set them. */
object RefillBillLinking {
    fun eventReason(delta: Double): InventoryEventReason = when {
        delta > 0.0 -> InventoryEventReason.REFILL
        else -> InventoryEventReason.ADJUST
    }

    fun validateBillLink(delta: Double, billId: EntityId?, bill: Bill?) {
        if (billId == null) return
        require(delta > 0.0) { "Only refills can link a pharmacy bill" }
        val linked = requireNotNull(bill) { "Unknown bill" }
        require(linked.audit.deletedAt == null) { "Bill is no longer available" }
        require(linked.category == BillCategory.PHARMACY || linked.category == BillCategory.OTHER) {
            "Link a pharmacy or other bill from this person's records"
        }
    }

    fun eligibleBills(personId: EntityId, bills: List<Bill>): List<Bill> =
        bills.filter { bill ->
            bill.personId == personId &&
                bill.audit.deletedAt == null &&
                bill.category in setOf(BillCategory.PHARMACY, BillCategory.OTHER)
        }.sortedByDescending(Bill::date)
}
