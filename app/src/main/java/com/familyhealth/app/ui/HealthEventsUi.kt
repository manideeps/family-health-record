package com.familyhealth.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.EventNote
import androidx.compose.material.icons.outlined.LocalHospital
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.EventTimeline
import com.familyhealth.app.domain.logic.EventTimelineEntry
import com.familyhealth.app.domain.logic.EventTimelineKind
import com.familyhealth.app.domain.logic.HealthEventArchiveRules
import com.familyhealth.app.domain.logic.HealthEventArchiveSummary
import com.familyhealth.app.domain.logic.HealthEventFollowUpRules
import com.familyhealth.app.domain.logic.HealthEventRelationRules
import com.familyhealth.app.domain.model.Appointment
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.Bill
import com.familyhealth.app.domain.model.CaptureMode
import com.familyhealth.app.domain.model.DocumentStatus
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.model.HealthEvent
import com.familyhealth.app.domain.model.HealthEventType
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.Person
import com.familyhealth.app.domain.model.Visit
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.ui.design.BadgeRow
import com.familyhealth.app.ui.design.DestructiveAction
import com.familyhealth.app.ui.design.EmptyState
import com.familyhealth.app.ui.design.FormSheet
import com.familyhealth.app.ui.design.Formatters
import com.familyhealth.app.ui.design.HealthCard
import com.familyhealth.app.ui.design.HealthTopBar
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.IconWell
import com.familyhealth.app.ui.design.ListRow
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.MetaLines
import com.familyhealth.app.ui.design.PersonColors
import com.familyhealth.app.ui.design.PersonName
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
import kotlinx.coroutines.launch

private const val EDIT_NEW = "new"

@Composable
internal fun HealthEventsScreen(
    state: HealthState,
    repository: HealthRepository,
    onBack: () -> Unit,
    onCapture: (CaptureMode) -> Unit,
    onOpenDocument: (HealthDocument) -> Unit,
    onExport: (HealthEvent) -> Unit,
    onExportClaimPdf: (HealthEvent) -> Unit,
) {
    val colors = LocalHealthColors.current
    // Which event is open and which one is being edited are saveable ids, so a rotation keeps both.
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingToken by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = state.events.firstOrNull { it.id == selectedId }
    val personColors = PersonColors.forPeople(state.people)
    val marker = state.demoLabel.takeIf { state.isDemoDataVisible }
    if (selected != null) {
        HealthEventDetail(
            selected, state, repository, { selectedId = null }, { editingToken = it.id }, { selectedId = it.id },
            onCapture, onOpenDocument, onExport, onExportClaimPdf,
        )
    } else {
        Column(Modifier.fillMaxSize()) {
            HealthTopBar(title = stringResource(R.string.events_title), onBack = onBack, marker = marker)
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = Space.l, end = Space.l, bottom = Space.xxxl),
                verticalArrangement = Arrangement.spacedBy(Space.m),
            ) {
                state.selectedPerson?.let { person ->
                    item(key = "person") { PersonName(person.name, personColors[person.id] ?: colors.acc) }
                }
                item(key = "subtitle") { Text(stringResource(R.string.events_subtitle), style = HealthType.meta.scaled(), color = colors.t2) }
                item(key = "add") {
                    PrimaryButton(stringResource(R.string.events_add), { editingToken = EDIT_NEW }, Modifier.fillMaxWidth().testTag("events_add"))
                }
                val events = state.events.filter { state.selectedPersonId == null || it.personId == state.selectedPersonId }.sortedByDescending { it.startDate }
                if (events.isEmpty()) item(key = "empty") { EmptyState(Icons.Outlined.LocalHospital, stringResource(R.string.events_empty)) }
                items(events, key = { it.id }) { event ->
                    val count = state.documents.count { it.episodeId == event.id } + state.visits.count { it.episodeId == event.id } + state.bills.count { it.episodeId == event.id }
                    HealthCard(Modifier.testTag("events_list").clickable(role = Role.Button) { selectedId = event.id }) {
                        ListRow(
                            title = event.title,
                            metaLines = listOfNotNull(
                                eventTypeName(event.type),
                                eventRange(event.startDate, event.endDate),
                                event.hospitalName.takeIf(String::isNotBlank),
                            ),
                            badge = { StatusBadge(StatusRole.Info, pluralStringResource(R.plurals.events_records, count, count), icon = Icons.Outlined.Description) },
                            trailing = { Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = colors.t3) },
                        )
                    }
                }
            }
        }
    }
    val token = editingToken
    if (token != null) {
        val existing = if (token == EDIT_NEW) null else state.events.firstOrNull { it.id == token }
        if (token == EDIT_NEW || existing != null) {
            HealthEventEditorSheet(
                existing = existing,
                initialPersonId = state.selectedPersonId,
                people = state.people,
                events = state.events,
                repository = repository,
                onDismiss = { editingToken = null },
                onSaved = { saved -> editingToken = null; selectedId = saved.id },
            )
        }
    }
}

