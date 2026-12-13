package com.familyhealth.app.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.Text
import com.familyhealth.app.HealthApplication
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.HomeWidgetSnapshot
import com.familyhealth.app.platform.WidgetPreferencesStore
import kotlinx.coroutines.flow.first

class EmergencyCardGlanceWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val repository = (context.applicationContext as HealthApplication).repository
        val initial = repository.healthState.first()
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        WidgetTheme.refresh(context)
        provideContent {
            // Collected inside the composition so an edited allergy or contact never stays stale on the home screen.
            val state by repository.healthState.collectAsState(initial)
            val personId = WidgetPreferencesStore(context).emergencyPerson(appWidgetId) ?: state.selectedPersonId
            val snapshot = HomeWidgetSnapshot.emergencyCard(
                personId = personId,
                people = state.people,
                allergies = state.allergies,
                conditions = state.conditions,
                demoLabel = state.demoLabel.takeIf { state.isDemoDataVisible },
                activePlans = state.activePlans,
                doctors = state.doctors,
                visits = state.visits,
                appointments = state.appointments,
                emergencyCards = state.emergencyCards,
                emergencyContacts = state.emergencyContacts,
            )
            EmergencyCardContent(snapshot, personId)
        }
    }
}

@Composable
private fun EmergencyCardContent(snapshot: HomeWidgetSnapshot.EmergencyCard, personId: String?) {
    val context = LocalContext.current
    val title = context.getString(R.string.widget_emergency_title)
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(WidgetTheme.surface)
            .cornerRadius(WidgetTheme.cardRadius)
            .padding(WidgetTheme.padding)
            .clickable(actionStartActivity(WidgetActions.openEmergency(context, personId))),
        verticalAlignment = Alignment.Vertical.Top,
    ) {
        Text(title, style = WidgetTheme.labelStyle)
        Text(snapshot.personName, style = WidgetTheme.titleStyle)
        snapshot.demoLabel?.let { label ->
            Spacer(GlanceModifier.height(WidgetTheme.gapSmall))
            WidgetDemoBadge(label)
        }
        snapshot.bloodGroupLine?.let { line ->
            Spacer(GlanceModifier.height(WidgetTheme.gap))
            Text(line, style = WidgetTheme.rowTitleStyle)
        }
        Section(context.getString(R.string.widget_emergency_allergies), snapshot.allergyLines, WidgetTheme.rowTitleStyle)
        Section(context.getString(R.string.widget_emergency_conditions), snapshot.conditionLines, WidgetTheme.metaStyle)
        Section(context.getString(R.string.widget_emergency_medicines), snapshot.medicineLines, WidgetTheme.metaStyle)
        snapshot.insuranceLine?.let { line ->
            Spacer(GlanceModifier.height(WidgetTheme.gap))
            Text(line, style = WidgetTheme.metaStyle)
        }
        snapshot.contactLine?.let { line ->
            Spacer(GlanceModifier.height(WidgetTheme.gapSmall))
            Text(line, style = WidgetTheme.metaStyle)
        }
        snapshot.notes?.let { notes ->
            Spacer(GlanceModifier.height(WidgetTheme.gapSmall))
            Text(notes, style = WidgetTheme.metaStyle)
        }
        snapshot.emptyMessage?.let { message ->
            Spacer(GlanceModifier.height(WidgetTheme.gap))
            Text(message, style = WidgetTheme.metaStyle)
        }
        Spacer(GlanceModifier.height(WidgetTheme.gap))
        Text(context.getString(R.string.widget_emergency_open), style = WidgetTheme.stateStyle(WidgetTheme.accent))
    }
}

@Composable
private fun Section(heading: String, lines: List<String>, lineStyle: androidx.glance.text.TextStyle) {
    if (lines.isEmpty()) return
    Spacer(GlanceModifier.height(WidgetTheme.gap))
    Text(heading, style = WidgetTheme.labelStyle)
    lines.forEach { line -> Text(line, style = lineStyle) }
}

class EmergencyCardWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = EmergencyCardGlanceWidget()
}
