package com.familyhealth.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocalHospital
import androidx.compose.material.icons.outlined.Person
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
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.DirectoryEntryRules
import com.familyhealth.app.domain.logic.DoctorDefaults
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.Doctor
import com.familyhealth.app.domain.model.DoctorUsualTest
import com.familyhealth.app.domain.model.Facility
import com.familyhealth.app.domain.model.FacilityType
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.OrderKind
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
import com.familyhealth.app.ui.design.PrimaryButton
import com.familyhealth.app.ui.design.SecondaryButton
import com.familyhealth.app.ui.design.SectionHeader
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.TextAction
import com.familyhealth.app.ui.design.scaled
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The doctor and facility directory on the v3 kit (DESIGN-V3 slice 8). Each editor is a [FormSheet] whose fields live in
 * `rememberSaveable`, and the open/closed state of every sheet is saved too, so a half-typed contact survives rotation.
 * [busy] guards each write: while one is running the sheets cannot be dismissed and their buttons are off, so a tap saves once.
 */
@Composable
internal fun DirectoryScreen(
    state: HealthState,
    onBack: () -> Unit,
    repository: HealthRepository,
    scope: CoroutineScope,
    snackbars: SnackbarHostState,
) {
    val context = LocalContext.current
    val colors = LocalHealthColors.current
    var editingDoctorId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingDefaultsId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingFacilityId by rememberSaveable { mutableStateOf<String?>(null) }
    var addingDoctor by rememberSaveable { mutableStateOf(false) }
    var addingFacility by rememberSaveable { mutableStateOf(false) }
    var deleteDoctorId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteFacilityId by rememberSaveable { mutableStateOf<String?>(null) }
    var historyDoctorId by rememberSaveable { mutableStateOf<String?>(null) }
    var historyFacilityId by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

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
            title = stringResource(R.string.directory_title),
            onBack = onBack,
            marker = state.demoLabel.takeIf { state.isDemoDataVisible },
        )
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Space.l, end = Space.l, bottom = Space.xxxl),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            item(key = "note") { DirectoryNote(stringResource(R.string.directory_note)) }
            item(key = "add") {
                Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                    PrimaryButton(stringResource(R.string.directory_add_doctor), { addingDoctor = true }, Modifier.testTag("directory_add_doctor"))
                    SecondaryButton(stringResource(R.string.directory_add_facility), { addingFacility = true }, Modifier.fillMaxWidth().testTag("directory_add_facility"))
                }
            }
            item(key = "doctors-header") { SectionHeader(stringResource(R.string.directory_doctors_header)) }
            if (state.doctors.isEmpty()) {
                item(key = "doctors-empty") { EmptyState(Icons.Outlined.Person, stringResource(R.string.directory_no_doctors)) }
            } else {
                items(state.doctors, key = { "doctor:${it.id}" }) { doctor ->
                    val facility = doctor.facilityId?.let { id -> state.facilities.firstOrNull { it.id == id } }
                    HealthCard(Modifier.testTag("directory_doctor_${doctor.id}")) {
                        ListRow(
                            title = doctor.name,
                            metaLines = buildList {
                                add(doctor.specialty)
                                add(doctor.phone.orEmpty())
                                add(facility?.name.orEmpty())
                                if (doctor.notes.isNotBlank()) add(stringResource(R.string.directory_meta_notes, doctor.notes))
                                add(stringResource(R.string.directory_meta_lead_days, doctor.defaultLeadDaysForTests))
                                if (doctor.usualTests.isNotEmpty()) {
                                    add(stringResource(R.string.directory_meta_usual_tests, doctor.usualTests.joinToString(", ") { DoctorDefaults.usualTestSummary(it) }))
                                }
                            },
                            leading = { IconWell(Icons.Outlined.Person) },
                        )
                        DirectoryActionRow(
                            canDial = DirectoryEntryRules.canDial(doctor.phone),
                            canMap = DirectoryEntryRules.canOpenMaps(facility?.address, facility?.mapsUrl),
                            onDial = { doctor.phone?.let { openDial(context, it) } },
                            onMap = { openMaps(context, facility?.address, facility?.mapsUrl) },
                        )
                        BadgeRow {
                            TextAction(stringResource(R.string.directory_edit_contact), { editingDoctorId = doctor.id }, Modifier.testTag("directory_edit_doctor_${doctor.id}"))
                            TextAction(stringResource(R.string.directory_edit_defaults), { editingDefaultsId = doctor.id }, Modifier.testTag("directory_edit_defaults_${doctor.id}"))
                            AuditHistoryLink { historyDoctorId = doctor.id }
                            DestructiveAction(stringResource(R.string.directory_remove), { deleteDoctorId = doctor.id }, Modifier.testTag("directory_remove_doctor_${doctor.id}"))
                        }
                    }
                }
            }
            item(key = "facilities-header") { SectionHeader(stringResource(R.string.directory_facilities_header)) }
            if (state.facilities.isEmpty()) {
                item(key = "facilities-empty") { EmptyState(Icons.Outlined.LocalHospital, stringResource(R.string.directory_no_facilities)) }
            } else {
                items(state.facilities, key = { "facility:${it.id}" }) { facility ->
                    HealthCard(Modifier.testTag("directory_facility_${facility.id}")) {
                        ListRow(
                            title = facility.name,
                            metaLines = listOf(facility.type.label(), facility.address.orEmpty(), facility.phone.orEmpty()),
                            leading = { IconWell(Icons.Outlined.LocalHospital) },
                        )
                        DirectoryActionRow(
                            canDial = DirectoryEntryRules.canDial(facility.phone),
                            canMap = DirectoryEntryRules.canOpenMaps(facility.address, facility.mapsUrl),
                            onDial = { facility.phone?.let { openDial(context, it) } },
                            onMap = { openMaps(context, facility.address, facility.mapsUrl) },
                        )
                        BadgeRow {
                            TextAction(stringResource(R.string.directory_edit), { editingFacilityId = facility.id }, Modifier.testTag("directory_edit_facility_${facility.id}"))
                            AuditHistoryLink { historyFacilityId = facility.id }
                            DestructiveAction(stringResource(R.string.directory_remove), { deleteFacilityId = facility.id }, Modifier.testTag("directory_remove_facility_${facility.id}"))
                        }
                    }
                }
            }
        }
    }

    if (addingDoctor) {
        DoctorContactSheet(
            existing = null,
            facilities = state.facilities,
            busy = busy,
            onDismiss = { addingDoctor = false },
            onSave = { doctor ->
                write(R.string.directory_doctor_saved, R.string.directory_doctor_save_failed, { addingDoctor = false }) {
                    repository.upsertDoctor(doctor)
                }
            },
        )
    }
    editingDoctorId?.let { id ->
        state.doctors.firstOrNull { it.id == id }?.let { doctor ->
            DoctorContactSheet(
                existing = doctor,
                facilities = state.facilities,
                busy = busy,
                onDismiss = { editingDoctorId = null },
                onSave = { updated ->
                    write(R.string.directory_doctor_saved, R.string.directory_doctor_save_failed, { editingDoctorId = null }) {
                        repository.upsertDoctor(
                            updated.copy(
                                defaultLeadDaysForTests = doctor.defaultLeadDaysForTests,
                                notes = doctor.notes,
                                usualTests = doctor.usualTests,
                                audit = doctor.audit.copy(updatedAt = System.currentTimeMillis()),
                            ),
                        )
                    }
                },
            )
        }
    }
    editingDefaultsId?.let { id ->
        state.doctors.firstOrNull { it.id == id }?.let { doctor ->
            DoctorDefaultsSheet(
                doctor = doctor,
                busy = busy,
                onDismiss = { editingDefaultsId = null },
                onSave = { leadDays, notes, usualTests ->
                    write(R.string.directory_defaults_saved, R.string.directory_defaults_save_failed, { editingDefaultsId = null }) {
                        repository.updateDoctorDefaults(doctor.id, leadDays, notes, usualTests)
                    }
                },
                onLearnFromHistory = {
                    if (!busy) {
                        busy = true
                        scope.launch {
                            val message = try {
                                val added = repository.learnDoctorUsualTestsFromHistory(doctor.id)
                                if (added > 0) context.resources.getQuantityString(R.plurals.directory_learn_added, added, added)
                                else context.getString(R.string.directory_learn_none)
                            } catch (cancelled: CancellationException) {
                                busy = false
                                throw cancelled
                            } catch (failure: Exception) {
                                failure.message ?: context.getString(R.string.directory_learn_failed)
                            }
                            busy = false
                            snackbars.showSnackbar(message)
                        }
                    }
                },
            )
        }
    }
    if (addingFacility) {
        FacilityEditorSheet(
            existing = null,
            busy = busy,
            onDismiss = { addingFacility = false },
            onSave = { facility ->
                write(R.string.directory_facility_saved, R.string.directory_facility_save_failed, { addingFacility = false }) {
                    repository.upsertFacility(facility)
                }
            },
        )
    }
    editingFacilityId?.let { id ->
        state.facilities.firstOrNull { it.id == id }?.let { facility ->
            FacilityEditorSheet(
                existing = facility,
                busy = busy,
                onDismiss = { editingFacilityId = null },
                onSave = { updated ->
                    write(R.string.directory_facility_saved, R.string.directory_facility_save_failed, { editingFacilityId = null }) {
                        repository.upsertFacility(updated.copy(audit = facility.audit.copy(updatedAt = System.currentTimeMillis())))
                    }
                },
            )
        }
    }
    deleteDoctorId?.let { id ->
        state.doctors.firstOrNull { it.id == id }?.let { doctor ->
            ConfirmRemoveSheet(
                title = stringResource(R.string.directory_remove_doctor_title),
                message = stringResource(R.string.directory_remove_doctor_message, doctor.name),
                busy = busy,
                onDismiss = { deleteDoctorId = null },
                onConfirm = {
                    write(R.string.directory_doctor_removed, R.string.directory_doctor_remove_failed, { deleteDoctorId = null }) {
                        repository.softDeleteDoctor(doctor.id)
                    }
                },
                confirmModifier = Modifier.testTag("directory_remove_confirm"),
                cancelModifier = Modifier.testTag("directory_remove_cancel"),
            )
        }
    }
    deleteFacilityId?.let { id ->
        state.facilities.firstOrNull { it.id == id }?.let { facility ->
            ConfirmRemoveSheet(
                title = stringResource(R.string.directory_remove_facility_title),
                message = stringResource(R.string.directory_remove_facility_message, facility.name),
                busy = busy,
                onDismiss = { deleteFacilityId = null },
                onConfirm = {
                    write(R.string.directory_facility_removed, R.string.directory_facility_remove_failed, { deleteFacilityId = null }) {
                        repository.softDeleteFacility(facility.id)
                    }
                },
                confirmModifier = Modifier.testTag("directory_remove_confirm"),
                cancelModifier = Modifier.testTag("directory_remove_cancel"),
            )
        }
    }
    historyDoctorId?.let { id ->
        state.doctors.firstOrNull { it.id == id }?.let { doctor ->
            AuditHistoryEntitySheet(AuditHistoryTarget("Doctor", doctor.id, doctor.name), state.auditEntries, { historyDoctorId = null })
        }
    }
    historyFacilityId?.let { id ->
        state.facilities.firstOrNull { it.id == id }?.let { facility ->
            AuditHistoryEntitySheet(AuditHistoryTarget("Facility", facility.id, facility.name), state.auditEntries, { historyFacilityId = null })
        }
    }
}

