package com.familyhealth.app.ui

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.AutostartAdvice
import com.familyhealth.app.domain.logic.SetupChecklist
import com.familyhealth.app.domain.logic.SetupProgress
import com.familyhealth.app.domain.logic.SetupSignals
import com.familyhealth.app.domain.logic.SetupStep
import com.familyhealth.app.integration.extraction.ExtractionProviderStore
import com.familyhealth.app.ui.design.HealthCard
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.IconWell
import com.familyhealth.app.ui.design.ListRow
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.PrimaryButton
import com.familyhealth.app.ui.design.ProgressBar
import com.familyhealth.app.ui.design.RowDivider
import com.familyhealth.app.ui.design.SecondaryButton
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.StatusRole
import com.familyhealth.app.ui.design.TextAction
import com.familyhealth.app.ui.design.scaled

/**
 * Where the first-run checklist (DESIGN-V3 R-3) reads the device and remembers "Hide setup". An interface so
 * instrumented tests can inject statuses instead of depending on the emulator's permissions.
 */
internal interface SetupEnvironment {
    fun signals(personNames: List<String>): SetupSignals
    fun isHidden(): Boolean
    fun hide()

    /** `Build.MANUFACTURER`; injectable so tests can pretend to be another phone. Blank means no maker-specific advice. */
    val manufacturer: String get() = ""
}

internal class AndroidSetupEnvironment(private val context: Context) : SetupEnvironment {
    override val manufacturer: String get() = Build.MANUFACTURER.orEmpty()

    private val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun signals(personNames: List<String>) = SetupSignals(
        personNames = personNames,
        notificationsAllowed = notificationsAllowed(context),
        exactAlarmsAllowed = Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms(),
        batteryUnrestricted = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName),
        // Drive counts as set up once the family folder id is stored (HealthApplication.configureDrive).
        driveConfigured = context.getSharedPreferences("drive", Context.MODE_PRIVATE).getString("root_id", null) != null,
        // Same gate as MainActivity.requestExtraction: the chosen provider has a key (Gemini also needs the paid-billing attestation).
        aiConfigured = ExtractionProviderStore.isReady(context),
    )

    override fun isHidden(): Boolean = preferences.getBoolean(KEY_HIDDEN, false)

    override fun hide() {
        preferences.edit().putBoolean(KEY_HIDDEN, true).apply()
    }

    companion object {
        private const val PREFS = "setup_checklist"
        private const val KEY_HIDDEN = "hidden"
        const val KEY_NOTIFICATIONS_DENIED = "notifications_denied"

        fun notificationsAllowed(context: Context): Boolean {
            val permitted = Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            return permitted && NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }
}

@Composable
internal fun rememberAndroidSetupEnvironment(): SetupEnvironment {
    val context = LocalContext.current
    return remember(context) { AndroidSetupEnvironment(context) }
}

/**
 * The button handler for each step. Nothing here runs until the person taps a step's button, so no permission
 * is ever requested on its own. [onChecked] runs after a permission answer so the statuses refresh at once.
 */
@Composable
internal fun rememberSetupActions(openFamily: () -> Unit, openSettings: () -> Unit, onChecked: () -> Unit): (SetupStep) -> Unit {
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("setup_checklist", Context.MODE_PRIVATE) }
    val checked by rememberUpdatedState(onChecked)
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) preferences.edit().putBoolean(AndroidSetupEnvironment.KEY_NOTIFICATIONS_DENIED, true).apply()
        checked()
    }
    val family by rememberUpdatedState(openFamily)
    val settings by rememberUpdatedState(openSettings)
    return remember(context) {
        { step ->
            when (step) {
                SetupStep.FAMILY -> family()
                SetupStep.NOTIFICATIONS -> {
                    val askable = Build.VERSION.SDK_INT >= 33 &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
                        !preferences.getBoolean(AndroidSetupEnvironment.KEY_NOTIFICATIONS_DENIED, false)
                    // After one "no" Android stops showing the prompt, so the button opens the app's notification settings instead.
                    if (askable) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else context.launchSafely(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                }
                SetupStep.EXACT_ALARMS ->
                    if (Build.VERSION.SDK_INT >= 31) context.launchSafely(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}")))
                SetupStep.BATTERY ->
                    context.launchSafely(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                SetupStep.DRIVE, SetupStep.AI -> settings()
            }
        }
    }
}

private fun Context.launchSafely(intent: Intent) {
    runCatching { startActivity(intent) }
        .onFailure { runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) } }
}

