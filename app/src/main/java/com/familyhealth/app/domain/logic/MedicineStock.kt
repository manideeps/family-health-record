package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.InventoryItem
import com.familyhealth.app.domain.model.MedicationPlan
import java.time.LocalDate

/** How a medicine's stock reads on its card (DESIGN-V3 R-4): one fact has one state. */
enum class StockState {
    /** No stock count was ever recorded for this plan. */
    UNKNOWN,
    OK,
    /** At or below the item's `lowStockDays`. */
    LOW,
    /** Nothing on hand. */
    EMPTY,
    /** The recorded expiry date has passed. */
    EXPIRED,
}

data class StockStatus(val state: StockState, val item: InventoryItem?, val daysLeft: Double?) {
    /** True when the next required action is a refill (R-5). */
    val needsRefill: Boolean get() = state == StockState.LOW || state == StockState.EMPTY || state == StockState.EXPIRED
}

object MedicineStock {
    /**
     * [plans] are the person's plans, used to estimate days left from current use. Empty and expired stock win over
     * low stock, because there is nothing safe left to count down.
     */
    fun status(item: InventoryItem?, plans: List<MedicationPlan>, today: LocalDate): StockStatus {
        if (item == null) return StockStatus(StockState.UNKNOWN, null, null)
        val daysLeft = InventoryCalculations.daysLeft(item, plans)
        val expired = item.expiryDate?.let { runCatching { LocalDate.parse(it).isBefore(today) }.getOrDefault(false) } == true
        val state = when {
            item.displayQuantity <= 0.0 -> StockState.EMPTY
            expired -> StockState.EXPIRED
            daysLeft != null && daysLeft <= item.lowStockDays -> StockState.LOW
            else -> StockState.OK
        }
        return StockStatus(state, item, daysLeft)
    }
}
