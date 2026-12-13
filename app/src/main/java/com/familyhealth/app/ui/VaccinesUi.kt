package com.familyhealth.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.Vaccines
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.IapSchedule
import com.familyhealth.app.domain.logic.IapScheduleRow
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.Immunization
import com.familyhealth.app.domain.model.ImmunizationStatus
import com.familyhealth.app.domain.model.Person
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.integration.export.VaccineCardBuilder
import com.familyhealth.app.integration.export.VaccineCardPdf
import com.familyhealth.app.ui.design.BadgeRow
import com.familyhealth.app.ui.design.EmptyState
import com.familyhealth.app.ui.design.Formatters
import com.familyhealth.app.ui.design.FormSheet
import com.familyhealth.app.ui.design.HealthCard
import com.familyhealth.app.ui.design.HealthTopBar
import com.familyhealth.app.ui.design.HealthType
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.Locale
import java.util.UUID

/** A save failure shown next to the button that caused it, with an icon so it never relies on colour alone. */
@Composable
internal fun SheetErrorLine(text: String, modifier: Modifier = Modifier) {
    val colors = LocalHealthColors.current
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.s), verticalAlignment = Alignment.Top) {
        Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = colors.crit, modifier = Modifier.size(20.dp))
        Text(text, style = HealthType.meta.scaled(), color = colors.crit)
    }
}

@Composable
private fun SheetNote(text: String) = Text(text, style = HealthType.body.scaled(), color = LocalHealthColors.current.t2)

@Composable
private fun SheetLabel(text: String) = Text(text, style = HealthType.rowTitle.scaled(), color = LocalHealthColors.current.t1)

// ---------- Edit a dose ----------

/**
 * Edit or restore one dose in a sheet (DESIGN-V3 slice 6). Every field is `rememberSaveable`; only [busy] is plain
 * `remember`. While a save is running the sheet cannot be dismissed and the button is off, so one tap saves once.
 */
