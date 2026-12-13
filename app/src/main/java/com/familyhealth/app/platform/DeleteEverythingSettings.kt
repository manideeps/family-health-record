package com.familyhealth.app.platform

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.DeleteEverythingRules
import com.familyhealth.app.domain.repository.DeleteEverythingOptions
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.ui.SettingsCheckRow
import com.familyhealth.app.ui.SettingsNote
import com.familyhealth.app.ui.design.DestructiveAction
import com.familyhealth.app.ui.design.FormSheet
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.TextAction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Danger zone: erase every record on this phone. The action is a [FormSheet] (it has three fields) and stays disabled until
 * [DeleteEverythingRules.isValidInput] accepts the exact typed phrase and the acknowledgement; the repository is only called
 * from the confirm button, which re-checks the same rules. The sheet's inputs are plain `remember` state on purpose: after
 * rotation or process death the sheet closes and the confirmation starts over, so a half-finished delete never comes back
 * pre-armed.
 */
@Composable
fun DeleteEverythingSettings(
    repository: HealthRepository,
    scope: CoroutineScope,
    onStatus: (String) -> Unit,
) {
    val context = LocalContext.current
    val driveConnected = remember {
        context.getSharedPreferences("drive", Context.MODE_PRIVATE).getString("root_id", null) != null
    }
    var showSheet by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
        SettingsNote(DeleteEverythingRules.warningCopy)
        DestructiveAction(
            stringResource(R.string.settings_delete_open),
            onClick = { showSheet = true },
            icon = Icons.Outlined.DeleteForever,
            enabled = !busy,
            modifier = Modifier.testTag("delete_everything_open"),
        )
    }

    if (showSheet) {
        DeleteEverythingSheet(
            driveConnected = driveConnected,
            busy = busy,
            onDismiss = { if (!busy) showSheet = false },
            onConfirm = { request ->
                scope.launch {
                    busy = true
                    try {
                        repository.deleteEverything(
                            DeleteEverythingOptions(
                                typedPhrase = request.typedPhrase,
                                acknowledged = request.acknowledged,
                                wipeDrive = request.wipeDrive,
                            ),
                        )
                        showSheet = false
                        restartApp(context)
                    } catch (failure: Throwable) {
                        onStatus(failure.message ?: context.getString(R.string.settings_delete_failed))
                        busy = false
                    }
                }
            },
        )
    }
}

@Composable
private fun DeleteEverythingSheet(
    driveConnected: Boolean,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (DeleteEverythingRules.Request) -> Unit,
) {
    var typedPhrase by remember { mutableStateOf("") }
    var acknowledged by remember { mutableStateOf(false) }
    var wipeDrive by remember { mutableStateOf(false) }
    val request = DeleteEverythingRules.Request(typedPhrase, acknowledged, wipeDrive)
    val valid = DeleteEverythingRules.isValidInput(request, driveConnected)
    // VIS-05: a disabled action says why, in words next to it. The wording is the rules' own validation message.
    val reason = if (valid) null else runCatching { DeleteEverythingRules.validate(request, driveConnected) }.exceptionOrNull()?.message

    FormSheet(stringResource(R.string.settings_delete_sheet_title), onDismiss, dismissible = !busy) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.m)) {
            SettingsNote(stringResource(R.string.settings_delete_type, DeleteEverythingRules.FAMILY_CONFIRMATION_PHRASE))
            OutlinedTextField(
                typedPhrase,
                { typedPhrase = it },
                Modifier.fillMaxWidth().testTag("delete_everything_phrase"),
                label = { Text(stringResource(R.string.settings_delete_phrase_label)) },
                singleLine = true,
                enabled = !busy,
            )
            SettingsCheckRow(
                stringResource(R.string.settings_delete_acknowledge), acknowledged, { acknowledged = it },
                Modifier.testTag("delete_everything_acknowledge"), enabled = !busy,
            )
            if (driveConnected) SettingsCheckRow(
                stringResource(R.string.settings_delete_drive), wipeDrive, { wipeDrive = it },
                Modifier.testTag("delete_everything_wipe_drive"), enabled = !busy,
            )
            if (reason != null) SettingsNote(reason, Modifier.testTag("delete_everything_reason"))
            DestructiveAction(
                stringResource(if (busy) R.string.settings_delete_busy else R.string.settings_delete_confirm),
                onClick = { if (valid && !busy) onConfirm(request) },
                icon = Icons.Outlined.DeleteForever,
                enabled = valid && !busy,
                modifier = Modifier.testTag("delete_everything_confirm"),
            )
            TextAction(stringResource(R.string.settings_delete_cancel), onDismiss, enabled = !busy)
        }
    }
}

private fun restartApp(context: Context) {
    val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
    launch?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    context.startActivity(launch)
    Runtime.getRuntime().exit(0)
}
