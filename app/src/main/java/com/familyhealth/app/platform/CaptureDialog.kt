package com.familyhealth.app.platform

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.EventCaptureDateRules
import com.familyhealth.app.domain.model.CaptureMode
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
import com.familyhealth.app.ui.design.SecondaryButton
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.TextAction
import com.familyhealth.app.ui.design.scaled
import java.time.LocalDate

/**
 * The capture sheet (DESIGN-V3 slice 5). Before a file is staged the one main action is "Scan pages"; after staging it
 * is "Save record". Every field is `rememberSaveable`, so a half-filled sheet survives rotation. While [busy] the sheet
 * refuses to hide. The fields scroll above the progress bar and the buttons, which stay in view.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CaptureDialog(
    people: List<Person>, mode: CaptureMode, pending: PendingCapture?, busy: Boolean,
    onScan: () -> Unit, onPick: () -> Unit,
    onSave: (String, DocumentType, String, String, Boolean, Boolean, Boolean, DatePrecision) -> Unit,
    onDismiss: () -> Unit,
    eventTitle: String? = null,
    eventStartDate: String? = null,
) {
    val eventScoped = mode.episodeId != null
    var personId by rememberSaveable { mutableStateOf(mode.personId ?: people.firstOrNull()?.id.orEmpty()) }
    var type by rememberSaveable { mutableStateOf(DocumentType.LAB_REPORT) }
    var date by rememberSaveable(mode.episodeId, eventStartDate) {
        mutableStateOf(eventStartDate?.takeIf { it.isNotBlank() } ?: LocalDate.now().toString())
    }
    var title by rememberSaveable(pending?.id) { mutableStateOf(pending?.name.orEmpty()) }
    var backfill by rememberSaveable { mutableStateOf(mode.isBackfill) }
    var extract by rememberSaveable { mutableStateOf(false) }
    var approximate by rememberSaveable(mode.episodeId) { mutableStateOf(false) }
    var precision by rememberSaveable(mode.episodeId) { mutableStateOf(DatePrecision.DAY) }
    val validDate = EventCaptureDateRules.isValidInput(date, approximate, precision, eventScoped)
    val dateLabel = stringResource(
        when {
            !approximate || precision == DatePrecision.DAY -> R.string.capture_date_day
            precision == DatePrecision.MONTH -> R.string.capture_date_month
            else -> R.string.capture_date_year
        },
    )
    // An event-scoped capture belongs to the event's person, so the other people are not offered.
    val choosable = if (mode.episodeId != null) people.filter { it.id == mode.personId } else people
    val personColors = PersonColors.forPeople(people)
    val accent = LocalHealthColors.current.acc
    val canSave = !busy && personId.isNotBlank() && title.isNotBlank() && validDate
    val disabledReason = when {
        busy -> null
        personId.isBlank() -> stringResource(R.string.capture_need_person)
        title.isBlank() -> stringResource(R.string.capture_need_title)
        !validDate -> stringResource(R.string.capture_need_date)
        else -> null
    }

    FormSheet(
        stringResource(if (pending == null) R.string.capture_title_start else R.string.capture_title_save),
        onDismiss = { if (!busy) onDismiss() },
        dismissible = !busy,
    ) {
        CaptureBody {
            CaptureMeta(stringResource(R.string.capture_saved_locally))
            if (pending != null) {
                Text(stringResource(R.string.capture_staged, pending.name), style = HealthType.rowTitle.scaled(), color = LocalHealthColors.current.acc)
            }
            if (choosable.isNotEmpty()) {
                CaptureLabel(stringResource(R.string.capture_person))
                PersonChips(
                    people = choosable.map { PersonChoice(it.id, it.name, personColors[it.id] ?: accent) },
                    selectedId = personId,
                    onSelect = { personId = it },
                    modifier = Modifier.testTag("capture_person_chips"),
                )
            }
            if (eventScoped) {
                Text(
                    stringResource(R.string.capture_adding_to, eventTitle ?: stringResource(R.string.capture_default_event)),
                    style = HealthType.meta.scaled(), color = LocalHealthColors.current.acc,
                )
            }
            CaptureLabel(stringResource(R.string.capture_document_type))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s), verticalArrangement = Arrangement.spacedBy(Space.s)) {
                DocumentType.entries.forEach { value ->
                    FilterChip(
                        selected = type == value,
                        onClick = { type = value },
                        label = { Text(stringResource(value.labelRes())) },
                        modifier = Modifier.testTag("capture_type_${value.name.lowercase()}"),
                    )
                }
            }
            OutlinedTextField(
                title, { title = it },
                label = { Text(stringResource(R.string.capture_field_title)) },
                modifier = Modifier.fillMaxWidth().testTag("capture_title"),
                singleLine = true,
            )
            OutlinedTextField(
                date, { date = it },
                label = { Text(dateLabel) },
                isError = !validDate,
                modifier = Modifier.fillMaxWidth().testTag("capture_document_date"),
                singleLine = true,
            )
            CaptureCheck(
                checked = approximate,
                label = stringResource(R.string.capture_approximate),
                onChecked = {
                    approximate = it
                    if (!it) precision = DatePrecision.DAY
                },
                modifier = Modifier.testTag("capture_date_approximate"),
            )
            if (approximate) {
                CaptureMeta(EventCaptureDateRules.approximateHint)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s), verticalArrangement = Arrangement.spacedBy(Space.s)) {
                    DatePrecision.entries.forEach { option ->
                        FilterChip(
                            selected = precision == option,
                            onClick = { precision = option },
                            label = { Text(stringResource(option.labelRes())) },
                            modifier = Modifier.testTag("capture_date_precision_${option.name.lowercase()}"),
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.m), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    Text(stringResource(R.string.capture_old_record), style = HealthType.body.scaled(), color = LocalHealthColors.current.t1)
                    CaptureMeta(stringResource(R.string.capture_old_record_meta))
                }
                Switch(backfill, { backfill = it }, modifier = Modifier.testTag("capture_old_record"))
            }
            if (pending != null) {
                CaptureCheck(
                    checked = extract,
                    label = stringResource(R.string.capture_read_with_gemini),
                    onChecked = { extract = it },
                    modifier = Modifier.testTag("capture_extract"),
                )
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (pending == null) {
            PrimaryButton(stringResource(R.string.capture_scan), onScan, Modifier.testTag("capture_scan"), enabled = !busy)
            SecondaryButton(stringResource(R.string.capture_choose_file), onPick, Modifier.fillMaxWidth().testTag("capture_pick"), enabled = !busy)
            TextAction(stringResource(R.string.capture_cancel), onDismiss, Modifier.testTag("capture_cancel"), enabled = !busy)
        } else {
            PrimaryButton(
                stringResource(if (busy) R.string.capture_saving else R.string.capture_save),
                { onSave(personId, type, date, title, backfill, extract, approximate, precision) },
                Modifier.testTag("capture_save"),
                enabled = canSave,
                disabledReason = disabledReason,
            )
            TextAction(stringResource(R.string.capture_finish_later), onDismiss, Modifier.testTag("capture_finish_later"), enabled = !busy)
        }
    }
}

internal fun DocumentType.labelRes(): Int = when (this) {
    DocumentType.PRESCRIPTION -> R.string.capture_type_prescription
    DocumentType.LAB_REPORT -> R.string.capture_type_lab_report
    DocumentType.VISIT_SHEET -> R.string.capture_type_visit_sheet
    DocumentType.GROWTH_SHEET -> R.string.capture_type_growth_sheet
    DocumentType.VACCINE_CARD -> R.string.capture_type_vaccine_card
    DocumentType.IMAGING_REPORT -> R.string.capture_type_imaging_report
    DocumentType.DISCHARGE_SUMMARY -> R.string.capture_type_discharge_summary
    DocumentType.BILL -> R.string.capture_type_bill
    DocumentType.OTHER -> R.string.capture_type_other
}

internal fun DatePrecision.labelRes(): Int = when (this) {
    DatePrecision.DAY -> R.string.capture_precision_day
    DatePrecision.MONTH -> R.string.capture_precision_month
    DatePrecision.YEAR -> R.string.capture_precision_year
}

/** The fields scroll when the sheet is taller than the screen; the progress bar and buttons below stay in view. */
@Composable
internal fun ColumnScope.CaptureBody(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(Space.m),
    content = content,
)

@Composable
internal fun CaptureMeta(text: String) = Text(text, style = HealthType.meta.scaled(), color = LocalHealthColors.current.t2)

@Composable
internal fun CaptureLabel(text: String) = Text(text, style = HealthType.rowTitle.scaled(), color = LocalHealthColors.current.t1)

/** A checkbox with a label that wraps beside it. */
@Composable
internal fun CaptureCheck(checked: Boolean, label: String, onChecked: (Boolean) -> Unit, modifier: Modifier = Modifier) =
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onChecked, modifier)
        Text(label, Modifier.weight(1f), style = HealthType.body.scaled(), color = LocalHealthColors.current.t1)
    }
