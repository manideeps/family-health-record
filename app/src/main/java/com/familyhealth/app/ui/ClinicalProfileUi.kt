package com.familyhealth.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocalHospital
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.ClinicalProfileRules
import com.familyhealth.app.domain.model.Allergy
import com.familyhealth.app.domain.model.AllergySeverity
import com.familyhealth.app.domain.model.AllergySource
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.ConditionStatus
import com.familyhealth.app.domain.model.HealthCondition
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.ui.design.BadgeRow
import com.familyhealth.app.ui.design.DestructiveAction
import com.familyhealth.app.ui.design.EmptyState
import com.familyhealth.app.ui.design.FormSheet
import com.familyhealth.app.ui.design.HealthCard
import com.familyhealth.app.ui.design.HealthTopBar
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.IconWell
import com.familyhealth.app.ui.design.ListRow
import com.familyhealth.app.ui.design.LocalHealthColors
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
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Allergies and conditions on the v3 kit (DESIGN-V3 slice 8). Each editor is a [FormSheet] whose fields live in
 * `rememberSaveable`, and the open/closed state of every sheet is saved too, so a half-typed entry survives rotation.
 * [busy] guards each write: while one runs the sheets cannot be dismissed and their buttons are off, so a tap saves once.
 * [onSelectPerson] switches this screen's person (the person chips); it never changes the household scope.
 */
