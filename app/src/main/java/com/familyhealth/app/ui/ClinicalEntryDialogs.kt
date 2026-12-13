package com.familyhealth.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.familyhealth.app.R
import com.familyhealth.app.domain.model.Appointment
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.MedicalOrder
import com.familyhealth.app.domain.model.OrderKind
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.ui.design.FormSheet
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.PrimaryButton
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.TextAction
import com.familyhealth.app.ui.design.scaled
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.launch

/** "Add appointment": a date, the preparations a clinician asked for (one per line) and notes, in a sheet that survives rotation. */
@Composable
internal fun AppointmentEditorDialog(
    state: HealthState, repository: HealthRepository, onDismiss: () -> Unit, onSaved: () -> Unit, scopedPersonId: String? = null,
) {
    var date by rememberSaveable { mutableStateOf(isoDate()) }
    var preparations by rememberSaveable { mutableStateOf("") }
    var notes by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val colors = LocalHealthColors.current
    val noPerson = stringResource(R.string.visits_appointment_no_person)
    val badDate = stringResource(R.string.visits_appointment_bad_date)
    FormSheet(stringResource(R.string.visits_appointment_title), onDismiss, dismissible = !busy) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            Text(stringResource(R.string.visits_appointment_hint), style = HealthType.body.scaled(), color = colors.t2)
            OutlinedTextField(date, { date = it; error = null }, label = { Text(stringResource(R.string.visits_appointment_date)) }, modifier = Modifier.fillMaxWidth().testTag("appointment_date"), singleLine = true)
            OutlinedTextField(preparations, { preparations = it }, label = { Text(stringResource(R.string.visits_appointment_preparations)) }, modifier = Modifier.fillMaxWidth().testTag("appointment_preparations"), minLines = 3)
            OutlinedTextField(notes, { notes = it }, label = { Text(stringResource(R.string.visits_appointment_notes)) }, modifier = Modifier.fillMaxWidth())
        }
        error?.let { Text(it, Modifier.testTag("appointment_error"), style = HealthType.body.scaled(), color = colors.crit) }
        PrimaryButton(stringResource(R.string.visits_appointment_save), {
            val personId = scopedPersonId ?: state.selectedPersonId ?: state.people.firstOrNull()?.id
            when {
                personId == null -> error = noPerson
                runCatching { LocalDate.parse(date.trim()) }.isFailure -> error = badDate
                else -> {
                    busy = true
                    scope.launch {
                        try {
                            val now = System.currentTimeMillis()
                            val appointment = Appointment(UUID.randomUUID().toString(), personId, date = date.trim(), notes = notes.trim(), audit = AuditStamp(now, now, "local", "Household"))
                            repository.upsertAppointment(appointment)
                            preparations.lineSequence().map(String::trim).filter(String::isNotBlank).forEach { text ->
                                repository.upsertOrder(MedicalOrder(UUID.randomUUID().toString(), appointment.id, personId, OrderKind.LAB_TEST, freeText = text, audit = AuditStamp(now, now, "local", "Household")))
                            }
                            onSaved()
                        } finally { busy = false }
                    }
                }
            }
        }, Modifier.fillMaxWidth().testTag("appointment_save"), enabled = !busy)
        TextAction(stringResource(R.string.visits_appointment_cancel), onDismiss, Modifier.fillMaxWidth(), enabled = !busy)
    }
}
