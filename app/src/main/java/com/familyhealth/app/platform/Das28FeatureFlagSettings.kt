package com.familyhealth.app.platform

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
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
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.ui.SettingsCheckRow
import com.familyhealth.app.ui.SettingsSwitchRow
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.TextAction
import com.familyhealth.app.ui.design.scaled
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Records: the optional DAS28 switch. Turning it on asks for one confirmation (a single tick box, so it stays a small
 * dialog rather than a sheet); turning it off is immediate.
 */
@Composable
fun Das28FeatureFlagSettings(
    enabled: Boolean,
    repository: HealthRepository,
    scope: CoroutineScope,
    onStatus: (String) -> Unit = {},
) {
    val context = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    var confirmOpen by remember { mutableStateOf(false) }
    var confirmed by remember { mutableStateOf(false) }
    SettingsSwitchRow(
        title = stringResource(R.string.settings_das28_title),
        metaLines = listOf(
            stringResource(if (enabled) R.string.settings_das28_on else R.string.settings_das28_off),
            stringResource(R.string.settings_das28_note),
        ),
        checked = enabled,
        onCheckedChange = { value ->
            if (busy) return@SettingsSwitchRow
            if (value) {
                confirmed = false
                confirmOpen = true
            } else {
                busy = true
                scope.launch {
                    try {
                        repository.setDas28FeatureEnabled(false)
                        onStatus(context.getString(R.string.settings_das28_disabled_status))
                    } catch (error: Exception) {
                        onStatus(error.message ?: context.getString(R.string.settings_das28_failed_disable))
                    } finally {
                        busy = false
                    }
                }
            }
        },
        modifier = Modifier.testTag("settings_das28_enabled"),
    )
    if (confirmOpen) {
        AlertDialog(
            onDismissRequest = { if (!busy) confirmOpen = false },
            title = { Text(stringResource(R.string.settings_das28_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                    Text(stringResource(R.string.settings_das28_dialog_body), style = HealthType.body.scaled(), color = LocalHealthColors.current.t2)
                    SettingsCheckRow(
                        stringResource(R.string.settings_das28_confirm_label),
                        confirmed,
                        { confirmed = it },
                        Modifier.testTag("settings_das28_confirm"),
                    )
                }
            },
            confirmButton = {
                TextAction(
                    stringResource(R.string.settings_das28_enable),
                    onClick = {
                        if (busy || !confirmed) return@TextAction
                        busy = true
                        scope.launch {
                            try {
                                repository.setDas28FeatureEnabled(true, practiceFormulasConfirmed = true)
                                onStatus(context.getString(R.string.settings_das28_enabled_status))
                                confirmOpen = false
                            } catch (error: Exception) {
                                onStatus(error.message ?: context.getString(R.string.settings_das28_failed_enable))
                            } finally {
                                busy = false
                            }
                        }
                    },
                    enabled = confirmed && !busy,
                    modifier = Modifier.testTag("settings_das28_enable"),
                )
            },
            dismissButton = {
                TextAction(stringResource(R.string.settings_das28_cancel), onClick = { if (!busy) confirmOpen = false })
            },
        )
    }
}