@Composable
private fun HealthEventDetail(
    event: HealthEvent,
    state: HealthState,
    repository: HealthRepository,
    onBack: () -> Unit,
    onEdit: (HealthEvent) -> Unit,
    onOpenRelated: (HealthEvent) -> Unit,
    onCapture: (CaptureMode) -> Unit,
    onOpenDocument: (HealthDocument) -> Unit,
    onExport: (HealthEvent) -> Unit,
    onExportClaimPdf: (HealthEvent) -> Unit,
) {
    val colors = LocalHealthColors.current
    val resources = androidx.compose.ui.platform.LocalContext.current.resources
    var attachingDocuments by rememberSaveable(event.id) { mutableStateOf(false) }
    var linkingOtherRecords by rememberSaveable(event.id) { mutableStateOf(false) }
    var showArchiveDialog by rememberSaveable(event.id) { mutableStateOf(false) }
    var showHistory by rememberSaveable(event.id) { mutableStateOf(false) }
    var linkingFollowUpId by rememberSaveable(event.id) { mutableStateOf<String?>(null) }
    var creatingFollowUpId by rememberSaveable(event.id) { mutableStateOf<String?>(null) }
    var historical by rememberSaveable(event.id) { mutableStateOf(event.endDate != null || event.startDate < isoDate()) }
    var linkError by remember(event.id) { mutableStateOf<String?>(null) }
    var archiving by remember(event.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val personColors = PersonColors.forPeople(state.people)
    val related = state.events.firstOrNull { it.id == event.relatedEventId }
    val inverseRelated = state.events.filter { it.relatedEventId == event.id }
    val eventVisits = HealthEventFollowUpRules.eventVisits(state, event.id)
    val owner = state.people.firstOrNull { it.id == event.personId }

    Column(Modifier.fillMaxSize()) {
        HealthTopBar(title = event.title, onBack = onBack, marker = state.demoLabel.takeIf { state.isDemoDataVisible })
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Space.l, end = Space.l, bottom = Space.xxxl),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            item(key = "detail") {
                HealthCard(Modifier.testTag("event_detail")) {
                    owner?.let { PersonName(it.name, personColors[it.id] ?: colors.acc) }
                    MetaLines(
                        listOfNotNull(
                            eventTypeName(event.type),
                            eventRange(event.startDate, event.endDate),
                            if (event.dateApproximate) stringResource(R.string.events_meta_approximate) else null,
                            event.hospitalName.takeIf(String::isNotBlank)?.let { stringResource(R.string.events_meta_hospital, it) },
                            event.doctorName.takeIf(String::isNotBlank)?.let { stringResource(R.string.events_meta_doctor, it) },
                            event.notes.takeIf(String::isNotBlank),
                        ),
                    )
                    linkError?.let { SheetErrorLine(it) }
                    CheckRow(stringResource(R.string.events_historical), historical, { historical = it })
                    PrimaryButton(
                        stringResource(R.string.events_capture),
                        { onCapture(CaptureMode(event.personId, historical, event.id)) },
                        Modifier.fillMaxWidth().testTag("event_capture"),
                    )
                    BadgeRow {
                        SecondaryButton(stringResource(R.string.events_edit), { onEdit(event) }, Modifier.testTag("event_edit"))
                        SecondaryButton(stringResource(R.string.events_claim_pdf), { onExportClaimPdf(event) })
                        TextAction(stringResource(R.string.events_share_zip), { onExport(event) })
                        TextAction(stringResource(R.string.events_history), { showHistory = true }, Modifier.testTag("audit_history_open"))
                    }
                    DestructiveAction(
                        stringResource(R.string.events_archive), { showArchiveDialog = true },
                        Modifier.testTag("event_archive"), icon = Icons.Outlined.Archive,
                    )
                }
            }
            item(key = "timeline_header") {
                Column {
                    SectionHeader(stringResource(R.string.events_section_timeline))
                    BadgeRow {
                        TextAction(stringResource(R.string.events_attach), { attachingDocuments = true }, Modifier.testTag("event_attach"))
                        TextAction(stringResource(R.string.events_visits_bills), { linkingOtherRecords = true }, Modifier.testTag("event_visits_bills"))
                    }
                }
            }
            val timeline = EventTimeline.build(state, event.id)
            if (timeline.isEmpty()) {
                item(key = "timeline_empty") { EmptyState(Icons.Outlined.EventNote, stringResource(R.string.events_no_records)) }
            }
            items(timeline, key = { "${it.kind}:${it.id}" }) { entry ->
                EventTimelineRow(
                    entry = entry,
                    onOpenDocument = onOpenDocument,
                    onRemoveDocument = { documentId ->
                        scope.launch {
                            runCatching { repository.linkDocumentToEvent(documentId, null) }
                                .onFailure { linkError = it.message ?: resources.getString(R.string.events_error_remove_record) }
                        }
                    },
                    onRemoveVisit = { visitId ->
                        scope.launch {
                            runCatching { repository.linkVisitToEvent(visitId, null) }
                                .onFailure { linkError = it.message ?: resources.getString(R.string.events_error_remove_visit) }
                        }
                    },
                    onRemoveBill = { billId ->
                        scope.launch {
                            runCatching { repository.linkBillToEvent(billId, null) }
                                .onFailure { linkError = it.message ?: resources.getString(R.string.events_error_remove_bill) }
                        }
                    },
                )
            }
            related?.let { relatedEvent ->
                item(key = "related") {
                    RelatedEventCard(stringResource(R.string.events_related), event, relatedEvent, state.people.firstOrNull { it.id == relatedEvent.personId }?.name, onOpenRelated)
                }
            }
            inverseRelated.forEach { relatedEvent ->
                item(key = "inverse:${relatedEvent.id}") {
                    RelatedEventCard(stringResource(R.string.events_related_inverse), relatedEvent, event, state.people.firstOrNull { it.id == relatedEvent.personId }?.name, onOpenRelated)
                }
            }
            if (eventVisits.isNotEmpty()) {
                item(key = "followups_header") {
                    Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                        SectionHeader(stringResource(R.string.events_section_followups))
                        Text(HealthEventFollowUpRules.hint, style = HealthType.meta.scaled(), color = colors.t2)
                    }
                }
                items(eventVisits, key = { "followup:${it.id}" }) { visit ->
                    EventFollowUpCard(
                        visit = visit,
                        followUp = HealthEventFollowUpRules.followUpAppointment(state, visit.id),
                        onLink = { linkingFollowUpId = visit.id },
                        onCreate = { creatingFollowUpId = visit.id },
                        onClear = {
                            scope.launch {
                                runCatching { repository.clearFollowUpAppointment(visit.id) }
                                    .onFailure { linkError = it.message ?: resources.getString(R.string.events_error_clear_followup) }
                            }
                        },
                    )
                }
            }
        }
    }
    if (attachingDocuments) EventDocumentPicker(event, state, repository, onDismiss = { attachingDocuments = false })
    if (linkingOtherRecords) EventOtherRecordsPicker(event, state, repository, onDismiss = { linkingOtherRecords = false })
    if (showArchiveDialog) {
        ArchiveHealthEventSheet(
            summary = HealthEventArchiveRules.summarize(state, event.id),
            busy = archiving,
            onDismiss = { showArchiveDialog = false },
            onConfirm = {
                if (!archiving) {
                    archiving = true
                    scope.launch {
                        runCatching { repository.archiveHealthEvent(event.id) }
                            .onSuccess {
                                showArchiveDialog = false
                                onBack()
                            }
                            .onFailure { linkError = it.message ?: resources.getString(R.string.events_error_archive); showArchiveDialog = false }
                        archiving = false
                    }
                }
            },
        )
    }
    if (showHistory) {
        AuditHistoryEntitySheet(
            AuditHistoryTarget("HealthEvent", event.id, event.title),
            state.auditEntries,
            { showHistory = false },
        )
    }
    eventVisits.firstOrNull { it.id == linkingFollowUpId }?.let { visit ->
        EventFollowUpLinkSheet(
            visit = visit,
            state = state,
            repository = repository,
            onDismiss = { linkingFollowUpId = null },
            onError = { linkError = it },
        )
    }
    eventVisits.firstOrNull { it.id == creatingFollowUpId }?.let { visit ->
        EventFollowUpCreateSheet(
            visit = visit,
            repository = repository,
            onDismiss = { creatingFollowUpId = null },
            onError = { linkError = it },
        )
    }
}

