package com.familyhealth.app.widget

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.Text
import com.familyhealth.app.HealthApplication
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.HomeWidgetSnapshot
import com.familyhealth.app.domain.logic.HomeWidgetSnapshot.DoseLineStatus
import com.familyhealth.app.domain.model.DoseAction
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.integration.reminder.ResourcesReminderCopyText
import com.familyhealth.app.platform.WidgetPreferencesStore
import com.familyhealth.app.ui.design.Formatters
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.flow.first

/**
 * Today's doses for one person (DESIGN-V3 R-7, R-1, P-5). Ordinary doses carry a Taken / Given button that logs through
 * [TakenDoseCallback]; high-alert doses carry an Open button into the app instead. After a log, a confirmation row with
 * Undo sits above the list until the undo window closes.
 */
class TodayDosesGlanceWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val repository = (context.applicationContext as HealthApplication).repository
        val initial = repository.healthState.first()
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        WidgetTheme.refresh(context)
        provideContent {
            // Glance runs provideGlance once per session, so the records are collected inside the composition: a logged
            // dose, an Undo or any other change redraws the widget instead of leaving the first snapshot on screen.
            val state by repository.healthState.collectAsState(initial)
            val personId = WidgetPreferencesStore(context).todayDosesPerson(appWidgetId) ?: state.selectedPersonId
            val now = Instant.now()
            val zone = ZoneId.systemDefault()
            val locale = Locale.getDefault()
            val is24Hour = DateFormat.is24HourFormat(context)
            val snapshot = HomeWidgetSnapshot.todayDoses(
                personId = personId,
                people = state.people,
                activePlans = state.activePlans,
                doseEvents = state.recentDoseEvents,
                now = now,
                zoneId = zone,
                demoLabel = state.demoLabel.takeIf { state.isDemoDataVisible },
                medicines = state.medicines,
                highAlertText = ResourcesReminderCopyText(context.resources),
                is24Hour = is24Hour,
                locale = locale,
            )
            val confirmation = liveConfirmation(context, state, personId, snapshot.isChild, now, zone, locale, is24Hour)
            TodayDosesContent(snapshot, personId, confirmation)
        }
    }
}

/** What the confirmation row says and which event its Undo reverses. */
internal data class ConfirmationRow(val message: String, val eventId: String)

/**
 * The stored confirmation for [personId], if it is still worth showing: inside its window, and the taken event is still
 * there (an Undo from the app or another phone removes it). Otherwise it is cleared, which is how it expires.
 */
private fun liveConfirmation(
    context: Context,
    state: HealthState,
    personId: String?,
    isChild: Boolean,
    now: Instant,
    zone: ZoneId,
    locale: Locale,
    is24Hour: Boolean,
): ConfirmationRow? {
    personId ?: return null
    val store = DoseConfirmationStore(context)
    val stored = store.get(personId) ?: return null
    val stillLogged = state.recentDoseEvents.any { it.id == stored.eventId && it.action == DoseAction.TAKEN }
    if (!stored.isLive(now.toEpochMilli()) || !stillLogged) {
        store.clear(personId)
        return null
    }
    val time = Formatters.time(Instant.ofEpochMilli(stored.loggedAt).atZone(zone).toLocalTime(), is24Hour, locale)
    val label = state.allPlans.firstOrNull { it.id == stored.planId }?.label?.takeIf { it.isNotBlank() }
    val message = when {
        label != null && isChild -> context.getString(R.string.widget_marked_given, label, time)
        label != null -> context.getString(R.string.widget_marked_taken, label, time)
        isChild -> context.getString(R.string.widget_marked_given_generic, time)
        else -> context.getString(R.string.widget_marked_taken_generic, time)
    }
    return ConfirmationRow(message, stored.eventId)
}

