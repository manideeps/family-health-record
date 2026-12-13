package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

data class OrderFulfilmentMatch(
    val matchedCount: Int,
    val requiredCount: Int,
    val summary: String,
)

data class OrderFulfilmentSuggestion(
    val order: MedicalOrder,
    val appointment: Appointment,
    val match: OrderFulfilmentMatch,
    val eligible: Boolean,
    val ineligibleReason: String? = null,
)

data class OrderFulfilmentContext(
    val personId: EntityId,
    val sampleDate: LocalDate,
    val resultCodes: Set<String>,
    val orders: List<MedicalOrder>,
    val appointments: List<Appointment>,
    val catalog: List<LabTest>,
    val documents: Map<EntityId, HealthDocument>,
    val visits: Map<EntityId, Visit>,
)

object OrderFulfilment {
    const val APPOINTMENT_WINDOW_DAYS = 45L
    const val PANEL_COVERAGE_THRESHOLD = 0.70

    fun suggest(context: OrderFulfilmentContext): List<OrderFulfilmentSuggestion> {
        val appointmentById = context.appointments.associateBy { it.id }
        val normalizedResults = context.resultCodes.map { it.trim().uppercase() }.filter { it.isNotEmpty() }.toSet()
        if (normalizedResults.isEmpty()) return emptyList()

        return context.orders
            .asSequence()
            .filter { it.personId == context.personId && it.audit.deletedAt == null }
            .filter { it.status in setOf(OrderStatus.PENDING, OrderStatus.BOOKED) }
            .filter { it.kind == OrderKind.LAB_TEST }
            .mapNotNull { order ->
                val appointment = appointmentById[order.appointmentId] ?: return@mapNotNull null
                if (appointment.status == AppointmentStatus.CANCELLED) return@mapNotNull null
                val orderCode = resolveOrderCode(order, context.catalog) ?: return@mapNotNull null
                val match = matchCoverage(orderCode, context.catalog, normalizedResults) ?: return@mapNotNull null
                val eligibility = eligibility(context, order, appointment)
                OrderFulfilmentSuggestion(
                    order = order,
                    appointment = appointment,
                    match = match,
                    eligible = eligibility == null,
                    ineligibleReason = eligibility,
                )
            }
            .sortedWith(compareByDescending<OrderFulfilmentSuggestion> { it.eligible }.thenBy { it.appointment.date }.thenBy { it.order.freeText })
            .toList()
    }

    fun resolveOrderCode(order: MedicalOrder, catalog: List<LabTest>): String? {
        order.labTestCode?.trim()?.takeIf { it.isNotEmpty() }?.let { return it.uppercase() }
        val text = order.freeText.trim()
        if (text.isEmpty()) return null
        catalog.firstOrNull { it.code.equals(text, ignoreCase = true) }?.let { return it.code.uppercase() }
        catalog.firstOrNull { it.displayName.equals(text, ignoreCase = true) }?.let { return it.code.uppercase() }
        val normalized = text.lowercase().replace(Regex("[^a-z0-9]"), "")
        catalog.firstOrNull { test ->
            test.code.equals(text, ignoreCase = true) ||
                test.displayName.lowercase().replace(Regex("[^a-z0-9]"), "") == normalized
        }?.let { return it.code.uppercase() }
        return when (normalized) {
            "cbc", "completebloodcount" -> "CBC"
            "lft", "liverfunctiontest", "liverfunctiontests" -> "LFT"
            "esr" -> "ESR"
            "crp", "creactiveprotein" -> "CRP"
            else -> text.uppercase().takeIf { catalog.any { test -> test.code.equals(it, ignoreCase = true) } }
        }
    }

    fun matchCoverage(orderCode: String, catalog: List<LabTest>, resultCodes: Set<String>): OrderFulfilmentMatch? {
        val test = catalog.firstOrNull { it.code.equals(orderCode, ignoreCase = true) } ?: return null
        if (test.isPanel) {
            val members = test.panelMembers.map { it.uppercase() }.distinct()
            if (members.isEmpty()) return null
            val matched = members.count { it in resultCodes }
            val ratio = matched.toDouble() / members.size
            if (ratio < PANEL_COVERAGE_THRESHOLD) return null
            return OrderFulfilmentMatch(matched, members.size, "${test.code}: $matched of ${members.size}")
        }
        if (orderCode.uppercase() !in resultCodes) return null
        return OrderFulfilmentMatch(1, 1, orderCode.uppercase())
    }

    fun sourceVisitDate(
        order: MedicalOrder,
        appointment: Appointment,
        documents: Map<EntityId, HealthDocument>,
        visits: Map<EntityId, Visit>,
    ): LocalDate? {
        order.sourceDocumentId?.let { documentId ->
            documents[documentId]?.documentDate?.let { date ->
                runCatching { LocalDate.parse(date) }.getOrNull()?.let { return it }
            }
        }
        appointment.sourceVisitId?.let { visitId ->
            visits[visitId]?.date?.let { date ->
                runCatching { LocalDate.parse(date) }.getOrNull()?.let { return it }
            }
        }
        return null
    }

    fun eligibility(
        context: OrderFulfilmentContext,
        order: MedicalOrder,
        appointment: Appointment,
    ): String? {
        if (order.personId != context.personId) return "Order belongs to another patient"
        val appointmentDate = runCatching { LocalDate.parse(appointment.date) }.getOrNull()
            ?: return "Appointment date is invalid"
        if (!withinAppointmentWindow(context.sampleDate, appointmentDate)) {
            return "Sample date is outside the ±${APPOINTMENT_WINDOW_DAYS}-day visit window"
        }
        val sourceVisitDate = sourceVisitDate(order, appointment, context.documents, context.visits)
            ?: return "Source visit date is unknown"
        if (!context.sampleDate.isAfter(sourceVisitDate)) {
            return "Sample date must be after the source visit (${sourceVisitDate})"
        }
        return null
    }

    fun withinAppointmentWindow(sampleDate: LocalDate, appointmentDate: LocalDate): Boolean =
        abs(ChronoUnit.DAYS.between(sampleDate, appointmentDate)) <= APPOINTMENT_WINDOW_DAYS
}
