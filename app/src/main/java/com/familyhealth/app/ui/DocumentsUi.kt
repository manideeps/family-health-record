package com.familyhealth.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Done
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.DocumentAction
import com.familyhealth.app.domain.logic.DocumentFailure
import com.familyhealth.app.domain.logic.DocumentFilterDateError
import com.familyhealth.app.domain.logic.DocumentInboxState
import com.familyhealth.app.domain.logic.DocumentListFilter
import com.familyhealth.app.domain.logic.DocumentSearchRules
import com.familyhealth.app.domain.model.CaptureMode
import com.familyhealth.app.domain.model.DatePrecision
import com.familyhealth.app.domain.model.Doctor
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.model.HealthState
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
import com.familyhealth.app.ui.design.PersonAvatar
import com.familyhealth.app.ui.design.PersonColors
import com.familyhealth.app.ui.design.PrimaryButton
import com.familyhealth.app.ui.design.Radius
import com.familyhealth.app.ui.design.SecondaryButton
import com.familyhealth.app.ui.design.SectionHeader
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.StatusBadge
import com.familyhealth.app.ui.design.StatusRole
import com.familyhealth.app.ui.design.TextAction
import com.familyhealth.app.ui.design.scaled
import com.familyhealth.app.ui.navigation.DetailScreen
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

// ---------- Shared document state (Records inbox and Documents list, R-9) ----------

/** The state badge for a document: colour, icon and words (P-4). Reading is a note, "Couldn't read" a warning, a failure an alert. */
@Composable
internal fun DocumentStateBadge(inbox: DocumentInboxState, modifier: Modifier = Modifier) {
    when (inbox) {
        DocumentInboxState.NotReadYet -> StatusBadge(StatusRole.Info, stringResource(R.string.doc_state_not_read), modifier)
        DocumentInboxState.Reading -> StatusBadge(StatusRole.Info, stringResource(R.string.doc_state_reading), modifier, Icons.Outlined.HourglassTop)
        DocumentInboxState.NeedsReview -> StatusBadge(StatusRole.Attention, stringResource(R.string.doc_state_needs_review), modifier)
        DocumentInboxState.Saved -> StatusBadge(StatusRole.Ok, stringResource(R.string.doc_state_saved), modifier)
        DocumentInboxState.CouldntRead -> StatusBadge(StatusRole.Warn, stringResource(R.string.doc_state_couldnt_read), modifier)
        is DocumentInboxState.Failed -> when (inbox.reason) {
            DocumentFailure.NoAiKey -> StatusBadge(StatusRole.Critical, stringResource(R.string.doc_state_failed_no_key), modifier, Icons.Outlined.Key)
            DocumentFailure.AiKeyRejected -> StatusBadge(StatusRole.Critical, stringResource(R.string.doc_state_failed_key_rejected), modifier, Icons.Outlined.Key)
            DocumentFailure.Offline -> StatusBadge(StatusRole.Critical, stringResource(R.string.doc_state_failed_offline), modifier, Icons.Outlined.CloudOff)
        }
    }
}

@Composable
internal fun documentActionLabel(action: DocumentAction): String? = when (action) {
    DocumentAction.None -> null
    DocumentAction.Read -> stringResource(R.string.doc_action_read)
    DocumentAction.Review -> stringResource(R.string.doc_action_review)
    DocumentAction.Retry -> stringResource(R.string.doc_action_retry)
    DocumentAction.SetUp -> stringResource(R.string.doc_action_set_up)
}

/** Runs a row's one action: reading and retrying reuse the app's extraction request; a key problem opens Settings. */
internal fun performDocumentAction(
    action: DocumentAction,
    document: HealthDocument,
    open: (DetailScreen) -> Unit,
    onRequestExtraction: (HealthDocument) -> Unit,
) = when (action) {
    DocumentAction.None -> Unit
    DocumentAction.Read, DocumentAction.Retry -> onRequestExtraction(document)
    DocumentAction.Review -> open(DetailScreen.ReviewDocument(document.id))
    DocumentAction.SetUp -> open(DetailScreen.Settings)
}

// ---------- Documents list ----------

private val DocumentListFilterSaver = listSaver<DocumentListFilter, String?>(
    save = { it.toSaved() },
    restore = { DocumentListFilter.fromSaved(it) },
)

/**
 * The Documents list (DESIGN-V3 slice 5). The search field is always visible; the type, date, tag and doctor filters
 * live in a sheet behind the Filter button, and what is applied shows as removable chips under the search.
 * [focusSearch] is a one-shot request from the Records hub's search entry.
 */
