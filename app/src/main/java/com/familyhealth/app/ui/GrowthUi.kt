package com.familyhealth.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.familyhealth.app.R
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.platform.WhoGrowthPanel
import com.familyhealth.app.ui.design.HealthTopBar
import com.familyhealth.app.ui.design.Space

/** Growth (DESIGN-V3 slice 6): kit top bar, then the panel with person chips, chart picker, WHO chart and measurements. */
@Composable
internal fun GrowthScreen(state: HealthState, scoped: ScopedPerson, onBack: () -> Unit, repository: HealthRepository) {
    Column(Modifier.fillMaxSize()) {
        HealthTopBar(
            title = stringResource(R.string.growth_title),
            onBack = onBack,
            marker = state.demoLabel.takeIf { state.isDemoDataVisible },
        )
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Space.l, end = Space.l, bottom = Space.xxxl),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            item(key = "panel") { WhoGrowthPanel(state, repository, scopedPersonId = scoped.id, onSelectPerson = scoped.select) }
        }
    }
}
