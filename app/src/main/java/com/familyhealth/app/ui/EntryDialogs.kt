package com.familyhealth.app.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.InhalerReconciliation
import com.familyhealth.app.domain.logic.MedicationPlanAuthoring
import com.familyhealth.app.domain.logic.PersonRules
import com.familyhealth.app.domain.logic.RefillBillLinking
import com.familyhealth.app.domain.logic.WeightBasedDoseHelper
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.Bill
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.HouseholdRelationship
import com.familyhealth.app.domain.model.InventoryItem
import com.familyhealth.app.domain.model.InventoryUnit
import com.familyhealth.app.domain.model.LengthHeightPosture
import com.familyhealth.app.domain.model.MedicationPlan
import com.familyhealth.app.domain.model.Medicine
import com.familyhealth.app.domain.model.MedicineForm
import com.familyhealth.app.domain.model.Person
import com.familyhealth.app.domain.model.ScheduleType
import com.familyhealth.app.domain.model.Sex
import com.familyhealth.app.domain.model.TemperatureUnit
import com.familyhealth.app.domain.model.StandingOrder
import com.familyhealth.app.domain.model.StandingOrderStatus
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.ui.design.BadgeRow
import com.familyhealth.app.ui.design.DestructiveAction
import com.familyhealth.app.ui.design.FormSheet
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.PrimaryButton
import com.familyhealth.app.ui.design.SectionHeader
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.TextAction
import com.familyhealth.app.ui.design.scaled
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Add or edit a person in a bottom sheet (DESIGN-V3 slice 8). Every field is in `rememberSaveable`, so a half-typed person
 * survives rotation and process death; only [busy] (a write in flight) is plain state. While busy the sheet cannot be
 * dismissed and its buttons are off, so one tap saves once. Remove asks in a second sheet and keeps what was typed.
 *
 * Saving never moves the household scope, with one exception: the very first person in an empty household becomes the
 * selected person, as before, so Capture and the top bar have someone to name.
 */
