package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import java.util.UUID

/** Per-doctor preparation defaults; review/backfill never update these without explicit user action. */
object DoctorDefaults {
    data class ApplyProposal(
        val test: DoctorUsualTest,
        val orderId: String,
        val kind: OrderKind,
        val labTestCode: String?,
        val freeText: String,
        val fasting: Boolean,
        val turnaroundDays: Int,
    )

    fun validateLeadDays(days: Int): Int {
        require(days >= 0) { "Test lead days cannot be negative" }
        require(days <= 90) { "Test lead days look too large; confirm with your clinician" }
        return days
    }

    fun preparedDoctor(
        doctor: Doctor,
        defaultLeadDaysForTests: Int,
        notes: String,
        usualTests: List<DoctorUsualTest>,
    ): Doctor = doctor.copy(
        defaultLeadDaysForTests = validateLeadDays(defaultLeadDaysForTests),
        notes = notes.trim(),
        usualTests = usualTests.mapNotNull(::normalizeUsualTest).distinctBy(::matchKey),
    )

    fun matchKey(test: DoctorUsualTest): String = buildString {
        test.labTestCode?.trim()?.takeIf(String::isNotEmpty)?.let { append("${test.kind}:code:${it.lowercase()}") }
            ?: append("${test.kind}:text:${test.freeText.trim().lowercase().replace(Regex("\\s+"), " ")}")
    }

    fun orderMatchKeys(order: MedicalOrder): Set<String> = buildSet {
        order.labTestCode?.trim()?.takeIf(String::isNotEmpty)?.let { add("${order.kind}:code:${it.lowercase()}") }
        order.freeText.trim().takeIf(String::isNotEmpty)?.let { add("${order.kind}:text:${it.lowercase().replace(Regex("\\s+"), " ")}") }
    }

    fun applyOrderId(testKey: String, appointmentId: String): String =
        UUID.nameUUIDFromBytes("doctor-default:$testKey:$appointmentId".toByteArray()).toString()

    fun learnFromOrders(existing: List<DoctorUsualTest>, orders: List<MedicalOrder>): List<DoctorUsualTest> {
        val existingKeys = existing.map(::matchKey).toMutableSet()
        val learned = linkedMapOf<String, DoctorUsualTest>()
        orders.forEach { order ->
            val test = orderToUsualTest(order) ?: return@forEach
            val key = matchKey(test)
            if (key in existingKeys || key in learned) return@forEach
            learned[key] = test
            existingKeys += key
        }
        return existing + learned.values
    }

    fun applyProposals(
        appointment: Appointment,
        doctor: Doctor,
        existingOrders: List<MedicalOrder>,
        catalog: List<LabTest>,
    ): List<ApplyProposal> {
        if (doctor.usualTests.isEmpty()) return emptyList()
        val existingKeys = existingOrders.flatMap(::orderMatchKeys).toMutableSet()
        val existingIds = existingOrders.map { it.id }.toSet()
        return doctor.usualTests.mapNotNull { test ->
            val key = matchKey(test)
            if (key in existingKeys) return@mapNotNull null
            val orderId = applyOrderId(key, appointment.id)
            if (orderId in existingIds) return@mapNotNull null
            existingKeys += key
            val catalogEntry = test.labTestCode?.let { code -> catalog.firstOrNull { it.code.equals(code, ignoreCase = true) } }
            ApplyProposal(
                test = test,
                orderId = orderId,
                kind = test.kind,
                labTestCode = test.labTestCode,
                freeText = test.freeText,
                fasting = test.fasting || catalogEntry?.fastingRequired == true,
                turnaroundDays = when {
                    test.turnaroundDays > 0 -> test.turnaroundDays
                    catalogEntry != null -> catalogEntry.defaultTurnaroundDays
                    else -> 0
                },
            )
        }
    }

    fun inheritLeadDays(appointment: Appointment, doctor: Doctor?): Appointment =
        if (doctor != null && appointment.doctorId == doctor.id) {
            appointment.copy(leadDaysForTests = doctor.defaultLeadDaysForTests)
        } else {
            appointment
        }

    fun usualTestSummary(test: DoctorUsualTest): String =
        test.labTestCode?.takeIf(String::isNotBlank) ?: test.freeText

    private fun normalizeUsualTest(test: DoctorUsualTest): DoctorUsualTest? {
        val code = test.labTestCode?.trim()?.takeIf(String::isNotEmpty)
        val text = test.freeText.trim()
        if (code == null && text.isBlank()) return null
        return test.copy(
            labTestCode = code,
            freeText = text.ifBlank { code.orEmpty() },
            turnaroundDays = test.turnaroundDays.coerceAtLeast(0),
        )
    }

    private fun orderToUsualTest(order: MedicalOrder): DoctorUsualTest? {
        val code = order.labTestCode?.trim()?.takeIf(String::isNotEmpty)
        val text = order.freeText.trim()
        if (code == null && text.isBlank()) return null
        return DoctorUsualTest(
            kind = order.kind,
            labTestCode = code,
            freeText = text.ifBlank { code.orEmpty() },
            fasting = order.fasting,
            turnaroundDays = order.turnaroundDays,
        )
    }
}