@Composable
internal fun ImmunizationEditDialog(
    immunization: Immunization,
    displayName: String?,
    repository: HealthRepository,
    onDismiss: () -> Unit,
    onSaved: (saved: Immunization, previousStatus: ImmunizationStatus) -> Unit,
) {
    val colors = LocalHealthColors.current
    val scope = rememberCoroutineScope()
    val title = stringResource(R.string.vaccines_dose_title, displayName ?: immunization.code, immunization.doseNumber)
    val failureText = stringResource(R.string.vaccines_edit_error)
    var busy by remember { mutableStateOf(false) }
    var error by rememberSaveable(immunization.id) { mutableStateOf<String?>(null) }
    var dueDate by rememberSaveable(immunization.id, immunization.status) { mutableStateOf(immunization.dueDate) }
    var dateGiven by rememberSaveable(immunization.id, immunization.status) {
        mutableStateOf(immunization.dateGiven ?: if (immunization.status == ImmunizationStatus.GIVEN) immunization.dueDate else isoDate())
    }
    var brand by rememberSaveable(immunization.id) { mutableStateOf(immunization.brand.orEmpty()) }
    var batch by rememberSaveable(immunization.id) { mutableStateOf(immunization.batchNumber.orEmpty()) }
    var site by rememberSaveable(immunization.id) { mutableStateOf(immunization.site.orEmpty()) }
    var reactionNotes by rememberSaveable(immunization.id) { mutableStateOf(immunization.reactionNotes.orEmpty()) }
    var markGiven by rememberSaveable(immunization.id, immunization.status) {
        mutableStateOf(immunization.status == ImmunizationStatus.GIVEN)
    }
    val isGiven = immunization.status == ImmunizationStatus.GIVEN
    val isOpen = immunization.status == ImmunizationStatus.DUE || immunization.status == ImmunizationStatus.OVERDUE
    val showCardFields = markGiven || isGiven

    fun buildCandidate(status: ImmunizationStatus): Immunization = immunization.copy(
        status = status,
        dueDate = dueDate.trim(),
        dateGiven = if (status == ImmunizationStatus.GIVEN) dateGiven.trim().ifBlank { null } else null,
        brand = brand.trim().ifBlank { null },
        batchNumber = batch.trim().ifBlank { null },
        site = site.trim().ifBlank { null },
        reactionNotes = reactionNotes.trim().ifBlank { null },
        skipReason = null,
    )

    val targetStatus = when {
        immunization.status == ImmunizationStatus.SKIPPED -> ImmunizationStatus.DUE
        isGiven -> ImmunizationStatus.GIVEN
        markGiven -> ImmunizationStatus.GIVEN
        else -> immunization.status
    }
    val saveLabel = when {
        busy -> stringResource(R.string.vaccines_saving)
        immunization.status == ImmunizationStatus.SKIPPED -> stringResource(R.string.vaccines_save_restore)
        isGiven -> stringResource(R.string.vaccines_save_details)
        markGiven -> stringResource(R.string.vaccines_save_as_given)
        else -> stringResource(R.string.vaccines_save_due)
    }

    FormSheet(title, onDismiss, dismissible = !busy) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            when (immunization.status) {
                ImmunizationStatus.SKIPPED -> {
                    SheetLabel(
                        immunization.skipReason?.takeIf(String::isNotBlank)
                            ?.let { stringResource(R.string.vaccines_edit_skipped_reason, it) }
                            ?: stringResource(R.string.vaccines_edit_skipped),
                    )
                    SheetNote(stringResource(R.string.vaccines_edit_hint_restore))
                }
                ImmunizationStatus.GIVEN -> SheetNote(stringResource(R.string.vaccines_edit_hint_given))
                else -> SheetNote(stringResource(R.string.vaccines_edit_hint_open))
            }
            if (!isGiven) {
                OutlinedTextField(
                    dueDate, { dueDate = it; error = null },
                    Modifier.fillMaxWidth().testTag("immunization_due_date"),
                    label = { Text(stringResource(R.string.vaccines_field_due_date)) },
                    singleLine = true,
                    enabled = immunization.status != ImmunizationStatus.SKIPPED && !busy,
                )
            }
            if (isOpen) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(markGiven, { markGiven = it; error = null }, modifier = Modifier.testTag("immunization_mark_given"))
                    Text(stringResource(R.string.vaccines_edit_mark_given), Modifier.weight(1f), style = HealthType.body.scaled(), color = colors.t1)
                }
            }
            if (showCardFields) {
                OutlinedTextField(
                    dateGiven, { dateGiven = it; error = null },
                    Modifier.fillMaxWidth().testTag("immunization_date_given"),
                    label = { Text(stringResource(R.string.vaccines_field_date_given)) }, singleLine = true,
                )
                OutlinedTextField(
                    brand, { brand = it; error = null },
                    Modifier.fillMaxWidth().testTag("immunization_brand"),
                    label = { Text(stringResource(R.string.vaccines_field_brand)) }, singleLine = true,
                )
                OutlinedTextField(
                    batch, { batch = it; error = null },
                    Modifier.fillMaxWidth().testTag("immunization_batch"),
                    label = { Text(stringResource(R.string.vaccines_field_batch)) }, singleLine = true,
                )
                OutlinedTextField(
                    site, { site = it; error = null },
                    Modifier.fillMaxWidth().testTag("immunization_site"),
                    label = { Text(stringResource(R.string.vaccines_field_site)) }, singleLine = true,
                )
                OutlinedTextField(
                    reactionNotes, { reactionNotes = it; error = null },
                    Modifier.fillMaxWidth().testTag("immunization_reaction"),
                    label = { Text(stringResource(R.string.vaccines_field_reaction)) },
                )
            }
        }
        error?.let { SheetErrorLine(it, Modifier.testTag("immunization_error")) }
        PrimaryButton(
            saveLabel,
            {
                if (!busy) {
                    busy = true
                    error = null
                    val candidate = buildCandidate(targetStatus)
                    scope.launch {
                        try {
                            repository.upsertImmunization(candidate)
                            onSaved(candidate, immunization.status)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            error = failure.message ?: failureText
                        } finally {
                            busy = false
                        }
                    }
                }
            },
            Modifier.fillMaxWidth().testTag("immunization_save"),
            enabled = !busy,
        )
        TextAction(stringResource(R.string.vaccines_cancel), onDismiss, Modifier.fillMaxWidth().testTag("immunization_cancel"), enabled = !busy)
    }
}

// ---------- Add a custom vaccine ----------

