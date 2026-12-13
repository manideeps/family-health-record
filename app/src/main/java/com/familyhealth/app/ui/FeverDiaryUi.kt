package com.familyhealth.app.ui

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Thermostat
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.FeverDiary
import com.familyhealth.app.domain.logic.LabNumbers
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.FeverEpisode
import com.familyhealth.app.domain.model.FeverReading
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.MedicationPlan
import com.familyhealth.app.domain.model.Person
import com.familyhealth.app.domain.model.ScheduleType
import com.familyhealth.app.domain.model.TemperatureUnit
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.ui.design.BadgeRow
import com.familyhealth.app.ui.design.EmptyState
import com.familyhealth.app.ui.design.FormSheet
import com.familyhealth.app.ui.design.Formatters
import com.familyhealth.app.ui.design.HealthCard
import com.familyhealth.app.ui.design.HealthTopBar
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.IconWell
import com.familyhealth.app.ui.design.ListRow
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.MetaLines
import com.familyhealth.app.ui.design.PersonChips
import com.familyhealth.app.ui.design.PersonChoice
import com.familyhealth.app.ui.design.PersonColors
import com.familyhealth.app.ui.design.PrimaryButton
import com.familyhealth.app.ui.design.SecondaryButton
import com.familyhealth.app.ui.design.SectionHeader
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.StatusBadge
import com.familyhealth.app.ui.design.StatusRole
import com.familyhealth.app.ui.design.TextAction
import com.familyhealth.app.ui.design.scaled
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Which fever sheet is open. Held as a saved string so the open sheet survives rotation; its episode comes from the state. */
private const val SHEET_START = "start"
private const val SHEET_READING = "reading"
private const val SHEET_END = "end"

/**
 * The fever diary on the v3 kit (DESIGN-V3 slice 8). Start, reading and end are [FormSheet]s: fields live in
 * `rememberSaveable`, the open sheet is saved too, and [busy] guards each write so one tap saves once. The entries are
 * the family's own notes; this screen never gives advice or dosing guidance, and has no red-flag logic of its own.
 */
