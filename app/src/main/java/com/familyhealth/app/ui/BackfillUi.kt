package com.familyhealth.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.Coverage
import com.familyhealth.app.domain.logic.DocumentInboxState
import com.familyhealth.app.domain.logic.DocumentSearchRules
import com.familyhealth.app.domain.model.CaptureMode
import com.familyhealth.app.domain.model.CoverageMonth
import com.familyhealth.app.domain.model.DatePrecision
import com.familyhealth.app.domain.model.DocumentStatus
import com.familyhealth.app.domain.model.EntityId
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.integration.extraction.BackfillBulkWorker
import com.familyhealth.app.platform.BackfillPreferencesStore
import com.familyhealth.app.ui.design.BadgeRow
import com.familyhealth.app.ui.design.EmptyState
import com.familyhealth.app.ui.design.Formatters
import com.familyhealth.app.ui.design.HealthCard
import com.familyhealth.app.ui.design.HealthColors
import com.familyhealth.app.ui.design.HealthTopBar
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.IconWell
import com.familyhealth.app.ui.design.ListRow
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.PersonChips
import com.familyhealth.app.ui.design.PersonChoice
import com.familyhealth.app.ui.design.PersonColors
import com.familyhealth.app.ui.design.PrimaryButton
import com.familyhealth.app.ui.design.SecondaryButton
import com.familyhealth.app.ui.design.SectionHeader
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.StatusBadge
import com.familyhealth.app.ui.design.StatusRole
import com.familyhealth.app.ui.design.scaled
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as MonthTextStyle
import java.util.Locale

internal enum class BackfillFilter(val label: String) {
    ALL("All"),
    NEEDS_REVIEW("Needs review"),
    SAVED("Saved"),
    PROCESSING("Processing"),
}

internal data class BackfillSnapshot(
    val personId: EntityId?,
    val documents: List<HealthDocument>,
    val coverage: List<CoverageMonth>,
) {
    val needsReviewCount: Int get() = documents.count { it.status == DocumentStatus.NEEDS_REVIEW }
}

/** Resolves a real owner before any backfill list, coverage or capture action is built. */
internal fun backfillSnapshot(state: HealthState, scopedPersonId: EntityId?): BackfillSnapshot {
    val personId = state.people.firstOrNull { it.id == scopedPersonId }?.id
        ?: state.people.firstOrNull()?.id
    val documents = state.documents
        .asSequence()
        .filter { it.personId == personId && it.isBackfill && it.audit.deletedAt == null }
        .sortedWith(compareByDescending<HealthDocument> { it.documentDate }.thenBy { it.title })
        .toList()
    return BackfillSnapshot(personId, documents, Coverage.byDocumentDate(documents))
}

internal fun BackfillSnapshot.captureMode(): CaptureMode? = personId?.let { CaptureMode(it, isBackfill = true) }

internal fun BackfillFilter.matches(document: HealthDocument): Boolean = when (this) {
    BackfillFilter.ALL -> true
    BackfillFilter.NEEDS_REVIEW -> document.status == DocumentStatus.NEEDS_REVIEW
    BackfillFilter.SAVED -> document.status == DocumentStatus.CONFIRMED
    BackfillFilter.PROCESSING -> document.status == DocumentStatus.CAPTURED || document.status == DocumentStatus.EXTRACTING
}

/**
 * Backfill (DESIGN-V3 slice 5): capture is the one primary action, the coverage grid shows what has been captured per
 * month, and the review queue lists the historical documents with their state.
 */
