package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

data class VaccineKey(val code: String, val doseNumber: Int) {
    companion object {
        fun of(code: String, doseNumber: Int) = VaccineKey(code.trim().lowercase(), doseNumber)
        fun of(immunization: Immunization) = of(immunization.code, immunization.doseNumber)
    }
}

data class IapScheduleRow(
    val entry: VaccineScheduleEntry,
    val immunization: Immunization?,
    val dueDate: LocalDate,
    val status: ImmunizationStatus,
)

object IapSchedule {
    private var bundle: IapScheduleBundle? = null

    fun install(catalog: IapScheduleBundle) {
        bundle = catalog
    }

    fun isInstalled(): Boolean = bundle != null

    val version: String get() = requireBundle().version
    val label: String get() = requireBundle().label
    val verifyPrompt: String get() = requireBundle().verifyPrompt
    val entries: List<VaccineScheduleEntry> get() = requireBundle().entries

    private fun requireBundle(): IapScheduleBundle =
        bundle ?: error("IAP schedule catalog is not installed")

    fun eligible(person: Person): Boolean = person.isChildOverride == true && person.dateOfBirth.isNotBlank()

    fun matchScheduleEntry(name: String, doseNumber: Int): VaccineScheduleEntry? {
        val token = normalizeToken(name)
        if (token.isEmpty() || doseNumber < 0) return null
        return entries.firstOrNull { entry ->
            entry.doseNumber == doseNumber && (
                normalizeToken(entry.code) == token ||
                    normalizeToken(entry.displayName) == token ||
                    entry.aliases.any { normalizeToken(it) == token }
                )
        }
    }

    fun scheduleImmunizationId(personId: EntityId, code: String, doseNumber: Int): String =
        UUID.nameUUIDFromBytes("iap:$personId:${code.uppercase()}:$doseNumber".toByteArray()).toString()

    fun dueDate(dateOfBirth: LocalDate, entry: VaccineScheduleEntry): LocalDate =
        dateOfBirth.plusDays(entry.dueAgeDays.toLong())

    fun scheduleStatus(dueDate: LocalDate, dueAgeDaysMax: Int?, dateOfBirth: LocalDate, today: LocalDate): ImmunizationStatus {
        val maxDue = dueAgeDaysMax?.let { dateOfBirth.plusDays(it.toLong()) }
        if (maxDue != null && today.isAfter(maxDue)) return ImmunizationStatus.OVERDUE
        if (today.isAfter(dueDate.plusDays(30))) return ImmunizationStatus.OVERDUE
        return ImmunizationStatus.DUE
    }

    fun canonicalizeGiven(immunization: Immunization): Immunization {
        val entry = matchScheduleEntry(immunization.code, immunization.doseNumber) ?: return immunization
        return immunization.copy(code = entry.code)
    }

    fun resolveIncoming(
        person: Person,
        document: HealthDocument,
        incoming: List<Immunization>,
        existing: List<Immunization>,
        today: LocalDate,
        audit: AuditStamp,
    ): List<Immunization> {
        val existingByKey = existing.associateBy { VaccineKey.of(it) }
        val resolved = mutableListOf<Immunization>()
        val seen = mutableSetOf<VaccineKey>()
        incoming.forEach { immunization ->
            when (immunization.status) {
                ImmunizationStatus.GIVEN -> {
                    val canonical = canonicalizeGiven(immunization)
                    val key = VaccineKey.of(canonical)
                    require(seen.add(key)) { "The same vaccine dose cannot be confirmed twice" }
                    val prior = existingByKey[key]
                    when {
                        prior == null -> resolved += canonical
                        prior.status == ImmunizationStatus.GIVEN ->
                            require(prior.documentId == canonical.documentId) { "This vaccine dose is already recorded" }
                        prior.status in setOf(ImmunizationStatus.DUE, ImmunizationStatus.OVERDUE) ->
                            resolved += prior.copy(
                                status = ImmunizationStatus.GIVEN,
                                dateGiven = canonical.dateGiven,
                                dueDate = canonical.dateGiven ?: prior.dueDate,
                                brand = canonical.brand ?: prior.brand,
                                batchNumber = canonical.batchNumber ?: prior.batchNumber,
                                site = canonical.site ?: prior.site,
                                documentId = canonical.documentId,
                                audit = audit,
                            )
                        else -> error("Unsupported immunization status ${prior.status}")
                    }
                }
                ImmunizationStatus.DUE, ImmunizationStatus.OVERDUE -> {
                    val key = VaccineKey.of(immunization)
                    require(seen.add(key)) { "The same vaccine dose cannot be confirmed twice" }
                    val prior = existingByKey[key]
                    require(prior?.status != ImmunizationStatus.GIVEN) { "This vaccine dose is already recorded" }
                    resolved += immunization
                }
                else -> error("Unsupported immunization status ${immunization.status}")
            }
        }
        return resolved
    }