@Composable
internal fun FeverDiaryScreen(
    state: HealthState,
    personId: String?,
    onBack: () -> Unit,
    repository: HealthRepository,
    scope: CoroutineScope,
    snackbars: SnackbarHostState,
    onSelectPerson: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val colors = LocalHealthColors.current
    val is24Hour = DateFormat.is24HourFormat(context)
    val person = state.people.firstOrNull { it.id == personId }
    val zone = ZoneId.systemDefault()
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val episodes = state.feverEpisodes.filter { person == null || it.personId == person.id }.sortedByDescending { it.startedAt }
    val active = person?.let { FeverDiary.activeEpisode(it.id, state.feverEpisodes) }
    val prnPlans = state.activePlans.filter {
        person != null && it.personId == person.id && it.scheduleType == ScheduleType.AS_NEEDED && it.audit.deletedAt == null
    }
    val personColors = PersonColors.forPeople(state.people)

    /** Runs one write, closes its sheet on success and reports the result in the snackbar. Ignored while another write runs. */
    fun write(successRes: Int, failureRes: Int, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                block()
                sheet = null
                busy = false
                snackbars.showSnackbar(context.getString(successRes))
            } catch (cancelled: CancellationException) {
                busy = false
                throw cancelled
            } catch (failure: Exception) {
                busy = false
                snackbars.showSnackbar(failure.message ?: context.getString(failureRes))
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        HealthTopBar(
            title = stringResource(R.string.fever_title),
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
            item(key = "subtitle") { Text(stringResource(R.string.fever_subtitle), style = HealthType.meta.scaled(), color = colors.t3) }
            if (person == null) {
                item(key = "choose") { EmptyState(Icons.Outlined.Thermostat, stringResource(R.string.fever_choose_person)) }
            } else if (!person.isChild()) {
                item(key = "children-only") { EmptyState(Icons.Outlined.Thermostat, stringResource(R.string.fever_children_only)) }
            } else {
                item(key = "note") { ClinicalNote(stringResource(R.string.fever_note)) }
                item(key = "actions") {
                    Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                        if (active == null) {
                            PrimaryButton(stringResource(R.string.fever_start), { sheet = SHEET_START }, Modifier.testTag("fever_start"))
                        } else {
                            PrimaryButton(stringResource(R.string.fever_add_reading), { sheet = SHEET_READING }, Modifier.testTag("fever_add_reading"))
                            SecondaryButton(stringResource(R.string.fever_end), { sheet = SHEET_END }, Modifier.fillMaxWidth().testTag("fever_end"))
                        }
                    }
                }
                active?.let { episode ->
                    item(key = "active") {
                        HealthCard(Modifier.testTag("fever_active_episode")) {
                            Text(stringResource(R.string.fever_in_progress), style = HealthType.cardTitle.scaled(), color = colors.t1)
                            MetaLines(listOf(stringResource(R.string.fever_started, instantText(episode.startedAt, zone, is24Hour)), episode.notes))
                        }
                    }
                    val readings = FeverDiary.readingsFor(episode.id, state.feverReadings)
                    item(key = "readings-header") { SectionHeader(stringResource(R.string.fever_readings_header)) }
                    if (readings.isEmpty()) {
                        item(key = "readings-empty") { EmptyState(Icons.Outlined.Thermostat, stringResource(R.string.fever_no_readings)) }
                    } else {
                        items(readings, key = { "reading:${it.id}" }) { reading ->
                            val medicine = medicineLine(reading, state.activePlans)
                            HealthCard(Modifier.testTag("fever_reading_row")) {
                                ListRow(
                                    title = FeverDiary.formatTemperature(reading.temperature, reading.unit),
                                    metaLines = buildList {
                                        add(instantText(reading.at, zone, is24Hour))
                                        if (medicine != null) add(medicine)
                                        if (reading.notes.isNotBlank()) add(stringResource(R.string.fever_meta_notes, reading.notes))
                                    },
                                    leading = { IconWell(Icons.Outlined.Thermostat) },
                                    badge = if (medicine != null) {
                                        { BadgeRow { StatusBadge(StatusRole.Info, stringResource(R.string.fever_badge_medicine)) } }
                                    } else null,
                                )
                            }
                        }
                    }
                }
                val past = episodes.filter { it.endedAt != null }
                if (past.isNotEmpty()) {
                    item(key = "past-header") { SectionHeader(stringResource(R.string.fever_past_header)) }
                    items(past, key = { "episode:${it.id}" }) { episode ->
                        val summary = FeverDiary.summarize(episode, state.feverReadings, state.activePlans, person.temperatureUnit)
                        val startDate = Instant.ofEpochMilli(episode.startedAt).atZone(zone).toLocalDate()
                        val endDate = Instant.ofEpochMilli(episode.endedAt!!).atZone(zone).toLocalDate()
                        HealthCard(Modifier.testTag("fever_past_episode")) {
                            ListRow(
                                title = stringResource(R.string.fever_past_title, Formatters.date(startDate), Formatters.date(endDate)),
                                metaLines = buildList {
                                    if (summary.readingCount == 0) add(stringResource(R.string.fever_meta_no_readings))
                                    else {
                                        add(stringResource(R.string.fever_meta_max, FeverDiary.formatTemperature(summary.maxTemperature, summary.displayUnit)))
                                        add(context.resources.getQuantityString(R.plurals.fever_meta_readings, summary.readingCount, summary.readingCount))
                                    }
                                    if (summary.doseCount == 0) add(stringResource(R.string.fever_meta_no_medicine))
                                    else add(
                                        context.resources.getQuantityString(
                                            R.plurals.fever_meta_doses, summary.doseCount, summary.doseCount, summary.doseLines.joinToString("; "),
                                        ),
                                    )
                                },
                                leading = { IconWell(Icons.Outlined.Thermostat) },
                            )
                        }
                    }
                } else if (active == null) {
                    item(key = "none") { EmptyState(Icons.Outlined.Thermostat, stringResource(R.string.fever_none)) }
                }
            }
        }
    }

    val defaultUnit = person?.temperatureUnit ?: TemperatureUnit.FAHRENHEIT
    when (sheet) {
        SHEET_START -> StartFeverEpisodeSheet(
            person = person,
            defaultUnit = defaultUnit,
            busy = busy,
            onDismiss = { sheet = null },
            onSave = { episode ->
                write(R.string.fever_episode_started, R.string.fever_episode_start_failed) { repository.upsertFeverEpisode(episode) }
            },
        )
        SHEET_READING -> if (active != null) AddFeverReadingSheet(
            person = person,
            episodeId = active.id,
            prnPlans = prnPlans,
            defaultUnit = defaultUnit,
            busy = busy,
            onDismiss = { sheet = null },
            onSave = { reading ->
                write(R.string.fever_reading_saved, R.string.fever_reading_save_failed) { repository.upsertFeverReading(reading) }
            },
        )
        SHEET_END -> if (active != null) EndFeverEpisodeSheet(
            episode = active,
            lastReadingAt = FeverDiary.readingsFor(active.id, state.feverReadings).maxOfOrNull { it.at },
            busy = busy,
            onDismiss = { sheet = null },
            onSave = { ended ->
                write(R.string.fever_episode_ended, R.string.fever_episode_end_failed) { repository.upsertFeverEpisode(ended) }
            },
        )
        else -> Unit
    }
}

