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
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.Doctor
import com.familyhealth.app.domain.model.Facility
import com.familyhealth.app.domain.model.FacilityType
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.ui.DirectoryScreen
import com.familyhealth.app.ui.FamilyHealthTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** DESIGN-V3 slice 8: the directory editors are FormSheets whose fields survive recreation, save once, and removal asks first. */
class DirectoryUiTest {
    @get:Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule(order = 0) val closeDatabase = closeAfterComposition { database }
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "directory-ui", "Directory UI")
        repository.initialize()
    }

    /** Holds the doctor save open until [release], and records every call, so a double tap cannot hide. */
    private class GatedRepository(private val delegate: HealthRepository) : HealthRepository by delegate {
        val doctorCalls = mutableListOf<Doctor>()
        val release = CompletableDeferred<Unit>()

        override suspend fun upsertDoctor(doctor: Doctor) {
            doctorCalls += doctor
            release.await()
            delegate.upsertDoctor(doctor)
        }
    }

    @Composable private fun Directory(shown: HealthRepository, initial: HealthState) {
        val state by shown.healthState.collectAsState(initial = initial)
        val scope = rememberCoroutineScope()
        val snackbars = remember { SnackbarHostState() }
        DirectoryScreen(state, onBack = {}, repository = shown, scope = scope, snackbars = snackbars)
    }

    private fun currentState(): HealthState = runBlocking { repository.healthState.first() }

    private fun audit() = AuditStamp(1L, 1L, "local", "Household")

    @Test fun doctorContactSheetKeepsTheTypedNameAcrossRecreationAndSavesOnce() {
        val gated = GatedRepository(repository)
        val initial = currentState()
        val tester = StateRestorationTester(compose)
        tester.setContent { FamilyHealthTheme { Directory(gated, initial) } }

        compose.onNodeWithTag("directory_add_doctor").performClick()
        compose.onNodeWithTag("doctor_contact_name").performTextReplacement("Dr Asha Rao")
        compose.onNodeWithTag("doctor_contact_specialty").performTextReplacement("Cardiology")

        tester.emulateSavedInstanceStateRestore()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("doctor_contact_name").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("doctor_contact_name").assertTextContains("Dr Asha Rao")
        compose.onNodeWithTag("doctor_contact_specialty").assertTextContains("Cardiology")

        compose.onNodeWithTag("doctor_contact_save").assertIsEnabled().performClick()
        compose.waitUntil(10_000) { gated.doctorCalls.size == 1 }
        // While the save is running Save and Cancel are off, so a second tap cannot save again.
        compose.onNodeWithTag("doctor_contact_save").assertIsNotEnabled().performClick()
        compose.onNodeWithTag("doctor_contact_cancel").assertIsNotEnabled()
        gated.release.complete(Unit)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("doctor_contact_name").fetchSemanticsNodes().isEmpty() }

        assertEquals(1, gated.doctorCalls.size)
        assertEquals("Dr Asha Rao", gated.doctorCalls.single().name)
        assertEquals("Cardiology", gated.doctorCalls.single().specialty)
        assertTrue(currentState().doctors.any { it.name == "Dr Asha Rao" })
    }

    @Test fun facilitySheetSavesTheTypedFacility() {
        val initial = currentState()
        compose.setContent { FamilyHealthTheme { Directory(repository, initial) } }

        compose.onNodeWithTag("directory_add_facility").performClick()
        compose.onNodeWithTag("facility_name").performTextReplacement("Riverside Lab")
        compose.onNodeWithTag("facility_type_lab").performScrollTo().performClick()
        compose.onNodeWithTag("facility_address").performScrollTo().performTextReplacement("12 Mill Road")
        compose.onNodeWithTag("facility_save").performClick()

        compose.waitUntil(10_000) { currentState().facilities.any { it.name == "Riverside Lab" } }
        val saved = currentState().facilities.single { it.name == "Riverside Lab" }
        assertEquals(FacilityType.LAB, saved.type)
        assertEquals("12 Mill Road", saved.address)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("facility_name").fetchSemanticsNodes().isEmpty() }
    }

    @Test fun removingADoctorAsksToConfirmFirst() {
        runBlocking {
            repository.upsertFacility(Facility("fac-1", "Hill Clinic", FacilityType.CLINIC, audit = audit()))
            repository.upsertDoctor(Doctor("doc-1", "Dr Remove Me", facilityId = "fac-1", audit = audit()))
        }
        val initial = currentState()
        compose.setContent { FamilyHealthTheme { Directory(repository, initial) } }

        compose.onNodeWithTag("directory_remove_doctor_doc-1").performScrollTo().performClick()
        compose.onNodeWithTag("directory_remove_confirm").assertIsEnabled()
        // Nothing is removed until the confirmation is accepted.
        assertTrue(currentState().doctors.any { it.id == "doc-1" })

        compose.onNodeWithTag("directory_remove_cancel").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("directory_remove_confirm").fetchSemanticsNodes().isEmpty() }
        assertTrue(currentState().doctors.any { it.id == "doc-1" })

        compose.onNodeWithTag("directory_remove_doctor_doc-1").performScrollTo().performClick()
        compose.onNodeWithTag("directory_remove_confirm").performClick()
        compose.waitUntil(10_000) { currentState().doctors.none { it.id == "doc-1" } }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("directory_remove_confirm").fetchSemanticsNodes().isEmpty() }
    }
}
