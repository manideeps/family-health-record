package com.familyhealth.app.ui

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
import androidx.compose.material.icons.outlined.Biotech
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
import com.familyhealth.app.domain.logic.LabAliasRules
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.Facility
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.LabTest
import com.familyhealth.app.domain.model.LabTestAlias
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.ui.design.BadgeRow
import com.familyhealth.app.ui.design.DestructiveAction
import com.familyhealth.app.ui.design.EmptyState
import com.familyhealth.app.ui.design.FormSheet
import com.familyhealth.app.ui.design.HealthCard
import com.familyhealth.app.ui.design.HealthTopBar
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.ListRow
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.PrimaryButton
import com.familyhealth.app.ui.design.SectionHeader
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.TextAction
import com.familyhealth.app.ui.design.scaled
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Lab name aliases on the v3 kit (DESIGN-V3 slice 8). The editor is a [FormSheet] with saved fields; the remove
 * confirmation is the shared [ConfirmRemoveSheet]. [busy] guards each write so one tap saves once.
 */
@Composable
internal fun LabAliasScreen(
    state: HealthState,
    onBack: () -> Unit,
    repository: HealthRepository,
    scope: CoroutineScope,
    snackbars: SnackbarHostState,
) {
    val context = LocalContext.current
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var deletingId by rememberSaveable { mutableStateOf<String?>(null) }
    var addingCustom by rememberSaveable { mutableStateOf(false) }
    var editingCustomCode by rememberSaveable { mutableStateOf<String?>(null) }
    var deletingCustomCode by rememberSaveable { mutableStateOf<String?>(null) }
    var deletingMedicineId by rememberSaveable { mutableStateOf<String?>(null) }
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
            title = stringResource(R.string.lab_alias_title),
            onBack = onBack,
            marker = state.demoLabel.takeIf { state.isDemoDataVisible },
        )
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Space.l, end = Space.l, bottom = Space.xxxl),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            item(key = "note") { AliasNote(stringResource(R.string.lab_alias_note)) }
            item(key = "add") {
                PrimaryButton(stringResource(R.string.lab_alias_add_button), { adding = true }, Modifier.testTag("lab_alias_add"))
            }
            item(key = "header") { SectionHeader(stringResource(R.string.lab_alias_saved_header)) }
            if (state.labTestAliases.isEmpty()) {
                item(key = "empty") { EmptyState(Icons.Outlined.Biotech, stringResource(R.string.lab_alias_empty)) }
            } else {
                items(state.labTestAliases, key = { it.id }) { alias ->
                    val facility = alias.facilityId?.let { id -> state.facilities.firstOrNull { it.id == id } }
                    val catalogName = state.labCatalog.firstOrNull { it.code.equals(alias.code, ignoreCase = true) }?.displayName
                    HealthCard(Modifier.testTag("lab_alias_${alias.id}")) {
                        ListRow(
                            title = alias.aliasText,
                            metaLines = listOf(
                                stringResource(R.string.lab_alias_meta_catalog, alias.code),
                                catalogName.orEmpty(),
                                facility?.name?.let { stringResource(R.string.lab_alias_meta_facility, it) }
                                    ?: stringResource(R.string.lab_alias_all_facilities),
                                alias.unitAsPrinted?.let { stringResource(R.string.lab_alias_meta_unit, it) }.orEmpty(),
                            ),
                        )
                        BadgeRow {
                            TextAction(stringResource(R.string.lab_alias_edit), { editingId = alias.id }, Modifier.testTag("lab_alias_edit_${alias.id}"))
                            DestructiveAction(stringResource(R.string.lab_alias_remove), { deletingId = alias.id }, Modifier.testTag("lab_alias_remove_${alias.id}"))
                        }
                    }
                }
            }
            labCustomTestItems(
                tests = state.labCustomTests,
                panels = state.labCatalog.filter { it.isPanel },
                onAdd = { addingCustom = true },
                onEdit = { editingCustomCode = it },
                onRemove = { deletingCustomCode = it },
            )
            medicineCatalogItems(
                entries = state.medicineCatalogCustom,
                onRemove = { deletingMedicineId = it },
            )
        }
    }

    val builtIn = builtInCatalog(state.labCatalog, state.labCustomTests)
    if (addingCustom) {
        LabCustomTestEditSheet(
            existing = null,
            builtIn = builtIn,
            customTests = state.labCustomTests,
            busy = busy,
            onDismiss = { addingCustom = false },
            onSave = { test ->
                write(R.string.lab_custom_saved, R.string.lab_custom_save_failed, { addingCustom = false }) {
                    repository.upsertLabCustomTest(test, isNew = true)
                }
            },
        )
    }
    editingCustomCode?.let { code ->
        state.labCustomTests.firstOrNull { it.code == code }?.let { test ->
            LabCustomTestEditSheet(
                existing = test,
                builtIn = builtIn,
                customTests = state.labCustomTests,
                busy = busy,
                onDismiss = { editingCustomCode = null },
                onSave = { updated ->
                    write(R.string.lab_custom_saved, R.string.lab_custom_save_failed, { editingCustomCode = null }) {
                        repository.upsertLabCustomTest(updated, isNew = false)
                    }
                },
            )
        }
    }
    deletingCustomCode?.let { code ->
        state.labCustomTests.firstOrNull { it.code == code }?.let { test ->
            ConfirmRemoveSheet(
                title = stringResource(R.string.lab_custom_remove_title),
                message = stringResource(R.string.lab_custom_remove_message, test.displayName, test.code),
                busy = busy,
                onDismiss = { deletingCustomCode = null },
                onConfirm = {
                    write(R.string.lab_custom_removed, R.string.lab_custom_remove_failed, { deletingCustomCode = null }) {
                        try {
                            repository.softDeleteLabCustomTest(test.code)
                        } catch (refused: IllegalArgumentException) {
                            // The reason (a result or alias still uses it) goes to the snackbar; the sheet must not cover it.
                            deletingCustomCode = null
                            throw refused
                        }
                    }
                },
                confirmModifier = Modifier.testTag("lab_custom_remove_confirm"),
                cancelModifier = Modifier.testTag("lab_custom_remove_cancel"),
            )
        }
    }

    deletingMedicineId?.let { id ->
        state.medicineCatalogCustom.firstOrNull { it.id == id }?.let { entry ->
            ConfirmRemoveSheet(
                title = stringResource(R.string.medicine_catalog_remove_title),
                message = stringResource(R.string.medicine_catalog_remove_message, entry.brand),
                busy = busy,
                onDismiss = { deletingMedicineId = null },
                onConfirm = {
                    write(R.string.medicine_catalog_removed, R.string.medicine_catalog_remove_failed, { deletingMedicineId = null }) {
                        repository.softDeleteMedicineCatalogEntry(entry.id)
                    }
                },
                confirmModifier = Modifier.testTag("medicine_catalog_remove_confirm"),
                cancelModifier = Modifier.testTag("medicine_catalog_remove_cancel"),
            )
        }
    }
    if (adding) {
        LabAliasEditSheet(
            existing = null,
            catalog = state.labCatalog,
            facilities = state.facilities,
            busy = busy,
            onDismiss = { adding = false },
            onSave = { alias ->
                write(R.string.lab_alias_saved, R.string.lab_alias_save_failed, { adding = false }) {
                    repository.upsertLabTestAlias(alias)
                }
            },
        )
    }
    editingId?.let { id ->
        state.labTestAliases.firstOrNull { it.id == id }?.let { alias ->
            LabAliasEditSheet(
                existing = alias,
                catalog = state.labCatalog,
                facilities = state.facilities,
                busy = busy,
                onDismiss = { editingId = null },
                onSave = { updated ->
                    write(R.string.lab_alias_saved, R.string.lab_alias_save_failed, { editingId = null }) {
                        repository.upsertLabTestAlias(updated)
                    }
                },
            )
        }
    }
    deletingId?.let { id ->
        state.labTestAliases.firstOrNull { it.id == id }?.let { alias ->
            ConfirmRemoveSheet(
                title = stringResource(R.string.lab_alias_remove_title),
                message = stringResource(R.string.lab_alias_remove_message, alias.aliasText, alias.code),
                busy = busy,
                onDismiss = { deletingId = null },
                onConfirm = {
                    write(R.string.lab_alias_removed, R.string.lab_alias_remove_failed, { deletingId = null }) {
                        repository.softDeleteLabTestAlias(alias.id)
                    }
                },
                confirmModifier = Modifier.testTag("lab_alias_remove_confirm"),
                cancelModifier = Modifier.testTag("lab_alias_remove_cancel"),
            )
        }
    }
}