// ---------- Small building blocks ----------

/** A whole-row checkbox with its words, at least 48 dp tall; the row toggles, the box is only the picture. */
@Composable
private fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, meta: String? = null) {
    val colors = LocalHealthColors.current
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        Checkbox(checked, null)
        Column(Modifier.weight(1f)) {
            Text(label, style = HealthType.body.scaled(), color = colors.t1)
            if (meta != null) Text(meta, style = HealthType.meta.scaled(), color = colors.t2)
        }
    }
}

@Composable
private fun RadioRow(label: String, meta: String?, selected: Boolean, onSelect: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalHealthColors.current
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected = selected, role = Role.RadioButton, onClick = onSelect),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        RadioButton(selected, null)
        Column(Modifier.weight(1f)) {
            Text(label, style = HealthType.rowTitle.scaled(), color = colors.t1)
            if (meta != null) Text(meta, style = HealthType.meta.scaled(), color = colors.t2)
        }
    }
}

@Composable
private fun SheetNote(text: String) = Text(text, style = HealthType.body.scaled(), color = LocalHealthColors.current.t2)

@Composable
private fun SheetCaption(text: String) = Text(text, style = HealthType.rowTitle.scaled(), color = LocalHealthColors.current.t1)

// ---------- Follow-ups ----------

@Composable
private fun EventFollowUpCard(
    visit: Visit,
    followUp: Appointment?,
    onLink: () -> Unit,
    onCreate: () -> Unit,
    onClear: () -> Unit,
) = HealthCard(Modifier.testTag("event_followup_card")) {
    ListRow(
        title = visit.reason ?: visit.complaint ?: stringResource(R.string.events_followup_visit_title, eventDay(visit.date)),
        metaLines = listOfNotNull(
            stringResource(R.string.events_followup_visit_meta, eventDay(visit.date)),
            if (followUp != null) stringResource(R.string.events_followup_linked, eventDay(followUp.date)) else stringResource(R.string.events_followup_none),
            followUp?.status?.label(),
            followUp?.notes?.takeIf(String::isNotBlank),
        ),
    )
    BadgeRow {
        SecondaryButton(stringResource(R.string.events_followup_link), onLink, Modifier.testTag("event_followup_link"))
        SecondaryButton(stringResource(R.string.events_followup_schedule), onCreate, Modifier.testTag("event_followup_create"))
        if (followUp != null) TextAction(stringResource(R.string.events_followup_clear), onClear, Modifier.testTag("event_followup_clear"))
    }
}