/** Add a vaccine that is not on the IAP list; fields are saveable and the save runs once. */
@Composable
internal fun CustomVaccineDialog(
    personName: String,
    personId: String,
    repository: HealthRepository,
    onDismiss: () -> Unit,
    onSaved: (Immunization) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val failureText = stringResource(R.string.vaccines_custom_error)
    var busy by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    var dose by rememberSaveable { mutableStateOf("1") }
    var given by rememberSaveable { mutableStateOf(false) }
    var dueDate by rememberSaveable { mutableStateOf(isoDate()) }
    var dateGiven by rememberSaveable { mutableStateOf(isoDate()) }
    var brand by rememberSaveable { mutableStateOf("") }
    var batch by rememberSaveable { mutableStateOf("") }
    var site by rememberSaveable { mutableStateOf("") }
    val doseNumber = dose.toIntOrNull()
    val valid = name.isNotBlank() && doseNumber != null && doseNumber >= 1

    FormSheet(stringResource(R.string.vaccines_add_custom), onDismiss, dismissible = !busy) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            SheetNote(stringResource(R.string.vaccines_custom_intro, personName))
            OutlinedTextField(
                name, { name = it; error = null },
                Modifier.fillMaxWidth().testTag("custom_vaccine_name"),
                label = { Text(stringResource(R.string.vaccines_custom_name)) }, singleLine = true,
            )
            OutlinedTextField(
                dose, { dose = it.filter(Char::isDigit).take(2); error = null },
                Modifier.fillMaxWidth().testTag("custom_vaccine_dose"),
                label = { Text(stringResource(R.string.vaccines_custom_dose)) }, singleLine = true,
            )
            SheetLabel(stringResource(R.string.vaccines_custom_status))
            BadgeRow {
                ChoiceChip(stringResource(R.string.vaccines_custom_due), !given, { given = false; error = null }, Modifier.testTag("custom_vaccine_status_due"))
                ChoiceChip(stringResource(R.string.vaccines_custom_given), given, { given = true; error = null }, Modifier.testTag("custom_vaccine_status_given"))
            }
            if (!given) {
                OutlinedTextField(
                    dueDate, { dueDate = it; error = null },
                    Modifier.fillMaxWidth().testTag("custom_vaccine_due_date"),
                    label = { Text(stringResource(R.string.vaccines_field_due_date)) }, singleLine = true,
                )
            } else {
                OutlinedTextField(
                    dateGiven, { dateGiven = it; error = null },
                    Modifier.fillMaxWidth().testTag("custom_vaccine_date_given"),
                    label = { Text(stringResource(R.string.vaccines_field_date_given)) }, singleLine = true,
                )
                OutlinedTextField(
                    brand, { brand = it; error = null },
                    Modifier.fillMaxWidth().testTag("custom_vaccine_brand"),
                    label = { Text(stringResource(R.string.vaccines_field_brand)) }, singleLine = true,
                )
                OutlinedTextField(
                    batch, { batch = it; error = null },
                    Modifier.fillMaxWidth().testTag("custom_vaccine_batch"),
                    label = { Text(stringResource(R.string.vaccines_field_batch)) }, singleLine = true,
                )
                OutlinedTextField(
                    site, { site = it; error = null },
                    Modifier.fillMaxWidth().testTag("custom_vaccine_site"),
                    label = { Text(stringResource(R.string.vaccines_field_site)) }, singleLine = true,
                )
            }
        }
        error?.let { SheetErrorLine(it, Modifier.testTag("custom_vaccine_error")) }
        PrimaryButton(
            stringResource(if (busy) R.string.vaccines_saving else R.string.vaccines_custom_save),
            {
                if (!busy && valid) {
                    busy = true
                    error = null
                    val givenDate = dateGiven.trim()
                    val candidate = Immunization(
                        id = UUID.randomUUID().toString(),
                        personId = personId,
                        code = name.trim(),
                        doseNumber = doseNumber!!,
                        dateGiven = if (given) givenDate.ifBlank { null } else null,
                        dueDate = if (given) givenDate.ifBlank { isoDate() } else dueDate.trim(),
                        status = if (given) ImmunizationStatus.GIVEN else ImmunizationStatus.DUE,
                        brand = if (given) brand.trim().ifBlank { null } else null,
                        batchNumber = if (given) batch.trim().ifBlank { null } else null,
                        site = if (given) site.trim().ifBlank { null } else null,
                        audit = AuditStamp(0, 0, "local"),
                    )
                    scope.launch {
                        try {
                            repository.upsertImmunization(candidate)
                            onSaved(candidate)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            error = failure.message ?: failureText
                        } finally {
                            busy = false
                        }
                    }
                }
            },
            Modifier.fillMaxWidth().testTag("custom_vaccine_save"),
            enabled = !busy && valid,
            disabledReason = if (busy) null else stringResource(R.string.vaccines_custom_need),
        )
        TextAction(stringResource(R.string.vaccines_cancel), onDismiss, Modifier.fillMaxWidth().testTag("custom_vaccine_cancel"), enabled = !busy)
    }
}

