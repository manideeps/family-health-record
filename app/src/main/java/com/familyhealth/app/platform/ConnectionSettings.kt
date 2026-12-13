package com.familyhealth.app.platform

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.familyhealth.app.R
import com.familyhealth.app.integration.claude.ClaudeApiClient
import com.familyhealth.app.integration.claude.ClaudeKeyMessages
import com.familyhealth.app.integration.claude.ClaudeKeyVerifier
import com.familyhealth.app.integration.claude.ClaudeModels
import com.familyhealth.app.integration.claude.ClaudeSettings
import com.familyhealth.app.integration.extraction.ExtractionProvider
import com.familyhealth.app.integration.extraction.ExtractionProviderStore
import com.familyhealth.app.integration.gemini.GeminiApiClient
import com.familyhealth.app.integration.gemini.GeminiCostEstimator
import com.familyhealth.app.integration.gemini.GeminiKeyMessages
import com.familyhealth.app.integration.gemini.GeminiKeyVerifier
import com.familyhealth.app.integration.gemini.GeminiModelConfiguration
import com.familyhealth.app.integration.gemini.GeminiSettings
import com.familyhealth.app.ui.ChoiceChip
import com.familyhealth.app.ui.SettingsBlock
import com.familyhealth.app.ui.SettingsCheckRow
import com.familyhealth.app.ui.SettingsGroupTitle
import com.familyhealth.app.ui.SettingsNote
import com.familyhealth.app.ui.SettingsSwitchRow
import com.familyhealth.app.ui.design.BadgeRow
import com.familyhealth.app.ui.design.DestructiveAction
import com.familyhealth.app.ui.design.PrimaryButton
import com.familyhealth.app.ui.design.RowDivider
import com.familyhealth.app.ui.design.SecondaryButton
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.StatusBadge
import com.familyhealth.app.ui.design.StatusRole
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * AI document reading: which provider reads documents (Claude by default, or Gemini), and that provider's key, models and
 * second opinion. Choosing a provider saves it at once; each provider keeps its own key and settings.
 */
@Composable
fun AiSettingsSection(monthToDateCostMicros: Long = 0L) {
    val context = LocalContext.current
    val store = remember { ExtractionProviderStore(context) }
    var provider by remember { mutableStateOf(store.provider()) }
    Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
        BadgeRow {
            ChoiceChip(
                stringResource(R.string.settings_ai_provider_claude),
                provider == ExtractionProvider.CLAUDE,
                { provider = ExtractionProvider.CLAUDE; store.setProvider(ExtractionProvider.CLAUDE) },
                Modifier.testTag("settings_ai_provider_claude"),
            )
            ChoiceChip(
                stringResource(R.string.settings_ai_provider_gemini),
                provider == ExtractionProvider.GEMINI,
                { provider = ExtractionProvider.GEMINI; store.setProvider(ExtractionProvider.GEMINI) },
                Modifier.testTag("settings_ai_provider_gemini"),
            )
        }
        when (provider) {
            ExtractionProvider.CLAUDE -> ClaudeSettingsPane(monthToDateCostMicros)
            ExtractionProvider.GEMINI -> GeminiSettingsPane(monthToDateCostMicros)
        }
    }
}

/**
 * The Claude key, the models and the second opinion. There is no paid-tier attestation: Anthropic does not use API data
 * for training by default.
 *
 * Secret handling: the API key lives only in this composable's plain `remember` state (never `rememberSaveable`, so it
 * is not written to saved instance state), is masked by [PasswordVisualTransformation], is never logged, and is stored
 * through [ClaudeSettings] (the keystore-backed store).
 */
