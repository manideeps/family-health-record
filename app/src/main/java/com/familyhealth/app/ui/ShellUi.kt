package com.familyhealth.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Done
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.familyhealth.app.R
import com.familyhealth.app.domain.model.CaptureMode
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.Person
import com.familyhealth.app.ui.design.FormSheet
import com.familyhealth.app.ui.design.HealthTopBar
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.ListRow
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.PersonAvatar
import com.familyhealth.app.ui.design.PersonColors
import com.familyhealth.app.ui.design.PersonSwitcher
import com.familyhealth.app.ui.design.RowDivider
import com.familyhealth.app.ui.design.TextAction
import com.familyhealth.app.ui.design.TopBarAction
import com.familyhealth.app.ui.design.scaled

/**
 * The top bar shown on every tab screen (DESIGN-V3 §4): the global person switcher on the left, then
 * Capture and Settings. [marker] is the app-level sample-preview marker.
 */
@Composable
internal fun AppTopBar(
    state: HealthState,
    onSwitchPerson: () -> Unit,
    onCapture: () -> Unit,
    onSettings: () -> Unit,
) {
    val colors = PersonColors.forPeople(state.people)
    val selected = state.selectedPerson
    val everyone = stringResource(R.string.shell_everyone)
    val avatars: List<Pair<String, Color>> = if (selected != null) {
        listOf(selected.name to (colors[selected.id] ?: LocalHealthColors.current.acc))
    } else state.people.map { it.name to (colors[it.id] ?: LocalHealthColors.current.acc) }
    HealthTopBar(
        modifier = Modifier.statusBarsPadding(),
        leading = {
            PersonSwitcher(selected?.name ?: everyone, avatars, onSwitchPerson, Modifier.testTag("person_switcher"))
        },
        marker = state.demoLabel.takeIf { state.isDemoDataVisible },
        actions = {
            TopBarAction(Icons.Outlined.CameraAlt, stringResource(R.string.shell_capture), onCapture, Modifier.testTag("capture_action"))
            TopBarAction(Icons.Outlined.Settings, stringResource(R.string.shell_settings), onSettings, Modifier.testTag("settings_action"))
        },
    )
}

/** Picker for the global scope: Everyone (`null`) or one person. */
@Composable
internal fun PersonScopeSheet(state: HealthState, onPick: (Person?) -> Unit, onDismiss: () -> Unit) {
    val colors = PersonColors.forPeople(state.people)
    val accent = LocalHealthColors.current.acc
    FormSheet(stringResource(R.string.shell_person_picker_title), onDismiss) {
        Column {
            ListRow(
                title = stringResource(R.string.shell_everyone),
                meta = stringResource(R.string.shell_everyone_meta),
                trailing = { if (state.selectedPersonId == null) SelectedMark() },
                onClick = { onPick(null) },
                showChevron = false, // it picks a value, it does not navigate
                modifier = Modifier.testTag("person_option_everyone"),
            )
            state.people.forEach { person ->
                RowDivider()
                ListRow(
                    title = person.name,
                    leading = { PersonAvatar(person.name, colors[person.id] ?: accent) },
                    trailing = { if (state.selectedPersonId == person.id) SelectedMark() },
                    onClick = { onPick(person) },
                    showChevron = false,
                    modifier = Modifier.testTag("person_option_${person.id}"),
                )
            }
        }
    }
}

/**
 * Capture needs an owner (documents belong to a person). Pick whose record this is; with nobody in the household yet it
 * says to add a person first instead of offering an empty list.
 */
@Composable
internal fun CapturePersonSheet(state: HealthState, onDismiss: () -> Unit, onCapture: (CaptureMode) -> Unit) {
    val colors = PersonColors.forPeople(state.people)
    val theme = LocalHealthColors.current
    FormSheet(stringResource(R.string.family_capture_title), onDismiss) {
        if (state.people.isEmpty()) {
            Text(stringResource(R.string.family_capture_empty), style = HealthType.body.scaled(), color = theme.t2)
            TextAction(stringResource(R.string.family_capture_close), onDismiss, Modifier.testTag("capture_person_close"))
        } else {
            Text(stringResource(R.string.family_capture_hint), style = HealthType.body.scaled(), color = theme.t2)
            Column {
                state.people.forEachIndexed { index, person ->
                    if (index > 0) RowDivider()
                    ListRow(
                        title = person.name,
                        leading = { PersonAvatar(person.name, colors[person.id] ?: theme.acc) },
                        onClick = { onCapture(CaptureMode(person.id)) },
                        showChevron = false,
                        modifier = Modifier.testTag("capture_person_${person.id}"),
                    )
                }
            }
        }
    }
}

@Composable
private fun SelectedMark() = Icon(
    Icons.Outlined.Done, contentDescription = stringResource(R.string.shell_person_selected),
    tint = LocalHealthColors.current.acc,
)
