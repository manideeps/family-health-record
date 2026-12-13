package com.familyhealth.app.ui

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.BpTrendReading
import com.familyhealth.app.domain.logic.LabAxis
import com.familyhealth.app.domain.logic.LabNumbers
import com.familyhealth.app.domain.logic.VitalRules
import com.familyhealth.app.domain.logic.VitalTrends
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.Doctor
import com.familyhealth.app.domain.model.GlucoseContext
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.Person
import com.familyhealth.app.domain.model.TemperatureUnit
import com.familyhealth.app.domain.model.Visit
import com.familyhealth.app.domain.model.Vital
import com.familyhealth.app.domain.model.VitalSource
import com.familyhealth.app.domain.model.VitalType
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.ui.design.BadgeRow
import com.familyhealth.app.ui.design.EmptyState
import com.familyhealth.app.ui.design.FormSheet
import com.familyhealth.app.ui.design.Formatters
import com.familyhealth.app.ui.design.HealthCard
import com.familyhealth.app.ui.design.HealthColors
import com.familyhealth.app.ui.design.HealthTopBar
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.MetaLines
import com.familyhealth.app.ui.design.PersonChips
import com.familyhealth.app.ui.design.PersonChoice
import com.familyhealth.app.ui.design.PersonColors
import com.familyhealth.app.ui.design.PrimaryButton
import com.familyhealth.app.ui.design.SectionHeader
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.StatusBadge
import com.familyhealth.app.ui.design.StatusRole
import com.familyhealth.app.ui.design.TextAction
import com.familyhealth.app.ui.design.scaled
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private val manualVitalTypes = listOf(
    VitalType.BP,
    VitalType.TEMP,
    VitalType.SPO2,
    VitalType.PULSE,
    VitalType.GLUCOSE,
    VitalType.WEIGHT,
    VitalType.HEIGHT,
    VitalType.HEAD_CIRC,
    VitalType.MUAC,
)

/**
 * Vitals on the v3 kit (DESIGN-V3 slice 6): person chips, a blood-pressure chart whose out-of-range readings are
 * marked by shape, state colour and words (P-4), and an add-reading FormSheet whose fields survive recreation.
 */
