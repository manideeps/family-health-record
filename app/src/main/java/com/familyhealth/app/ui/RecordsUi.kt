package com.familyhealth.app.ui

import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Biotech
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.ChildCare
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LocalHospital
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.Receipt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Vaccines
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.DocumentInboxState
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.ui.design.Formatters
import com.familyhealth.app.ui.design.HealthCard
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.IconWell
import com.familyhealth.app.ui.design.ListRow
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.PersonAvatar
import com.familyhealth.app.ui.design.PersonColors
import com.familyhealth.app.ui.design.Radius
import com.familyhealth.app.ui.design.RowDivider
import com.familyhealth.app.ui.design.RowHeader
import com.familyhealth.app.ui.design.ScreenTitle
import com.familyhealth.app.ui.design.SecondaryButton
import com.familyhealth.app.ui.design.SectionHeader
import com.familyhealth.app.ui.design.Sizes
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.StatusBadge
import com.familyhealth.app.ui.design.StatusRole
import com.familyhealth.app.ui.design.scaled
import com.familyhealth.app.ui.navigation.DetailScreen
import java.time.Instant
import java.time.ZoneId

/** The most documents the Inbox lists before "See all" (R-9). */
private const val INBOX_DOCUMENT_ROWS = 3

/**
 * The Records tab (DESIGN-V3 §4, R-9): Search, an Inbox for what needs attention, then one Browse row per
 * clinical area. Each destination has exactly one route.
 *
 * The Inbox keeps the Review queue and Backfill rows and adds the person's documents that are being read,
 * could not be read, or failed (newest first, at most [INBOX_DOCUMENT_ROWS]). Documents that need review are the
 * Review queue row, so they are not repeated. [onSearch] opens Documents with its search field focused;
 * [onRequestExtraction] is the app's existing read/retry request.
 */
@Composable
internal fun RecordsHubScreen(
    state: HealthState,
    open: (DetailScreen) -> Unit,
    onSearch: () -> Unit = { open(DetailScreen.Documents) },
    onRequestExtraction: (HealthDocument) -> Unit = {},
) {
    val resources = LocalContext.current.resources
    val scoped = state.selectedPersonId
    val documentCount = state.documents.count { scoped == null || it.personId == scoped }
    val nextVisit = state.upcomingAppointments.filter { scoped == null || it.personId == scoped }.minByOrNull { it.date }
    val eventCount = state.events.count { scoped == null || it.personId == scoped }
    val hasChild = state.people.any { it.isChildOverride == true }
    val attention = state.documents
        .filter { (scoped == null || it.personId == scoped) && DocumentInboxState.of(it).needsAttention }
        .sortedByDescending { it.audit.updatedAt }
    val personColors = PersonColors.forPeople(state.people)
    val accent = LocalHealthColors.current.acc
    val now = Instant.now()
    val zone = ZoneId.systemDefault()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Space.l).padding(bottom = Space.xxl),
        verticalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        ScreenTitle(stringResource(R.string.records_title), Modifier.padding(horizontal = Space.xs, vertical = Space.s))
        SearchEntry(onSearch, Modifier.testTag("records_search"))

        SectionHeader(stringResource(R.string.records_inbox))
        HealthCard(contentPadding = PaddingValues(horizontal = Space.l, vertical = Space.xs)) {
            Column {
                ListRow(
                    title = stringResource(R.string.records_review_queue),
                    meta = stringResource(
                        if (state.pendingReviewCount > 0) R.string.records_review_queue_meta else R.string.records_review_queue_empty,
                    ),
                    leading = { IconWell(Icons.AutoMirrored.Outlined.FactCheck) },
                    badge = if (state.pendingReviewCount > 0) {
                        { StatusBadge(StatusRole.Attention, stringResource(R.string.records_review_badge, state.pendingReviewCount)) }
                    } else null,
                    onClick = { open(DetailScreen.ReviewQueue) },
                    modifier = Modifier.testTag("records_review_queue"),
                )
                RowDivider()
                attention.take(INBOX_DOCUMENT_ROWS).forEach { document ->
                    val inbox = DocumentInboxState.of(document)
                    val person = state.people.firstOrNull { it.id == document.personId }
                    val actionLabel = documentActionLabel(inbox.action)
                    // Combined design: person and state badge on the header line, then the title with the
                    // action as a secondary button (no filled button in the Inbox; none is the single next step).
                    Column(
                        Modifier.fillMaxWidth().heightIn(min = Sizes.listRow).padding(vertical = Space.m)
                            .testTag("records_doc_${document.id}"),
                        verticalArrangement = Arrangement.spacedBy(Space.s),
                    ) {
                        RowHeader(
                            person?.name.orEmpty(),
                            leading = { PersonAvatar(person?.name.orEmpty(), personColors[document.personId] ?: accent) },
                            trailing = { DocumentStateBadge(inbox) },
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Space.m),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                                Text(document.title, style = HealthType.rowTitle.scaled(), color = LocalHealthColors.current.t1)
                                Text(
                                    documentCaptureMeta(resources, document, now, zone),
                                    style = HealthType.meta.scaled(),
                                    color = LocalHealthColors.current.t2,
                                    modifier = Modifier.testTag("records_doc_meta_${document.id}"),
                                )
                            }
                            actionLabel?.let { label ->
                                SecondaryButton(
                                    label,
                                    { performDocumentAction(inbox.action, document, open, onRequestExtraction) },
                                    Modifier.testTag("records_doc_action_${document.id}"),
                                )
                            }
                        }
                    }
                    RowDivider()
                }
                if (attention.size > INBOX_DOCUMENT_ROWS) {
                    ListRow(
                        title = stringResource(R.string.records_inbox_see_all),
                        meta = resources.getQuantityString(R.plurals.records_inbox_attention, attention.size, attention.size),
                        leading = { IconWell(Icons.Outlined.Description) },
                        onClick = { open(DetailScreen.Documents) },
                        modifier = Modifier.testTag("records_inbox_see_all"),
                    )
                    RowDivider()
                }
                ListRow(
                    title = stringResource(R.string.records_backfill),
                    meta = stringResource(R.string.records_backfill_meta),
                    leading = { IconWell(Icons.Outlined.History) },
                    onClick = { open(DetailScreen.Backfill()) },
                    modifier = Modifier.testTag("records_backfill"),
                )
            }
        }

        SectionHeader(stringResource(R.string.records_browse))
        HealthCard(contentPadding = PaddingValues(horizontal = Space.l, vertical = Space.xs)) {
            Column {
                BrowseRow(
                    stringResource(R.string.records_documents),
                    resources.getQuantityString(R.plurals.records_documents_meta, documentCount, documentCount),
                    Icons.Outlined.Description, DetailScreen.Documents, testTag = "records_documents", open = open,
                )
                RowDivider()
                BrowseRow(stringResource(R.string.records_labs), stringResource(R.string.records_labs_meta), Icons.Outlined.Biotech, DetailScreen.Labs(), testTag = "records_labs", open = open)
                RowDivider()
                BrowseRow(
                    stringResource(R.string.records_visits),
                    nextVisit?.let { stringResource(R.string.records_visits_next, formatDate(it.date)) } ?: stringResource(R.string.records_visits_meta),
                    Icons.Outlined.CalendarMonth, DetailScreen.NextVisit(), testTag = "records_visits", open = open,
                )
                RowDivider()
                BrowseRow(stringResource(R.string.records_vaccines), stringResource(R.string.records_vaccines_meta), Icons.Outlined.Vaccines, DetailScreen.Vaccines(), testTag = "records_vaccines", open = open)
                if (hasChild) {
                    RowDivider()
                    BrowseRow(stringResource(R.string.records_growth), stringResource(R.string.records_growth_meta), Icons.Outlined.ChildCare, DetailScreen.Growth(), testTag = "records_growth", open = open)
                }
                RowDivider()
                BrowseRow(stringResource(R.string.records_vitals), stringResource(R.string.records_vitals_meta), Icons.Outlined.MonitorHeart, DetailScreen.Vitals(), testTag = "records_vitals", open = open)
                RowDivider()
                BrowseRow(
                    stringResource(R.string.records_events),
                    if (eventCount > 0) stringResource(R.string.records_events_count, eventCount) else stringResource(R.string.records_events_meta),
                    Icons.Outlined.LocalHospital, DetailScreen.Events, testTag = "records_events", open = open,
                )
                RowDivider()
                BrowseRow(stringResource(R.string.records_bills), stringResource(R.string.records_bills_meta), Icons.Outlined.Receipt, DetailScreen.Bills, testTag = "records_bills", open = open)
            }
        }
    }
}

