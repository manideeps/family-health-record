package com.familyhealth.app.ui

import android.content.res.Resources
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Done
import androidx.compose.material.icons.outlined.Report
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.HighAlertRules
import com.familyhealth.app.domain.logic.LabAliasResolver
import com.familyhealth.app.domain.logic.LabPanelSuggestions
import com.familyhealth.app.domain.logic.CatalogOrigin
import com.familyhealth.app.domain.logic.MedicineCatalog
import com.familyhealth.app.domain.logic.MedicineCatalogRules
import com.familyhealth.app.domain.logic.NearDuplicateRules
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.LabTestAlias
import com.familyhealth.app.domain.model.MedicineCatalogEntry
import com.familyhealth.app.domain.model.Person
import com.familyhealth.app.domain.model.ReviewDraft
import com.familyhealth.app.domain.model.ScheduleType
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.domain.review.ReviewBillField
import com.familyhealth.app.domain.review.ReviewBillItemField
import com.familyhealth.app.domain.review.ReviewBlocker
import com.familyhealth.app.domain.review.ReviewBlockerKind
import com.familyhealth.app.domain.review.ReviewFulfilmentField
import com.familyhealth.app.domain.review.ReviewGrowthField
import com.familyhealth.app.domain.review.ReviewLabField
import com.familyhealth.app.domain.review.ReviewMedicineField
import com.familyhealth.app.domain.review.ReviewNextVaccineField
import com.familyhealth.app.domain.review.ReviewPresentation
import com.familyhealth.app.domain.review.ReviewReadiness
import com.familyhealth.app.domain.review.ReviewRegion
import com.familyhealth.app.domain.review.ReviewRegions
import com.familyhealth.app.domain.review.ReviewRowType
import com.familyhealth.app.domain.review.ReviewVaccineField
import com.familyhealth.app.domain.review.ReviewVisitField
import com.familyhealth.app.domain.review.ReviewVitalField
import com.familyhealth.app.domain.review.ReviewedExtractionMapper
import com.familyhealth.app.integration.export.PersonCsvDriveExport
import com.familyhealth.app.integration.extraction.StrongRead
import com.familyhealth.app.integration.gemini.GeminiCostEstimator
import com.familyhealth.app.platform.MedicineCatalogSeedLoader
import com.familyhealth.app.ui.design.BadgeRow
import com.familyhealth.app.ui.design.DestructiveAction
import com.familyhealth.app.ui.design.EmptyState
import com.familyhealth.app.ui.design.FormSheet
import com.familyhealth.app.ui.design.Formatters
import com.familyhealth.app.ui.design.HealthCard
import com.familyhealth.app.ui.design.HealthTopBar
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.HighAlertBadge
import com.familyhealth.app.ui.design.ListRow
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.MetaLines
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
import com.familyhealth.app.ui.design.WeekdayChips
import com.familyhealth.app.ui.design.defaultIcon
import com.familyhealth.app.ui.design.scaled
import com.familyhealth.app.ui.design.weekdayCodes
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Wiring for "Read again with stronger model". [modelId] is the model such a read would use with the current AI settings
 * (null when none is available); it may read settings, so it is called off the main thread. [onRequest] queues the read.
 */
class StrongReadAction(val modelId: () -> String?, val onRequest: (HealthDocument) -> Unit)

/**
 * State-driven review queue on the v3 kit (DESIGN-V3 slice 7). [initialDocumentId] is optional for a caller that
 * comes from a specific captured document; it is consumed once so a rejected/replaced draft cannot reopen.
 */
@Composable
internal fun ReviewScreen(
    state: HealthState,
    onBack: () -> Unit,
    repository: HealthRepository,
    scope: CoroutineScope,
    snackbars: SnackbarHostState,
    onOpenDocument: (HealthDocument) -> Unit,
    onRequestExtraction: (HealthDocument) -> Unit,
    initialDocumentId: String? = null,
    strongRead: StrongReadAction? = null,
) {
    // Both are saved: with only the open id saved, the initial-document effect would fire again after a restore and
    // swap the editor to another document.
    var openedDocumentId by rememberSaveable { mutableStateOf<String?>(null) }
    var initialConsumed by rememberSaveable(initialDocumentId) { mutableStateOf(false) }
    val opened = state.reviewQueue.firstOrNull { it.document.id == openedDocumentId }

    LaunchedEffect(initialDocumentId, state.reviewQueue, initialConsumed) {
        if (!initialConsumed && initialDocumentId != null) {
            state.reviewQueue.firstOrNull { it.document.id == initialDocumentId }?.let { draft ->
                openedDocumentId = draft.document.id
                initialConsumed = true
            }
        }
    }
    // The draft is always resolved from the latest state rather than held as a stale object. After a restore the state is
    // empty until it loads, so only a loaded state without the draft closes the editor.
    val stateLoaded = state.people.isNotEmpty()
    LaunchedEffect(openedDocumentId, state.reviewQueue, stateLoaded) {
        val requestedId = openedDocumentId
        if (stateLoaded && requestedId != null && state.reviewQueue.none { it.document.id == requestedId }) {
            openedDocumentId = null
        }
    }
    if (opened == null && openedDocumentId != null && !stateLoaded) {
        Box(Modifier.fillMaxSize().testTag("review_restoring"))
        return
    }

    if (opened != null) {
        ReviewEditor(
            draft = opened,
            state = state,
            repository = repository,
            scope = scope,
            snackbars = snackbars,
            onOpenDocument = onOpenDocument,
            onRequestExtraction = onRequestExtraction,
            strongRead = strongRead,
            onClose = { openedDocumentId = null },
        )
        return
    }

    val colors = LocalHealthColors.current
    val personColors = PersonColors.forPeople(state.people)
    Column(Modifier.fillMaxSize().testTag("review_queue")) {
        HealthTopBar(
            title = stringResource(R.string.review_queue_title),
            onBack = onBack,
            marker = state.demoLabel.takeIf { state.isDemoDataVisible },
        )
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Space.l, end = Space.l, bottom = Space.xxxl),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            item(key = "subtitle") {
                Text(stringResource(R.string.review_queue_subtitle), style = HealthType.meta.scaled(), color = colors.t2)
            }
            if (state.reviewQueue.isEmpty()) {
                item(key = "empty") { EmptyState(Icons.Outlined.TaskAlt, stringResource(R.string.review_queue_empty)) }
            }
            items(state.reviewQueue, key = { it.document.id }) { row ->
                val owner = state.people.firstOrNull { it.id == row.document.personId }
                ReviewQueueRow(
                    row = row,
                    owner = owner,
                    ownerColor = personColors[owner?.id] ?: colors.t3,
                    onOpen = { openedDocumentId = row.document.id },
                    modifier = Modifier.testTag("review_queue_${row.document.id}"),
                )
            }
            item(key = "policy") { Text(stringResource(R.string.review_policy), style = HealthType.meta.scaled(), color = colors.t3) }
        }
    }
}

@Composable
private fun ReviewQueueRow(row: ReviewDraft, owner: Person?, ownerColor: Color, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalHealthColors.current
    // The same "uncertain" rule as the editor, never the raw confidence map.
    val presentation = remember(row.extraction.id, row.correctedJson) { runCatching { ReviewedExtractionMapper.parse(row) }.getOrNull() }
    val toCheck = presentation?.let(::reviewUncertainCount) ?: 0
    val differs = row.extraction.disagreements.isNotEmpty()
    HealthCard(modifier.clickable(onClick = onOpen)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            if (owner != null) {
                PersonAvatar(owner.name, ownerColor)
                Text(owner.name, style = HealthType.rowTitle.scaled(), color = colors.t1)
            } else {
                Text(stringResource(R.string.review_owner_missing_short), style = HealthType.rowTitle.scaled(), color = colors.crit)
            }
        }
        Text(row.document.title, style = HealthType.cardTitle.scaled(), color = colors.t1)
        MetaLines(listOf(row.document.type.label(), reviewDateText(row.document.documentDate)))
        if (toCheck > 0 || differs || presentation == null || owner == null) BadgeRow {
            if (toCheck > 0) StatusBadge(StatusRole.Attention, pluralStringResource(R.plurals.review_to_check, toCheck, toCheck))
            if (differs) StatusBadge(StatusRole.Warn, stringResource(R.string.review_queue_second_read))
            if (presentation == null) StatusBadge(StatusRole.Warn, stringResource(R.string.review_queue_draft_unreadable))
            if (owner == null) StatusBadge(StatusRole.Critical, stringResource(R.string.review_owner_missing_short))
        }
        TextAction(stringResource(R.string.review_queue_open), onOpen)
    }
}

private enum class ReviewSubmit { Save, Confirm, Reject, ChangeOwner }
private enum class PendingReviewExit { Close, OpenOriginal, Reread, RereadStrong }

/** Maps list positions to row keys so the "Show" action can scroll to the row that blocks Confirm. */
private class ItemIndex {
    private val positions = HashMap<String, Int>()
    private var next = 0
    fun reset() { positions.clear(); next = 0 }
    fun record(key: String) { positions[key] = next++ }
    operator fun get(key: String): Int? = positions[key]
}

private fun LazyListScope.entry(index: ItemIndex, key: String, content: @Composable LazyItemScope.() -> Unit) {
    index.record(key)
    item(key = key, content = content)
}

