package com.familyhealth.app

import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.model.Person
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.ui.EmergencyCardEditorSheet
import com.familyhealth.app.ui.FamilyHealthApp
import com.familyhealth.app.ui.FamilyHealthTheme
import com.familyhealth.app.ui.PersonEditorSheet
import com.familyhealth.app.ui.design.FormSheet
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * DESIGN-V3 slice 8: the Family tab opens a person hub without touching the household scope, the hub's rows open their
 * screens for that person, and the person and emergency-card editors are sheets that survive recreation and save once.
 */
class PersonHubUiTest {
    @get:Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule(order = 0) val closeDatabase = closeAfterComposition { database }
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "person-hub-ui", "Person hub UI")
        repository.initialize()
    }

    private fun stored() = runBlocking { repository.healthState.first() }
    private fun adult() = stored().people.first { it.isChildOverride != true }
    private fun child() = stored().people.first { it.isChildOverride == true }
    private fun chip(name: String) = compose.onNode(hasText(name) and isSelectable())

    /** Holds the person save open until [release], and records every call, so a double tap cannot hide. */
    private class GatedRepository(private val delegate: HealthRepository) : HealthRepository by delegate {
        val saved = mutableListOf<Person>()
        val release = CompletableDeferred<Unit>()

        override suspend fun upsertPerson(person: Person) {
            saved += person
            release.await()
            delegate.upsertPerson(person)
        }
    }

    // ---------- Family tab and hub ----------

    @Test fun aFamilyRowOpensTheHubAndNeverChangesTheSelectedPerson() {
        val me = adult()
        val kid = child()
        runBlocking { repository.selectPerson(me.id) }
        showApp()
        compose.onNodeWithTag("nav_family").performClick()
        compose.onNodeWithTag("family_person_${kid.id}").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("person_hub").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(compose.onAllNodesWithText(kid.name).fetchSemanticsNodes().isNotEmpty()) // the top bar names the person
        assertEquals(me.id, stored().selectedPersonId)

        // Under Everyone the scope stays Everyone and no "last scoped" person is invented by looking at a hub.
        pressBack()
        runBlocking { repository.selectPerson(null) }
        val lastScoped = stored().lastScopedPersonId
        compose.onNodeWithTag("family_person_${me.id}").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("person_hub").fetchSemanticsNodes().isNotEmpty() }
        assertNull(stored().selectedPersonId)
        assertEquals(lastScoped, stored().lastScopedPersonId)
    }

    @Test fun theFamilyTabListsPeopleAndTheDirectoryButNotThePerEmergencyRows() {
        showApp()
        compose.onNodeWithTag("nav_family").performClick()
        stored().people.forEach { compose.onNodeWithTag("family_person_${it.id}").assertIsDisplayed() }
        compose.onNodeWithText("Doctor and facility directory").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Add person").assertIsDisplayed()
        // The per-person rows live in the hub now.
        listOf("Emergency card", "Doctor summary", "Summary for the doctor", "Allergies & conditions").forEach {
            compose.onAllNodesWithText(it).assertCountEquals(0)
        }
    }

    @Test fun hubRowsOpenEmergencyProfileAndSummaryForThatPersonAndLeaveTheScopeAlone() {
        val me = adult()
        val kid = child()
        runBlocking { repository.selectPerson(me.id) }
        showApp()
        openHub(kid.id)

        compose.onNodeWithTag("hub_emergency").performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Keep this concise and current").fetchSemanticsNodes().isNotEmpty() }
        chip(kid.name).assertIsSelected()
        backToHub()

        compose.onNodeWithTag("hub_profile").performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("profile_add_allergy").fetchSemanticsNodes().isNotEmpty() }
        chip(kid.name).assertIsSelected()
        backToHub()

        compose.onNodeWithTag("hub_summary").performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("visit_summary").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("visit_summary").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText(kid.name).fetchSemanticsNodes().isNotEmpty())
        backToHub()

        assertEquals(me.id, stored().selectedPersonId)
    }

    @Test fun aChildHubShowsTheFeverDiaryAndAnAdultHubShowsTheDiary() {
        val me = adult()
        val kid = child()
        showApp()

        openHub(kid.id)
        compose.onNodeWithTag("hub_fever").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithTag("hub_diary").assertCountEquals(0)
        compose.onNodeWithTag("hub_fever").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("fever_start").fetchSemanticsNodes().isNotEmpty() }
        chip(kid.name).assertIsSelected()
        backToHub()
        pressBack()
        compose.onNodeWithTag("nav_family").assertIsDisplayed()

        openHub(me.id)
        compose.onNodeWithTag("hub_diary").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithTag("hub_fever").assertCountEquals(0)
        compose.onNodeWithTag("hub_diary").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("hub_diary").fetchSemanticsNodes().isEmpty() }
        chip(me.name).assertIsSelected()
    }

    @Test fun theHubHeaderShowsASevereAllergyAndSaysWhenNothingIsRecorded() {
        val me = adult()
        val kid = child()
        runBlocking {
            val now = System.currentTimeMillis()
            repository.upsertAllergy(
                com.familyhealth.app.domain.model.Allergy(
                    "hub-allergy", kid.id, "Penicillin", "Rash", com.familyhealth.app.domain.model.AllergySeverity.SEVERE,
                    audit = com.familyhealth.app.domain.model.AuditStamp(now, now, "person-hub-ui", "Person hub UI"),
                ),
            )
        }
        showApp()
        openHub(kid.id)
        compose.onNodeWithTag("hub_allergies").assertIsDisplayed()
        compose.onNodeWithText("Penicillin · severe", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Reaction: Rash", useUnmergedTree = true).assertExists()
        backToTab()

        openHub(me.id)
        compose.onNodeWithTag("hub_allergies_none").assertIsDisplayed()
    }

    // ---------- Person editor ----------

    @Test fun personEditorKeepsTheTypedNameAcrossRecreationAndSavesOnce() {
        val gated = GatedRepository(repository)
        val household = stored().people
        var savedCount = 0
        val tester = StateRestorationTester(compose)
        tester.setContent {
            FamilyHealthTheme {
                PersonEditorSheet(null, household, gated, onDismiss = {}, onSaved = { savedCount++ }, onDeleted = {})
            }
        }
        // VIS-05: Save is off while the name is blank, and the reason is next to it.
        compose.onNodeWithTag("person_editor_save").assertIsNotEnabled()
        compose.onNodeWithText("Enter a name to save.").assertExists()
        compose.onNodeWithTag("person_editor_name").performTextReplacement("Grandma Rose")

        tester.emulateSavedInstanceStateRestore()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("person_editor_name").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("person_editor_name").assertTextContains("Grandma Rose")

        compose.onNodeWithTag("person_editor_save").assertIsEnabled().performClick()
        compose.waitUntil(10_000) { gated.saved.size == 1 }
        // While the save runs the button and Cancel are off, so a second tap cannot save again.
        compose.onNodeWithTag("person_editor_save").assertIsNotEnabled().performClick()
        compose.onNodeWithTag("person_editor_cancel").assertIsNotEnabled()
        gated.release.complete(Unit)
        compose.waitUntil(10_000) { savedCount == 1 }

        assertEquals(1, gated.saved.size)
        assertEquals("Grandma Rose", gated.saved.single().name)
        assertTrue(stored().people.any { it.name == "Grandma Rose" })
        // The household already had people, so the new person does not take over the scope.
        assertNull(stored().selectedPersonId)
    }

    @Test fun editingAPersonLeavesTheHouseholdScopeAlone() {
        val me = adult()
        val kid = child()
        runBlocking { repository.selectPerson(kid.id) }
        var savedCount = 0
        compose.setContent {
            FamilyHealthTheme {
                PersonEditorSheet(me, stored().people, repository, onDismiss = {}, onSaved = { savedCount++ }, onDeleted = {})
            }
        }
        compose.onNodeWithTag("person_editor_name").assertTextContains(me.name)
        compose.onNodeWithTag("person_editor_name").performTextReplacement("Renamed adult")
        compose.onNodeWithTag("person_editor_save").performClick()
        compose.waitUntil(10_000) { savedCount == 1 }
        assertEquals("Renamed adult", stored().people.single { it.id == me.id }.name)
        assertEquals(kid.id, stored().selectedPersonId)
    }

    // ---------- Emergency card editor and the secure sheet ----------

    @Test fun emergencyEditorKeepsItsFieldsAcrossRecreation() {
        val me = adult()
        val tester = StateRestorationTester(compose)
        tester.setContent {
            FamilyHealthTheme {
                EmergencyCardEditorSheet(me, null, emptyList(), repository, onDismiss = {}, onSaved = {})
            }
        }
        compose.onNodeWithTag("emergency_editor_provider").performTextReplacement("Example Insurer")
        compose.onNodeWithTag("emergency_editor_contact_name_0").performScrollTo().performTextReplacement("A contact")

        tester.emulateSavedInstanceStateRestore()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("emergency_editor_provider").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("emergency_editor_provider").assertTextContains("Example Insurer")
        compose.onNodeWithTag("emergency_editor_contact_name_0").performScrollTo().assertTextContains("A contact")
    }

    @Test fun aSecureFormSheetSetsTheWindowSecureFlagAndAPlainOneDoesNot() {
        var secureFlag: Boolean? = null
        var plainFlag: Boolean? = null
        var showSecure by mutableStateOf(true)
        compose.setContent {
            FamilyHealthTheme {
                if (showSecure) FormSheet("Secure", onDismiss = {}, secure = true) { FlagProbe { secureFlag = it } }
                else FormSheet("Plain", onDismiss = {}) { FlagProbe { plainFlag = it } }
            }
        }
        compose.waitUntil(10_000) { secureFlag != null }
        assertTrue("A secure sheet must carry FLAG_SECURE", secureFlag == true)
        compose.runOnUiThread { showSecure = false }
        compose.waitUntil(10_000) { plainFlag != null }
        assertFalse("A plain sheet must not carry FLAG_SECURE", plainFlag == true)
    }

    @Composable
    private fun FlagProbe(report: (Boolean) -> Unit) {
        val view = LocalView.current
        Text("probe")
        SideEffect {
            val flags = (view.rootView.layoutParams as? WindowManager.LayoutParams)?.flags ?: 0
            report(flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
        }
    }

    // ---------- helpers ----------

    private fun openHub(personId: String) {
        compose.onNodeWithTag("nav_family").performClick()
        compose.onNodeWithTag("family_person_$personId").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("person_hub").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun backToHub() {
        pressBack()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("person_hub").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun backToTab() {
        pressBack()
        compose.onNodeWithTag("nav_family").assertIsDisplayed()
    }

    private fun pressBack() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun showApp() = compose.setContent {
        FamilyHealthApp(
            repository = repository,
            onCapture = {},
            onPickFile = {},
            onOpenDocument = {},
            onRequestExtraction = {},
        )
    }
}
