package com.familyhealth.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.PersonRules
import com.familyhealth.app.domain.model.Allergy
import com.familyhealth.app.domain.model.AllergySeverity
import com.familyhealth.app.domain.model.ConditionStatus
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.Person
import com.familyhealth.app.ui.design.BadgeRow
import com.familyhealth.app.ui.design.EmptyState
import com.familyhealth.app.ui.design.Formatters
import com.familyhealth.app.ui.design.HealthCard
import com.familyhealth.app.ui.design.HealthTopBar
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.IconWell
import com.familyhealth.app.ui.design.ListRow
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.MetaLines
import com.familyhealth.app.ui.design.PersonAvatar
import com.familyhealth.app.ui.design.PersonColors
import com.familyhealth.app.ui.design.RowDivider
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.StatusBadge
import com.familyhealth.app.ui.design.StatusRole
import com.familyhealth.app.ui.design.scaled
import com.familyhealth.app.ui.navigation.DetailScreen
import java.time.LocalDate

/** A child record is the one an adult is not: it gets the Fever diary instead of the Diary (spec S6). */
private fun Person.isChildRecord(): Boolean = isChildOverride ?: false

/**
 * The person hub (spec S6, DESIGN-V3 section 4): who this is, what matters in an emergency, and the rows that belong to
 * one person. Every row opens its screen with this person's id as the route argument; nothing here moves the household
 * scope. The top bar names the person, and the header card pairs their avatar with their facts.
 */
@Composable
internal fun PersonHubScreen(
    state: HealthState,
    personId: String,
    onBack: () -> Unit,
    open: (DetailScreen) -> Unit,
    onEdit: (Person) -> Unit,
) {
    val person = state.people.firstOrNull { it.id == personId }
    // A person removed while their hub is open (Edit person, then Remove) leaves the hub with them. Until the household
    // has loaded (the first frame after recreation) an unknown person is just "not loaded yet".
    val loaded = state.people.isNotEmpty()
    LaunchedEffect(loaded, person == null) { if (loaded && person == null) onBack() }

    Column(Modifier.fillMaxSize().testTag("person_hub")) {
        HealthTopBar(
            title = person?.name.orEmpty(),
            onBack = onBack,
            marker = state.demoLabel.takeIf { state.isDemoDataVisible },
        )
        if (person == null) {
            if (loaded) EmptyState(Icons.Outlined.Person, stringResource(R.string.hub_missing), Modifier.padding(horizontal = Space.l))
            return@Column
        }
        val color = PersonColors.forPeople(state.people)[person.id] ?: LocalHealthColors.current.acc
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = Space.l, end = Space.l, bottom = Space.xxxl),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            HubHeader(state, person, color)
            HealthCard(contentPadding = PaddingValues(horizontal = Space.l, vertical = Space.xs)) {
                Column {
                    HubRow(Icons.Outlined.MedicalServices, R.string.hub_emergency, R.string.hub_emergency_meta, Modifier.testTag("hub_emergency")) {
                        open(DetailScreen.Emergency(person.id))
                    }
                    RowDivider()
                    HubRow(Icons.Outlined.HealthAndSafety, R.string.hub_profile, R.string.hub_profile_meta, Modifier.testTag("hub_profile")) {
                        open(DetailScreen.HealthProfile(person.id))
                    }
                    RowDivider()
                    HubRow(Icons.Outlined.Description, R.string.hub_summary, R.string.hub_summary_meta, Modifier.testTag("hub_summary")) {
                        open(DetailScreen.Summary(person.id))
                    }
                    RowDivider()
                    if (person.isChildRecord()) {
                        HubRow(Icons.Outlined.Thermostat, R.string.hub_fever, R.string.hub_fever_meta, Modifier.testTag("hub_fever")) {
                            open(DetailScreen.Fever(person.id))
                        }
                    } else {
                        HubRow(Icons.Outlined.EditNote, R.string.hub_diary, R.string.hub_diary_meta, Modifier.testTag("hub_diary")) {
                            open(DetailScreen.Diary(person.id))
                        }
                    }
                    RowDivider()
                    HubRow(Icons.Outlined.Edit, R.string.hub_edit, R.string.hub_edit_meta, Modifier.testTag("hub_edit")) { onEdit(person) }
                }
            }
        }
    }
}