@Composable
internal fun DocumentsScreen(
    state: HealthState,
    open: (DetailScreen) -> Unit,
    onBack: () -> Unit,
    onCapture: (CaptureMode) -> Unit,
    onPick: () -> Unit,
    onOpenDocument: (HealthDocument) -> Unit,
    onRequestExtraction: (HealthDocument) -> Unit,
    repository: HealthRepository,
    scope: CoroutineScope,
    snackbars: SnackbarHostState,
    focusSearch: Boolean = false,
    onSearchFocused: () -> Unit = {},
) {
    // Saved by id so the details sheet stays open across rotation; the document is read from live state.
    var editingMetadataId by rememberSaveable { mutableStateOf<String?>(null) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable(stateSaver = DocumentListFilterSaver) { mutableStateOf(DocumentListFilter()) }
    var filterSheetOpen by rememberSaveable { mutableStateOf(false) }
    val searchFilters = remember(filter) { filter.toSearchFilters() }
    // The search only decides which documents match; rows always come from the live state so a status change shows at once.
    var matchedIds by remember { mutableStateOf<Set<String>?>(null) }
    LaunchedEffect(searchQuery, state.selectedPersonId, searchFilters) {
        matchedIds = if (searchQuery.isBlank() && !searchFilters.isActive()) null
        else try {
            repository.searchDocuments(searchQuery, personId = state.selectedPersonId, filters = searchFilters).map { it.id }.toSet()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptySet()
        }
    }
    val scoped = state.documents.filter { state.selectedPersonId == null || it.personId == state.selectedPersonId }
    val visible = (matchedIds?.let { ids -> scoped.filter { it.id in ids } } ?: scoped).sortedByDescending { it.audit.updatedAt }
    val narrowed = searchQuery.isNotBlank() || filter.isActive
    val personColors = PersonColors.forPeople(state.people)
    val accent = LocalHealthColors.current.acc
    val today = remember { LocalDate.now() }
    val resources = LocalContext.current.resources

    val searchFocus = remember { FocusRequester() }
    var pendingFocus by remember { mutableStateOf(focusSearch) }

    Column(Modifier.fillMaxSize()) {
        HealthTopBar(
            title = stringResource(R.string.documents_title),
            onBack = onBack,
            marker = state.demoLabel.takeIf { state.isDemoDataVisible },
        )
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Space.l, end = Space.l, bottom = Space.xxxl),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            item(key = "search") {
                OutlinedTextField(
                    searchQuery,
                    { searchQuery = it },
                    modifier = Modifier.fillMaxWidth().testTag("documents_search").focusRequester(searchFocus).onGloballyPositioned {
                        // Focus only once the field is placed; asking earlier throws because the modifier is not attached yet.
                        if (pendingFocus) {
                            pendingFocus = false
                            runCatching { searchFocus.requestFocus() }
                            onSearchFocused()
                        }
                    },
                    label = { Text(stringResource(R.string.documents_search_label)) },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    singleLine = true,
                )
            }
            item(key = "filters") {
                FilterBar(filter, state.doctors, onOpen = { filterSheetOpen = true }, onChange = { filter = it })
            }
            item(key = "actions") {
                BadgeRow {
                    SecondaryButton(stringResource(R.string.documents_scan), { onCapture(CaptureMode(state.selectedPersonId)) }, Modifier.testTag("documents_scan"))
                    SecondaryButton(stringResource(R.string.documents_import), onPick, Modifier.testTag("documents_import"))
                    SecondaryButton(stringResource(R.string.documents_backfill), { open(DetailScreen.Backfill()) }, Modifier.testTag("documents_backfill"))
                }
            }
            if (state.pendingReviewCount > 0) item(key = "review") {
                HealthCard(contentPadding = PaddingValues(horizontal = Space.l, vertical = Space.xs)) {
                    ListRow(
                        title = stringResource(R.string.records_review_queue),
                        leading = { IconWell(Icons.Outlined.Description) },
                        badge = { StatusBadge(StatusRole.Attention, stringResource(R.string.records_review_badge, state.pendingReviewCount)) },
                        onClick = { open(DetailScreen.ReviewQueue) },
                        modifier = Modifier.testTag("documents_review_queue"),
                    )
                }
            }
            if (visible.isEmpty()) item(key = "empty") {
                if (narrowed) EmptyState(Icons.Outlined.Search, stringResource(R.string.documents_no_match), Modifier.testTag("documents_empty"))
                else EmptyState(
                    Icons.Outlined.Description,
                    stringResource(R.string.documents_empty_title) + ". " + stringResource(R.string.documents_empty_body),
                    Modifier.testTag("documents_empty"),
                    actionLabel = stringResource(R.string.documents_empty_action),
                    onAction = { onCapture(CaptureMode(state.selectedPersonId)) },
                )
            } else {
                item(key = "section") {
                    SectionHeader(stringResource(if (narrowed) R.string.documents_section_matches else R.string.documents_section_recent))
                }
                items(visible, key = { it.id }) { doc ->
                    val inbox = DocumentInboxState.of(doc)
                    val person = state.people.firstOrNull { it.id == doc.personId }
                    val actionLabel = documentActionLabel(inbox.action)
                    HealthCard(contentPadding = PaddingValues(horizontal = Space.l, vertical = Space.xs)) {
                        ListRow(
                            title = doc.title,
                            metaLines = listOfNotNull(
                                stringResource(R.string.documents_person_type, person?.name.orEmpty(), doc.type.label()).trim(' ', '·'),
                                stringResource(
                                    R.string.documents_date_pages,
                                    documentDateText(doc, today),
                                    resources.getQuantityString(R.plurals.documents_pages, doc.pageCount, doc.pageCount),
                                ),
                                doc.tags.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.documents_tags, it.joinToString(", ")) },
                            ),
                            leading = { PersonAvatar(person?.name.orEmpty(), personColors[doc.personId] ?: accent) },
                            badge = { DocumentStateBadge(inbox) },
                            onClick = { onOpenDocument(doc) },
                            modifier = Modifier.testTag("document_row_${doc.id}"),
                        )
                        val canEdit = !state.isDemoDataVisible
                        if (actionLabel != null || canEdit) BadgeRow(Modifier.padding(bottom = Space.s)) {
                            if (actionLabel != null) SecondaryButton(
                                actionLabel,
                                { performDocumentAction(inbox.action, doc, open, onRequestExtraction) },
                                Modifier.testTag("document_action_${doc.id}"),
                            )
                            if (canEdit) TextAction(
                                stringResource(R.string.doc_action_edit),
                                { editingMetadataId = doc.id },
                                Modifier.testTag("document_edit_metadata"),
                            )
                        }
                    }
                }
            }
        }
    }
    if (filterSheetOpen) DocumentFilterSheet(
        applied = filter,
        doctors = state.doctors,
        onApply = { filter = it; filterSheetOpen = false },
        onDismiss = { filterSheetOpen = false },
    )
    editingMetadataId?.let { id -> state.documents.firstOrNull { it.id == id } }?.let { doc ->
        val saved = stringResource(R.string.documents_saved)
        DocumentMetadataEditorDialog(
            document = doc,
            events = state.events,
            repository = repository,
            onDismiss = { editingMetadataId = null },
            onSaved = {
                editingMetadataId = null
                scope.launch { snackbars.showSnackbar(saved) }
            },
        )
    }
}