@Composable
internal fun VitalsScreen(
    state: HealthState,
    personId: String?,
    onBack: () -> Unit,
    repository: HealthRepository,
    scope: CoroutineScope,
    snackbars: SnackbarHostState,
    onSelectPerson: (String) -> Unit = {},
    onOpenDocument: (HealthDocument) -> Unit = {},
) {
    val colors = LocalHealthColors.current
    val context = LocalContext.current
    val is24Hour = DateFormat.is24HourFormat(context)
    val person = state.people.firstOrNull { it.id == personId }
    val zone = ZoneId.systemDefault()
    var adding by rememberSaveable(person?.id) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var historyVital by remember { mutableStateOf<Vital?>(null) }
    val bpReadings = remember(state.recentVitals, person?.id, zone) {
        person?.let { VitalTrends.bpReadings(state.recentVitals, it.id, zone) }.orEmpty()
    }
    val vitals = state.recentVitals
        .filter { person == null || it.personId == person.id }
        .filter { it.audit.deletedAt == null && it.source == VitalSource.MANUAL }
        .sortedByDescending { it.at }
    val personColors = PersonColors.forPeople(state.people)

    Column(Modifier.fillMaxSize()) {
        HealthTopBar(
            title = stringResource(R.string.vitals_title),
            onBack = onBack,
            marker = state.demoLabel.takeIf { state.isDemoDataVisible },
        )
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Space.l, end = Space.l, bottom = Space.xxxl),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            if (state.people.isNotEmpty()) {
                item(key = "people") {
                    PersonChips(
                        people = state.people.map { PersonChoice(it.id, it.name, personColors[it.id] ?: colors.acc) },
                        selectedId = person?.id,
                        onSelect = onSelectPerson,
                    )
                }
            }
            item(key = "subtitle") { VitalNote(stringResource(R.string.vitals_subtitle)) }
            if (person == null) {
                item(key = "choose") { EmptyState(Icons.Outlined.MonitorHeart, stringResource(R.string.vitals_choose_person)) }
            } else {
                item(key = "manual-note") { VitalNote(stringResource(R.string.vitals_manual_note)) }
                item(key = "add") {
                    PrimaryButton(stringResource(R.string.vitals_add), { adding = true }, Modifier.testTag("vitals_add_reading"))
                }
                if (bpReadings.size >= 2) {
                    item(key = "bp-chart") {
                        HealthCard(Modifier.testTag("vitals_bp_chart")) {
                            Text(stringResource(R.string.vitals_bp_title), style = HealthType.cardTitle.scaled(), color = colors.t1)
                            VitalNote(stringResource(R.string.vitals_bp_hint))
                            BpTrendCanvas(bpReadings)
                            if (bpReadings.any { bpFindings(it.systolic, it.diastolic).isNotEmpty() }) {
                                VitalNote(stringResource(R.string.vitals_bp_marker_note))
                            }
                        }
                    }
                }
                if (vitals.isEmpty()) {
                    item(key = "empty") { EmptyState(Icons.Outlined.MonitorHeart, stringResource(R.string.vitals_empty)) }
                } else {
                    item(key = "header") { SectionHeader(stringResource(R.string.vitals_readings_header, vitals.size)) }
                    items(vitals, key = { it.id }) { vital ->
                        val at = Instant.ofEpochMilli(vital.at).atZone(zone)
                        val outside = vital.type == VitalType.BP && vital.value2 != null &&
                            bpFindings(vital.value1, vital.value2).isNotEmpty()
                        HealthCard(Modifier.testTag("vitals_row")) {
                            Text(VitalRules.typeLabel(vital.type), style = HealthType.rowTitle.scaled(), color = colors.t2)
                            Text(VitalRules.formatSummary(vital), style = HealthType.cardTitle.scaled(), color = colors.t1)
                            MetaLines(
                                listOf(
                                    vital.glucoseContext?.let { glucoseContextLabel(it) }.orEmpty(),
                                    Formatters.date(at.toLocalDate()),
                                    Formatters.time(at.toLocalTime(), is24Hour),
                                    vital.note.orEmpty(),
                                ),
                            )
                            // A document link opens that document. A visit has no screen of its own, so its link opens the
                            // visit's first document that is still there; a visit with none stays plain text.
                            val linkedVisit = vital.visitId?.let { id -> state.visits.firstOrNull { it.id == id && it.audit.deletedAt == null } }
                            val linkedDocument = vital.documentId?.let { id -> state.documents.firstOrNull { it.id == id && it.audit.deletedAt == null } }
                            val link = linkedVisit?.let { visitLinkLabel(it, state.doctors) } ?: linkedDocument?.let { documentLinkLabel(it) }
                            val target = if (linkedVisit != null) {
                                linkedVisit.documentIds.firstNotNullOfOrNull { id -> state.documents.firstOrNull { it.id == id && it.audit.deletedAt == null } }
                            } else {
                                linkedDocument
                            }
                            if (link != null) {
                                if (target != null) TextAction(link, { onOpenDocument(target) }, Modifier.testTag("vitals_row_link"))
                                else Text(link, Modifier.testTag("vitals_row_link"), style = HealthType.meta.scaled(), color = colors.t2)
                            }
                            if (outside) BadgeRow { StatusBadge(StatusRole.Warn, stringResource(R.string.vitals_outside_badge)) }
                            AuditHistoryLink { historyVital = vital }
                        }
                    }
                }
            }
        }
    }

    if (adding && person != null) {
        ManualVitalSheet(
            person = person,
            visits = VitalRules.linkableVisits(state.visits, person.id),
            documents = VitalRules.linkableDocuments(state.documents, person.id),
            doctors = state.doctors,
            busy = busy,
            onDismiss = { adding = false },
            onSave = { vital ->
                if (!busy) {
                    busy = true
                    scope.launch {
                        try {
                            repository.upsertVital(vital)
                            adding = false
                            busy = false
                            snackbars.showSnackbar(context.getString(R.string.vitals_saved, VitalRules.typeLabel(vital.type)))
                        } catch (cancelled: CancellationException) {
                            busy = false
                            throw cancelled
                        } catch (failure: Exception) {
                            busy = false
                            snackbars.showSnackbar(failure.message ?: context.getString(R.string.vitals_err_generic))
                        }
                    }
                }
            },
        )
    }

    historyVital?.let { vital ->
        AuditHistoryEntitySheet(
            AuditHistoryTarget(
                "Vital", vital.id,
                "${VitalRules.typeLabel(vital.type)} · ${Formatters.date(Instant.ofEpochMilli(vital.at).atZone(zone).toLocalDate())}",
            ),
            state.auditEntries,
            { historyVital = null },
        )
    }
}

