package com.familyhealth.app

import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.LabCustomTest
import com.familyhealth.app.domain.model.LabTestAlias
import com.familyhealth.app.domain.model.LabValueType
import com.familyhealth.app.ui.FamilyHealthTheme
import com.familyhealth.app.ui.LabAliasScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Your own lab tests on the lab alias screen: the add sheet validates as you type, saves once, and removal is refused while a test is in use. */
class LabCustomTestUiTest {
    @get:Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule(order = 0) val closeDatabase = closeAfterComposition { database }
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository
    private val snackbars = SnackbarHostState()

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "lab-custom-ui", "Lab custom UI")
        repository.initialize()
    }

    private fun currentState(): HealthState = runBlocking { repository.healthState.first() }

    private fun audit() = AuditStamp(1L, 1L, "local", "Household")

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

    private fun sheetClosed() = compose.onAllNodesWithTag("lab_custom_name").fetchSemanticsNodes().isEmpty()

    @Test fun theAddSheetStaysOffUntilTheTestIsValidThenSavesOnceAndListsIt() {
        show()
        scrollTo("lab_custom_add")
        compose.onNodeWithTag("lab_custom_add").assertIsDisplayed().performClick()

        compose.onNodeWithTag("lab_custom_save").assertIsNotEnabled()
        // A built-in code is refused, and the button says why.
        compose.onNodeWithTag("lab_custom_code").performTextReplacement("hb")
        compose.onNodeWithTag("lab_custom_name").performTextReplacement("My haemoglobin")
        compose.onNodeWithTag("lab_custom_unit").performTextReplacement("g/dL")
        compose.onNodeWithTag("lab_custom_save").assertIsNotEnabled().assertTextContains("built-in", substring = true)

        compose.onNodeWithTag("lab_custom_code").performTextReplacement("zinc")
        compose.onNodeWithTag("lab_custom_name").performTextReplacement("Zinc")
        compose.onNodeWithTag("lab_custom_unit").performTextReplacement("")
        // A numeric test needs a unit.
        compose.onNodeWithTag("lab_custom_save").assertIsNotEnabled().assertTextContains("unit is required", substring = true)
        compose.onNodeWithTag("lab_custom_unit").performTextReplacement("ug/dL")
        compose.onNodeWithTag("lab_custom_save").assertIsEnabled().performClick()

        compose.waitUntil(10_000) { currentState().labCustomTests.any { it.code == "ZINC" } }
        compose.waitUntil(10_000) { sheetClosed() }
        val saved = currentState().labCustomTests.single()
        assertEquals("Zinc", saved.displayName)
        assertEquals("ug/dL", saved.canonicalUnit)
        assertEquals(LabValueType.NUMBER, saved.valueType)
        assertTrue(currentState().labCatalog.any { it.code == "ZINC" })
        scrollTo("lab_custom_row_ZINC")
        compose.onNodeWithTag("lab_custom_row_ZINC").assertIsDisplayed()
        assertEquals(1, runBlocking { database.healthDao().changesForEntity("LabCustomTest", "ZINC").size })
    }

    @Test fun aTextTestNeedsNoUnitAndAPanelCanBePicked() {
        show()
        scrollTo("lab_custom_add")
        compose.onNodeWithTag("lab_custom_add").performClick()

        compose.onNodeWithTag("lab_custom_code").performTextReplacement("HPYLORI")
        compose.onNodeWithTag("lab_custom_name").performTextReplacement("H. pylori")
        compose.onNodeWithTag("lab_custom_kind_text").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("lab_custom_unit").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("lab_custom_panel_RFT").performScrollTo().performClick()
        compose.onNodeWithTag("lab_custom_save").assertIsEnabled().performClick()

        compose.waitUntil(10_000) { currentState().labCustomTests.any { it.code == "HPYLORI" } }
        val saved = currentState().labCustomTests.single()
        assertEquals(LabValueType.TEXT, saved.valueType)
        assertEquals(null, saved.canonicalUnit)
        assertEquals("RFT", saved.panelCode)
        assertEquals("Renal function tests", currentState().labCatalog.single { it.code == "HPYLORI" }.category)
    }

    @Test fun aTestInUseIsRefusedWithTheReasonAndAFreeOneIsRemovedAfterConfirming() {
        runBlocking {
            repository.upsertLabCustomTest(LabCustomTest("ZINC", "Zinc", canonicalUnit = "ug/dL", audit = audit()), isNew = true)
            repository.upsertLabCustomTest(LabCustomTest("COPPER", "Copper", canonicalUnit = "ug/dL", audit = audit()), isNew = true)
            repository.upsertLabTestAlias(LabTestAlias("alias-zn", aliasText = "Serum Zn", code = "ZINC", audit = audit()))
        }
        show()

        scrollTo("lab_custom_remove_ZINC")
        compose.onNodeWithTag("lab_custom_remove_ZINC").performClick()
        compose.onNodeWithTag("lab_custom_remove_confirm").performClick()
        compose.waitUntil(10_000) { snackbars.currentSnackbarData?.visuals?.message?.contains("1 alias") == true }
        assertEquals(setOf("COPPER", "ZINC"), currentState().labCustomTests.map { it.code }.toSet())

        scrollTo("lab_custom_remove_COPPER")
        compose.onNodeWithTag("lab_custom_remove_COPPER").performClick()
        compose.onNodeWithTag("lab_custom_remove_confirm").performClick()
        compose.waitUntil(10_000) { currentState().labCustomTests.none { it.code == "COPPER" } }
        assertEquals(listOf("ZINC"), currentState().labCustomTests.map { it.code })
    }
}