// ---------- Verify the schedule ----------

@Composable
private fun VerifyScheduleSheet(
    person: Person,
    versionLabel: String,
    version: String,
    repository: HealthRepository,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val colors = LocalHealthColors.current
    val scope = rememberCoroutineScope()
    val failureText = stringResource(R.string.vaccines_verify_error)
    var busy by remember { mutableStateOf(false) }
    var error by rememberSaveable(person.id) { mutableStateOf<String?>(null) }
    var confirmed by rememberSaveable(person.id) { mutableStateOf(false) }
    var note by rememberSaveable(person.id) { mutableStateOf("") }
    FormSheet(stringResource(R.string.vaccines_verify_sheet_title), onDismiss, dismissible = !busy) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            SheetNote(IapSchedule.verifyPrompt)
            Text(stringResource(R.string.vaccines_reference, versionLabel, version), style = HealthType.meta.scaled(), color = colors.t2)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(confirmed, { confirmed = it; error = null }, modifier = Modifier.testTag("vaccines_verify_confirm"))
                Text(
                    stringResource(R.string.vaccines_verify_check, person.name), Modifier.weight(1f),
                    style = HealthType.body.scaled(), color = colors.t1,
                )
            }
            OutlinedTextField(
                note, { note = it; error = null },
                Modifier.fillMaxWidth().testTag("vaccines_verify_note"),
                label = { Text(stringResource(R.string.vaccines_verify_note)) },
            )
        }
        error?.let { SheetErrorLine(it, Modifier.testTag("vaccines_verify_error")) }
        PrimaryButton(
            stringResource(if (busy) R.string.vaccines_saving else R.string.vaccines_verify_save),
            {
                if (!busy && confirmed) {
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            repository.acknowledgeIapScheduleVerification(person.id, confirmed, note.ifBlank { null })
                            onSaved()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            error = failure.message ?: failureText
                        } finally {
                            busy = false
                        }
                    }
                }
            },
            Modifier.fillMaxWidth().testTag("vaccines_verify_save"),
            enabled = !busy && confirmed,
            disabledReason = if (busy) null else stringResource(R.string.vaccines_verify_need),
        )
        TextAction(stringResource(R.string.vaccines_cancel), onDismiss, Modifier.fillMaxWidth().testTag("vaccines_verify_cancel"), enabled = !busy)
    }
}

// ---------- Skip a dose ----------

@Composable
private fun SkipImmunizationDialog(
    target: Immunization,
    persisted: Boolean,
    repository: HealthRepository,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val blockedText = stringResource(R.string.vaccines_skip_blocked)
    val failureText = stringResource(R.string.vaccines_skip_error)
    var busy by remember { mutableStateOf(false) }
    var error by rememberSaveable(target.id) { mutableStateOf<String?>(null) }
    var reason by rememberSaveable(target.id) { mutableStateOf(target.skipReason.orEmpty()) }
    FormSheet(stringResource(R.string.vaccines_skip_title), onDismiss, dismissible = !busy) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.m)) {
            SheetNote(stringResource(R.string.vaccines_skip_body))
            OutlinedTextField(
                reason, { reason = it; error = null },
                Modifier.fillMaxWidth().testTag("vaccines_skip_reason"),
                label = { Text(stringResource(R.string.vaccines_skip_reason)) },
            )
        }
        error?.let { SheetErrorLine(it, Modifier.testTag("vaccines_skip_error")) }
        PrimaryButton(
            stringResource(if (busy) R.string.vaccines_saving else R.string.vaccines_skip_save),
            {
                val trimmed = reason.trim()
                if (!busy && trimmed.isNotEmpty()) {
                    if (target.status != ImmunizationStatus.DUE && target.status != ImmunizationStatus.OVERDUE) {
                        error = blockedText
                    } else {
                        busy = true
                        error = null
                        scope.launch {
                            try {
                                if (persisted) repository.skipImmunization(target.id, trimmed)
                                else repository.upsertImmunization(target.copy(status = ImmunizationStatus.SKIPPED, skipReason = trimmed))
                                onSaved()
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                error = failure.message ?: failureText
                            } finally {
                                busy = false
                            }
                        }
                    }
                }
            },
            Modifier.fillMaxWidth().testTag("vaccines_skip_save"),
            enabled = !busy && reason.isNotBlank(),
            disabledReason = if (busy) null else stringResource(R.string.vaccines_skip_need),
        )
        TextAction(stringResource(R.string.vaccines_cancel), onDismiss, Modifier.fillMaxWidth().testTag("vaccines_skip_cancel"), enabled = !busy)
    }
}