    fun ensureScheduleRows(
        person: Person,
        existing: List<Immunization>,
        confirmed: List<Immunization>,
        today: LocalDate,
        audit: AuditStamp,
    ): List<Immunization> {
        if (!eligible(person)) return emptyList()
        val dateOfBirth = LocalDate.parse(person.dateOfBirth)
        val covered = (existing + confirmed).associateBy { VaccineKey.of(it) }
        return entries.mapNotNull { entry ->
            val key = VaccineKey.of(entry.code, entry.doseNumber)
            val current = covered[key]
            when (current?.status) {
                ImmunizationStatus.GIVEN, ImmunizationStatus.SKIPPED -> return@mapNotNull null
                ImmunizationStatus.DUE, ImmunizationStatus.OVERDUE -> if (current.documentId != null) return@mapNotNull null
                else -> Unit
            }
            val computedDue = dueDate(dateOfBirth, entry)
            val due = current?.dueDate?.let(::parseDateOrNull) ?: computedDue
            Immunization(
                id = current?.id ?: scheduleImmunizationId(person.id, entry.code, entry.doseNumber),
                personId = person.id,
                code = entry.code,
                doseNumber = entry.doseNumber,
                dateGiven = null,
                dueDate = due.toString(),
                status = scheduleStatus(due, entry.dueAgeDaysMax, dateOfBirth, today),
                audit = audit,
            )
        }
    }

    fun scheduleView(person: Person, immunizations: List<Immunization>, today: LocalDate): List<IapScheduleRow>? {
        if (!eligible(person)) return null
        val dateOfBirth = LocalDate.parse(person.dateOfBirth)
        val byKey = immunizations.associateBy { VaccineKey.of(it) }
        return entries.map { entry ->
            val computedDue = dueDate(dateOfBirth, entry)
            val key = VaccineKey.of(entry.code, entry.doseNumber)
            val immunization = byKey[key]
            val displayDue = immunization?.dueDate?.let(::parseDateOrNull) ?: computedDue
            val status = when (immunization?.status) {
                ImmunizationStatus.GIVEN, ImmunizationStatus.SKIPPED -> immunization.status
                ImmunizationStatus.DUE, ImmunizationStatus.OVERDUE ->
                    scheduleStatus(displayDue, entry.dueAgeDaysMax, dateOfBirth, today)
                null -> scheduleStatus(computedDue, entry.dueAgeDaysMax, dateOfBirth, today)
                else -> scheduleStatus(displayDue, entry.dueAgeDaysMax, dateOfBirth, today)
            }
            IapScheduleRow(entry, immunization, displayDue, status)
        }
    }

    private fun parseDateOrNull(value: String): LocalDate? = runCatching { LocalDate.parse(value) }.getOrNull()

    fun unmatchedGivenHistory(personId: EntityId, immunizations: List<Immunization>): List<Immunization> {
        val scheduleKeys = entries.map { VaccineKey.of(it.code, it.doseNumber) }.toSet()
        return immunizations.filter {
            it.personId == personId &&
                it.status == ImmunizationStatus.GIVEN &&
                VaccineKey.of(it) !in scheduleKeys &&
                matchScheduleEntry(it.code, it.doseNumber) == null
        }
    }

    private fun normalizeToken(value: String): String = value.trim().lowercase().replace(Regex("[^a-z0-9]"), "")
}

/** VACCINE_DUE reminders for IAP schedule rows and user-added custom due vaccines; never for doctor-suggested growth next vaccines. */
object VaccineReminders {
    fun eligibleForReminders(immunization: Immunization): Boolean {
        if (immunization.status !in setOf(ImmunizationStatus.DUE, ImmunizationStatus.OVERDUE)) return false
        if (immunization.documentId != null) return false
        return true
    }

    fun create(
        immunization: Immunization,
        zoneId: ZoneId,
        today: LocalDate,
    ): List<ReminderDraft> {
        if (!eligibleForReminders(immunization)) return emptyList()
        val entry = IapSchedule.matchScheduleEntry(immunization.code, immunization.doseNumber)
        val label = entry?.displayName ?: immunization.code
        val dueDate = LocalDate.parse(immunization.dueDate)
        val doseLabel = "$label · dose ${immunization.doseNumber}"
        val drafts = mutableListOf<ReminderDraft>()
        val weekBefore = dueDate.minusDays(7)
        if (!weekBefore.isBefore(today)) {
            drafts += draft(
                immunization,
                weekBefore,
                zoneId,
                "Upcoming vaccine: $doseLabel due ${dueDate}",
            )
        }
        if (!dueDate.isBefore(today)) {
            drafts += draft(immunization, dueDate, zoneId, "Vaccine due today: $doseLabel")
        }
        return drafts.sortedBy(ReminderDraft::fireAt)
    }

    private fun draft(immunization: Immunization, date: LocalDate, zoneId: ZoneId, message: String) =
        ReminderDraft(ReminderKind.VACCINE_DUE, immunization.id, date.atTime(LocalTime.of(9, 0)).atZone(zoneId).toInstant(), message)
}