@Composable
private fun EventFollowUpLinkSheet(
    visit: Visit,
    state: HealthState,
    repository: HealthRepository,
    onDismiss: () -> Unit,
    onError: (String) -> Unit,
) {
    val candidates = HealthEventFollowUpRules.candidateAppointments(state, visit)
    val failureText = stringResource(R.string.events_error_link)
    var selectedId by rememberSaveable(visit.id) { mutableStateOf(candidates.firstOrNull()?.id.orEmpty()) }
    var error by rememberSaveable(visit.id) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    FormSheet(stringResource(R.string.events_link_title), onDismiss, dismissible = !busy) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.s)) {
            SheetNote(stringResource(R.string.events_link_body, eventDay(visit.date)))
            if (candidates.isEmpty()) SheetNote(stringResource(R.string.events_link_none))
            candidates.forEach { appointment ->
                RadioRow(
                    label = eventDay(appointment.date),
                    meta = listOfNotNull(appointment.status.label(), appointment.notes.takeIf(String::isNotBlank)).joinToString(" · "),
                    selected = selectedId == appointment.id,
                    onSelect = { selectedId = appointment.id },
                )
            }
        }
        error?.let { SheetErrorLine(it, Modifier.testTag("event_followup_link_error")) }
        PrimaryButton(
            stringResource(if (busy) R.string.events_saving else R.string.events_link_confirm),
            {
                if (!busy && selectedId.isNotBlank()) {
                    busy = true
                    scope.launch {
                        runCatching { repository.associateFollowUpAppointment(visit.id, selectedId) }
                            .onSuccess { onDismiss() }
                            .onFailure { failure ->
                                val text = failure.message ?: failureText
                                error = text
                                onError(text)
                            }
                        busy = false
                    }
                }
            },
            Modifier.fillMaxWidth().testTag("event_followup_link_confirm"),
            enabled = !busy && selectedId.isNotBlank(),
            disabledReason = if (busy) null else stringResource(R.string.events_link_need),
        )
        TextAction(stringResource(R.string.events_cancel), onDismiss, Modifier.fillMaxWidth(), enabled = !busy)
    }
}

@Composable
private fun EventFollowUpCreateSheet(
    visit: Visit,
    repository: HealthRepository,
    onDismiss: () -> Unit,
    onError: (String) -> Unit,
) {
    val failureText = stringResource(R.string.events_error_create)
    val dateError = stringResource(R.string.events_error_create_date)
    var date by rememberSaveable(visit.id) { mutableStateOf(visit.date) }
    var notes by rememberSaveable(visit.id) { mutableStateOf("") }
    var error by rememberSaveable(visit.id) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    FormSheet(stringResource(R.string.events_create_title), onDismiss, dismissible = !busy) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.m)) {
            SheetNote(stringResource(R.string.events_create_body))
            OutlinedTextField(
                date, { date = it; error = null }, Modifier.fillMaxWidth().testTag("event_followup_date"),
                label = { Text(stringResource(R.string.events_create_date)) }, singleLine = true, enabled = !busy,
            )
            OutlinedTextField(
                notes, { notes = it }, Modifier.fillMaxWidth().testTag("event_followup_notes"),
                label = { Text(stringResource(R.string.events_create_notes)) }, enabled = !busy,
            )
        }
        error?.let { SheetErrorLine(it, Modifier.testTag("event_followup_create_error")) }
        PrimaryButton(
            stringResource(if (busy) R.string.events_saving else R.string.events_create_confirm),
            {
                if (!busy) {
                    if (!runCatching { LocalDate.parse(date.trim()) }.isSuccess) error = dateError
                    else {
                        busy = true
                        error = null
                        scope.launch {
                            runCatching { repository.createFollowUpAppointment(visit.id, date.trim(), notes) }
                                .onSuccess { onDismiss() }
                                .onFailure { failure ->
                                    val text = failure.message ?: failureText
                                    error = text
                                    onError(text)
                                }
                            busy = false
                        }
                    }
                }
            },
            Modifier.fillMaxWidth().testTag("event_followup_create_confirm"),
            enabled = !busy,
        )
        TextAction(stringResource(R.string.events_cancel), onDismiss, Modifier.fillMaxWidth(), enabled = !busy)
    }
}

// ---------- Timeline and related events ----------