// ---------- Screen ----------

/** Which dose a sheet is open for. A token (not the object) so an open sheet survives rotation and process death. */
private fun iapToken(row: IapScheduleRow) = "iap:${row.entry.code}:${row.entry.doseNumber}"
private fun immToken(immunization: Immunization) = "imm:${immunization.id}"

private fun scheduleImmunization(person: Person, row: IapScheduleRow): Immunization = row.immunization ?: Immunization(
    id = IapSchedule.scheduleImmunizationId(person.id, row.entry.code, row.entry.doseNumber),
    personId = person.id,
    code = row.entry.code,
    doseNumber = row.entry.doseNumber,
    dueDate = row.dueDate.toString(),
    status = row.status,
    audit = AuditStamp(0, 0, "local"),
)

private data class DoseTarget(val immunization: Immunization, val displayName: String?)

private fun resolveToken(token: String?, person: Person?, schedule: List<IapScheduleRow>?, immunizations: List<Immunization>): DoseTarget? {
    if (token == null) return null
    return when {
        token.startsWith("iap:") && person != null -> {
            val (code, dose) = token.removePrefix("iap:").substringBeforeLast(':') to token.substringAfterLast(':').toIntOrNull()
            schedule?.firstOrNull { it.entry.code == code && it.entry.doseNumber == dose }
                ?.let { DoseTarget(scheduleImmunization(person, it), it.entry.displayName) }
        }
        token.startsWith("imm:") -> immunizations.firstOrNull { it.id == token.removePrefix("imm:") }?.let { DoseTarget(it, null) }
        else -> null
    }
}

