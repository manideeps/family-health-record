package com.familyhealth.app.widget

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidgetManager
import com.familyhealth.app.HealthApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

object HomeWidgetUpdater {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun requestUpdate(context: Context) {
        val appContext = context.applicationContext
        scope.launch {
            val manager = GlanceAppWidgetManager(appContext)
            manager.getGlanceIds(TodayDosesGlanceWidget::class.java).forEach { id ->
                TodayDosesGlanceWidget().update(appContext, id)
            }
            manager.getGlanceIds(QuickCaptureGlanceWidget::class.java).forEach { id ->
                QuickCaptureGlanceWidget().update(appContext, id)
            }
            manager.getGlanceIds(EmergencyCardGlanceWidget::class.java).forEach { id ->
                EmergencyCardGlanceWidget().update(appContext, id)
            }
        }
    }

    /** Redraws every Today's doses widget now; the widget callbacks call this after they log or undo a dose. */
    suspend fun updateTodayDoses(context: Context) {
        val appContext = context.applicationContext
        GlanceAppWidgetManager(appContext).getGlanceIds(TodayDosesGlanceWidget::class.java).forEach { id ->
            TodayDosesGlanceWidget().update(appContext, id)
        }
    }

    fun requestUpdateFromApplication(application: HealthApplication) = requestUpdate(application)
}