@Composable
private fun ReviewEditor(
    draft: ReviewDraft,
    state: HealthState,
    repository: HealthRepository,
    scope: CoroutineScope,
    snackbars: SnackbarHostState,
    onOpenDocument: (HealthDocument) -> Unit,
    onRequestExtraction: (HealthDocument) -> Unit,
    strongRead: StrongReadAction?,
    onClose: () -> Unit,
) {
    val parsed = remember(draft.extraction.id, draft.correctedJson) {
        runCatching { sanitizeForSafety(ReviewedExtractionMapper.parse(draft), draft.document.isBackfill) }
    }
    if (parsed.isFailure) {
        MalformedReviewEditor(
            draft, state, repository, scope, snackbars, onOpenDocument, onRequestExtraction, strongRead, onClose, parsed.exceptionOrNull()?.message,
        )
        return
    }
    val context = LocalContext.current
    val res = context.resources
    val is24Hour = DateFormat.is24HourFormat(context)
    // The medicine catalog only suggests (spec 6.3): the bundled seed, the household's own additions and the medicines already saved.
    val medicineSeed = remember { MedicineCatalogSeedLoader.fromAssets(context) }
    val medicineCatalog = remember(medicineSeed, state.medicineCatalogCustom, state.medicines) {
        MedicineCatalog(medicineSeed, state.medicineCatalogCustom, state.medicines)
    }
    val colors = LocalHealthColors.current
    // Unsaved edits survive a configuration change and process death through the mapper's `_reviewEditor` object (see
    // ReviewSavedState); edits saved for another extraction are discarded.
    val unedited = parsed.getOrThrow()
    var edited by rememberSaveable(
        draft.extraction.id, draft.correctedJson,
        stateSaver = reviewEditedSaver(draft, unedited) { sanitizeForSafety(it, draft.document.isBackfill) },
    ) { mutableStateOf(unedited) }
    LaunchedEffect(state, edited.documentDate, edited.labResults, draft.document.id, draft.document.isBackfill) {
        val fulfilment = ReviewedExtractionMapper.fulfilmentContext(state, draft, edited) ?: return@LaunchedEffect
        edited = ReviewedExtractionMapper.syncOrderFulfilments(edited, fulfilment)
    }
    // An AI patient-match answer is evidence to review, never the household's confirmation.
    // Survives a configuration change only: the saved value carries a per-process token plus the extraction and owner,
    // so process death, another document or another owner always asks again.
    var personChecked by rememberSaveable(
        draft.extraction.id, draft.correctedJson, draft.document.personId,
        stateSaver = reviewPersonCheckedSaver(draft.extraction.id, draft.document.personId),
    ) { mutableStateOf(false) }
    var visitChecked by rememberSaveable(
        draft.extraction.id, draft.correctedJson,
        stateSaver = reviewVisitCheckedSaver(draft.extraction.id),
    ) { mutableStateOf(false) }
    // `busy` is never saved: a running save or confirm does not survive the activity.
    var busy by remember(draft.extraction.id) { mutableStateOf<ReviewSubmit?>(null) }
    var rejectDialog by rememberSaveable(draft.extraction.id) { mutableStateOf(false) }
    var pendingExit by rememberSaveable(draft.extraction.id, stateSaver = enumNameSaver<PendingReviewExit>()) { mutableStateOf<PendingReviewExit?>(null) }
    var actionError by rememberSaveable(draft.extraction.id) { mutableStateOf<String?>(null) }
    var showPages by rememberSaveable(draft.extraction.id) { mutableStateOf(false) }
    var showWholePage by rememberSaveable(draft.extraction.id) { mutableStateOf(false) }
    var showChangeOwner by rememberSaveable(draft.extraction.id) { mutableStateOf(false) }
    var pendingOwnerId by rememberSaveable(draft.extraction.id) { mutableStateOf<String?>(null) }
    // The AI's "name matches" hint described the person the draft was read for, so it is not shown once the owner changes.
    var ownerChanged by rememberSaveable(draft.extraction.id) { mutableStateOf(false) }
    var originalCollapsed by rememberSaveable(draft.document.id) { mutableStateOf(false) }
    var nearDuplicateMatches by remember(draft.extraction.id) { mutableStateOf<List<NearDuplicateRules.Match>>(emptyList()) }
    var showNearDuplicate by rememberSaveable(draft.extraction.id) { mutableStateOf(false) }
    // The near-duplicate check runs once per editor session; after a restore it only refreshes the matches, so a
    // dismissed dialog stays dismissed.
    var nearDuplicateChecked by rememberSaveable(draft.extraction.id) { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val listState = rememberLazyListState()
    val itemIndex = remember { ItemIndex() }
    val uiScope = rememberCoroutineScope()
    LaunchedEffect(draft.document.id, draft.extraction.id) {
        val matches = repository.findNearDuplicates(draft.document.id)
        nearDuplicateMatches = matches
        if (!nearDuplicateChecked) showNearDuplicate = matches.isNotEmpty()
        nearDuplicateChecked = true
    }
    val documentPages = remember(state.documentPages, draft.document.id) { state.documentPages.filter { it.documentId == draft.document.id } }
    // Row boxes the model returned, read from the stored raw JSON; a row without one has no "Show on page".
    val regions = remember(draft.extraction.id, draft.extraction.promptVersion, documentPages.size, draft.document.pageCount) {
        ReviewRegions.parse(
            draft.extraction.rawJson, draft.extraction.promptVersion,
            pageCount = maxOf(documentPages.size, draft.document.pageCount).takeIf { it > 0 },
        )
    }
    // The row key ("lab_1") whose box the whole-page sheet highlights; null opens the plain whole page.
    var wholePageRow by rememberSaveable(draft.extraction.id) { mutableStateOf<String?>(null) }
    fun showOnPage(key: String, region: ReviewRegion?): (() -> Unit)? = region?.let { { wholePageRow = key; showWholePage = true } }
    LaunchedEffect(busy) { if (busy != null) focusManager.clearFocus(force = true) }
    val dirty = edited != parsed.getOrThrow() || personChecked || visitChecked

    // The row-by-row reasons Confirm is not available yet. The mapper keeps its own checks as the backstop.
    val owner = state.people.firstOrNull { it.id == draft.document.personId }
    val ownerColor = PersonColors.forPeople(state.people)[owner?.id] ?: colors.t3
    // In the order the form shows them (uncertain rows first), so the reason and "Show" point at what the person sees first.
    val blockers = remember(edited, personChecked, draft.document.isBackfill) {
        reviewBlockersInDisplayOrder(ReviewReadiness.blockers(edited, personChecked, draft.document.isBackfill), edited)
    }
    val firstReason = when {
        owner == null -> res.getString(R.string.review_reason_owner_missing)
        else -> blockers.firstOrNull()?.let { reviewBlockerReason(res, it, edited, owner.name) }
    }
    val moreReasons = if (owner == null) blockers.size else (blockers.size - 1).coerceAtLeast(0)
    val firstBlockerKey = if (owner == null) "owner" else blockers.firstOrNull()?.itemKey()

    val strongOffered = rememberStrongReadOffered(strongRead, draft.extraction.model)
    fun finishExit(exit: PendingReviewExit) {
        when (exit) {
            PendingReviewExit.Close -> onClose()
            PendingReviewExit.OpenOriginal -> onOpenDocument(draft.document)
            PendingReviewExit.Reread -> onRequestExtraction(draft.document)
            PendingReviewExit.RereadStrong -> strongRead?.onRequest?.invoke(draft.document)
        }
    }
    fun requestExit(exit: PendingReviewExit) {
        if (busy != null) return
        if (dirty) pendingExit = exit else finishExit(exit)
    }
    fun save(exit: PendingReviewExit? = null) {
        if (busy != null) return
        val payload = ReviewedExtractionMapper.draftJson(edited)
        busy = ReviewSubmit.Save
        actionError = null
        scope.launch {
            runCatching { repository.saveReviewCorrection(draft.extraction.id, payload) }
                .onSuccess {
                    exit?.let(::finishExit)
                    snackbars.showSnackbar(
                        res.getString(if (exit == PendingReviewExit.Close) R.string.review_snack_saved_later else R.string.review_snack_saved),
                    )
                }
                .onFailure { error -> error.rethrowCancellation(); actionError = error.message ?: res.getString(R.string.review_error_save) }
            busy = null
        }
    }
    fun changeOwner(target: Person) {
        if (busy != null || target.id == draft.document.personId) return
        busy = ReviewSubmit.ChangeOwner
        actionError = null
        scope.launch {
            runCatching { repository.reassignDocumentOwner(draft.document.id, target.id) }
                .onSuccess {
                    // The tick belonged to the previous owner: the person must be confirmed again for the new one.
                    personChecked = false
                    ownerChanged = true
                    // Not awaited: a snackbar only returns once it is dismissed, which would keep the editor busy.
                    scope.launch { snackbars.showSnackbar(res.getString(R.string.review_snack_owner_changed, target.name)) }
                }
                .onFailure { error -> error.rethrowCancellation(); actionError = error.message ?: res.getString(R.string.review_error_change_owner) }
            pendingOwnerId = null
            showChangeOwner = false
            busy = null
        }
    }
    BackHandler { if (busy == null) requestExit(PendingReviewExit.Close) }

    ReviewEditorLayout(
        title = stringResource(R.string.review_title),
        marker = state.demoLabel.takeIf { state.isDemoDataVisible },
        onClose = { requestExit(PendingReviewExit.Close) },
        listState = listState,
        busy = busy != null,
        pinned = { maxImageHeight ->
            ReviewOriginalPane(
                document = draft.document,
                pages = documentPages,
                collapsed = originalCollapsed,
                onCollapsedChange = { originalCollapsed = it },
                onWholePage = { wholePageRow = null; showWholePage = true },
                maxImageHeight = maxImageHeight,
            )
        },
        bottomBar = {
            ReviewActionBar(
                busy = busy,
                reason = firstReason.takeIf { busy == null },
                moreReasons = moreReasons,
                onShow = firstBlockerKey?.let { key ->
                    {
                        itemIndex[key]?.let { position -> uiScope.launch { listState.animateScrollToItem(position) } }
                    }
                },
                actionError = actionError,
                onSave = { save(PendingReviewExit.Close) },
                saveEnabled = true,
                onReread = {
                    actionError = null
                    requestExit(PendingReviewExit.Reread)
                },
                onRereadStrong = if (strongOffered) {
                    {
                        actionError = null
                        requestExit(PendingReviewExit.RereadStrong)
                    }
                } else null,
                onReject = { rejectDialog = true },
                confirmEnabled = firstReason == null,
                onConfirm = {
                    if (busy == null && owner != null && blockers.isEmpty()) {
                        val confirmationSnapshot = edited.copy(
                            patientNameMatches = if (personChecked) "true" else "false",
                            nextVisit = edited.nextVisit?.takeIf { visitChecked },
                        )
                        busy = ReviewSubmit.Confirm
                        actionError = null
                        scope.launch {
                            runCatching {
                                val fulfilment = ReviewedExtractionMapper.fulfilmentContext(state, draft, confirmationSnapshot)
                                val command = ReviewedExtractionMapper.toCommand(draft, confirmationSnapshot, fulfilment)
                                repository.confirmExtraction(command)
                                PersonCsvDriveExport.uploadAfterConfirm(repository, owner.id, owner.name, command.payload)
                            }.onSuccess {
                                onClose()
                                snackbars.showSnackbar(res.getString(R.string.review_snack_confirmed))
                            }.onFailure { error ->
                                error.rethrowCancellation()
                                actionError = error.message ?: res.getString(R.string.review_error_confirm)
                            }
                            busy = null
                        }
                    }
                },
            )
        },
    ) {
        itemIndex.reset()
        val uncertainCount = reviewUncertainCount(edited)
        entry(itemIndex, "owner") {
            OwnerCard(
                draft = draft,
                owner = owner,
                ownerColor = ownerColor,
                patientMatch = if (ownerChanged) "unknown" else edited.patientNameMatches,
                personChecked = personChecked,
                onPersonChecked = { personChecked = it },
                onChangeOwner = { showChangeOwner = true },
                changeOwnerEnabled = busy == null,
                documentDate = edited.documentDate,
                onDocumentDate = { edited = edited.copy(documentDate = it) },
                onOpenOriginal = { requestExit(PendingReviewExit.OpenOriginal) },
                onManagePages = { showPages = true },
            )
        }
        if (uncertainCount > 0) entry(itemIndex, "summary") {
            Notice(StatusRole.Attention, pluralStringResource(R.plurals.review_summary_to_check, uncertainCount, uncertainCount))
        }
        edited.warnings.forEachIndexed { index, warning -> entry(itemIndex, "warning_$index") { Notice(StatusRole.Warn, warning) } }
        if (edited.medicines.isNotEmpty()) entry(itemIndex, "header_medicines") {
            SectionHeader(stringResource(R.string.review_section_medicines, edited.medicines.size))
        }
        // Sorting only changes display order. Each update uses the original mapper index.
        edited.medicines.indices.sortedWith(compareBy<Int> { !edited.medicineNeedsCheck(it) }.thenBy { it }).forEach { index ->
            entry(itemIndex, "medicine_$index") {
                val medicine = edited.medicines[index]
                MedicineReviewField(
                    field = medicine,
                    index = index,
                    catalog = medicineCatalog,
                    onAddToCatalog = { brand, salt, done ->
                        scope.launch {
                            runCatching {
                                repository.upsertMedicineCatalogEntry(
                                    MedicineCatalogEntry(
                                        id = "",
                                        brand = brand,
                                        brandKey = "",
                                        salt = salt,
                                        audit = AuditStamp(System.currentTimeMillis(), System.currentTimeMillis(), "local", "Review"),
                                    ),
                                )
                            }.onSuccess {
                                done(true)
                                snackbars.showSnackbar(res.getString(R.string.review_medicine_catalog_added))
                            }.onFailure { error ->
                                error.rethrowCancellation()
                                done(false)
                                snackbars.showSnackbar(error.message ?: res.getString(R.string.review_medicine_catalog_add_failed))
                            }
                        }
                    },
                    documentDate = edited.documentDate,
                    isBackfill = draft.document.isBackfill,
                    res = res,
                    is24Hour = is24Hour,
                    modifier = Modifier.testTag("review_medicine_$index"),
                    differs = index in edited.secondRead.medicines,
                    onShowOnPage = showOnPage("medicine_$index", regions.medicines[index]),
                    showOnPageTag = "review_show_on_page_medicine_$index",
                    onWeekday = { day ->
                        // A schedule change is the edit most worth re-checking against the original, so like every other
                        // edit it clears "I checked this" and the daily acknowledgement (applyEdit).
                        val applied = medicine.applyEdit(medicine.withWeekdayToggled(day))
                        edited = edited.copy(medicines = edited.medicines.toMutableList().also { it[index] = applied })
                    },
                ) { changed ->
                    edited = edited.copy(medicines = edited.medicines.toMutableList().also { it[index] = medicine.applyEdit(changed) })
                }
            }
        }
        if (edited.labResults.isNotEmpty()) entry(itemIndex, "header_labs") {
            SectionHeader(stringResource(R.string.review_section_labs, edited.labResults.size))
        }
        edited.labResults.indices.sortedWith(compareBy<Int> { !edited.labNeedsCheck(it) }.thenBy { it }).forEach { index ->
            entry(itemIndex, "lab_$index") {
                val lab = edited.labResults[index]
                val facilityId = edited.bill?.facilityId
                LabReviewField(
                    field = lab,
                    catalog = state.labCatalog,
                    aliases = state.labTestAliases,
                    facilityId = facilityId,
                    modifier = Modifier.testTag("review_lab_$index"),
                    differs = index in edited.secondRead.labResults,
                    onShowOnPage = showOnPage("lab_$index", regions.labResults[index]),
                    showOnPageTag = "review_show_on_page_lab_$index",
                    onSaveAlias = { code ->
                        scope.launch {
                            runCatching {
                                repository.upsertLabTestAlias(
                                    LabTestAlias(
                                        id = UUID.randomUUID().toString(),
                                        facilityId = facilityId,
                                        aliasText = lab.asWritten.ifBlank { lab.testName },
                                        code = code,
                                        unitAsPrinted = lab.unit.ifBlank { null },
                                        audit = AuditStamp(System.currentTimeMillis(), System.currentTimeMillis(), "local", "Review"),
                                    ),
                                )
                            }.onSuccess {
                                snackbars.showSnackbar(res.getString(R.string.review_lab_saved_alias))
                                edited = edited.copy(
                                    labResults = edited.labResults.toMutableList().also { it[index] = lab.copy(testName = code, verified = false) },
                                )
                            }.onFailure { error ->
                                snackbars.showSnackbar(error.message ?: res.getString(R.string.review_lab_alias_failed))
                            }
                        }
                    },
                ) { changed ->
                    val safeChange = if (changed != lab && changed.verified == lab.verified) changed.copy(verified = false) else changed
                    edited = edited.copy(labResults = edited.labResults.toMutableList().also { it[index] = safeChange })
                }
            }
        }
        if (edited.orderFulfilments.isNotEmpty()) {
            entry(itemIndex, "header_orders") { SectionHeader(stringResource(R.string.review_section_orders)) }
            edited.orderFulfilments.forEach { row ->
                entry(itemIndex, "fulfil_${row.orderId}") {
                    OrderFulfilmentReviewField(field = row, modifier = Modifier.testTag("review_fulfil_${row.orderId}")) { changed ->
                        edited = edited.copy(
                            orderFulfilments = edited.orderFulfilments.map { current -> if (current.orderId == changed.orderId) changed else current },
                        )
                    }
                }
            }
        }
        if (edited.vitals.isNotEmpty()) entry(itemIndex, "header_vitals") {
            SectionHeader(stringResource(R.string.review_section_vitals, edited.vitals.size))
        }
        edited.vitals.indices.sortedWith(compareBy<Int> { !edited.vitalNeedsCheck(it) }.thenBy { it }).forEach { index ->
            entry(itemIndex, "vital_$index") {
                val vital = edited.vitals[index]
                VitalReviewField(
                    vital, Modifier.testTag("review_vital_$index"),
                    differs = index in edited.secondRead.vitals,
                    onShowOnPage = showOnPage("vital_$index", regions.vitals[index]),
                    showOnPageTag = "review_show_on_page_vital_$index",
                ) { changed ->
                    val safeChange = if (changed != vital && changed.checked == vital.checked) changed.copy(checked = false) else changed
                    edited = edited.copy(vitals = edited.vitals.toMutableList().also { it[index] = safeChange })
                }
            }
        }
        edited.visit?.let { visit ->
            val discharge = draft.document.type == DocumentType.DISCHARGE_SUMMARY
            entry(itemIndex, "header_visit") {
                SectionHeader(stringResource(if (discharge) R.string.review_section_discharge else R.string.review_section_visit))
            }
            entry(itemIndex, "visit") {
                VisitReviewField(
                    field = visit, isDischarge = discharge, modifier = Modifier.testTag("review_visit_details"),
                    differs = edited.secondRead.visit,
                ) { changed ->
                    val safeChange = if (changed != visit && changed.checked == visit.checked) changed.copy(checked = false) else changed
                    edited = edited.copy(visit = safeChange)
                }
            }
        }
        if (draft.document.type == DocumentType.GROWTH_SHEET) edited.growth?.let { growth ->
            entry(itemIndex, "header_growth") { SectionHeader(stringResource(R.string.review_section_growth)) }
            entry(itemIndex, "growth") {
                GrowthReviewField(
                    field = growth, modifier = Modifier.testTag("review_growth_details"), differs = edited.secondRead.growth,
                ) { changed ->
                    val safeChange = if (changed != growth && changed.checked == growth.checked) changed.copy(checked = false) else changed
                    edited = edited.copy(growth = safeChange)
                }
            }
        }
        if (edited.vaccinesGiven.isNotEmpty()) entry(itemIndex, "header_vaccines") {
            SectionHeader(
                stringResource(
                    if (draft.document.type == DocumentType.VACCINE_CARD) R.string.review_section_vaccine_card else R.string.review_section_vaccines_given,
                    edited.vaccinesGiven.size,
                ),
            )
        }
        edited.vaccinesGiven.indices.sortedWith(compareBy<Int> { !edited.vaccineNeedsCheck(it) }.thenBy { it }).forEach { index ->
            entry(itemIndex, "vaccine_$index") {
                val vaccine = edited.vaccinesGiven[index]
                VaccineReviewField(
                    vaccine, Modifier.testTag("review_vaccine_$index"),
                    differs = index in edited.secondRead.vaccinesGiven,
                    onShowOnPage = showOnPage("vaccine_$index", regions.vaccinesGiven[index]),
                    showOnPageTag = "review_show_on_page_vaccine_$index",
                ) { changed ->
                    val safeChange = if (changed != vaccine && changed.checked == vaccine.checked) changed.copy(checked = false) else changed
                    edited = edited.copy(vaccinesGiven = edited.vaccinesGiven.toMutableList().also { it[index] = safeChange })
                }
            }
        }
        if (edited.nextVaccines.isNotEmpty()) {
            entry(itemIndex, "header_next_vaccines") {
                SectionHeader(stringResource(R.string.review_section_next_vaccines, edited.nextVaccines.size))
            }
            edited.nextVaccines.indices.sortedWith(compareBy<Int> { !edited.nextVaccineNeedsCheck(it) }.thenBy { it }).forEach { index ->
                entry(itemIndex, "next_vaccine_$index") {
                    val nextVaccine = edited.nextVaccines[index]
                    NextVaccineReviewField(
                        nextVaccine, Modifier.testTag("review_next_vaccine_$index"), differs = index in edited.secondRead.nextVaccines,
                    ) { changed ->
                        val safeChange = if (changed != nextVaccine && changed.checked == nextVaccine.checked) changed.copy(checked = false) else changed
                        edited = edited.copy(nextVaccines = edited.nextVaccines.toMutableList().also { it[index] = safeChange })
                    }
                }
            }
        }
        edited.bill?.let { bill ->
            entry(itemIndex, "header_bill") { SectionHeader(stringResource(R.string.review_section_bill)) }
            entry(itemIndex, "bill") {
                BillReviewField(
                    field = bill, facilities = state.facilities, modifier = Modifier.testTag("review_bill_details"),
                    differs = edited.secondRead.bill,
                ) { changed ->
                    val safeChange = if (changed != bill && changed.checked == bill.checked) changed.copy(checked = false) else changed
                    edited = edited.copy(bill = safeChange)
                }
            }
        }
        edited.nextVisit?.let { visit ->
            val panelSuggestions = LabPanelSuggestions.suggestForTexts(visit.orders, state.labCatalog)
            if (panelSuggestions.isNotEmpty()) entry(itemIndex, "panel_suggestion") {
                HealthCard(Modifier.testTag("review_panel_suggestion_banner")) {
                    val suggestion = panelSuggestions.first()
                    Text(stringResource(R.string.review_panel_title, suggestion.panelName), style = HealthType.cardTitle.scaled(), color = colors.t1)
                    Text(stringResource(R.string.review_panel_body, suggestion.summary), style = HealthType.body.scaled(), color = colors.t2)
                    SecondaryButton(
                        text = stringResource(R.string.review_panel_apply, suggestion.panelCode),
                        onClick = {
                            visitChecked = false
                            val current = edited.nextVisit ?: return@SecondaryButton
                            val consolidated = LabPanelSuggestions.consolidateTexts(current.orders, suggestion.panelCode, state.labCatalog)
                            edited = edited.copy(nextVisit = current.copy(orders = consolidated))
                        },
                        modifier = Modifier.testTag("review_apply_panel_suggestion"),
                    )
                }
            }
            entry(itemIndex, "next_visit") {
                HealthCard {
                    Text(
                        stringResource(if (draft.document.type == DocumentType.GROWTH_SHEET) R.string.review_next_visit_growth else R.string.review_next_visit_document),
                        style = HealthType.cardTitle.scaled(), color = colors.t1,
                    )
                    ReviewTextField(visit.date, stringResource(R.string.review_next_visit_date), { changed ->
                        visitChecked = false
                        edited = edited.copy(nextVisit = visit.copy(date = changed))
                    })
                    visit.orders.forEachIndexed { index, order ->
                        ReviewTextField(order, stringResource(R.string.review_next_visit_order), { changed ->
                            visitChecked = false
                            edited = edited.copy(nextVisit = visit.copy(orders = visit.orders.toMutableList().also { it[index] = changed }))
                        })
                    }
                    CheckRow(
                        checked = visitChecked,
                        onChange = { visitChecked = it },
                        text = stringResource(if (draft.document.isBackfill) R.string.review_next_visit_backfill else R.string.review_next_visit_check),
                        enabled = !draft.document.isBackfill,
                    )
                }
            }
        }
        entry(itemIndex, "footnote") {
            Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                Text(stringResource(R.string.review_policy), style = HealthType.meta.scaled(), color = colors.t3)
                draft.extraction.costMicros?.let { micros ->
                    Text(
                        stringResource(R.string.review_cost, GeminiCostEstimator.formatUsd(micros)),
                        style = HealthType.meta.scaled(), color = colors.t3,
                    )
                }
            }
        }
    }
    pendingExit?.let { exit ->
        UnsavedReviewDialog(
            saving = busy == ReviewSubmit.Save,
            onSave = { pendingExit = null; save(exit) },
            onDiscard = {
                edited = parsed.getOrThrow()
                personChecked = false
                visitChecked = false
                pendingExit = null
                finishExit(exit)
            },
            onKeepEditing = { if (busy == null) pendingExit = null },
        )
    }
    if (rejectDialog) {
        RejectReviewDialog(
            busy = busy == ReviewSubmit.Reject,
            onDismiss = { if (busy == null) rejectDialog = false },
            onConfirm = {
                if (busy == null) {
                    busy = ReviewSubmit.Reject
                    actionError = null
                    scope.launch {
                        runCatching { repository.rejectExtraction(draft.extraction.id) }
                            .onSuccess { onClose(); snackbars.showSnackbar(res.getString(R.string.review_snack_rejected)) }
                            .onFailure { error -> error.rethrowCancellation(); actionError = error.message ?: res.getString(R.string.review_error_reject) }
                        busy = null
                        rejectDialog = false
                    }
                }
            },
        )
    }
    if (showPages) {
        DocumentPagesEditorDialog(
            document = draft.document,
            pages = documentPages,
            repository = repository,
            onDismiss = { showPages = false },
            onChanged = { scope.launch { snackbars.showSnackbar(res.getString(R.string.review_snack_pages)) } },
        )
    }
    if (showChangeOwner) {
        ChangeOwnerSheet(
            people = state.people,
            currentOwnerId = draft.document.personId,
            colors = PersonColors.forPeople(state.people),
            busy = busy == ReviewSubmit.ChangeOwner,
            onPick = { pendingOwnerId = it.id },
            onDismiss = { if (busy == null) { showChangeOwner = false; pendingOwnerId = null } },
        )
    }
    state.people.firstOrNull { it.id == pendingOwnerId }?.let { target ->
        ChangeOwnerConfirmDialog(
            name = target.name,
            busy = busy == ReviewSubmit.ChangeOwner,
            onDismiss = { if (busy == null) pendingOwnerId = null },
            onConfirm = { changeOwner(target) },
        )
    }
    if (showWholePage) {
        val target = wholePageRow?.let(regions::forKey)
        ReviewWholePageSheet(draft.document, documentPages, initialPage = target?.page ?: 0, highlight = target) {
            showWholePage = false
            wholePageRow = null
        }
    }
    if (showNearDuplicate && nearDuplicateMatches.isNotEmpty()) {
        NearDuplicateMergeDialog(
            source = draft.document,
            matches = nearDuplicateMatches,
            repository = repository,
            onDismiss = { showNearDuplicate = false },
            onMerged = {
                scope.launch { snackbars.showSnackbar(res.getString(R.string.review_snack_merged)) }
                onClose()
            },
        )
    }
}

