package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** Attaches due user-confirmed standing orders to the next visit; review/backfill never attach them. */
object StandingOrderFulfilment {
    data class AttachProposal(
        val standingOrder: StandingOrder,
        val orderId: String,
        val kind: OrderKind,
        val labTestCode: String?,
        val freeText: String,
        val fasting: Boolean,
        val turnaroundDays: Int,
    )

    fun anchorDate(order: StandingOrder, planStartDate: LocalDate, zoneId: ZoneId): LocalDate =
        order.lastDoneAt?.let { Instant.ofEpochMilli(it).atZone(zoneId).toLocalDate() } ?: planStartDate

    fun dueDate(order: StandingOrder, planStartDate: LocalDate, zoneId: ZoneId): LocalDate =
        anchorDate(order, planStartDate, zoneId).plusDays(order.everyDays.toLong())

    fun isDueForAttachment(
        order: StandingOrder,
        planStartDate: LocalDate,
        zoneId: ZoneId,
        today: LocalDate,
        leadDays: Int = 7,
    ): Boolean {
        if (order.status != StandingOrderStatus.ACTIVE) return false
        val preparationStart = dueDate(order, planStartDate, zoneId).minusDays(leadDays.toLong())
        return !today.isBefore(preparationStart)
    }

    fun attachOrderId(standingOrderId: String, appointmentId: String): String =
        UUID.nameUUIDFromBytes("attach:$standingOrderId:$appointmentId".toByteArray()).toString()

    fun standingOrderMatchKeys(order: StandingOrder): Set<String> = buildSet {
        order.labTestCode?.trim()?.takeIf(String::isNotEmpty)?.let { add("${OrderKind.LAB_TEST}:code:${it.lowercase()}") }
        order.freeText.trim().takeIf(String::isNotEmpty)?.let { add("${OrderKind.LAB_TEST}:text:${it.lowercase().replace(Regex("\\s+"), " ")}") }
    }

    fun medicalOrderMatchKeys(order: MedicalOrder): Set<String> = buildSet {
        order.labTestCode?.trim()?.takeIf(String::isNotEmpty)?.let { add("${order.kind}:code:${it.lowercase()}") }
        order.freeText.trim().takeIf(String::isNotEmpty)?.let { add("${order.kind}:text:${it.lowercase().replace(Regex("\\s+"), " ")}") }
    }

    fun proposals(
        appointment: Appointment,
        standingOrders: List<StandingOrder>,
        plans: Map<String, MedicationPlan>,
        existingOrders: List<MedicalOrder>,
        catalog: List<LabTest>,
        zoneId: ZoneId,
        today: LocalDate,
        leadDays: Int = appointment.leadDaysForTests,
    ): List<AttachProposal> {
        val existingKeys = existingOrders.flatMap(::medicalOrderMatchKeys).toMutableSet()
        val existingIds = existingOrders.map { it.id }.toSet()
        return standingOrders.mapNotNull { standing ->
            if (standing.personId != appointment.personId || standing.status != StandingOrderStatus.ACTIVE) return@mapNotNull null
            val plan = plans[standing.planId] ?: return@mapNotNull null
            if (!plan.active) return@mapNotNull null
            val planStart = runCatching { LocalDate.parse(plan.startDate) }.getOrNull() ?: return@mapNotNull null
            if (!isDueForAttachment(standing, planStart, zoneId, today, leadDays)) return@mapNotNull null
            val orderId = attachOrderId(standing.id, appointment.id)
            if (orderId in existingIds) return@mapNotNull null
            val keys = standingOrderMatchKeys(standing)
            if (keys.any(existingKeys::contains)) return@mapNotNull null
            existingKeys += keys
            val catalogEntry = standing.labTestCode?.let { code -> catalog.firstOrNull { it.code.equals(code, ignoreCase = true) } }
            AttachProposal(
                standingOrder = standing,
                orderId = orderId,
                kind = OrderKind.LAB_TEST,
                labTestCode = standing.labTestCode,
                freeText = standing.freeText,
                fasting = catalogEntry?.fastingRequired == true,
                turnaroundDays = catalogEntry?.defaultTurnaroundDays ?: 0,
            )
        }
    }

    fun standingOrderIdForAttachedOrder(orderId: String, appointmentId: String, standingOrders: List<StandingOrder>): String? =
        standingOrders.firstOrNull { attachOrderId(it.id, appointmentId) == orderId }?.id
}
