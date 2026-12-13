package com.familyhealth.app

import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.model.Allergy
import com.familyhealth.app.domain.model.AllergySeverity
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.FeverEpisode
import com.familyhealth.app.domain.model.FeverReading
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.ui.FamilyHealthTheme
import com.familyhealth.app.ui.FeverDiaryScreen
import com.familyhealth.app.ui.HealthProfileScreen
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * DESIGN-V3 slice 8: the allergy and fever editors are FormSheets whose fields survive recreation and save once,
 * and removing an allergy asks first.
 */
class ProfileUiTest {
    @get:Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule(order = 0) val closeDatabase = closeAfterComposition { database }
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository
    private lateinit var personId: String

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "profile-ui", "Profile UI")
        repository.initialize()
        personId = repository.healthState.first().people.first().id
    }

    /** Holds each save open until [release], and records every call, so a double tap cannot hide. */
    private class GatedRepository(private val delegate: HealthRepository) : HealthRepository by delegate {
        val allergyCalls = mutableListOf<Allergy>()
        val readingCalls = mutableListOf<FeverReading>()
        val release = CompletableDeferred<Unit>()

        override suspend fun upsertAllergy(allergy: Allergy) {
            allergyCalls += allergy
            release.await()
            delegate.upsertAllergy(allergy)
        }

        override suspend fun upsertFeverReading(reading: FeverReading) {
            readingCalls += reading
            release.await()
            delegate.upsertFeverReading(reading)
        }
    }

    @Composable private fun Profile(shown: HealthRepository, initial: HealthState) {
        val state by shown.healthState.collectAsState(initial = initial)
        val scope = rememberCoroutineScope()
        val snackbars = remember { SnackbarHostState() }
        HealthProfileScreen(state, personId, {}, shown, scope, snackbars)
    }

    @Composable private fun Fever(shown: HealthRepository, initial: HealthState) {
        val state by shown.healthState.collectAsState(initial = initial)
        val scope = rememberCoroutineScope()
        val snackbars = remember { SnackbarHostState() }
        FeverDiaryScreen(state, personId, {}, shown, scope, snackbars)
    }

    private fun currentState(): HealthState = runBlocking { repository.healthState.first() }

    private fun audit() = AuditStamp(1L, 1L, "local", "Household")

    @Test fun allergySheetKeepsTypedTextAcrossRecreationAndSavesOnce() {
        val gated = GatedRepository(repository)
        val initial = currentState()
        val tester = StateRestorationTester(compose)
        tester.setContent { FamilyHealthTheme { Profile(gated, initial) } }

        compose.onNodeWithTag("profile_add_allergy").performClick()
        compose.onNodeWithTag("allergy_substance").performTextReplacement("Penicillin")
        compose.onNodeWithTag("allergy_reaction").performScrollTo().performTextReplacement("Hives")
        compose.onNodeWithTag("allergy_severity_severe").performScrollTo().performClick()

        tester.emulateSavedInstanceStateRestore()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("allergy_substance").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("allergy_substance").assertTextContains("Penicillin")
        compose.onNodeWithTag("allergy_reaction").performScrollTo().assertTextContains("Hives")

        compose.onNodeWithTag("allergy_save").assertIsEnabled().performClick()
        compose.waitUntil(10_000) { gated.allergyCalls.size == 1 }
        // While the save is running Save and Cancel are off, so a second tap cannot save again.
        compose.onNodeWithTag("allergy_save").assertIsNotEnabled().performClick()
        compose.onNodeWithTag("allergy_cancel").assertIsNotEnabled()
        gated.release.complete(Unit)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("allergy_substance").fetchSemanticsNodes().isEmpty() }

        assertEquals(1, gated.allergyCalls.size)
        val saved = gated.allergyCalls.single()
        assertEquals("Penicillin", saved.substance)
        assertEquals("Hives", saved.reaction)
        assertEquals(AllergySeverity.SEVERE, saved.severity)
        assertTrue(currentState().allergies.any { it.substance == "Penicillin" && it.personId == personId })
    }

    @Test fun feverReadingSheetKeepsTheTemperatureAndSavesOnce() {
        runBlocking {
            val child = currentState().people.first { it.id == personId }.copy(isChildOverride = true)
            repository.upsertPerson(child)
            val started = System.currentTimeMillis() - 2 * 60 * 60 * 1000L
            repository.upsertFeverEpisode(FeverEpisode("episode-1", personId, startedAt = started, audit = audit()))
        }
        val gated = GatedRepository(repository)
        val initial = currentState()
        val tester = StateRestorationTester(compose)
        tester.setContent { FamilyHealthTheme { Fever(gated, initial) } }

        compose.waitUntil(10_000) { compose.onAllNodesWithTag("fever_add_reading").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("fever_add_reading").performClick()
        compose.onNodeWithTag("fever_reading_temperature").performTextReplacement("101.5")

        tester.emulateSavedInstanceStateRestore()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("fever_reading_temperature").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("fever_reading_temperature").assertTextContains("101.5")

        compose.onNodeWithTag("fever_reading_save").assertIsEnabled().performClick()
        compose.waitUntil(10_000) { gated.readingCalls.size == 1 }
        compose.onNodeWithTag("fever_reading_save").assertIsNotEnabled().performClick()
        compose.onNodeWithTag("fever_reading_cancel").assertIsNotEnabled()
        gated.release.complete(Unit)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("fever_reading_temperature").fetchSemanticsNodes().isEmpty() }

        assertEquals(1, gated.readingCalls.size)
        val saved = gated.readingCalls.single()
        assertEquals(101.5, saved.temperature, 0.0)
        assertEquals("episode-1", saved.episodeId)
        assertEquals(1, currentState().feverReadings.count { it.episodeId == "episode-1" })
    }

    @Test fun removingAnAllergyAsksToConfirmFirst() {
        runBlocking { repository.upsertAllergy(Allergy("allergy-1", personId, "Peanut", audit = audit())) }
        val initial = currentState()
        compose.setContent { FamilyHealthTheme { Profile(repository, initial) } }

        compose.onNodeWithTag("profile_remove_allergy_allergy-1").performScrollTo().performClick()
        compose.onNodeWithTag("profile_remove_confirm").assertIsEnabled()
        // Nothing is removed until the confirmation is accepted.
        assertTrue(currentState().allergies.any { it.id == "allergy-1" })

        compose.onNodeWithTag("profile_remove_cancel").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("profile_remove_confirm").fetchSemanticsNodes().isEmpty() }
        assertTrue(currentState().allergies.any { it.id == "allergy-1" })

        compose.onNodeWithTag("profile_remove_allergy_allergy-1").performScrollTo().performClick()
        compose.onNodeWithTag("profile_remove_confirm").performClick()
        compose.waitUntil(10_000) { currentState().allergies.none { it.id == "allergy-1" } }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("profile_remove_confirm").fetchSemanticsNodes().isEmpty() }
    }
}
