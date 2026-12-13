package com.familyhealth.app.platform

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.familyhealth.app.R
import com.familyhealth.app.data.sync.SyncStateStore
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.ui.SettingsCheckRow
import com.familyhealth.app.ui.SettingsGroupTitle
import com.familyhealth.app.ui.SettingsNote
import com.familyhealth.app.ui.design.SecondaryButton
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.StatusBadge
import com.familyhealth.app.ui.design.StatusRole
import com.familyhealth.app.ui.design.TextAction
import kotlinx.coroutines.launch
import java.io.File

/**
 * Backup and Drive: the offline two-phone sync bundle. The bundle passphrase typed here is plain `remember` state (not
 * saveable), masked, never logged, and cleared after each export or import. It is typed each time and never stored.
 */
@Composable
fun SyncBundleSettings(
    repository: HealthRepository,
    onPickImportFile: (onResult: (File?) -> Unit) -> Unit,
    onShareExportFile: (File) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val syncState = remember { SyncStateStore(context) }
    var passphrase by remember { mutableStateOf("") }
    var trustedSource by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var dualEditNotices by remember { mutableStateOf(syncState.dualEditNoticeCount()) }
    val passphraseReady = passphrase.length >= 12
    val exportReason = if (passphraseReady) null else stringResource(R.string.settings_sync_reason_passphrase)
    val importReason = exportReason ?: if (trustedSource) null else stringResource(R.string.settings_sync_reason_trusted)

    Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
        SettingsGroupTitle(stringResource(R.string.settings_sync_title))
        SettingsNote(stringResource(R.string.settings_sync_intro))
        if (dualEditNotices > 0) {
            StatusBadge(StatusRole.Warn, stringResource(R.string.settings_sync_dual_edit_badge))
            SettingsNote(pluralStringResource(R.plurals.settings_sync_dual_edit, dualEditNotices, dualEditNotices))
            TextAction(
                stringResource(R.string.settings_sync_dismiss),
                onClick = {
                    syncState.clearDualEditNotices()
                    dualEditNotices = syncState.dualEditNoticeCount()
                    status = context.getString(R.string.settings_sync_dismissed)
                },
            )
        }
        OutlinedTextField(
            passphrase,
            { passphrase = it },
            Modifier.fillMaxWidth().testTag("settings_sync_passphrase"),
            label = { Text(stringResource(R.string.settings_sync_passphrase_label)) },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            singleLine = true,
        )
        SecondaryButton(
            stringResource(if (busy) R.string.settings_sync_working else R.string.settings_sync_export),
            enabled = !busy && passphraseReady,
            modifier = Modifier.fillMaxWidth().testTag("settings_sync_export"),
            onClick = {
                scope.launch {
                    busy = true
                    status = context.getString(R.string.settings_sync_building)
                    try {
                        val file = File(context.cacheDir, "exports/sync-${System.currentTimeMillis()}.fhsync")
                        val summary = repository.exportSyncBundle(passphrase.toCharArray(), file)
                        passphrase = ""
                        status = context.getString(R.string.settings_sync_exported, summary.changeCount, summary.seqStart, summary.seqEnd)
                        onShareExportFile(summary.outputFile)
                    } catch (error: Exception) {
                        status = when (error.message) {
                            "No new changes to export" -> context.getString(R.string.settings_sync_nothing_new)
                            else -> context.getString(R.string.settings_sync_export_failed)
                        }
                    } finally {
                        busy = false
                    }
                }
            },
        )
        SettingsCheckRow(
            stringResource(R.string.settings_sync_trusted), trustedSource, { trustedSource = it },
            Modifier.testTag("settings_sync_trusted"),
        )
        if (importReason != null && !busy) SettingsNote(importReason)
        SecondaryButton(
            stringResource(R.string.settings_sync_import),
            enabled = !busy && trustedSource && passphraseReady,
            modifier = Modifier.fillMaxWidth().testTag("settings_sync_import"),
            onClick = {
                onPickImportFile { picked ->
                    if (picked == null) {
                        status = context.getString(R.string.settings_sync_import_cancelled)
                        return@onPickImportFile
                    }
                    scope.launch {
                        busy = true
                        status = context.getString(R.string.settings_sync_applying)
                        try {
                            val summary = repository.importSyncBundle(picked, passphrase.toCharArray())
                            passphrase = ""
                            trustedSource = false
                            status = when {
                                summary.rejectedNewerSchema -> context.getString(R.string.settings_sync_newer_schema)
                                summary.ownBundle -> context.getString(R.string.settings_sync_own_bundle)
                                else -> buildString {
                                    append(context.getString(R.string.settings_sync_imported_from, summary.sourceDeviceName, summary.applied))
                                    if (summary.skippedConflict > 0) append(context.getString(R.string.settings_sync_kept_local, summary.skippedConflict))
                                    if (summary.skippedUnsupported > 0) append(context.getString(R.string.settings_sync_skipped, summary.skippedUnsupported))
                                    if (summary.parked > 0) append(context.getString(R.string.settings_sync_parked, summary.parked))
                                    if (summary.dualEditNotices > 0) append(context.getString(R.string.settings_sync_import_dual_edit, summary.dualEditNotices))
                                }
                            }
                            dualEditNotices = syncState.dualEditNoticeCount()
                        } catch (_: Exception) {
                            status = context.getString(R.string.settings_sync_import_failed)
                        } finally {
                            busy = false
                        }
                    }
                }
            },
        )
        if (status.isNotBlank()) SettingsNote(status)
    }
}