/**
 * Asks before removing a document (spec §6.2 R8: a delete is a soft delete, never a hard one). Nothing happens until "Delete";
 * while it runs both buttons are off so a second tap cannot delete twice. A failure stays in the dialog so the owner can retry.
 * [scope] outlives this dialog (the document leaves the state, and with it this dialog, as soon as the delete lands), so
 * [onDeleted] still runs.
 */
@Composable
internal fun DeleteDocumentDialog(
    document: HealthDocument,
    repository: HealthRepository,
    scope: CoroutineScope,
    onDismiss: () -> Unit,
    onDeleted: () -> Unit,
) {
    val colors = LocalHealthColors.current
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = colors.s1,
        title = { Text(stringResource(R.string.doc_delete_title), style = HealthType.barTitle.scaled(), color = colors.t1) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                Text(stringResource(R.string.doc_delete_body), style = HealthType.body.scaled(), color = colors.t2)
                if (failed) Text(
                    stringResource(R.string.doc_delete_error),
                    Modifier.testTag("document_delete_error"), style = HealthType.meta.scaled(), color = colors.crit,
                )
            }
        },
        confirmButton = {
            DestructiveAction(
                stringResource(if (busy) R.string.doc_delete_deleting else R.string.doc_delete_confirm),
                {
                    if (!busy) {
                        busy = true
                        failed = false
                        scope.launch {
                            try {
                                repository.softDeleteDocument(document.id)
                                onDeleted()
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                busy = false
                                failed = true
                            }
                        }
                    }
                },
                Modifier.testTag("document_delete_confirm"),
                icon = Icons.Outlined.Delete,
                enabled = !busy,
            )
        },
        dismissButton = { TextAction(stringResource(R.string.doc_delete_cancel), onDismiss, Modifier.testTag("document_delete_cancel"), enabled = !busy) },
    )
}