@Composable
private fun VitalNote(text: String) = Text(text, style = HealthType.meta.scaled(), color = LocalHealthColors.current.t3)

/**
 * Add a reading in a sheet. Every field is in `rememberSaveable`, so typed values survive rotation and process death;
 * only [busy] (a save in flight) is held by the caller. While busy the sheet cannot be dismissed and Save is off, so one
 * tap saves once.
 */
@Composable
private fun ManualVitalSheet(
    visits: List<Visit>,
    documents: List<HealthDocument>,
    doctors: List<Doctor>,
    person: Person,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (Vital) -> Unit,
) {
    val colors = LocalHealthColors.current
    var typeName by rememberSaveable { mutableStateOf(VitalType.BP.name) }
    var date by rememberSaveable { mutableStateOf(isoDate()) }
    var time by rememberSaveable { mutableStateOf("12:00") }
    var value1 by rememberSaveable { mutableStateOf("") }
    var value2 by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var glucoseContextName by rememberSaveable { mutableStateOf<String?>(null) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    // One link at a time: choosing a visit clears a chosen document and the other way round.
    var linkVisitId by rememberSaveable { mutableStateOf<String?>(null) }
    var linkDocumentId by rememberSaveable { mutableStateOf<String?>(null) }
    val type = VitalType.valueOf(typeName)
    val errDate = stringResource(R.string.vitals_err_date)
    val errTime = stringResource(R.string.vitals_err_time)
    val errNumber = stringResource(R.string.vitals_err_number)
    val errBp = stringResource(R.string.vitals_err_bp)
    val errGeneric = stringResource(R.string.vitals_err_generic)
    val decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal)

    FormSheet(stringResource(R.string.vitals_sheet_title), onDismiss, dismissible = !busy) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            Text(stringResource(R.string.vitals_sheet_type), style = HealthType.rowTitle.scaled(), color = colors.t1)
            BadgeRow {
                manualVitalTypes.forEach { option ->
                    ChoiceChip(
                        VitalRules.typeLabel(option), type == option, { typeName = option.name; error = null },
                        Modifier.testTag("vitals_type_${option.name.lowercase()}"),
                    )
                }
            }
            OutlinedTextField(
                date, { date = it; error = null }, Modifier.fillMaxWidth().testTag("vitals_sheet_date"),
                label = { Text(stringResource(R.string.vitals_sheet_date)) }, singleLine = true,
            )
            OutlinedTextField(
                time, { time = it; error = null }, Modifier.fillMaxWidth().testTag("vitals_sheet_time"),
                label = { Text(stringResource(R.string.vitals_sheet_time)) }, singleLine = true,
            )
            if (type == VitalType.BP) {
                OutlinedTextField(
                    value1, { value1 = it; error = null }, Modifier.fillMaxWidth().testTag("vitals_sheet_value1"),
                    label = { Text(stringResource(R.string.vitals_sheet_systolic)) }, singleLine = true, keyboardOptions = decimal,
                )
                OutlinedTextField(
                    value2, { value2 = it; error = null }, Modifier.fillMaxWidth().testTag("vitals_sheet_value2"),
                    label = { Text(stringResource(R.string.vitals_sheet_diastolic)) }, singleLine = true, keyboardOptions = decimal,
                )
            } else {
                OutlinedTextField(
                    value1, { value1 = it; error = null }, Modifier.fillMaxWidth().testTag("vitals_sheet_value1"),
                    label = { Text(valueLabel(type, person)) }, singleLine = true, keyboardOptions = decimal,
                )
            }
            OutlinedTextField(
                note, { note = it; error = null }, Modifier.fillMaxWidth().testTag("vitals_sheet_note"),
                label = { Text(stringResource(R.string.vitals_sheet_note)) },
            )
            if (type == VitalType.GLUCOSE) {
                Text(stringResource(R.string.vitals_glucose_context_title), style = HealthType.rowTitle.scaled(), color = colors.t1)
                BadgeRow {
                    GlucoseContext.entries.forEach { option ->
                        ChoiceChip(
                            glucoseContextLabel(option), glucoseContextName == option.name,
                            // Optional: tapping the chosen one again clears it.
                            { glucoseContextName = if (glucoseContextName == option.name) null else option.name },
                            Modifier.testTag("vitals_glucose_context_${option.name.lowercase()}"),
                        )
                    }
                }
            }
            if (visits.isNotEmpty() || documents.isNotEmpty()) {
                Text(stringResource(R.string.vitals_link_title), style = HealthType.rowTitle.scaled(), color = colors.t1)
                Text(stringResource(R.string.vitals_link_hint), style = HealthType.meta.scaled(), color = colors.t3)
                BadgeRow {
                    ChoiceChip(
                        stringResource(R.string.vitals_link_none), linkVisitId == null && linkDocumentId == null,
                        { linkVisitId = null; linkDocumentId = null },
                        Modifier.testTag("vitals_link_none"),
                    )
                    visits.forEach { visit ->
                        ChoiceChip(
                            visitLinkLabel(visit, doctors), linkVisitId == visit.id,
                            { linkVisitId = visit.id; linkDocumentId = null },
                            Modifier.testTag("vitals_link_visit_${visit.id}"),
                        )
                    }
                    documents.forEach { document ->
                        ChoiceChip(
                            documentLinkLabel(document), linkDocumentId == document.id,
                            { linkDocumentId = document.id; linkVisitId = null },
                            Modifier.testTag("vitals_link_document_${document.id}"),
                        )
                    }
                }
            }
        }
        // Outside the scrolling fields, so the reason is on screen next to the button however the sheet is scrolled.
        error?.let { Text(it, Modifier.testTag("vitals_sheet_error"), style = HealthType.meta.scaled(), color = colors.crit) }
        PrimaryButton(
            stringResource(if (busy) R.string.vitals_sheet_saving else R.string.vitals_sheet_save),
            {
                error = null
                val parsedDate = runCatching { LocalDate.parse(date.trim()) }.getOrNull()
                val parsedTime = runCatching { LocalTime.parse(time.trim()) }.getOrNull()
                val primary = value1.trim().toDoubleOrNull()
                val secondary = value2.trim().toDoubleOrNull()
                when {
                    parsedDate == null -> error = errDate
                    parsedTime == null -> error = errTime
                    primary == null -> error = errNumber
                    type == VitalType.BP && secondary == null -> error = errBp
                    else -> {
                        val at = parsedDate.atTime(parsedTime).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                        val now = System.currentTimeMillis()
                        val vital = Vital(
                            id = UUID.randomUUID().toString(),
                            personId = person.id,
                            at = at,
                            type = type,
                            value1 = primary,
                            value2 = if (type == VitalType.BP) secondary else null,
                            unit = VitalRules.defaultUnit(type, person),
                            source = VitalSource.MANUAL,
                            visitId = linkVisitId,
                            documentId = linkDocumentId,
                            note = note.trim().ifBlank { null },
                            glucoseContext = glucoseContextName?.let { GlucoseContext.valueOf(it) }.takeIf { type == VitalType.GLUCOSE },
                            audit = AuditStamp(now, now, "local", "This phone"),
                        )
                        runCatching { VitalRules.preparedForUpsert(vital, person) }
                            .onSuccess(onSave)
                            .onFailure { failure -> error = failure.message ?: errGeneric }
                    }
                }
            },
            Modifier.fillMaxWidth().testTag("vitals_sheet_save"),
            enabled = !busy,
        )
        TextAction(stringResource(R.string.vitals_sheet_cancel), onDismiss, Modifier.fillMaxWidth().testTag("vitals_sheet_cancel"), enabled = !busy)
    }
}

