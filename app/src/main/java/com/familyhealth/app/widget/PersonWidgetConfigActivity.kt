package com.familyhealth.app.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.familyhealth.app.HealthApplication
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.platform.WidgetPreferencesStore
import com.familyhealth.app.ui.FamilyHealthTheme
import com.familyhealth.app.ui.OutlineButton
import kotlinx.coroutines.launch

abstract class PersonWidgetConfigActivity : ComponentActivity() {
    protected abstract fun savePerson(store: WidgetPreferencesStore, appWidgetId: Int, personId: String)
    protected abstract suspend fun updateWidget(appWidgetId: Int)
    protected abstract fun title(): String

    /**
     * Redraws the widget being configured. A widget that is still being placed is not yet among `getGlanceIds`, so look
     * it up by its app widget id; otherwise it would show "Choose a person" until the next data change.
     */
    protected suspend fun refresh(appWidgetId: Int, update: suspend (GlanceId) -> Unit) {
        val id = runCatching { GlanceAppWidgetManager(this).getGlanceIdBy(appWidgetId) }.getOrNull()
        if (id != null) update(id) else HomeWidgetUpdater.requestUpdate(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val appWidgetId = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        setResult(Activity.RESULT_CANCELED)
        val repository = (application as HealthApplication).repository
        setContent {
            val scope = rememberCoroutineScope()
            val state by repository.healthState.collectAsStateWithLifecycle(initialValue = HealthState())
            var ready by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                repository.initialize()
                ready = true
            }
            FamilyHealthTheme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    Column(
                        Modifier
                            .padding(16.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(title())
                        if (!ready) Text("Loading people…")
                        else if (state.people.isEmpty()) Text("Add a person in the app before placing this widget.")
                        else state.people.forEach { person ->
                            OutlineButton(person.name, Modifier.fillMaxWidth()) {
                                scope.launch {
                                    val store = WidgetPreferencesStore(this@PersonWidgetConfigActivity)
                                    savePerson(store, appWidgetId, person.id)
                                    updateWidget(appWidgetId)
                                    setResult(
                                        Activity.RESULT_OK,
                                        Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId),
                                    )
                                    finish()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

class TodayDosesWidgetConfigActivity : PersonWidgetConfigActivity() {
    override fun title() = "Show today's doses for"
    override fun savePerson(store: WidgetPreferencesStore, appWidgetId: Int, personId: String) =
        store.setTodayDosesPerson(appWidgetId, personId)
    override suspend fun updateWidget(appWidgetId: Int) = refresh(appWidgetId) { TodayDosesGlanceWidget().update(this, it) }
}

class EmergencyCardWidgetConfigActivity : PersonWidgetConfigActivity() {
    override fun title() = "Show emergency card for"
    override fun savePerson(store: WidgetPreferencesStore, appWidgetId: Int, personId: String) =
        store.setEmergencyPerson(appWidgetId, personId)
    override suspend fun updateWidget(appWidgetId: Int) = refresh(appWidgetId) { EmergencyCardGlanceWidget().update(this, it) }
}