@Composable
private fun DirectoryNote(text: String) = Text(text, style = HealthType.meta.scaled(), color = LocalHealthColors.current.t3)

/** A heading above a group of fields or chips inside a sheet. */
@Composable
internal fun DirectorySheetLabel(text: String) = Text(text, style = HealthType.rowTitle.scaled(), color = LocalHealthColors.current.t1)

@Composable
private fun DirectoryActionRow(
    canDial: Boolean,
    canMap: Boolean,
    onDial: () -> Unit,
    onMap: () -> Unit,
) {
    if (!canDial && !canMap) return
    BadgeRow {
        if (canDial) SecondaryButton(stringResource(R.string.directory_call), onDial, Modifier.testTag("directory_call"))
        if (canMap) SecondaryButton(stringResource(R.string.directory_map), onMap, Modifier.testTag("directory_map"))
    }
}

/**
 * Add or edit a doctor's contact details in a sheet. Typed values survive rotation; [busy] (a save in flight, held by
 * the caller) turns Save and Cancel off so one tap saves once.
 */
@Composable
internal fun DoctorContactSheet(
    existing: Doctor?,
    facilities: List<Facility>,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (Doctor) -> Unit,
) {
    val colors = LocalHealthColors.current
    var name by rememberSaveable(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
    var specialty by rememberSaveable(existing?.id) { mutableStateOf(existing?.specialty.orEmpty()) }
    var phone by rememberSaveable(existing?.id) { mutableStateOf(existing?.phone.orEmpty()) }
    var facilityId by rememberSaveable(existing?.id) { mutableStateOf<String?>(existing?.facilityId) }
    var error by rememberSaveable(existing?.id) { mutableStateOf<String?>(null) }

    FormSheet(
        stringResource(if (existing == null) R.string.directory_sheet_add_doctor else R.string.directory_sheet_edit_doctor),
        onDismiss,
        dismissible = !busy,
    ) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().testTag("doctor_contact_name"), label = { Text(stringResource(R.string.directory_field_name)) }, singleLine = true)
            OutlinedTextField(specialty, { specialty = it }, Modifier.fillMaxWidth().testTag("doctor_contact_specialty"), label = { Text(stringResource(R.string.directory_field_specialty)) }, singleLine = true)
            OutlinedTextField(phone, { phone = it }, Modifier.fillMaxWidth().testTag("doctor_contact_phone"), label = { Text(stringResource(R.string.directory_field_phone)) }, singleLine = true)
            if (facilities.isNotEmpty()) {
                DirectorySheetLabel(stringResource(R.string.directory_linked_facility))
                BadgeRow {
                    facilities.forEach { facility ->
                        ChoiceChip(
                            facility.name,
                            facilityId == facility.id,
                            { facilityId = if (facilityId == facility.id) null else facility.id },
                            Modifier.testTag("doctor_contact_facility_${facility.id}"),
                        )
                    }
                }
            }
        }
        error?.let { Text(it, Modifier.testTag("doctor_contact_error"), style = HealthType.meta.scaled(), color = colors.crit) }
        PrimaryButton(
            stringResource(if (busy) R.string.directory_saving else R.string.directory_save),
            {
                if (!busy) {
                    val now = System.currentTimeMillis()
                    val draft = Doctor(
                        id = existing?.id ?: UUID.randomUUID().toString(),
                        name = name,
                        specialty = specialty,
                        phone = phone.ifBlank { null },
                        facilityId = facilityId,
                        notes = existing?.notes.orEmpty(),
                        defaultLeadDaysForTests = existing?.defaultLeadDaysForTests ?: 7,
                        usualTests = existing?.usualTests.orEmpty(),
                        audit = existing?.audit ?: AuditStamp(now, now, "local", "Household"),
                    )
                    try {
                        val prepared = DirectoryEntryRules.preparedDoctorContact(draft, existing)
                        error = null
                        onSave(prepared)
                    } catch (failure: IllegalArgumentException) {
                        error = failure.message
                    }
                }
            },
            Modifier.fillMaxWidth().testTag("doctor_contact_save"),
            enabled = !busy,
        )
        TextAction(stringResource(R.string.directory_cancel), onDismiss, Modifier.fillMaxWidth().testTag("doctor_contact_cancel"), enabled = !busy)
    }
}