@Composable
private fun HubRow(icon: ImageVector, title: Int, meta: Int, modifier: Modifier, onClick: () -> Unit) = ListRow(
    title = stringResource(title),
    meta = stringResource(meta),
    leading = { IconWell(icon) },
    onClick = onClick,
    modifier = modifier,
)

/**
 * Avatar and facts one per line (VIS-12), then the allergies and active conditions an emergency responder needs first.
 * A severe allergy is critical; nothing is shown as clear when it simply was never recorded (P-2).
 */
@Composable
private fun HubHeader(state: HealthState, person: Person, color: androidx.compose.ui.graphics.Color) {
    val colors = LocalHealthColors.current
    val resources = LocalContext.current.resources
    val today = remember { LocalDate.now() }
    val born = runCatching { LocalDate.parse(person.dateOfBirth.trim()) }.getOrNull()
    val lines = listOfNotNull(
        PersonAge.of(person.dateOfBirth, today)?.let { PersonAge.label(resources, it) } ?: resources.getString(R.string.hub_age_unknown),
        born?.let { resources.getString(R.string.family_born, Formatters.date(it)) },
        PersonRules.summary(person, state.people),
        person.bloodGroup?.takeIf { it.isNotBlank() }?.let { resources.getString(R.string.family_blood_group, it) },
        if (person.isChildRecord()) resources.getString(R.string.family_child_record) else null,
    )
    val allergies = state.allergies.filter { it.personId == person.id }
        .sortedWith(compareByDescending<Allergy> { it.severity.ordinal }.thenBy { it.substance.lowercase() })
    val conditions = state.conditions.filter { it.personId == person.id && it.status == ConditionStatus.ACTIVE }
        .sortedBy { it.name.lowercase() }

    HealthCard(Modifier.testTag("person_hub_header")) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.m), verticalAlignment = Alignment.Top) {
            PersonAvatar(person.name, color, size = 48.dp)
            MetaLines(lines, Modifier.weight(1f))
        }
        RowDivider()
        HubLabel(stringResource(R.string.hub_allergies))
        if (allergies.isEmpty()) {
            Text(stringResource(R.string.hub_allergies_none), style = HealthType.body.scaled(), color = colors.t2, modifier = Modifier.testTag("hub_allergies_none"))
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(Space.s), modifier = Modifier.testTag("hub_allergies")) {
                allergies.forEach { AllergyItem(it) }
            }
        }
        HubLabel(stringResource(R.string.hub_conditions))
        if (conditions.isEmpty()) {
            Text(stringResource(R.string.hub_conditions_none), style = HealthType.body.scaled(), color = colors.t2, modifier = Modifier.testTag("hub_conditions_none"))
        } else {
            BadgeRow(Modifier.testTag("hub_conditions")) { conditions.forEach { StatusBadge(StatusRole.Info, it.name) } }
        }
    }
}

@Composable
private fun HubLabel(text: String) =
    Text(text.uppercase(), style = HealthType.label.scaled(), color = LocalHealthColors.current.t3)

@Composable
private fun AllergyItem(allergy: Allergy) {
    val severity = stringResource(
        when (allergy.severity) {
            AllergySeverity.MILD -> R.string.hub_severity_mild
            AllergySeverity.MODERATE -> R.string.hub_severity_moderate
            AllergySeverity.SEVERE -> R.string.hub_severity_severe
        },
    )
    Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        StatusBadge(
            if (allergy.severity == AllergySeverity.SEVERE) StatusRole.Critical else StatusRole.Warn,
            stringResource(R.string.hub_allergy_badge, allergy.substance, severity),
        )
        allergy.reaction?.takeIf { it.isNotBlank() }?.let {
            MetaLines(listOf(stringResource(R.string.hub_allergy_reaction, it)))
        }
    }
}