@Composable
private fun AliasNote(text: String) = Text(text, style = HealthType.meta.scaled(), color = LocalHealthColors.current.t3)

/** Add or edit a lab alias in a sheet. Typed values survive rotation; Save stays off until the alias is valid, and while [busy]. */
@Composable
internal fun LabAliasEditSheet(
    existing: LabTestAlias?,
    catalog: List<LabTest>,
    facilities: List<Facility>,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (LabTestAlias) -> Unit,
) {
    var aliasText by rememberSaveable(existing?.id) { mutableStateOf(existing?.aliasText.orEmpty()) }
    var code by rememberSaveable(existing?.id) { mutableStateOf(existing?.code.orEmpty()) }
    var unit by rememberSaveable(existing?.id) { mutableStateOf(existing?.unitAsPrinted.orEmpty()) }
    var facilityId by rememberSaveable(existing?.id) { mutableStateOf<String?>(existing?.facilityId) }
    // A new alias needs one id for the whole sheet, however often it recomposes or is restored.
    val newId = rememberSaveable { UUID.randomUUID().toString() }
    val draft = remember(aliasText, code, unit, facilityId, existing?.id, newId) {
        LabTestAlias(
            id = existing?.id ?: newId,
            facilityId = facilityId,
            aliasText = aliasText,
            code = code,
            unitAsPrinted = unit.ifBlank { null },
            audit = existing?.audit ?: AuditStamp(0, 0, "local", "Household"),
        )
    }
    val valid = runCatching {
        LabAliasRules.preparedForUpsert(draft, catalog, facilities, emptyList())
    }.isSuccess

    FormSheet(
        stringResource(if (existing == null) R.string.lab_alias_sheet_add else R.string.lab_alias_sheet_edit),
        onDismiss,
        dismissible = !busy,
    ) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            OutlinedTextField(
                aliasText, { aliasText = it }, Modifier.fillMaxWidth().testTag("lab_alias_text"),
                label = { Text(stringResource(R.string.lab_alias_field_text)) }, singleLine = true,
            )
            OutlinedTextField(
                code, { code = it.uppercase() }, Modifier.fillMaxWidth().testTag("lab_alias_code"),
                label = { Text(stringResource(R.string.lab_alias_field_code)) }, singleLine = true,
            )
            OutlinedTextField(
                unit, { unit = it }, Modifier.fillMaxWidth().testTag("lab_alias_unit"),
                label = { Text(stringResource(R.string.lab_alias_field_unit)) }, singleLine = true,
            )
            DirectorySheetLabel(stringResource(R.string.lab_alias_scope))
            BadgeRow {
                ChoiceChip(
                    stringResource(R.string.lab_alias_all_facilities), facilityId == null, { facilityId = null },
                    Modifier.testTag("lab_alias_scope_all"),
                )
                facilities.forEach { facility ->
                    ChoiceChip(
                        facility.name, facilityId == facility.id, { facilityId = facility.id },
                        Modifier.testTag("lab_alias_scope_${facility.id}"),
                    )
                }
            }
        }
        PrimaryButton(
            stringResource(if (busy) R.string.lab_alias_saving else R.string.lab_alias_save),
            { if (!busy && valid) onSave(draft) },
            Modifier.fillMaxWidth().testTag("lab_alias_save"),
            enabled = valid && !busy,
            disabledReason = if (!valid && !busy) stringResource(R.string.lab_alias_save_hint) else null,
        )
        TextAction(stringResource(R.string.lab_alias_cancel), onDismiss, Modifier.fillMaxWidth().testTag("lab_alias_cancel"), enabled = !busy)
    }
}
