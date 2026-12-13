package com.familyhealth.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.CaptureMode
import com.familyhealth.app.domain.model.DatePrecision
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.Person
import com.familyhealth.app.domain.model.Sex
import com.familyhealth.app.platform.CaptureDialog
import com.familyhealth.app.platform.PendingCapture
import com.familyhealth.app.ui.FamilyHealthTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * DESIGN-V3 slice 5 exit: the capture journey. The sheet is hosted directly with fake callbacks; the ML Kit scanner and
 * the system file picker are never started.
 */
class CaptureSheetTest {
    @get:Rule val compose = createComposeRule()

    private val stamp = AuditStamp(1L, 1L, "capture-ui", "Capture UI test")
    private val people = listOf(
        Person(id = "p1", name = "Asha", dateOfBirth = "", sex = Sex.UNSPECIFIED, colorArgb = 0xFF6C5CE7, audit = stamp),
        Person(id = "p2", name = "Ravi", dateOfBirth = "", sex = Sex.UNSPECIFIED, colorArgb = 0xFFE17055, audit = stamp),
    )
    private val staged = PendingCapture(id = "staged-1", path = "/tmp/staged-1.pdf", mime = "application/pdf", name = "scan-0001.pdf", source = "CAMERA")

    private data class Saved(
        val personId: String, val type: DocumentType, val date: String, val title: String,
        val backfill: Boolean, val extract: Boolean, val approximate: Boolean, val precision: DatePrecision,
    )

    private var scans = 0
    private var picks = 0
    private var dismissals = 0
    private val saves = mutableListOf<Saved>()

    @Composable
    private fun Sheet(pending: PendingCapture?, busy: Boolean = false, mode: CaptureMode = CaptureMode()) = FamilyHealthTheme {
        CaptureDialog(
            people = people, mode = mode, pending = pending, busy = busy,
            onScan = { scans++ }, onPick = { picks++ },
            onSave = { person, type, date, title, backfill, extract, approximate, precision ->
                saves += Saved(person, type, date, title, backfill, extract, approximate, precision)
            },
            onDismiss = { dismissals++ },
        )
    }

    private fun scrolled(tag: String) = compose.onNodeWithTag(tag).performScrollTo()

    /**
     * Ticks "Approximate" through its click action (an injected touch on the small checkbox was once lost right after a
     * cold boot) and waits for the precision chips it reveals.
     */
    private fun tickApproximate() {
        scrolled("capture_date_approximate").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("capture_date_precision_month").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun beforeStagingScanAndChooseFileCallTheirCallbacksAndSaveIsAbsent() {
        compose.setContent { Sheet(pending = null) }
        compose.onAllNodesWithTag("capture_save").assertCountEquals(0)

        compose.onNodeWithTag("capture_scan").performClick()
        assertEquals(1, scans)
        assertEquals(0, picks)

        compose.onNodeWithTag("capture_pick").performClick()
        assertEquals(1, scans)
        assertEquals(1, picks)
        assertEquals(0, dismissals)
        assertEquals(emptyList<Saved>(), saves)
    }

    @Test fun savingPassesExactlyTheEnteredValuesOnce() {
        compose.setContent { Sheet(pending = staged) }

        compose.onNodeWithTag("capture_title").performTextReplacement("Blood panel")
        scrolled("capture_type_prescription").performClick()
        tickApproximate()
        scrolled("capture_date_precision_month").performClick()
        scrolled("capture_document_date").performTextReplacement("2024-05")
        compose.onNodeWithTag("capture_save").performClick()

        assertEquals(
            listOf(Saved("p1", DocumentType.PRESCRIPTION, "2024-05", "Blood panel", backfill = false, extract = false, approximate = true, precision = DatePrecision.MONTH)),
            saves,
        )
        assertEquals(0, dismissals)
    }

    @Test fun anotherPersonAndTheOldRecordSwitchAreSaved() {
        compose.setContent { Sheet(pending = staged) }

        compose.onNodeWithText("Ravi").performClick()
        scrolled("capture_old_record").performClick()
        scrolled("capture_extract").performClick()
        compose.onNodeWithTag("capture_save").performClick()

        val saved = saves.single()
        assertEquals("p2", saved.personId)
        assertEquals("scan-0001.pdf", saved.title)
        assertEquals(DocumentType.LAB_REPORT, saved.type)
        assertEquals(true, saved.backfill)
        assertEquals(true, saved.extract)
        assertEquals(false, saved.approximate)
        assertEquals(DatePrecision.DAY, saved.precision)
    }

    @Test fun saveStaysDisabledWithAReasonUntilTitleAndDateAreValid() {
        compose.setContent { Sheet(pending = staged.copy(name = "")) }

        compose.onNodeWithTag("capture_save").assertIsNotEnabled()
        compose.onNodeWithTag("capture_save").assertTextContains("Add a title", substring = true)

        compose.onNodeWithTag("capture_title").performTextReplacement("Report")
        compose.onNodeWithTag("capture_save").assertIsEnabled()

        scrolled("capture_document_date").performTextReplacement("not a date")
        compose.onNodeWithTag("capture_save").assertIsNotEnabled()
        assertEquals(emptyList<Saved>(), saves)
    }

    @Test fun rotationKeepsTheTypedTitleTypeAndApproximateDate() {
        val tester = StateRestorationTester(compose)
        tester.setContent { Sheet(pending = staged) }

        compose.onNodeWithTag("capture_title").performTextReplacement("Discharge notes")
        scrolled("capture_type_discharge_summary").performClick()
        tickApproximate()
        scrolled("capture_date_precision_year").performClick()
        scrolled("capture_document_date").performTextReplacement("2019")

        scrolled("capture_type_discharge_summary").assertIsSelected()
        tester.emulateSavedInstanceStateRestore()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("capture_title").fetchSemanticsNodes().isNotEmpty() }

        compose.onNodeWithTag("capture_title").assertTextContains("Discharge notes")
        scrolled("capture_type_discharge_summary").assertIsSelected()
        scrolled("capture_date_precision_year").assertIsSelected()
        scrolled("capture_document_date").assertTextContains("2019")

        compose.onNodeWithTag("capture_save").performClick()
        assertEquals(
            listOf(Saved("p1", DocumentType.DISCHARGE_SUMMARY, "2019", "Discharge notes", backfill = false, extract = false, approximate = true, precision = DatePrecision.YEAR)),
            saves,
        )
    }

    @Test fun finishLaterDismissesWithoutSaving() {
        compose.setContent { Sheet(pending = staged) }

        compose.onNodeWithTag("capture_title").performTextReplacement("Half done")
        compose.onNodeWithTag("capture_finish_later").performClick()

        assertEquals(1, dismissals)
        assertEquals(emptyList<Saved>(), saves)
    }

    @Test fun whileBusyEveryActionIsDisabled() {
        compose.setContent { Sheet(pending = staged, busy = true) }

        compose.onNodeWithTag("capture_save").assertIsNotEnabled()
        compose.onNodeWithTag("capture_finish_later").assertIsNotEnabled()
    }

    @Test fun eventScopedCaptureOffersOnlyTheEventsPerson() {
        compose.setContent { Sheet(pending = null, mode = CaptureMode(personId = "p2", episodeId = "event-1")) }

        compose.onAllNodesWithTag("capture_person_chips").assertCountEquals(1)
        compose.onNodeWithText("Ravi").assertExists()
        compose.onAllNodesWithText("Asha").assertCountEquals(0)
    }
}