@Composable
internal fun HealthProfileScreen(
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
    val person = state.people.firstOrNull { it.id == personId }
    var addingAllergy by rememberSaveable { mutableStateOf(false) }
    var addingCondition by rememberSaveable { mutableStateOf(false) }
    var editingAllergyId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingConditionId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteAllergyId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteConditionId by rememberSaveable { mutableStateOf<String?>(null) }
    var historyAllergyId by rememberSaveable { mutableStateOf<String?>(null) }
    var historyConditionId by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val personColors = PersonColors.forPeople(state.people)

    val allergies = state.allergies.filter { person == null || it.personId == person.id }.sortedBy { it.substance.lowercase() }
    val conditions = state.conditions.filter { person == null || it.personId == person.id }.sortedBy { it.name.lowercase() }
    val activeConditions = conditions.filter { it.status == ConditionStatus.ACTIVE }
    val resolvedConditions = conditions.filter { it.status == ConditionStatus.RESOLVED }

    /** Runs one write, closes its sheet on success and reports the result in the snackbar. Ignored while another write runs. */
    fun write(successRes: Int, failureRes: Int, close: () -> Unit, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                block()
                close()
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
            title = stringResource(R.string.profile_title),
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
            item(key = "subtitle") { ProfileNote(stringResource(R.string.profile_subtitle)) }
            if (person == null) {
                item(key = "choose") { EmptyState(Icons.Outlined.Person, stringResource(R.string.profile_choose_person)) }
            } else {
                item(key = "note") { ClinicalNote(stringResource(R.string.profile_note)) }
                item(key = "add") {
                    Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                        PrimaryButton(stringResource(R.string.profile_add_allergy), { addingAllergy = true }, Modifier.testTag("profile_add_allergy"))
                        SecondaryButton(stringResource(R.string.profile_add_condition), { addingCondition = true }, Modifier.fillMaxWidth().testTag("profile_add_condition"))
                    }
                }
                item(key = "allergies-header") { SectionHeader(stringResource(R.string.profile_allergies_header)) }
                if (allergies.isEmpty()) {
                    item(key = "allergies-empty") { EmptyState(Icons.Outlined.WarningAmber, stringResource(R.string.profile_no_allergies)) }
                } else {
                    items(allergies, key = { "allergy:${it.id}" }) { allergy ->
                        HealthCard(Modifier.testTag("profile_allergy_${allergy.id}")) {
                            ListRow(
                                title = allergy.substance,
                                metaLines = buildList {
                                    allergy.reaction?.takeIf { it.isNotBlank() }?.let { add(stringResource(R.string.profile_meta_reaction, it)) }
                                    if (allergy.source == AllergySource.DOCTOR) add(stringResource(R.string.profile_meta_clinician))
                                    if (allergy.notes.isNotBlank()) add(stringResource(R.string.profile_meta_notes, allergy.notes))
                                },
                                leading = { IconWell(Icons.Outlined.WarningAmber) },
                                badge = { BadgeRow { StatusBadge(allergy.severity.role(), allergy.severity.label()) } },
                            )
                            BadgeRow {
                                TextAction(stringResource(R.string.profile_edit), { editingAllergyId = allergy.id }, Modifier.testTag("profile_edit_allergy_${allergy.id}"))
                                AuditHistoryLink { historyAllergyId = allergy.id }
                                DestructiveAction(stringResource(R.string.profile_remove), { deleteAllergyId = allergy.id }, Modifier.testTag("profile_remove_allergy_${allergy.id}"))
                            }
                        }
                    }
                }
                item(key = "active-header") { SectionHeader(stringResource(R.string.profile_conditions_active_header)) }
                if (activeConditions.isEmpty()) {
                    item(key = "active-empty") { EmptyState(Icons.Outlined.LocalHospital, stringResource(R.string.profile_no_conditions)) }
                } else {
                    items(activeConditions, key = { "condition:${it.id}" }) { condition ->
                        ConditionCard(condition, { editingConditionId = condition.id }, { deleteConditionId = condition.id }, { historyConditionId = condition.id })
                    }
                }
                if (resolvedConditions.isNotEmpty()) {
                    item(key = "resolved-header") { SectionHeader(stringResource(R.string.profile_conditions_resolved_header)) }
                    items(resolvedConditions, key = { "condition:${it.id}" }) { condition ->
                        ConditionCard(condition, { editingConditionId = condition.id }, { deleteConditionId = condition.id }, { historyConditionId = condition.id })
                    }
                }
            }
        }
    }

    if (addingAllergy && person != null) {
        AllergySheet(
            personId = person.id,
            existing = null,
            existingRows = allergies,
            busy = busy,
            onDismiss = { addingAllergy = false },
            onSave = { allergy ->
                write(R.string.profile_allergy_saved, R.string.profile_allergy_save_failed, { addingAllergy = false }) {
                    repository.upsertAllergy(allergy)
                }
            },
        )
    }
    editingAllergyId?.let { id ->
        allergies.firstOrNull { it.id == id }?.let { existing ->
            AllergySheet(
                personId = existing.personId,
                existing = existing,
                existingRows = allergies,
                busy = busy,
                onDismiss = { editingAllergyId = null },
                onSave = { allergy ->
                    write(R.string.profile_allergy_saved, R.string.profile_allergy_save_failed, { editingAllergyId = null }) {
                        repository.upsertAllergy(allergy)
                    }
                },
            )
        }
    }
    if (addingCondition && person != null) {
        ConditionSheet(
            personId = person.id,
            existing = null,
            existingRows = conditions,
            busy = busy,
            onDismiss = { addingCondition = false },
            onSave = { condition ->
                write(R.string.profile_condition_saved, R.string.profile_condition_save_failed, { addingCondition = false }) {
                    repository.upsertCondition(condition)
                }
            },
        )
    }
    editingConditionId?.let { id ->
        conditions.firstOrNull { it.id == id }?.let { existing ->
            ConditionSheet(
                personId = existing.personId,
                existing = existing,
                existingRows = conditions,
                busy = busy,
                onDismiss = { editingConditionId = null },
                onSave = { condition ->
                    write(R.string.profile_condition_saved, R.string.profile_condition_save_failed, { editingConditionId = null }) {
                        repository.upsertCondition(condition)
                    }
                },
            )
        }
    }
    deleteAllergyId?.let { id ->
        allergies.firstOrNull { it.id == id }?.let { allergy ->
            ConfirmRemoveSheet(
                title = stringResource(R.string.profile_remove_allergy_title),
                message = stringResource(R.string.profile_remove_allergy_message, allergy.substance, person?.name ?: stringResource(R.string.profile_this_person)),
                busy = busy,
                onDismiss = { deleteAllergyId = null },
                onConfirm = {
                    write(R.string.profile_allergy_removed, R.string.profile_allergy_remove_failed, { deleteAllergyId = null }) {
                        repository.softDeleteAllergy(allergy.id)
                    }
                },
                confirmModifier = Modifier.testTag("profile_remove_confirm"),
                cancelModifier = Modifier.testTag("profile_remove_cancel"),
            )
        }
    }
    deleteConditionId?.let { id ->
        conditions.firstOrNull { it.id == id }?.let { condition ->
            ConfirmRemoveSheet(
                title = stringResource(R.string.profile_remove_condition_title),
                message = stringResource(R.string.profile_remove_condition_message, condition.name, person?.name ?: stringResource(R.string.profile_this_person)),
                busy = busy,
                onDismiss = { deleteConditionId = null },
                onConfirm = {
                    write(R.string.profile_condition_removed, R.string.profile_condition_remove_failed, { deleteConditionId = null }) {
                        repository.softDeleteCondition(condition.id)
                    }
                },
                confirmModifier = Modifier.testTag("profile_remove_confirm"),
                cancelModifier = Modifier.testTag("profile_remove_cancel"),
            )
        }
    }
    historyAllergyId?.let { id ->
        allergies.firstOrNull { it.id == id }?.let { allergy ->
            AuditHistoryEntitySheet(AuditHistoryTarget("Allergy", allergy.id, allergy.substance), state.auditEntries, { historyAllergyId = null })
        }
    }
    historyConditionId?.let { id ->
        conditions.firstOrNull { it.id == id }?.let { condition ->
            AuditHistoryEntitySheet(AuditHistoryTarget("Condition", condition.id, condition.name), state.auditEntries, { historyConditionId = null })
        }
    }
}

