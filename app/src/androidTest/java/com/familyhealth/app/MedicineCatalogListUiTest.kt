package com.familyhealth.app

import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.MedicineCatalogEntry
import com.familyhealth.app.ui.FamilyHealthTheme
import com.familyhealth.app.ui.LabAliasScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** "Your medicine catalog additions" on the lab alias screen: every addition is listed and can be removed after a confirmation. */
class MedicineCatalogListUiTest {
    @get:Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule(order = 0) val closeDatabase = closeAfterComposition { database }
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository
    private val snackbars = SnackbarHostState()

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "medicine-catalog-ui", "Medicine catalog UI")
        repository.initialize()
    }

    private fun currentState(): HealthState = runBlocking { repository.healthState.first() }

    private fun show() {
        val initial = currentState()
        compose.setContent {
            FamilyHealthTheme {
                val state by repository.healthState.collectAsState(initial = initial)
                val scope = rememberCoroutineScope()
                LabAliasScreen(state, onBack = {}, repository = repository, scope = scope, snackbars = snackbars)
            }
        }
    }

    private fun scrollTo(tag: String) {
        compose.onNode(hasScrollAction()).performScrollToNode(hasTestTag(tag))
    }

    @Test fun anAdditionIsListedAndRemovingItNeedsAConfirmation() {
        runBlocking {
            repository.upsertMedicineCatalogEntry(MedicineCatalogEntry("", "Zorbex", "", "zorbexine", audit = AuditStamp(1, 1, "local", "Test")))
            repository.upsertMedicineCatalogEntry(MedicineCatalogEntry("", "Keepex", "", "keepexine", audit = AuditStamp(1, 1, "local", "Test")))
        }
        val zorbex = currentState().medicineCatalogCustom.single { it.brand == "Zorbex" }
        val keepex = currentState().medicineCatalogCustom.single { it.brand == "Keepex" }
        show()

        scrollTo("medicine_catalog_row_${zorbex.id}")
        compose.onNodeWithTag("medicine_catalog_row_${zorbex.id}").assertIsDisplayed()
        compose.onNodeWithTag("medicine_catalog_remove_${zorbex.id}").performClick()
        // The first tap only asks; the entry is still there.
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("medicine_catalog_remove_confirm").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(2, currentState().medicineCatalogCustom.size)
        compose.onNodeWithTag("medicine_catalog_remove_cancel").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("medicine_catalog_remove_confirm").fetchSemanticsNodes().isEmpty() }
        assertEquals(2, currentState().medicineCatalogCustom.size)

        compose.onNodeWithTag("medicine_catalog_remove_${zorbex.id}").performClick()
        compose.onNodeWithTag("medicine_catalog_remove_confirm").performClick()
        compose.waitUntil(10_000) { currentState().medicineCatalogCustom.none { it.id == zorbex.id } }
        assertEquals(listOf(keepex.id), currentState().medicineCatalogCustom.map { it.id })
        assertNotNull(runBlocking { database.healthDao().medicineCatalogCustomIncludingDeleted(zorbex.id) }?.audit?.deletedAt)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("medicine_catalog_row_${zorbex.id}").fetchSemanticsNodes().isEmpty() }
        scrollTo("medicine_catalog_row_${keepex.id}")
        compose.onNodeWithTag("medicine_catalog_row_${keepex.id}").assertIsDisplayed()
    }
}
