package com.familyhealth.app.platform

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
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
import com.familyhealth.app.domain.model.EntityId
import com.familyhealth.app.domain.model.Person
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.ui.SettingsGroupTitle
import com.familyhealth.app.ui.SettingsNote
import com.familyhealth.app.ui.SettingsSwitchRow
import com.familyhealth.app.ui.design.RowDivider
import com.familyhealth.app.ui.design.Space
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Reminders: whose reminders alarm on this phone, one switch per person. Shows nothing until the household has people. */
@Composable
fun ReminderPersonPreferencesSettings(
    people: List<Person>,
    preferences: Map<EntityId, Boolean>,
    repository: HealthRepository,
    scope: CoroutineScope,
    onStatus: (String) -> Unit = {},
) {
    if (people.isEmpty()) return
    val context = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    Column {
        RowDivider()
        Column(Modifier.padding(top = Space.m), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            SettingsGroupTitle(stringResource(R.string.settings_reminders_people_title))
            SettingsNote(stringResource(R.string.settings_reminders_people_intro))
        }
        people.forEachIndexed { index, person ->
            if (index > 0) RowDivider()
            val enabled = preferences[person.id] != false
            SettingsSwitchRow(
                title = person.name,
                metaLines = listOf(stringResource(if (enabled) R.string.settings_reminders_person_on else R.string.settings_reminders_person_off)),
                checked = enabled,
                onCheckedChange = { value ->
                    if (busy) return@SettingsSwitchRow
                    busy = true
                    scope.launch {
                        try {
                            repository.setReminderPersonEnabled(person.id, value)
                            onStatus(
                                context.getString(
                                    if (value) R.string.settings_reminders_person_enabled_status else R.string.settings_reminders_person_muted_status,
                                    person.name,
                                ),
                            )
                        } catch (error: Exception) {
                            onStatus(error.message ?: context.getString(R.string.settings_reminders_person_failed))
                        } finally {
                            busy = false
                        }
                    }
                },
                modifier = Modifier.testTag("settings_reminder_person_${person.id}"),
            )
        }
    }
}