/** Owner header, person confirmation, document date and the original (R-8; DESIGN-V3 section 4: Review binds to `document.personId`). */
@Composable
private fun OwnerCard(
    draft: ReviewDraft,
    owner: Person?,
    ownerColor: Color,
    patientMatch: String,
    personChecked: Boolean,
    onPersonChecked: (Boolean) -> Unit,
    onChangeOwner: () -> Unit,
    changeOwnerEnabled: Boolean,
    documentDate: String,
    onDocumentDate: (String) -> Unit,
    onOpenOriginal: () -> Unit,
    onManagePages: () -> Unit,
) {
    val colors = LocalHealthColors.current
    HealthCard(Modifier.testTag("review_owner")) {
        if (owner != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m)) {
                PersonAvatar(owner.name, ownerColor, size = 40.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    Text(owner.name, style = HealthType.cardTitle.scaled(), color = colors.t1)
                    MetaLines(listOf(draft.document.title, "${draft.document.type.label()} · ${reviewDateText(draft.document.documentDate)}"))
                }
                TextAction(stringResource(R.string.review_change_owner), onChangeOwner, Modifier.testTag("review_change_owner"), enabled = changeOwnerEnabled)
            }
            CheckRow(
                checked = personChecked,
                onChange = onPersonChecked,
                text = stringResource(R.string.review_person_check, owner.name),
                modifier = Modifier.testTag("review_patient_check"),
            )
            Text(
                stringResource(
                    when (patientMatch.trim().lowercase()) {
                        "true" -> R.string.review_person_match_true
                        "false" -> R.string.review_person_match_false
                        else -> R.string.review_person_match_unknown
                    },
                ),
                style = HealthType.meta.scaled(), color = colors.t2,
            )
        } else {
            MetaLines(listOf(draft.document.title, "${draft.document.type.label()} · ${reviewDateText(draft.document.documentDate)}"))
            Notice(StatusRole.Critical, stringResource(R.string.review_owner_missing), Modifier.testTag("review_owner_missing"))
            TextAction(stringResource(R.string.review_change_owner), onChangeOwner, Modifier.testTag("review_change_owner"), enabled = changeOwnerEnabled)
        }
        ReviewTextField(
            documentDate, stringResource(R.string.review_document_date), onDocumentDate,
            modifier = Modifier.fillMaxWidth().testTag("review_document_date"),
        )
        BadgeRow {
            SecondaryButton(stringResource(R.string.review_open_original), onOpenOriginal, Modifier.testTag("review_original"))
            if (pagesEditable(draft.document)) {
                TextAction(stringResource(R.string.review_manage_pages), onManagePages, Modifier.testTag("review_manage_pages"))
            }
        }
    }
}