@Composable
private fun EventTimelineRow(
    entry: EventTimelineEntry,
    onOpenDocument: (HealthDocument) -> Unit,
    onRemoveDocument: (String) -> Unit,
    onRemoveVisit: (String) -> Unit,
    onRemoveBill: (String) -> Unit,
) {
    val kindLabel = when (entry.kind) {
        EventTimelineKind.DOCUMENT -> stringResource(R.string.events_kind_document)
        EventTimelineKind.VISIT -> stringResource(R.string.events_kind_visit)
        EventTimelineKind.BILL -> stringResource(R.string.events_kind_bill)
    }
    val kindIcon = when (entry.kind) {
        EventTimelineKind.DOCUMENT -> Icons.Outlined.Description
        EventTimelineKind.VISIT -> Icons.Outlined.LocalHospital
        EventTimelineKind.BILL -> Icons.Outlined.ReceiptLong
    }
    val needsReview = entry is EventTimelineEntry.DocumentEntry && entry.document.status != DocumentStatus.CONFIRMED
    val title: String
    val lines: List<String>
    when (entry) {
        is EventTimelineEntry.DocumentEntry -> {
            title = entry.document.title
            lines = listOfNotNull(
                entry.document.type.label(),
                eventDay(entry.document.documentDate) + if (entry.document.documentDateApproximate) " · " + stringResource(R.string.events_meta_approximate) else "",
                if (needsReview) stringResource(R.string.events_review_hint) else null,
            )
        }
        is EventTimelineEntry.VisitEntry -> {
            title = entry.visit.reason ?: entry.visit.complaint ?: stringResource(R.string.events_kind_visit)
            lines = listOfNotNull(eventDay(entry.date), entry.visit.complaint)
        }
        is EventTimelineEntry.BillEntry -> {
            title = stringResource(R.string.events_bill_title, billAmount(entry.bill))
            lines = listOf(eventDay(entry.date), entry.bill.insuranceClaimStatus.label())
        }
    }
    HealthCard(Modifier.testTag("event_timeline_item")) {
        ListRow(
            title = title,
            metaLines = lines,
            badge = {
                BadgeRow {
                    StatusBadge(StatusRole.Info, kindLabel, icon = kindIcon)
                    if (entry is EventTimelineEntry.DocumentEntry && needsReview) {
                        StatusBadge(eventDocumentRole(entry.document.status), entry.document.status.label())
                    }
                }
            },
            onClick = (entry as? EventTimelineEntry.DocumentEntry)?.let { doc -> { onOpenDocument(doc.document) } },
        )
        TextAction(
            stringResource(R.string.events_remove),
            {
                when (entry) {
                    is EventTimelineEntry.DocumentEntry -> onRemoveDocument(entry.document.id)
                    is EventTimelineEntry.VisitEntry -> onRemoveVisit(entry.visit.id)
                    is EventTimelineEntry.BillEntry -> onRemoveBill(entry.bill.id)
                }
            },
        )
    }
}

private fun eventDocumentRole(status: DocumentStatus) = when (status) {
    DocumentStatus.FAILED -> StatusRole.Critical
    DocumentStatus.NEEDS_REVIEW -> StatusRole.Attention
    DocumentStatus.CONFIRMED -> StatusRole.Ok
    else -> StatusRole.Info
}

@Composable
private fun RelatedEventCard(
    label: String,
    ownerEvent: HealthEvent,
    relatedEvent: HealthEvent,
    personName: String?,
    onOpen: (HealthEvent) -> Unit,
) = HealthCard {
    val scopeLabel = HealthEventRelationRules.scopeLabel(HealthEventRelationRules.scope(ownerEvent, relatedEvent))
    ListRow(
        title = stringResource(R.string.events_related_title, label, relatedEvent.title),
        metaLines = listOf(
            scopeLabel,
            personName ?: stringResource(R.string.events_unknown_person),
            eventTypeName(relatedEvent.type),
            eventDay(relatedEvent.startDate),
        ),
        onClick = { onOpen(relatedEvent) },
    )
}

// ---------- Archive ----------

/** Archiving keeps every linked record; the box must be ticked first, and the action is the destructive style. */
@Composable
private fun ArchiveHealthEventSheet(
    summary: HealthEventArchiveSummary,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = LocalHealthColors.current
    var confirmed by rememberSaveable(summary.eventId) { mutableStateOf(false) }
    FormSheet(stringResource(R.string.events_archive_title), onDismiss, dismissible = !busy) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.m)) {
            SheetNote(stringResource(R.string.events_archive_hidden, summary.eventTitle))
            SheetNote(HealthEventArchiveRules.confirmationHint)
            if (summary.documentCount + summary.visitCount + summary.billCount > 0) {
                SheetNote(stringResource(R.string.events_archive_unlink, summary.documentCount, summary.visitCount, summary.billCount))
            }
            if (summary.relatedFromCount > 0) SheetNote(stringResource(R.string.events_archive_related, summary.relatedFromCount))
            CheckRow(stringResource(R.string.events_archive_understand), confirmed, { confirmed = it }, Modifier.testTag("event_archive_understand"))
        }
        if (!confirmed) Text(stringResource(R.string.events_archive_need), style = HealthType.meta.scaled(), color = colors.t2)
        DestructiveAction(
            stringResource(R.string.events_archive_confirm), onConfirm, Modifier.fillMaxWidth().testTag("event_archive_confirm"),
            icon = Icons.Outlined.Archive, enabled = confirmed && !busy,
        )
        TextAction(stringResource(R.string.events_cancel), onDismiss, Modifier.fillMaxWidth(), enabled = !busy)
    }
}

