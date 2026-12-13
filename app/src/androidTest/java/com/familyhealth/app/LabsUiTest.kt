package com.familyhealth.app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.width
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentStatus
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.LabFlag
import com.familyhealth.app.domain.model.LabReport
import com.familyhealth.app.domain.model.LabResult
import com.familyhealth.app.domain.model.LabTest
import com.familyhealth.app.domain.model.Person
import com.familyhealth.app.domain.model.Sex
import com.familyhealth.app.ui.FamilyHealthTheme
import com.familyhealth.app.ui.LabsScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** DESIGN-V3 slice 6: the Labs screen on the kit (wrapping picker, worded flags, range bar, person chips). */
class LabsUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val testName = "Glycated haemoglobin (HbA1c)"

    private fun audit() = AuditStamp(1L, 1L, "test", "Labs UI test")

    private fun person(id: String, name: String, color: Long) =
        Person(id = id, name = name, dateOfBirth = "", sex = Sex.UNSPECIFIED, colorArgb = color, audit = audit())

    private fun result(id: String, date: String, value: Double, flag: LabFlag) = LabResult(
        id = id, labReportId = "report-$id", personId = "ada", code = "hba1c", valueNumber = value, unitAsPrinted = "mmol/L",
        referenceLow = 0.0, referenceHigh = 6.0, flag = flag, sampleDate = date, verified = true, audit = audit(),
    )

    private fun document(id: String) = HealthDocument(
        id = id, personId = "ada", type = DocumentType.LAB_REPORT, title = "Lab report $id", documentDate = "2026-09-01",
        source = DocumentSource.FILE_PICKER, isBackfill = false, status = DocumentStatus.CONFIRMED, contentHash = id, pageCount = 1,
        originalMimeType = "application/pdf", originalLocalPath = "/tmp/$id.pdf", audit = audit(),
    )

    private fun report(resultId: String) = LabReport(
        id = "report-$resultId", personId = "ada", documentId = "doc-$resultId", sampleDate = "2026-01-01", audit = audit(),
    )

    private fun state(extra: List<LabResult> = emptyList()) = HealthState(
        people = listOf(person("ada", "Ada", 0xFF6C5CE7), person("ben", "Ben", 0xFFE17055)),
        labCatalog = listOf(
            LabTest(code = "hba1c", displayName = testName, category = "Diabetes", canonicalUnit = "mmol/L"),
        ),
        labReports = listOf(report("old"), report("new"), report("odd")),
        documents = listOf(document("doc-old"), document("doc-new"), document("doc-odd")),
        recentLabs = listOf(
            result("old", "2026-03-01", 4.5, LabFlag.NORMAL),
            result("new", "2026-09-01", 8.0, LabFlag.HIGH),
        ) + extra,
    )

    private var opened: String? = null

    private fun show(fontScale: Float = 1f, initialPerson: String = "ada", extra: List<LabResult> = emptyList()) = compose.setContent {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
            FamilyHealthTheme {
                var scoped by remember { mutableStateOf(initialPerson) }
                LabsScreen(state(extra), scoped, onBack = {}, onOpenDocument = { opened = it.id }, onSelectPerson = { scoped = it })
            }
        }
    }

    private fun scrollTo(tag: String) {
        compose.onNode(hasScrollAction()).performScrollToNode(hasTestTag(tag))
    }

    @Test
    fun pickerShowsTheDisplayNameNotTheRawCode() {
        show()
        compose.onNodeWithTag("labs_test_hba1c").assertIsDisplayed().assert(hasText(testName)).assertIsSelected()
        compose.onAllNodes(hasText("hba1c")).assertCountEquals(0)
    }

    @Test
    fun highResultShowsAWordedBadgeAndARangeBarWithAnAccessibleDescription() {
        show()
        // Latest value in the chart header and the result card both carry the worded badge, never colour alone.
        scrollTo("labs_result_new")
        assertTrue(compose.onAllNodesWithContentDescription("Alert: High").fetchSemanticsNodes().isNotEmpty())
        compose.onAllNodesWithTag("labs_range_bar")[0]
            .assertContentDescriptionEquals("8 mmol/L is above the range 0 to 6")
        scrollTo("labs_result_old")
        assertTrue(compose.onAllNodesWithContentDescription("Done: Normal").fetchSemanticsNodes().isNotEmpty())
        compose.onAllNodes(hasTestTag("labs_range_bar") and hasContentDescriptionStartingWith("4.5 mmol/L")).assertCountEquals(1)
    }

    @Test
    fun aResultInAnUnknownUnitSaysWhyItIsNotOnTheChartAndOthersSayNothing() {
        show(extra = listOf(result("odd", "2026-06-01", 5.0, LabFlag.NORMAL).copy(unitAsPrinted = "xyz")))
        scrollTo("labs_result_odd")
        compose.onNodeWithTag("labs_result_unit_unknown_odd")
            .assert(hasText("Unit \u201cxyz\u201d isn\u2019t recognised for $testName, so this result isn\u2019t on the chart."))
        compose.onAllNodesWithTag("labs_result_unit_unknown_new").assertCountEquals(0)
        compose.onAllNodesWithTag("labs_result_unit_unknown_old").assertCountEquals(0)
    }
    @Test
    fun openOriginalOpensTheLinkedDocument() {
        show()
        scrollTo("labs_result_new")
        compose.onAllNodesWithTag("labs_open_original")[0].performClick()
        assertEquals("doc-new", opened)
    }

    @Test
    fun everyResultHasAHistoryLinkThatOpensItsHistory() {
        show()
        scrollTo("labs_result_new")
        compose.onAllNodesWithTag("audit_history_open")[0].performClick()
        compose.onNodeWithTag("audit_history_entity").assertExists()
        compose.onNodeWithTag("audit_history_close").performClick()
        compose.onAllNodesWithTag("audit_history_entity").assertCountEquals(0)
    }

    @Test
    fun pickerWrapsAtFontScale2WithNoHorizontalScroll() {
        show(fontScale = 2f)
        compose.onNodeWithTag("labs_test_picker").assertIsDisplayed()
        compose.onNodeWithTag("labs_test_hba1c").assertIsDisplayed()
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange)).assertCountEquals(0)
        val rootWidth = compose.onRoot().getUnclippedBoundsInRoot().width
        val picker = compose.onNodeWithTag("labs_test_picker").getUnclippedBoundsInRoot()
        assertTrue("picker ${picker.right} must fit in $rootWidth", picker.right <= rootWidth)
    }

    @Test
    fun personChipsSwitchThePersonAndExposeTheSelectedState() {
        show()
        compose.onNode(hasText("Ada") and isSelectable()).assertIsSelected()
        compose.onNodeWithTag("labs_test_hba1c").assertIsDisplayed()

        compose.onNode(hasText("Ben") and isSelectable()).performClick()
        compose.onNode(hasText("Ben") and isSelectable()).assertIsSelected()
        // Ben has no verified results, so his screen shows no test picker.
        compose.onAllNodesWithTag("labs_test_picker").assertCountEquals(0)

        compose.onNode(hasText("Ada") and isSelectable()).performClick()
        compose.onNode(hasText("Ada") and isSelectable()).assertIsSelected()
        compose.onNodeWithTag("labs_test_hba1c").assertIsDisplayed()
    }

    private fun hasContentDescriptionStartingWith(prefix: String) = SemanticsMatcher("content description starts with $prefix") { node ->
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it.startsWith(prefix) } == true
    }
}
