package com.familyhealth.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Medication
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.MedicineCatalogRules
import com.familyhealth.app.domain.model.MedicineCatalogEntry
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

/** The "Your medicine catalog additions" section: what the household added from Review, one card each, with Remove. */
internal fun LazyListScope.medicineCatalogItems(
    entries: List<MedicineCatalogEntry>,
    onRemove: (String) -> Unit,
) {
    item(key = "medicine-catalog-header") { SectionHeader(stringResource(R.string.medicine_catalog_header)) }
    item(key = "medicine-catalog-note") {
        Text(stringResource(R.string.medicine_catalog_note), style = HealthType.meta.scaled(), color = LocalHealthColors.current.t3)
    }
    if (entries.isEmpty()) {
        item(key = "medicine-catalog-empty") { EmptyState(Icons.Outlined.Medication, stringResource(R.string.medicine_catalog_empty)) }
    } else {
        items(entries, key = { "medicine-catalog-${it.id}" }) { entry ->
            HealthCard(Modifier.testTag("medicine_catalog_row_${entry.id}")) {
                ListRow(
                    title = entry.brand,
                    metaLines = listOf(stringResource(R.string.medicine_catalog_meta_salt, entry.salt)),
                )
                BadgeRow {
                    DestructiveAction(
                        stringResource(R.string.medicine_catalog_remove),
                        { onRemove(entry.id) },
                        Modifier.testTag("medicine_catalog_remove_${entry.id}"),
                    )
                }
            }
        }
    }
}

/**
 * Add a medicine to the household's catalog from a Review row: brand and salt, prefilled from the row. Save stays off, with the
 * reason shown, until [MedicineCatalogRules] accepts both. Saving adds a suggestion for later rows; it never changes the row it was opened from.
 */
@Composable
internal fun MedicineCatalogAddSheet(
    initialBrand: String,
    initialSalt: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (brand: String, salt: String) -> Unit,
) {
    var brand by rememberSaveable { mutableStateOf(initialBrand) }
    var salt by rememberSaveable { mutableStateOf(initialSalt) }
    val problem = MedicineCatalogRules.problem(brand, salt)
    val valid = problem == null
    FormSheet(stringResource(R.string.medicine_catalog_sheet_title), onDismiss, dismissible = !busy) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            Text(stringResource(R.string.medicine_catalog_sheet_note), style = HealthType.meta.scaled(), color = LocalHealthColors.current.t3)
            OutlinedTextField(
                brand, { brand = it }, Modifier.fillMaxWidth().testTag("medicine_catalog_sheet_brand"),
                label = { Text(stringResource(R.string.medicine_catalog_field_brand)) }, singleLine = true,
            )
            OutlinedTextField(
                salt, { salt = it }, Modifier.fillMaxWidth().testTag("medicine_catalog_sheet_salt"),
                label = { Text(stringResource(R.string.medicine_catalog_field_salt)) }, singleLine = true,
            )
        }
        PrimaryButton(
            stringResource(if (busy) R.string.medicine_catalog_saving else R.string.medicine_catalog_save),
            { if (!busy && valid) onSave(brand, salt) },
            Modifier.fillMaxWidth().testTag("medicine_catalog_sheet_save"),
            enabled = valid && !busy,
            disabledReason = if (!valid && !busy) problem else null,
        )
        TextAction(stringResource(R.string.medicine_catalog_cancel), onDismiss, Modifier.fillMaxWidth().testTag("medicine_catalog_sheet_cancel"), enabled = !busy)
    }
}