// ---------- Pickers ----------

@Composable
private fun EventDocumentPicker(event: HealthEvent, state: HealthState, repository: HealthRepository, onDismiss: () -> Unit) {
    val candidates = state.documents.filter { it.personId == event.personId && (it.episodeId == null || it.episodeId == event.id) }.sortedByDescending { it.documentDate }
    val linkedIds = candidates.filter { it.episodeId == event.id }.map { it.id }.toSet()
    val failureText = stringResource(R.string.events_error_links)
    // Saved as a list so it survives recreation; a set is rebuilt from it where it is compared.
    var chosenList by rememberSaveable(event.id) { mutableStateOf<List<String>>(ArrayList(linkedIds)) }
    val chosen = chosenList.toSet()
    var error by rememberSaveable(event.id) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    FormSheet(stringResource(R.string.events_attach_title), onDismiss, dismissible = !busy) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            SheetNote(stringResource(R.string.events_attach_body))
            if (candidates.isEmpty()) SheetNote(stringResource(R.string.events_attach_none))
            candidates.forEach { document ->
                CheckRow(
                    label = document.title,
                    checked = document.id in chosen,
                    onChange = { checked -> chosenList = ArrayList(if (checked) chosen + document.id else chosen - document.id) },
                    meta = stringResource(R.string.events_attach_meta, eventDay(document.documentDate), document.type.label()),
                )
            }
        }
        error?.let { SheetErrorLine(it, Modifier.testTag("event_attach_error")) }
        PrimaryButton(
            stringResource(if (busy) R.string.events_saving else R.string.events_save_links),
            {
                if (!busy) {
                    busy = true
                    scope.launch {
                        runCatching {
                            (chosen - linkedIds).forEach { repository.linkDocumentToEvent(it, event.id) }
                            (linkedIds - chosen).forEach { repository.linkDocumentToEvent(it, null) }
                        }.onSuccess { onDismiss() }.onFailure { error = it.message ?: failureText }
                        busy = false
                    }
                }
            },
            Modifier.fillMaxWidth().testTag("event_attach_save"),
            enabled = !busy,
        )
        TextAction(stringResource(R.string.events_cancel), onDismiss, Modifier.fillMaxWidth(), enabled = !busy)
    }
}

@Composable
private fun EventOtherRecordsPicker(event: HealthEvent, state: HealthState, repository: HealthRepository, onDismiss: () -> Unit) {
    val visits = state.visits.filter { it.personId == event.personId && (it.episodeId == null || it.episodeId == event.id) }.sortedByDescending { it.date }
    val bills = state.bills.filter { it.personId == event.personId && (it.episodeId == null || it.episodeId == event.id) }.sortedByDescending { it.date }
    val linkedVisitIds = visits.filter { it.episodeId == event.id }.map { it.id }.toSet()
    val linkedBillIds = bills.filter { it.episodeId == event.id }.map { it.id }.toSet()
    val failureText = stringResource(R.string.events_error_other_links)
    var chosenVisitList by rememberSaveable(event.id) { mutableStateOf<List<String>>(ArrayList(linkedVisitIds)) }
    var chosenBillList by rememberSaveable(event.id) { mutableStateOf<List<String>>(ArrayList(linkedBillIds)) }
    val chosenVisits = chosenVisitList.toSet()
    val chosenBills = chosenBillList.toSet()
    var error by rememberSaveable(event.id) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    FormSheet(stringResource(R.string.events_other_title), onDismiss, dismissible = !busy) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            SheetNote(stringResource(R.string.events_other_body))
            if (visits.isNotEmpty()) SheetCaption(stringResource(R.string.events_other_visits))
            visits.forEach { visit ->
                CheckRow(
                    label = visit.reason ?: visit.complaint ?: stringResource(R.string.events_kind_visit),
                    checked = visit.id in chosenVisits,
                    onChange = { checked -> chosenVisitList = ArrayList(if (checked) chosenVisits + visit.id else chosenVisits - visit.id) },
                    meta = eventDay(visit.date),
                )
            }
            if (bills.isNotEmpty()) SheetCaption(stringResource(R.string.events_other_bills))
            bills.forEach { bill ->
                CheckRow(
                    label = billAmount(bill),
                    checked = bill.id in chosenBills,
                    onChange = { checked -> chosenBillList = ArrayList(if (checked) chosenBills + bill.id else chosenBills - bill.id) },
                    meta = eventDay(bill.date),
                )
            }
            if (visits.isEmpty() && bills.isEmpty()) SheetNote(stringResource(R.string.events_other_none))
        }
        error?.let { SheetErrorLine(it, Modifier.testTag("event_other_error")) }
        PrimaryButton(
            stringResource(if (busy) R.string.events_saving else R.string.events_save_links),
            {
                if (!busy) {
                    busy = true
                    scope.launch {
                        runCatching {
                            (chosenVisits - linkedVisitIds).forEach { repository.linkVisitToEvent(it, event.id) }
                            (linkedVisitIds - chosenVisits).forEach { repository.linkVisitToEvent(it, null) }
                            (chosenBills - linkedBillIds).forEach { repository.linkBillToEvent(it, event.id) }
                            (linkedBillIds - chosenBills).forEach { repository.linkBillToEvent(it, null) }
                        }.onSuccess { onDismiss() }.onFailure { error = it.message ?: failureText }
                        busy = false
                    }
                }
            },
            Modifier.fillMaxWidth().testTag("event_other_save"),
            enabled = !busy,
        )
        TextAction(stringResource(R.string.events_cancel), onDismiss, Modifier.fillMaxWidth(), enabled = !busy)
    }
}

