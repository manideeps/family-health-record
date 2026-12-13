package com.familyhealth.app.integration.export

import com.familyhealth.app.domain.model.*
import kotlinx.serialization.json.*

/** FHIR-inspired JSON bundles for full export; not validated FHIR. */
object FhirLikeExport {
    fun patientBundle(people: List<Person>): String = encode(people.map { person ->
        buildJsonObject {
            put("resourceType", "Patient")
            put("id", person.id)
            put("name", person.name)
            put("birthDate", person.dateOfBirth)
            put("gender", person.sex.name.lowercase())
            person.bloodGroup?.let { put("bloodGroup", it) }
        }
    })

    fun observationBundle(state: HealthState): String {
        val labs = state.recentLabs.filter { it.audit.deletedAt == null }.map { result ->
            buildJsonObject {
                put("resourceType", "Observation")
                put("id", result.id)
                put("subject", result.personId)
                put("code", result.code)
                put("effectiveDateTime", result.sampleDate)
                result.valueNumber?.let { put("valueQuantity", buildJsonObject { put("value", it); put("unit", result.unitAsPrinted ?: result.unitCanonical) }) }
                result.valueText?.let { put("valueString", it) }
                put("interpretation", result.flag.name)
            }
        }
        val vitals = state.recentVitals.filter { it.audit.deletedAt == null }.map { vital ->
            buildJsonObject {
                put("resourceType", "Observation")
                put("id", vital.id)
                put("subject", vital.personId)
                put("code", vital.type.name)
                put("effectiveDateTime", vital.at)
                put("valueQuantity", buildJsonObject { put("value", vital.value1); vital.value2?.let { put("value2", it) }; put("unit", vital.unit) })
            }
        }
        return encode(labs + vitals)
    }

    fun medicationRequestBundle(plans: List<MedicationPlan>): String = encode(
        plans.filter { it.audit.deletedAt == null }.map { plan ->
            buildJsonObject {
                put("resourceType", "MedicationRequest")
                put("id", plan.id)
                put("subject", plan.personId)
                put("medication", plan.label)
                put("dose", "${plan.doseAmount} ${plan.doseUnit}")
                put("status", if (plan.active) "active" else "completed")
                put("authoredOn", plan.startDate)
                plan.endDate?.let { put("validUntil", it) }
            }
        },
    )

    fun medicationStatementBundle(events: List<DoseEvent>): String = encode(
        events.map { event ->
            buildJsonObject {
                put("resourceType", "MedicationStatement")
                put("id", event.id)
                put("subject", event.personId)
                put("medicationRequest", event.planId)
                put("status", event.action.name.lowercase())
                put("effectiveDateTime", event.loggedAt)
                event.scheduledAt?.let { put("scheduledDateTime", it) }
                put("dose", event.amount)
            }
        },
    )

    fun immunizationBundle(immunizations: List<Immunization>): String = encode(
        immunizations.filter { it.audit.deletedAt == null }.map { dose ->
            buildJsonObject {
                put("resourceType", "Immunization")
                put("id", dose.id)
                put("patient", dose.personId)
                put("vaccineCode", dose.code)
                put("occurrenceDateTime", dose.dateGiven)
                put("status", dose.status.name.lowercase())
            }
        },
    )

    fun documentReferenceBundle(documents: List<HealthDocument>): String = encode(
        documents.filter { it.audit.deletedAt == null }.map { document ->
            buildJsonObject {
                put("resourceType", "DocumentReference")
                put("id", document.id)
                put("subject", document.personId)
                put("type", document.type.name)
                put("date", document.documentDate)
                put("description", document.title)
                put("status", document.status.name.lowercase())
            }
        },
    )

    fun appointmentBundle(appointments: List<Appointment>): String = encode(
        appointments.filter { it.audit.deletedAt == null }.map { appointment ->
            buildJsonObject {
                put("resourceType", "Appointment")
                put("id", appointment.id)
                put("subject", appointment.personId)
                put("start", appointment.date)
                put("status", appointment.status.name.lowercase())
                appointment.doctorId?.let { put("practitioner", it) }
            }
        },
    )

    fun serviceRequestBundle(orders: List<MedicalOrder>): String = encode(
        orders.filter { it.audit.deletedAt == null }.map { order ->
            buildJsonObject {
                put("resourceType", "ServiceRequest")
                put("id", order.id)
                put("subject", order.personId)
                put("code", order.labTestCode ?: order.freeText)
                put("status", order.status.name.lowercase())
            }
        },
    )

    private fun encode(entries: List<JsonObject>): String =
        Json { prettyPrint = true }.encodeToString(buildJsonObject { put("entry", JsonArray(entries)) })
}