@Composable
private fun MalformedReviewEditor(
    draft: ReviewDraft,
    state: HealthState,
    repository: HealthRepository,
    scope: CoroutineScope,
    snackbars: SnackbarHostState,
    onOpenDocument: (HealthDocument) -> Unit,
    onRequestExtraction: (HealthDocument) -> Unit,
    strongRead: StrongReadAction?,
    onClose: () -> Unit,
    parseMessage: String?,
) {
    val res = LocalContext.current.resources
    val strongOffered = rememberStrongReadOffered(strongRead, draft.extraction.model)
    val colors = LocalHealthColors.current
    var busy by remember(draft.extraction.id) { mutableStateOf<ReviewSubmit?>(null) }
    var rejectDialog by remember(draft.extraction.id) { mutableStateOf(false) }
    var actionError by remember(draft.extraction.id) { mutableStateOf<String?>(null) }
    ReviewEditorLayout(
        title = stringResource(R.string.review_title),
        marker = state.demoLabel.takeIf { state.isDemoDataVisible },
        onClose = onClose,
        listState = rememberLazyListState(),
        busy = busy != null,
        bottomBar = {
            ReviewActionBar(
                busy = busy,
                reason = stringResource(R.string.review_malformed_reason),
                moreReasons = 0,
                onShow = null,
                actionError = actionError,
                onSave = {},
                saveEnabled = false,
                onReread = { actionError = null; onRequestExtraction(draft.document) },
                onRereadStrong = if (strongOffered) {
                    { actionError = null; strongRead?.onRequest?.invoke(draft.document) }
                } else null,
                onReject = { rejectDialog = true },
                confirmEnabled = false,
                onConfirm = {},
            )
        },
    ) {
        item(key = "notice") { Notice(StatusRole.Warn, stringResource(R.string.review_malformed_notice)) }
        item(key = "original") {
            HealthCard(Modifier.testTag("malformed_review")) {
                Text(stringResource(R.string.review_malformed_title), style = HealthType.cardTitle.scaled(), color = colors.t1)
                Text(
                    parseMessage?.takeIf { it.isNotBlank() } ?: stringResource(R.string.review_malformed_default),
                    style = HealthType.meta.scaled(), color = colors.t2,
                )
                SecondaryButton(stringResource(R.string.review_open_original), { onOpenDocument(draft.document) })
            }
        }
    }
    if (rejectDialog) RejectReviewDialog(
        busy = busy == ReviewSubmit.Reject,
        onDismiss = { if (busy == null) rejectDialog = false },
        onConfirm = {
            if (busy == null) {
                busy = ReviewSubmit.Reject
                scope.launch {
                    runCatching { repository.rejectExtraction(draft.extraction.id) }
                        .onSuccess { onClose(); snackbars.showSnackbar(res.getString(R.string.review_snack_rejected)) }
                        .onFailure { error -> error.rethrowCancellation(); actionError = error.message ?: res.getString(R.string.review_error_reject) }
                    busy = null
                    rejectDialog = false
                }
            }
        },
    )
}

@Composable
private fun ReviewEditorLayout(
    title: String,
    marker: String?,
    onClose: () -> Unit,
    listState: LazyListState,
    busy: Boolean,
    bottomBar: @Composable () -> Unit,
    pinned: (@Composable (maxImageHeight: Dp) -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val colors = LocalHealthColors.current
    Scaffold(
        modifier = Modifier.testTag("review_editor"),
        topBar = { HealthTopBar(title = title, onBack = onClose, marker = marker) },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = colors.bg,
        bottomBar = bottomBar,
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            // The original is a slim strip: 18% of this area (it excludes the top and action bars) at most, so the form
            // keeps its room; it shrinks with the keyboard.
            val maxImageHeight = maxHeight * 0.18f
            Column(Modifier.fillMaxSize()) {
                pinned?.invoke(maxImageHeight)
                LazyColumn(
                    Modifier.fillMaxWidth().weight(1f).testTag("review_form_list"),
                    state = listState,
                    contentPadding = PaddingValues(start = Space.l, end = Space.l, top = Space.xs, bottom = Space.xxl),
                    verticalArrangement = Arrangement.spacedBy(Space.m),
                    content = content,
                )
            }
            if (busy) Box(Modifier.fillMaxSize().clickable(onClick = {}).testTag("review_busy_overlay"))
        }
    }
}

/**
 * The fixed action bar. Confirm is the one filled action; when it is unavailable the first reason shows above it
 * (VIS-05) with a "Show" action that scrolls to the row that blocks it. Reject is a destructive action.
 */
@Composable
private fun ReviewActionBar(
    busy: ReviewSubmit?,
    reason: String?,
    moreReasons: Int,
    onShow: (() -> Unit)?,
    actionError: String?,
    onSave: () -> Unit,
    saveEnabled: Boolean,
    onReread: () -> Unit,
    onRereadStrong: (() -> Unit)?,
    onReject: () -> Unit,
    confirmEnabled: Boolean,
    onConfirm: () -> Unit,
) {
    val colors = LocalHealthColors.current
    Column(
        Modifier.fillMaxWidth().background(colors.s1).imePadding().navigationBarsPadding().testTag("review_action_bar"),
    ) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.line))
        Column(
            Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.m),
            verticalArrangement = Arrangement.spacedBy(Space.s),
        ) {
            if (actionError != null) Notice(StatusRole.Critical, actionError, Modifier.testTag("review_action_error"))
            if (reason != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(reason, Modifier.testTag("review_confirm_reason"), style = HealthType.body.scaled(), color = colors.t1)
                        if (moreReasons > 0) {
                            Text(pluralStringResource(R.plurals.review_more_to_do, moreReasons, moreReasons), style = HealthType.meta.scaled(), color = colors.t3)
                        }
                    }
                    if (onShow != null) TextAction(stringResource(R.string.review_show), onShow, Modifier.testTag("review_confirm_show"))
                }
            }
            PrimaryButton(
                text = stringResource(if (busy == ReviewSubmit.Confirm) R.string.review_confirming else R.string.review_confirm),
                onClick = onConfirm,
                modifier = Modifier.testTag("review_confirm"),
                enabled = confirmEnabled && busy == null,
            )
            ActionRow {
                TextAction(
                    stringResource(if (busy == ReviewSubmit.Save) R.string.review_saving else R.string.review_save_later),
                    onSave, Modifier.testTag("review_save_close"), enabled = saveEnabled && busy == null,
                )
                TextAction(stringResource(R.string.review_read_again), onReread, Modifier.testTag("review_rerun"), enabled = busy == null)
                if (onRereadStrong != null) {
                    TextAction(
                        stringResource(R.string.review_read_again_strong), onRereadStrong,
                        Modifier.testTag("review_rerun_strong"), enabled = busy == null,
                    )
                }
                DestructiveAction(stringResource(R.string.review_reject), onReject, Modifier.testTag("review_reject"), enabled = busy == null)
            }
        }
    }
}