/**
 * "Scanned today", "Added yesterday" or "Scanned Wed 18 Nov" for an Inbox row, from when the app captured the
 * document ([HealthDocument.audit] `createdAt`). Only the camera scans; a shared or imported file is "Added".
 */
private fun documentCaptureMeta(resources: Resources, document: HealthDocument, now: Instant, zone: ZoneId): String {
    val day = Formatters.relativeDay(Instant.ofEpochMilli(document.audit.createdAt), now, zone)
    val scanned = document.source == DocumentSource.CAMERA
    return when (day.kind) {
        Formatters.DayKind.TODAY -> resources.getString(if (scanned) R.string.records_doc_scanned_today else R.string.records_doc_added_today)
        Formatters.DayKind.YESTERDAY -> resources.getString(if (scanned) R.string.records_doc_scanned_yesterday else R.string.records_doc_added_yesterday)
        Formatters.DayKind.DATE -> resources.getString(if (scanned) R.string.records_doc_scanned_on else R.string.records_doc_added_on, day.text)
    }
}

@Composable
private fun BrowseRow(
    title: String,
    meta: String,
    icon: ImageVector,
    destination: DetailScreen,
    testTag: String,
    open: (DetailScreen) -> Unit,
) = ListRow(
    title = title,
    meta = meta,
    leading = { IconWell(icon) },
    onClick = { open(destination) },
    modifier = Modifier.testTag(testTag),
)

/**
 * The hub's search entry. It looks like a field but is one tap target: it opens Documents with its real search
 * field focused, so typing happens in one place (the outline is `field`, 3:1 against the page, VIS-01).
 */
@Composable
private fun SearchEntry(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalHealthColors.current
    val label = stringResource(R.string.records_search)
    val shape = RoundedCornerShape(Radius.control)
    Row(
        modifier.fillMaxWidth().heightIn(min = 52.dp).clip(shape).background(colors.s1).border(1.dp, colors.field, shape)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .padding(horizontal = Space.l, vertical = Space.m),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.m),
    ) {
        Icon(Icons.Outlined.Search, contentDescription = null, tint = colors.t2, modifier = Modifier.size(22.dp))
        Text(label, style = HealthType.body.scaled(), color = colors.t2)
    }
}
