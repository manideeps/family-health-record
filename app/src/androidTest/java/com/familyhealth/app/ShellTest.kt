package com.familyhealth.app

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.model.CaptureMode
import com.familyhealth.app.ui.FamilyHealthApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** DESIGN-V3 slice 2b: four tabs, a top bar with the person switcher, Capture and Settings, and no More. */
class ShellTest {
    @get:Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule(order = 0) val closeDatabase = closeAfterComposition { database }
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository
    private val captures = mutableListOf<CaptureMode>()
    private val tabs = listOf("nav_today", "nav_medicines", "nav_records", "nav_family")

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "shell-ui", "Shell UI")
        repository.initialize()
    }

    @Test fun theFourTabsExistAndTheOldOnesAreGone() {
        showApp()
        tabs.forEach { compose.onNodeWithTag(it).assertIsDisplayed() }
        listOf("nav_people", "nav_documents", "nav_more").forEach { compose.onAllNodesWithTag(it).assertCountEquals(0) }
        compose.onAllNodesWithText("More").assertCountEquals(0)
    }

    @Test fun captureSettingsAndSwitcherAreInTheTopBarOnEveryTab() {
        showApp()
        tabs.forEach { tab ->
            compose.onNodeWithTag(tab).performClick()
            compose.waitForIdle()
            compose.onNodeWithTag("capture_action").assertIsDisplayed()
            compose.onNodeWithTag("settings_action").assertIsDisplayed()
            compose.onNodeWithTag("person_switcher").assertIsDisplayed()
        }
        // A detail screen draws its own bar: the shell bars are hidden.
        compose.onNodeWithTag("settings_action").performClick()
        compose.onAllNodesWithTag("capture_action").assertCountEquals(0)
        compose.onAllNodesWithTag("person_switcher").assertCountEquals(0)
    }

    @Test fun captureOpensTheScannerForTheSelectedPerson() {
        val person = runBlocking { repository.healthState.first().people.last() }
        runBlocking { repository.selectPerson(person.id) }
        showApp()
        compose.onNodeWithTag("nav_records").performClick()
        compose.onNodeWithTag("capture_action").performClick()
        compose.waitForIdle()
        assertEquals(listOf(CaptureMode(person.id)), captures)
        runBlocking { repository.selectPerson(null) }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Everyone").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("capture_action").performClick()
        compose.waitForIdle()
        assertEquals(CaptureMode(null), captures.last())
    }

    @Test fun thePersonSwitcherChangesTheScopeAndEveryoneClearsIt() {
        val people = runBlocking { repository.healthState.first().people }
        runBlocking { repository.selectPerson(null) }
        showApp()
        compose.onNodeWithText("Everyone").assertIsDisplayed()

        val target = people[1]
        compose.onNodeWithTag("person_switcher").performClick()
        compose.onNodeWithTag("person_option_${target.id}").performClick()
        compose.waitUntil(10_000) { selectedPersonId() == target.id }
        compose.onNodeWithTag("person_switcher").assertIsDisplayed()
        compose.onAllNodesWithText(target.name).assertCountAtLeastOne()

        compose.onNodeWithTag("person_switcher").performClick()
        compose.onNodeWithTag("person_option_everyone").performClick()
        compose.waitUntil(10_000) { selectedPersonId() == null }
        assertNull(selectedPersonId())
        compose.onNodeWithText("Everyone").assertIsDisplayed()
    }

    @Test fun thePickerClosesAfterAChoice() {
        val people = runBlocking { repository.healthState.first().people }
        showApp()
        compose.onNodeWithTag("person_switcher").performClick()
        compose.onNodeWithTag("person_option_everyone").assertIsDisplayed()
        compose.onNodeWithTag("person_option_${people.first().id}").performClick()
        compose.waitUntil(10_000) { selectedPersonId() == people.first().id }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("person_option_everyone").fetchSemanticsNodes().isEmpty() }
    }

    @Test fun settingsOpensFromTheGearAndHoldsLabAliases() {
        showApp()
        compose.onNodeWithTag("settings_action").performClick()
        compose.onNodeWithTag("settings_change_history").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("settings_lab_aliases").performScrollTo().performClick()
        compose.onNodeWithTag("lab_alias_add").assertIsDisplayed()
    }

    @Test fun everyFormerMoreDestinationIsStillReachable() {
        runBlocking { repository.selectPerson(repository.healthState.first().people.first().id) } // Summary and Emergency need a person
        showApp()
        // Records: Backfill, Review queue, Health events, Bills and claims, Documents.
        fromRecords("records_backfill", "backfill_capture")
        fromRecords("records_review_queue", "review_queue")
        fromRecords("records_events") { compose.onNodeWithText("Add health event").assertExists() }
        fromRecords("records_bills") { compose.onNodeWithText("Track spend and insurance claim status").assertExists() }
        fromRecords("records_documents", "documents_search")
        // Family: the Directory is a household row; the Emergency card, Summary for the doctor (and Allergies, Diary) are the person hub's rows.
        fromFamily("Doctor and facility directory", "directory_add_doctor")
        fromHub("hub_emergency") { compose.onNodeWithText("Keep this concise and current").assertExists() }
        fromHub("hub_summary") { compose.onNodeWithText("Visit summary").assertExists() }
        // Settings: the gear opens it and Lab name aliases lives inside.
        compose.onNodeWithTag("nav_family").performClick()
        compose.onNodeWithTag("settings_action").performClick()
        compose.onNodeWithTag("settings_change_history").performScrollTo().assertIsDisplayed()
    }

    @Test fun recordsHoldsEachClinicalAreaOnceAndFamilyDoesNotDuplicateThem() {
        showApp()
        compose.onNodeWithTag("nav_records").performClick()
        listOf("records_documents", "records_labs", "records_visits", "records_vaccines", "records_vitals", "records_events", "records_bills")
            .forEach { compose.onNodeWithTag(it).performScrollTo().assertIsDisplayed() }
        // The Family tab no longer duplicates them (P-6).
        compose.onNodeWithTag("nav_family").performClick()
        listOf("Health events", "Labs", "Vitals", "Visits & readiness", "Vaccines").forEach { compose.onAllNodesWithText(it).assertCountEquals(0) }
        // Nor does it list the per-person rows: they live in each person's hub.
        listOf("Emergency card", "Summary for the doctor").forEach { compose.onAllNodesWithText(it).assertCountEquals(0) }
        compose.onNodeWithText("Doctor and facility directory").performScrollTo().assertIsDisplayed()
    }

    private fun fromRecords(rowTag: String, expectedTag: String) = fromRecords(rowTag) { compose.onNodeWithTag(expectedTag).assertExists() }

    private fun fromRecords(rowTag: String, check: () -> Unit) {
        compose.onNodeWithTag("nav_records").performClick()
        compose.onNodeWithTag(rowTag).performScrollTo().performClick()
        compose.waitForIdle()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("nav_today").fetchSemanticsNodes().isEmpty() }
        check()
        pressBack()
        compose.onNodeWithTag("nav_records").assertIsDisplayed()
    }

    private fun fromFamily(rowText: String, expectedTag: String) = fromFamily(rowText) { compose.onNodeWithTag(expectedTag).assertExists() }

    private fun fromFamily(rowText: String, check: () -> Unit) {
        compose.onNodeWithTag("nav_family").performClick()
        compose.onNodeWithText(rowText).performScrollTo().performClick()
        compose.waitForIdle()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("nav_today").fetchSemanticsNodes().isEmpty() }
        check()
        pressBack()
        compose.onNodeWithTag("nav_family").assertIsDisplayed()
    }

    /** Family tab, then the first person's hub, then one of its rows; back returns to the hub and then to the tab. */
    private fun fromHub(rowTag: String, check: () -> Unit) {
        val person = runBlocking { repository.healthState.first().people.first() }
        compose.onNodeWithTag("nav_family").performClick()
        compose.onNodeWithTag("family_person_${person.id}").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("person_hub").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(rowTag).performScrollTo().performClick()
        compose.waitForIdle()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("person_hub").fetchSemanticsNodes().isEmpty() }
        check()
        pressBack()
        compose.onNodeWithTag("person_hub").assertIsDisplayed()
        pressBack()
        compose.onNodeWithTag("nav_family").assertIsDisplayed()
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteractionCollection.assertCountAtLeastOne() {
        assertEquals(true, fetchSemanticsNodes().isNotEmpty())
    }

    private fun selectedPersonId() = runBlocking { repository.healthState.first().selectedPersonId }

    private fun pressBack() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun showApp() = compose.setContent {
        FamilyHealthApp(
            repository = repository,
            onCapture = { captures += it },
            onPickFile = {},
            onOpenDocument = {},
            onRequestExtraction = {},
        )
    }
}
