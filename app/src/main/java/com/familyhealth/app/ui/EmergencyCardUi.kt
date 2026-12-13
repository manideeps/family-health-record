package com.familyhealth.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.sp
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.EmergencyCardContent
import com.familyhealth.app.domain.logic.EmergencyCardRules
import com.familyhealth.app.domain.logic.EmergencyCardSnapshot
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.EmergencyCardSettings
import com.familyhealth.app.domain.model.EmergencyContact
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.Person
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.integration.export.EmergencyCardImage
import com.familyhealth.app.ui.design.EmptyState
import com.familyhealth.app.ui.design.FormSheet
import com.familyhealth.app.ui.design.HealthCard
import com.familyhealth.app.ui.design.HealthTopBar
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.PersonChips
import com.familyhealth.app.ui.design.PersonChoice
import com.familyhealth.app.ui.design.PersonColors
import com.familyhealth.app.ui.design.PrimaryButton
import com.familyhealth.app.ui.design.SecondaryButton
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.TextAction
import com.familyhealth.app.ui.design.scaled
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Emergency card for one person on the v3 kit (DESIGN-V3 section 4): person chips (this screen's person only, never the
 * household scope), the card itself, then Share as the one filled action, with Large text and Edit card tonal. The
 * sample-preview marker is the app-level one in the top bar, not a chip in the card.
 */