@Composable
internal fun BackfillScreen(
    state: HealthState,
    personId: EntityId?,
    onBack: () -> Unit,
    onCapture: (CaptureMode) -> Unit,
    onSelectPerson: (EntityId) -> Unit,
    onReviewDocument: (HealthDocument) -> Unit,
    onOpenDocument: (HealthDocument) -> Unit,
    /** Bulk import of old files (spec 6.11): called with the person on screen; the host opens the system file picker. */
    onImport: (EntityId) -> Unit = {},
) {
    val snapshot = remember(state, personId) { backfillSnapshot(state, personId) }
    var filter by rememberSaveable { mutableStateOf(BackfillFilter.ALL) }
    val visibleDocuments = snapshot.documents.filter { filter.matches(it) }
    val people = state.people
    val context = LocalContext.current
    val colors = LocalHealthColors.current
    val backfillPrefs = remember(context) { BackfillPreferencesStore(context) }
    var wifiOnly by remember { mutableStateOf(backfillPrefs.wifiOnly()) }
    var requiresCharging by remember { mutableStateOf(backfillPrefs.requiresCharging()) }
    val personColors = PersonColors.forPeople(people)

    Column(Modifier.fillMaxSize()) {
        HealthTopBar(
            title = stringResource(R.string.backfill_title),
            onBack = onBack,
            marker = state.demoLabel.takeIf { state.isDemoDataVisible },
        )
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Space.l, end = Space.l, bottom = Space.xxxl),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            if (people.isNotEmpty()) {
                item(key = "people") {
                    PersonChips(
                        people = people.map { PersonChoice(it.id, it.name, personColors[it.id] ?: colors.acc) },
                        selectedId = snapshot.personId,
                        onSelect = onSelectPerson,
                    )
                }
            }
            item(key = "capture") {
                HealthCard {
                    Text(stringResource(R.string.backfill_history_title), style = HealthType.rowTitle.scaled(), color = colors.t1)
                    Text(stringResource(R.string.backfill_history_body), style = HealthType.meta.scaled(), color = colors.t2)
                    PrimaryButton(
                        stringResource(R.string.backfill_capture),
                        onClick = { snapshot.captureMode()?.let(onCapture) },
                        modifier = Modifier.testTag("backfill_capture"),
                        enabled = snapshot.personId != null,
                        disabledReason = stringResource(R.string.backfill_capture_need_person),
                    )
                    SecondaryButton(
                        stringResource(R.string.backfill_import),
                        onClick = { snapshot.personId?.let(onImport) },
                        modifier = Modifier.fillMaxWidth().testTag("backfill_import"),
                        enabled = snapshot.personId != null,
                    )
                }
            }
            item(key = "coverage_header") { SectionHeader(stringResource(R.string.backfill_coverage)) }
            item(key = "coverage") { CoverageCard(snapshot.coverage) }
            item(key = "queue_header") { SectionHeader(stringResource(R.string.backfill_queue, snapshot.needsReviewCount)) }
            item(key = "filters") {
                Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                    Text(stringResource(R.string.backfill_shown, visibleDocuments.size), style = HealthType.meta.scaled(), color = colors.t2)
                    BadgeRow {
                        BackfillFilter.values().forEach { option ->
                            ChoiceChip(
                                option.label,
                                option == filter,
                                { filter = option },
                                Modifier.testTag("backfill_filter_${option.name.lowercase()}"),
                            )
                        }
                    }
                }
            }
            if (visibleDocuments.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        Icons.Outlined.Description,
                        stringResource(if (snapshot.documents.isEmpty()) R.string.backfill_empty_none else R.string.backfill_empty_filtered),
                    )
                }
            } else {
                items(visibleDocuments, key = { it.id }) { document ->
                    BackfillDocumentRow(document, onReviewDocument, onOpenDocument)
                }
            }
            item(key = "prefs_header") { SectionHeader(stringResource(R.string.backfill_prefs_title)) }
            item(key = "prefs") {
                HealthCard(Modifier.testTag("backfill_network_prefs")) {
                    Text(stringResource(R.string.backfill_prefs_body), style = HealthType.meta.scaled(), color = colors.t2)
                    BadgeRow {
                        ChoiceChip(
                            stringResource(R.string.backfill_wifi_only),
                            wifiOnly,
                            { wifiOnly = !wifiOnly; backfillPrefs.setWifiOnly(wifiOnly) },
                            Modifier.testTag("backfill_wifi_only"),
                        )
                        ChoiceChip(
                            stringResource(R.string.backfill_charging),
                            requiresCharging,
                            { requiresCharging = !requiresCharging; backfillPrefs.setRequiresCharging(requiresCharging) },
                            Modifier.testTag("backfill_charging_only"),
                        )
                    }
                    SecondaryButton(
                        stringResource(R.string.backfill_process_queue),
                        onClick = { BackfillBulkWorker.enqueue(context) },
                        modifier = Modifier.fillMaxWidth().testTag("backfill_bulk_process"),
                    )
                }
            }
        }
    }
}