// ---------- The editor ----------

/**
 * Add or edit a health event in a sheet. Every field is `rememberSaveable`, so a half-typed event survives rotation and
 * process death. Only [busy] is plain `remember`: while a save runs the sheet cannot be dismissed and Save is off, so
 * one tap saves once.
 */
@Composable
private fun HealthEventEditorSheet(
    existing: HealthEvent?,
    initialPersonId: String?,
    people: List<Person>,
    events: List<HealthEvent>,
    repository: HealthRepository,
    onDismiss: () -> Unit,
    onSaved: (HealthEvent) -> Unit,
) {
    var personId by rememberSaveable { mutableStateOf(existing?.personId ?: initialPersonId ?: people.firstOrNull()?.id.orEmpty()) }
    var title by rememberSaveable { mutableStateOf(existing?.title.orEmpty()) }
    var typeName by rememberSaveable { mutableStateOf((existing?.type ?: HealthEventType.HOSPITAL_STAY).name) }
    var start by rememberSaveable { mutableStateOf(existing?.startDate ?: isoDate()) }
    var end by rememberSaveable { mutableStateOf(existing?.endDate.orEmpty()) }
    var approximate by rememberSaveable { mutableStateOf(existing?.dateApproximate ?: false) }
    var hospital by rememberSaveable { mutableStateOf(existing?.hospitalName.orEmpty()) }
    var doctor by rememberSaveable { mutableStateOf(existing?.doctorName.orEmpty()) }
    var notes by rememberSaveable { mutableStateOf(existing?.notes.orEmpty()) }
    var related by rememberSaveable { mutableStateOf(existing?.relatedEventId.orEmpty()) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val type = HealthEventType.valueOf(typeName)
    val needPersonTitle = stringResource(R.string.events_error_person_title)
    val badDates = stringResource(R.string.events_error_dates)
    val endBeforeStart = stringResource(R.string.events_error_end_before_start)
    val saveFailed = stringResource(R.string.events_error_save)
    val typeChoices = listOf(
        HealthEventType.SURGERY to stringResource(R.string.events_type_surgery),
        HealthEventType.DELIVERY to stringResource(R.string.events_type_delivery),
        HealthEventType.BIRTH to stringResource(R.string.events_type_birth),
        HealthEventType.HOSPITAL_STAY to stringResource(R.string.events_type_hospital),
        HealthEventType.OTHER to stringResource(R.string.events_type_other),
    )
    FormSheet(stringResource(if (existing == null) R.string.events_editor_add else R.string.events_editor_edit), onDismiss, dismissible = !busy) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.m)) {
            if (people.size > 1) {
                SheetCaption(stringResource(R.string.events_field_person))
                BadgeRow {
                    people.forEach { person -> ChoiceChip(person.name, personId == person.id, { personId = person.id; error = null }) }
                }
            }
            OutlinedTextField(
                title, { title = it; error = null }, Modifier.fillMaxWidth().testTag("event_title"),
                label = { Text(stringResource(R.string.events_field_title)) }, singleLine = true, enabled = !busy,
            )
            SheetCaption(stringResource(R.string.events_field_type))
            BadgeRow {
                typeChoices.forEach { (value, label) ->
                    ChoiceChip(label, type == value, { typeName = value.name }, Modifier.testTag("event_type_${value.name.lowercase()}"))
                }
            }
            OutlinedTextField(
                start, { start = it; error = null }, Modifier.fillMaxWidth().testTag("event_start"),
                label = { Text(stringResource(R.string.events_field_start)) }, singleLine = true, enabled = !busy,
            )
            OutlinedTextField(
                end, { end = it; error = null }, Modifier.fillMaxWidth().testTag("event_end"),
                label = { Text(stringResource(R.string.events_field_end)) }, singleLine = true, enabled = !busy,
            )
            CheckRow(stringResource(R.string.events_field_approximate), approximate, { approximate = it })
            OutlinedTextField(
                hospital, { hospital = it }, Modifier.fillMaxWidth().testTag("event_hospital"),
                label = { Text(stringResource(R.string.events_field_hospital)) }, singleLine = true, enabled = !busy,
            )
            OutlinedTextField(
                doctor, { doctor = it }, Modifier.fillMaxWidth().testTag("event_doctor"),
                label = { Text(stringResource(R.string.events_field_doctor)) }, singleLine = true, enabled = !busy,
            )
            OutlinedTextField(
                notes, { notes = it }, Modifier.fillMaxWidth().testTag("event_notes"),
                label = { Text(stringResource(R.string.events_field_notes)) }, enabled = !busy,
            )
            val activeEvents = events.filter { it.audit.deletedAt == null }
            val draftEvent = HealthEvent(
                existing?.id ?: "draft",
                personId,
                title.trim().ifBlank { " " },
                type,
                start.trim().ifBlank { isoDate() },
                end.trim().ifBlank { null },
                approximate,
                doctorId = existing?.doctorId,
                facilityId = existing?.facilityId,
                hospitalName = hospital.trim(),
                doctorName = doctor.trim(),
                notes = notes.trim(),
                relatedEventId = related.ifBlank { null },
                audit = existing?.audit ?: AuditStamp(0, 0, "", ""),
            )
            val (samePersonEvents, otherPersonEvents) = HealthEventRelationRules.candidateGroups(draftEvent, activeEvents)
            if (samePersonEvents.isNotEmpty() || otherPersonEvents.isNotEmpty()) {
                SheetCaption(stringResource(R.string.events_field_related))
                BadgeRow { ChoiceChip(stringResource(R.string.events_field_related_none), related.isBlank(), { related = "" }) }
                if (samePersonEvents.isNotEmpty()) {
                    SheetCaption(stringResource(R.string.events_field_related_same))
                    BadgeRow {
                        samePersonEvents.forEach { candidate ->
                            ChoiceChip(
                                stringResource(R.string.events_related_candidate_date, candidate.title, eventDay(candidate.startDate)),
                                related == candidate.id, { related = candidate.id },
                            )
                        }
                    }
                }
                if (otherPersonEvents.isNotEmpty()) {
                    SheetCaption(stringResource(R.string.events_field_related_other))
                    SheetNote(HealthEventRelationRules.otherPersonHint)
                    BadgeRow {
                        otherPersonEvents.forEach { candidate ->
                            val person = people.firstOrNull { it.id == candidate.personId }
                            ChoiceChip(
                                stringResource(R.string.events_related_candidate_person, candidate.title, person?.name ?: stringResource(R.string.events_unknown_person)),
                                related == candidate.id, { related = candidate.id },
                            )
                        }
                    }
                }
            }
        }
        error?.let { SheetErrorLine(it, Modifier.testTag("event_error")) }
        PrimaryButton(
            stringResource(if (busy) R.string.events_saving else R.string.events_editor_save),
            {
                if (!busy) {
                    val validStart = runCatching { LocalDate.parse(start.trim()) }.isSuccess
                    val validEnd = end.isBlank() || runCatching { LocalDate.parse(end.trim()) }.isSuccess
                    when {
                        personId.isBlank() || title.isBlank() -> error = needPersonTitle
                        !validStart || !validEnd -> error = badDates
                        end.isNotBlank() && end < start -> error = endBeforeStart
                        else -> {
                            busy = true
                            error = null
                            val now = System.currentTimeMillis()
                            val saved = HealthEvent(
                                existing?.id ?: UUID.randomUUID().toString(), personId, title.trim(), type, start.trim(), end.trim().ifBlank { null }, approximate,
                                doctorId = existing?.doctorId, facilityId = existing?.facilityId, hospitalName = hospital.trim(), doctorName = doctor.trim(),
                                notes = notes.trim(), relatedEventId = related.ifBlank { null },
                                audit = existing?.audit?.copy(updatedAt = now) ?: AuditStamp(now, now, "local", "Household"),
                            )
                            scope.launch {
                                try {
                                    repository.upsertHealthEvent(saved)
                                    onSaved(saved)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    error = failure.message ?: saveFailed
                                } finally {
                                    busy = false
                                }
                            }
                        }
                    }
                }
            },
            Modifier.fillMaxWidth().testTag("event_save"),
            enabled = !busy,
        )
        TextAction(stringResource(R.string.events_cancel), onDismiss, Modifier.fillMaxWidth().testTag("event_cancel"), enabled = !busy)
    }
}

private fun billAmount(bill: Bill): String = "${bill.currency} ${number(bill.amount)}"

/** "Mon 2 Nov" in the current year, "12 Oct 2026" otherwise (VIS-07); an unreadable date shows as typed. */
private fun eventDay(iso: String): String = runCatching { Formatters.day(LocalDate.parse(iso), LocalDate.now()) }.getOrDefault(iso)

/** "2 Nov – 5 Nov" for a finished event, one date while it is open. Two facts, so one line is fine. */
private fun eventRange(start: String, end: String?): String = if (end.isNullOrBlank()) eventDay(start) else "${eventDay(start)} – ${eventDay(end)}"

@Composable
private fun eventTypeName(type: HealthEventType): String = stringResource(
    when (type) {
        HealthEventType.SURGERY -> R.string.events_type_surgery
        HealthEventType.DELIVERY -> R.string.events_type_delivery
        HealthEventType.BIRTH -> R.string.events_type_birth
        HealthEventType.HOSPITAL_STAY -> R.string.events_type_hospital
        HealthEventType.OTHER -> R.string.events_type_generic
    },
)