/** "5 Oct", "Mar 2026" or "2026" by the date's precision, with ", approximate" when the owner marked it so (VIS-07). */
@Composable
private fun documentDateText(doc: HealthDocument, today: LocalDate): String {
    val locale = Locale.getDefault()
    val start = runCatching { DocumentSearchRules.documentDateBounds(doc.documentDate).start }.getOrNull() ?: return doc.documentDate
    val text = when (doc.datePrecision) {
        DatePrecision.DAY -> Formatters.day(start, today, locale)
        DatePrecision.MONTH -> DateTimeFormatter.ofPattern("MMM yyyy", locale).format(start)
        DatePrecision.YEAR -> start.year.toString()
    }
    return if (doc.documentDateApproximate) stringResource(R.string.documents_date_approximate, text) else text
}

// ---------- Filter button, chips and sheet ----------

@Composable
private fun FilterBar(filter: DocumentListFilter, doctors: List<Doctor>, onOpen: () -> Unit, onChange: (DocumentListFilter) -> Unit) = BadgeRow {
    val count = filter.activeCount
    SecondaryButton(
        if (count > 0) stringResource(R.string.documents_filter_count, count) else stringResource(R.string.documents_filter),
        onOpen,
        Modifier.testTag("documents_filter_button"),
    )
    filter.type?.let { type ->
        ActiveFilterChip(type.label(), { onChange(filter.copy(type = null)) }, Modifier.testTag("documents_active_type"))
    }
    if (filter.hasDateRange) {
        val from = filter.dateFrom.trim()
        val to = filter.dateTo.trim()
        val text = when {
            from.isNotEmpty() && to.isNotEmpty() -> stringResource(R.string.documents_chip_from_to, displayDate(from), displayDate(to))
            from.isNotEmpty() -> stringResource(R.string.documents_chip_from, displayDate(from))
            else -> stringResource(R.string.documents_chip_until, displayDate(to))
        }
        ActiveFilterChip(text, { onChange(filter.copy(dateFrom = "", dateTo = "")) }, Modifier.testTag("documents_active_dates"))
    }
    if (filter.hasTag) {
        ActiveFilterChip(stringResource(R.string.documents_chip_tag, filter.tag.trim()), { onChange(filter.copy(tag = "")) }, Modifier.testTag("documents_active_tag"))
    }
    filter.doctorId?.takeIf { it.isNotBlank() }?.let { id ->
        val name = doctors.firstOrNull { it.id == id }?.name ?: stringResource(R.string.documents_chip_doctor_unknown)
        ActiveFilterChip(name, { onChange(filter.copy(doctorId = null)) }, Modifier.testTag("documents_active_doctor"))
    }
    if (filter.abnormalOnly) {
        ActiveFilterChip(stringResource(R.string.documents_filter_abnormal), { onChange(filter.copy(abnormalOnly = false)) }, Modifier.testTag("documents_active_abnormal"))
    }
}

private fun displayDate(iso: String): String = runCatching { Formatters.date(LocalDate.parse(iso)) }.getOrDefault(iso)