/**
 * Whether to offer "Read again with stronger model": wired, a model is available, and the latest reading did not already
 * use it. The model lookup may touch settings, so it runs off the main thread; until it answers the action is hidden.
 */
@Composable
private fun rememberStrongReadOffered(strongRead: StrongReadAction?, latestModel: String): Boolean {
    val strongModel by produceState<String?>(null, strongRead) {
        value = strongRead?.let { action -> withContext(Dispatchers.IO) { action.modelId() } }
    }
    return strongRead != null && StrongRead.isWorthOffering(latestModel, strongModel)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActionRow(content: @Composable () -> Unit) = FlowRow(
    Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(Space.s),
    verticalArrangement = Arrangement.spacedBy(Space.xs),
) { content() }

@Composable
private fun RejectReviewDialog(busy: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val colors = LocalHealthColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.s1,
        title = { Text(stringResource(R.string.review_reject_title), style = HealthType.barTitle.scaled(), color = colors.t1) },
        text = { Text(stringResource(R.string.review_reject_body), style = HealthType.body.scaled(), color = colors.t2) },
        confirmButton = {
            DestructiveAction(
                stringResource(if (busy) R.string.review_rejecting else R.string.review_reject_confirm),
                onConfirm, Modifier.testTag("review_reject_confirm"), enabled = !busy,
            )
        },
        dismissButton = { TextAction(stringResource(R.string.review_keep_reviewing), onDismiss, enabled = !busy) },
    )
}

/** Lists the household so the document can be filed under someone else. Picking a row only asks; nothing changes yet. */
@Composable
private fun ChangeOwnerSheet(
    people: List<Person>,
    currentOwnerId: String,
    colors: Map<String, Color>,
    busy: Boolean,
    onPick: (Person) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalHealthColors.current
    FormSheet(stringResource(R.string.review_change_owner_title), onDismiss, dismissible = !busy) {
        Column(Modifier.testTag("review_change_owner_sheet")) {
            Text(stringResource(R.string.review_change_owner_hint), style = HealthType.meta.scaled(), color = palette.t2)
            people.forEach { person ->
                val current = person.id == currentOwnerId
                ListRow(
                    title = person.name,
                    modifier = Modifier.testTag("review_owner_option_${person.id}"),
                    meta = stringResource(R.string.review_change_owner_current).takeIf { current },
                    leading = { PersonAvatar(person.name, colors[person.id] ?: palette.t3) },
                    onClick = if (current || busy) null else ({ onPick(person) }),
                    showChevron = false,
                )
            }
        }
    }
}

@Composable
private fun ChangeOwnerConfirmDialog(name: String, busy: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val colors = LocalHealthColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.s1,
        title = { Text(stringResource(R.string.review_change_owner_confirm_title, name), style = HealthType.barTitle.scaled(), color = colors.t1) },
        text = { Text(stringResource(R.string.review_change_owner_confirm_body, name), style = HealthType.body.scaled(), color = colors.t2) },
        confirmButton = {
            TextAction(
                stringResource(if (busy) R.string.review_change_owner_saving else R.string.review_change_owner_confirm, name),
                onConfirm, Modifier.testTag("review_change_owner_confirm"), enabled = !busy,
            )
        },
        dismissButton = { TextAction(stringResource(R.string.review_keep_reviewing), onDismiss, Modifier.testTag("review_change_owner_cancel"), enabled = !busy) },
    )
}

@Composable
private fun UnsavedReviewDialog(
    saving: Boolean,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onKeepEditing: () -> Unit,
) {
    val colors = LocalHealthColors.current
    AlertDialog(
        onDismissRequest = onKeepEditing,
        containerColor = colors.s1,
        title = { Text(stringResource(R.string.review_unsaved_title), style = HealthType.barTitle.scaled(), color = colors.t1) },
        text = { Text(stringResource(R.string.review_unsaved_body), style = HealthType.body.scaled(), color = colors.t2) },
        confirmButton = {
            TextAction(
                stringResource(if (saving) R.string.review_saving else R.string.review_unsaved_save),
                onSave, Modifier.testTag("review_unsaved_save"), enabled = !saving,
            )
        },
        dismissButton = {
            Row {
                DestructiveAction(stringResource(R.string.review_unsaved_discard), onDiscard, Modifier.testTag("review_unsaved_discard"), enabled = !saving)
                TextAction(stringResource(R.string.review_unsaved_keep), onKeepEditing, Modifier.testTag("review_unsaved_keep"), enabled = !saving)
            }
        },
    )
}

// ---------- Shared pieces ----------

/** Wrapping notice: state icon + words on the state's tint. Text wraps, never truncates (VIS-12). */
@Composable
private fun Notice(role: StatusRole, text: String, modifier: Modifier = Modifier) {
    val colors = LocalHealthColors.current
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.control)).background(role.container(colors)).padding(Space.m),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        Icon(role.defaultIcon(), contentDescription = null, tint = role.content(colors), modifier = Modifier.size(20.dp))
        Text(text, Modifier.weight(1f), style = HealthType.body.scaled(), color = colors.t1)
    }
}

/** A labelled checkbox whose whole row is the target (at least 48 dp); text wraps. */
@Composable
private fun CheckRow(checked: Boolean, onChange: (Boolean) -> Unit, text: String, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val colors = LocalHealthColors.current
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        Text(text, Modifier.weight(1f), style = HealthType.body.scaled(), color = if (enabled) colors.t1 else colors.t3)
    }
}

@Composable
private fun ReviewTextField(
    value: String,
    label: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier.fillMaxWidth(),
    singleLine: Boolean = true,
) = OutlinedTextField(value, onChange, label = { Text(label) }, modifier = modifier, singleLine = singleLine)

/** Short fields side by side while they fit; they wrap onto the next line at large text instead of squeezing (VIS-12). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FieldPair(content: @Composable FlowRowScope.() -> Unit) = FlowRow(
    Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(Space.s),
    verticalArrangement = Arrangement.spacedBy(Space.s),
    content = content,
)

private val pairField = Modifier.widthIn(min = 140.dp)

/**
 * "Check this" for an uncertain reading, "Unreadable" when the model could not read it, "Second read differs" when the
 * second opinion disagreed; nothing when confident, agreed or already checked.
 */
@Composable
private fun FieldStateBadge(uncertain: Boolean, unreadable: Boolean, checked: Boolean, differs: Boolean = false) {
    if (checked) return
    if (uncertain) {
        if (unreadable) StatusBadge(StatusRole.Warn, stringResource(R.string.review_badge_unreadable))
        else StatusBadge(StatusRole.Attention, stringResource(R.string.review_badge_check_this))
    }
    if (differs) StatusBadge(StatusRole.Warn, stringResource(R.string.review_badge_second_read_differs))
}

/** "Show on page" for a row whose model reading came with a box; absent when it did not (the Whole page button covers that). */
@Composable
private fun ShowOnPageAction(onShowOnPage: (() -> Unit)?, tag: String) {
    if (onShowOnPage != null) TextAction(stringResource(R.string.review_show_on_page), onShowOnPage, Modifier.testTag(tag))
}

@Composable
private fun AsWritten(text: String) {
    val colors = LocalHealthColors.current
    Text(
        stringResource(R.string.review_as_written, text.ifBlank { stringResource(R.string.review_not_available) }),
        style = HealthType.meta.scaled(), color = colors.t3,
    )
}

// ---------- Medicines ----------