@Composable
private fun ClaudeSettingsPane(monthToDateCostMicros: Long) {
    val context = LocalContext.current
    val settings = remember { ClaudeSettings(context) }
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf("") }
    var secondOpinion by remember { mutableStateOf(settings.secondOpinionEnabled()) }
    var printed by remember { mutableStateOf(settings.modelConfiguration().printedModel) }
    var handwritten by remember { mutableStateOf(settings.modelConfiguration().handwrittenModel) }
    var configured by remember { mutableStateOf(settings.apiKey()?.also { it.fill('\u0000') } != null) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val reason = if (key.isBlank() && !configured) stringResource(R.string.settings_ai_reason_key) else null
    Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
        if (configured) StatusBadge(StatusRole.Ok, stringResource(R.string.settings_ai_badge_saved))
        else StatusBadge(StatusRole.Info, stringResource(R.string.settings_ai_badge_none))
        SettingsNote(stringResource(R.string.settings_claude_intro))
        SettingsNote(stringResource(R.string.settings_claude_privacy))
        OutlinedTextField(
            key, { key = it },
            Modifier.fillMaxWidth().testTag("settings_claude_key"),
            label = { Text(stringResource(if (configured) R.string.settings_ai_key_label_replace else R.string.settings_claude_key_label_new)) },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            singleLine = true,
        )
        OutlinedTextField(
            printed, { printed = it }, Modifier.fillMaxWidth().testTag("settings_claude_printed_model"),
            label = { Text(stringResource(R.string.settings_ai_printed_model)) }, singleLine = true,
        )
        OutlinedTextField(
            handwritten, { handwritten = it }, Modifier.fillMaxWidth().testTag("settings_claude_handwritten_model"),
            label = { Text(stringResource(R.string.settings_ai_handwritten_model)) }, singleLine = true,
        )
        SettingsCheckRow(
            stringResource(R.string.settings_ai_second_opinion), secondOpinion,
            { secondOpinion = it; settings.setSecondOpinionEnabled(it) },
            Modifier.testTag("settings_claude_second_opinion"),
        )
        if (monthToDateCostMicros > 0L) {
            SettingsNote(stringResource(R.string.settings_ai_spend, GeminiCostEstimator.formatUsd(monthToDateCostMicros)))
        }
        PrimaryButton(
            text = stringResource(if (busy) R.string.settings_ai_checking_button else R.string.settings_ai_verify),
            enabled = !busy && reason == null,
            disabledReason = reason,
            modifier = Modifier.testTag("settings_claude_verify"),
            onClick = {
                scope.launch {
                    busy = true
                    var candidate: CharArray? = null
                    try {
                        val printedId = printed.trim()
                        val handwrittenId = handwritten.trim()
                        if (!ClaudeModels.isAllowedModelId(printedId) || !ClaudeModels.isAllowedModelId(handwrittenId)) {
                            status = context.getString(R.string.settings_claude_status_bad_model)
                            return@launch
                        }
                        status = context.getString(R.string.settings_claude_status_checking)
                        val resolved = if (key.isNotBlank()) key.trim().toCharArray()
                        else settings.apiKey() ?: error(context.getString(R.string.settings_ai_status_enter_key))
                        candidate = resolved
                        ClaudeKeyVerifier(ClaudeApiClient()).verify(resolved.copyOf())
                        if (key.isNotBlank()) settings.saveApiKey(resolved)
                        settings.saveModels(printedId, handwrittenId)
                        configured = true
                        key = ""
                        status = context.getString(R.string.settings_claude_status_verified)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        val hint = if (key.isNotBlank() && !ClaudeKeyMessages.looksLikeAnthropicKey(key)) {
                            " " + context.getString(R.string.settings_claude_key_hint)
                        } else ""
                        status = ClaudeKeyMessages.describe(error) + hint
                    } finally {
                        candidate?.fill('\u0000')
                        busy = false
                    }
                }
            },
        )
        if (configured) DestructiveAction(
            stringResource(R.string.settings_ai_remove),
            onClick = {
                settings.clearApiKey()
                configured = false
                status = context.getString(R.string.settings_ai_status_removed)
            },
            icon = Icons.Outlined.Delete,
            modifier = Modifier.testTag("settings_claude_remove"),
        )
        if (status.isNotBlank()) SettingsNote(status)
    }
}

/**
 * The Gemini key, the paid-billing attestation, the models and the second opinion.
 *
 * Secret handling: the API key lives only in this composable's plain `remember` state (never `rememberSaveable`, so it
 * is not written to saved instance state), is masked by [PasswordVisualTransformation], is never logged, and is stored
 * through [GeminiSettings] (the keystore-backed store), which this screen does not change.
 */