@Composable
internal fun VaccinesScreen(
    state: HealthState,
    personId: String?,
    onBack: () -> Unit,
    repository: HealthRepository,
    scope: kotlinx.coroutines.CoroutineScope,
    snackbars: SnackbarHostState,
    onSelectPerson: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val colors = LocalHealthColors.current
    // A chip tap changes this screen's person at once; the host persists it as the last scoped person.
    var chosenId by rememberSaveable(personId) { mutableStateOf(personId) }
    val person = state.people.firstOrNull { it.id == chosenId } ?: state.people.firstOrNull { it.id == personId }
    var skipToken by rememberSaveable { mutableStateOf<String?>(null) }
    var editToken by rememberSaveable { mutableStateOf<String?>(null) }
    var historyId by rememberSaveable { mutableStateOf<String?>(null) }
    var verifyOpen by rememberSaveable { mutableStateOf(false) }
    var addingCustom by rememberSaveable { mutableStateOf(false) }
    var exportingCard by remember { mutableStateOf(false) }

    val today = LocalDate.now()
    val personImmunizations = state.immunizations.filter { person == null || it.personId == person.id }
    val schedule = person?.let { IapSchedule.scheduleView(it, personImmunizations, today) }
    val unmatchedGiven = person?.let { IapSchedule.unmatchedGivenHistory(it.id, personImmunizations).sortedByDescending { it.dateGiven } }.orEmpty()
    val customUpcoming = personImmunizations.filter {
        it.status !in setOf(ImmunizationStatus.GIVEN, ImmunizationStatus.SKIPPED) &&
            IapSchedule.matchScheduleEntry(it.code, it.doseNumber) == null
    }.sortedBy { it.dueDate }
    val skipped = personImmunizations.filter { it.status == ImmunizationStatus.SKIPPED }.sortedBy { it.dueDate }
    val personColors = PersonColors.forPeople(state.people)

    val onSkip: (Immunization) -> Unit = { skipToken = immToken(it) }
    val onEdit: (Immunization) -> Unit = { editToken = immToken(it) }
    val onHistory: (Immunization) -> Unit = { historyId = it.id }
    val cardPdfError = stringResource(R.string.vaccines_card_pdf_error)
    val snackGiven = stringResource(R.string.vaccines_snack_given)
    val snackSkipped = stringResource(R.string.vaccines_snack_skipped)
    val snackRestored = stringResource(R.string.vaccines_snack_restored)
    val snackUpdated = stringResource(R.string.vaccines_snack_updated)
    val snackCustomGiven = stringResource(R.string.vaccines_snack_custom_given)
    val snackCustomAdded = stringResource(R.string.vaccines_snack_custom_added)
    val snackVerified = stringResource(R.string.vaccines_snack_verified)

    Column(Modifier.fillMaxSize()) {
        HealthTopBar(
            title = stringResource(R.string.vaccines_title),
            onBack = onBack,
            marker = state.demoLabel.takeIf { state.isDemoDataVisible },
        )
        LazyColumn(
            Modifier.fillMaxSize().testTag("vaccines_list"),
            contentPadding = PaddingValues(start = Space.l, end = Space.l, bottom = Space.xxxl),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            if (state.people.isNotEmpty()) {
                item(key = "people") {
                    PersonChips(
                        people = state.people.map { PersonChoice(it.id, it.name, personColors[it.id] ?: colors.acc) },
                        selectedId = person?.id,
                        onSelect = { picked -> chosenId = picked; onSelectPerson(picked) },
                    )
                }
            }
            item(key = "subtitle") {
                Text(stringResource(R.string.vaccines_subtitle), style = HealthType.meta.scaled(), color = colors.t2)
            }
            if (person != null) {
                item(key = "add_custom") {
                    SecondaryButton(
                        stringResource(R.string.vaccines_add_custom),
                        { addingCustom = true },
                        Modifier.fillMaxWidth().testTag("vaccines_add_custom"),
                    )
                }
            }
            if (person == null) {
                item(key = "no_person") { EmptyState(Icons.Outlined.Vaccines, stringResource(R.string.vaccines_no_person)) }
            } else if (schedule == null && personImmunizations.isEmpty()) {
                item(key = "empty") { EmptyState(Icons.Outlined.Vaccines, stringResource(R.string.vaccines_empty)) }
            } else if (schedule != null) {
                item(key = "reference") {
                    Text(
                        stringResource(R.string.vaccines_reference, state.iapScheduleVersionLabel, state.iapScheduleVersion),
                        style = HealthType.meta.scaled(), color = colors.t2,
                    )
                }
                if (person.id in state.iapScheduleVerificationPendingPersonIds) {
                    item(key = "verify") {
                        HealthCard(Modifier.testTag("vaccines_verify_card"), emphasis = StatusRole.Attention) {
                            BadgeRow { StatusBadge(StatusRole.Attention, stringResource(R.string.vaccines_verify_badge)) }
                            Text(stringResource(R.string.vaccines_verify_title), style = HealthType.rowTitle.scaled(), color = colors.t1)
                            Text(IapSchedule.verifyPrompt, style = HealthType.meta.scaled(), color = colors.t2)
                            PrimaryButton(
                                stringResource(R.string.vaccines_verify_action),
                                { verifyOpen = true },
                                Modifier.fillMaxWidth().testTag("vaccines_verify_open"),
                            )
                        }
                    }
                }
                schedule.groupBy { it.entry.ageLabel }.forEach { (ageLabel, rows) ->
                    item(key = "age:$ageLabel") { SectionHeader(ageLabel) }
                    items(rows, key = { "iap:${it.entry.code}:${it.entry.doseNumber}" }) { row ->
                        DoseCard(
                            title = stringResource(R.string.vaccines_dose_title, row.entry.displayName, row.entry.doseNumber),
                            status = row.status,
                            dueDate = row.dueDate.toString(),
                            immunization = row.immunization,
                            canSkip = true,
                            onEdit = { editToken = iapToken(row) },
                            onSkip = { skipToken = iapToken(row) },
                            onHistory = row.immunization?.let { saved -> { onHistory(saved) } },
                        )
                    }
                }
                if (customUpcoming.isNotEmpty()) {
                    item(key = "hdr:other") { SectionHeader(stringResource(R.string.vaccines_section_other)) }
                    items(customUpcoming, key = { "imm:${it.id}" }) { vaccine -> ImmunizationCard(vaccine, true, onSkip, onEdit, onHistory) }
                }
                val given = personImmunizations
                    .filter { it.status == ImmunizationStatus.GIVEN && IapSchedule.matchScheduleEntry(it.code, it.doseNumber) != null }
                    .sortedByDescending { it.dateGiven ?: it.dueDate }
                if (given.isNotEmpty()) {
                    item(key = "hdr:given") { SectionHeader(stringResource(R.string.vaccines_section_given)) }
                    items(given, key = { "given:${it.id}" }) { vaccine -> ImmunizationCard(vaccine, false, onSkip, onEdit, onHistory) }
                }
                if (skipped.isNotEmpty()) {
                    item(key = "hdr:skipped") { SectionHeader(stringResource(R.string.vaccines_section_skipped)) }
                    items(skipped, key = { "skipped:${it.id}" }) { vaccine -> ImmunizationCard(vaccine, false, onSkip, onEdit, onHistory) }
                }
                if (unmatchedGiven.isNotEmpty()) {
                    item(key = "hdr:other_given") { SectionHeader(stringResource(R.string.vaccines_section_other_given)) }
                    items(unmatchedGiven, key = { "other:${it.id}" }) { vaccine -> ImmunizationCard(vaccine, false, onSkip, onEdit, onHistory) }
                }
            } else {
                val open = personImmunizations.filter { it.status !in setOf(ImmunizationStatus.GIVEN, ImmunizationStatus.SKIPPED) }
                item(key = "hdr:due") { SectionHeader(stringResource(R.string.vaccines_section_due)) }
                items(open, key = { "imm:${it.id}" }) { vaccine -> ImmunizationCard(vaccine, true, onSkip, onEdit, onHistory) }
                if (skipped.isNotEmpty()) {
                    item(key = "hdr:skipped") { SectionHeader(stringResource(R.string.vaccines_section_skipped)) }
                    items(skipped, key = { "skipped:${it.id}" }) { vaccine -> ImmunizationCard(vaccine, false, onSkip, onEdit, onHistory) }
                }
                item(key = "hdr:given") { SectionHeader(stringResource(R.string.vaccines_section_given)) }
                items(personImmunizations.filter { it.status == ImmunizationStatus.GIVEN }, key = { "given:${it.id}" }) { vaccine ->
                    ImmunizationCard(vaccine, false, onSkip, onEdit, onHistory)
                }
            }
            item(key = "card_pdf") {
                SecondaryButton(
                    stringResource(R.string.vaccines_card_pdf),
                    {
                        val selected = person?.id
                        if (selected != null && !exportingCard) {
                            exportingCard = true
                            val snapshot = state
                            scope.launch {
                                try {
                                    val card = VaccineCardBuilder.build(snapshot, selected)
                                    val exporter = VaccineCardPdf(context)
                                    val pdf = withContext(Dispatchers.IO) { exporter.create(card) }
                                    context.startActivity(exporter.shareIntent(pdf))
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Throwable) {
                                    snackbars.showSnackbar(failure.message ?: cardPdfError)
                                } finally {
                                    exportingCard = false
                                }
                            }
                        }
                    },
                    Modifier.fillMaxWidth().testTag("vaccines_card_pdf"),
                    enabled = !exportingCard && person != null,
                )
            }
        }
    }

    if (verifyOpen) {
        person?.let { selected ->
            VerifyScheduleSheet(
                person = selected,
                versionLabel = state.iapScheduleVersionLabel,
                version = state.iapScheduleVersion,
                repository = repository,
                onDismiss = { verifyOpen = false },
                onSaved = {
                    verifyOpen = false
                    scope.launch { snackbars.showSnackbar(snackVerified) }
                },
            )
        }
    }
    resolveToken(skipToken, person, schedule, personImmunizations)?.let { target ->
        SkipImmunizationDialog(
            target = target.immunization,
            persisted = state.immunizations.any { it.id == target.immunization.id },
            repository = repository,
            onDismiss = { skipToken = null },
            onSaved = {
                skipToken = null
                scope.launch { snackbars.showSnackbar(snackSkipped) }
            },
        )
    }
    resolveToken(editToken, person, schedule, personImmunizations)?.let { target ->
        ImmunizationEditDialog(
            immunization = target.immunization,
            displayName = target.displayName,
            repository = repository,
            onDismiss = { editToken = null },
            onSaved = { saved, previousStatus ->
                editToken = null
                val message = when {
                    saved.status == ImmunizationStatus.GIVEN -> snackGiven
                    saved.status == ImmunizationStatus.SKIPPED -> snackSkipped
                    previousStatus == ImmunizationStatus.SKIPPED -> snackRestored
                    else -> snackUpdated
                }
                scope.launch { snackbars.showSnackbar(message) }
            },
        )
    }
    if (addingCustom) {
        person?.let { selected ->
            CustomVaccineDialog(
                personName = selected.name,
                personId = selected.id,
                repository = repository,
                onDismiss = { addingCustom = false },
                onSaved = { candidate ->
                    addingCustom = false
                    scope.launch {
                        snackbars.showSnackbar(if (candidate.status == ImmunizationStatus.GIVEN) snackCustomGiven else snackCustomAdded)
                    }
                },
            )
        }
    }
    historyId?.let { id ->
        state.immunizations.firstOrNull { it.id == id }?.let { vaccine ->
            AuditHistoryEntitySheet(
                AuditHistoryTarget("Immunization", vaccine.id, "${vaccine.code} · dose ${vaccine.doseNumber}"),
                state.auditEntries,
                { historyId = null },
            )
        }
    }
}

