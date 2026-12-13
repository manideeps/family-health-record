package com.familyhealth.app

import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.compose.foundation.layout.Box
import androidx.test.core.app.ApplicationProvider
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentStatus
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.MedicationPlan
import com.familyhealth.app.domain.model.Medicine
import com.familyhealth.app.domain.model.MedicineForm
import com.familyhealth.app.domain.model.ScheduleType
import com.familyhealth.app.domain.repository.DocumentImport
import com.familyhealth.app.domain.repository.DocumentImportResult
import com.familyhealth.app.domain.repository.ExtractionDraftInput
import com.familyhealth.app.domain.review.ReviewedExtractionMapper
import com.familyhealth.app.ui.FamilyHealthApp
import com.familyhealth.app.ui.FamilyHealthTheme
import com.familyhealth.app.ui.ReviewScreen
import com.familyhealth.app.ui.navigation.DetailScreen
import com.familyhealth.app.ui.navigation.EmergencyRoute
import com.familyhealth.app.ui.navigation.LabsRoute
import com.familyhealth.app.ui.navigation.TodayRoute
import com.familyhealth.app.ui.navigation.detailDestinations
import com.familyhealth.app.ui.navigation.open
import com.familyhealth.app.ui.navigation.tabDestinations
import com.familyhealth.app.widget.WidgetActions
import com.familyhealth.app.widget.WidgetNavigation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate

