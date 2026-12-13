package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.MedicationPlan
import com.familyhealth.app.domain.model.StandingOrder
import com.familyhealth.app.domain.model.StandingOrderStatus
import java.util.UUID

/** Suggests monitoring standing orders from bundled reference data; review/backfill never create them. */
object MonitoringStandingOrders {
    fun suggestionsForPlan(
        plan: MedicationPlan,
        medicineSalt: String,
        existing: List<StandingOrder>,
    ): List<StandingOrder> {
        if (!plan.active) return emptyList()
        val tests = MonitoringSchedule.testsForSalt(medicineSalt)
        if (tests.isEmpty()) return emptyList()
        return tests.mapNotNull { test ->
            val key = orderKey(plan.id, test.labTestCode, test.displayName)
            if (existing.any { orderKey(it) == key && it.status != StandingOrderStatus.DISMISSED }) return@mapNotNull null
            StandingOrder(
                id = stableId(plan.id, test.labTestCode, test.displayName),
                personId = plan.personId,
                planId = plan.id,
                labTestCode = test.labTestCode,
                freeText = test.displayName,
                everyDays = test.defaultEveryDays,
                suggestedEveryDays = test.defaultEveryDays,
                status = StandingOrderStatus.SUGGESTED,
                audit = plan.audit,
            )
        }
    }

    fun validateEveryDays(everyDays: Int) {
        require(everyDays > 0) { "Enter a positive interval in days" }
        require(everyDays <= 3650) { "Interval looks too long; enter what your doctor advised" }
    }

    fun confirm(order: StandingOrder, everyDays: Int): StandingOrder {
        require(order.status == StandingOrderStatus.SUGGESTED) { "Only suggested monitoring can be confirmed" }
        validateEveryDays(everyDays)
        return order.copy(everyDays = everyDays, status = StandingOrderStatus.ACTIVE)
    }

    fun dismiss(order: StandingOrder): StandingOrder {
        require(order.status == StandingOrderStatus.SUGGESTED) { "Only suggested monitoring can be dismissed" }
        return order.copy(status = StandingOrderStatus.DISMISSED)
    }

    fun deactivateForPlan(orders: List<StandingOrder>, planId: String): List<StandingOrder> =
        orders.filter { it.planId == planId && it.status == StandingOrderStatus.ACTIVE }
            .map { it.copy(status = StandingOrderStatus.DISMISSED) }

    private fun orderKey(order: StandingOrder): String = orderKey(order.planId, order.labTestCode, order.freeText)

    private fun orderKey(planId: String, labTestCode: String?, freeText: String): String =
        "$planId:${labTestCode?.uppercase() ?: freeText.trim().lowercase()}"

    private fun stableId(planId: String, labTestCode: String?, freeText: String): String =
        UUID.nameUUIDFromBytes("standing:$planId:${labTestCode ?: freeText}".toByteArray()).toString()
}
