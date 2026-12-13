package com.familyhealth.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FamilyRestroom
import androidx.compose.material.icons.outlined.LocalHospital
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.LabRangeNotices
import com.familyhealth.app.domain.logic.PersonRules
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.ui.design.EmptyState
import com.familyhealth.app.ui.design.HealthCard
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.IconWell
import com.familyhealth.app.ui.design.ListRow
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.PersonAvatar
import com.familyhealth.app.ui.design.PersonColors
import com.familyhealth.app.ui.design.Radius
import com.familyhealth.app.ui.design.RowDivider
import com.familyhealth.app.ui.design.ScreenTitle
import com.familyhealth.app.ui.design.SectionHeader
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.TextAction
import com.familyhealth.app.ui.design.scaled
import com.familyhealth.app.ui.navigation.DetailScreen
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The Family tab (DESIGN-V3 section 4): the household's people, each opening that person's hub, then the
 * household-wide Doctor and facility directory. Opening a person never changes the household scope; the per-person
 * rows (Emergency card, Allergies and conditions, Summary for the doctor, Diary) live in the hub. Clinical areas
 * (Labs, Vitals, Visits, Vaccines, Events) live under Records, one route each (P-6).
 */
@Composable
internal fun FamilyScreen(
    state: HealthState,
    open: (DetailScreen) -> Unit,
    repository: HealthRepository,
    scope: CoroutineScope,
) {
    val colors = PersonColors.forPeople(state.people)
    val accent = LocalHealthColors.current.acc
    val resources = LocalContext.current.resources
    val today = remember { LocalDate.now() }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Space.l)
            // Room for the Add person button that floats over the bottom of this tab.
            .padding(bottom = Space.xxxl * 3),
        verticalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        ScreenTitle(stringResource(R.string.family_title), Modifier.padding(horizontal = Space.xs, vertical = Space.s))
        if (state.people.isEmpty()) {
            EmptyState(Icons.Outlined.FamilyRestroom, stringResource(R.string.family_empty), Modifier.testTag("family_empty"))
        } else {
            state.people.forEach { person ->
                state.labRangeNoticeCounts[person.id]?.takeIf { it > 0 }?.let { count ->
                    LabRangeBanner(
                        stringResource(R.string.family_lab_banner, person.name, LabRangeNotices.bannerMessage(count)),
                        onDismiss = { scope.launch { repository.dismissLabRangeNotice(person.id) } },
                        modifier = Modifier.testTag("family_lab_banner_${person.id}"),
                    )
                }
            }
            HealthCard(contentPadding = PaddingValues(horizontal = Space.l, vertical = Space.xs)) {
                Column {
                    state.people.forEachIndexed { index, person ->
                        if (index > 0) RowDivider()
                        val age = PersonAge.of(person.dateOfBirth, today)?.let { PersonAge.label(resources, it) }
                        ListRow(
                            title = person.name,
                            metaLines = listOfNotNull(age, PersonRules.summary(person, state.people)),
                            leading = { PersonAvatar(person.name, colors[person.id] ?: accent, size = 40.dp) },
                            onClick = { open(DetailScreen.PersonHub(person.id)) },
                            modifier = Modifier.testTag("family_person_${person.id}"),
                        )
                    }
                }
            }
        }

        SectionHeader(stringResource(R.string.family_household_header))
        HealthCard(contentPadding = PaddingValues(horizontal = Space.l, vertical = Space.xs)) {
            ListRow(
                title = stringResource(R.string.family_directory),
                meta = stringResource(R.string.family_directory_meta),
                leading = { IconWell(Icons.Outlined.LocalHospital) },
                onClick = { open(DetailScreen.Directories) },
                modifier = Modifier.testTag("family_directory"),
            )
        }
    }
}

/** The dismissible "results outside the lab's range" notice (state `warn` with an icon and words, P-4). */
@Composable
private fun LabRangeBanner(message: String, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalHealthColors.current
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.control)).background(colors.warnBg)
            .padding(start = Space.l, top = Space.s, bottom = Space.s, end = Space.s),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m),
    ) {
        Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = colors.warn, modifier = Modifier.size(20.dp))
        Text(message, Modifier.weight(1f), style = HealthType.badge.scaled(), color = colors.warn)
        TextAction(stringResource(R.string.family_lab_banner_dismiss), onDismiss)
    }
}
