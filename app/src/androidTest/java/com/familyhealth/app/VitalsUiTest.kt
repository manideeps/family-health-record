package com.familyhealth.app

import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.Doctor
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentStatus
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.GlucoseContext
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.Visit
import com.familyhealth.app.domain.model.Vital
import com.familyhealth.app.domain.model.VitalType
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.ui.FamilyHealthTheme
import com.familyhealth.app.ui.HistoryRestoreHost
import com.familyhealth.app.ui.LocalHistoryRestore
import com.familyhealth.app.ui.VitalsScreen
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** DESIGN-V3 slice 6: Vitals on the kit (a worded blood-pressure chart, an add-reading sheet that survives recreation). */
class VitalsUiTest {
    @get:Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule(order = 0) val closeDatabase = closeAfterComposition { database }
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository
    private lateinit var personId: String

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "vitals-ui", "Vitals UI")
        repository.initialize()
        personId = repository.healthState.first().people.first().id
    }

    /** Holds the vital save open until [release], and records every call, so a double tap cannot hide. */
    private class GatedRepository(private val delegate: HealthRepository) : HealthRepository by delegate {
        val calls = mutableListOf<Vital>()
        val release = CompletableDeferred<Unit>()

        override suspend fun upsertVital(vital: Vital) {
            calls += vital
            release.await()
            delegate.upsertVital(vital)
        }
    }

    private fun bp(id: String, systolic: Double, diastolic: Double, day: LocalDate) = Vital(
        id = id, personId = personId, at = day.atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
        type = VitalType.BP, value1 = systolic, value2 = diastolic, unit = "mmHg", audit = AuditStamp(1L, 1L, "test", "Vitals UI test"),
    )

    @Test fun bpChartDescriptionNamesTheOutOfRangeReadingInWords() {
        val state = runBlocking { repository.healthState.first() }.copy(
            recentVitals = listOf(
                bp("calm", 118.0, 76.0, LocalDate.of(2026, 9, 1)),
                bp("high", 152.0, 96.0, LocalDate.of(2026, 10, 1)),
            ),
        )
        compose.setContent {
            val scope = rememberCoroutineScope()
            FamilyHealthTheme { VitalsScreen(state, personId, {}, repository, scope, SnackbarHostState()) }
        }
        compose.onNode(hasScrollAction()).performScrollToNode(hasTestTag("vitals_bp_chart"))
        compose.onNodeWithTag("vitals_bp_chart").assertExists()
        val descriptions = compose.onNode(hasContentDescription("Blood pressure trend in mmHg", substring = true))
            .fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription]
        val text = descriptions.joinToString()
        // The in-range reading is described as such, and the high one is named with what is outside the range.
        org.junit.Assert.assertTrue(text, text.contains("118 over 76, within the typical range"))
        org.junit.Assert.assertTrue(text, text.contains("152 over 96, outside the typical range: systolic above 120 and diastolic above 80"))
    }

    @Test fun addReadingSheetKeepsTypedValuesAcrossRecreationAndSavesOnce() {
        val gated = GatedRepository(repository)
        val initial = runBlocking { gated.healthState.first() }
        val snackbars = SnackbarHostState()
        val tester = StateRestorationTester(compose)
        tester.setContent {
            val state by gated.healthState.collectAsState(initial)
            val scope = rememberCoroutineScope()
            FamilyHealthTheme { VitalsScreen(state, personId, {}, gated, scope, snackbars) }
        }
        compose.onNodeWithTag("vitals_add_reading").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("vitals_sheet_value1").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("vitals_sheet_value1").performTextReplacement("128")
        compose.onNodeWithTag("vitals_sheet_value2").performScrollTo().performTextReplacement("82")
        compose.onNodeWithTag("vitals_sheet_note").performScrollTo().performTextReplacement("after a walk")

        tester.emulateSavedInstanceStateRestore()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("vitals_sheet_value1").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("vitals_sheet_value1").assertTextContains("128")
        compose.onNodeWithTag("vitals_sheet_value2").performScrollTo().assertTextContains("82")
        compose.onNodeWithTag("vitals_sheet_note").performScrollTo().assertTextContains("after a walk")

        compose.onNodeWithTag("vitals_sheet_save").assertIsEnabled().performClick()
        compose.waitUntil(10_000) { gated.calls.size == 1 }
        // While the save is running the button and Cancel are off, so a second tap cannot save again.
        compose.onNodeWithTag("vitals_sheet_save").assertIsNotEnabled().performClick()
        compose.onNodeWithTag("vitals_sheet_cancel").assertIsNotEnabled()
        gated.release.complete(Unit)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("vitals_sheet_save").fetchSemanticsNodes().isEmpty() }

        assertEquals(1, gated.calls.size)
        val saved = gated.calls.single()
        assertEquals(VitalType.BP, saved.type)
        assertEquals(128.0, saved.value1, 0.0)
        assertEquals(82.0, saved.value2!!, 0.0)
        assertEquals("after a walk", saved.note)
        val stored = runBlocking { repository.healthState.first() }.recentVitals.filter { it.personId == personId }
        assertEquals(listOf(saved.id), stored.map { it.id })
        assertNull(stored.single().audit.deletedAt)
    }

    @Test fun glucoseReadingSavesItsContextAndShowsItOnTheRow() {
        val gated = GatedRepository(repository).also { it.release.complete(Unit) }
        val initial = runBlocking { gated.healthState.first() }
        compose.setContent {
            val state by gated.healthState.collectAsState(initial)
            val scope = rememberCoroutineScope()
            FamilyHealthTheme { VitalsScreen(state, personId, {}, gated, scope, SnackbarHostState()) }
        }
        compose.onNodeWithTag("vitals_add_reading").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("vitals_type_glucose").fetchSemanticsNodes().isNotEmpty() }
        // The context chips belong to glucose only.
        compose.onAllNodesWithTag("vitals_glucose_context_fasting").assertCountEquals(0)
        compose.onNodeWithTag("vitals_type_glucose").performClick()
        compose.onNodeWithTag("vitals_sheet_value1").performTextReplacement("96")
        compose.onNodeWithTag("vitals_glucose_context_fasting").performScrollTo().performClick()
        compose.onNodeWithTag("vitals_glucose_context_post_meal").performScrollTo().assertHasClickAction()
        compose.onNodeWithTag("vitals_glucose_context_random").performScrollTo().assertHasClickAction()
        compose.onNodeWithTag("vitals_sheet_save").performClick()
        compose.waitUntil(10_000) { gated.calls.size == 1 }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("vitals_sheet_save").fetchSemanticsNodes().isEmpty() }

        assertEquals(GlucoseContext.FASTING, gated.calls.single().glucoseContext)
        val stored = runBlocking { repository.healthState.first() }.recentVitals.single { it.id == gated.calls.single().id }
        assertEquals(GlucoseContext.FASTING, stored.glucoseContext)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("vitals_row").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Fasting").assertExists()
    }

    @Test fun historyOffersRestoreOnOlderVersionsAndOnlyWritesAfterConfirmation() {
        val day = LocalDate.of(2026, 9, 1)
        runBlocking {
            repository.upsertVital(bp("reading", 120.0, 80.0, day))
            repository.upsertVital(bp("reading", 150.0, 95.0, day))
        }
        // Newest first: the current version, then the first one.
        val (current, first) = runBlocking { database.healthDao().changesForEntity("Vital", "reading") }.map { it.sequence }
        val initial = runBlocking { repository.healthState.first() }
        val snackbars = SnackbarHostState()
        compose.setContent {
            val state by repository.healthState.collectAsState(initial)
            val scope = rememberCoroutineScope()
            FamilyHealthTheme {
                CompositionLocalProvider(LocalHistoryRestore provides HistoryRestoreHost(repository, scope, snackbars)) {
                    VitalsScreen(state, personId, {}, repository, scope, snackbars)
                }
            }
        }
        fun systolic() = runBlocking { repository.healthState.first() }.recentVitals.single { it.id == "reading" }.value1

        compose.onNodeWithTag("audit_history_open").performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("audit_history_entity").fetchSemanticsNodes().isNotEmpty() }
        // The current version cannot be restored; the older one can.
        compose.onAllNodesWithTag("audit_history_restore_$current").assertCountEquals(0)
        compose.onNodeWithTag("audit_history_restore_$first").performScrollTo().assertTextContains("Restore this version").performClick()

        // The confirmation says what will happen, and nothing is written until it is accepted.
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("audit_history_restore_confirm").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("This replaces the current values with the ones from", substring = true).assertExists()
        compose.onNodeWithText("The change is recorded and synced.", substring = true).assertExists()
        assertEquals(150.0, systolic(), 0.0)
        compose.onNodeWithTag("audit_history_restore_cancel").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("audit_history_restore_confirm").fetchSemanticsNodes().isEmpty() }
        assertEquals(150.0, systolic(), 0.0)
        assertEquals(2, runBlocking { database.healthDao().changesForEntity("Vital", "reading") }.size)

        compose.onNodeWithTag("audit_history_restore_$first").performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("audit_history_restore_confirm").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("audit_history_restore_confirm").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("audit_history_entity").fetchSemanticsNodes().isEmpty() }

        assertEquals(120.0, systolic(), 0.0)
        assertEquals(3, runBlocking { database.healthDao().changesForEntity("Vital", "reading") }.size)
    }

    @Test fun historyIsReadOnlyWhereTheAppProvidesNoRestoreHost() {
        runBlocking {
            repository.upsertVital(bp("reading", 120.0, 80.0, LocalDate.of(2026, 9, 1)))
            repository.upsertVital(bp("reading", 150.0, 95.0, LocalDate.of(2026, 9, 1)))
        }
        val state = runBlocking { repository.healthState.first() }
        compose.setContent {
            val scope = rememberCoroutineScope()
            FamilyHealthTheme { VitalsScreen(state, personId, {}, repository, scope, SnackbarHostState()) }
        }
        compose.onNodeWithTag("audit_history_open").performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("audit_history_entity").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(hasTestTag("audit_history_restore_confirm")).assertCountEquals(0)
        compose.onAllNodes(androidx.compose.ui.test.hasText("Restore this version")).assertCountEquals(0)
    }

    @Test fun aReadingCanBeLinkedToAVisitAndTheRowShowsIt() {
        val audit = AuditStamp(1L, 1L, "test", "Vitals UI test")
        runBlocking {
            repository.upsertDoctor(Doctor("doc-link", "Dr Linked", audit = audit))
            repository.upsertVisit(Visit("visit-link", personId, doctorId = "doc-link", date = "2026-10-12", audit = audit))
            repository.upsertVisit(Visit("visit-other", repository.healthState.first().people.first { it.id != personId }.id, date = "2026-10-13", audit = audit))
        }
        val initial = runBlocking { repository.healthState.first() }
        compose.setContent {
            val state by repository.healthState.collectAsState(initial)
            val scope = rememberCoroutineScope()
            FamilyHealthTheme { VitalsScreen(state, personId, {}, repository, scope, SnackbarHostState()) }
        }
        compose.onNodeWithTag("vitals_add_reading").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("vitals_sheet_value1").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("vitals_sheet_value1").performTextReplacement("120")
        compose.onNodeWithTag("vitals_sheet_value2").performScrollTo().performTextReplacement("80")
        // Only this person's visit is offered.
        compose.onAllNodesWithTag("vitals_link_visit_visit-other").assertCountEquals(0)
        compose.onNodeWithTag("vitals_link_visit_visit-link").performScrollTo().performClick()
        compose.onNodeWithTag("vitals_sheet_save").assertIsEnabled().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("vitals_sheet_save").fetchSemanticsNodes().isEmpty() }

        val stored = runBlocking { repository.healthState.first() }.recentVitals.single { it.personId == personId }
        assertEquals("visit-link", stored.visitId)
        assertNull(stored.documentId)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("vitals_row_link").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("vitals_row_link").assertTextContains("Dr Linked", substring = true)
        compose.onNodeWithTag("vitals_row_link").assertTextContains("Visit", substring = true)
    }

    private fun linkedDocument(id: String, deleted: Boolean = false) = HealthDocument(
        id = id, personId = personId, type = DocumentType.PRESCRIPTION, title = "Doc $id", documentDate = "2026-10-12",
        source = DocumentSource.FILE_PICKER, isBackfill = false, status = DocumentStatus.CAPTURED, contentHash = id, pageCount = 1,
        originalMimeType = "application/pdf", originalLocalPath = "/tmp/$id.pdf",
        audit = AuditStamp(1L, 1L, "test", "Vitals UI test", deletedAt = if (deleted) 2L else null),
    )

    /** One reading with the given link on a screen of its own (a single reading has no chart, so its row is on screen). */
    private fun showLinked(vital: Vital, visits: List<Visit> = emptyList()): MutableList<String> {
        val state = runBlocking { repository.healthState.first() }.copy(
            visits = visits,
            documents = listOf(linkedDocument("gone", deleted = true), linkedDocument("visit-first"), linkedDocument("visit-second"), linkedDocument("direct")),
            recentVitals = listOf(vital),
        )
        val opened = mutableListOf<String>()
        compose.setContent {
            val scope = rememberCoroutineScope()
            FamilyHealthTheme { VitalsScreen(state, personId, {}, repository, scope, SnackbarHostState(), onOpenDocument = { opened += it.id }) }
        }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("vitals_row_link").fetchSemanticsNodes().isNotEmpty() }
        return opened
    }

    @Test fun aDocumentLinkOpensThatDocument() {
        val opened = showLinked(bp("by-document", 118.0, 76.0, LocalDate.of(2026, 10, 12)).copy(documentId = "direct"))
        compose.onNodeWithTag("vitals_row_link").assertHasClickAction().performClick()
        assertEquals(listOf("direct"), opened)
    }

    @Test fun aVisitLinkOpensTheVisitsFirstLiveDocument() {
        val audit = AuditStamp(1L, 1L, "test", "Vitals UI test")
        val visit = Visit("visit-docs", personId, date = "2026-10-12", documentIds = listOf("gone", "visit-first", "visit-second"), audit = audit)
        val opened = showLinked(bp("by-visit", 118.0, 76.0, LocalDate.of(2026, 10, 13)).copy(visitId = "visit-docs"), listOf(visit))
        compose.onNodeWithTag("vitals_row_link").assertTextContains("Visit", substring = true).assertHasClickAction().performClick()
        assertEquals(listOf("visit-first"), opened)
    }

    @Test fun aVisitLinkWithNoDocumentStaysPlainText() {
        val audit = AuditStamp(1L, 1L, "test", "Vitals UI test")
        val visit = Visit("visit-bare", personId, date = "2026-10-14", documentIds = listOf("gone"), audit = audit)
        val opened = showLinked(bp("by-bare-visit", 118.0, 76.0, LocalDate.of(2026, 10, 14)).copy(visitId = "visit-bare"), listOf(visit))
        compose.onNodeWithTag("vitals_row_link").assertTextContains("Visit", substring = true).assertHasNoClickAction()
        assertEquals(emptyList<String>(), opened)
    }
}