@Composable
private fun MedicineReviewField(
    field: ReviewMedicineField,
    index: Int,
    catalog: MedicineCatalog,
    onAddToCatalog: (brand: String, salt: String, done: (Boolean) -> Unit) -> Unit,
    documentDate: String,
    isBackfill: Boolean,
    res: Resources,
    is24Hour: Boolean,
    modifier: Modifier = Modifier,
    differs: Boolean = false,
    onShowOnPage: (() -> Unit)? = null,
    showOnPageTag: String = "",
    onWeekday: (Int) -> Unit,
    onChange: (ReviewMedicineField) -> Unit,
) {
    val colors = LocalHealthColors.current
    val activationAllowed = canMakeCurrent(field, documentDate, isBackfill)
    val highAlert = HighAlertRules.isHighAlertReviewRow(field.salt, field.name)
    val needsAck = ReviewReadiness.requiresDailyHighAlertAck(field, isBackfill)
    val schedule = ReviewedExtractionMapper.scheduleFor(field.frequency)
    val days = ReviewedExtractionMapper.weekdayNumbers(field.daysOfWeek).orEmpty().toSet()
    val uncertain = isUncertain(field)
    val lines = reviewDoseLines(res, is24Hour, field)
    HealthCard(modifier, emphasis = if (needsAck && !field.dailyHighAlertAcknowledged) StatusRole.Critical else null) {
        Text(
            field.name.ifBlank { field.salt }.ifBlank { stringResource(R.string.review_medicine_untitled) },
            style = HealthType.cardTitle.scaled(), color = colors.t1,
        )
        if (highAlert || ((uncertain || differs) && !field.checked)) BadgeRow {
            if (highAlert) ReviewHighAlertBadge(field)
            FieldStateBadge(uncertain, field.unreadable, field.checked, differs)
        }
        ShowOnPageAction(onShowOnPage, showOnPageTag)
        AsWritten(field.asWritten)
        MedicineCatalogLine(field, index, catalog, onAddToCatalog) { salt -> onChange(field.copy(salt = salt)) }
        // The dose, spelled out, so a wrong unit or frequency cannot hide in a code like "BD".
        Column(Modifier.testTag("review_dose_summary"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(lines.first(), style = HealthType.rowTitle.scaled(), color = colors.t1)
            MetaLines(lines.drop(1))
        }
        ReviewTextField(field.name, stringResource(R.string.review_field_medicine), { onChange(field.copy(name = it)) })
        ReviewTextField(field.salt, stringResource(R.string.review_field_salt), { onChange(field.copy(salt = it)) })
        FieldPair {
            ReviewTextField(field.dose, stringResource(R.string.review_field_dose), { onChange(field.copy(dose = it)) }, Modifier.weight(1f).then(pairField))
            ReviewTextField(field.unit, stringResource(R.string.review_field_unit), { onChange(field.copy(unit = it)) }, Modifier.weight(1f).then(pairField))
        }
        ReviewTextField(field.frequency, stringResource(R.string.review_field_frequency), { onChange(field.copy(frequency = it.uppercase())) })
        ReviewTextField(field.times, stringResource(R.string.review_field_times), { onChange(field.copy(times = it)) })
        if (schedule != ScheduleType.AS_NEEDED) WeekdayChips(days, onWeekday, "review_weekday")
        if (needsAck) {
            Notice(StatusRole.Warn, stringResource(R.string.review_daily_ack_note))
            CheckRow(
                checked = field.dailyHighAlertAcknowledged,
                onChange = { onChange(field.copy(dailyHighAlertAcknowledged = it)) },
                text = stringResource(
                    R.string.review_daily_ack_label,
                    field.name.ifBlank { field.salt }.ifBlank { stringResource(R.string.review_medicine_untitled) },
                    reviewFrequencyDetail(res, field),
                ),
                modifier = Modifier.testTag("review_daily_ack"),
            )
        }
        ReviewTextField(field.durationDays, stringResource(R.string.review_field_duration), { onChange(field.copy(durationDays = it)) })
        ReviewTextField(field.instructions, stringResource(R.string.review_field_instructions), { onChange(field.copy(instructions = it)) }, singleLine = false)
        CheckRow(field.checked, { onChange(field.copy(checked = it)) }, stringResource(R.string.review_checked_against_original), Modifier.testTag("review_medicine_check"))
        CheckRow(
            checked = field.makeCurrent,
            onChange = { onChange(field.copy(makeCurrent = it)) },
            text = stringResource(
                when {
                    isBackfill -> R.string.review_make_current_history
                    field.unreadable -> R.string.review_make_current_unreadable
                    field.hasTaper -> R.string.review_make_current_taper
                    !activationAllowed -> R.string.review_make_current_ended
                    else -> R.string.review_make_current
                },
            ),
            enabled = activationAllowed,
        )
    }
}

/**
 * What the medicine catalog says about the row (spec 6.3): "Interpreted: brand → salt strength" beside "As written", with the
 * strength read from the paper, never from the catalog. A different salt is only offered, as a button: nothing changes until it is tapped,
 * and the row's high-alert checks then run on the new salt like on any edit. An unknown brand offers "Add to catalog".
 */
@Composable
private fun MedicineCatalogLine(
    field: ReviewMedicineField,
    index: Int,
    catalog: MedicineCatalog,
    onAddToCatalog: (brand: String, salt: String, done: (Boolean) -> Unit) -> Unit,
    onUseSalt: (String) -> Unit,
) {
    val colors = LocalHealthColors.current
    val match = catalog.match(field.name)
    var adding by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    if (match != null) {
        val interpreted = if (field.strength.isBlank()) {
            stringResource(R.string.review_medicine_interpreted, match.brand, match.saltText)
        } else {
            stringResource(R.string.review_medicine_interpreted_strength, match.brand, match.saltText, field.strength.trim())
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(interpreted, Modifier.testTag("review_medicine_interpreted_$index"), style = HealthType.meta.scaled(), color = colors.t2)
            Text(
                stringResource(
                    when (match.origin) {
                        CatalogOrigin.SEED -> R.string.review_medicine_catalog_from_seed
                        CatalogOrigin.CUSTOM -> R.string.review_medicine_catalog_from_custom
                        CatalogOrigin.CONFIRMED -> R.string.review_medicine_catalog_from_saved
                    },
                ),
                style = HealthType.meta.scaled(), color = colors.t3,
            )
        }
        MedicineCatalog.offeredSalt(field.salt, field.name, match)?.let { salt ->
            SecondaryButton(
                stringResource(R.string.review_medicine_use_catalog_salt, salt),
                { onUseSalt(salt) },
                Modifier.testTag("review_medicine_use_catalog_salt_$index"),
            )
        }
    } else if (field.name.isNotBlank()) {
        Notice(StatusRole.Info, stringResource(R.string.review_medicine_not_in_catalog))
        SecondaryButton(
            stringResource(R.string.review_medicine_add_catalog),
            { adding = true },
            Modifier.testTag("review_medicine_add_catalog_$index"),
        )
    }
    if (adding) {
        MedicineCatalogAddSheet(
            initialBrand = MedicineCatalogRules.displayBrand(field.name),
            initialSalt = field.salt,
            busy = busy,
            onDismiss = { if (!busy) adding = false },
            onSave = { brand, salt ->
                busy = true
                onAddToCatalog(brand, salt) { saved ->
                    busy = false
                    if (saved) adding = false
                }
            },
        )
    }
}

/** High-alert treatment for a Review row (DESIGN-V3 section 6): the weekday in words, or a warning when it would run daily. */
@Composable
private fun ReviewHighAlertBadge(field: ReviewMedicineField, modifier: Modifier = Modifier) {
    val schedule = ReviewedExtractionMapper.scheduleFor(field.frequency)
    val days = ReviewedExtractionMapper.weekdayNumbers(field.daysOfWeek).orEmpty().distinct().sorted()
    val salt = HighAlertRules.effectiveSalt(field.salt, field.name).trim().lowercase(Locale.getDefault())
    val everyDay = (schedule == ScheduleType.DAILY && days.size !in 1..6) || (schedule == ScheduleType.WEEKLY && days.size == 7)
    when {
        everyDay -> StatusBadge(StatusRole.Warn, stringResource(R.string.highalert_daily, salt), modifier, Icons.Outlined.Report)
        days.isNotEmpty() && (schedule == ScheduleType.WEEKLY || schedule == ScheduleType.DAILY) -> {
            val weekdays = Formatters.weekdays(days)
            HighAlertBadge(
                if (schedule == ScheduleType.WEEKLY && days.size == 1) stringResource(R.string.highalert_weekly_one, weekdays)
                else stringResource(R.string.highalert_days_only, weekdays),
                modifier,
            )
        }
        else -> HighAlertBadge(stringResource(R.string.highalert_other), modifier)
    }
}

/**
 * Tapping a weekday chip: any non-weekly frequency becomes WEEKLY on that day, so a daily-looking high-alert row is
 * resolved by choosing the day. On a weekly row the day is toggled.
 */
internal fun ReviewMedicineField.withWeekdayToggled(day: Int): ReviewMedicineField {
    val schedule = ReviewedExtractionMapper.scheduleFor(frequency)
    val current = ReviewedExtractionMapper.weekdayNumbers(daysOfWeek).orEmpty().toSet()
    val next = if (day in current) current - day else current + day
    return copy(
        frequency = if (schedule == ScheduleType.WEEKLY) frequency else "WEEKLY",
        daysOfWeek = next.sorted().joinToString(", ") { weekdayCodes[it - 1] },
    )
}

private fun frequencyWords(res: Resources, schedule: ScheduleType?, code: String, dayCount: Int): String = res.getString(
    when {
        schedule == ScheduleType.WEEKLY && dayCount == 7 -> R.string.review_freq_daily
        schedule == ScheduleType.WEEKLY -> R.string.review_freq_weekly
        schedule == ScheduleType.AS_NEEDED -> R.string.review_freq_as_needed
        schedule == null -> R.string.review_freq_unclear
        code == "OD" -> R.string.review_freq_od
        code == "BD" -> R.string.review_freq_bd
        code == "TDS" -> R.string.review_freq_tds
        code == "QID" -> R.string.review_freq_qid
        code == "HS" -> R.string.review_freq_hs
        else -> R.string.review_freq_daily
    },
)

/** "twice a day (BD)": the actual frequency in words and as entered, for the daily high-alert acknowledgement. */
private fun reviewFrequencyDetail(res: Resources, field: ReviewMedicineField): String {
    val code = field.frequency.trim().uppercase()
    val days = ReviewedExtractionMapper.weekdayNumbers(field.daysOfWeek).orEmpty().distinct().size
    val words = frequencyWords(res, ReviewedExtractionMapper.scheduleFor(code), code, days).lowercase(Locale.getDefault())
    return if (code.isBlank()) words else "$words ($code)"
}

/** The dose spelled out, one fact per line (VIS-12): "1 tablet", "Twice a day", "At 8:00 am, 8:00 pm" or "Once a week" and "On Tuesdays". */
internal fun reviewDoseLines(res: Resources, is24Hour: Boolean, field: ReviewMedicineField): List<String> {
    val schedule = ReviewedExtractionMapper.scheduleFor(field.frequency)
    val days = ReviewedExtractionMapper.weekdayNumbers(field.daysOfWeek).orEmpty().distinct().sorted()
    val amount = field.dose.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }
    val dose = if (amount != null) Formatters.quantity(res, amount, field.unit) else res.getString(R.string.review_dose_not_set)
    val frequency = frequencyWords(res, schedule, field.frequency.trim().uppercase(), days.size)
    val dayLine = days.takeIf { it.isNotEmpty() && days.size < 7 && schedule != ScheduleType.AS_NEEDED }
        ?.let { res.getString(R.string.review_on_days, Formatters.weekdays(it)) }
    val timeLine = if (schedule == null || schedule == ScheduleType.AS_NEEDED) null else {
        ReviewedExtractionMapper.splitList(field.times).takeIf { it.isNotEmpty() }
            ?.joinToString(", ") { runCatching { Formatters.time(LocalTime.parse(it), is24Hour) }.getOrDefault(it) }
            ?.let { res.getString(R.string.review_at_times, it) }
    }
    return listOfNotNull(dose, frequency, dayLine, timeLine)
}

// ---------- Other rows ----------

@Composable
private fun LabReviewField(
    field: ReviewLabField,
    catalog: List<com.familyhealth.app.domain.model.LabTest>,
    aliases: List<LabTestAlias>,
    facilityId: String?,
    modifier: Modifier = Modifier,
    differs: Boolean = false,
    onShowOnPage: (() -> Unit)? = null,
    showOnPageTag: String = "",
    onSaveAlias: (String) -> Unit,
    onChange: (ReviewLabField) -> Unit,
) {
    val colors = LocalHealthColors.current
    val mapped = LabAliasResolver.isMapped(field.testName, field.asWritten, catalog, aliases, facilityId)
    val resolved = LabAliasResolver.resolveCode(field.asWritten.ifBlank { field.testName }, catalog, aliases, facilityId)
    var aliasCode by remember(field.asWritten, field.testName) { mutableStateOf(resolved ?: field.testName) }
    val uncertain = isUncertain(field)
    HealthCard(modifier) {
        if ((uncertain || differs) && !field.verified) BadgeRow { FieldStateBadge(uncertain, field.unreadable, field.verified, differs) }
        ShowOnPageAction(onShowOnPage, showOnPageTag)
        AsWritten(field.asWritten)
        if (!mapped) {
            Notice(StatusRole.Warn, stringResource(R.string.review_lab_unmapped))
        } else if (resolved != null && !field.testName.equals(resolved, ignoreCase = true)) {
            Text(stringResource(R.string.review_lab_suggested_code, resolved), style = HealthType.meta.scaled(), color = colors.t2)
        }
        ReviewTextField(field.testName, stringResource(R.string.review_field_test_name), { onChange(field.copy(testName = it)) })
        FieldPair {
            ReviewTextField(field.value, stringResource(R.string.review_field_value), { onChange(field.copy(value = it)) }, Modifier.weight(1f).then(pairField))
            ReviewTextField(field.unit, stringResource(R.string.review_field_unit), { onChange(field.copy(unit = it)) }, Modifier.weight(1f).then(pairField))
        }
        FieldPair {
            ReviewTextField(field.refLow, stringResource(R.string.review_field_range_low), { onChange(field.copy(refLow = it)) }, Modifier.weight(1f).then(pairField))
            ReviewTextField(field.refHigh, stringResource(R.string.review_field_range_high), { onChange(field.copy(refHigh = it)) }, Modifier.weight(1f).then(pairField))
        }
        if (!mapped) {
            ReviewTextField(aliasCode, stringResource(R.string.review_field_alias_code), { aliasCode = it.uppercase() })
            SecondaryButton(
                stringResource(R.string.review_lab_save_alias),
                { onSaveAlias(aliasCode.trim().uppercase()) },
                enabled = aliasCode.isNotBlank(),
            )
        }
        CheckRow(field.verified, { onChange(field.copy(verified = it)) }, stringResource(R.string.review_checked_against_original))
    }
}

