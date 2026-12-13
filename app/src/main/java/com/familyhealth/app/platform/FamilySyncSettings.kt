package com.familyhealth.app.platform

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.familyhealth.app.R
import com.familyhealth.app.integration.sync.engine.RestoreState
import com.familyhealth.app.ui.SettingsGroupTitle
import com.familyhealth.app.ui.SettingsNote
import com.familyhealth.app.ui.SettingsSwitchRow
import com.familyhealth.app.ui.design.DestructiveAction
import com.familyhealth.app.ui.design.FormSheet
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.MetaLines
import com.familyhealth.app.ui.design.PrimaryButton
import com.familyhealth.app.ui.design.SecondaryButton
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.StatusBadge
import com.familyhealth.app.ui.design.StatusRole
import com.familyhealth.app.ui.design.TextAction
import com.familyhealth.app.ui.design.scaled
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The sheets this section opens. Saved across rotation; the passphrase typed into one is not. */
private enum class FamilySyncSheet { SET_UP, JOIN, LEAVE }

/**
 * Settings > Backup & Drive > Family sync (docs/SYNC-PLAN.md S3/S7), the UI over the sync stores. A phone without a family
 * key offers "Set up family sync" and "Join a family" (both need Google Drive connected). A set-up phone shows the status
 * line, the account sync uses, a Pause switch, Sync now, the phone's name and Leave family.
 *
 * Passphrases are masked, held in plain `remember` state (never saved or logged), and cleared on success. Leave family
 * forgets the key and stops sync work; it deletes no records. [now] is injectable for tests.
 */
@Composable
fun FamilySyncSettings(
    backend: FamilySyncBackend,
    driveConnected: Boolean,
    now: () -> Long = System::currentTimeMillis,
) {
    var setUp by remember(backend) { mutableStateOf(backend.isSetUp()) }
    var sheet by rememberSaveable { mutableStateOf<FamilySyncSheet?>(null) }
    // A string resource id: the note under Sync now, or after joining a family that already existed.
    var notice by remember { mutableStateOf<Int?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
        SettingsGroupTitle(stringResource(R.string.family_sync_title), Modifier.semantics { heading() }.testTag("family_sync_title"))
        if (setUp) {
            FamilySyncStatusContent(
                backend = backend,
                driveConnected = driveConnected,
                now = now,
                notice = notice,
                onNotice = { notice = it },
                onLeave = { sheet = FamilySyncSheet.LEAVE },
            )
        } else {
            MetaLines(
                listOf(
                    stringResource(R.string.family_sync_intro_1),
                    stringResource(R.string.family_sync_intro_2),
                    stringResource(R.string.family_sync_intro_3),
                ),
                Modifier.testTag("family_sync_intro"),
            )
            if (!driveConnected) SettingsNote(stringResource(R.string.family_sync_reason_drive), Modifier.testTag("family_sync_reason_drive"))
            SecondaryButton(
                stringResource(R.string.family_sync_setup_button),
                onClick = { sheet = FamilySyncSheet.SET_UP },
                modifier = Modifier.fillMaxWidth().testTag("family_sync_setup"),
                enabled = driveConnected,
            )
            SecondaryButton(
                stringResource(R.string.family_sync_join_button),
                onClick = { sheet = FamilySyncSheet.JOIN },
                modifier = Modifier.fillMaxWidth().testTag("family_sync_join"),
                enabled = driveConnected,
            )
        }
    }

    when (sheet) {
        FamilySyncSheet.SET_UP, FamilySyncSheet.JOIN -> PassphraseSheet(
            mode = if (sheet == FamilySyncSheet.SET_UP) SetupMode.SET_UP else SetupMode.JOIN,
            backend = backend,
            onSwitchMode = { sheet = if (it == SetupMode.SET_UP) FamilySyncSheet.SET_UP else FamilySyncSheet.JOIN },
            onDone = {
                sheet = null
                setUp = backend.isSetUp()
                notice = null
            },
            onDismiss = { sheet = null },
        )
        FamilySyncSheet.LEAVE -> LeaveSheet(
            onConfirm = {
                backend.leave()
                sheet = null
                notice = null
                setUp = backend.isSetUp()
            },
            onDismiss = { sheet = null },
        )
        null -> Unit
    }
}