@Composable
private fun ProfileNote(text: String) = Text(text, style = HealthType.meta.scaled(), color = LocalHealthColors.current.t3)

/**
 * A short safety note for the clinician's records: an info icon and the words, on a card. Shared by the fever diary and
 * the diary, whose copy says these entries are the family's own notes and never medical advice.
 */
@Composable
internal fun ClinicalNote(text: String, modifier: Modifier = Modifier) = HealthCard(modifier) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m)) {
        IconWell(Icons.Outlined.Info)
        Text(text, Modifier.weight(1f), style = HealthType.body.scaled(), color = LocalHealthColors.current.t2)
    }
}

@Composable
private fun AllergySeverity.label(): String = stringResource(
    when (this) {
        AllergySeverity.MILD -> R.string.profile_severity_mild
        AllergySeverity.MODERATE -> R.string.profile_severity_moderate
        AllergySeverity.SEVERE -> R.string.profile_severity_severe
    },
)

/** Severity in words and a state colour: severe is critical, moderate a warning, mild only a note. */
private fun AllergySeverity.role(): StatusRole = when (this) {
    AllergySeverity.MILD -> StatusRole.Info
    AllergySeverity.MODERATE -> StatusRole.Warn
    AllergySeverity.SEVERE -> StatusRole.Critical
}

@Composable
private fun ConditionCard(condition: HealthCondition, onEdit: () -> Unit, onRemove: () -> Unit, onHistory: () -> Unit) =
    HealthCard(Modifier.testTag("profile_condition_${condition.id}")) {
        ListRow(
            title = condition.name,
            metaLines = buildList {
                condition.sinceDate?.takeIf { it.isNotBlank() }?.let { add(stringResource(R.string.profile_meta_since, it)) }
                if (condition.notes.isNotBlank()) add(stringResource(R.string.profile_meta_notes, condition.notes))
            },
            leading = { IconWell(Icons.Outlined.LocalHospital) },
            badge = if (condition.status == ConditionStatus.RESOLVED) {
                { BadgeRow { StatusBadge(StatusRole.Ok, stringResource(R.string.profile_badge_resolved)) } }
            } else null,
        )
        BadgeRow {
            TextAction(stringResource(R.string.profile_edit), onEdit, Modifier.testTag("profile_edit_condition_${condition.id}"))
            AuditHistoryLink(onClick = onHistory)
            DestructiveAction(stringResource(R.string.profile_remove), onRemove, Modifier.testTag("profile_remove_condition_${condition.id}"))
        }
    }