@Composable
private fun glucoseContextLabel(context: GlucoseContext): String = stringResource(
    when (context) {
        GlucoseContext.FASTING -> R.string.vitals_glucose_context_fasting
        GlucoseContext.POST_MEAL -> R.string.vitals_glucose_context_post_meal
        GlucoseContext.RANDOM -> R.string.vitals_glucose_context_random
    },
)

/** "Visit 12 Oct 2026 · Dr X" (the doctor only when known). */
@Composable
private fun visitLinkLabel(visit: Visit, doctors: List<Doctor>): String {
    val date = linkDate(visit.date)
    val doctor = doctors.firstOrNull { it.id == visit.doctorId }?.name?.takeIf(String::isNotBlank)
    return if (doctor != null) stringResource(R.string.vitals_link_visit_doctor, date, doctor) else stringResource(R.string.vitals_link_visit, date)
}

@Composable
private fun documentLinkLabel(document: HealthDocument): String =
    stringResource(R.string.vitals_link_document, linkDate(document.documentDate), document.title)

/** The stored date in the app's date style; text that is not a full date (an approximate one) is shown as stored. */
private fun linkDate(stored: String): String = runCatching { Formatters.date(LocalDate.parse(stored)) }.getOrDefault(stored)

@Composable
private fun valueLabel(type: VitalType, person: Person): String = when (type) {
    VitalType.TEMP -> stringResource(if (person.temperatureUnit == TemperatureUnit.CELSIUS) R.string.vitals_label_temp_c else R.string.vitals_label_temp_f)
    VitalType.SPO2 -> stringResource(R.string.vitals_label_spo2)
    VitalType.PULSE -> stringResource(R.string.vitals_label_pulse)
    VitalType.GLUCOSE -> stringResource(R.string.vitals_label_glucose)
    VitalType.WEIGHT -> stringResource(R.string.vitals_label_weight, person.weightUnit.ifBlank { "kg" })
    VitalType.HEIGHT -> stringResource(R.string.vitals_label_height, person.heightUnit.ifBlank { "cm" })
    VitalType.HEAD_CIRC -> stringResource(R.string.vitals_label_head_circ, person.heightUnit.ifBlank { "cm" })
    VitalType.MUAC -> stringResource(R.string.vitals_label_muac, person.heightUnit.ifBlank { "cm" })
    VitalType.BP -> stringResource(R.string.vitals_sheet_systolic)
}

