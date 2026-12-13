package com.familyhealth.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.Das28
import com.familyhealth.app.domain.logic.Das28Band
import com.familyhealth.app.domain.logic.LabNumbers
import com.familyhealth.app.domain.logic.Rapid3Band
import com.familyhealth.app.domain.logic.SymptomDiaryRules
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.SymptomEntry
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.ui.design.BadgeRow
import com.familyhealth.app.ui.design.EmptyState
import com.familyhealth.app.ui.design.HealthCard
import com.familyhealth.app.ui.design.HealthTopBar
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.ListRow
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.PersonChips
import com.familyhealth.app.ui.design.PersonChoice
import com.familyhealth.app.ui.design.PersonColors
import com.familyhealth.app.ui.design.PrimaryButton
import com.familyhealth.app.ui.design.SectionHeader
import com.familyhealth.app.ui.design.Sizes
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.StatusBadge
import com.familyhealth.app.ui.design.StatusRole
import com.familyhealth.app.ui.design.TextAction
import com.familyhealth.app.ui.design.scaled
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The adult symptom diary on the v3 kit (DESIGN-V3 slice 8): the same daily check-in as before, restyled with the top
 * bar, person chips, cards, chips and kit buttons. Its inline fields keep their previous behaviour.
 */
@Composable
internal fun RaDiaryScreen(
    state: HealthState,
    personId: String?,
    onBack: () -> Unit,
    repository: HealthRepository,
    scope: CoroutineScope,
    snackbars: SnackbarHostState,
    onSelectPerson: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val colors = LocalHealthColors.current
    val person = state.people.firstOrNull { it.id == personId }
    val today = isoDate()
    val todayEntry = person?.let { SymptomDiaryRules.entryForDate(state.symptoms, it.id, today) }
    val activePlans = state.activePlans.filter { plan ->
        person != null && plan.personId == person.id && plan.audit.deletedAt == null
    }
    var pain by remember(person?.id, todayEntry?.id) { mutableStateOf(todayEntry?.painScore?.toFloat() ?: 0f) }
    var fatigue by remember(person?.id, todayEntry?.id) { mutableStateOf(todayEntry?.fatigue?.toFloat() ?: 0f) }
    var patientGlobal by remember(person?.id, todayEntry?.id) { mutableStateOf(todayEntry?.patientGlobal?.toFloat() ?: 0f) }
    var stiffness by remember(person?.id, todayEntry?.id) { mutableStateOf(todayEntry?.morningStiffnessMinutes ?: 0) }
    var flare by remember(person?.id, todayEntry?.id) { mutableStateOf(todayEntry?.flare == true) }
    var notes by remember(person?.id, todayEntry?.id) { mutableStateOf(todayEntry?.notes.orEmpty()) }
    var mdhaqDraft by remember(person?.id, todayEntry?.id) { mutableStateOf(todayEntry?.mdhaqFunctionRaw?.let(::number).orEmpty()) }
    var showFunction by remember(person?.id) { mutableStateOf(todayEntry?.mdhaqFunctionRaw != null) }
    var sideEffects by remember(person?.id, todayEntry?.id) { mutableStateOf(todayEntry?.sideEffects.orEmpty()) }
    var tenderJoints by remember(person?.id, todayEntry?.id) { mutableStateOf(todayEntry?.tenderJointCount?.toString().orEmpty()) }
    var swollenJoints by remember(person?.id, todayEntry?.id) { mutableStateOf(todayEntry?.swollenJointCount?.toString().orEmpty()) }
    var busy by remember(person?.id) { mutableStateOf(false) }
    var error by remember(person?.id) { mutableStateOf<String?>(null) }
    var historyEntry by remember { mutableStateOf<SymptomEntry?>(null) }
    val personColors = PersonColors.forPeople(state.people)
    val rapidPreview = mdhaqDraft.toDoubleOrNull()?.let {
        SymptomDiaryRules.rapid3Preview(it, pain.toDouble(), patientGlobal.toDouble())
    }
    val das28Preview = if (state.das28FeatureEnabled && person != null) {
        val entryDate = LocalDate.parse(today)
        val crp = Das28.latestLabValue(state.recentLabs, person.id, "CRP", entryDate)
        val esr = Das28.latestLabValue(state.recentLabs, person.id, "ESR", entryDate)
        val previewEntry = SymptomEntry(
            id = "preview",
            personId = person.id,
            date = today,
            painScore = pain.toDouble(),
            morningStiffnessMinutes = stiffness,
            fatigue = fatigue.toDouble(),
            patientGlobal = patientGlobal.toDouble(),
            tenderJointCount = tenderJoints.toIntOrNull(),
            swollenJointCount = swollenJoints.toIntOrNull(),
            audit = AuditStamp(0, 0, "preview"),
        )
        Das28.compute(previewEntry, crp, esr)
    } else null
    val history = state.symptoms.filter { entry ->
        person != null && entry.personId == person.id && entry.date != today && entry.audit.deletedAt == null
    }.sortedByDescending { it.date }

    fun saveEntry() {
        if (busy || person == null) return
        busy = true
        error = null
        scope.launch {
            try {
                val now = System.currentTimeMillis()
                val entry = SymptomEntry(
                    id = todayEntry?.id ?: UUID.randomUUID().toString(),
                    personId = person.id,
                    date = today,
                    painScore = pain.toDouble(),
                    morningStiffnessMinutes = stiffness,
                    fatigue = fatigue.toDouble(),
                    patientGlobal = patientGlobal.toDouble(),
                    mdhaqFunctionRaw = mdhaqDraft.toDoubleOrNull(),
                    tenderJointCount = if (state.das28FeatureEnabled) tenderJoints.toIntOrNull() else null,
                    swollenJointCount = if (state.das28FeatureEnabled) swollenJoints.toIntOrNull() else null,
                    flare = flare,
                    notes = notes.trim(),
                    sideEffects = sideEffects,
                    audit = todayEntry?.audit?.copy(updatedAt = now) ?: AuditStamp(now, now, "local", "Household"),
                )
                repository.upsertSymptom(entry)
                snackbars.showSnackbar(context.getString(if (todayEntry == null) R.string.diary_saved else R.string.diary_updated))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                error = failure.message ?: context.getString(R.string.diary_save_failed)
            } finally {
                busy = false
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        HealthTopBar(
            title = stringResource(R.string.diary_title),
            onBack = onBack,
            marker = state.demoLabel.takeIf { state.isDemoDataVisible },
        )
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Space.l, end = Space.l, bottom = Space.xxxl),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            if (state.people.isNotEmpty()) {
                item(key = "people") {
                    PersonChips(
                        people = state.people.map { PersonChoice(it.id, it.name, personColors[it.id] ?: colors.acc) },
                        selectedId = person?.id,
                        onSelect = onSelectPerson,
                    )
                }
            }
            item(key = "subtitle") { Text(stringResource(R.string.diary_subtitle), style = HealthType.meta.scaled(), color = colors.t3) }
            if (person == null) {
                item(key = "choose") { EmptyState(Icons.Outlined.EditNote, stringResource(R.string.diary_choose_person)) }
            } else if (person.isChildOverride == true) {
                item(key = "adults-only") { EmptyState(Icons.Outlined.EditNote, stringResource(R.string.diary_adults_only)) }
            } else {
                item(key = "note") { ClinicalNote(stringResource(R.string.diary_note)) }
                item(key = "today") {
                    HealthCard(Modifier.testTag("ra_diary_today")) {
                        Text(stringResource(R.string.diary_today_title, formatDate(today)), style = HealthType.cardTitle.scaled(), color = colors.t1)
                        Text(stringResource(R.string.diary_today_hint), style = HealthType.meta.scaled(), color = colors.t2)
                        DiarySlider(stringResource(R.string.diary_pain), pain, { pain = it }, "ra_diary_pain")
                        DiarySlider(stringResource(R.string.diary_fatigue), fatigue, { fatigue = it }, "ra_diary_fatigue")
                        DiarySlider(stringResource(R.string.diary_global), patientGlobal, { patientGlobal = it }, "ra_diary_global")
                        DiaryLabel(stringResource(R.string.diary_stiffness_header))
                        BadgeRow {
                            SymptomDiaryRules.stiffnessQuickMinutes.forEach { minutes ->
                                ChoiceChip(
                                    if (minutes == 0) stringResource(R.string.diary_stiffness_none) else stringResource(R.string.diary_stiffness_minutes, minutes),
                                    stiffness == minutes,
                                    { stiffness = minutes },
                                    Modifier.testTag("ra_diary_stiffness_$minutes"),
                                )
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = Sizes.button),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Space.s),
                        ) {
                            Checkbox(checked = flare, onCheckedChange = { flare = it }, modifier = Modifier.testTag("ra_diary_flare"))
                            Text(stringResource(R.string.diary_flare_day), Modifier.weight(1f), style = HealthType.body.scaled(), color = colors.t1)
                        }
                        if (state.das28FeatureEnabled) {
                            DiaryLabel(stringResource(R.string.diary_joints_header))
                            Text(stringResource(R.string.diary_joints_hint), style = HealthType.meta.scaled(), color = colors.t2)
                            OutlinedTextField(
                                value = tenderJoints,
                                onValueChange = { tenderJoints = it.filter { ch -> ch.isDigit() }.take(2) },
                                label = { Text(stringResource(R.string.diary_tender)) },
                                modifier = Modifier.fillMaxWidth().testTag("ra_diary_tender_joints"),
                                singleLine = true,
                            )
                            OutlinedTextField(
                                value = swollenJoints,
                                onValueChange = { swollenJoints = it.filter { ch -> ch.isDigit() }.take(2) },
                                label = { Text(stringResource(R.string.diary_swollen)) },
                                modifier = Modifier.fillMaxWidth().testTag("ra_diary_swollen_joints"),
                                singleLine = true,
                            )
                            das28Preview?.let { score ->
                                Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                                    Text(
                                        stringResource(R.string.diary_das28_preview, score.variant.name, LabNumbers.format(score.value)),
                                        style = HealthType.rowTitle.scaled(), color = colors.t1,
                                    )
                                    BadgeRow { StatusBadge(das28BandRole(score.band), Das28.bandLabel(score.band)) }
                                }
                            }
                            if (das28Preview == null && tenderJoints.isNotBlank() && swollenJoints.isNotBlank()) {
                                Text(stringResource(R.string.diary_das28_needs_lab), style = HealthType.meta.scaled(), color = colors.t3)
                            }
                        }
                        if (activePlans.isNotEmpty()) {
                            DiaryLabel(stringResource(R.string.diary_side_effects_header))
                            Text(stringResource(R.string.diary_side_effects_hint), style = HealthType.meta.scaled(), color = colors.t2)
                            activePlans.forEach { plan ->
                                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.s)) {
                                    Text(plan.label, style = HealthType.rowTitle.scaled(), color = colors.t1)
                                    BadgeRow {
                                        SymptomDiaryRules.sideEffectQuickPicks.forEach { pick ->
                                            val selected = sideEffects[plan.id] == pick
                                            ChoiceChip(
                                                pick,
                                                selected,
                                                { sideEffects = if (selected) sideEffects - plan.id else sideEffects + (plan.id to pick) },
                                                Modifier.testTag("ra_diary_side_${plan.id}_$pick"),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (showFunction) {
                            OutlinedTextField(
                                value = mdhaqDraft,
                                onValueChange = { mdhaqDraft = it },
                                label = { Text(stringResource(R.string.diary_function_label)) },
                                modifier = Modifier.fillMaxWidth().testTag("ra_diary_mdhaq"),
                                singleLine = true,
                            )
                            rapidPreview?.let { score ->
                                Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                                    Text(
                                        stringResource(R.string.diary_rapid3_preview, number(score.score)),
                                        style = HealthType.rowTitle.scaled(), color = colors.t1,
                                    )
                                    BadgeRow { StatusBadge(rapidBandRole(score.band), SymptomDiaryRules.bandLabel(score.band)) }
                                }
                            }
                        } else {
                            TextAction(stringResource(R.string.diary_add_function), { showFunction = true }, Modifier.testTag("ra_diary_add_function"))
                        }
                        OutlinedTextField(
                            value = notes,
                            onValueChange = { notes = it },
                            label = { Text(stringResource(R.string.diary_notes)) },
                            modifier = Modifier.fillMaxWidth().testTag("ra_diary_notes"),
                            minLines = 2,
                        )
                        error?.let { Text(it, Modifier.testTag("ra_diary_error"), style = HealthType.meta.scaled(), color = colors.crit) }
                        PrimaryButton(
                            text = stringResource(
                                when {
                                    busy -> R.string.diary_saving
                                    todayEntry == null -> R.string.diary_save
                                    else -> R.string.diary_update
                                },
                            ),
                            onClick = ::saveEntry,
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth().testTag("ra_diary_save"),
                        )
                    }
                }
                if (history.isNotEmpty()) {
                    item(key = "history-header") { SectionHeader(stringResource(R.string.diary_previous_header)) }
                    items(history, key = { "entry:${it.id}" }) { entry ->
                        HealthCard(Modifier.testTag("ra_diary_history_${entry.id}")) {
                            ListRow(
                                title = formatDate(entry.date),
                                metaLines = buildList {
                                    add(stringResource(R.string.diary_hist_pain, LabNumbers.format(entry.painScore)))
                                    add(stringResource(R.string.diary_hist_fatigue, LabNumbers.format(entry.fatigue)))
                                    add(stringResource(R.string.diary_hist_stiffness, entry.morningStiffnessMinutes))
                                    if (entry.notes.isNotBlank()) add(entry.notes)
                                },
                                badge = {
                                    BadgeRow {
                                        if (entry.flare) StatusBadge(StatusRole.Warn, stringResource(R.string.diary_badge_flare))
                                        if (state.das28FeatureEnabled) {
                                            val crp = Das28.latestLabValue(state.recentLabs, person.id, "CRP", LocalDate.parse(entry.date))
                                            val esr = Das28.latestLabValue(state.recentLabs, person.id, "ESR", LocalDate.parse(entry.date))
                                            Das28.compute(entry, crp, esr)?.let { score ->
                                                StatusBadge(das28BandRole(score.band), stringResource(R.string.diary_badge_das28, LabNumbers.format(score.value)))
                                            }
                                        }
                                        entry.rapid3?.let {
                                            SymptomDiaryRules.rapid3Preview(entry.mdhaqFunctionRaw, entry.painScore, entry.patientGlobal)?.band?.let { band ->
                                                StatusBadge(rapidBandRole(band), SymptomDiaryRules.bandLabel(band))
                                            }
                                        }
                                    }
                                },
                            )
                            AuditHistoryLink { historyEntry = entry }
                        }
                    }
                }
            }
        }
    }

    historyEntry?.let { entry ->
        AuditHistoryEntitySheet(
            AuditHistoryTarget("SymptomEntry", entry.id, formatDate(entry.date)),
            state.auditEntries,
            { historyEntry = null },
        )
    }
}

@Composable
private fun DiaryLabel(text: String) = Text(text, style = HealthType.rowTitle.scaled(), color = LocalHealthColors.current.t1)

@Composable
private fun DiarySlider(label: String, value: Float, onChange: (Float) -> Unit, testTag: String) {
    val colors = LocalHealthColors.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, Modifier.weight(1f), style = HealthType.rowTitle.scaled(), color = colors.t1)
            Text(number(value.toDouble()), style = HealthType.rowTitle.scaled(), color = colors.t1)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = 0f..10f,
            steps = 9,
            modifier = Modifier.testTag(testTag),
        )
    }
}

private fun rapidBandRole(band: Rapid3Band): StatusRole = when (band) {
    Rapid3Band.NEAR_REMISSION -> StatusRole.Ok
    Rapid3Band.LOW -> StatusRole.Info
    Rapid3Band.MODERATE -> StatusRole.Warn
    Rapid3Band.HIGH -> StatusRole.Critical
}

private fun das28BandRole(band: Das28Band): StatusRole = when (band) {
    Das28Band.REMISSION -> StatusRole.Ok
    Das28Band.LOW -> StatusRole.Info
    Das28Band.MODERATE -> StatusRole.Warn
    Das28Band.HIGH -> StatusRole.Critical
}