@Composable
private fun FamilySyncStatusContent(
    backend: FamilySyncBackend,
    driveConnected: Boolean,
    now: () -> Long,
    @StringRes notice: Int?,
    onNotice: (Int?) -> Unit,
    onLeave: () -> Unit,
) {
    val snapshot by remember(backend) { backend.snapshots() }.collectAsState(initial = remember(backend) { backend.snapshot() })
    // "Synced 5 min ago" has to move on without a status change, so the line is recomputed twice a minute.
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(TICK_MS)
            tick++
        }
    }
    val restoreState by remember(backend) { backend.restoreState() }.collectAsState(initial = RestoreState.Idle)
    // One automatic attempt each time this screen opens, for a restore that was cut short (a rotation does not repeat it).
    LaunchedEffect(backend) { backend.resumeRestore(auto = true) }
    val restoreLine = FamilySyncRestoreLine.from(snapshot.restorePending, restoreState)
    val line = remember(snapshot, tick) { FamilySyncStatusLine.from(snapshot, now()) }
    val email = remember(snapshot) { backend.accountEmail() }
    var accountDoubt by remember { mutableStateOf(false) }

    val (role, badgeText) = when (line.kind) {
        FamilySyncStatusKind.SYNCED -> StatusRole.Ok to stringResource(R.string.family_sync_status_synced, line.age?.let { ageText(it) }.orEmpty())
        FamilySyncStatusKind.NEVER_SYNCED -> StatusRole.Info to stringResource(R.string.family_sync_status_never)
        FamilySyncStatusKind.RECONNECT -> StatusRole.Warn to stringResource(R.string.family_sync_status_reconnect)
        FamilySyncStatusKind.WRONG_ACCOUNT -> StatusRole.Critical to stringResource(R.string.family_sync_status_wrong_account)
        FamilySyncStatusKind.UPDATE_NEEDED -> StatusRole.Warn to stringResource(R.string.family_sync_status_update)
        FamilySyncStatusKind.PAUSED -> StatusRole.Info to stringResource(R.string.family_sync_status_paused)
        FamilySyncStatusKind.RETRYING -> StatusRole.Warn to stringResource(R.string.family_sync_status_retrying)
    }
    val explanation = when (line.kind) {
        FamilySyncStatusKind.SYNCED -> null
        FamilySyncStatusKind.NEVER_SYNCED -> stringResource(R.string.family_sync_status_never_note)
        FamilySyncStatusKind.RECONNECT -> stringResource(R.string.family_sync_status_reconnect_note)
        FamilySyncStatusKind.WRONG_ACCOUNT -> stringResource(R.string.family_sync_status_wrong_account_note)
        FamilySyncStatusKind.UPDATE_NEEDED -> stringResource(R.string.family_sync_status_update_note)
        FamilySyncStatusKind.PAUSED -> stringResource(R.string.family_sync_status_paused_note)
        FamilySyncStatusKind.RETRYING -> stringResource(R.string.family_sync_status_retrying_note)
    }
    val lastSynced = if (line.kind != FamilySyncStatusKind.SYNCED) line.age?.let { stringResource(R.string.family_sync_last_synced, ageText(it)) } else null

    if (restoreLine != null) RestoreSection(restoreLine, onRetry = { backend.resumeRestore(auto = false) })

    StatusBadge(role, badgeText, Modifier.testTag("family_sync_status"))
    val notes = listOfNotNull(explanation, lastSynced)
    if (notes.isNotEmpty()) MetaLines(notes, Modifier.testTag("family_sync_status_note"))

    if (email != null) {
        SettingsNote(stringResource(R.string.family_sync_account, email), Modifier.testTag("family_sync_account"))
        if (snapshot.pinnedAutomatically) {
            StatusBadge(StatusRole.Attention, stringResource(R.string.family_sync_account_check_badge), Modifier.testTag("family_sync_account_check"))
            Text(
                stringResource(R.string.family_sync_account_check_title),
                Modifier.semantics { heading() },
                style = HealthType.rowTitle.scaled(),
                color = LocalHealthColors.current.t1,
            )
            SettingsNote(stringResource(R.string.family_sync_account_check_note, email))
            SecondaryButton(
                stringResource(R.string.family_sync_account_yes),
                onClick = {
                    backend.confirmAccount()
                    accountDoubt = false
                },
                modifier = Modifier.fillMaxWidth().testTag("family_sync_account_yes"),
            )
            TextAction(
                stringResource(R.string.family_sync_account_no),
                onClick = { accountDoubt = true },
                modifier = Modifier.fillMaxWidth().testTag("family_sync_account_no"),
            )
            if (accountDoubt) SettingsNote(stringResource(R.string.family_sync_account_wrong_help), Modifier.testTag("family_sync_account_help"))
        }
    }

    SettingsSwitchRow(
        title = stringResource(R.string.family_sync_pause_title),
        metaLines = listOf(stringResource(if (snapshot.paused) R.string.family_sync_pause_meta_on else R.string.family_sync_pause_meta_off)),
        checked = snapshot.paused,
        onCheckedChange = { backend.setPaused(it) },
        modifier = Modifier.testTag("family_sync_pause"),
    )

    val syncReason = when {
        snapshot.restorePending -> stringResource(R.string.family_sync_now_reason_restoring)
        snapshot.paused -> stringResource(R.string.family_sync_now_reason_paused)
        !driveConnected -> stringResource(R.string.family_sync_now_reason_drive)
        else -> null
    }
    if (syncReason != null) SettingsNote(syncReason, Modifier.testTag("family_sync_now_reason"))
    SecondaryButton(
        stringResource(R.string.family_sync_now),
        onClick = { onNotice(if (backend.syncNow()) R.string.family_sync_now_started else R.string.family_sync_now_unavailable) },
        modifier = Modifier.fillMaxWidth().testTag("family_sync_now"),
        enabled = syncReason == null,
    )
    if (notice != null) {
        SettingsNote(stringResource(notice), Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("family_sync_notice"))
    }

    SettingsNote(stringResource(R.string.family_sync_this_phone, remember(backend) { backend.deviceName() }), Modifier.testTag("family_sync_device"))
    DestructiveAction(
        stringResource(R.string.family_sync_leave),
        onClick = onLeave,
        modifier = Modifier.fillMaxWidth().testTag("family_sync_leave"),
        icon = Icons.AutoMirrored.Outlined.Logout,
    )
}

