package com.familyhealth.app.platform

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.EventCaptureDateRules
import androidx.compose.ui.window.DialogProperties
import com.familyhealth.app.domain.logic.ImportBatch
import com.familyhealth.app.domain.logic.ImportBatchRules
import com.familyhealth.app.domain.logic.ImportBatchSettings
import com.familyhealth.app.domain.logic.ImportSummary
import com.familyhealth.app.domain.model.DatePrecision
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.Person
import com.familyhealth.app.ui.design.FormSheet
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.PersonChips
import com.familyhealth.app.ui.design.PersonChoice
import com.familyhealth.app.ui.design.PersonColors
import com.familyhealth.app.ui.design.PrimaryButton
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.TextAction
import com.familyhealth.app.ui.design.scaled

/** The bulk-import flow's dialogs for one [ImportSessionState]: copying, the batch sheet, progress, summary, failure. */
@Composable
fun ImportBatchHost(
    state: ImportSessionState,
    people: List<Person>,
    onSave: (ImportBatchSettings) -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    onResume: () -> Unit = {},
    onDiscard: () -> Unit = {},
    onRetry: () -> Unit = {},
) {
    when (state) {
        ImportSessionState.Idle -> Unit
        ImportSessionState.Staging -> AlertDialog(
            onDismissRequest = {},
            properties = BusyDialog,
            title = { Text(stringResource(R.string.import_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
                    Text(stringResource(R.string.import_staging))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            },
            confirmButton = {},
            modifier = Modifier.testTag("import_staging"),
        )
        is ImportSessionState.Choosing -> ImportBatchSheet(people, state.batch, state.personId, onSave, onCancel)
        is ImportSessionState.Resume -> AlertDialog(
            // Neither answer is implied by tapping away: the batch stays until the owner chooses.
            onDismissRequest = {},
            properties = BusyDialog,
            title = { Text(stringResource(R.string.import_resume_title)) },
            text = {
                val total = ImportBatchRules.importableCount(state.batch)
                Text(pluralStringResource(R.plurals.import_resume_message, total, total, state.batch.stagedFiles.size))
            },
            confirmButton = { TextButton(onResume, Modifier.testTag("import_resume_continue")) { Text(stringResource(R.string.import_resume_continue)) } },
            dismissButton = { TextButton(onDiscard, Modifier.testTag("import_resume_discard")) { Text(stringResource(R.string.import_resume_discard)) } },
            modifier = Modifier.testTag("import_resume"),
        )
        is ImportSessionState.Running -> AlertDialog(
            // Back and a tap outside do nothing while files are being imported.
            onDismissRequest = {},
            properties = BusyDialog,
            title = { Text(stringResource(R.string.import_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
                    Text(stringResource(R.string.import_running, minOf(state.finished + 1, state.total), state.total))
                    if (state.total > 0) LinearProgressIndicator(progress = { state.finished.toFloat() / state.total }, modifier = Modifier.fillMaxWidth())
                    else LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(R.string.import_running_note), style = HealthType.meta.scaled(), color = LocalHealthColors.current.t2)
                }
            },
            confirmButton = {},
            modifier = Modifier.testTag("import_running"),
        )
        is ImportSessionState.Done -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.import_summary_title)) },
            text = { Text(summaryText(state.summary, state.note), Modifier.testTag("import_summary_text")) },
            confirmButton = { TextButton(onDismiss, Modifier.testTag("import_summary_ok")) { Text(stringResource(R.string.import_ok)) } },
            dismissButton = if (state.retryable > 0) {
                { TextButton(onRetry, Modifier.testTag("import_retry")) { Text(stringResource(R.string.import_retry, state.retryable)) } }
            } else null,
            modifier = Modifier.testTag("import_summary"),
        )
        is ImportSessionState.Failed -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.import_title)) },
            text = { Text(state.message) },
            confirmButton = { TextButton(onDismiss, Modifier.testTag("import_failed_ok")) { Text(stringResource(R.string.import_ok)) } },
            modifier = Modifier.testTag("import_failed"),
        )
    }
}

/** Not dismissable by back or a tap outside. */
private val BusyDialog = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)

@Composable
private fun summaryText(summary: ImportSummary, note: String?): String = buildString {
    append(stringResource(R.string.import_summary, summary.imported, summary.duplicates, summary.unreadable))
    if (summary.anyFromDrive) append("\n\n").append(stringResource(R.string.import_summary_drive))
    if (note != null) append("\n\n").append(note)
}

