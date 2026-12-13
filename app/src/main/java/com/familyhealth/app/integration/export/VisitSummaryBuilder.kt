package com.familyhealth.app.integration.export

import com.familyhealth.app.domain.logic.FeverDiary
import com.familyhealth.app.domain.logic.LabNumbers
import com.familyhealth.app.domain.model.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Select by explicit patient/appointment, never by whichever person is currently selected in UI. */
object VisitSummaryBuilder {
    fun build(state: HealthState, personId: String, appointmentId: String? = null,
              today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): VisitSummary {
        val person = requireNotNull(state.people.firstOrNull { it.id == personId && it.audit.deletedAt == null }) { "Person is no longer available" }
        val appointment = appointmentId?.let { id ->
            requireNotNull((state.appointments + state.upcomingAppointments).firstOrNull {
                it.id == id && it.personId == personId && it.audit.deletedAt == null
            }) { "Appointment is no longer available for this person" }
        }
        val doctor = appointment?.doctorId?.let { id -> state.doctors.firstOrNull { it.id == id && it.audit.deletedAt == null } }
        val visits = state.visits.filter { it.personId == personId && it.audit.deletedAt == null && date(it.date)?.let { d -> d <= today } == true }
        val previous = appointment?.sourceVisitId?.let { id -> visits.firstOrNull { it.id == id } }
            ?: visits.filter { (appointment?.doctorId == null || it.doctorId == appointment.doctorId) && (appointment == null || it.date < appointment.date) }.maxByOrNull { it.date }
        val since = previous?.date?.let(::date)
        fun inPeriod(value: String): Boolean = date(value)?.let { it <= today && (since == null || it >= since) } == true
        val plans = state.allPlans.filter { it.personId == personId && it.audit.deletedAt == null }
        fun medicineName(plan: MedicationPlan): String {
            val salt = state.medicines.firstOrNull { it.id == plan.medicineId && it.audit.deletedAt == null }?.salt?.takeIf(String::isNotBlank)
            return if (salt != null && !salt.equals(plan.label, ignoreCase = true)) "$salt (${plan.label})" else plan.label
        }
        val active = state.activePlans.filter { it.personId == personId && it.audit.deletedAt == null && date(it.startDate)?.let { d -> d <= today } == true }
        val validReports = state.labReports.filter { it.personId == personId && it.audit.deletedAt == null }.map { it.id }.toSet()
        val allResults = state.recentLabs.filter { it.personId == personId && it.verified && it.audit.deletedAt == null && it.labReportId in validReports && date(it.sampleDate)?.let { d -> d <= today } == true }
        val orders = state.pendingOrders.filter { it.personId == personId && it.audit.deletedAt == null &&
            (if (appointment != null) it.appointmentId == appointment.id else state.upcomingAppointments.any { a -> a.id == it.appointmentId && a.personId == personId }) }
        fun value(r: LabResult): String = r.valueNumber?.let(LabNumbers::format) ?: r.valueText.orEmpty().ifBlank { "Not recorded" }
        fun flag(r: LabResult): String = if (r.flag == LabFlag.UNKNOWN) "range not recorded" else r.flag.name.lowercase().replace('_', ' ')
        val symptomEntries = state.symptoms.filter { it.personId == personId && it.audit.deletedAt == null && inPeriod(it.date) }
        val preferredCodes = VisitSummaryMiniCharts.preferredLabCodes(doctor, orders, state.labCatalog)
        val labTrendCharts = VisitSummaryMiniCharts.build(
            personId,
            allResults,
            state.labCatalog,
            preferredCodes,
            plans,
            state.medicines,
        )
        val rapid3Trend = VisitSummaryTrends.rapid3Trend(symptomEntries)
        val das28Trend = if (state.das28FeatureEnabled) {
            VisitSummaryTrends.das28Trend(symptomEntries, allResults)
        } else null
        val qrPayload = listOf(person.name, person.dateOfBirth, summaryDate(today, appointment)).joinToString("|")
        return VisitSummary(
            personName = person.name, dateOfBirth = person.dateOfBirth, generatedDate = today.toString(),
            doctorName = doctor?.name,
            conditions = state.conditions.filter { it.personId == personId && it.audit.deletedAt == null && it.status == ConditionStatus.ACTIVE }.map { it.name },
            allergies = state.allergies.filter { it.personId == personId && it.audit.deletedAt == null }.map { listOfNotNull(it.substance, it.reaction, it.severity.name.lowercase()).joinToString(" · ") },
            currentMedicines = active.map { "${medicineName(it)}: ${LabNumbers.format(it.doseAmount)} ${it.doseUnit}, ${schedule(it)}; started ${it.startDate}" },
            pendingOrders = orders.map { order -> buildString {
                append(order.freeText.ifBlank { order.labTestCode ?: order.kind.name }); append(" · ${order.status.name.lowercase()}")
                order.bookedFor?.let { append(" · booked $it") }; order.skipReason?.takeIf(String::isNotBlank)?.let { append(" · reason: $it") }
                if (order.status == OrderStatus.DONE && order.fulfilledByDocumentId == null) append(" · marked done manually, no report linked")
                order.fulfilledByDocumentId?.let { documentId ->
                    val reportIds = state.labReports.filter { it.personId == personId && it.documentId == documentId && it.audit.deletedAt == null }.map { it.id }.toSet()
                    val test = state.labCatalog.firstOrNull { it.code == order.labTestCode }
                    val codes = if (test?.isPanel == true) test.panelMembers.toSet() else setOfNotNull(order.labTestCode)
                    allResults.filter { it.labReportId in reportIds && (codes.isEmpty() || it.code in codes) }.forEach { result ->
                        append("; ${result.code}: ${value(result)} ${result.unitAsPrinted.orEmpty()} (${flag(result)}), ${result.sampleDate}")
                        allResults.filter { it.code == result.code && it.sampleDate < result.sampleDate }.maxByOrNull { it.sampleDate }?.let { prior ->
                            append("; previous ${value(prior)} ${prior.unitAsPrinted.orEmpty()} on ${prior.sampleDate}")
                        }
                    }
                }
            } },
            recentResults = allResults.filter { inPeriod(it.sampleDate) }.sortedWith(compareByDescending<LabResult> { it.sampleDate }.thenBy { it.code }).map { result ->
                val prior = allResults.filter { it.code == result.code && it.sampleDate < result.sampleDate }.maxByOrNull { it.sampleDate }
                buildString {
                    append("${result.sampleDate} · ${result.code}: ${value(result)} ${result.unitAsPrinted.orEmpty()} (${flag(result)})")
                    val bounds = when { result.referenceLow != null && result.referenceHigh != null -> "${LabNumbers.format(result.referenceLow)}–${LabNumbers.format(result.referenceHigh)}"
                        result.referenceHigh != null -> "up to ${LabNumbers.format(result.referenceHigh)}"
                        result.referenceLow != null -> "at least ${LabNumbers.format(result.referenceLow)}"
                        else -> result.referenceText.orEmpty() }
                    if (bounds.isNotBlank()) append("; printed range $bounds ${result.unitAsPrinted.orEmpty()}")
                    prior?.let { append("; previous ${value(it)} ${it.unitAsPrinted.orEmpty()} on ${it.sampleDate}") }
                }
            },
            recentVitals = state.recentVitals.filter { it.personId == personId && it.audit.deletedAt == null && inPeriod(Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate().toString()) }.sortedByDescending { it.at }.map {
                "${Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate()} · ${it.type.name.replace('_', ' ')}: ${LabNumbers.format(it.value1)}${it.value2?.let { v -> "/${LabNumbers.format(v)}" }.orEmpty()} ${it.unit}"
            },
            questions = appointment?.questions.orEmpty(), shortId = person.id.take(8), appointmentDate = appointment?.date,
            period = since?.let { "Since visit on $it through $today" } ?: "Recorded history through $today",
            medicineChanges = plans.flatMap { plan -> buildList {
                if (inPeriod(plan.startDate)) add("${plan.startDate} · Started ${medicineName(plan)}: ${LabNumbers.format(plan.doseAmount)} ${plan.doseUnit}, ${schedule(plan)}")
                plan.endDate?.takeIf(::inPeriod)?.let { add("$it · Ended ${medicineName(plan)}") }
            } }.sortedDescending(),
            symptoms = symptomEntries.sortedByDescending { it.date }.map { entry -> buildString {
                append("${entry.date} · pain ${LabNumbers.format(entry.painScore)}/10, stiffness ${entry.morningStiffnessMinutes} min, fatigue ${LabNumbers.format(entry.fatigue)}/10")
                if (entry.flare) append(" · flare recorded")
                entry.rapid3?.let { append(" · RAPID3 ${LabNumbers.format(it)}") }
                if (entry.notes.isNotBlank()) append(" · ${entry.notes}")
                entry.sideEffects.forEach { (id, note) -> plans.firstOrNull { it.id == id }?.let { append(" · ${it.label}: $note") } }
            } },
            medicationSideEffects = state.medicationSideEffects.filter { effect ->
                effect.personId == personId && effect.audit.deletedAt == null &&
                    Instant.ofEpochMilli(effect.loggedAt).atZone(zone).toLocalDate().let { logged ->
                        logged <= today && (since == null || logged >= since)
                    }
            }.sortedByDescending { it.loggedAt }.map { effect ->
                val label = plans.firstOrNull { it.id == effect.planId }?.label ?: "Medicine"
                "${Instant.ofEpochMilli(effect.loggedAt).atZone(zone).toLocalDate()} · $label: ${effect.text}"
            },
            notes = listOfNotNull(appointment?.notes?.takeIf(String::isNotBlank)),
            feverEpisodes = feverSummaries(state, person, since, today, zone),
            labTrendCharts = labTrendCharts,
            rapid3Trend = rapid3Trend,
            das28Trend = das28Trend,
            qrPayload = qrPayload,
            isSample = state.isDemoDataVisible,
        )
    }

