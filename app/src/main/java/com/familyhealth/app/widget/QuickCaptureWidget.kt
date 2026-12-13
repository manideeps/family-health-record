package com.familyhealth.app.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.Text
import com.familyhealth.app.HealthApplication
import com.familyhealth.app.R
import com.familyhealth.app.domain.model.CaptureMode
import com.familyhealth.app.platform.WidgetPreferencesStore
import kotlinx.coroutines.flow.first

class QuickCaptureGlanceWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val repository = (context.applicationContext as HealthApplication).repository
        val state = repository.healthState.first()
        val mode = WidgetPreferencesStore(context).lastCaptureMode()
            .let { stored -> stored.copy(personId = stored.personId ?: state.selectedPersonId) }
        val personName = mode.personId?.let { id -> state.people.firstOrNull { it.id == id }?.name }
        WidgetTheme.refresh(context)
        provideContent {
            QuickCaptureContent(
                personName = personName,
                backfill = mode.isBackfill,
                demoLabel = state.demoLabel.takeIf { state.isDemoDataVisible },
                mode = mode,
            )
        }
    }
}

@Composable
private fun QuickCaptureContent(
    personName: String?,
    backfill: Boolean,
    demoLabel: String?,
    mode: CaptureMode,
) {
    val context = LocalContext.current
    val title = context.getString(R.string.widget_capture_title)
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(WidgetTheme.surface)
            .cornerRadius(WidgetTheme.cardRadius)
            .padding(WidgetTheme.padding)
            .clickable(actionStartActivity(WidgetActions.openCapture(context, mode))),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = WidgetTheme.titleStyle)
        // One fact per line (VIS-12), never "a · b · c".
        if (personName == null) {
            Text(context.getString(R.string.widget_capture_choose_person), style = WidgetTheme.metaStyle)
        } else {
            Text(context.getString(R.string.widget_capture_for_person, personName), style = WidgetTheme.metaStyle)
            Text(
                context.getString(if (backfill) R.string.widget_capture_backfill else R.string.widget_capture_review),
                style = WidgetTheme.metaStyle,
            )
        }
        demoLabel?.let { label ->
            Spacer(GlanceModifier.height(WidgetTheme.gapSmall))
            WidgetDemoBadge(label)
        }
        Spacer(GlanceModifier.height(WidgetTheme.gap))
        // The whole widget is the tap target; this is the visible affordance, so it is not a second clickable.
        Box(
            modifier = GlanceModifier
                .fillMaxWidth()
                .height(WidgetTheme.tapTarget)
                .cornerRadius(WidgetTheme.controlRadius)
                .background(WidgetTheme.accent),
            contentAlignment = Alignment.Center,
        ) {
            Text(context.getString(R.string.widget_capture_action), style = WidgetTheme.buttonStyle)
        }
    }
}

class QuickCaptureWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = QuickCaptureGlanceWidget()
}