/**
 * One sheet for the whole batch (spec 6.11): person, document type and date are all required and none is guessed; the date
 * starts empty so the owner picks at least a year. "Old record" starts on, since this is for history. Fields are
 * `rememberSaveable`, so rotation keeps them.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImportBatchSheet(
    people: List<Person>,
    batch: ImportBatch,
    initialPersonId: String?,
    onSave: (ImportBatchSettings) -> Unit,
    onCancel: () -> Unit,
) {
    var personId by rememberSaveable { mutableStateOf(initialPersonId?.takeIf { id -> people.any { it.id == id } }.orEmpty()) }
    var type by rememberSaveable { mutableStateOf<DocumentType?>(null) }
    var date by rememberSaveable { mutableStateOf("") }
    var approximate by rememberSaveable { mutableStateOf(false) }
    var precision by rememberSaveable { mutableStateOf(DatePrecision.DAY) }
    var backfill by rememberSaveable { mutableStateOf(true) }
    var extract by rememberSaveable { mutableStateOf(false) }
    val ready = batch.stagedFiles.size
    val rejected = batch.rejectedFiles.size
    val validDate = EventCaptureDateRules.isValidInput(date, approximate, precision, eventScoped = false)
    val dateLabel = stringResource(
        when {
            !approximate || precision == DatePrecision.DAY -> R.string.capture_date_day
            precision == DatePrecision.MONTH -> R.string.capture_date_month
            else -> R.string.capture_date_year
        },
    )
    val personColors = PersonColors.forPeople(people)
    val accent = LocalHealthColors.current.acc
    val disabledReason = when {
        ready == 0 -> stringResource(R.string.import_none_ready)
        personId.isBlank() -> stringResource(R.string.capture_need_person)
        type == null -> stringResource(R.string.import_need_type)
        !validDate -> stringResource(R.string.capture_need_date)
        else -> null
    }

    FormSheet(stringResource(R.string.import_title), onDismiss = onCancel) {
        CaptureBody {
            CaptureMeta(pluralStringResource(R.plurals.import_files_ready, ready, ready))
            if (rejected > 0) CaptureMeta(pluralStringResource(R.plurals.import_files_rejected, rejected, rejected))
            CaptureMeta(stringResource(R.string.import_copy_note))
            CaptureLabel(stringResource(R.string.capture_person))
            PersonChips(
                people = people.map { PersonChoice(it.id, it.name, personColors[it.id] ?: accent) },
                selectedId = personId,
                onSelect = { personId = it },
                modifier = Modifier.testTag("import_person_chips"),
            )
            CaptureLabel(stringResource(R.string.capture_document_type))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s), verticalArrangement = Arrangement.spacedBy(Space.s)) {
                DocumentType.entries.forEach { value ->
                    FilterChip(
                        selected = type == value,
                        onClick = { type = value },
                        label = { Text(stringResource(value.labelRes())) },
                        modifier = Modifier.testTag("import_type_${value.name.lowercase()}"),
                    )
                }
            }
            OutlinedTextField(
                date, { date = it },
                label = { Text(dateLabel) },
                isError = date.isNotBlank() && !validDate,
                modifier = Modifier.fillMaxWidth().testTag("import_document_date"),
                singleLine = true,
            )
            CaptureCheck(
                checked = approximate,
                label = stringResource(R.string.capture_approximate),
                onChecked = {
                    approximate = it
                    if (!it) precision = DatePrecision.DAY
                },
                modifier = Modifier.testTag("import_date_approximate"),
            )
            if (approximate) {
                CaptureMeta(EventCaptureDateRules.approximateHint)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s), verticalArrangement = Arrangement.spacedBy(Space.s)) {
                    DatePrecision.entries.forEach { option ->
                        FilterChip(
                            selected = precision == option,
                            onClick = { precision = option },
                            label = { Text(stringResource(option.labelRes())) },
                            modifier = Modifier.testTag("import_date_precision_${option.name.lowercase()}"),
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.m), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    Text(stringResource(R.string.capture_old_record), style = HealthType.body.scaled(), color = LocalHealthColors.current.t1)
                    CaptureMeta(stringResource(R.string.capture_old_record_meta))
                }
                Switch(backfill, { backfill = it }, modifier = Modifier.testTag("import_old_record"))
            }
            CaptureCheck(
                checked = extract,
                label = stringResource(R.string.capture_read_with_gemini),
                onChecked = { extract = it },
                modifier = Modifier.testTag("import_extract"),
            )
        }
        PrimaryButton(
            pluralStringResource(R.plurals.import_save, ready, ready),
            {
                // The raw entry goes through as capture does; the repository normalizes it per file (month/year placeholders).
                onSave(
                    ImportBatchSettings(
                        personId = personId,
                        type = checkNotNull(type),
                        documentDate = date.trim(),
                        documentDateApproximate = approximate,
                        datePrecision = precision,
                        isBackfill = backfill,
                        readWithAi = extract,
                    ),
                )
            },
            Modifier.testTag("import_save"),
            enabled = disabledReason == null,
            disabledReason = disabledReason,
        )
        TextAction(stringResource(R.string.import_cancel), onCancel, Modifier.testTag("import_cancel"))
    }
}