@Composable
private fun TodayDosesContent(snapshot: HomeWidgetSnapshot.TodayDoses, personId: String?, confirmation: ConfirmationRow?) {
    val context = LocalContext.current
    val openToday = actionStartActivity(WidgetActions.openToday(context, personId))
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(WidgetTheme.surface)
            .cornerRadius(WidgetTheme.cardRadius)
            .padding(WidgetTheme.padding),
        verticalAlignment = Alignment.Vertical.Top,
    ) {
        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .padding(vertical = WidgetTheme.gapSmall)
                .clickable(openToday),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(context.getString(R.string.widget_today_title), style = WidgetTheme.labelStyle)
                Text(snapshot.personName, style = WidgetTheme.titleStyle)
            }
        }
        snapshot.demoLabel?.let { label ->
            Spacer(GlanceModifier.height(WidgetTheme.gapSmall))
            WidgetDemoBadge(label)
        }
        if (snapshot.progressHeadline.isNotBlank()) {
            Text(snapshot.progressHeadline, style = WidgetTheme.bodyStyle)
            if (snapshot.progressDetail.isNotBlank()) Text(snapshot.progressDetail, style = WidgetTheme.metaStyle)
        }
        if (personId != null && confirmation != null) {
            Spacer(GlanceModifier.height(WidgetTheme.gap))
            ConfirmationRowView(confirmation, personId)
        }
        snapshot.emptyMessage?.let { message ->
            Spacer(GlanceModifier.height(WidgetTheme.gap))
            Text(message, style = WidgetTheme.metaStyle)
        }
        if (snapshot.doses.isNotEmpty()) {
            Spacer(GlanceModifier.height(WidgetTheme.gapSmall))
            LazyColumn(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                items(snapshot.doses, itemId = { "${it.planId}:${it.scheduledAt}".hashCode().toLong() }) { line ->
                    DoseRow(line, snapshot.isChild)
                }
                if (snapshot.moreCount > 0) {
                    item {
                        Box(
                            modifier = GlanceModifier
                                .fillMaxWidth()
                                .height(WidgetTheme.tapTarget)
                                .clickable(openToday),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Text(
                                context.resources.getQuantityString(R.plurals.widget_more_doses, snapshot.moreCount, snapshot.moreCount),
                                style = WidgetTheme.stateStyle(WidgetTheme.accent),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** R-1: "Folic acid marked taken, 8:05 am" with Undo. The check icon is paired with the words. */
@Composable
private fun ConfirmationRowView(confirmation: ConfirmationRow, personId: String) {
    val context = LocalContext.current
    Row(
        modifier = GlanceModifier
            .fillMaxWidth()
            .cornerRadius(WidgetTheme.controlRadius)
            .background(WidgetTheme.okBg)
            .padding(start = WidgetTheme.gap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WidgetIcon(R.drawable.ic_widget_check, WidgetTheme.ok)
        Spacer(GlanceModifier.width(WidgetTheme.gapSmall))
        Text(confirmation.message, style = WidgetTheme.stateStyle(WidgetTheme.ink), modifier = GlanceModifier.defaultWeight())
        WidgetButton(
            text = context.getString(R.string.widget_undo),
            description = context.getString(R.string.widget_undo_description),
            filled = false,
            onClick = actionRunCallback<UndoDoseCallback>(
                actionParametersOf(
                    WidgetDoseParams.PERSON_ID to personId,
                    WidgetDoseParams.EVENT_ID to confirmation.eventId,
                ),
            ),
        )
    }
}

@Composable
private fun DoseRow(line: HomeWidgetSnapshot.DoseLine, isChild: Boolean) {
    val context = LocalContext.current
    val logged = line.status == DoseLineStatus.TAKEN || line.status == DoseLineStatus.SKIPPED
    Row(
        modifier = GlanceModifier.fillMaxWidth().padding(vertical = WidgetTheme.gapSmall),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = GlanceModifier.defaultWeight()) {
            Text(line.label, style = WidgetTheme.rowTitleStyle)
            Text(line.detail, style = WidgetTheme.metaStyle)
            if (line.highAlert) {
                Spacer(GlanceModifier.height(WidgetTheme.gapSmall))
                HighAlertBlock(line.weekdayLine)
            }
            Spacer(GlanceModifier.height(WidgetTheme.gapSmall))
            DoseStatus(line.status, isChild)
        }
        if (!logged) {
            Spacer(GlanceModifier.width(WidgetTheme.gap))
            if (line.highAlert || line.status == DoseLineStatus.LATER) {
                // High-alert doses are never one-tap on the widget: the app's full card and off-day guard handle them.
                // Later doses open the app too, so a dose is never logged hours early by one tap (WidgetDoseRules).
                WidgetButton(
                    text = context.getString(R.string.widget_button_open),
                    description = context.getString(R.string.widget_button_open_description, line.label),
                    filled = false,
                    onClick = actionStartActivity(WidgetActions.doseIntent(context, line.personId, line.planId, line.scheduledAt)),
                )
            } else {
                WidgetButton(
                    text = context.getString(if (isChild) R.string.widget_button_given else R.string.widget_button_taken),
                    description = context.getString(
                        if (isChild) R.string.widget_button_given_description else R.string.widget_button_taken_description,
                        line.label,
                    ),
                    filled = true,
                    onClick = actionRunCallback<TakenDoseCallback>(
                        actionParametersOf(
                            WidgetDoseParams.PLAN_ID to line.planId,
                            WidgetDoseParams.SCHEDULED_AT to line.scheduledAt,
                            WidgetDoseParams.PERSON_ID to line.personId,
                        ),
                    ),
                )
            }
        }
    }
}

/** P-5: the octagon icon, "High-alert medicine" and the weekday sentence, all in words on a tonal chip. */
@Composable
private fun HighAlertBlock(weekdayLine: String?) {
    val context = LocalContext.current
    Row(
        modifier = GlanceModifier
            .cornerRadius(WidgetTheme.badgeRadius)
            .background(WidgetTheme.tonal)
            .padding(horizontal = WidgetTheme.gap, vertical = WidgetTheme.gapSmall),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WidgetIcon(R.drawable.ic_widget_high_alert, WidgetTheme.ink)
        Spacer(GlanceModifier.width(WidgetTheme.gapSmall))
        Column {
            Text(context.getString(R.string.widget_high_alert), style = WidgetTheme.stateStyle(WidgetTheme.ink))
            weekdayLine?.let { Text(it, style = WidgetTheme.metaStyle) }
        }
    }
}

@Composable
private fun DoseStatus(status: DoseLineStatus, isChild: Boolean) {
    val context = LocalContext.current
    when (status) {
        DoseLineStatus.OVERDUE ->
            WidgetStateLine(R.drawable.ic_widget_warning, context.getString(R.string.widget_status_overdue), WidgetTheme.critical)
        DoseLineStatus.DUE ->
            WidgetStateLine(R.drawable.ic_widget_clock, context.getString(R.string.widget_status_due), WidgetTheme.warn)
        DoseLineStatus.LATER ->
            WidgetStateLine(R.drawable.ic_widget_clock, context.getString(R.string.widget_status_later), WidgetTheme.info)
        DoseLineStatus.TAKEN -> WidgetStateLine(
            R.drawable.ic_widget_check,
            context.getString(if (isChild) R.string.widget_status_given else R.string.widget_status_taken),
            WidgetTheme.ok,
        )
        DoseLineStatus.SKIPPED ->
            WidgetStateLine(R.drawable.ic_widget_skip, context.getString(R.string.widget_status_skipped), WidgetTheme.inkSecondary)
    }
}

class TodayDosesWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TodayDosesGlanceWidget()
}