/** Where a reading sits against the typical resting range drawn on the chart (not a diagnosis). */
private enum class BpFinding { SystolicHigh, SystolicLow, DiastolicHigh, DiastolicLow }

private fun bpFindings(systolic: Double, diastolic: Double): List<BpFinding> = buildList {
    if (systolic > VitalTrends.NORMAL_SYSTOLIC_HIGH) add(BpFinding.SystolicHigh)
    else if (systolic < VitalTrends.NORMAL_SYSTOLIC_LOW) add(BpFinding.SystolicLow)
    if (diastolic > VitalTrends.NORMAL_DIASTOLIC_HIGH) add(BpFinding.DiastolicHigh)
    else if (diastolic < VitalTrends.NORMAL_DIASTOLIC_LOW) add(BpFinding.DiastolicLow)
}

@Composable
private fun bpFindingsText(findings: List<BpFinding>): String {
    val words = findings.map { finding ->
        when (finding) {
            BpFinding.SystolicHigh -> stringResource(R.string.vitals_bp_systolic_high, LabNumbers.format(VitalTrends.NORMAL_SYSTOLIC_HIGH))
            BpFinding.SystolicLow -> stringResource(R.string.vitals_bp_systolic_low, LabNumbers.format(VitalTrends.NORMAL_SYSTOLIC_LOW))
            BpFinding.DiastolicHigh -> stringResource(R.string.vitals_bp_diastolic_high, LabNumbers.format(VitalTrends.NORMAL_DIASTOLIC_HIGH))
            BpFinding.DiastolicLow -> stringResource(R.string.vitals_bp_diastolic_low, LabNumbers.format(VitalTrends.NORMAL_DIASTOLIC_LOW))
        }
    }
    return if (words.size == 2) stringResource(R.string.vitals_bp_findings_join, words[0], words[1]) else words.joinToString()
}

/** Space the axis labels need, measured at the current text scale so large text never overlaps the plot. */
private class BpChartInsets(val left: Float, val right: Float, val top: Float, val bottom: Float)

@Composable
private fun rememberBpChartInsets(tickTexts: List<String>, dateTexts: List<String>, style: TextStyle): BpChartInsets {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(tickTexts, dateTexts, style, density) {
        val tickWidth = tickTexts.maxOfOrNull { measurer.measure(it, style).size.width } ?: 0
        val dateHeight = dateTexts.maxOfOrNull { measurer.measure(it, style).size.height } ?: 0
        with(density) {
            BpChartInsets(maxOf(42.dp.toPx(), tickWidth + 12.dp.toPx()), 12.dp.toPx(), 12.dp.toPx(), dateHeight + 14.dp.toPx())
        }
    }
}

private val bpAxisDate: DateTimeFormatter get() = DateTimeFormatter.ofPattern("d MMM yy")

@Composable
private fun bpAxisStyle(colors: HealthColors): TextStyle =
    HealthType.axis.scaled().copy(color = colors.t3, fontWeight = FontWeight.Medium)

