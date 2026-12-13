package com.familyhealth.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Biotech
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.familyhealth.app.R
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.ui.design.HealthCard
import com.familyhealth.app.ui.design.HealthTopBar
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.IconWell
import com.familyhealth.app.ui.design.ListRow
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.MetaLines
import com.familyhealth.app.ui.design.RowDivider
import com.familyhealth.app.ui.design.SecondaryButton
import com.familyhealth.app.ui.design.SectionHeader
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.StatusRole
import com.familyhealth.app.ui.design.scaled

/**
 * What the host (MainActivity) supplies to Settings: one slot per section, so the screen owns the layout and the host owns
 * the integrations (Drive, Gemini, export, app lock). A null slot shows "not available" under its header, so every section
 * header is always present. [previewActive] is the sample preview: only [sample] is offered then, so a preview can never
 * reach the real key, backup or delete controls.
 */
class SettingsSlots(
    val ai: (@Composable () -> Unit)? = null,
    val backup: (@Composable () -> Unit)? = null,
    val reminders: (@Composable () -> Unit)? = null,
    val privacy: (@Composable () -> Unit)? = null,
    val display: (@Composable () -> Unit)? = null,
    val das28: (@Composable () -> Unit)? = null,
    val sample: (@Composable () -> Unit)? = null,
    val danger: (@Composable () -> Unit)? = null,
    val previewActive: Boolean = false,
)

/**
 * Settings (DESIGN-V3 section 4), opened from the top-bar gear. Eight kit sections in a fixed order: AI document reading,
 * Backup and Drive, Reminders, Privacy, Display, Records, Sample preview, Danger zone. It is one non-lazy scrolling column so
 * every section exists for tests and TalkBack even below the fold.
 */
@Composable
internal fun SettingsScreen(
    state: HealthState,
    onBack: () -> Unit,
    slots: SettingsSlots?,
    onOpenLabAliases: () -> Unit,
) {
    val host = slots ?: SettingsSlots()
    val unavailable = stringResource(if (host.previewActive) R.string.settings_unavailable_preview else R.string.settings_unavailable)
    var showHouseholdHistory by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().testTag("settings_screen")) {
        HealthTopBar(
            title = stringResource(R.string.settings_title),
            onBack = onBack,
            marker = state.demoLabel.takeIf { state.isDemoDataVisible },
        )
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = Space.l, end = Space.l, bottom = Space.xxxl)) {
            MetaLines(listOf(stringResource(R.string.settings_intro)))

            SectionHeader(stringResource(R.string.settings_section_ai), Modifier.testTag("settings_section_ai"))
            SettingsFormCard(host.ai, unavailable)

            SectionHeader(stringResource(R.string.settings_section_backup), Modifier.testTag("settings_section_backup"))
            SettingsFormCard(host.backup, unavailable)

            SectionHeader(stringResource(R.string.settings_section_reminders), Modifier.testTag("settings_section_reminders"))
            SettingsRowCard(host.reminders, unavailable)

            SectionHeader(stringResource(R.string.settings_section_privacy), Modifier.testTag("settings_section_privacy"))
            SettingsRowCard(host.privacy, unavailable)

            SectionHeader(stringResource(R.string.settings_section_display), Modifier.testTag("settings_section_display"))
            SettingsRowCard(host.display, unavailable)

            SectionHeader(stringResource(R.string.settings_section_records), Modifier.testTag("settings_section_records"))
            SettingsRowCard(null, unavailable) {
                ListRow(
                    title = stringResource(R.string.settings_lab_aliases),
                    meta = stringResource(R.string.settings_lab_aliases_meta),
                    leading = { IconWell(Icons.Outlined.Biotech) },
                    onClick = onOpenLabAliases,
                    modifier = Modifier.testTag("settings_lab_aliases"),
                )
                RowDivider()
                ListRow(
                    title = stringResource(R.string.settings_change_history),
                    meta = stringResource(R.string.settings_change_history_meta),
                    leading = { IconWell(Icons.Outlined.History) },
                    onClick = { showHouseholdHistory = true },
                    modifier = Modifier.testTag("settings_change_history"),
                )
                RowDivider()
                val das28 = host.das28
                if (das28 != null) das28() else SettingsBlock { SettingsNote(unavailable) }
            }

            SectionHeader(stringResource(R.string.settings_section_sample), Modifier.testTag("settings_section_sample"))
            SettingsFormCard(host.sample, unavailable)

            SectionHeader(stringResource(R.string.settings_section_danger), Modifier.testTag("settings_section_danger"))
            SettingsFormCard(host.danger, unavailable, emphasis = StatusRole.Critical)
        }
    }
    if (showHouseholdHistory) {
        AuditHistoryHouseholdSheet(state.auditEntries) { showHouseholdHistory = false }
    }
}