/** Medicine given with a reading, in words ("Medicine · Paracetamol 5"), or null when none was recorded. */
@Composable
private fun medicineLine(reading: FeverReading, plans: List<MedicationPlan>): String? {
    val dose = reading.doseGiven ?: return null
    val medicine = reading.medicinePlanId?.let { id -> plans.firstOrNull { it.id == id }?.label }
        ?: reading.medicineFreeText?.trim()?.takeIf(String::isNotEmpty)
        ?: return null
    return stringResource(R.string.fever_meta_medicine, medicine, LabNumbers.format(dose))
}

@Composable
private fun instantText(millis: Long, zone: ZoneId, is24Hour: Boolean): String {
    val moment = Instant.ofEpochMilli(millis).atZone(zone)
    return stringResource(R.string.fever_when, Formatters.date(moment.toLocalDate()), Formatters.time(moment.toLocalTime(), is24Hour))
}

private fun nowDate(): String = LocalDate.now().toString()
private fun nowTime(): String = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))

/** Start an episode in a sheet; typed values survive rotation and [busy] turns Start and Cancel off while it saves. */
@Composable
private fun StartFeverEpisodeSheet(
    person: Person?,
    defaultUnit: TemperatureUnit,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (FeverEpisode) -> Unit,
) {
    val colors = LocalHealthColors.current
    val zone = ZoneId.systemDefault()
    var date by rememberSaveable { mutableStateOf(nowDate()) }
    var time by rememberSaveable { mutableStateOf(nowTime()) }
    var notes by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val errPerson = stringResource(R.string.fever_err_person)
    val errDateTime = stringResource(R.string.fever_err_datetime)
    val errFuture = stringResource(R.string.fever_err_start_future)

    FormSheet(stringResource(R.string.fever_sheet_start), onDismiss, dismissible = !busy) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            Text(stringResource(R.string.fever_hint_start), style = HealthType.body.scaled(), color = colors.t2)
            OutlinedTextField(
                date, { date = it; error = null }, Modifier.fillMaxWidth().testTag("fever_start_date"),
                label = { Text(stringResource(R.string.fever_field_date)) }, singleLine = true,
            )
            OutlinedTextField(
                time, { time = it; error = null }, Modifier.fillMaxWidth().testTag("fever_start_time"),
                label = { Text(stringResource(R.string.fever_field_time)) }, singleLine = true,
            )
            OutlinedTextField(
                notes, { notes = it }, Modifier.fillMaxWidth().testTag("fever_start_notes"),
                label = { Text(stringResource(R.string.fever_field_notes_optional)) }, minLines = 2,
            )
            Text(stringResource(R.string.fever_hint_units, defaultUnit.name.lowercase()), style = HealthType.meta.scaled(), color = colors.t2)
        }
        error?.let { Text(it, Modifier.testTag("fever_start_error"), style = HealthType.meta.scaled(), color = colors.crit) }
        PrimaryButton(
            stringResource(if (busy) R.string.fever_saving else R.string.fever_start_action),
            {
                if (!busy) {
                    val personId = person?.id
                    val startedAt = parseDateTime(date, time, zone)
                    when {
                        personId == null -> error = errPerson
                        startedAt == null -> error = errDateTime
                        startedAt > System.currentTimeMillis() -> error = errFuture
                        else -> {
                            error = null
                            onSave(FeverEpisode(id = UUID.randomUUID().toString(), personId = personId, startedAt = startedAt, notes = notes.trim(), audit = auditStamp()))
                        }
                    }
                }
            },
            Modifier.fillMaxWidth().testTag("fever_start_save"),
            enabled = !busy,
        )
        TextAction(stringResource(R.string.fever_cancel), onDismiss, Modifier.fillMaxWidth().testTag("fever_start_cancel"), enabled = !busy)
    }
}