/**
 * The restore after joining a family or reinstalling: an indeterminate bar while it runs, the count when it is done, and for
 * every other result a plain explanation with Try again (the restore stays pending until one attempt succeeds).
 */
@Composable
private fun RestoreSection(line: FamilySyncRestoreLine, onRetry: () -> Unit) {
    val colors = LocalHealthColors.current
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    when (line.kind) {
        FamilySyncRestoreKind.RESTORING -> {
            StatusBadge(StatusRole.Info, stringResource(R.string.family_sync_restore_running), live.testTag("family_sync_restore"))
            val description = stringResource(R.string.family_sync_restore_description)
            LinearProgressIndicator(
                Modifier.fillMaxWidth().semantics { contentDescription = description }.testTag("family_sync_restore_progress"),
                color = colors.acc,
                trackColor = colors.s2,
            )
            SettingsNote(stringResource(R.string.family_sync_restore_running_note))
        }
        FamilySyncRestoreKind.DONE -> StatusBadge(
            StatusRole.Ok,
            pluralStringResource(R.plurals.family_sync_restore_done, line.applied, line.applied),
            live.testTag("family_sync_restore"),
        )
        else -> {
            val (badge, note) = when (line.kind) {
                FamilySyncRestoreKind.NO_CHECKPOINT -> R.string.family_sync_restore_none to R.string.family_sync_restore_none_note
                FamilySyncRestoreKind.UPDATE_NEEDED -> R.string.family_sync_restore_update to R.string.family_sync_restore_update_note
                FamilySyncRestoreKind.NETWORK -> R.string.family_sync_restore_failed to R.string.family_sync_problem_network
                FamilySyncRestoreKind.RECONNECT -> R.string.family_sync_restore_failed to R.string.family_sync_problem_reconnect
                FamilySyncRestoreKind.UNREADABLE -> R.string.family_sync_restore_failed to R.string.family_sync_restore_unreadable_note
                else -> R.string.family_sync_restore_failed to R.string.family_sync_problem_other
            }
            val role = if (line.kind == FamilySyncRestoreKind.NO_CHECKPOINT) StatusRole.Info else StatusRole.Warn
            StatusBadge(role, stringResource(badge), live.testTag("family_sync_restore"))
            MetaLines(listOf(stringResource(note)), Modifier.testTag("family_sync_restore_note"))
            SecondaryButton(
                stringResource(R.string.family_sync_restore_retry),
                onClick = onRetry,
                modifier = Modifier.fillMaxWidth().testTag("family_sync_restore_retry"),
            )
        }
    }
}

