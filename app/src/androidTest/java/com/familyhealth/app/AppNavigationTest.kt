package com.familyhealth.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.model.Appointment
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.DoseAction
import com.familyhealth.app.domain.model.MedicationPlan
import com.familyhealth.app.domain.model.Medicine
import com.familyhealth.app.domain.model.MedicineForm
import com.familyhealth.app.domain.model.ScheduleType
import com.familyhealth.app.domain.repository.DocumentImport
import com.familyhealth.app.domain.repository.DocumentImportResult
import com.familyhealth.app.domain.repository.ExtractionDraftInput
import com.familyhealth.app.domain.repository.LogDose
import com.familyhealth.app.ui.FamilyHealthApp
import com.familyhealth.app.ui.navigation.AppScreen
import com.familyhealth.app.ui.navigation.DetailScreen
import com.familyhealth.app.ui.navigation.TodayRoute
import com.familyhealth.app.ui.navigation.detailDestinations
import com.familyhealth.app.ui.navigation.open
import com.familyhealth.app.ui.navigation.openTab
import com.familyhealth.app.ui.navigation.resetToTab
import com.familyhealth.app.ui.navigation.routeClass
import com.familyhealth.app.ui.navigation.tabDestinations
import com.familyhealth.app.ui.navigation.toRoute
import com.familyhealth.app.widget.WidgetActions
import com.familyhealth.app.widget.WidgetNavigation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** DESIGN-V3 slices 2a/2b: the navigation engine keeps a real back stack across the four tabs (Today, Medicines, Records, Family). */
class AppNavigationTest {
    @get:Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule(order = 0) val closeDatabase = closeAfterComposition { database }
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository
    private var widgetNavigation by mutableStateOf<WidgetNavigation?>(null)
    private val stamp = AuditStamp(1L, 1L, "navigation-ui", "Navigation UI")

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "navigation-ui", "Navigation UI")
        repository.initialize()
    }

    @Test fun backfillReviewReturnsToBackfillAndNotToTheTabRoot() {
        val documentId = runBlocking { backfillDraft() }
        showApp()
        openRecordsRow("records_backfill")
        compose.onNodeWithTag("backfill_capture").assertIsDisplayed()

        compose.waitUntil(10_000) { compose.onAllNodesWithTag("backfill_action_$documentId").fetchSemanticsNodes().isNotEmpty() }
        // The capture card (scan + import) can push the queue below the fold on a small screen.
        compose.onNodeWithTag("backfill_action_$documentId").performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("review_editor").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithTag("backfill_capture").assertCountEquals(0)

        // Review's own guard consumes the first back (editor -> queue, as before); the next one pops to the parent.
        pressBack()
        compose.onNodeWithTag("review_queue").assertExists()
        pressBack()
        compose.onNodeWithTag("backfill_capture").assertIsDisplayed()
        // Details hide the bar; Backfill's parent is the Records tab it was opened from.
        compose.onAllNodesWithTag("nav_records").assertCountEquals(0)
        pressBack()
        compose.onNodeWithTag("nav_records").assertIsDisplayed()
    }

    @Test fun visitSummaryReturnsToNextVisit() {
        runBlocking {
            val person = repository.healthState.first().people.first()
            repository.selectPerson(person.id)
            repository.upsertAppointment(Appointment(id = "nav-visit", personId = person.id, date = LocalDate.now().plusDays(30).toString(), audit = stamp))
        }
        showApp()
        openRecordsRow("records_visits")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("next_visit_summary").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("next_visit_summary").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("visit_summary").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithTag("next_visit_summary").assertCountEquals(0)

        pressBack()
        compose.onNodeWithTag("next_visit_summary").assertIsDisplayed()
        compose.onAllNodesWithTag("visit_summary").assertCountEquals(0)
    }

    @Test fun switchingTabsNeverChangesTheSelectedPerson() {
        val selected = runBlocking {
            val second = repository.healthState.first().people[1]
            repository.selectPerson(second.id)
            second.id
        }
        showApp()
        for (tag in listOf("nav_family", "nav_records", "nav_medicines", "nav_today", "nav_medicines", "nav_family")) {
            compose.onNodeWithTag(tag).performClick()
            compose.waitForIdle()
            assertEquals(selected, runBlocking { repository.healthState.first().selectedPersonId })
        }
        // The same taps really do switch screens (the creation FAB follows the tab derived from the back stack).
        compose.onNodeWithTag("nav_medicines").performClick()
        compose.onNodeWithText("Add medicine").assertIsDisplayed()
        compose.onNodeWithTag("nav_family").performClick()
        compose.onNodeWithText("Add person").assertIsDisplayed()
        compose.onNodeWithTag("nav_records").performClick()
        compose.onAllNodesWithText("Add person").assertCountEquals(0)
        compose.onAllNodesWithText("Add medicine").assertCountEquals(0)
    }

    @Test fun emergencyWidgetTargetOpensEmergencyAndTodayTargetReturnsToToday() {
        showApp()
        widgetNavigation = WidgetNavigation(WidgetActions.TARGET_EMERGENCY, null)
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Emergency card").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(5_000) { widgetNavigation == null }
        compose.onAllNodesWithTag("nav_today").assertCountEquals(0)
        // Emergency's parent is the Family tab (the old People tab).
        pressBack()
        compose.onNodeWithText("Add person").assertIsDisplayed()

        openRecordsRow("records_backfill")
        compose.onNodeWithTag("backfill_capture").assertIsDisplayed()
        widgetNavigation = WidgetNavigation(WidgetActions.TARGET_TODAY, null)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("backfill_capture").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("nav_today").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("Today").fetchSemanticsNodes().size >= 2) // heading + tab label
    }

    @Test fun doseTargetOpensTodayOnThatDoseAndLeavesTheScopeAlone() {
        val slot = seedDose("nav-dose-a", "Me", "Aspirin 75 mg")
        val scopeBefore = runBlocking { repository.healthState.first().selectedPersonId }
        showApp()
        widgetNavigation = doseNavigation("nav-dose-a", slot)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("today_focus_nav-dose-a").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(5_000) { widgetNavigation == null }
        compose.onNodeWithTag("today_focus_nav-dose-a").assertIsDisplayed()
        compose.onNodeWithTag("nav_today").assertIsDisplayed()
        assertEquals(scopeBefore, runBlocking { repository.healthState.first().selectedPersonId })
    }

    @Test fun doseTargetShowsAnotherPersonsDoseWithoutSwitchingTheHouseholdScope() {
        val slot = seedDose("nav-dose-me", "Me", "Aspirin 75 mg")
        val child = runBlocking {
            val person = repository.healthState.first().people.first { it.name == "Child" }
            repository.selectPerson(person.id)
            person.id
        }
        showApp()
        widgetNavigation = doseNavigation("nav-dose-me", slot)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("today_focus_nav-dose-me").fetchSemanticsNodes().isNotEmpty() }
        // The dose belongs to someone outside the scope, so it is pinned in its own section; the scope itself is untouched.
        compose.onNodeWithTag("today_focus_section").assertIsDisplayed()
        compose.onNodeWithTag("today_focus_nav-dose-me").assertIsDisplayed()
        assertEquals(child, runBlocking { repository.healthState.first().selectedPersonId })
        compose.onNodeWithTag("today_focus_hide").performClick()
        compose.onAllNodesWithTag("today_focus_section").assertCountEquals(0)
    }

    @Test fun doseTargetForAnAlreadyLoggedDoseExpandsTheTakenListAndSaysSo() {
        val slot = seedDose("nav-dose-logged", "Me", "Aspirin 75 mg")
        seedDose("nav-dose-pending", "Me", "Folic acid 5 mg", hour = 23)
        runBlocking {
            repository.logDose(LogDose("nav-dose-logged", slot, System.currentTimeMillis(), DoseAction.TAKEN, 1.0, "Test", idempotencyKey = "nav-logged"))
        }
        showApp()
        widgetNavigation = doseNavigation("nav-dose-logged", slot)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("today_focus_nav-dose-logged").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("today_logged_nav-dose-logged_$slot").assertExists()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("was already logged", substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun doseTargetForADoseThatNoLongerExistsSaysSo() {
        showApp()
        widgetNavigation = doseNavigation("stopped-plan", System.currentTimeMillis())
        compose.waitUntil(10_000) { compose.onAllNodesWithText("This dose is no longer scheduled").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("nav_today").assertIsDisplayed()
    }

    @Test fun aMalformedDoseTargetStillOpensToday() {
        showApp()
        widgetNavigation = WidgetNavigation(WidgetActions.TARGET_DOSE, null, planId = "", scheduledAt = null)
        compose.waitUntil(5_000) { widgetNavigation == null }
        compose.onNodeWithTag("nav_today").assertIsDisplayed()
        compose.onAllNodesWithText("This dose is no longer scheduled").assertCountEquals(0)
    }

    @Test fun aSecondDoseTargetReplacesTheFirstAndLeavesOpenScreens() {
        val first = seedDose("nav-dose-first", "Me", "Aspirin 75 mg")
        val second = seedDose("nav-dose-second", "Me", "Folic acid 5 mg", hour = 23)
        showApp()
        widgetNavigation = doseNavigation("nav-dose-first", first)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("today_focus_nav-dose-first").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(5_000) { widgetNavigation == null }

        // Like onNewIntent: the app is somewhere else when the next tap arrives.
        openRecordsRow("records_backfill")
        compose.onNodeWithTag("backfill_capture").assertIsDisplayed()
        widgetNavigation = doseNavigation("nav-dose-second", second)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("today_focus_nav-dose-second").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithTag("backfill_capture").assertCountEquals(0)
        compose.onAllNodesWithTag("today_focus_nav-dose-first").assertCountEquals(0)
    }

    @Test fun widgetTargetSetBeforeFirstCompositionIsAppliedOnceTheGraphExists() {
        widgetNavigation = WidgetNavigation(WidgetActions.TARGET_EMERGENCY, null)
        showApp()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Emergency card").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun backStackSurvivesSavedStateRestoration() {
        val tester = StateRestorationTester(compose)
        tester.setContent { AppContent() }
        openRecordsRow("records_backfill")
        compose.onNodeWithTag("backfill_capture").assertIsDisplayed()

        tester.emulateSavedInstanceStateRestore()

        compose.waitUntil(10_000) { compose.onAllNodesWithTag("backfill_capture").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("backfill_capture").assertIsDisplayed()
        pressBack()
        compose.onNodeWithTag("nav_records").assertIsDisplayed()
    }

    @Test fun everyDetailRouteIsRegisteredAndResolvesToItsOwnDestination() {
        val nav = showBareGraph()
        val details = listOf(
            DetailScreen.Documents, DetailScreen.ReviewQueue, DetailScreen.ReviewDocument("doc"), DetailScreen.Backfill(), DetailScreen.NextVisit(),
            DetailScreen.VisitSummary("visit"), DetailScreen.Labs(), DetailScreen.Growth(), DetailScreen.Vitals(), DetailScreen.Vaccines(),
            DetailScreen.Fever(), DetailScreen.HealthProfile(), DetailScreen.Diary(), DetailScreen.Bills, DetailScreen.Emergency(),
            DetailScreen.Summary(), DetailScreen.PersonHub("person"), DetailScreen.Settings, DetailScreen.Directories, DetailScreen.LabAliases, DetailScreen.Events,
        )
        AppScreen.entries.forEach { tab ->
            compose.runOnUiThread { nav.openTab(tab) }
            compose.waitForIdle()
            assertTrue("$tab has no destination", nav.currentDestination?.hasRoute(tab.routeClass) == true)
        }
        details.forEach { detail ->
            compose.runOnUiThread { nav.open(detail) }
            compose.waitForIdle()
            assertTrue("$detail has no destination", nav.currentDestination?.hasRoute(detail.toRoute()::class) == true)
        }
    }

    @Test fun tabStacksStayFlatAndWidgetResetsDiscardOpenScreens() {
        val nav = showBareGraph()
        fun screens() = nav.currentBackStack.value.filter { it.destination !is NavGraph }.map { it.destination }
        fun run(block: () -> Unit) { compose.runOnUiThread(block); compose.waitForIdle() }

        run { nav.openTab(AppScreen.Family) }
        run { nav.openTab(AppScreen.Family) }
        run { nav.openTab(AppScreen.Medicines) }
        assertEquals(2, screens().size) // Today + Medicines: tabs replace each other, never stack

        run { nav.open(DetailScreen.Emergency()) }
        run { nav.resetToTab(AppScreen.Today) }
        assertEquals(1, screens().size)
        assertTrue(screens().single().hasRoute(AppScreen.Today.routeClass))

        run { nav.openTab(AppScreen.Records) }
        run { nav.open(DetailScreen.Backfill()) }
        run { nav.resetToTab(AppScreen.Family) }
        assertEquals(2, screens().size)
        assertTrue(screens().last().hasRoute(AppScreen.Family.routeClass))
        run { nav.open(DetailScreen.Emergency()) }
        assertEquals(3, screens().size)
        run { nav.popBackStack() }
        assertTrue(screens().last().hasRoute(AppScreen.Family.routeClass))
    }

    private fun showBareGraph(): NavHostController {
        lateinit var nav: NavHostController
        compose.setContent {
            nav = rememberNavController()
            NavHost(nav, startDestination = TodayRoute) {
                tabDestinations { Box {} }
                detailDestinations { Box {} }
            }
        }
        compose.waitForIdle()
        return nav
    }

    private fun showApp() = compose.setContent { AppContent() }

    @Composable private fun AppContent() = FamilyHealthApp(
        repository = repository,
        onCapture = {},
        onPickFile = {},
        onOpenDocument = {},
        onRequestExtraction = {},
        widgetNavigation = widgetNavigation,
        onWidgetNavigationHandled = { widgetNavigation = null },
    )

    private fun doseNavigation(planId: String, scheduledAt: Long) =
        WidgetNavigation(WidgetActions.TARGET_DOSE, null, planId = planId, scheduledAt = scheduledAt)

    /** A daily plan for [personName] with one slot today at [hour]:00 (any time of day shows on Today); returns the slot's epoch millis. */
    private fun seedDose(planId: String, personName: String, label: String, hour: Int = 6): Long = runBlocking {
        val person = repository.healthState.first().people.first { it.name == personName }
        repository.upsertMedicine(Medicine("med-$planId", salt = label, strength = "1 mg", form = MedicineForm.TABLET, unitPerDose = "tablet", audit = stamp))
        repository.upsertMedicationPlan(
            MedicationPlan(
                planId, person.id, medicineId = "med-$planId", label = label, doseAmount = 1.0, doseUnit = "tablet",
                scheduleType = ScheduleType.DAILY, times = listOf("%02d:00".format(hour)),
                startDate = LocalDate.now().minusDays(7).toString(), audit = stamp,
            ),
        )
        LocalDate.now().atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    private fun openRecordsRow(tag: String) {
        compose.onNodeWithTag("nav_records").performClick()
        compose.onNodeWithTag(tag).performScrollTo().performClick()
    }

    private fun pressBack() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private suspend fun backfillDraft(): String {
        val document = (repository.importDocument(
            DocumentImport(
                personId = repository.healthState.first().people.first().id,
                type = DocumentType.PRESCRIPTION,
                title = "Navigation backfill record",
                documentDate = "2025-03-10",
                source = DocumentSource.FILE_PICKER,
                isBackfill = true,
                originalMimeType = "application/pdf",
                originalBytes = testPdf("navigation backfill"),
            ),
        ) as DocumentImportResult.Imported).document
        repository.storeExtractionDraft(
            ExtractionDraftInput(
                document.id, "test", promptVersion = "test",
                rawJson = "{\"documentDate\":{\"value\":\"2025-03-10\"},\"patientNameMatches\":\"true\",\"medicines\":[],\"results\":[]}",
            ),
        )
        return document.id
    }
}