/** DESIGN-V3 section 4, "Person scope model": person-only screens never read or move the household scope. */
class PersonScopeTest {
    @get:Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule(order = 0) val closeDatabase = closeAfterComposition { database }
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository
    private var widgetNavigation by mutableStateOf<WidgetNavigation?>(null)

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "person-scope", "Person scope")
        repository.initialize()
    }

    @Test fun rememberScopedPersonPersistsIgnoresUnknownPeopleAndNeverMovesTheScope() = runBlocking {
        val (a, b) = repository.healthState.first().people
        repository.selectPerson(a.id)
        assertNull(repository.healthState.first().lastScopedPersonId)

        repository.rememberScopedPerson("no-such-person")
        assertNull(repository.healthState.first().lastScopedPersonId)

        repository.rememberScopedPerson(b.id)
        val state = repository.healthState.first()
        assertEquals(b.id, state.lastScopedPersonId)
        assertEquals(a.id, state.selectedPersonId)

        repository.softDeletePerson(b.id)
        assertNull(repository.healthState.first().lastScopedPersonId)
    }

    @Test fun everyoneOpensLabsOnTheLastScopedPersonAndSwitchingInsideLeavesTheScopeAlone() {
        val (a, b) = runBlocking { repository.healthState.first().people }
        runBlocking { repository.selectPerson(null); repository.rememberScopedPerson(b.id) }
        showApp()

        openRecordsRow("records_labs")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("nav_today").fetchSemanticsNodes().isEmpty() }
        chip(b.name).assertIsSelected()

        chip(a.name).performClick()
        chip(a.name).assertIsSelected()
        compose.waitUntil(10_000) { stored().lastScopedPersonId == a.id }
        assertNull(stored().selectedPersonId)
    }

    @Test fun everyoneOpensTheMedicinesTabOnTheLastScopedPersonAndItsChipsLeaveTheScopeAlone() {
        val (a, b) = runBlocking { repository.healthState.first().people }
        runBlocking { repository.selectPerson(null); repository.rememberScopedPerson(b.id) }
        showApp()

        compose.onNodeWithTag("nav_medicines").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("medicines_screen").fetchSemanticsNodes().isNotEmpty() }
        chip(b.name).assertIsSelected()

        chip(a.name).performClick()
        chip(a.name).assertIsSelected()
        compose.waitUntil(10_000) { stored().lastScopedPersonId == a.id }
        assertNull(stored().selectedPersonId)
    }

    @Test fun aSelectedPersonWinsOverTheLastScopedPersonOnPersonOnlyScreens() {
        val (a, b) = runBlocking { repository.healthState.first().people }
        runBlocking {
            savePlan("scope-plan-a", a.id, "Plan for A")
            savePlan("scope-plan-b", b.id, "Plan for B")
            repository.rememberScopedPerson(b.id); repository.selectPerson(a.id)
        }
        showApp()

        compose.onNodeWithTag("nav_medicines").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("medicines_screen").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Plan for A").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(compose.onAllNodesWithText("Plan for B").fetchSemanticsNodes().isEmpty())
        // Under a single-person scope the top bar names the person, so the screen shows no chips of its own.
        assertTrue(compose.onAllNodesWithTag("medicines_person_chips").fetchSemanticsNodes().isEmpty())
        assertEquals(a.id, stored().selectedPersonId)
    }

    private suspend fun savePlan(id: String, personId: String, label: String) {
        val audit = AuditStamp(1L, 1L, "person-scope", "Person scope")
        repository.upsertMedicine(Medicine("medicine-$id", salt = label, strength = "1 mg", form = MedicineForm.TABLET, unitPerDose = "tablet", audit = audit))
        repository.upsertMedicationPlan(MedicationPlan(
            id = id, personId = personId, medicineId = "medicine-$id", label = label, doseAmount = 1.0, doseUnit = "tablet",
            scheduleType = ScheduleType.DAILY, times = listOf("08:00"), startDate = LocalDate.now().minusDays(15).toString(), audit = audit,
        ))
    }

    @Test fun emergencyWidgetOpensTheWidgetsPersonWithoutChangingTheSelectedPerson() {
        val (a, b) = runBlocking { repository.healthState.first().people }
        runBlocking { repository.selectPerson(a.id) }
        showApp()

        widgetNavigation = WidgetNavigation(WidgetActions.TARGET_EMERGENCY, b.id)
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Emergency card").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(10_000) { compose.onAllNodesWithText(b.name).fetchSemanticsNodes().isNotEmpty() }
        // The screen lists everyone as chips (its own switcher), but only the widget's person is selected.
        chip(b.name).assertIsSelected()
        compose.waitUntil(5_000) { widgetNavigation == null }
        assertEquals(a.id, stored().selectedPersonId)
    }

    @Test fun vaccinesTargetOpensThatPersonsVaccinesWithoutChangingTheSelectedPerson() {
        val (a, b) = runBlocking { repository.healthState.first().people }
        runBlocking { repository.selectPerson(a.id) }
        showApp()

        widgetNavigation = WidgetNavigation(WidgetActions.TARGET_VACCINES, b.id)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("vaccines_list").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(5_000) { widgetNavigation == null }
        // The screen opens on the reminder's person; the household scope stays as the user left it.
        assertTrue(compose.onAllNodesWithText(b.name, substring = true).fetchSemanticsNodes().isNotEmpty())
        assertEquals(a.id, stored().selectedPersonId)
    }

    @Test fun vaccinesTargetForAnUnknownPersonStillOpensVaccines() {
        runBlocking { repository.selectPerson(null) }
        showApp()

        widgetNavigation = WidgetNavigation(WidgetActions.TARGET_VACCINES, "removed-person")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("vaccines_list").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(5_000) { widgetNavigation == null }
        assertNull(stored().selectedPersonId)
    }

    @Test fun tabSwitchesNeverChangeTheScopeOrTheLastScopedPerson() {
        val (_, b) = runBlocking { repository.healthState.first().people }
        runBlocking { repository.selectPerson(null); repository.rememberScopedPerson(b.id) }
        showApp()
        for (tag in listOf("nav_family", "nav_records", "nav_medicines", "nav_today", "nav_medicines", "nav_family")) {
            compose.onNodeWithTag(tag).performClick()
            compose.waitForIdle()
            assertNull(stored().selectedPersonId)
            assertEquals(b.id, stored().lastScopedPersonId)
        }
    }

    @Test fun personOnlyRoutesCarryThePersonAsAnArgument() {
        lateinit var nav: androidx.navigation.NavHostController
        compose.setContent {
            nav = rememberNavController()
            NavHost(nav, startDestination = TodayRoute) {
                tabDestinations { Box {} }
                detailDestinations { Box {} }
            }
        }
        compose.waitForIdle()

        compose.runOnUiThread { nav.open(DetailScreen.Labs(), defaultPersonId = "resolved") }
        compose.waitForIdle()
        assertEquals("resolved", nav.currentBackStackEntry!!.toRoute<LabsRoute>().personId)

        compose.runOnUiThread { nav.open(DetailScreen.Emergency("explicit"), defaultPersonId = "resolved") }
        compose.waitForIdle()
        assertEquals("explicit", nav.currentBackStackEntry!!.toRoute<EmergencyRoute>().personId)
    }

    @Test fun reviewFilesRecordsUnderTheDocumentOwnerNotTheSelectedPerson() {
        val (a, b) = runBlocking { repository.healthState.first().people }
        val document = runBlocking { addVerifiedLabDraft(a.id) }
        runBlocking { repository.selectPerson(b.id) }
        compose.setContent {
            val state by repository.healthState.collectAsState(HealthState())
            FamilyHealthTheme {
                ReviewScreen(
                    state, {}, repository, rememberCoroutineScope(), androidx.compose.material3.SnackbarHostState(),
                    onOpenDocument = {}, onRequestExtraction = {}, initialDocumentId = document.id,
                )
            }
        }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("review_editor").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("review_patient_check").performScrollTo().performClick()
        compose.onNodeWithTag("review_confirm").performClick()
        compose.waitUntil(10_000) { stored().documents.any { it.id == document.id && it.status == DocumentStatus.CONFIRMED } }

        val state = stored()
        assertTrue(state.labReports.isNotEmpty())
        assertTrue(state.recentLabs.isNotEmpty())
        assertTrue(state.labReports.all { it.personId == a.id })
        assertTrue(state.recentLabs.all { it.personId == a.id })
        assertEquals(a.id, state.documents.single { it.id == document.id }.personId)
        assertEquals(b.id, state.selectedPersonId)
    }

    private fun openRecordsRow(tag: String) {
        compose.onNodeWithTag("nav_records").performClick()
        compose.onNodeWithTag(tag).performScrollTo().performClick()
    }

    private fun chip(name: String) = compose.onNode(hasText(name) and isSelectable())

    private fun stored() = runBlocking { repository.healthState.first() }

    private fun showApp() = compose.setContent {
        FamilyHealthApp(
            repository = repository,
            onCapture = {},
            onPickFile = {},
            onOpenDocument = {},
            onRequestExtraction = {},
            widgetNavigation = widgetNavigation,
            onWidgetNavigationHandled = { widgetNavigation = null },
        )
    }

    private suspend fun addVerifiedLabDraft(personId: String): HealthDocument {
        val document = (repository.importDocument(
            DocumentImport(
                personId, DocumentType.LAB_REPORT, "Scope review lab", "2026-09-16", source = DocumentSource.FILE_PICKER,
                isBackfill = false, originalMimeType = "application/pdf", originalBytes = testPdf("person scope review"),
            ),
        ) as DocumentImportResult.Imported).document
        val draft = repository.storeExtractionDraft(ExtractionDraftInput(document.id, "test", promptVersion = "test", rawJson = LAB_JSON))
        val parsed = ReviewedExtractionMapper.parse(requireNotNull(repository.getReviewDraft(document.id)))
        repository.saveReviewCorrection(
            draft.id,
            ReviewedExtractionMapper.draftJson(parsed.copy(labResults = parsed.labResults.map { it.copy(verified = true) })),
        )
        return document
    }

    private companion object {
        const val LAB_JSON = """{"documentDate":{"value":"2026-09-16"},"patientNameMatches":"true","medicines":[],"results":[{"testNameVerbatim":"ALT","catalogCode":"ALT","valueNumber":30,"unitVerbatim":"U/L","refLow":0,"refHigh":40,"confidence":0.9}]}"""
    }
}