/** Add a reading in a sheet. Every field is saved across recreation; [busy] makes one tap save once. */
@Composable
private fun AddFeverReadingSheet(
    person: Person?,
    episodeId: String,
    prnPlans: List<MedicationPlan>,
    defaultUnit: TemperatureUnit,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (FeverReading) -> Unit,
) {
    val colors = LocalHealthColors.current
    val zone = ZoneId.systemDefault()
    var date by rememberSaveable { mutableStateOf(nowDate()) }
    var time by rememberSaveable { mutableStateOf(nowTime()) }
    var temperature by rememberSaveable { mutableStateOf("") }
    var choiceName by rememberSaveable { mutableStateOf(FeverMedicineChoice.NONE.name) }
    var selectedPlanId by rememberSaveable { mutableStateOf(prnPlans.firstOrNull()?.id.orEmpty()) }
    var medicineText by rememberSaveable { mutableStateOf("") }
    var dose by rememberSaveable { mutableStateOf("") }
    var notes by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val medicineChoice = FeverMedicineChoice.valueOf(choiceName)
    val decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    val errPerson = stringResource(R.string.fever_err_person)
    val errDateTime = stringResource(R.string.fever_err_datetime)
    val errFuture = stringResource(R.string.fever_err_reading_future)
    val errTemperature = stringResource(R.string.fever_err_temperature)
    val errPlan = stringResource(R.string.fever_err_plan)
    val errAmount = stringResource(R.string.fever_err_amount)
    val errName = stringResource(R.string.fever_err_medicine_name)

    FormSheet(stringResource(R.string.fever_sheet_reading), onDismiss, dismissible = !busy) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            OutlinedTextField(
                date, { date = it; error = null }, Modifier.fillMaxWidth().testTag("fever_reading_date"),
                label = { Text(stringResource(R.string.fever_field_date)) }, singleLine = true,
            )
            OutlinedTextField(
                time, { time = it; error = null }, Modifier.fillMaxWidth().testTag("fever_reading_time"),
                label = { Text(stringResource(R.string.fever_field_time)) }, singleLine = true,
            )
            OutlinedTextField(
                temperature, { temperature = it; error = null }, Modifier.fillMaxWidth().testTag("fever_reading_temperature"),
                label = { Text(stringResource(R.string.fever_field_temperature, defaultUnit.name.lowercase())) },
                singleLine = true, keyboardOptions = decimal,
            )
            DirectorySheetLabel(stringResource(R.string.fever_medicine_label))
            BadgeRow {
                ChoiceChip(
                    stringResource(R.string.fever_medicine_none), medicineChoice == FeverMedicineChoice.NONE,
                    {
                        choiceName = FeverMedicineChoice.NONE.name; dose = ""; medicineText = ""
                        selectedPlanId = prnPlans.firstOrNull()?.id.orEmpty(); error = null
                    },
                    Modifier.testTag("fever_reading_medicine_none"),
                )
                if (prnPlans.isNotEmpty()) {
                    ChoiceChip(
                        stringResource(R.string.fever_medicine_plan), medicineChoice == FeverMedicineChoice.PLAN,
                        { choiceName = FeverMedicineChoice.PLAN.name; error = null },
                        Modifier.testTag("fever_reading_medicine_plan"),
                    )
                }
                ChoiceChip(
                    stringResource(R.string.fever_medicine_free), medicineChoice == FeverMedicineChoice.FREE_TEXT,
                    { choiceName = FeverMedicineChoice.FREE_TEXT.name; error = null },
                    Modifier.testTag("fever_reading_medicine_free"),
                )
            }
            when (medicineChoice) {
                FeverMedicineChoice.PLAN -> {
                    BadgeRow {
                        prnPlans.forEach { plan ->
                            ChoiceChip(plan.label, selectedPlanId == plan.id, { selectedPlanId = plan.id }, Modifier.testTag("fever_reading_plan_${plan.id}"))
                        }
                    }
                    val unit = prnPlans.firstOrNull { it.id == selectedPlanId }?.doseUnit ?: stringResource(R.string.fever_default_dose_unit)
                    OutlinedTextField(
                        dose, { dose = it; error = null }, Modifier.fillMaxWidth().testTag("fever_reading_dose"),
                        label = { Text(stringResource(R.string.fever_field_amount_unit, unit)) }, singleLine = true, keyboardOptions = decimal,
                    )
                }
                FeverMedicineChoice.FREE_TEXT -> {
                    OutlinedTextField(
                        medicineText, { medicineText = it; error = null }, Modifier.fillMaxWidth().testTag("fever_reading_medicine_name"),
                        label = { Text(stringResource(R.string.fever_field_medicine_name)) }, singleLine = true,
                    )
                    OutlinedTextField(
                        dose, { dose = it; error = null }, Modifier.fillMaxWidth().testTag("fever_reading_dose"),
                        label = { Text(stringResource(R.string.fever_field_amount)) }, singleLine = true, keyboardOptions = decimal,
                    )
                }
                FeverMedicineChoice.NONE -> Unit
            }
            OutlinedTextField(
                notes, { notes = it }, Modifier.fillMaxWidth().testTag("fever_reading_notes"),
                label = { Text(stringResource(R.string.fever_field_notes)) }, minLines = 2,
            )
        }
        error?.let { Text(it, Modifier.testTag("fever_reading_error"), style = HealthType.meta.scaled(), color = colors.crit) }
        PrimaryButton(
            stringResource(if (busy) R.string.fever_saving else R.string.fever_save),
            {
                if (!busy) {
                    val personId = person?.id
                    val at = parseDateTime(date, time, zone)
                    val temp = temperature.trim().toDoubleOrNull()
                    val doseAmount = dose.trim().toDoubleOrNull()
                    when {
                        personId == null -> error = errPerson
                        at == null -> error = errDateTime
                        at > System.currentTimeMillis() -> error = errFuture
                        temp == null -> error = errTemperature
                        medicineChoice == FeverMedicineChoice.PLAN && selectedPlanId.isBlank() -> error = errPlan
                        medicineChoice == FeverMedicineChoice.PLAN && (doseAmount == null || doseAmount <= 0.0) -> error = errAmount
                        medicineChoice == FeverMedicineChoice.FREE_TEXT && medicineText.isBlank() -> error = errName
                        medicineChoice == FeverMedicineChoice.FREE_TEXT && (doseAmount == null || doseAmount <= 0.0) -> error = errAmount
                        else -> {
                            error = null
                            onSave(
                                FeverReading(
                                    id = UUID.randomUUID().toString(),
                                    episodeId = episodeId,
                                    personId = personId,
                                    at = at,
                                    temperature = temp,
                                    unit = defaultUnit,
                                    medicinePlanId = if (medicineChoice == FeverMedicineChoice.PLAN) selectedPlanId else null,
                                    medicineFreeText = if (medicineChoice == FeverMedicineChoice.FREE_TEXT) medicineText.trim() else null,
                                    doseGiven = if (medicineChoice == FeverMedicineChoice.NONE) null else doseAmount,
                                    notes = notes.trim(),
                                    audit = auditStamp(),
                                ),
                            )
                        }
                    }
                }
            },
            Modifier.fillMaxWidth().testTag("fever_reading_save"),
            enabled = !busy,
        )
        TextAction(stringResource(R.string.fever_cancel), onDismiss, Modifier.fillMaxWidth().testTag("fever_reading_cancel"), enabled = !busy)
    }
}