@Composable
internal fun PersonEditorSheet(
    existing: Person?,
    household: List<Person>,
    repository: HealthRepository,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
    onDeleted: () -> Unit,
) {
    val colors = LocalHealthColors.current
    var name by rememberSaveable(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
    var dob by rememberSaveable(existing?.id) { mutableStateOf(existing?.dateOfBirth.orEmpty()) }
    var bloodGroup by rememberSaveable(existing?.id) { mutableStateOf(existing?.bloodGroup.orEmpty()) }
    var sex by rememberSaveable(existing?.id) { mutableStateOf(existing?.sex ?: Sex.UNSPECIFIED) }
    var relationship by rememberSaveable(existing?.id) { mutableStateOf(existing?.householdRelationship ?: HouseholdRelationship.NOT_RECORDED) }
    var relatedPersonId by rememberSaveable(existing?.id) { mutableStateOf(existing?.relatedPersonId) }
    var isChild by rememberSaveable(existing?.id) { mutableStateOf(existing?.isChildOverride ?: false) }
    var temperatureUnit by rememberSaveable(existing?.id) { mutableStateOf(existing?.temperatureUnit ?: TemperatureUnit.FAHRENHEIT) }
    var weightUnit by rememberSaveable(existing?.id) { mutableStateOf(existing?.weightUnit ?: "kg") }
    var heightUnit by rememberSaveable(existing?.id) { mutableStateOf(existing?.heightUnit ?: "cm") }
    var lengthHeightPosture by rememberSaveable(existing?.id) { mutableStateOf(existing?.lengthHeightPosture ?: LengthHeightPosture.AUTO) }
    var confirmingRemove by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val relatives = household.filter { it.id != existing?.id }
    val saveFailed = stringResource(R.string.person_editor_error)

    if (confirmingRemove && existing != null) {
        ConfirmRemoveSheet(
            title = stringResource(R.string.person_editor_remove_title),
            message = stringResource(R.string.person_editor_remove_message, existing.name),
            busy = busy,
            onDismiss = { confirmingRemove = false },
            onConfirm = {
                if (!busy) {
                    busy = true
                    scope.launch {
                        try {
                            repository.softDeletePerson(existing.id)
                            busy = false
                            onDeleted()
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            busy = false
                            throw cancelled
                        } catch (failure: Exception) {
                            busy = false
                            error = failure.message ?: PersonRules.LAST_PERSON_MESSAGE
                            confirmingRemove = false
                        }
                    }
                }
            },
            confirmModifier = Modifier.testTag("person_editor_remove_confirm"),
            cancelModifier = Modifier.testTag("person_editor_remove_cancel"),
        )
        return
    }

    FormSheet(
        stringResource(if (existing == null) R.string.person_editor_title_add else R.string.person_editor_title_edit),
        onDismiss,
        dismissible = !busy,
    ) {
        EditorBody {
            OutlinedTextField(
                name, { name = it; error = null }, Modifier.fillMaxWidth().testTag("person_editor_name"),
                label = { Text(stringResource(R.string.person_editor_name)) }, singleLine = true,
            )
            OutlinedTextField(
                dob, { dob = it; error = null }, Modifier.fillMaxWidth().testTag("person_editor_dob"),
                label = { Text(stringResource(R.string.person_editor_dob)) }, singleLine = true,
            )
            OutlinedTextField(
                bloodGroup, { bloodGroup = it.uppercase() }, Modifier.fillMaxWidth().testTag("person_editor_blood"),
                label = { Text(stringResource(R.string.person_editor_blood)) }, singleLine = true,
            )
            EditorTitle(stringResource(R.string.person_editor_sex))
            BadgeRow {
                listOf(
                    Sex.FEMALE to R.string.person_editor_sex_female,
                    Sex.MALE to R.string.person_editor_sex_male,
                    Sex.OTHER to R.string.person_editor_sex_other,
                    Sex.UNSPECIFIED to R.string.person_editor_not_recorded,
                ).forEach { (option, label) ->
                    ChoiceChip(stringResource(label), sex == option, { sex = option }, Modifier.testTag("person_editor_sex_${option.name.lowercase()}"))
                }
            }
            EditorTitle(stringResource(R.string.person_editor_household))
            BadgeRow {
                listOf(
                    HouseholdRelationship.NOT_RECORDED to R.string.person_editor_not_recorded,
                    HouseholdRelationship.SELF to R.string.person_editor_rel_self,
                    HouseholdRelationship.SPOUSE to R.string.person_editor_rel_spouse,
                    HouseholdRelationship.PARENT to R.string.person_editor_rel_parent,
                    HouseholdRelationship.CHILD to R.string.person_editor_rel_child,
                    HouseholdRelationship.SIBLING to R.string.person_editor_rel_sibling,
                    HouseholdRelationship.OTHER to R.string.person_editor_rel_other,
                ).forEach { (option, label) ->
                    ChoiceChip(
                        stringResource(label), relationship == option,
                        {
                            relationship = option
                            if (option == HouseholdRelationship.CHILD) isChild = true
                            if (option == HouseholdRelationship.NOT_RECORDED || option == HouseholdRelationship.SELF) relatedPersonId = null
                        },
                        Modifier.testTag("person_editor_rel_${option.name.lowercase()}"),
                    )
                }
            }
            if (relatives.isNotEmpty() && relationship != HouseholdRelationship.NOT_RECORDED && relationship != HouseholdRelationship.SELF) {
                EditorTitle(stringResource(R.string.person_editor_related))
                BadgeRow {
                    relatives.forEach { person ->
                        ChoiceChip(
                            person.name, relatedPersonId == person.id,
                            { relatedPersonId = if (relatedPersonId == person.id) null else person.id },
                            Modifier.testTag("person_editor_related_${person.id}"),
                        )
                    }
                }
            }
            EditorCheck(isChild, stringResource(R.string.person_editor_child), { isChild = it }, Modifier.testTag("person_editor_child"))
            SectionHeader(stringResource(R.string.person_editor_units))
            EditorTitle(stringResource(R.string.person_editor_temperature))
            BadgeRow {
                ChoiceChip("°C", temperatureUnit == TemperatureUnit.CELSIUS, { temperatureUnit = TemperatureUnit.CELSIUS })
                ChoiceChip("°F", temperatureUnit == TemperatureUnit.FAHRENHEIT, { temperatureUnit = TemperatureUnit.FAHRENHEIT })
            }
            EditorTitle(stringResource(R.string.person_editor_weight))
            BadgeRow { listOf("kg", "lb").forEach { option -> ChoiceChip(option, weightUnit == option, { weightUnit = option }) } }
            EditorTitle(stringResource(R.string.person_editor_height))
            BadgeRow { listOf("cm", "in").forEach { option -> ChoiceChip(option, heightUnit == option, { heightUnit = option }) } }
            if (isChild) {
                SectionHeader(stringResource(R.string.person_editor_growth))
                EditorTitle(stringResource(R.string.person_editor_posture))
                BadgeRow {
                    listOf(
                        LengthHeightPosture.AUTO to R.string.person_editor_posture_auto,
                        LengthHeightPosture.LENGTH to R.string.person_editor_posture_length,
                        LengthHeightPosture.HEIGHT to R.string.person_editor_posture_height,
                    ).forEach { (option, label) -> ChoiceChip(stringResource(label), lengthHeightPosture == option, { lengthHeightPosture = option }) }
                }
            }
            if (existing != null && PersonRules.canDelete(household.size)) {
                DestructiveAction(
                    stringResource(R.string.person_editor_remove),
                    { error = null; confirmingRemove = true },
                    Modifier.testTag("person_editor_remove"),
                    icon = Icons.Outlined.DeleteOutline,
                    enabled = !busy,
                )
            }
        }
        error?.let { Text(it, Modifier.testTag("person_editor_error"), style = HealthType.meta.scaled(), color = colors.crit) }
        PrimaryButton(
            stringResource(if (busy) R.string.person_editor_saving else R.string.person_editor_save),
            onClick = {
                if (!busy && name.isNotBlank()) {
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            val now = System.currentTimeMillis()
                            val person = Person(
                                id = existing?.id ?: UUID.randomUUID().toString(),
                                name = name.trim(),
                                nickname = existing?.nickname.orEmpty(),
                                dateOfBirth = dob.trim(),
                                sex = sex,
                                bloodGroup = bloodGroup.trim().ifBlank { null },
                                photoPath = existing?.photoPath,
                                isChildOverride = isChild,
                                notes = existing?.notes.orEmpty(),
                                heightUnit = heightUnit,
                                weightUnit = weightUnit,
                                temperatureUnit = temperatureUnit,
                                lengthHeightPosture = if (isChild) lengthHeightPosture else LengthHeightPosture.AUTO,
                                householdRelationship = relationship,
                                relatedPersonId = relatedPersonId,
                                colorArgb = existing?.colorArgb ?: 0xFF1E7F76,
                                audit = existing?.audit?.copy(updatedAt = now) ?: AuditStamp(now, now, "local", "Household"),
                            )
                            repository.upsertPerson(person)
                            // Only the first person of an empty household is selected; later saves leave the scope alone.
                            if (existing == null && household.isEmpty()) repository.selectPerson(person.id)
                            busy = false
                            onSaved()
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            busy = false
                            throw cancelled
                        } catch (failure: Exception) {
                            busy = false
                            error = failure.message ?: saveFailed
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().testTag("person_editor_save"),
            enabled = name.isNotBlank() && !busy,
            disabledReason = stringResource(R.string.person_editor_name_needed).takeIf { name.isBlank() },
        )
        TextAction(stringResource(R.string.person_editor_cancel), onDismiss, Modifier.fillMaxWidth().testTag("person_editor_cancel"), enabled = !busy)
    }
}

// ---------- Medicine editors (FormSheets, DESIGN-V3 slice 4) ----------
//
// Every field below lives in `rememberSaveable`, so a half-typed entry survives rotation and process death. Only
// `busy` is plain `remember`: a save in flight is cancelled with the activity, and the sheet reopens ready to retry.

/**
 * The body of an editor sheet: the fields scroll when the sheet is taller than the screen, while the error and the
 * actions below stay in view. Text wraps; nothing has a fixed width (VIS-12).
 */
@Composable
private fun ColumnScope.EditorBody(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(Space.m),
    content = content,
)

@Composable
private fun EditorText(text: String) = Text(text, style = HealthType.body.scaled(), color = LocalHealthColors.current.t2)

@Composable
private fun EditorMeta(text: String) = Text(text, style = HealthType.meta.scaled(), color = LocalHealthColors.current.t2)

@Composable
private fun EditorTitle(text: String) = Text(text, style = HealthType.rowTitle.scaled(), color = LocalHealthColors.current.t1)

/** A checkbox with a label that wraps beside it. */
@Composable
private fun EditorCheck(checked: Boolean, label: String, onChecked: (Boolean) -> Unit, modifier: Modifier = Modifier) =
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onChecked)
        Text(label, Modifier.weight(1f), style = HealthType.body.scaled(), color = LocalHealthColors.current.t1)
    }

/** The taper rows as a flat list of strings (dose, days, dose, days ...), which is what the saved-state bundle can hold. */
private val ManualTaperStepsSaver = listSaver<List<Pair<String, String>>, String>(
    save = { steps -> steps.flatMap { listOf(it.first, it.second) } },
    restore = { flat -> flat.chunked(2).map { it[0] to it[1] } },
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ManualPlanDialog(
    state: HealthState, repository: HealthRepository, onDismiss: () -> Unit, onSaved: () -> Unit, initialPersonId: String? = null,
) {
    var personId by rememberSaveable { mutableStateOf(initialPersonId ?: state.selectedPersonId ?: state.people.firstOrNull { person -> state.allPlans.any { it.personId == person.id } }?.id ?: state.people.firstOrNull()?.id) }
    var busy by remember { mutableStateOf(false) }
    var label by rememberSaveable { mutableStateOf("") }
    var amount by rememberSaveable { mutableStateOf("1") }
    var unit by rememberSaveable { mutableStateOf("tablet") }
    var schedule by rememberSaveable { mutableStateOf(ScheduleType.DAILY) }
    var times by rememberSaveable { mutableStateOf("08:00") }
    // No default: a weekly plan (methotrexate above all) must name its day deliberately.
    var weekday by rememberSaveable { mutableStateOf("") }
    var everyNDays by rememberSaveable { mutableStateOf("2") }
    var courseDays by rememberSaveable { mutableStateOf("5") }
    var taperSteps by rememberSaveable(stateSaver = ManualTaperStepsSaver) { mutableStateOf(listOf("4" to "3", "2" to "2")) }
    var instructions by rememberSaveable { mutableStateOf("") }
    var doseMgPerKg by rememberSaveable { mutableStateOf("") }
    var concentrationMgPerMl by rememberSaveable { mutableStateOf("") }
    var weightDoctor by rememberSaveable { mutableStateOf("") }
    var weightNoteDate by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val selectedPerson = state.people.firstOrNull { it.id == personId }
    val showWeightDoseFields = schedule == ScheduleType.AS_NEEDED && selectedPerson?.isChildOverride == true
    val scheduleOptions = listOf(
        ScheduleType.DAILY to "Daily",
        ScheduleType.WEEKLY to "Weekly",
        ScheduleType.EVERY_N_DAYS to "Every N days",
        ScheduleType.COURSE to "Course",
        ScheduleType.TAPER to "Taper",
        ScheduleType.AS_NEEDED to "As needed",
    )
    FormSheet("Add clinician-written plan", onDismiss, dismissible = !busy) {
        EditorBody {
            PersonTabs(state.people.map { it.id to it.name }, personId, onSelect = { personId = it })
            EditorMeta("Copy the clinician's instructions exactly. This app never suggests a dose or schedule.")
            OutlinedTextField(label, { label = it }, label = { Text("Medicine name and strength") }, modifier = Modifier.fillMaxWidth().testTag("manual_plan_label"), singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                OutlinedTextField(amount, { amount = it }, label = { Text("Amount") }, modifier = Modifier.weight(1f).testTag("manual_plan_amount"), singleLine = true)
                OutlinedTextField(unit, { unit = it }, label = { Text("Unit") }, modifier = Modifier.weight(1f).testTag("manual_plan_unit"), singleLine = true)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                scheduleOptions.forEach { (type, text) -> FilterChip(selected = schedule == type, onClick = { schedule = type }, label = { Text(text) }) }
            }
            if (schedule != ScheduleType.AS_NEEDED) OutlinedTextField(times, { times = it }, label = { Text("Times, comma separated · 08:00") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            if (schedule == ScheduleType.WEEKLY) {
                EditorTitle("Which day of the week?")
                BadgeRow {
                    DayOfWeek.entries.forEach { day ->
                        val code = day.name.take(3)
                        ChoiceChip(day.getDisplayName(TextStyle.FULL, Locale.getDefault()), weekday == code, { weekday = code }, Modifier.testTag("manual_plan_weekday_$code"))
                    }
                }
            }
            if (schedule == ScheduleType.EVERY_N_DAYS) OutlinedTextField(everyNDays, { everyNDays = it }, label = { Text("Every how many days?") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            if (schedule == ScheduleType.COURSE) OutlinedTextField(courseDays, { courseDays = it }, label = { Text("Course length in days") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            if (schedule == ScheduleType.TAPER) {
                EditorMeta("Enter each taper step as written. Example: 4 tablets for 3 days, then 2 tablets for 2 days.")
                taperSteps.forEachIndexed { index, step ->
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.s), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(step.first, { value -> taperSteps = taperSteps.toMutableList().also { it[index] = value to step.second } }, label = { Text("Dose ${index + 1}") }, modifier = Modifier.weight(1f), singleLine = true)
                        OutlinedTextField(step.second, { value -> taperSteps = taperSteps.toMutableList().also { it[index] = step.first to value } }, label = { Text("Days") }, modifier = Modifier.weight(1f), singleLine = true)
                    }
                }
                TextAction("Add taper step", { taperSteps = taperSteps + (amount to "1") }, enabled = taperSteps.size < 6)
            }
            OutlinedTextField(instructions, { instructions = it }, label = { Text("Instructions, if written") }, modifier = Modifier.fillMaxWidth())
            if (showWeightDoseFields) {
                EditorMeta("Optional weight-based ml helper for this child. Copy the doctor's written mg/kg, concentration, name and note date exactly.")
                Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                    OutlinedTextField(doseMgPerKg, { doseMgPerKg = it }, label = { Text("Dose mg/kg") }, modifier = Modifier.weight(1f).testTag("manual_plan_dose_mg_kg"), singleLine = true)
                    OutlinedTextField(concentrationMgPerMl, { concentrationMgPerMl = it }, label = { Text("mg/ml") }, modifier = Modifier.weight(1f).testTag("manual_plan_concentration"), singleLine = true)
                }
                OutlinedTextField(weightDoctor, { weightDoctor = it }, label = { Text("Doctor name from note") }, modifier = Modifier.fillMaxWidth().testTag("manual_plan_weight_doctor"), singleLine = true)
                OutlinedTextField(weightNoteDate, { weightNoteDate = it }, label = { Text("Note date · YYYY-MM-DD") }, modifier = Modifier.fillMaxWidth().testTag("manual_plan_weight_note_date"), singleLine = true)
            }
        }
        error?.let { WarningBanner(it, Modifier.testTag("manual_plan_error")) }
        PrimaryButton(if (busy) "Saving…" else "Save plan", {
            val selectedPersonId = personId
            val dose = amount.toDoubleOrNull()
            val weekdayNumber = weekdayToNumber(weekday)
            val everyValue = everyNDays.toIntOrNull()
            val courseValue = courseDays.toIntOrNull()
            val taperDrafts = taperSteps.mapNotNull { (doseText, daysText) ->
                val stepDose = doseText.toDoubleOrNull()
                val stepDays = daysText.toIntOrNull()
                if (stepDose == null || stepDays == null) null else MedicationPlanAuthoring.TaperStepDraft(stepDose, stepDays)
            }
            val parsedMgPerKg = doseMgPerKg.trim().takeIf { it.isNotEmpty() }?.toDoubleOrNull()
            val parsedConcentration = concentrationMgPerMl.trim().takeIf { it.isNotEmpty() }?.toDoubleOrNull()
            when {
                selectedPersonId == null -> error = "Choose a person first."
                label.isBlank() || dose == null || !dose.isFinite() || dose <= 0 || unit.isBlank() -> error = "Medicine, positive amount and unit are required."
                schedule == ScheduleType.WEEKLY && weekdayNumber == null -> error = "Choose the day of the week."
                schedule == ScheduleType.EVERY_N_DAYS && (everyValue == null || everyValue <= 0) -> error = "Every-N-days schedules need a positive interval."
                schedule == ScheduleType.COURSE && (courseValue == null || courseValue <= 0) -> error = "Enter how many days the course lasts."
                schedule == ScheduleType.TAPER && taperDrafts.size != taperSteps.size -> error = "Each taper step needs a positive dose and number of days."
                showWeightDoseFields && doseMgPerKg.isNotBlank() && parsedMgPerKg == null -> error = "Enter a numeric dose mg/kg."
                showWeightDoseFields && concentrationMgPerMl.isNotBlank() && parsedConcentration == null -> error = "Enter a numeric concentration mg/ml."
                else -> {
                    error = runCatching {
                        WeightBasedDoseHelper.validateDraft(
                            schedule,
                            selectedPerson?.isChildOverride == true,
                            parsedMgPerKg,
                            parsedConcentration,
                            weightDoctor.trim().ifBlank { null },
                            weightNoteDate.trim().ifBlank { null },
                        )
                    }.exceptionOrNull()?.message
                    if (error == null) {
                        busy = true
                        scope.launch {
                            val now = System.currentTimeMillis()
                            val medicineId = UUID.randomUUID().toString()
                            val planId = UUID.randomUUID().toString()
                            runCatching {
                                repository.upsertMedicine(Medicine(medicineId, salt = label.trim(), strength = "", form = MedicineForm.OTHER, unitPerDose = unit.trim(), audit = AuditStamp(now, now, "local", "Household")))
                                repository.upsertMedicationPlan(
                                    MedicationPlanAuthoring.preparedManualPlan(
                                        personId = selectedPersonId,
                                        medicineId = medicineId,
                                        planId = planId,
                                        label = label.trim(),
                                        doseAmount = dose,
                                        doseUnit = unit.trim(),
                                        scheduleType = schedule,
                                        timesRaw = times,
                                        weekdayNumber = weekdayNumber,
                                        everyNDays = everyValue,
                                        courseDurationDays = courseValue,
                                        taperDrafts = taperDrafts,
                                        instructions = instructions,
                                        startDate = LocalDate.parse(isoDate()),
                                        audit = AuditStamp(now, now, "local", "Household"),
                                        doseMgPerKg = parsedMgPerKg,
                                        concentrationMgPerMl = parsedConcentration,
                                        weightDoseDoctorName = weightDoctor.trim().ifBlank { null },
                                        weightDoseNoteDate = weightNoteDate.trim().ifBlank { null },
                                        personIsChild = selectedPerson?.isChildOverride == true,
                                    ),
                                )
                            }.onSuccess { onSaved() }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; error = it.message ?: "Could not save this plan." }
                            busy = false
                        }
                    }
                }
            }
        }, Modifier.fillMaxWidth().testTag("manual_plan_save"), enabled = !busy)
        TextAction("Cancel", onDismiss, Modifier.fillMaxWidth().testTag("manual_plan_cancel"), enabled = !busy)
    }
}

@Composable
internal fun InventoryAdjustmentDialog(
    plan: MedicationPlan,
    existing: InventoryItem?,
    bills: List<Bill>,
    repository: HealthRepository,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    var busy by remember { mutableStateOf(false) }
    var change by rememberSaveable(plan.id) { mutableStateOf("") }
    var expiry by rememberSaveable(plan.id) { mutableStateOf(existing?.expiryDate.orEmpty()) }
    var linkBill by rememberSaveable(plan.id) { mutableStateOf(false) }
    var selectedBillId by rememberSaveable(plan.id) { mutableStateOf<String?>(null) }
    var error by rememberSaveable(plan.id) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val delta = change.toDoubleOrNull()
    val eligibleBills = remember(plan.id, bills) { RefillBillLinking.eligibleBills(plan.personId, bills) }
    FormSheet("Adjust stock", onDismiss, dismissible = !busy) {
        EditorBody {
            EditorTitle(plan.label)
            EditorMeta("Enter a positive refill or a negative adjustment. Current stock: ${number(existing?.displayQuantity)}")
            OutlinedTextField(change, { change = it; if ((it.toDoubleOrNull() ?: 0.0) <= 0.0) linkBill = false }, label = { Text("Change in ${plan.doseUnit}") }, modifier = Modifier.fillMaxWidth().testTag("stock_adjust_change"), singleLine = true)
            OutlinedTextField(expiry, { expiry = it }, label = { Text("Expiry date, if known · YYYY-MM-DD") }, modifier = Modifier.fillMaxWidth().testTag("stock_adjust_expiry"), singleLine = true)
            if (delta != null && delta > 0.0) {
                EditorCheck(linkBill, "Link this refill to a bill", {
                    linkBill = it
                    if (!it) selectedBillId = null
                    else if (selectedBillId == null) selectedBillId = eligibleBills.firstOrNull()?.id
                })
                if (linkBill) {
                    if (eligibleBills.isEmpty()) EditorMeta("No pharmacy bills recorded for this person yet.")
                    else eligibleBills.forEach { bill ->
                        FilterChip(
                            selected = selectedBillId == bill.id,
                            onClick = { selectedBillId = bill.id },
                            label = { Text("${formatDate(bill.date)} · ${bill.currency} ${number(bill.amount)} · ${bill.category.label()}") },
                        )
                    }
                }
            }
        }
        error?.let { WarningBanner(it, Modifier.testTag("stock_adjust_error")) }
        PrimaryButton(if (busy) "Saving…" else "Save stock", {
            val parsedDelta = change.toDoubleOrNull()
            val validExpiry = expiry.isBlank() || runCatching { LocalDate.parse(expiry) }.isSuccess
            if (parsedDelta == null || !parsedDelta.isFinite() || parsedDelta == 0.0) error = "Enter a non-zero stock change."
            else if (!validExpiry) error = "Use a valid expiry date or leave it blank."
            else if (linkBill && parsedDelta > 0.0 && selectedBillId == null) error = "Choose a bill to link or turn off bill linking."
            else { busy = true; scope.launch {
                try {
                    repository.adjustMedicationStock(
                        plan.id,
                        parsedDelta,
                        expiry.ifBlank { null },
                        selectedBillId?.takeIf { linkBill && parsedDelta > 0.0 },
                    )
                    onSaved()
                } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled
                } catch (failure: Exception) { error = failure.message ?: "Could not save stock. Please try again."
                } finally { busy = false }
            } }
        }, Modifier.fillMaxWidth().testTag("stock_adjust_save"), enabled = !busy)
        TextAction("Cancel", onDismiss, Modifier.fillMaxWidth(), enabled = !busy)
    }
}

@Composable
internal fun InhalerReconciliationDialog(
    plan: MedicationPlan,
    inventory: InventoryItem,
    repository: HealthRepository,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    var busy by remember { mutableStateOf(false) }
    var deviceCounter by rememberSaveable(inventory.id) { mutableStateOf(inventory.deviceCounterPuffs?.let(::number).orEmpty()) }
    var syncAppStock by rememberSaveable(inventory.id) { mutableStateOf(false) }
    var error by rememberSaveable(inventory.id) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val parsed = deviceCounter.toDoubleOrNull()
    val delta = parsed?.let { InhalerReconciliation.syncDelta(inventory.displayQuantity, it) }
    FormSheet("Reconcile inhaler", onDismiss, dismissible = !busy) {
        EditorBody {
            EditorTitle(plan.label)
            EditorMeta("App tracks ${number(inventory.displayQuantity)} puffs left · pack ${number(inventory.packSize)} puffs")
            inventory.deviceCounterPuffs?.let { previous ->
                inventory.deviceCounterAt?.let { at -> EditorMeta("Last device reading ${number(previous)} puffs · ${relativeDate(at)}") }
            }
            OutlinedTextField(
                deviceCounter,
                { deviceCounter = it },
                label = { Text("Puffs left on device counter") },
                modifier = Modifier.fillMaxWidth().testTag("medicines_inhaler_counter_${plan.id}"),
                singleLine = true,
            )
            if (parsed != null && InhalerReconciliation.hasMismatch(inventory.displayQuantity, parsed)) {
                EditorMeta("Difference ${number(delta ?: 0.0)} puffs between app and device")
                EditorCheck(syncAppStock, "Update app count to match device", { syncAppStock = it })
            } else if (parsed != null) {
                EditorMeta("App and device counts match.")
            }
        }
        error?.let { WarningBanner(it) }
        PrimaryButton(if (busy) "Saving…" else "Save reading", {
            busy = true
            scope.launch {
                try {
                    repository.reconcileInhaler(plan.id, parsed!!, syncAppStock && InhalerReconciliation.hasMismatch(inventory.displayQuantity, parsed))
                    onSaved()
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    error = failure.message ?: "Could not save device reading."
                } finally {
                    busy = false
                }
            }
        }, Modifier.fillMaxWidth().testTag("medicines_inhaler_confirm_${plan.id}"), enabled = !busy && parsed != null && parsed.isFinite() && parsed >= 0.0)
        TextAction("Cancel", onDismiss, Modifier.fillMaxWidth(), enabled = !busy)
    }
}

@Composable
internal fun MonitoringStandingOrdersDialog(
    plan: MedicationPlan,
    orders: List<StandingOrder>,
    repository: HealthRepository,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val suggested = orders.filter { it.planId == plan.id && it.status == StandingOrderStatus.SUGGESTED }
    if (suggested.isEmpty()) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    var busy by remember { mutableStateOf(false) }
    var everyDays by rememberSaveable(plan.id) { mutableStateOf(suggested.first().suggestedEveryDays.toString()) }
    var error by rememberSaveable(plan.id) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val parsedDays = everyDays.toIntOrNull()
    FormSheet("Monitoring tests", onDismiss, dismissible = !busy) {
        EditorBody {
            EditorTitle(plan.label)
            EditorText("Your doctor may want this checked regularly.")
            suggested.forEach { order -> EditorMeta(order.freeText) }
            OutlinedTextField(
                everyDays,
                { everyDays = it.filter { ch -> ch.isDigit() } },
                label = { Text("Check every (days)") },
                modifier = Modifier.fillMaxWidth().testTag("medicines_monitoring_days_${plan.id}"),
                singleLine = true,
            )
            EditorMeta("Enter the interval your doctor advised.")
        }
        error?.let { WarningBanner(it) }
        PrimaryButton(if (busy) "Saving…" else "Confirm interval", {
            busy = true
            scope.launch {
                try {
                    repository.confirmMonitoringStandingOrders(plan.id, parsedDays!!)
                    onSaved()
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    error = failure.message ?: "Could not save monitoring."
                } finally {
                    busy = false
                }
            }
        }, Modifier.fillMaxWidth().testTag("medicines_monitoring_confirm_${plan.id}"), enabled = !busy && parsedDays != null)
        TextAction("Not needed", {
            busy = true
            scope.launch {
                try {
                    repository.dismissMonitoringStandingOrders(plan.id)
                    onSaved()
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    error = failure.message ?: "Could not dismiss monitoring."
                } finally {
                    busy = false
                }
            }
        }, Modifier.fillMaxWidth().testTag("medicines_monitoring_dismiss_${plan.id}"), enabled = !busy)
        TextAction("Cancel", onDismiss, Modifier.fillMaxWidth(), enabled = !busy)
    }
}

private fun relativeDate(at: Long): String {
    val date = java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
    val today = LocalDate.now()
    return when (date) {
        today -> "today"
        today.minusDays(1) -> "yesterday"
        else -> formatDate(date.toString())
    }
}

// Exact three-letter codes only: "MONTUE" must never quietly become Monday.
private fun weekdayToNumber(value: String): Int? = when (value.trim().uppercase()) {
    "MON" -> 1; "TUE" -> 2; "WED" -> 3; "THU" -> 4; "FRI" -> 5; "SAT" -> 6; "SUN" -> 7; else -> null
}

private fun inventoryUnit(unit: String): InventoryUnit = when (unit.trim().uppercase()) {
    "ML" -> InventoryUnit.ML; "PUFF", "PUFFS" -> InventoryUnit.PUFF; "DROP", "DROPS" -> InventoryUnit.DROP; "SACHET", "SACHETS" -> InventoryUnit.SACHET; else -> InventoryUnit.TABLET
}
