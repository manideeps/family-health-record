package com.familyhealth.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.model.*
import com.familyhealth.app.ui.FamilyHealthTheme
import com.familyhealth.app.ui.HealthEventsScreen
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class HealthEventsUiTest {
    @get:Rule(order = 1) val compose = createComposeRule()
    @get:Rule(order = 0) val closeDatabase = closeAfterComposition { database }
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository
    private var capture: CaptureMode? = null

    @Before fun setup() {
        runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "test", "Test")
        repository.initialize()
        repository.selectPerson(repository.healthState.first().people.first().id)
        }
    }

    /**
     * [host] is `compose::setContent` by default; a restoration test passes the tester's. The screen starts from the loaded
     * state, so a recreated screen has its data on the first frame, as it does after a real rotation.
     */
    private fun show(host: (@Composable () -> Unit) -> Unit = { compose.setContent(it) }) {
        val loaded = runBlocking { repository.healthState.first() }
        host {
            val state by repository.healthState.collectAsState(loaded)
            FamilyHealthTheme { HealthEventsScreen(state, repository, {}, { capture = it }, {}, {}, {}) }
        }
    }

    @Test fun createsHistoricalSurgeryAndCaptureKeepsPatientAndEvent() {
        show()
        compose.onNodeWithTag("events_add").performClick()
        compose.onNodeWithTag("event_title").performScrollTo().performTextInput("Historical surgery")
        compose.onNodeWithTag("event_start").performScrollTo().performTextReplacement("2024-01-10")
        compose.onNodeWithTag("event_save").performClick()
        compose.waitUntil(5_000) { runBlocking { repository.healthState.first().events.isNotEmpty() } }
        // The repository has the event before Room's flow redraws the screen; wait for the button itself.
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("event_capture").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("event_capture").performScrollTo().performClick()
        val state = runBlocking { repository.healthState.first() }
        assertEquals(state.events.single().id, capture?.episodeId)
        assertEquals(state.selectedPersonId, capture?.personId)
        assertTrue(capture?.isBackfill == true)
        assertTrue(state.activePlans.isEmpty())
    }

    // ---------- DESIGN-V3 slice 6: the editor is a FormSheet and survives recreation ----------

    @Test fun editorSheetKeepsItsTypedTitleAcrossRecreationAndSavesOnce() {
        val tester = StateRestorationTester(compose)
        show(host = { tester.setContent(it) })

        compose.onNodeWithTag("events_add").performClick()
        compose.onNodeWithTag("event_title").performScrollTo().performTextInput("Appendix surgery")
        compose.onNodeWithTag("event_start").performScrollTo().performTextReplacement("2024-03-02")
        tester.emulateSavedInstanceStateRestore()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("event_title").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("event_title").assertTextContains("Appendix surgery")
        compose.onNodeWithTag("event_start").performScrollTo().assertTextContains("2024-03-02")

        // Save is pinned below the sheet's scrolling fields, so it is always on screen and has no scroll parent.
        compose.onNodeWithTag("event_save").performClick()
        compose.waitUntil(5_000) { runBlocking { repository.healthState.first().events.isNotEmpty() } }
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("event_title").fetchSemanticsNodes().isEmpty() }
        val events = runBlocking { repository.healthState.first().events }
        assertEquals(1, events.size)
        assertEquals("Appendix surgery", events.single().title)
        assertEquals("2024-03-02", events.single().startDate)
    }
}