@Composable
private fun OrderFulfilmentReviewField(
    field: ReviewFulfilmentField,
    modifier: Modifier = Modifier,
    onChange: (ReviewFulfilmentField) -> Unit,
) {
    val colors = LocalHealthColors.current
    HealthCard(modifier) {
        Text(field.orderLabel, style = HealthType.rowTitle.scaled(), color = colors.t1)
        MetaLines(
            listOf(
                stringResource(R.string.review_order_visit_line, reviewDateText(field.appointmentDate)),
                field.coverageSummary,
                field.ineligibleReason.orEmpty(),
            ),
        )
        BadgeRow {
            if (field.eligible) StatusBadge(StatusRole.Info, stringResource(R.string.review_order_suggested))
            else StatusBadge(StatusRole.Warn, stringResource(R.string.review_order_blocked))
        }
        CheckRow(
            checked = field.checked,
            onChange = { onChange(field.copy(checked = it)) },
            text = stringResource(if (field.eligible) R.string.review_order_link else R.string.review_order_cannot_link),
            enabled = field.eligible,
        )
    }
}

@Composable
private fun VitalReviewField(
    field: ReviewVitalField,
    modifier: Modifier = Modifier,
    differs: Boolean = false,
    onShowOnPage: (() -> Unit)? = null,
    showOnPageTag: String = "",
    onChange: (ReviewVitalField) -> Unit,
) {
    val colors = LocalHealthColors.current
    val uncertain = isUncertain(field)
    HealthCard(modifier) {
        Text(
            field.type.ifBlank { stringResource(R.string.review_vital_default) }.replace('_', ' '),
            style = HealthType.cardTitle.scaled(), color = colors.t1,
        )
        if ((uncertain || differs) && !field.checked) BadgeRow { FieldStateBadge(uncertain, unreadable = false, checked = field.checked, differs = differs) }
        ShowOnPageAction(onShowOnPage, showOnPageTag)
        ReviewTextField(field.type, stringResource(R.string.review_field_vital_type), { onChange(field.copy(type = it.uppercase())) })
        FieldPair {
            ReviewTextField(field.value1, stringResource(if (field.type == "BP") R.string.review_field_systolic else R.string.review_field_value), { onChange(field.copy(value1 = it)) }, Modifier.weight(1f).then(pairField))
            if (field.type == "BP") {
                ReviewTextField(field.value2, stringResource(R.string.review_field_diastolic), { onChange(field.copy(value2 = it)) }, Modifier.weight(1f).then(pairField))
            }
            ReviewTextField(field.unit, stringResource(R.string.review_field_unit), { onChange(field.copy(unit = it)) }, Modifier.weight(1f).then(pairField))
        }
        CheckRow(field.checked, { onChange(field.copy(checked = it)) }, stringResource(R.string.review_check_vital), Modifier.testTag("review_vital_check"))
    }
}

@Composable
private fun GrowthReviewField(field: ReviewGrowthField, modifier: Modifier = Modifier, differs: Boolean = false, onChange: (ReviewGrowthField) -> Unit) {
    val colors = LocalHealthColors.current
    val uncertain = isUncertain(field)
    HealthCard(modifier) {
        Text(stringResource(R.string.review_section_growth), style = HealthType.cardTitle.scaled(), color = colors.t1)
        if ((uncertain || differs) && !field.checked) BadgeRow { FieldStateBadge(uncertain, unreadable = false, checked = field.checked, differs = differs) }
        ReviewTextField(field.visitDate, stringResource(R.string.review_field_visit_date), { onChange(field.copy(visitDate = it)) })
        FieldPair {
            ReviewTextField(field.weightKg, stringResource(R.string.review_field_weight), { onChange(field.copy(weightKg = it)) }, Modifier.weight(1f).then(pairField))
            ReviewTextField(field.lengthCm, stringResource(R.string.review_field_length), { onChange(field.copy(lengthCm = it)) }, Modifier.weight(1f).then(pairField))
        }
        ReviewTextField(field.headCircCm, stringResource(R.string.review_field_head), { onChange(field.copy(headCircCm = it)) })
        CheckRow(field.checked, { onChange(field.copy(checked = it)) }, stringResource(R.string.review_check_growth), Modifier.testTag("review_growth_check"))
    }
}

@Composable
private fun VaccineReviewField(
    field: ReviewVaccineField,
    modifier: Modifier = Modifier,
    differs: Boolean = false,
    onShowOnPage: (() -> Unit)? = null,
    showOnPageTag: String = "",
    onChange: (ReviewVaccineField) -> Unit,
) {
    val colors = LocalHealthColors.current
    val uncertain = isUncertain(field)
    HealthCard(modifier) {
        Text(field.name.ifBlank { stringResource(R.string.review_vaccine_default) }, style = HealthType.cardTitle.scaled(), color = colors.t1)
        if ((uncertain || differs) && !field.checked) BadgeRow { FieldStateBadge(uncertain, field.unreadable, field.checked, differs) }
        ShowOnPageAction(onShowOnPage, showOnPageTag)
        ReviewTextField(field.name, stringResource(R.string.review_field_name_as_written), { onChange(field.copy(name = it)) })
        FieldPair {
            ReviewTextField(field.doseNumber, stringResource(R.string.review_field_dose_number), { onChange(field.copy(doseNumber = it)) }, Modifier.weight(1f).then(pairField))
            ReviewTextField(field.dateGiven, stringResource(R.string.review_field_date_given), { onChange(field.copy(dateGiven = it)) }, Modifier.weight(1f).then(pairField))
        }
        FieldPair {
            ReviewTextField(field.brand, stringResource(R.string.review_field_brand), { onChange(field.copy(brand = it)) }, Modifier.weight(1f).then(pairField))
            ReviewTextField(field.batch, stringResource(R.string.review_field_batch), { onChange(field.copy(batch = it)) }, Modifier.weight(1f).then(pairField))
        }
        ReviewTextField(field.site, stringResource(R.string.review_field_site), { onChange(field.copy(site = it)) })
        CheckRow(field.checked, { onChange(field.copy(checked = it)) }, stringResource(R.string.review_check_vaccine), Modifier.testTag("review_vaccine_check"))
    }
}