/**
 * Add or edit an allergy in a sheet. Typed values survive rotation; [busy] (a save in flight, held by the caller) turns
 * Save and Cancel off so one tap saves once.
 */
@Composable
private fun AllergySheet(
    personId: String,
    existing: Allergy?,
    existingRows: List<Allergy>,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (Allergy) -> Unit,
) {
    val colors = LocalHealthColors.current
    var substance by rememberSaveable(existing?.id) { mutableStateOf(existing?.substance.orEmpty()) }
    var reaction by rememberSaveable(existing?.id) { mutableStateOf(existing?.reaction.orEmpty()) }
    var severityName by rememberSaveable(existing?.id) { mutableStateOf((existing?.severity ?: AllergySeverity.MILD).name) }
    var notes by rememberSaveable(existing?.id) { mutableStateOf(existing?.notes.orEmpty()) }
    var error by rememberSaveable(existing?.id) { mutableStateOf<String?>(null) }
    val severity = AllergySeverity.valueOf(severityName)
    val duplicateError = stringResource(R.string.profile_err_duplicate_allergy)

    FormSheet(
        stringResource(if (existing == null) R.string.profile_sheet_add_allergy else R.string.profile_sheet_edit_allergy),
        onDismiss,
        dismissible = !busy,
    ) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            OutlinedTextField(
                substance, { substance = it; error = null }, Modifier.fillMaxWidth().testTag("allergy_substance"),
                label = { Text(stringResource(R.string.profile_field_substance)) }, singleLine = true,
            )
            OutlinedTextField(
                reaction, { reaction = it }, Modifier.fillMaxWidth().testTag("allergy_reaction"),
                label = { Text(stringResource(R.string.profile_field_reaction)) }, singleLine = true,
            )
            DirectorySheetLabel(stringResource(R.string.profile_field_severity))
            BadgeRow {
                AllergySeverity.entries.forEach { option ->
                    ChoiceChip(option.label(), severity == option, { severityName = option.name }, Modifier.testTag("allergy_severity_${option.name.lowercase()}"))
                }
            }
            OutlinedTextField(
                notes, { notes = it }, Modifier.fillMaxWidth().testTag("allergy_notes"),
                label = { Text(stringResource(R.string.profile_field_notes)) }, minLines = 2,
            )
        }
        error?.let { Text(it, Modifier.testTag("allergy_error"), style = HealthType.meta.scaled(), color = colors.crit) }
        PrimaryButton(
            stringResource(if (busy) R.string.profile_saving else R.string.profile_save),
            {
                if (!busy) {
                    val now = System.currentTimeMillis()
                    val draft = Allergy(
                        id = existing?.id ?: UUID.randomUUID().toString(),
                        personId = personId,
                        substance = substance,
                        reaction = reaction.ifBlank { null },
                        severity = severity,
                        source = AllergySource.STATED,
                        notes = notes.trim(),
                        audit = existing?.audit ?: AuditStamp(now, now, "local", "Household"),
                    )
                    try {
                        val value = ClinicalProfileRules.preparedAllergy(draft, existing)
                        if (ClinicalProfileRules.duplicateAllergy(value, existingRows)) {
                            error = duplicateError
                        } else {
                            error = null
                            onSave(value.copy(audit = value.audit.copy(updatedAt = now)))
                        }
                    } catch (failure: IllegalArgumentException) {
                        error = failure.message
                    }
                }
            },
            Modifier.fillMaxWidth().testTag("allergy_save"),
            enabled = !busy,
        )
        TextAction(stringResource(R.string.profile_cancel), onDismiss, Modifier.fillMaxWidth().testTag("allergy_cancel"), enabled = !busy)
    }
}