// ---------- Dose cards ----------

/** One IAP schedule row: title, status badge, stacked facts, and the Edit / Skip / History actions. */
@Composable
private fun DoseCard(
    title: String,
    status: ImmunizationStatus,
    dueDate: String,
    immunization: Immunization?,
    canSkip: Boolean,
    onEdit: () -> Unit,
    onSkip: () -> Unit,
    onHistory: (() -> Unit)?,
) = HealthCard(Modifier.testTag("vaccines_dose"), emphasis = if (status == ImmunizationStatus.OVERDUE) StatusRole.Critical else null) {
    ListRow(
        title = title,
        metaLines = immunizationMetaLines(status, dueDate, immunization?.dateGiven, immunization?.skipReason, immunization),
        badge = { ImmunizationBadge(status) },
    )
    BadgeRow {
        SecondaryButton(stringResource(R.string.vaccines_action_edit), onEdit)
        if (canSkip && (status == ImmunizationStatus.DUE || status == ImmunizationStatus.OVERDUE)) {
            TextAction(stringResource(R.string.vaccines_action_skip), onSkip)
        }
        onHistory?.let { history -> TextAction(stringResource(R.string.vaccines_action_history), history, Modifier.testTag("audit_history_open")) }
    }
}

@Composable
private fun ImmunizationCard(
    vaccine: Immunization,
    showSkip: Boolean,
    onSkip: (Immunization) -> Unit,
    onEdit: (Immunization) -> Unit,
    onHistory: (Immunization) -> Unit,
) = DoseCard(
    title = stringResource(R.string.vaccines_dose_title, vaccine.code, vaccine.doseNumber),
    status = vaccine.status,
    dueDate = vaccine.dueDate,
    immunization = vaccine,
    canSkip = showSkip,
    onEdit = { onEdit(vaccine) },
    onSkip = { onSkip(vaccine) },
    onHistory = { onHistory(vaccine) },
)