private val SetupStep.tag: String get() = name.lowercase()

/** The setup card at the top of Today: progress, one row per step with a live status and its action, and "Hide setup". */
@Composable
internal fun SetupChecklistCard(
    progress: SetupProgress,
    onStep: (SetupStep) -> Unit,
    onHide: () -> Unit,
    modifier: Modifier = Modifier,
    autostart: AutostartAdvice? = null,
) {
    val tokens = LocalHealthColors.current
    HealthCard(modifier.testTag("setup_checklist")) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.setup_title).uppercase(), style = HealthType.label.scaled(), color = tokens.t3)
            Spacer(Modifier.weight(1f))
            Text(
                stringResource(R.string.setup_progress, progress.doneCount, progress.total),
                Modifier.testTag("setup_progress_text"), style = HealthType.meta.scaled(), color = tokens.t2,
            )
        }
        ProgressBar(
            progress.doneCount.toFloat() / progress.total,
            stringResource(R.string.setup_progress_description, progress.doneCount, progress.total),
            Modifier.testTag("setup_progress"),
        )
        Column {
            SetupStep.entries.forEachIndexed { index, step ->
                if (index > 0) RowDivider()
                SetupRow(step, progress, filled = step == progress.nextStep && step.required, onStep, autostart.takeIf { step == SetupStep.BATTERY })
            }
        }
        TextAction(stringResource(R.string.setup_hide), onHide, Modifier.testTag("setup_hide"))
    }
}

@Composable
private fun SetupRow(step: SetupStep, progress: SetupProgress, filled: Boolean, onStep: (SetupStep) -> Unit, autostart: AutostartAdvice? = null) {
    val done = progress.isDone(step)
    val (title, hint, action) = when (step) {
        SetupStep.FAMILY -> Triple(R.string.setup_family_title, R.string.setup_family_hint, R.string.setup_action_add)
        SetupStep.NOTIFICATIONS -> Triple(R.string.setup_notifications_title, R.string.setup_notifications_hint, R.string.setup_action_allow)
        SetupStep.EXACT_ALARMS -> Triple(R.string.setup_exact_title, R.string.setup_exact_hint, R.string.setup_action_allow)
        SetupStep.BATTERY -> Triple(R.string.setup_battery_title, R.string.setup_battery_hint, R.string.setup_action_open)
        SetupStep.DRIVE -> Triple(R.string.setup_drive_title, R.string.setup_drive_hint, R.string.setup_action_set_up)
        SetupStep.AI -> Triple(R.string.setup_ai_title, R.string.setup_ai_hint, R.string.setup_action_set_up)
    }
    val status = stringResource(if (done) R.string.setup_step_done else R.string.setup_step_open)
    ListRow(
        title = stringResource(title),
        // Once the family is added, the row names them instead of repeating the instruction.
        meta = if (step == SetupStep.FAMILY && done) SetupChecklist.familySummary(progress.familyNames) else stringResource(hint),
        // Text only, no done state: where a maker's own autostart switch lives (spec 6.18 R2).
        metaLines = listOfNotNull(autostart?.let { stringResource(R.string.setup_autostart_advice, it.maker, it.path) }),
        leading = { IconWell(if (done) Icons.Outlined.Check else Icons.Outlined.RadioButtonUnchecked, role = StatusRole.Ok.takeIf { done }) },
        trailing = if (done) null else {
            {
                val text = stringResource(action)
                // The label's own width with a 104 dp floor: a fixed width wraps "Set up" at large font scales, and a
                // bare minimum lets PrimaryButton's full-width button take the whole row.
                val buttonModifier = Modifier.widthIn(min = 104.dp).width(IntrinsicSize.Max).testTag("setup_action_${step.tag}")
                if (filled) PrimaryButton(text, { onStep(step) }, buttonModifier) else SecondaryButton(text, { onStep(step) }, buttonModifier)
            }
        },
        modifier = Modifier.testTag("setup_step_${step.tag}").semantics(mergeDescendants = false) { stateDescription = status },
    )
}
