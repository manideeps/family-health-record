package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.InventoryItem
import com.familyhealth.app.domain.model.InventoryUnit
import com.familyhealth.app.domain.model.MedicationPlan
import kotlin.math.abs

/** Device-counter readings are recorded only through explicit inhaler reconciliation UI; review/backfill never set them. */
object InhalerReconciliation {
    fun eligible(item: InventoryItem?, plan: MedicationPlan): Boolean =
        item != null && item.unit == InventoryUnit.PUFF && item.personId == plan.personId &&
            (item.planId == null || item.planId == plan.id)

    fun validateDeviceCounter(deviceCounterPuffs: Double) {
        require(deviceCounterPuffs.isFinite() && deviceCounterPuffs >= 0.0) { "Enter a non-negative puff count from the device" }
    }

    fun syncDelta(appQuantity: Double, deviceCounterPuffs: Double): Double = deviceCounterPuffs - appQuantity

    fun hasMismatch(appQuantity: Double, deviceCounterPuffs: Double?, tolerance: Double = 0.001): Boolean =
        deviceCounterPuffs != null && abs(appQuantity - deviceCounterPuffs) > tolerance
}