/** Status as colour, icon and words (P-4): given is ok, due warns, overdue is critical, skipped is a neutral note. */
@Composable
private fun ImmunizationBadge(status: ImmunizationStatus) {
    when (status) {
        ImmunizationStatus.GIVEN -> StatusBadge(StatusRole.Ok, stringResource(R.string.vaccines_status_given))
        ImmunizationStatus.DUE -> StatusBadge(StatusRole.Warn, stringResource(R.string.vaccines_status_due), icon = Icons.Outlined.Schedule)
        ImmunizationStatus.OVERDUE -> StatusBadge(StatusRole.Critical, stringResource(R.string.vaccines_status_overdue))
        ImmunizationStatus.SKIPPED -> StatusBadge(StatusRole.Info, stringResource(R.string.vaccines_status_skipped), icon = Icons.Outlined.SkipNext)
    }
}

/** Facts stacked one per line (VIS-12): date, then brand, batch and site when recorded. */
@Composable
private fun immunizationMetaLines(
    status: ImmunizationStatus,
    dueDate: String,
    dateGiven: String?,
    skipReason: String?,
    details: Immunization?,
): List<String> {
    val today = LocalDate.now()
    val locale = Locale.getDefault()
    fun day(iso: String): String = runCatching { Formatters.day(LocalDate.parse(iso), today, locale) }.getOrDefault(iso)
    return when (status) {
        ImmunizationStatus.GIVEN -> listOfNotNull(
            stringResource(R.string.vaccines_meta_given, day(dateGiven ?: dueDate)),
            details?.brand?.takeIf(String::isNotBlank)?.let { stringResource(R.string.vaccines_meta_brand, it) },
            details?.batchNumber?.takeIf(String::isNotBlank)?.let { stringResource(R.string.vaccines_meta_batch, it) },
            details?.site?.takeIf(String::isNotBlank)?.let { stringResource(R.string.vaccines_meta_site, it) },
        )
        ImmunizationStatus.SKIPPED -> listOfNotNull(
            skipReason?.takeIf(String::isNotBlank)?.let { stringResource(R.string.vaccines_meta_reason, it) },
        )
        else -> listOf(stringResource(R.string.vaccines_meta_due, day(dueDate)))
    }
}