@Composable
private fun NextVaccineReviewField(field: ReviewNextVaccineField, modifier: Modifier = Modifier, differs: Boolean = false, onChange: (ReviewNextVaccineField) -> Unit) {
    val colors = LocalHealthColors.current
    val uncertain = isUncertain(field)
    HealthCard(modifier) {
        if ((uncertain || differs) && !field.checked) BadgeRow { FieldStateBadge(uncertain, unreadable = false, checked = field.checked, differs = differs) }
        AsWritten(field.asWritten.ifBlank { field.name })
        if (field.dueVerbatim.isNotBlank()) {
            Text(stringResource(R.string.review_due_as_written, field.dueVerbatim), style = HealthType.meta.scaled(), color = colors.t3)
        }
        ReviewTextField(field.name, stringResource(R.string.review_field_vaccine_name), { onChange(field.copy(name = it)) })
        FieldPair {
            ReviewTextField(field.doseNumber, stringResource(R.string.review_field_dose_number), { onChange(field.copy(doseNumber = it)) }, Modifier.weight(1f).then(pairField))
            ReviewTextField(field.dueDate, stringResource(R.string.review_field_due_date), { onChange(field.copy(dueDate = it)) }, Modifier.weight(1f).then(pairField))
        }
        CheckRow(
            field.checked, { onChange(field.copy(checked = it)) }, stringResource(R.string.review_next_vaccine_schedule),
            Modifier.testTag("review_next_vaccine_check"), enabled = field.dueDate.isNotBlank() || field.name.isNotBlank(),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BillReviewField(
    field: ReviewBillField,
    facilities: List<com.familyhealth.app.domain.model.Facility>,
    modifier: Modifier = Modifier,
    differs: Boolean = false,
    onChange: (ReviewBillField) -> Unit,
) {
    val colors = LocalHealthColors.current
    HealthCard(modifier) {
        if (differs && !field.checked) BadgeRow { FieldStateBadge(uncertain = false, unreadable = false, checked = false, differs = true) }
        ReviewTextField(field.date, stringResource(R.string.review_field_bill_date), { onChange(field.copy(date = it)) })
        ReviewTextField(field.invoiceNumber, stringResource(R.string.review_field_invoice), { onChange(field.copy(invoiceNumber = it)) })
        if (field.extractedFacilityName.isNotBlank()) {
            Text(
                stringResource(R.string.review_bill_facility_extracted, field.extractedFacilityName, com.familyhealth.app.domain.logic.BillFacilityRules.directoryHint),
                style = HealthType.meta.scaled(), color = colors.t2,
            )
        }
        if (facilities.isNotEmpty()) {
            Text(stringResource(R.string.review_bill_facility_header).uppercase(), style = HealthType.label.scaled(), color = colors.t3)
            BadgeRow {
                FacilityChoice(stringResource(R.string.review_bill_facility_none), field.facilityId.isNullOrBlank()) { onChange(field.copy(facilityId = null)) }
                facilities.forEach { facility ->
                    FacilityChoice(facility.name, field.facilityId == facility.id) {
                        onChange(field.copy(facilityId = if (field.facilityId == facility.id) null else facility.id))
                    }
                }
            }
        } else if (field.extractedFacilityName.isNotBlank()) {
            Text(stringResource(R.string.review_bill_add_facilities), style = HealthType.meta.scaled(), color = colors.t2)
        }
        field.items.forEachIndexed { index, item ->
            BillItemReviewField(item, index) { changed ->
                onChange(field.copy(items = field.items.toMutableList().also { it[index] = changed }))
            }
        }
        ReviewTextField(field.total, stringResource(R.string.review_field_total), { onChange(field.copy(total = it)) })
        FieldPair {
            ReviewTextField(field.currency, stringResource(R.string.review_field_currency), { onChange(field.copy(currency = it.uppercase())) }, Modifier.weight(1f).then(pairField))
        }
        ReviewTextField(field.category, stringResource(R.string.review_field_category), { onChange(field.copy(category = it.uppercase())) })
        ReviewTextField(field.paymentMode, stringResource(R.string.review_field_payment), { onChange(field.copy(paymentMode = it)) })
        CheckRow(field.checked, { onChange(field.copy(checked = it)) }, stringResource(R.string.review_check_bill), Modifier.testTag("review_bill_check"))
    }
}

/** One-of-N facility choice: the selected one adds weight, a check and an edge (VIS-11). */
@Composable
private fun FacilityChoice(text: String, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalHealthColors.current
    val shape = RoundedCornerShape(Radius.control)
    Row(
        Modifier.heightIn(min = 44.dp).clip(shape)
            .background(if (selected) colors.accSoft else colors.s1)
            .border(if (selected) 2.dp else 1.dp, if (selected) colors.acc else colors.field, shape)
            .toggleable(value = selected, role = Role.RadioButton, onValueChange = { onClick() })
            .padding(horizontal = Space.m),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        if (selected) Icon(Icons.Outlined.Done, contentDescription = null, tint = colors.acc, modifier = Modifier.size(16.dp))
        Text(text, style = HealthType.button.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium).scaled(), color = colors.t1)
    }
}

@Composable
private fun BillItemReviewField(item: ReviewBillItemField, index: Int, onChange: (ReviewBillItemField) -> Unit) {
    FieldPair {
        ReviewTextField(item.description, stringResource(R.string.review_field_item_description, index + 1), { onChange(item.copy(description = it)) }, Modifier.weight(2f).widthIn(min = 180.dp))
        ReviewTextField(item.amount, stringResource(R.string.review_field_amount), { onChange(item.copy(amount = it)) }, Modifier.weight(1f).then(pairField))
    }
}

@Composable
private fun VisitReviewField(field: ReviewVisitField, isDischarge: Boolean, modifier: Modifier = Modifier, differs: Boolean = false, onChange: (ReviewVisitField) -> Unit) {
    val colors = LocalHealthColors.current
    HealthCard(modifier) {
        Text(
            stringResource(if (isDischarge) R.string.review_visit_hospital else R.string.review_visit_consultation),
            style = HealthType.cardTitle.scaled(), color = colors.t1,
        )
        if (differs && !field.checked) BadgeRow { FieldStateBadge(uncertain = false, unreadable = false, checked = false, differs = true) }
        if (isDischarge) {
            FieldPair {
                ReviewTextField(field.admissionDate, stringResource(R.string.review_field_admission), { onChange(field.copy(admissionDate = it)) }, Modifier.weight(1f).then(pairField))
                ReviewTextField(field.dischargeDate, stringResource(R.string.review_field_discharge), { onChange(field.copy(dischargeDate = it)) }, Modifier.weight(1f).then(pairField))
            }
        }
        if (!isDischarge) {
            ReviewTextField(field.complaint, stringResource(R.string.review_field_complaint), { onChange(field.copy(complaint = it)) }, singleLine = false)
        }
        ReviewTextField(field.diagnoses.joinToString("\n"), stringResource(R.string.review_field_diagnoses), { onChange(field.copy(diagnoses = it.split('\n'))) }, singleLine = false)
        ReviewTextField(field.procedures.joinToString("\n"), stringResource(R.string.review_field_procedures), { onChange(field.copy(procedures = it.split('\n'))) }, singleLine = false)
        ReviewTextField(field.findings, stringResource(R.string.review_field_findings), { onChange(field.copy(findings = it)) }, singleLine = false)
        ReviewTextField(
            field.advice, stringResource(if (isDischarge) R.string.review_field_follow_up else R.string.review_field_advice), { onChange(field.copy(advice = it)) }, singleLine = false,
        )
        CheckRow(field.checked, { onChange(field.copy(checked = it)) }, stringResource(R.string.review_check_visit), Modifier.testTag("review_visit_check"))
    }
}

// ---------- Rules the screen shows ----------

/** The reason line for a blocker (VIS-05), in plain words with the row named. One string per [ReviewBlockerKind]. */
internal fun reviewBlockerReason(res: Resources, blocker: ReviewBlocker, edited: ReviewPresentation, ownerName: String): String {
    val index = blocker.rowIndex
    val name = when (blocker.rowType) {
        ReviewRowType.MEDICINE -> edited.medicines.getOrNull(index)?.let { it.name.ifBlank { it.salt } }.orEmpty()
            .ifBlank { res.getString(R.string.review_row_medicine_n, index + 1) }
        ReviewRowType.LAB -> edited.labResults.getOrNull(index)?.let { it.testName.ifBlank { it.asWritten } }.orEmpty()
            .ifBlank { res.getString(R.string.review_row_lab_n, index + 1) }
        ReviewRowType.VITAL -> edited.vitals.getOrNull(index)?.type?.replace('_', ' ')?.lowercase(Locale.getDefault()).orEmpty()
            .ifBlank { res.getString(R.string.review_row_vital_n, index + 1) }
        ReviewRowType.VACCINE -> edited.vaccinesGiven.getOrNull(index)?.name.orEmpty()
            .ifBlank { res.getString(R.string.review_row_vaccine_n, index + 1) }
        else -> ""
    }
    return when (blocker.kind) {
        ReviewBlockerKind.DOCUMENT_DATE_INVALID -> res.getString(R.string.review_reason_document_date)
        ReviewBlockerKind.PERSON_NOT_CONFIRMED -> res.getString(R.string.review_reason_person, ownerName)
        ReviewBlockerKind.MEDICINE_UNCHECKED -> res.getString(R.string.review_reason_medicine_unchecked, name)
        ReviewBlockerKind.LAB_UNVERIFIED -> res.getString(R.string.review_reason_lab_unverified, name)
        ReviewBlockerKind.VITAL_UNCHECKED -> res.getString(R.string.review_reason_vital_unchecked, name)
        ReviewBlockerKind.GROWTH_UNCHECKED -> res.getString(R.string.review_reason_growth_unchecked)
        ReviewBlockerKind.VACCINE_UNCHECKED -> res.getString(R.string.review_reason_vaccine_unchecked, name)
        ReviewBlockerKind.BILL_UNCHECKED -> res.getString(R.string.review_reason_bill_unchecked)
        ReviewBlockerKind.VISIT_UNCHECKED -> res.getString(R.string.review_reason_visit_unchecked)
        ReviewBlockerKind.MEDICINE_NAME_MISSING -> res.getString(R.string.review_reason_medicine_name, name)
        ReviewBlockerKind.SALT_MISMATCH -> res.getString(R.string.review_reason_salt_mismatch, name)
        ReviewBlockerKind.TAPER_NOT_SUPPORTED -> res.getString(R.string.review_reason_taper, name)
        ReviewBlockerKind.DOSE_INVALID -> res.getString(R.string.review_reason_dose, name)
        ReviewBlockerKind.UNIT_MISSING -> res.getString(R.string.review_reason_unit, name)
        ReviewBlockerKind.FREQUENCY_UNCLEAR -> res.getString(R.string.review_reason_frequency, name)
        ReviewBlockerKind.TIMES_MISSING -> res.getString(R.string.review_reason_times_missing, name)
        ReviewBlockerKind.TIMES_INVALID -> res.getString(R.string.review_reason_times_invalid, name)
        ReviewBlockerKind.WEEKDAY_INVALID -> res.getString(R.string.review_reason_weekday_invalid, name)
        ReviewBlockerKind.WEEKDAY_MISSING -> res.getString(R.string.review_reason_weekday_missing, name)
        ReviewBlockerKind.FREQUENCY_DAYS_MISMATCH -> res.getString(R.string.review_reason_days_mismatch, name, blocker.detail)
        ReviewBlockerKind.DURATION_INVALID -> res.getString(R.string.review_reason_duration, name)
        ReviewBlockerKind.COURSE_ENDED -> res.getString(R.string.review_reason_course_ended, name)
        ReviewBlockerKind.DAILY_HIGH_ALERT_UNACKNOWLEDGED -> res.getString(R.string.review_reason_daily_high_alert, name, blocker.detail)
    }
}

/** The list key of the row a blocker is about, so "Show" can scroll to it. */
internal fun ReviewBlocker.itemKey(): String = when (rowType) {
    ReviewRowType.DOCUMENT, ReviewRowType.PERSON -> "owner"
    ReviewRowType.MEDICINE -> "medicine_$rowIndex"
    ReviewRowType.LAB -> "lab_$rowIndex"
    ReviewRowType.VITAL -> "vital_$rowIndex"
    ReviewRowType.GROWTH -> "growth"
    ReviewRowType.VACCINE -> "vaccine_$rowIndex"
    ReviewRowType.BILL -> "bill"
    ReviewRowType.VISIT -> "visit"
}

/**
 * How many fields still need a look: uncertain readings, or rows the second read disagreed on, that the person has not
 * yet checked. Used by the queue row and the editor.
 */
internal fun reviewUncertainCount(presentation: ReviewPresentation): Int =
    presentation.medicines.indices.count { presentation.medicineNeedsCheck(it) && !presentation.medicines[it].checked } +
        presentation.labResults.indices.count { presentation.labNeedsCheck(it) && !presentation.labResults[it].verified } +
        presentation.vitals.indices.count { presentation.vitalNeedsCheck(it) && !presentation.vitals[it].checked } +
        (if (presentation.growth?.let { (isUncertain(it) || presentation.secondRead.growth) && !it.checked } == true) 1 else 0) +
        presentation.vaccinesGiven.indices.count { presentation.vaccineNeedsCheck(it) && !presentation.vaccinesGiven[it].checked } +
        presentation.nextVaccines.indices.count { presentation.nextVaccineNeedsCheck(it) && !presentation.nextVaccines[it].checked }

// A row is listed first (and counted) when its reading is uncertain or the second read disagreed on it. Indexes are the
// original row indexes, which the editor keeps while it sorts.
internal fun ReviewPresentation.medicineNeedsCheck(index: Int) = isUncertain(medicines[index]) || index in secondRead.medicines
internal fun ReviewPresentation.labNeedsCheck(index: Int) = isUncertain(labResults[index]) || index in secondRead.labResults
internal fun ReviewPresentation.vitalNeedsCheck(index: Int) = isUncertain(vitals[index]) || index in secondRead.vitals
internal fun ReviewPresentation.vaccineNeedsCheck(index: Int) = isUncertain(vaccinesGiven[index]) || index in secondRead.vaccinesGiven
internal fun ReviewPresentation.nextVaccineNeedsCheck(index: Int) = isUncertain(nextVaccines[index]) || index in secondRead.nextVaccines

/**
 * [blockers] in the order the form shows them, so the Confirm reason and its "Show" action point at the first blocker
 * the person sees: sections top to bottom, uncertain rows first inside a section, original order after that. Blockers of
 * one row keep their relative order.
 */
internal fun reviewBlockersInDisplayOrder(blockers: List<ReviewBlocker>, presentation: ReviewPresentation): List<ReviewBlocker> {
    fun section(type: ReviewRowType) = when (type) {
        ReviewRowType.DOCUMENT, ReviewRowType.PERSON -> 0
        ReviewRowType.MEDICINE -> 1
        ReviewRowType.LAB -> 2
        ReviewRowType.VITAL -> 3
        ReviewRowType.VISIT -> 4
        ReviewRowType.GROWTH -> 5
        ReviewRowType.VACCINE -> 6
        ReviewRowType.BILL -> 7
    }
    fun uncertainFirst(blocker: ReviewBlocker): Int {
        val index = blocker.rowIndex
        val uncertain = when (blocker.rowType) {
            ReviewRowType.MEDICINE -> index in presentation.medicines.indices && presentation.medicineNeedsCheck(index)
            ReviewRowType.LAB -> index in presentation.labResults.indices && presentation.labNeedsCheck(index)
            ReviewRowType.VITAL -> index in presentation.vitals.indices && presentation.vitalNeedsCheck(index)
            ReviewRowType.VACCINE -> index in presentation.vaccinesGiven.indices && presentation.vaccineNeedsCheck(index)
            else -> false
        }
        return if (uncertain) 0 else 1
    }
    return blockers.sortedWith(compareBy<ReviewBlocker>({ section(it.rowType) }, { uncertainFirst(it) }, { it.rowIndex }))
}

private fun reviewDateText(iso: String): String =
    runCatching { Formatters.day(LocalDate.parse(iso), LocalDate.now()) }.getOrDefault(iso)

private fun sanitizeForSafety(presentation: ReviewPresentation, isBackfill: Boolean): ReviewPresentation = presentation.copy(
    medicines = presentation.medicines.map { medicine ->
        medicine.copy(makeCurrent = medicine.makeCurrent && canMakeCurrent(medicine, presentation.documentDate, isBackfill))
    },
)

private fun canMakeCurrent(field: ReviewMedicineField, documentDate: String, isBackfill: Boolean): Boolean {
    if (isBackfill || field.unreadable || field.hasTaper) return false
    val duration = field.durationDays.toLongOrNull()?.takeIf { it > 0 } ?: return true
    return runCatching { !LocalDate.parse(documentDate).plusDays(duration - 1).isBefore(LocalDate.now()) }.getOrDefault(false)
}

internal fun isUncertain(field: ReviewMedicineField): Boolean = field.confidence < 0.8 || field.unreadable
internal fun isUncertain(field: ReviewLabField): Boolean = field.confidence < 0.8 || field.unreadable
internal fun isUncertain(field: ReviewVitalField): Boolean = field.confidence < 0.8
internal fun isUncertain(field: ReviewGrowthField): Boolean = field.confidence < 0.8
internal fun isUncertain(field: ReviewVaccineField): Boolean = field.confidence < 0.8 || field.unreadable
internal fun isUncertain(field: ReviewNextVaccineField): Boolean = field.confidence < 0.8

private fun Throwable.rethrowCancellation() {
    if (this is CancellationException) throw this
}
