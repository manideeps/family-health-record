package com.familyhealth.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Done
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.DocumentMetadataRules
import com.familyhealth.app.domain.logic.EventCaptureDateRules
import com.familyhealth.app.domain.model.DatePrecision
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.model.HealthEvent
import com.familyhealth.app.domain.repository.DocumentMetadataUpdate
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.ui.design.BadgeRow
import com.familyhealth.app.ui.design.FormSheet
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.PrimaryButton
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.TextAction
import com.familyhealth.app.ui.design.scaled
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** A single-choice chip: the selected one gains a check and an accent edge, not only a tint (VIS-11). */
@Composable
internal fun ChoiceChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalHealthColors.current
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, style = HealthType.button.scaled()) },
        modifier = modifier.heightIn(min = 48.dp),
        leadingIcon = if (selected) {
            { Icon(Icons.Outlined.Done, contentDescription = null, modifier = Modifier.size(18.dp)) }
        } else null,
        colors = FilterChipDefaults.filterChipColors(
            labelColor = colors.t1,
            selectedContainerColor = colors.accSoft,
            selectedLabelColor = colors.t1,
            selectedLeadingIconColor = colors.t1,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true, selected = selected, borderColor = colors.field, selectedBorderColor = colors.acc,
        ),
    )
}

/**
 * Edit a document's title, type, date, tags and event link in a sheet (DESIGN-V3 slice 5). Every field is in
 * `rememberSaveable`, so a half-typed edit survives rotation and process death. Only [busy] is plain `remember`: a save
 * in flight is cancelled with the activity, and the sheet reopens ready to retry. While busy the sheet cannot be
 * dismissed and the Save button is off, so one tap saves once.
 */
@Composable
internal fun DocumentMetadataEditorDialog(
    document: HealthDocument,
    events: List<HealthEvent>,
    repository: HealthRepository,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    var busy by remember { mutableStateOf(false) }
    var title by rememberSaveable(document.id) { mutableStateOf(document.title) }
    var typeName by rememberSaveable(document.id) { mutableStateOf(document.type.name) }
    var date by rememberSaveable(document.id) { mutableStateOf(document.documentDate) }
    var approximate by rememberSaveable(document.id) { mutableStateOf(document.documentDateApproximate) }
    var precisionName by rememberSaveable(document.id) { mutableStateOf(document.datePrecision.name) }
    var tags by rememberSaveable(document.id) { mutableStateOf(document.tags.joinToString(", ")) }
    var episodeId by rememberSaveable(document.id) { mutableStateOf(document.episodeId.orEmpty()) }
    var error by rememberSaveable(document.id) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val colors = LocalHealthColors.current
    val type = DocumentType.valueOf(typeName)
    val precision = DatePrecision.valueOf(precisionName)
    val draftUpdate = DocumentMetadataUpdate(
        title = title,
        type = type,
        documentDate = date,
        documentDateApproximate = approximate,
        datePrecision = precision,
        tags = DocumentMetadataRules.normalizeTags(listOf(tags)),
        episodeId = episodeId.ifBlank { null },
    )
    val valid = DocumentMetadataRules.isValidInput(draftUpdate)
    val dateLabel = stringResource(
        when {
            !approximate || precision == DatePrecision.DAY -> R.string.doc_edit_date_day
            precision == DatePrecision.MONTH -> R.string.doc_edit_date_month
            else -> R.string.doc_edit_date_year
        },
    )
    val failureText = stringResource(R.string.doc_edit_error)
    val eventCandidates = events.filter { it.personId == document.personId && it.audit.deletedAt == null }
    FormSheet(stringResource(R.string.doc_edit_title), onDismiss, dismissible = !busy) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            Text(DocumentMetadataRules.editHint, style = HealthType.body.scaled(), color = colors.t2)
            OutlinedTextField(
                title, { title = it }, Modifier.fillMaxWidth().testTag("document_metadata_title"),
                label = { Text(stringResource(R.string.doc_edit_field_title)) }, singleLine = true,
            )
            SheetLabel(stringResource(R.string.doc_edit_type))
            BadgeRow {
                DocumentType.entries.forEach { value ->
                    ChoiceChip(
                        value.label(), type == value, { typeName = value.name },
                        Modifier.testTag("document_metadata_type_${value.name.lowercase()}"),
                    )
                }
            }
            OutlinedTextField(
                date, { date = it }, Modifier.fillMaxWidth().testTag("document_metadata_date"),
                label = { Text(dateLabel) }, isError = !valid, singleLine = true,
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(approximate, {
                    approximate = it
                    if (!it) precisionName = DatePrecision.DAY.name
                }, modifier = Modifier.testTag("document_metadata_approximate"))
                Text(stringResource(R.string.doc_edit_approximate), Modifier.weight(1f), style = HealthType.body.scaled(), color = colors.t1)
            }
            if (approximate) {
                Text(EventCaptureDateRules.approximateHint, style = HealthType.meta.scaled(), color = colors.t2)
                BadgeRow {
                    DatePrecision.entries.forEach { option ->
                        ChoiceChip(
                            option.label(), precision == option, { precisionName = option.name },
                            Modifier.testTag("document_metadata_precision_${option.name.lowercase()}"),
                        )
                    }
                }
            }
            OutlinedTextField(
                tags, { tags = it }, Modifier.fillMaxWidth().testTag("document_metadata_tags"),
                label = { Text(stringResource(R.string.doc_edit_tags)) }, singleLine = true,
            )
            if (eventCandidates.isNotEmpty()) {
                SheetLabel(stringResource(R.string.doc_edit_event))
                BadgeRow {
                    ChoiceChip(stringResource(R.string.doc_edit_no_event), episodeId.isBlank(), { episodeId = "" })
                    eventCandidates.forEach { event ->
                        ChoiceChip(
                            stringResource(R.string.doc_edit_event_option, event.title, formatDate(event.startDate)),
                            episodeId == event.id,
                            { episodeId = event.id },
                        )
                    }
                }
            }
        }
        // Outside the scrolling fields, so the reason is on screen next to the button however the sheet is scrolled.
        error?.let { Text(it, Modifier.testTag("document_metadata_error"), style = HealthType.meta.scaled(), color = colors.crit) }
        PrimaryButton(
            stringResource(if (busy) R.string.doc_edit_saving else R.string.doc_edit_save),
            {
                if (!busy) {
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            repository.updateDocumentMetadata(document.id, draftUpdate)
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
            Modifier.fillMaxWidth().testTag("document_metadata_save"),
            enabled = !busy && title.isNotBlank() && valid,
        )
        TextAction(stringResource(R.string.doc_edit_cancel), onDismiss, Modifier.fillMaxWidth().testTag("document_metadata_cancel"), enabled = !busy)
    }
}

@Composable
private fun SheetLabel(text: String) = Text(text, style = HealthType.rowTitle.scaled(), color = LocalHealthColors.current.t1)