/** Add or edit a facility in a sheet; same saved-state and one-tap-saves-once rules as [DoctorContactSheet]. */
@Composable
internal fun FacilityEditorSheet(
    existing: Facility?,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (Facility) -> Unit,
) {
    val colors = LocalHealthColors.current
    var name by rememberSaveable(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
    var typeName by rememberSaveable(existing?.id) { mutableStateOf((existing?.type ?: FacilityType.CLINIC).name) }
    var address by rememberSaveable(existing?.id) { mutableStateOf(existing?.address.orEmpty()) }
    var phone by rememberSaveable(existing?.id) { mutableStateOf(existing?.phone.orEmpty()) }
    var mapsUrl by rememberSaveable(existing?.id) { mutableStateOf(existing?.mapsUrl.orEmpty()) }
    var error by rememberSaveable(existing?.id) { mutableStateOf<String?>(null) }
    val type = FacilityType.valueOf(typeName)

    FormSheet(
        stringResource(if (existing == null) R.string.directory_sheet_add_facility else R.string.directory_sheet_edit_facility),
        onDismiss,
        dismissible = !busy,
    ) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().testTag("facility_name"), label = { Text(stringResource(R.string.directory_field_name)) }, singleLine = true)
            DirectorySheetLabel(stringResource(R.string.directory_facility_type))
            BadgeRow {
                FacilityType.entries.forEach { option ->
                    ChoiceChip(option.label(), type == option, { typeName = option.name }, Modifier.testTag("facility_type_${option.name.lowercase()}"))
                }
            }
            OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth().testTag("facility_address"), label = { Text(stringResource(R.string.directory_field_address)) })
            OutlinedTextField(phone, { phone = it }, Modifier.fillMaxWidth().testTag("facility_phone"), label = { Text(stringResource(R.string.directory_field_phone)) }, singleLine = true)
            OutlinedTextField(mapsUrl, { mapsUrl = it }, Modifier.fillMaxWidth().testTag("facility_maps_url"), label = { Text(stringResource(R.string.directory_field_maps)) })
        }
        error?.let { Text(it, Modifier.testTag("facility_error"), style = HealthType.meta.scaled(), color = colors.crit) }
        PrimaryButton(
            stringResource(if (busy) R.string.directory_saving else R.string.directory_save),
            {
                if (!busy) {
                    val now = System.currentTimeMillis()
                    val draft = Facility(
                        id = existing?.id ?: UUID.randomUUID().toString(),
                        name = name,
                        type = type,
                        address = address.ifBlank { null },
                        phone = phone.ifBlank { null },
                        mapsUrl = mapsUrl.ifBlank { null },
                        audit = existing?.audit ?: AuditStamp(now, now, "local", "Household"),
                    )
                    try {
                        val prepared = DirectoryEntryRules.preparedFacility(draft)
                        error = null
                        onSave(prepared)
                    } catch (failure: IllegalArgumentException) {
                        error = failure.message
                    }
                }
            },
            Modifier.fillMaxWidth().testTag("facility_save"),
            enabled = !busy,
        )
        TextAction(stringResource(R.string.directory_cancel), onDismiss, Modifier.fillMaxWidth().testTag("facility_cancel"), enabled = !busy)
    }
}