/** A section of fields, buttons and notes stacked with the card's 12 dp rhythm. */
@Composable
private fun SettingsFormCard(slot: (@Composable () -> Unit)?, unavailable: String, emphasis: StatusRole? = null) =
    HealthCard(emphasis = emphasis) { if (slot != null) slot() else SettingsNote(unavailable) }

/** A section of list rows (switches and navigation rows) separated by dividers. */
@Composable
private fun SettingsRowCard(
    slot: (@Composable () -> Unit)?,
    unavailable: String,
    content: (@Composable () -> Unit)? = null,
) = HealthCard(contentPadding = PaddingValues(horizontal = Space.l, vertical = Space.xs)) {
    Column {
        when {
            content != null -> content()
            slot != null -> slot()
            else -> SettingsBlock { SettingsNote(unavailable) }
        }
    }
}

// ---------- Shared building blocks for the platform settings sections ----------

/** Padded group of controls inside a row card (buttons and notes between divider-separated rows). */
@Composable
internal fun SettingsBlock(modifier: Modifier = Modifier, content: @Composable () -> Unit) = Column(
    modifier.fillMaxWidth().padding(vertical = Space.m),
    verticalArrangement = Arrangement.spacedBy(Space.m),
) { content() }

/** A short heading for a group inside a section (for example "Google Drive" above the Drive buttons). */
@Composable
internal fun SettingsGroupTitle(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = HealthType.rowTitle.scaled(), color = LocalHealthColors.current.t1)

/** One explanatory or status sentence; wraps vertically (VIS-12). */
@Composable
internal fun SettingsNote(text: String, modifier: Modifier = Modifier) = MetaLines(listOf(text), modifier)

/** A tick box with a sentence that wraps beside it; the whole row is the touch target. */
@Composable
internal fun SettingsCheckRow(
    text: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) = Row(
    modifier.fillMaxWidth().toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onCheckedChange),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(Space.s),
) {
    Checkbox(checked, onCheckedChange = null, enabled = enabled)
    Text(text, Modifier.weight(1f), style = HealthType.meta.scaled(), color = LocalHealthColors.current.t2)
}

/**
 * A list row with a switch. The tag [modifier] sits on the whole toggleable row (not only the thumb), so a test or TalkBack
 * sees one node with the title, its facts and the on/off state together.
 */
@Composable
internal fun SettingsSwitchRow(
    title: String,
    metaLines: List<String>,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) = ListRow(
    title = title,
    metaLines = metaLines,
    trailing = { Switch(checked, onCheckedChange = null, enabled = enabled) },
    modifier = modifier.toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange),
)

/** The Sample preview section. Entering or leaving only swaps the activity's repository; nothing is written to the vault. */
@Composable
fun SamplePreviewSettings(active: Boolean, onEnter: () -> Unit, onExit: () -> Unit) = Column(
    verticalArrangement = Arrangement.spacedBy(Space.m),
) {
    SettingsNote(stringResource(if (active) R.string.settings_sample_active else R.string.settings_sample_intro))
    if (active) {
        SecondaryButton(stringResource(R.string.settings_sample_exit), onExit, Modifier.fillMaxWidth().testTag("settings_sample_exit"))
    } else {
        SecondaryButton(stringResource(R.string.settings_sample_enter), onEnter, Modifier.fillMaxWidth().testTag("settings_sample_enter"))
    }
}