@Composable
private fun PassphraseSheet(
    mode: SetupMode,
    backend: FamilySyncBackend,
    onSwitchMode: (SetupMode) -> Unit,
    onDone: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    // Plain remember, not saveable: the passphrase never goes into a Bundle.
    var passphrase by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<SetupProblem?>(null) }
    val settingUp = mode == SetupMode.SET_UP
    val issue = PassphraseRules.issue(passphrase, confirmation.takeIf { settingUp })
    val reason = when (issue) {
        PassphraseIssue.TOO_SHORT -> stringResource(R.string.family_sync_reason_short)
        PassphraseIssue.MISMATCH -> stringResource(R.string.family_sync_reason_match)
        null -> null
    }
    val colors = LocalHealthColors.current

    FormSheet(
        title = stringResource(if (settingUp) R.string.family_sync_setup_title else R.string.family_sync_join_title),
        onDismiss = onDismiss,
        dismissible = !busy,
        secure = true,
    ) {
        MetaLines(
            if (settingUp) listOf(stringResource(R.string.family_sync_setup_intro_1), stringResource(R.string.family_sync_setup_intro_2))
            else listOf(stringResource(R.string.family_sync_join_intro)),
        )
        OutlinedTextField(
            passphrase,
            { passphrase = it; problem = null },
            Modifier.fillMaxWidth().testTag("family_sync_passphrase"),
            label = { Text(stringResource(R.string.family_sync_passphrase_label)) },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            singleLine = true,
            enabled = !busy,
        )
        if (settingUp) {
            OutlinedTextField(
                confirmation,
                { confirmation = it; problem = null },
                Modifier.fillMaxWidth().testTag("family_sync_passphrase_confirm"),
                label = { Text(stringResource(R.string.family_sync_confirm_label)) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                singleLine = true,
                enabled = !busy,
            )
        }
        problem?.let { shown ->
            Row(
                Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive }.testTag("family_sync_problem"),
                horizontalArrangement = Arrangement.spacedBy(Space.s),
            ) {
                Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = colors.crit, modifier = Modifier.size(20.dp))
                Text(stringResource(shown.messageRes()), Modifier.weight(1f), style = HealthType.meta.scaled(), color = colors.crit)
            }
            if (shown == SetupProblem.FAMILY_EXISTS && settingUp) {
                TextAction(
                    stringResource(R.string.family_sync_switch_to_join),
                    onClick = {
                        problem = null
                        onSwitchMode(SetupMode.JOIN)
                    },
                    modifier = Modifier.fillMaxWidth().testTag("family_sync_switch_to_join"),
                )
            }
            if (shown == SetupProblem.NO_FAMILY && !settingUp) {
                TextAction(
                    stringResource(R.string.family_sync_switch_to_setup),
                    onClick = {
                        problem = null
                        onSwitchMode(SetupMode.SET_UP)
                    },
                    modifier = Modifier.fillMaxWidth().testTag("family_sync_switch_to_setup"),
                )
            }
        }
        if (busy) {
            val description = stringResource(R.string.family_sync_progress_description)
            LinearProgressIndicator(
                Modifier.fillMaxWidth().semantics { contentDescription = description }.testTag("family_sync_progress"),
                color = colors.acc,
                trackColor = colors.s2,
            )
            SettingsNote(stringResource(R.string.family_sync_progress_note))
        }
        PrimaryButton(
            text = stringResource(
                when {
                    busy -> R.string.family_sync_working
                    settingUp -> R.string.family_sync_submit_setup
                    else -> R.string.family_sync_submit_join
                },
            ),
            enabled = issue == null && !busy,
            disabledReason = if (busy) null else reason,
            modifier = Modifier.testTag("family_sync_submit"),
            onClick = {
                scope.launch {
                    busy = true
                    problem = null
                    try {
                        when (val outcome = FamilySyncSubmission.submit(backend, mode, passphrase, confirmation)) {
                            is FamilySyncSubmission.Outcome.Blocked -> Unit
                            is FamilySyncSubmission.Outcome.Problem -> problem = outcome.problem
                            is FamilySyncSubmission.Outcome.Done -> {
                                passphrase = ""
                                confirmation = ""
                                onDone()
                            }
                        }
                    } finally {
                        busy = false
                    }
                }
            },
        )
        TextAction(
            stringResource(R.string.family_sync_cancel),
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth().testTag("family_sync_cancel"),
            enabled = !busy,
        )
    }
}