/** A doctor's lead days, visiting notes and usual tests in a sheet. */
@Composable
private fun DoctorDefaultsSheet(
    doctor: Doctor,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (leadDays: Int, notes: String, usualTests: List<DoctorUsualTest>) -> Unit,
    onLearnFromHistory: () -> Unit,
) {
    val colors = LocalHealthColors.current
    var leadDays by rememberSaveable(doctor.id) { mutableStateOf(doctor.defaultLeadDaysForTests.toString()) }
    var notes by rememberSaveable(doctor.id) { mutableStateOf(doctor.notes) }
    // Keyed on the saved tests, so "Learn from past visits" refreshes the list with what it found.
    var usualTestsText by rememberSaveable(doctor.id, doctor.usualTests) {
        mutableStateOf(doctor.usualTests.joinToString("\n") { DoctorDefaults.usualTestSummary(it) })
    }
    var error by rememberSaveable(doctor.id) { mutableStateOf<String?>(null) }
    val leadDaysError = stringResource(R.string.directory_err_lead_days)

    FormSheet(stringResource(R.string.directory_sheet_defaults, doctor.name), onDismiss, dismissible = !busy) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            Text(stringResource(R.string.directory_defaults_hint), style = HealthType.body.scaled(), color = colors.t2)
            OutlinedTextField(
                leadDays, { leadDays = it }, Modifier.fillMaxWidth().testTag("doctor_defaults_lead_days"),
                label = { Text(stringResource(R.string.directory_field_lead_days)) }, singleLine = true,
            )
            OutlinedTextField(
                notes, { notes = it }, Modifier.fillMaxWidth().testTag("doctor_defaults_notes"),
                label = { Text(stringResource(R.string.directory_field_notes)) }, minLines = 2,
            )
            OutlinedTextField(
                usualTestsText, { usualTestsText = it }, Modifier.fillMaxWidth().testTag("doctor_defaults_usual_tests"),
                label = { Text(stringResource(R.string.directory_field_usual_tests)) }, minLines = 4,
            )
            SecondaryButton(
                stringResource(R.string.directory_learn), onLearnFromHistory,
                Modifier.fillMaxWidth().testTag("doctor_defaults_learn"), enabled = !busy,
            )
        }
        error?.let { Text(it, Modifier.testTag("doctor_defaults_error"), style = HealthType.meta.scaled(), color = colors.crit) }
        PrimaryButton(
            stringResource(if (busy) R.string.directory_saving else R.string.directory_save),
            {
                if (!busy) {
                    val parsedLeadDays = leadDays.trim().toIntOrNull()
                    if (parsedLeadDays == null) {
                        error = leadDaysError
                    } else {
                        val usualTests = usualTestsText.lines().mapNotNull { line ->
                            val value = line.trim()
                            if (value.isBlank()) null
                            else DoctorUsualTest(kind = OrderKind.LAB_TEST, labTestCode = value.uppercase(), freeText = value)
                        }
                        try {
                            DoctorDefaults.preparedDoctor(doctor, parsedLeadDays, notes, usualTests)
                            error = null
                            onSave(parsedLeadDays, notes.trim(), usualTests)
                        } catch (failure: IllegalArgumentException) {
                            error = failure.message
                        }
                    }
                }
            },
            Modifier.fillMaxWidth().testTag("doctor_defaults_save"),
            enabled = !busy,
        )
        TextAction(stringResource(R.string.directory_cancel), onDismiss, Modifier.fillMaxWidth().testTag("doctor_defaults_cancel"), enabled = !busy)
    }
}

/**
 * A one-question confirmation in a sheet: the message, a [DestructiveAction] and Cancel. Callers pass their own tagged
 * modifiers. While [busy] both buttons are off and the sheet cannot be dismissed, so one tap removes once.
 */
@Composable
internal fun ConfirmRemoveSheet(
    title: String,
    message: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    confirmModifier: Modifier = Modifier,
    cancelModifier: Modifier = Modifier,
) {
    FormSheet(title, onDismiss, dismissible = !busy) {
        Text(message, style = HealthType.body.scaled(), color = LocalHealthColors.current.t2)
        DestructiveAction(
            stringResource(if (busy) R.string.directory_removing else R.string.directory_remove),
            { if (!busy) onConfirm() },
            confirmModifier.fillMaxWidth(),
            enabled = !busy,
        )
        TextAction(stringResource(R.string.directory_cancel), onDismiss, cancelModifier.fillMaxWidth(), enabled = !busy)
    }
}

private fun openDial(context: Context, phone: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse(DirectoryEntryRules.dialUri(phone))))
    }
}

private fun openMaps(context: Context, address: String?, mapsUrl: String?) {
    val uri = DirectoryEntryRules.mapsUri(address, mapsUrl) ?: return
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)))
    }
}
