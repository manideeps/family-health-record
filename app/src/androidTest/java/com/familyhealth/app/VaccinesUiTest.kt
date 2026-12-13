package com.familyhealth.app

import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.Immunization
import com.familyhealth.app.domain.model.ImmunizationStatus
import com.familyhealth.app.domain.model.Person
import com.familyhealth.app.domain.model.Sex
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.ui.CustomVaccineDialog
import com.familyhealth.app.ui.FamilyHealthTheme
import com.familyhealth.app.ui.VaccinesScreen
import com.familyhealth.app.ui.rememberScopedPerson
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate

/** DESIGN-V3 slice 6: vaccine doses are kit cards with worded badges and stacked facts; the sheets keep input and save once. */
class VaccinesUiTest {
    @get:Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule(order = 0) val closeDatabase = closeAfterComposition { database }
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository
    private lateinit var child: Person

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "vaccines-ui", "Vaccines UI")
        repository.initialize()
        val starter = repository.healthState.first().people.first { it.name == "Child" }
        repository.upsertPerson(starter.copy(dateOfBirth = LocalDate.now().minusYears(2).toString(), sex = Sex.FEMALE))
        child = repository.healthState.first().people.first { it.id == starter.id }
        // Custom names stay off the built-in IAP list so each appears once, under "Other ...".
        repository.upsertImmunization(
            Immunization(
                id = "due-rabies", personId = child.id, code = "Travel Rabies", doseNumber = 1,
                dueDate = LocalDate.now().plusDays(30).toString(), status = ImmunizationStatus.DUE, audit = audit(),
            ),
        )
        repository.upsertImmunization(
            Immunization(
                id = "given-cholera", personId = child.id, code = "Travel Cholera", doseNumber = 1,
                dateGiven = LocalDate.now().minusDays(10).toString(), dueDate = LocalDate.now().minusDays(10).toString(),
                status = ImmunizationStatus.GIVEN, brand = "Dukoral", batchNumber = "B-7731", site = "Left thigh", audit = audit(),
            ),
        )
    }

    /** Holds the save open until [release] and records every call, so a double tap cannot hide. */
    private class GatedRepository(private val delegate: HealthRepository) : HealthRepository by delegate {
        val calls = mutableListOf<Immunization>()
        val release = CompletableDeferred<Unit>()

        override suspend fun upsertImmunization(immunization: Immunization) {
            calls += immunization
            release.await()
            delegate.upsertImmunization(immunization)
        }
    }

    private fun showScreen() {
        compose.setContent {
            val state by repository.healthState.collectAsState(HealthState())
            val scope = rememberCoroutineScope()
            val scoped = rememberScopedPerson(state, child.id, repository, scope)
            FamilyHealthTheme {
                VaccinesScreen(state, scoped.id, {}, repository, scope, SnackbarHostState(), scoped.select)
            }
        }
    }

    private fun hasDescription(description: String) = compose.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty()

    @Test fun badgesUseWordsAndFactsStackOnePerLine() {
        showScreen()

        // A 2-year-old with no card history has overdue schedule doses near the top.
        compose.waitUntil(10_000) { hasDescription("Alert: Overdue") }

        compose.onNodeWithTag("vaccines_list").performScrollToNode(hasText("Travel Rabies · dose 1"))
        compose.onNodeWithText("Travel Rabies · dose 1").assertExists()
        assertTrue("due badge announces its words", hasDescription("Warning: Due"))

        compose.onNodeWithTag("vaccines_list").performScrollToNode(hasText("Travel Cholera · dose 1"))
        assertTrue("given badge announces its words", hasDescription("Done: Given"))
        // Each fact is its own line: an exact-text match fails if they were joined with " · ".
        compose.onNodeWithText("Brand: Dukoral").assertExists()
        compose.onNodeWithText("Batch: B-7731").assertExists()
        compose.onNodeWithText("Site: Left thigh").assertExists()
    }

    @Test fun customVaccineSheetKeepsInputAcrossRecreationAndSavesOnce() {
        val gated = GatedRepository(repository)
        var saved = 0
        val tester = StateRestorationTester(compose)
        tester.setContent {
            FamilyHealthTheme {
                CustomVaccineDialog(child.name, child.id, gated, onDismiss = {}, onSaved = { saved++ })
            }
        }
        // Nothing to save until a name is typed; the reason is shown next to the button.
        compose.onNodeWithTag("custom_vaccine_save").assertIsNotEnabled()
        compose.onNodeWithTag("custom_vaccine_name").performTextInput("Travel Typhoid")
        compose.onNodeWithTag("custom_vaccine_dose").performTextReplacement("2")

        tester.emulateSavedInstanceStateRestore()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("custom_vaccine_name").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("custom_vaccine_name").assertTextContains("Travel Typhoid")
        compose.onNodeWithTag("custom_vaccine_dose").assertTextContains("2")

        compose.onNodeWithTag("custom_vaccine_save").assertIsEnabled().performClick()
        compose.waitUntil(10_000) { gated.calls.size == 1 }
        // While the save is running the button is off, so a second tap cannot save again.
        compose.onNodeWithTag("custom_vaccine_save").assertIsNotEnabled().performClick()
        gated.release.complete(Unit)
        compose.waitUntil(10_000) { saved == 1 }

        assertEquals(1, gated.calls.size)
        assertEquals("Travel Typhoid", gated.calls.single().code)
        assertEquals(2, gated.calls.single().doseNumber)
        val stored = runBlocking { repository.healthState.first().immunizations.filter { it.code == "Travel Typhoid" } }
        assertEquals(1, stored.size)
    }

    @Test fun addCustomVaccineFromTheScreenSavesAndClosesTheSheet() {
        showScreen()

        compose.onNodeWithTag("vaccines_add_custom").performClick()
        compose.onNodeWithTag("custom_vaccine_name").performTextInput("Travel Hepatitis A")
        compose.onNodeWithTag("custom_vaccine_save").performClick()

        compose.waitUntil(10_000) {
            runBlocking { repository.healthState.first().immunizations.any { it.code == "Travel Hepatitis A" } }
        }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("custom_vaccine_name").fetchSemanticsNodes().isEmpty() }
        assertEquals(1, runBlocking { repository.healthState.first().immunizations.count { it.code == "Travel Hepatitis A" } })
    }

    private fun audit() = AuditStamp(0, 0, "local")
}