    private fun summaryDate(today: LocalDate, appointment: Appointment?): String =
        appointment?.date?.takeIf { runCatching { LocalDate.parse(it) }.isSuccess } ?: today.toString()

    private fun feverSummaries(
        state: HealthState,
        person: Person,
        since: LocalDate?,
        today: LocalDate,
        zone: ZoneId,
    ): List<String> {
        if (person.isChildOverride != true) return emptyList()
        return state.feverEpisodes
            .filter { it.personId == person.id && it.audit.deletedAt == null }
            .filter { FeverDiary.episodeOverlapsPeriod(it, state.feverReadings, since, today, zone) }
            .sortedByDescending { it.startedAt }
            .map { episode ->
                FeverDiary.formatVisitSummaryLine(
                    FeverDiary.summarize(episode, state.feverReadings, state.activePlans, person.temperatureUnit),
                    zone,
                )
            }
    }

    private fun Person.isChild(): Boolean = isChildOverride == true
    private fun schedule(plan: MedicationPlan): String = buildString {
        append(when (plan.scheduleType) {
            ScheduleType.DAILY -> "daily"
            ScheduleType.WEEKLY -> "once a week"
            ScheduleType.EVERY_N_DAYS -> "every ${plan.everyNDays ?: "unspecified"} days"
            ScheduleType.TAPER -> "taper: " + plan.taperSteps.joinToString { "${LabNumbers.format(it.doseAmount)} ${plan.doseUnit} for ${it.days} days" }
            ScheduleType.COURSE -> "course"
            ScheduleType.AS_NEEDED -> "as needed"
        })
        if (plan.daysOfWeek.isNotEmpty()) append(" on " + plan.daysOfWeek.mapNotNull { day -> runCatching { java.time.DayOfWeek.of(day).getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH) }.getOrNull() }.joinToString())
        if (plan.scheduleType != ScheduleType.AS_NEEDED && plan.times.isNotEmpty()) append(" at ${plan.times.joinToString()}")
        plan.endDate?.let { append(" through $it") }
    }
    private fun date(value: String): LocalDate? = runCatching { LocalDate.parse(value) }.getOrNull()
}