/** End the open episode in a sheet; same saved-state and one-tap-saves-once rules. */
@Composable
private fun EndFeverEpisodeSheet(
    episode: FeverEpisode,
    lastReadingAt: Long?,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (FeverEpisode) -> Unit,
) {
    val colors = LocalHealthColors.current
    val zone = ZoneId.systemDefault()
    var date by rememberSaveable { mutableStateOf(nowDate()) }
    var time by rememberSaveable { mutableStateOf(nowTime()) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val errDateTime = stringResource(R.string.fever_err_datetime)
    val errBefore = stringResource(R.string.fever_err_end_before)

    FormSheet(stringResource(R.string.fever_sheet_end), onDismiss, dismissible = !busy) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            Text(stringResource(R.string.fever_hint_end), style = HealthType.body.scaled(), color = colors.t2)
            OutlinedTextField(
                date, { date = it; error = null }, Modifier.fillMaxWidth().testTag("fever_end_date"),
                label = { Text(stringResource(R.string.fever_field_end_date)) }, singleLine = true,
            )
            OutlinedTextField(
                time, { time = it; error = null }, Modifier.fillMaxWidth().testTag("fever_end_time"),
                label = { Text(stringResource(R.string.fever_field_end_time)) }, singleLine = true,
            )
        }
        error?.let { Text(it, Modifier.testTag("fever_end_error"), style = HealthType.meta.scaled(), color = colors.crit) }
        PrimaryButton(
            stringResource(if (busy) R.string.fever_saving else R.string.fever_end),
            {
                if (!busy) {
                    val endedAt = parseDateTime(date, time, zone)
                    val minimum = maxOf(episode.startedAt, lastReadingAt ?: episode.startedAt)
                    when {
                        endedAt == null -> error = errDateTime
                        endedAt < minimum -> error = errBefore
                        else -> {
                            error = null
                            onSave(episode.copy(endedAt = endedAt, audit = episode.audit.copy(updatedAt = System.currentTimeMillis())))
                        }
                    }
                }
            },
            Modifier.fillMaxWidth().testTag("fever_end_save"),
            enabled = !busy,
        )
        TextAction(stringResource(R.string.fever_cancel), onDismiss, Modifier.fillMaxWidth().testTag("fever_end_cancel"), enabled = !busy)
    }
}

private enum class FeverMedicineChoice { NONE, PLAN, FREE_TEXT }

private fun parseDateTime(date: String, time: String, zone: ZoneId): Long? = runCatching {
    LocalDateTime.of(LocalDate.parse(date.trim()), LocalTime.parse(time.trim())).atZone(zone).toInstant().toEpochMilli()
}.getOrNull()

private fun auditStamp(): AuditStamp {
    val now = System.currentTimeMillis()
    return AuditStamp(now, now, "local", "Household")
}

private fun Person.isChild(): Boolean = isChildOverride ?: false
