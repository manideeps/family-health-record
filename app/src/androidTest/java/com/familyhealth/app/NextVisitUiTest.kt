package com.familyhealth.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.width
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.model.Appointment
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.AppointmentStatus
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.MedicalOrder
import com.familyhealth.app.domain.model.OrderKind
import com.familyhealth.app.domain.model.OrderStatus
import com.familyhealth.app.ui.FamilyHealthTheme
import com.familyhealth.app.ui.NextVisitScreen
import com.familyhealth.app.ui.rememberScopedPerson
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class NextVisitUiTest {
    @get:Rule(order = 1) val compose = createComposeRule()
    @get:Rule(order = 0) val closeDatabase = closeAfterComposition { database }
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "next-visit-ui", "Next visit UI")
        repository.initialize()
    }


    @Test fun switchingPersonNeverShowsAnotherPersonsAppointmentOrPreparations() {
        val (me, family) = runBlocking {
            val people = repository.healthState.first().people
            val me = people.first()
            val family = people[1]
            repository.upsertAppointment(appointment("me-visit", me.id, "2026-10-20"))
            repository.upsertOrder(order("me-order", "me-visit", me.id, "Me preparation"))
            repository.upsertAppointment(appointment("family-visit", family.id, "2026-10-21"))
            repository.upsertOrder(order("family-order", "family-visit", family.id, "Family preparation"))
            repository.selectPerson(me.id)
            me to family
        }
        showScreen()

        compose.onNodeWithText("Me preparation").assertIsDisplayed()
        compose.onNodeWithText("Family preparation").assertDoesNotExist()
        compose.onNodeWithText(family.name).performClick()
        compose.onNodeWithText("Family preparation").assertIsDisplayed()
        compose.onNodeWithText("Me preparation").assertDoesNotExist()
        // The chip is this screen's own person; it never moves the household scope.
        assertEquals(me.id, runBlocking { repository.healthState.first().selectedPersonId })
    }

    @Test fun validatesExactDateAndDurablySavesQuestions() {
        runBlocking {
            val person = repository.healthState.first().people.first()
            repository.upsertAppointment(appointment("visit", person.id, "2026-10-20", approximate = true))
            repository.selectPerson(person.id)
        }
        showScreen()

        compose.onNodeWithTag("next_visit_set_exact").performScrollTo().performClick()
        compose.onNodeWithTag("next_visit_date_input").performTextReplacement("bad-date")
        compose.onNodeWithTag("next_visit_date_save").performClick()
        compose.onNodeWithText("Enter a valid date as YYYY-MM-DD.").assertIsDisplayed()
        compose.onNodeWithTag("next_visit_date_input").assertTextContains("bad-date")
        compose.onNodeWithTag("next_visit_date_input").performTextReplacement("2026-11-05")
        compose.onNodeWithTag("next_visit_date_save").performClick()
        compose.waitUntil(5_000) { runBlocking { repository.healthState.first().appointments.single().date == "2026-11-05" } }

        compose.onNodeWithTag("next_visit_reschedule").performScrollTo().performClick()
        compose.onNodeWithTag("next_visit_date_input").performTextReplacement("2026-11-06")
        compose.onNodeWithTag("next_visit_date_save").performClick()
        compose.waitUntil(5_000) { runBlocking { repository.healthState.first().appointments.single().date == "2026-11-06" } }

        compose.onNode(hasScrollAction()).performScrollToNode(hasTestTag("next_visit_add_question"))
        compose.onNodeWithTag("next_visit_add_question").performClick()
        compose.onNodeWithTag("next_visit_text_input").performTextInput("Ask about follow-up tests")
        compose.onNodeWithTag("next_visit_text_save").performClick()
        compose.waitUntil(5_000) { runBlocking { repository.healthState.first().appointments.single().questions == listOf("Ask about follow-up tests") } }
        val saved = runBlocking { repository.healthState.first().appointments.single() }
        assertEquals(listOf("Ask about follow-up tests"), saved.questions)
        assertTrue(saved.dateApproximate.not())
    }

    @Test fun everyPreparationHasAHistoryLinkThatOpensItsHistory() {
        runBlocking {
            val person = repository.healthState.first().people.first()
            repository.upsertAppointment(appointment("visit", person.id, "2026-10-20"))
            repository.upsertOrder(order("order", "visit", person.id, "Fasting sugar"))
            repository.selectPerson(person.id)
        }
        showScreen()

        compose.onNode(hasScrollAction()).performScrollToNode(hasTestTag("audit_history_open"))
        compose.onAllNodesWithTag("audit_history_open")[0].performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("audit_history_entity").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("audit_history_close").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("audit_history_entity").fetchSemanticsNodes().isEmpty() }
    }

    @Test fun everyoneOpensOnTheResolvedPersonAndNeverShowsCompletedHistory() {
        runBlocking {
            val people = repository.healthState.first().people
            repository.upsertAppointment(appointment("done", people[1].id, "2026-01-01").copy(status = AppointmentStatus.DONE))
            repository.upsertOrder(order("done-order", "done", people[1].id, "Completed preparation"))
            repository.upsertAppointment(appointment("upcoming", people.first().id, "2026-12-01"))
            repository.upsertOrder(order("upcoming-order", "upcoming", people.first().id, "Upcoming preparation"))
        }
        showScreen()

        compose.onNodeWithText("Upcoming preparation").assertIsDisplayed()
        compose.onNodeWithText("Completed preparation").assertDoesNotExist()
    }

    // ---------- DESIGN-V3 slice 6: wrapping chips and sheets that survive recreation ----------

    @Test fun appointmentChipsWrapAtFontScale2WithNoHorizontalScroll() {
        runBlocking {
            val person = repository.healthState.first().people.first()
            repository.upsertAppointment(appointment("first", person.id, "2026-10-20"))
            repository.upsertAppointment(appointment("second", person.id, "2026-11-20"))
            repository.upsertAppointment(appointment("third", person.id, "2026-12-20"))
            repository.selectPerson(person.id)
        }
        showScreen(fontScale = 2f)

        listOf("first", "second", "third").forEach { compose.onNodeWithTag("next_visit_appointment_$it").assertExists() }
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange)).assertCountEquals(0)
        val rootWidth = compose.onRoot().getUnclippedBoundsInRoot().width
        listOf("first", "second", "third").forEach {
            val chip = compose.onNodeWithTag("next_visit_appointment_$it").getUnclippedBoundsInRoot()
            assertTrue("chip $it ends at ${chip.right}, must fit in $rootWidth", chip.right <= rootWidth)
        }
    }

    @Test fun questionSheetKeepsItsTypedTextAcrossRecreationAndSavesOnce() {
        runBlocking {
            val person = repository.healthState.first().people.first()
            repository.upsertAppointment(appointment("visit", person.id, "2026-10-20"))
            repository.selectPerson(person.id)
        }
        val tester = StateRestorationTester(compose)
        showScreen(host = { tester.setContent(it) }, preload = true)

        // The button is the list's last item and is not composed until the list scrolls to it.
        compose.onNode(hasScrollAction()).performScrollToNode(hasTestTag("next_visit_add_question"))
        compose.onNodeWithTag("next_visit_add_question").performClick()
        compose.onNodeWithTag("next_visit_text_input").performTextInput("Ask about the dose")
        tester.emulateSavedInstanceStateRestore()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("next_visit_text_input").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("next_visit_text_input").assertTextContains("Ask about the dose")

        compose.onNodeWithTag("next_visit_text_save").performClick()
        compose.waitUntil(5_000) { runBlocking { repository.healthState.first().appointments.single().questions == listOf("Ask about the dose") } }
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("next_visit_text_input").fetchSemanticsNodes().isEmpty() }
        assertEquals(listOf("Ask about the dose"), runBlocking { repository.healthState.first().appointments.single().questions })
    }

    /**
     * [host] is `compose::setContent` by default; a restoration test passes the tester's. [preload] starts from the loaded
     * state, so a recreated screen has its data on the first frame, as it does after a real rotation.
     */
    private fun showScreen(
        fontScale: Float = 1f,
        preload: Boolean = false,
        host: (@Composable () -> Unit) -> Unit = { compose.setContent(it) },
    ) {
        val loaded = if (preload) runBlocking { repository.healthState.first() } else HealthState()
        host {
            val state by repository.healthState.collectAsState(loaded)
            val scope = rememberCoroutineScope()
            val scoped = rememberScopedPerson(state, null, repository, scope)
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                FamilyHealthTheme {
                    NextVisitScreen(
                        state = state,
                        personId = scoped.id,
                        onBack = {},
                        repository = repository,
                        scope = scope,
                        snackbars = androidx.compose.material3.SnackbarHostState(),
                        onAdd = {},
                        onSummary = {},
                        onSelectPerson = scoped.select,
                    )
                }
            }
        }
    }

    private fun appointment(id: String, personId: String, date: String, approximate: Boolean = false) = Appointment(
        id = id, personId = personId, date = date, dateApproximate = approximate, audit = audit(),
    )

    private fun order(id: String, appointmentId: String, personId: String, title: String) = MedicalOrder(
        id = id, appointmentId = appointmentId, personId = personId, kind = OrderKind.LAB_TEST,
        freeText = title, status = OrderStatus.PENDING, audit = audit(),
    )

    private fun audit() = AuditStamp(1L, 1L, "test", "Next visit UI test")
}
