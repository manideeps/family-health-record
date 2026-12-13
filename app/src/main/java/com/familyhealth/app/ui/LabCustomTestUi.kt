package com.familyhealth.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Biotech
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.LabCustomTestRules
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.LabCustomTest
import com.familyhealth.app.domain.model.LabTest
import com.familyhealth.app.domain.model.LabValueType
import com.familyhealth.app.ui.design.BadgeRow
import com.familyhealth.app.ui.design.DestructiveAction
import com.familyhealth.app.ui.design.EmptyState
import com.familyhealth.app.ui.design.FormSheet
import com.familyhealth.app.ui.design.HealthCard
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.ListRow
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.PrimaryButton
import com.familyhealth.app.ui.design.SectionHeader
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.TextAction
import com.familyhealth.app.ui.design.scaled

/** The built-in part of a catalog that also holds the household's own tests: what a new code and name must not collide with. */
internal fun builtInCatalog(catalog: List<LabTest>, custom: List<LabCustomTest>): List<LabTest> =
    catalog.filter { test -> custom.none { it.code == test.code } }

/** The "Your own lab tests" section of the lab alias screen: an add button and one card per test. */
internal fun LazyListScope.labCustomTestItems(
    tests: List<LabCustomTest>,
    panels: List<LabTest>,
    onAdd: () -> Unit,
    onEdit: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    item(key = "custom-header") { SectionHeader(stringResource(R.string.lab_custom_header)) }
    item(key = "custom-note") { Text(stringResource(R.string.lab_custom_note), style = HealthType.meta.scaled(), color = LocalHealthColors.current.t3) }
    item(key = "custom-add") {
        PrimaryButton(stringResource(R.string.lab_custom_add_button), onAdd, Modifier.testTag("lab_custom_add"))
    }
    if (tests.isEmpty()) {
        item(key = "custom-empty") { EmptyState(Icons.Outlined.Biotech, stringResource(R.string.lab_custom_empty)) }
    } else {
        items(tests, key = { "custom-${it.code}" }) { test ->
            val panelName = test.panelCode?.let { code -> panels.firstOrNull { it.code.equals(code, ignoreCase = true) }?.displayName }
            HealthCard(Modifier.testTag("lab_custom_row_${test.code}")) {
                ListRow(
                    title = test.displayName,
                    metaLines = listOf(
                        stringResource(R.string.lab_custom_meta_code, test.code),
                        if (test.valueType == LabValueType.TEXT) stringResource(R.string.lab_custom_meta_text)
                        else test.canonicalUnit?.let { stringResource(R.string.lab_custom_meta_unit, it) }.orEmpty(),
                        panelName?.let { stringResource(R.string.lab_custom_meta_panel, it) }.orEmpty(),
                    ),
                )
                BadgeRow {
                    TextAction(stringResource(R.string.lab_custom_edit), { onEdit(test.code) }, Modifier.testTag("lab_custom_edit_${test.code}"))
                    DestructiveAction(stringResource(R.string.lab_custom_remove), { onRemove(test.code) }, Modifier.testTag("lab_custom_remove_${test.code}"))
                }
            }
        }
    }
}

/**
 * Add or edit one of the household's own lab tests in a sheet. [builtIn] is the bundled catalog (its codes and names are
 * reserved) and [existing] the household's live tests; Save stays off, with the reason shown, until [LabCustomTestRules]
 * accepts the draft. Typed values survive rotation. The code of a saved test is fixed: it is the test's identity on every phone.
 */
@Composable
internal fun LabCustomTestEditSheet(
    existing: LabCustomTest?,
    builtIn: List<LabTest>,
    customTests: List<LabCustomTest>,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (LabCustomTest) -> Unit,
) {
    var code by rememberSaveable(existing?.code) { mutableStateOf(existing?.code.orEmpty()) }
    var name by rememberSaveable(existing?.code) { mutableStateOf(existing?.displayName.orEmpty()) }
    var unit by rememberSaveable(existing?.code) { mutableStateOf(existing?.canonicalUnit.orEmpty()) }
    var numeric by rememberSaveable(existing?.code) { mutableStateOf(existing?.valueType != LabValueType.TEXT) }
    var panelCode by rememberSaveable(existing?.code) { mutableStateOf<String?>(existing?.panelCode) }
    val draft = remember(code, name, unit, numeric, panelCode, existing?.code) {
        LabCustomTest(
            code = code,
            displayName = name,
            canonicalUnit = unit.ifBlank { null },
            valueType = if (numeric) LabValueType.NUMBER else LabValueType.TEXT,
            panelCode = panelCode,
            audit = existing?.audit ?: AuditStamp(0, 0, "local", "Household"),
        )
    }
    val problem = runCatching {
        LabCustomTestRules.preparedForUpsert(draft, builtIn, customTests, isNew = existing == null)
    }.exceptionOrNull()?.message
    val valid = problem == null

    FormSheet(
        stringResource(if (existing == null) R.string.lab_custom_sheet_add else R.string.lab_custom_sheet_edit),
        onDismiss,
        dismissible = !busy,
    ) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            OutlinedTextField(
                code, { code = it.uppercase() }, Modifier.fillMaxWidth().testTag("lab_custom_code"),
                label = { Text(stringResource(R.string.lab_custom_field_code)) }, singleLine = true, enabled = existing == null,
            )
            OutlinedTextField(
                name, { name = it }, Modifier.fillMaxWidth().testTag("lab_custom_name"),
                label = { Text(stringResource(R.string.lab_custom_field_name)) }, singleLine = true,
            )
            DirectorySheetLabel(stringResource(R.string.lab_custom_kind))
            BadgeRow {
                ChoiceChip(stringResource(R.string.lab_custom_kind_number), numeric, { numeric = true }, Modifier.testTag("lab_custom_kind_number"))
                ChoiceChip(stringResource(R.string.lab_custom_kind_text), !numeric, { numeric = false }, Modifier.testTag("lab_custom_kind_text"))
            }
            if (numeric) {
                OutlinedTextField(
                    unit, { unit = it }, Modifier.fillMaxWidth().testTag("lab_custom_unit"),
                    label = { Text(stringResource(R.string.lab_custom_field_unit)) }, singleLine = true,
                )
            }
            val panels = builtIn.filter { it.isPanel }
            if (panels.isNotEmpty()) {
                DirectorySheetLabel(stringResource(R.string.lab_custom_panel))
                BadgeRow {
                    ChoiceChip(stringResource(R.string.lab_custom_panel_none), panelCode == null, { panelCode = null }, Modifier.testTag("lab_custom_panel_none"))
                    panels.forEach { panel ->
                        ChoiceChip(panel.displayName, panelCode == panel.code, { panelCode = panel.code }, Modifier.testTag("lab_custom_panel_${panel.code}"))
                    }
                }
            }
        }
        PrimaryButton(
            stringResource(if (busy) R.string.lab_custom_saving else R.string.lab_custom_save),
            { if (!busy && valid) onSave(draft) },
            Modifier.fillMaxWidth().testTag("lab_custom_save"),
            enabled = valid && !busy,
            disabledReason = if (!valid && !busy) problem else null,
        )
        TextAction(stringResource(R.string.lab_custom_cancel), onDismiss, Modifier.fillMaxWidth().testTag("lab_custom_cancel"), enabled = !busy)
    }
}