/**
 * Range bar per reading. An out-of-range reading is drawn in the warning role with square ends (not colour alone), and
 * the description names it in words for TalkBack. Axis text follows [HealthType.axis] (11 sp, scaled).
 */
@Composable
private fun BpTrendCanvas(readings: List<BpTrendReading>) {
    val colors = LocalHealthColors.current
    val textMeasurer = rememberTextMeasurer()
    val style = bpAxisStyle(colors)
    val firstDate = readings.first().date
    val lastDate = readings.last().date
    val minDay = firstDate.toEpochDay().toDouble()
    val span = (lastDate.toEpochDay() - firstDate.toEpochDay()).coerceAtLeast(1).toDouble()
    val values = readings.flatMap { listOf(it.systolic, it.diastolic, VitalTrends.NORMAL_SYSTOLIC_HIGH, VitalTrends.NORMAL_DIASTOLIC_LOW) }
    val axis = LabAxis.of(values)
    val tickTexts = remember(axis) { (0..4).map { LabNumbers.format(axis.tick(it / 4.0)) } }
    val insets = rememberBpChartInsets(tickTexts, listOf(firstDate.format(bpAxisDate), lastDate.format(bpAxisDate)), style)
    val points = readings.map { reading ->
        val findings = bpFindings(reading.systolic, reading.diastolic)
        val date = Formatters.date(reading.date)
        val systolic = LabNumbers.format(reading.systolic)
        val diastolic = LabNumbers.format(reading.diastolic)
        if (findings.isEmpty()) stringResource(R.string.vitals_bp_point_in, date, systolic, diastolic)
        else stringResource(R.string.vitals_bp_point_out, date, systolic, diastolic, bpFindingsText(findings))
    }
    val description = stringResource(R.string.vitals_bp_desc, points.joinToString("; "))
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(215.dp)
            .semantics { contentDescription = description },
    ) {
        val left = insets.left
        val right = size.width - insets.right
        val top = insets.top
        val bottom = size.height - insets.bottom
        fun x(date: LocalDate) =
            if (firstDate == lastDate) (left + right) / 2
            else left + ((date.toEpochDay() - minDay) / span).toFloat() * (right - left)
        fun y(value: Double) = bottom - axis.fraction(value) * (bottom - top)
        drawRect(
            colors.okBg,
            Offset(left, y(VitalTrends.NORMAL_SYSTOLIC_HIGH)),
            Size(right - left, y(VitalTrends.NORMAL_DIASTOLIC_LOW) - y(VitalTrends.NORMAL_SYSTOLIC_HIGH)),
        )
        for (i in 0..4) {
            val value = axis.tick(i / 4.0)
            drawLine(colors.line, Offset(left, y(value)), Offset(right, y(value)), 1.dp.toPx())
            val label = textMeasurer.measure(tickTexts[i], style)
            drawText(label, topLeft = Offset((left - label.size.width - 6.dp.toPx()).coerceAtLeast(0f), y(value) - label.size.height / 2))
        }
        readings.forEach { reading ->
            val outside = bpFindings(reading.systolic, reading.diastolic).isNotEmpty()
            val tone = if (outside) colors.warn else colors.acc
            val center = x(reading.date)
            drawLine(tone, Offset(center, y(reading.diastolic)), Offset(center, y(reading.systolic)), 10.dp.toPx())
            listOf(reading.systolic, reading.diastolic).forEach { value ->
                val at = Offset(center, y(value))
                if (outside) {
                    val half = 5.dp.toPx()
                    drawRect(colors.s1, Offset(at.x - half, at.y - half), Size(half * 2, half * 2))
                    val inner = 3.5.dp.toPx()
                    drawRect(tone, Offset(at.x - inner, at.y - inner), Size(inner * 2, inner * 2))
                } else {
                    drawCircle(colors.s1, 5.dp.toPx(), at)
                    drawCircle(tone, 3.5.dp.toPx(), at)
                }
            }
        }
        listOf(firstDate, lastDate).distinct().forEach { day ->
            val label = textMeasurer.measure(day.format(bpAxisDate), style)
            drawText(
                label,
                topLeft = Offset(
                    (x(day) - label.size.width / 2).coerceIn(0f, (size.width - label.size.width).coerceAtLeast(0f)),
                    bottom + 6.dp.toPx(),
                ),
            )
        }
    }
}