@Composable
private fun LeaveSheet(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    FormSheet(title = stringResource(R.string.family_sync_leave_title), onDismiss = onDismiss) {
        MetaLines(
            listOf(
                stringResource(R.string.family_sync_leave_body_1),
                stringResource(R.string.family_sync_leave_body_2),
                stringResource(R.string.family_sync_leave_body_3),
            ),
        )
        DestructiveAction(
            stringResource(R.string.family_sync_leave),
            onClick = onConfirm,
            modifier = Modifier.fillMaxWidth().testTag("family_sync_leave_confirm"),
            icon = Icons.AutoMirrored.Outlined.Logout,
        )
        TextAction(
            stringResource(R.string.family_sync_cancel),
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth().testTag("family_sync_leave_cancel"),
        )
    }
}

@Composable
private fun ageText(age: SyncAge): String = when (age) {
    SyncAge.JustNow -> stringResource(R.string.family_sync_age_now)
    is SyncAge.Minutes -> pluralStringResource(R.plurals.family_sync_age_minutes, age.count, age.count)
    is SyncAge.Hours -> pluralStringResource(R.plurals.family_sync_age_hours, age.count, age.count)
    is SyncAge.Days -> pluralStringResource(R.plurals.family_sync_age_days, age.count, age.count)
}

@StringRes
private fun SetupProblem.messageRes(): Int = when (this) {
    SetupProblem.WRONG_PASSPHRASE -> R.string.family_sync_problem_wrong_passphrase
    SetupProblem.NO_FAMILY -> R.string.family_sync_problem_no_family
    SetupProblem.FAMILY_EXISTS -> R.string.family_sync_problem_family_exists
    SetupProblem.UPDATE_NEEDED -> R.string.family_sync_problem_update
    SetupProblem.NETWORK -> R.string.family_sync_problem_network
    SetupProblem.RECONNECT -> R.string.family_sync_problem_reconnect
    SetupProblem.UNREADABLE -> R.string.family_sync_problem_unreadable
    SetupProblem.CONFLICT -> R.string.family_sync_problem_conflict
    SetupProblem.OTHER -> R.string.family_sync_problem_other
}

private const val TICK_MS = 30_000L