@Composable
private fun BackfillDocumentRow(
    document: HealthDocument,
    onReviewDocument: (HealthDocument) -> Unit,
    onOpenDocument: (HealthDocument) -> Unit,
) {
    val needsReview = document.status == DocumentStatus.NEEDS_REVIEW
    val resources = LocalContext.current.resources
    val act = { if (needsReview) onReviewDocument(document) else onOpenDocument(document) }
    HealthCard(contentPadding = PaddingValues(start = Space.l, end = Space.l, top = Space.xs, bottom = Space.l)) {
        ListRow(
            title = document.title,
            metaLines = listOf(
                backfillDateText(document),
                resources.getQuantityString(R.plurals.documents_pages, document.pageCount, document.pageCount),
            ),
            leading = { IconWell(Icons.Outlined.Description) },
            badge = { DocumentStateBadge(DocumentInboxState.of(document)) },
            onClick = act,
            modifier = Modifier.testTag("backfill_document_${document.id}"),
        )
        SecondaryButton(
            stringResource(if (needsReview) R.string.doc_action_review else R.string.backfill_action_open),
            act,
            Modifier.testTag("backfill_action_${document.id}"),
        )
    }
}

/** "5 Oct 2024", "Mar 2025" or "2024" by the date's precision, with ", approximate" when the owner marked it so (VIS-07). */
@Composable
private fun backfillDateText(document: HealthDocument): String {
    val locale = Locale.getDefault()
    val start = runCatching { DocumentSearchRules.documentDateBounds(document.documentDate).start }.getOrNull() ?: return document.documentDate
    val text = when (document.datePrecision) {
        DatePrecision.DAY -> Formatters.date(start, locale)
        DatePrecision.MONTH -> DateTimeFormatter.ofPattern("MMM yyyy", locale).format(start)
        DatePrecision.YEAR -> start.year.toString()
    }
    return if (document.documentDateApproximate) stringResource(R.string.backfill_date_approximate, text) else text
}

// ---------- Coverage grid ----------

/** 0, 1, 2 and 3-or-more documents in a month: the four shades of the grid and its legend. */
internal fun coverageLevel(count: Int): Int = count.coerceIn(0, 3)

/** Shade and text colours per level, all derived from the §3 tokens; the text on each shade keeps at least 4.5:1. */
private fun coverageShade(level: Int, c: HealthColors): Pair<Color, Color> = when (level) {
    0 -> c.s2 to c.t1
    1 -> c.accSoft to c.t1
    2 -> lerp(c.accSoft, c.acc, 0.55f) to c.t1
    else -> c.acc to c.onAcc
}

/**
 * Year by month grid. Each year row is one TalkBack node ("2024: March 2, July 1"). The count inside a cell is dropped
 * when the cell is too narrow for it at the current text size, so text never clips; the shade and the row description
 * still carry the information.
 */