@Composable
private fun GeminiSettingsPane(monthToDateCostMicros: Long) {
    val context = LocalContext.current
    val settings = remember { GeminiSettings(context) }
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf("") }
    var paid by remember { mutableStateOf(settings.hasPaidTierAttestation()) }
    var secondOpinion by remember { mutableStateOf(settings.secondOpinionEnabled()) }
    var printed by remember { mutableStateOf(settings.modelConfiguration().printedModel) }
    var handwritten by remember { mutableStateOf(settings.modelConfiguration().handwrittenModel) }
    var configured by remember { mutableStateOf(settings.apiKey()?.also { it.fill('\u0000') } != null) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val reason = when {
        !paid -> stringResource(R.string.settings_ai_reason_paid)
        key.isBlank() && !configured -> stringResource(R.string.settings_ai_reason_key)
        else -> null
    }
    Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
        if (configured) StatusBadge(StatusRole.Ok, stringResource(R.string.settings_ai_badge_saved))
        else StatusBadge(StatusRole.Info, stringResource(R.string.settings_ai_badge_none))
        SettingsNote(stringResource(if (configured) R.string.settings_ai_intro_saved else R.string.settings_ai_intro_none))
        OutlinedTextField(
            key, { key = it },
            Modifier.fillMaxWidth().testTag("settings_gemini_key"),
            label = { Text(stringResource(if (configured) R.string.settings_ai_key_label_replace else R.string.settings_ai_key_label_new)) },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            singleLine = true,
        )
        SettingsCheckRow(stringResource(R.string.settings_ai_paid), paid, { paid = it }, Modifier.testTag("settings_gemini_paid"))
        OutlinedTextField(
            printed, { printed = it }, Modifier.fillMaxWidth().testTag("settings_gemini_printed_model"),
            label = { Text(stringResource(R.string.settings_ai_printed_model)) }, singleLine = true,
        )
        OutlinedTextField(
            handwritten, { handwritten = it }, Modifier.fillMaxWidth().testTag("settings_gemini_handwritten_model"),
            label = { Text(stringResource(R.string.settings_ai_handwritten_model)) }, singleLine = true,
        )
        SettingsCheckRow(
            stringResource(R.string.settings_ai_second_opinion), secondOpinion,
            { secondOpinion = it; settings.setSecondOpinionEnabled(it) },
            Modifier.testTag("settings_gemini_second_opinion"),
        )
        if (monthToDateCostMicros > 0L) {
            SettingsNote(stringResource(R.string.settings_ai_spend, GeminiCostEstimator.formatUsd(monthToDateCostMicros)))
        }
        PrimaryButton(
            text = stringResource(if (busy) R.string.settings_ai_checking_button else R.string.settings_ai_verify),
            enabled = !busy && reason == null,
            disabledReason = reason,
            modifier = Modifier.testTag("settings_gemini_verify"),
            onClick = {
                scope.launch {
                    busy = true
                    status = context.getString(R.string.settings_ai_status_checking)
                    try {
                        val config = GeminiModelConfiguration(printed.trim(), handwritten.trim())
                        val candidate = if (key.isNotBlank()) key.trim().toCharArray()
                        else settings.apiKey() ?: error(context.getString(R.string.settings_ai_status_enter_key))
                        GeminiKeyVerifier(GeminiApiClient()).verify(candidate.copyOf(), config.printedModel)
                        if (key.isNotBlank()) settings.saveApiKey(candidate) else candidate.fill('\u0000')
                        settings.saveModelConfiguration(config)
                        settings.setPaidTierAttestation(paid)
                        configured = true
                        key = ""
                        status = context.getString(R.string.settings_ai_status_verified)
                    } catch (error: Exception) {
                        status = GeminiKeyMessages.describe(error, printed.trim(), key)
                    } finally { busy = false }
                }
            },
        )
        if (configured) DestructiveAction(
            stringResource(R.string.settings_ai_remove),
            onClick = {
                settings.clearApiKey(); settings.setPaidTierAttestation(false)
                configured = false; paid = false
                status = context.getString(R.string.settings_ai_status_removed)
            },
            icon = Icons.Outlined.Delete,
            modifier = Modifier.testTag("settings_gemini_remove"),
        )
        if (status.isNotBlank()) SettingsNote(status)
    }
}