@Composable
internal fun EmergencyScreen(
    state: HealthState,
    scoped: ScopedPerson,
    onBack: () -> Unit,
    repository: HealthRepository,
    scope: CoroutineScope,
    onOpenProfile: (personId: String) -> Unit,
) {
    val colors = LocalHealthColors.current
    val context = LocalContext.current
    val person = state.people.firstOrNull { it.id == scoped.id }
    var largeText by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable(person?.id) { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    val personColors = PersonColors.forPeople(state.people)

    Column(Modifier.fillMaxSize()) {
        HealthTopBar(
            title = stringResource(R.string.emergency_title),
            onBack = onBack,
            marker = state.demoLabel.takeIf { state.isDemoDataVisible },
        )
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Space.l, end = Space.l, bottom = Space.xxxl),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            if (state.people.size > 1) {
                item(key = "people") {
                    PersonChips(
                        people = state.people.map { PersonChoice(it.id, it.name, personColors[it.id] ?: colors.acc) },
                        selectedId = person?.id,
                        onSelect = scoped.select,
                    )
                }
            }
            item(key = "subtitle") {
                Text(stringResource(R.string.emergency_subtitle), style = HealthType.meta.scaled(), color = colors.t3)
            }
            if (person == null) {
                item(key = "choose") { EmptyState(Icons.Outlined.Person, stringResource(R.string.emergency_choose_person)) }
            } else {
                val snapshot = EmergencyCardContent.build(state, person.id)
                item(key = "card") {
                    HealthCard(Modifier.testTag("emergency_card")) {
                        if (snapshot != null) EmergencyCardBody(snapshot, largeText)
                    }
                }
                item(key = "actions") {
                    Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                        PrimaryButton(
                            stringResource(R.string.emergency_share),
                            onClick = {
                                if (snapshot != null && !sharing) {
                                    sharing = true
                                    scope.launch {
                                        try {
                                            val file = withContext(Dispatchers.IO) { EmergencyCardImage.write(context, snapshot) }
                                            context.startActivity(EmergencyCardImage.shareIntent(context, file))
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (_: Exception) {
                                            // The card is unchanged; sharing can simply be tried again.
                                        } finally {
                                            sharing = false
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.testTag("emergency_share"),
                            enabled = snapshot != null && !sharing,
                        )
                        SecondaryButton(
                            stringResource(if (largeText) R.string.emergency_normal_text else R.string.emergency_large_text),
                            { largeText = !largeText },
                            Modifier.fillMaxWidth().testTag("emergency_large_text"),
                        )
                        SecondaryButton(stringResource(R.string.emergency_edit), { editing = true }, Modifier.fillMaxWidth().testTag("emergency_edit"))
                    }
                }
                item(key = "hint") {
                    Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                        Text(stringResource(R.string.emergency_manage_hint), style = HealthType.meta.scaled(), color = colors.t2)
                        TextAction(stringResource(R.string.emergency_open_profile), { onOpenProfile(person.id) }, Modifier.testTag("emergency_open_profile"))
                    }
                }
            }
        }
    }
    if (editing && person != null) {
        EmergencyCardEditorSheet(
            person = person,
            settings = state.emergencyCards.firstOrNull { it.personId == person.id },
            contacts = state.emergencyContacts.filter { it.personId == person.id },
            repository = repository,
            onDismiss = { editing = false },
            onSaved = { editing = false },
        )
    }
}

private data class ContactDraft(val id: String, val name: String, val phone: String, val relationship: String)

/** The contact rows as a flat list of strings (id, name, phone, relationship, ...), which is what the saved-state bundle can hold. */
private val ContactDraftsSaver = listSaver<List<ContactDraft>, String>(
    save = { rows -> rows.flatMap { listOf(it.id, it.name, it.phone, it.relationship) } },
    restore = { flat -> flat.chunked(4).map { ContactDraft(it[0], it[1], it[2], it[3]) } },
)

private fun List<ContactDraft>.updated(index: Int, transform: (ContactDraft) -> ContactDraft): List<ContactDraft> =
    mapIndexed { i, row -> if (i == index) transform(row) else row }

private fun newContactDraft() = ContactDraft(UUID.randomUUID().toString(), "", "", "")

/**
 * Edit the emergency card in a bottom sheet. Every field is in `rememberSaveable`, so a half-typed card survives rotation
 * and process death; only [busy] (a save in flight) is plain state. The sheet is **secure**: the window carries
 * FLAG_SECURE, so insurance and contact details stay out of screenshots and the recents thumbnail, as the old dialog did.
 * While a save runs the sheet cannot be dismissed and Save is off, so one tap saves once.
 */
@Composable
internal fun EmergencyCardEditorSheet(
    person: Person,
    settings: EmergencyCardSettings?,
    contacts: List<EmergencyContact>,
    repository: HealthRepository,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val colors = LocalHealthColors.current
    var showBloodGroup by rememberSaveable(person.id) { mutableStateOf(settings?.showBloodGroup ?: true) }
    var insuranceProvider by rememberSaveable(person.id) { mutableStateOf(settings?.insuranceProvider.orEmpty()) }
    var insuranceNumber by rememberSaveable(person.id) { mutableStateOf(settings?.insuranceNumber.orEmpty()) }
    var extraNotes by rememberSaveable(person.id) { mutableStateOf(settings?.extraNotes.orEmpty()) }
    var contactRows by rememberSaveable(person.id, stateSaver = ContactDraftsSaver) {
        mutableStateOf(
            contacts.sortedWith(compareBy({ it.sortOrder }, { it.name.lowercase() }))
                .map { ContactDraft(it.id, it.name, it.phone, it.relationship) }
                .ifEmpty { listOf(newContactDraft()) },
        )
    }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val saveFailed = stringResource(R.string.emergency_editor_error)

    FormSheet(stringResource(R.string.emergency_editor_title), onDismiss, dismissible = !busy, secure = true) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            Text(EmergencyCardRules.hint, style = HealthType.meta.scaled(), color = colors.t2)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(showBloodGroup, { showBloodGroup = it }, Modifier.testTag("emergency_editor_blood"))
                Text(stringResource(R.string.emergency_editor_blood), Modifier.weight(1f), style = HealthType.body.scaled(), color = colors.t1)
            }
            OutlinedTextField(
                insuranceProvider, { insuranceProvider = it }, Modifier.fillMaxWidth().testTag("emergency_editor_provider"),
                label = { Text(stringResource(R.string.emergency_editor_provider)) }, singleLine = true,
            )
            OutlinedTextField(
                insuranceNumber, { insuranceNumber = it }, Modifier.fillMaxWidth().testTag("emergency_editor_number"),
                label = { Text(stringResource(R.string.emergency_editor_number)) }, singleLine = true,
            )
            OutlinedTextField(
                extraNotes, { extraNotes = it }, Modifier.fillMaxWidth().testTag("emergency_editor_notes"),
                label = { Text(stringResource(R.string.emergency_editor_notes)) },
            )
            Text(stringResource(R.string.emergency_editor_contacts), style = HealthType.rowTitle.scaled(), color = colors.t1)
            contactRows.forEachIndexed { index, row ->
                OutlinedTextField(
                    row.name, { value -> contactRows = contactRows.updated(index) { it.copy(name = value) } },
                    Modifier.fillMaxWidth().testTag("emergency_editor_contact_name_$index"),
                    label = { Text(stringResource(R.string.emergency_editor_contact_name)) }, singleLine = true,
                )
                OutlinedTextField(
                    row.phone, { value -> contactRows = contactRows.updated(index) { it.copy(phone = value) } },
                    Modifier.fillMaxWidth().testTag("emergency_editor_contact_phone_$index"),
                    label = { Text(stringResource(R.string.emergency_editor_contact_phone)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                )
                OutlinedTextField(
                    row.relationship, { value -> contactRows = contactRows.updated(index) { it.copy(relationship = value) } },
                    Modifier.fillMaxWidth().testTag("emergency_editor_contact_relationship_$index"),
                    label = { Text(stringResource(R.string.emergency_editor_contact_relationship)) }, singleLine = true,
                )
            }
            TextAction(
                stringResource(R.string.emergency_editor_add_contact), { contactRows = contactRows + newContactDraft() },
                Modifier.testTag("emergency_editor_add_contact"),
            )
        }
        error?.let { Text(it, Modifier.testTag("emergency_editor_error"), style = HealthType.meta.scaled(), color = colors.crit) }
        PrimaryButton(
            stringResource(if (busy) R.string.emergency_editor_saving else R.string.emergency_editor_save),
            onClick = {
                if (!busy) {
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            val now = System.currentTimeMillis()
                            val stamp = settings?.audit ?: AuditStamp(now, now, "local", "You")
                            repository.upsertEmergencyCardSettings(
                                EmergencyCardSettings(person.id, showBloodGroup, insuranceProvider.trim(), insuranceNumber.trim(), extraNotes.trim(), stamp),
                            )
                            val kept = contactRows.filter { it.name.isNotBlank() && it.phone.isNotBlank() }
                            val keptIds = kept.map { it.id }.toSet()
                            contacts.filter { it.id !in keptIds }.forEach { repository.softDeleteEmergencyContact(it.id) }
                            kept.forEachIndexed { index, row ->
                                val existing = contacts.firstOrNull { it.id == row.id }
                                repository.upsertEmergencyContact(
                                    EmergencyContact(
                                        id = row.id,
                                        personId = person.id,
                                        name = row.name.trim(),
                                        phone = row.phone.trim(),
                                        relationship = row.relationship.trim(),
                                        sortOrder = index,
                                        audit = existing?.audit ?: AuditStamp(now, now, "local", "You"),
                                    ),
                                )
                            }
                            busy = false
                            onSaved()
                        } catch (cancelled: CancellationException) {
                            busy = false
                            throw cancelled
                        } catch (failure: Exception) {
                            busy = false
                            error = failure.message ?: saveFailed
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().testTag("emergency_editor_save"),
            enabled = !busy,
        )
        TextAction(stringResource(R.string.emergency_editor_cancel), onDismiss, Modifier.fillMaxWidth().testTag("emergency_editor_cancel"), enabled = !busy)
    }
}

/** The card itself. [largeText] is the Emergency screen's own bigger reading size for showing the card to someone else. */
@Composable
fun EmergencyCardBody(snapshot: EmergencyCardSnapshot, largeText: Boolean = false) {
    val colors = LocalHealthColors.current
    val titleStyle = (if (largeText) HealthType.display.copy(fontSize = 32.sp, lineHeight = 38.sp) else HealthType.cardTitle).scaled()
    val bodyStyle = (if (largeText) HealthType.cardTitle else HealthType.body).scaled()
    Text(snapshot.personName, style = titleStyle, color = colors.t1)
    snapshot.bloodGroupLine?.let { Text(it, style = bodyStyle, color = colors.t1) }
    if (snapshot.allergyLines.isNotEmpty()) {
        CardSection(stringResource(R.string.emergency_allergies), snapshot.allergyLines, bodyStyle, bold = true)
    } else Text(stringResource(R.string.emergency_allergies_none), style = bodyStyle, color = colors.t2)
    CardSection(stringResource(R.string.emergency_conditions), snapshot.conditionLines, bodyStyle)
    CardSection(stringResource(R.string.emergency_medicines), snapshot.medicineLines, bodyStyle)
    CardSection(stringResource(R.string.emergency_doctors), snapshot.doctorLines, bodyStyle)
    CardSection(stringResource(R.string.emergency_insurance), listOfNotNull(snapshot.insuranceLine), bodyStyle)
    CardSection(stringResource(R.string.emergency_contacts), snapshot.contactLines, bodyStyle)
    CardSection(stringResource(R.string.emergency_notes), listOfNotNull(snapshot.extraNotes), bodyStyle)
}

/** A labelled group of lines, one fact per line (VIS-12); nothing is drawn when the group is empty. */
@Composable
private fun CardSection(label: String, lines: List<String>, style: androidx.compose.ui.text.TextStyle, bold: Boolean = false) {
    if (lines.isEmpty()) return
    val colors = LocalHealthColors.current
    Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        Text(label.uppercase(), style = HealthType.label.scaled(), color = colors.t3)
        lines.forEach { Text(it, style = style, color = colors.t1, fontWeight = if (bold) FontWeight.Bold else null) }
    }
}