/** Add or edit a condition in a sheet; same saved-state and one-tap-saves-once rules as [AllergySheet]. */
@Composable
private fun ConditionSheet(
    personId: String,
    existing: HealthCondition?,
    existingRows: List<HealthCondition>,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (HealthCondition) -> Unit,
) {
    val colors = LocalHealthColors.current
    var name by rememberSaveable(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
    var sinceDate by rememberSaveable(existing?.id) { mutableStateOf(existing?.sinceDate.orEmpty()) }
    var statusName by rememberSaveable(existing?.id) { mutableStateOf((existing?.status ?: ConditionStatus.ACTIVE).name) }
    var notes by rememberSaveable(existing?.id) { mutableStateOf(existing?.notes.orEmpty()) }
    var error by rememberSaveable(existing?.id) { mutableStateOf<String?>(null) }
    val status = ConditionStatus.valueOf(statusName)
    val duplicateError = stringResource(R.string.profile_err_duplicate_condition)
    val sinceError = stringResource(R.string.profile_err_since)

    FormSheet(
        stringResource(if (existing == null) R.string.profile_sheet_add_condition else R.string.profile_sheet_edit_condition),
        onDismiss,
        dismissible = !busy,
    ) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            OutlinedTextField(
                name, { name = it; error = null }, Modifier.fillMaxWidth().testTag("condition_name"),
                label = { Text(stringResource(R.string.profile_field_condition)) }, singleLine = true,
            )
            OutlinedTextField(
                sinceDate, { sinceDate = it; error = null }, Modifier.fillMaxWidth().testTag("condition_since"),
                label = { Text(stringResource(R.string.profile_field_since)) }, singleLine = true,
            )
            DirectorySheetLabel(stringResource(R.string.profile_field_status))
            BadgeRow {
                ChoiceChip(stringResource(R.string.profile_status_active), status == ConditionStatus.ACTIVE, { statusName = ConditionStatus.ACTIVE.name }, Modifier.testTag("condition_status_active"))
                ChoiceChip(stringResource(R.string.profile_status_resolved), status == ConditionStatus.RESOLVED, { statusName = ConditionStatus.RESOLVED.name }, Modifier.testTag("condition_status_resolved"))
            }
            OutlinedTextField(
                notes, { notes = it }, Modifier.fillMaxWidth().testTag("condition_notes"),
                label = { Text(stringResource(R.string.profile_field_notes)) }, minLines = 2,
            )
        }
        error?.let { Text(it, Modifier.testTag("condition_error"), style = HealthType.meta.scaled(), color = colors.crit) }
        PrimaryButton(
            stringResource(if (busy) R.string.profile_saving else R.string.profile_save),
            {
                if (!busy) {
                    val since = sinceDate.trim().ifBlank { null }
                    if (since != null && runCatching { LocalDate.parse(since) }.isFailure) {
                        error = sinceError
                    } else {
                        val now = System.currentTimeMillis()
                        val draft = HealthCondition(
                            id = existing?.id ?: UUID.randomUUID().toString(),
                            personId = personId,
                            name = name,
                            sinceDate = since,
                            status = status,
                            notes = notes.trim(),
                            audit = existing?.audit ?: AuditStamp(now, now, "local", "Household"),
                        )
                        try {
                            val value = ClinicalProfileRules.preparedCondition(draft)
                            if (ClinicalProfileRules.duplicateCondition(value, existingRows)) {
                                error = duplicateError
                            } else {
                                error = null
                                onSave(value.copy(audit = value.audit.copy(updatedAt = now)))
                            }
                        } catch (failure: IllegalArgumentException) {
                            error = failure.message
                        }
                    }
                }
            },
            Modifier.fillMaxWidth().testTag("condition_save"),
            enabled = !busy,
        )
        TextAction(stringResource(R.string.profile_cancel), onDismiss, Modifier.fillMaxWidth().testTag("condition_cancel"), enabled = !busy)
    }
}