@Composable
private fun CoverageCard(coverage: List<CoverageMonth>) {
    val colors = LocalHealthColors.current
    HealthCard(Modifier.testTag("backfill_coverage")) {
        if (coverage.isEmpty()) {
            Text(stringResource(R.string.backfill_coverage_empty), style = HealthType.meta.scaled(), color = colors.t2)
            return@HealthCard
        }
        val locale = Locale.getDefault()
        val resources = LocalContext.current.resources
        val textScale = (LocalDensity.current.fontScale * LocalLargeTextScale.current).coerceAtLeast(1f)
        val gap = 2.dp
        val yearWidth = (34f * textScale).dp
        CoverageLegend(colors)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cellWidth = (maxWidth - yearWidth - gap * 11) / 12
            val showCounts = cellWidth >= (11f * textScale * 1.25f).dp
            Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                Row(Modifier.clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(gap)) {
                    Box(Modifier.width(yearWidth))
                    (1..12).forEach { month ->
                        Text(
                            Month.of(month).getDisplayName(MonthTextStyle.NARROW, locale),
                            Modifier.weight(1f),
                            style = HealthType.axis.scaled(),
                            color = colors.t2,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                        )
                    }
                }
                coverage.groupBy { it.year }.toSortedMap(compareByDescending { it }).forEach { (year, monthsForYear) ->
                    val counts = (1..12).map { month ->
                        monthsForYear.filter { it.month == month }.sumOf { it.countsByType.values.sum() }
                    }
                    val described = counts.mapIndexedNotNull { index, count ->
                        if (count <= 0) null
                        else resources.getString(
                            R.string.backfill_coverage_month_count,
                            Month.of(index + 1).getDisplayName(MonthTextStyle.FULL, locale),
                            count,
                        )
                    }
                    val description = resources.getString(
                        R.string.backfill_coverage_year,
                        year.toString(),
                        if (described.isEmpty()) resources.getString(R.string.backfill_coverage_no_months) else described.joinToString(", "),
                    )
                    Row(
                        Modifier.fillMaxWidth().testTag("backfill_coverage_$year").clearAndSetSemantics { contentDescription = description },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(gap),
                    ) {
                        Text(
                            year.toString(),
                            Modifier.width(yearWidth),
                            style = HealthType.badge.scaled(),
                            color = colors.t1,
                            maxLines = 1,
                            softWrap = false,
                        )
                        counts.forEach { count -> CoverageCell(count, showCounts, Modifier.weight(1f), colors) }
                    }
                    val yearOnly = monthsForYear.filter { it.month == null }.sumOf { it.countsByType.values.sum() }
                    if (yearOnly > 0) {
                        Row(Modifier.padding(start = yearWidth)) {
                            StatusBadge(StatusRole.Warn, resources.getQuantityString(R.plurals.backfill_year_only, yearOnly, yearOnly))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CoverageCell(count: Int, showCount: Boolean, modifier: Modifier, colors: HealthColors) {
    val level = coverageLevel(count)
    val (background, content) = coverageShade(level, colors)
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier.heightIn(min = 28.dp).clip(shape).background(background)
            .then(if (level == 0) Modifier.border(1.dp, colors.line, shape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (showCount && count > 0) Text(
            if (count > 9) "9+" else count.toString(),
            style = HealthType.axis.copy(fontWeight = FontWeight.Bold).scaled(),
            color = content,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** The key to the shades; decorative for TalkBack, which reads each year row instead. */
@Composable
private fun CoverageLegend(colors: HealthColors) {
    val labels = listOf("0", "1", "2", stringResource(R.string.backfill_legend_three_plus))
    BadgeRow(Modifier.clearAndSetSemantics { }) {
        Text(stringResource(R.string.backfill_legend_title), style = HealthType.meta.scaled(), color = colors.t2)
        labels.forEachIndexed { level, label ->
            val shape = RoundedCornerShape(4.dp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                Box(
                    Modifier.size(16.dp).clip(shape).background(coverageShade(level, colors).first)
                        .then(if (level == 0) Modifier.border(1.dp, colors.line, shape) else Modifier),
                )
                Text(label, style = HealthType.meta.scaled(), color = colors.t2)
            }
        }
    }
}