/** An applied filter; tapping anywhere on it removes it. The close icon and the border carry the state, not only the tint (VIS-11). */
@Composable
private fun ActiveFilterChip(text: String, onRemove: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalHealthColors.current
    val remove = stringResource(R.string.documents_chip_remove, text)
    val shape = RoundedCornerShape(Radius.control)
    Row(
        modifier.heightIn(min = 44.dp).clip(shape).background(colors.accSoft).border(1.dp, colors.acc, shape)
            .clickable(role = Role.Button, onClickLabel = remove, onClick = onRemove)
            .semantics { contentDescription = remove }
            .padding(start = Space.m, end = Space.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        Text(text, Modifier.weight(1f, fill = false), style = HealthType.badge.scaled(), color = colors.t1)
        Icon(Icons.Outlined.Close, contentDescription = null, tint = colors.t1, modifier = Modifier.size(18.dp))
    }
}

/** The filters in one sheet. The draft is kept in `rememberSaveable`, and nothing is applied until "Show results". */
@Composable
private fun DocumentFilterSheet(
    applied: DocumentListFilter,
    doctors: List<Doctor>,
    onApply: (DocumentListFilter) -> Unit,
    onDismiss: () -> Unit,
) {
    var typeName by rememberSaveable { mutableStateOf(applied.type?.name) }
    var dateFrom by rememberSaveable { mutableStateOf(applied.dateFrom) }
    var dateTo by rememberSaveable { mutableStateOf(applied.dateTo) }
    var tag by rememberSaveable { mutableStateOf(applied.tag) }
    var doctorId by rememberSaveable { mutableStateOf(applied.doctorId) }
    var abnormalOnly by rememberSaveable { mutableStateOf(applied.abnormalOnly) }
    var attempted by rememberSaveable { mutableStateOf(false) }
    val draft = DocumentListFilter(typeName?.let(DocumentType::valueOf), dateFrom, dateTo, tag, doctorId, abnormalOnly)
    val dateError = draft.dateError()
    val colors = LocalHealthColors.current

    FormSheet(stringResource(R.string.documents_filter_sheet_title), onDismiss) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            SheetLabel(stringResource(R.string.documents_filter_type))
            BadgeRow {
                SelectChip(stringResource(R.string.documents_filter_all_types), typeName == null, { typeName = null }, Modifier.testTag("documents_filter_type_all"))
                DocumentType.entries.forEach { type ->
                    SelectChip(type.label(), typeName == type.name, { typeName = if (typeName == type.name) null else type.name }, Modifier.testTag("documents_filter_type_${type.name.lowercase()}"))
                }
            }
            SheetLabel(stringResource(R.string.documents_filter_dates))
            OutlinedTextField(
                dateFrom, { dateFrom = it }, Modifier.fillMaxWidth().testTag("documents_filter_date_from"),
                label = { Text(stringResource(R.string.documents_filter_from)) }, singleLine = true,
                isError = attempted && (dateError == DocumentFilterDateError.InvalidFrom || dateError == DocumentFilterDateError.Reversed),
            )
            OutlinedTextField(
                dateTo, { dateTo = it }, Modifier.fillMaxWidth().testTag("documents_filter_date_to"),
                label = { Text(stringResource(R.string.documents_filter_to)) }, singleLine = true,
                isError = attempted && (dateError == DocumentFilterDateError.InvalidTo || dateError == DocumentFilterDateError.Reversed),
            )
            OutlinedTextField(
                tag, { tag = it }, Modifier.fillMaxWidth().testTag("documents_filter_tag"),
                label = { Text(stringResource(R.string.documents_filter_tag)) }, singleLine = true,
            )
            SheetLabel(stringResource(R.string.documents_filter_results))
            BadgeRow {
                SelectChip(stringResource(R.string.documents_filter_abnormal), abnormalOnly, { abnormalOnly = !abnormalOnly }, Modifier.testTag("documents_filter_abnormal"))
            }
            if (doctors.isNotEmpty()) {
                SheetLabel(stringResource(R.string.documents_filter_doctor))
                BadgeRow {
                    SelectChip(stringResource(R.string.documents_filter_any_doctor), doctorId == null, { doctorId = null }, Modifier.testTag("documents_filter_doctor_all"))
                    doctors.forEach { doctor ->
                        SelectChip(doctor.name, doctorId == doctor.id, { doctorId = if (doctorId == doctor.id) null else doctor.id }, Modifier.testTag("documents_filter_doctor_${doctor.id}"))
                    }
                }
            }
        }
        // Outside the scrolling fields, so the reason is on screen next to the button however the sheet is scrolled.
        if (attempted && dateError != null) Text(
            stringResource(
                when (dateError) {
                    DocumentFilterDateError.InvalidFrom -> R.string.documents_filter_error_from
                    DocumentFilterDateError.InvalidTo -> R.string.documents_filter_error_to
                    DocumentFilterDateError.Reversed -> R.string.documents_filter_error_reversed
                },
            ),
            Modifier.testTag("documents_filter_error"), style = HealthType.meta.scaled(), color = colors.crit,
        )
        PrimaryButton(
            stringResource(R.string.documents_filter_apply),
            {
                attempted = true
                if (draft.dateError() == null) onApply(draft)
            },
            Modifier.fillMaxWidth().testTag("documents_filter_apply"),
        )
        TextAction(
            stringResource(R.string.documents_filter_clear),
            {
                typeName = null; dateFrom = ""; dateTo = ""; tag = ""; doctorId = null; abnormalOnly = false; attempted = false
            },
            Modifier.fillMaxWidth().testTag("documents_filter_clear"),
        )
    }
}

@Composable
private fun SheetLabel(text: String) = Text(text, style = HealthType.rowTitle.scaled(), color = LocalHealthColors.current.t1)

/** A single-choice chip: the selected one gains a check and an accent edge, not only a tint (VIS-11). */
@Composable
private fun SelectChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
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