/** Google Drive: connection state, connecting, and uploading documents that are still waiting on this phone. */
@Composable
fun DriveSettings(
    onConnectDrive: () -> Unit,
    driveStatus: String,
    onUploadPending: () -> Unit,
) {
    val context = LocalContext.current
    // The Drive folder id is written when connecting finishes, which is also when the host changes [driveStatus].
    val driveConnected = remember(driveStatus) {
        context.getSharedPreferences("drive", Context.MODE_PRIVATE).getString("root_id", null) != null
    }
    Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
        SettingsGroupTitle(stringResource(R.string.settings_drive_title))
        if (driveConnected) StatusBadge(StatusRole.Ok, stringResource(R.string.settings_drive_connected))
        else StatusBadge(StatusRole.Info, stringResource(R.string.settings_drive_not_connected))
        SettingsNote(driveStatus)
        SecondaryButton(stringResource(R.string.settings_drive_connect), onConnectDrive, Modifier.fillMaxWidth().testTag("settings_drive_connect"))
        SecondaryButton(stringResource(R.string.settings_drive_upload), onUploadPending, Modifier.fillMaxWidth().testTag("settings_drive_upload"))
        SettingsNote(stringResource(R.string.settings_drive_note))
    }
}

/** Reminders: the notification permission and the exact-alarm permission (per-person choices follow in the same card). */
@Composable
fun ReminderPermissionSettings() {
    val context = LocalContext.current
    var status by remember { mutableStateOf("") }
    val granted = stringResource(R.string.settings_reminders_notifications_on)
    val denied = stringResource(R.string.settings_reminders_notifications_off)
    val alreadyExact = stringResource(R.string.settings_reminders_exact_already)
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        status = if (ok) granted else denied
    }
    SettingsBlock {
        SettingsNote(stringResource(R.string.settings_reminders_intro))
        SecondaryButton(
            stringResource(R.string.settings_reminders_notifications),
            onClick = {
                if (Build.VERSION.SDK_INT >= 33) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                else context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
            },
            modifier = Modifier.fillMaxWidth().testTag("settings_notifications"),
        )
        if (Build.VERSION.SDK_INT >= 31) SecondaryButton(
            stringResource(R.string.settings_reminders_exact),
            onClick = {
                val manager = context.getSystemService(AlarmManager::class.java)
                if (!manager.canScheduleExactAlarms()) context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}")))
                else status = alreadyExact
            },
            modifier = Modifier.fillMaxWidth().testTag("settings_exact_alarms"),
        )
        if (status.isNotBlank()) SettingsNote(status)
    }
}

/** Privacy: app lock and the data export. */
@Composable
fun PrivacySettings(
    onExport: () -> Unit,
    onExportToDrive: () -> Unit,
    onLockChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    var locked by remember { mutableStateOf(context.getSharedPreferences("security", Context.MODE_PRIVATE).getBoolean("app_lock", false)) }
    Column {
        SettingsSwitchRow(
            stringResource(R.string.settings_lock_title),
            listOf(stringResource(R.string.settings_lock_meta)),
            locked,
            { value -> locked = value; onLockChange(value) },
            Modifier.testTag("settings_app_lock"),
        )
        RowDivider()
        SettingsBlock {
            SecondaryButton(stringResource(R.string.settings_export), onExport, Modifier.fillMaxWidth().testTag("settings_export"))
            SecondaryButton(stringResource(R.string.settings_export_drive), onExportToDrive, Modifier.fillMaxWidth().testTag("settings_export_drive"))
            SettingsNote(stringResource(R.string.settings_export_note))
            SettingsNote(stringResource(R.string.settings_privacy_note))
        }
    }
}
