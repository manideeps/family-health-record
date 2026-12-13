package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*

object EmergencyCardRules {
    const val hint = "Emergency contacts and insurance are for urgent care only. Edit explicitly; review never fills these fields."

    fun validateSettings(settings: EmergencyCardSettings) {
        require(settings.insuranceProvider.length <= 120) { "Insurance provider is too long." }
        require(settings.insuranceNumber.length <= 80) { "Policy number is too long." }
        require(settings.extraNotes.length <= 500) { "Extra notes are too long." }
    }

    fun validateContact(contact: EmergencyContact) {
        require(contact.name.isNotBlank()) { "Contact name is required." }
        require(contact.phone.isNotBlank()) { "Contact phone is required." }
        require(contact.name.length <= 80 && contact.phone.length <= 40 && contact.relationship.length <= 40) {
            "Contact details are too long."
        }
    }
}

data class EmergencyCardSnapshot(
    val personName: String,
    val bloodGroupLine: String?,
    val allergyLines: List<String>,
    val conditionLines: List<String>,
    val medicineLines: List<String>,
    val doctorLines: List<String>,
    val insuranceLine: String?,
    val contactLines: List<String>,
    val extraNotes: String?,
    val demoLabel: String?,
)

object EmergencyCardContent {
    fun build(state: HealthState, personId: EntityId): EmergencyCardSnapshot? {
        val person = state.people.firstOrNull { it.id == personId && it.audit.deletedAt == null } ?: return null
        val settings = state.emergencyCards.firstOrNull { it.personId == person.id && it.audit.deletedAt == null }
        val allergies = state.allergies.filter { it.personId == person.id }.sortedBy { it.substance.lowercase() }
        val conditions = state.conditions.filter { it.personId == person.id && it.status == ConditionStatus.ACTIVE }
        val doctorsById = state.doctors.associateBy { it.id }
        val doctorIds = (state.visits.filter { it.personId == person.id && it.audit.deletedAt == null }.mapNotNull { it.doctorId } +
            state.appointments.filter { it.personId == person.id && it.audit.deletedAt == null }.mapNotNull { it.doctorId })
            .distinct()
        val doctorLines = doctorIds.mapNotNull { id ->
            doctorsById[id]?.let { doctor ->
                val phone = doctor.phone?.takeIf { it.isNotBlank() } ?: return@let null
                "${doctor.name} · $phone"
            }
        }
        val medicineLines = state.activePlans.filter { it.personId == person.id }.sortedBy { it.label.lowercase() }
            .map { "${it.label} · ${formatDose(it.doseAmount, it.doseUnit)}" }
        val contacts = state.emergencyContacts.filter { it.personId == person.id && it.audit.deletedAt == null }
            .sortedWith(compareBy({ it.sortOrder }, { it.name.lowercase() }))
            .map { contact ->
                val relation = contact.relationship.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                "${contact.name}$relation · ${contact.phone}"
            }
        val insuranceLine = settings?.let {
            when {
                it.insuranceProvider.isNotBlank() && it.insuranceNumber.isNotBlank() -> "${it.insuranceProvider} · ${it.insuranceNumber}"
                it.insuranceProvider.isNotBlank() -> it.insuranceProvider
                it.insuranceNumber.isNotBlank() -> "Policy ${it.insuranceNumber}"
                else -> null
            }
        }
        val showBlood = settings?.showBloodGroup != false
        return EmergencyCardSnapshot(
            personName = person.name,
            bloodGroupLine = if (showBlood) person.bloodGroup?.let { "Blood group: $it" } else null,
            allergyLines = allergies.map(ClinicalProfileRules::allergyLine),
            conditionLines = conditions.map(ClinicalProfileRules::conditionLine),
            medicineLines = medicineLines,
            doctorLines = doctorLines,
            insuranceLine = insuranceLine,
            contactLines = contacts,
            extraNotes = settings?.extraNotes?.takeIf { it.isNotBlank() },
            demoLabel = state.demoLabel?.takeIf { state.isDemoDataVisible },
        )
    }

    private fun formatDose(amount: Double, unit: String): String =
        if (amount % 1.0 == 0.0) "${amount.toInt()} $unit" else "$amount $unit"
}
