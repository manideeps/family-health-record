package com.familyhealth.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.AuditHistory
import com.familyhealth.app.domain.logic.HistoryRestoreResult
import com.familyhealth.app.domain.model.AuditEntry
import com.familyhealth.app.domain.repository.HealthRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import com.familyhealth.app.ui.design.BadgeRow
import com.familyhealth.app.ui.design.FormSheet
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.ListRow
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.RowDivider
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.StatusBadge
import com.familyhealth.app.ui.design.StatusRole
import com.familyhealth.app.ui.design.TextAction
import com.familyhealth.app.ui.design.scaled

data class AuditHistoryTarget(
    val entityType: String,
    val entityId: String,
    val title: String,
)

/**
 * What a History sheet needs to restore a version: the repository, a scope that outlives the sheet, and the snackbar that
 * announces the result. The app provides it once ([LocalHistoryRestore]); a sheet shown without it is read-only.
 */
internal class HistoryRestoreHost(
    val repository: HealthRepository,
    val scope: CoroutineScope,
    val snackbars: SnackbarHostState,
)

internal val LocalHistoryRestore = staticCompositionLocalOf<HistoryRestoreHost?> { null }

@Composable
internal fun AuditHistoryEntitySheet(
    target: AuditHistoryTarget,
    entries: List<AuditEntry>,
    onDismiss: () -> Unit,
) {
    val host = LocalHistoryRestore.current
    val context = LocalContext.current
    val rows = remember(entries, target) { AuditHistory.forEntity(entries, target.entityType, target.entityId) }
    var confirming by remember { mutableStateOf<AuditHistory.Row?>(null) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }

    AuditHistorySheet(
        title = stringResource(R.string.audit_history_entity_title, target.title),
        subtitle = stringResource(R.string.audit_history_entity_subtitle, AuditHistory.entityTypeLabel(target.entityType)),
        rows = rows,
        onDismiss = onDismiss,
        listModifier = Modifier.testTag("audit_history_entity"),
        notice = notice,
        onRestore = host?.let { { row -> notice = null; confirming = row } },
    )
    val row = confirming
    if (row != null && host != null) {
        RestoreConfirmDialog(
            whenLabel = row.whenLabel,
            busy = busy,
            onDismiss = { if (!busy) confirming = null },
            onConfirm = {
                if (!busy) {
                    busy = true
                    host.scope.launch {
                        val result = try {
                            host.repository.restoreHistoryVersion(target.entityType, target.entityId, row.sequence)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            HistoryRestoreResult.Refused(failure.message ?: context.getString(R.string.audit_history_restore_failed))
                        }
                        busy = false
                        confirming = null
                        when (result) {
                            HistoryRestoreResult.Restored -> {
                                // The record's own screen shows the restored values, so the sheet closes and a note says what happened.
                                onDismiss()
                                host.snackbars.showSnackbar(context.getString(R.string.audit_history_restored, row.whenLabel))
                            }
                            HistoryRestoreResult.AlreadyCurrent -> notice = context.getString(R.string.audit_history_restore_same)
                            is HistoryRestoreResult.Refused -> notice = result.message
                        }
                    }
                }
            },
        )
    }
}

@Composable
private fun RestoreConfirmDialog(whenLabel: String, busy: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val colors = LocalHealthColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.s1,
        title = { Text(stringResource(R.string.audit_history_restore_title), style = HealthType.barTitle.scaled(), color = colors.t1) },
        text = { Text(stringResource(R.string.audit_history_restore_body, whenLabel), style = HealthType.body.scaled(), color = colors.t2) },
        confirmButton = {
            TextAction(
                stringResource(if (busy) R.string.audit_history_restore_working else R.string.audit_history_restore_confirm),
                onConfirm, Modifier.testTag("audit_history_restore_confirm"), enabled = !busy,
            )
        },
        dismissButton = {
            TextAction(stringResource(R.string.audit_history_restore_cancel), onDismiss, Modifier.testTag("audit_history_restore_cancel"), enabled = !busy)
        },
    )
}

@Composable
internal fun AuditHistoryHouseholdSheet(
    entries: List<AuditEntry>,
    onDismiss: () -> Unit,
) {
    AuditHistorySheet(
        title = stringResource(R.string.audit_history_household_title),
        subtitle = stringResource(R.string.audit_history_household_subtitle),
        rows = AuditHistory.recentHousehold(entries),
        onDismiss = onDismiss,
        listModifier = Modifier.testTag("audit_history_household"),
    )
}

/** The read-only audit trail as a kit [FormSheet]: one [ListRow] per change with its facts stacked, and Close below the scrolling list. */
@Composable
private fun AuditHistorySheet(
    title: String,
    subtitle: String,
    rows: List<AuditHistory.Row>,
    onDismiss: () -> Unit,
    listModifier: Modifier,
    /** A sentence about the last Restore that changed nothing (refused, or already the same). */
    notice: String? = null,
    /** Offers "Restore this version" on the rows that allow it; null leaves the sheet read-only. */
    onRestore: ((AuditHistory.Row) -> Unit)? = null,
) {
    val colors = LocalHealthColors.current
    FormSheet(title, onDismiss) {
        Column(
            listModifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.s),
        ) {
            Text(subtitle, style = HealthType.body.scaled(), color = colors.t2)
            Text(stringResource(R.string.audit_history_readonly), style = HealthType.meta.scaled(), color = colors.t3)
            if (notice != null) Text(notice, Modifier.testTag("audit_history_restore_notice"), style = HealthType.body.scaled(), color = colors.crit)
            if (rows.isEmpty()) {
                Text(stringResource(R.string.audit_history_empty), style = HealthType.body.scaled(), color = colors.t2)
            } else {
                rows.forEachIndexed { index, row ->
                    if (index > 0) RowDivider()
                    ListRow(
                        title = row.operationLabel,
                        metaLines = listOfNotNull(row.whenLabel, row.actorLabel, row.detail),
                        badge = if (row.dualEditNotice) {
                            { BadgeRow { StatusBadge(StatusRole.Warn, stringResource(R.string.audit_history_dual_edit)) } }
                        } else null,
                    )
                    if (onRestore != null && row.restorable) {
                        TextAction(
                            stringResource(R.string.audit_history_restore), { onRestore(row) },
                            Modifier.testTag("audit_history_restore_${row.sequence}"),
                        )
                    }
                }
            }
        }
        TextAction(stringResource(R.string.audit_history_close), onDismiss, Modifier.fillMaxWidth().testTag("audit_history_close"))
    }
}

@Composable
internal fun AuditHistoryLink(label: String = stringResource(R.string.audit_history_link), onClick: () -> Unit) =
    TextAction(label, onClick, Modifier.testTag("audit_history_open"))
