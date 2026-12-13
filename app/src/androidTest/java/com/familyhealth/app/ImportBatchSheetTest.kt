package com.familyhealth.app

import android.view.KeyEvent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.familyhealth.app.domain.logic.ImportBatch
import com.familyhealth.app.domain.logic.ImportBatchFile
import com.familyhealth.app.domain.logic.ImportBatchSettings
import com.familyhealth.app.domain.logic.ImportFileStatus
import com.familyhealth.app.domain.logic.ImportRejection
import com.familyhealth.app.domain.logic.ImportSummary
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.DatePrecision
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.Person
import com.familyhealth.app.domain.model.Sex
import com.familyhealth.app.platform.ImportBatchSheet
import com.familyhealth.app.platform.ImportBatchHost
import com.familyhealth.app.platform.ImportSessionState
import com.familyhealth.app.ui.FamilyHealthTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** The bulk-import batch sheet: person, type and date are required and none is guessed; Save and Cancel report once. */
class ImportBatchSheetTest {
    @get:Rule val compose = createComposeRule()

    private val stamp = AuditStamp(1L, 1L, "import-ui", "Import UI test")
    private val people = listOf(
        Person(id = "p1", name = "Asha", dateOfBirth = "", sex = Sex.UNSPECIFIED, colorArgb = 0xFF6C5CE7, audit = stamp),
        Person(id = "p2", name = "Ravi", dateOfBirth = "", sex = Sex.UNSPECIFIED, colorArgb = 0xFFE17055, audit = stamp),
    )
    private val saves = mutableListOf<ImportBatchSettings>()
    private var cancels = 0

    private fun file(id: String, status: ImportFileStatus, rejection: ImportRejection? = null) =
        ImportBatchFile(id, "$id.pdf", "application/pdf", 10L, DocumentSource.FILE_PICKER, status, rejection)

    private val batch = ImportBatch(
        "b1", 1L,
        listOf(file("a", ImportFileStatus.STAGED), file("b", ImportFileStatus.STAGED), file("c", ImportFileStatus.REJECTED, ImportRejection.TOO_LARGE)),
    )

    private fun show(batch: ImportBatch = this.batch, initialPersonId: String? = "p1") = compose.setContent {
        FamilyHealthTheme {
            ImportBatchSheet(people, batch, initialPersonId, onSave = { saves += it }, onCancel = { cancels++ })
        }
    }

    private fun scrolled(tag: String) = compose.onNodeWithTag(tag).performScrollTo()

    @Test fun saveStaysOffUntilPersonTypeAndADateAreAllChosen() {
        show(initialPersonId = null)
        compose.onNodeWithTag("import_save").assertIsNotEnabled()
        compose.onNodeWithText("Choose whose record this is.").assertExists()

        compose.onNodeWithText("Ravi").performClick()
        compose.onNodeWithTag("import_save").assertIsNotEnabled()
        compose.onNodeWithText("Choose a document type.").assertExists()

        scrolled("import_type_prescription").performClick()
        compose.onNodeWithTag("import_save").assertIsNotEnabled()
        compose.onNodeWithText("Enter a valid date for the precision you chose.").assertExists()

        scrolled("import_document_date").performTextReplacement("2019")
        compose.onNodeWithTag("import_save").assertIsNotEnabled()
        scrolled("import_date_approximate").performClick()
        scrolled("import_date_precision_year").performClick()
        compose.onNodeWithTag("import_save").assertIsEnabled()
    }

    @Test fun savingPassesTheChosenValuesWithOldRecordOnAndReadingOffByDefault() {
        show()
        scrolled("import_old_record").assertIsOn()
        scrolled("import_extract").assertIsOff()
        scrolled("import_type_lab_report").performClick()
        scrolled("import_document_date").performTextReplacement("2019-05")
        scrolled("import_date_approximate").performClick()
        scrolled("import_date_precision_month").performClick()
        compose.onNodeWithTag("import_date_precision_month").assertIsSelected()
        compose.onNodeWithTag("import_document_date").assertTextContains("2019-05")
        compose.onNodeWithTag("import_save").assertIsEnabled().performClick()

        assertEquals(
            listOf(ImportBatchSettings("p1", DocumentType.LAB_REPORT, "2019-05", true, DatePrecision.MONTH, isBackfill = true, readWithAi = false)),
            saves,
        )
        assertEquals(0, cancels)
    }

    @Test fun theOldRecordSwitchAndReadWithAiAreCarriedIntoTheSettings() {
        show()
        scrolled("import_old_record").performClick()
        scrolled("import_extract").performClick()
        scrolled("import_type_bill").performClick()
        scrolled("import_document_date").performTextReplacement("2026-01-31")
        compose.onNodeWithTag("import_save").performClick()
        assertEquals(
            listOf(ImportBatchSettings("p1", DocumentType.BILL, "2026-01-31", false, DatePrecision.DAY, isBackfill = false, readWithAi = true)),
            saves,
        )
    }

    @Test fun cancelReportsOnceAndSavesNothing() {
        show()
        compose.onNodeWithTag("import_cancel").performClick()
        assertEquals(1, cancels)
        assertEquals(emptyList<ImportBatchSettings>(), saves)
    }

    @Test fun aBatchWithNothingImportableCannotBeSaved() {
        show(ImportBatch("b2", 1L, listOf(file("a", ImportFileStatus.REJECTED, ImportRejection.WRONG_TYPE))))
        scrolled("import_type_other").performClick()
        scrolled("import_document_date").performTextReplacement("2020-02-02")
        compose.onNodeWithTag("import_save").assertIsNotEnabled()
        compose.onNodeWithText("None of the chosen files can be imported.").assertExists()
    }

    /** The system back key, delivered to the focused window (the dialog when one is showing). */
    private fun pressBack() {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitForIdle()
    }

    private val chosen = ImportBatchSettings("p1", DocumentType.LAB_REPORT, "2019", true, DatePrecision.YEAR, isBackfill = true, readWithAi = false)

    private fun host(state: ImportSessionState, onResume: () -> Unit = {}, onDiscard: () -> Unit = {}, onRetry: () -> Unit = {}, onDismiss: () -> Unit = {}) =
        compose.setContent {
            FamilyHealthTheme {
                ImportBatchHost(state, people, onSave = {}, onCancel = {}, onDismiss = onDismiss, onResume = onResume, onDiscard = onDiscard, onRetry = onRetry)
            }
        }

    @Test fun anInterruptedBatchWithSettingsOffersContinueAndDiscard() {
        var resumed = 0
        var discarded = 0
        val leftover = ImportBatch(
            "b3", 1L,
            listOf(file("a", ImportFileStatus.IMPORTED), file("b", ImportFileStatus.STAGED), file("c", ImportFileStatus.STAGED), file("d", ImportFileStatus.STAGED), file("e", ImportFileStatus.REJECTED, ImportRejection.EMPTY)),
            chosen,
        )
        host(ImportSessionState.Resume(leftover), onResume = { resumed++ }, onDiscard = { discarded++ })
        compose.onNodeWithTag("import_resume").assertExists()
        compose.onNodeWithText("An import of 4 files was interrupted. 3 still to import.", substring = true).assertExists()

        compose.onNodeWithTag("import_resume_continue").performClick()
        assertEquals(1, resumed)
        assertEquals(0, discarded)
        compose.onNodeWithTag("import_resume_discard").performClick()
        assertEquals(1, discarded)
    }

    @Test fun theResumePromptCannotBeDismissedByBack() {
        host(ImportSessionState.Resume(ImportBatch("b4", 1L, listOf(file("a", ImportFileStatus.STAGED)), chosen)))
        pressBack()
        compose.onNodeWithTag("import_resume").assertExists()
    }

    @Test fun theProgressDialogReadsImportingNOfTotalAndIgnoresBack() {
        host(ImportSessionState.Running(finished = 11, total = 40))
        compose.onNodeWithText("Importing 12 of 40…").assertExists()
        pressBack()
        compose.onNodeWithTag("import_running").assertExists()
    }

    @Test fun theSummaryOffersRetryOnlyWhenAFailedFileStillHasItsCopy() {
        var retries = 0
        host(
            ImportSessionState.Done(ImportSummary(imported = 3, duplicates = 0, unreadable = 2, anyFromDrive = false), note = null, batchId = "b5", retryable = 2),
            onRetry = { retries++ },
        )
        compose.onNodeWithText("Retry 2 failed").assertExists()
        compose.onNodeWithTag("import_retry").performClick()
        assertEquals(1, retries)
    }

    @Test fun theSummaryHasNoRetryWhenNothingCanBeRetried() {
        host(ImportSessionState.Done(ImportSummary(imported = 3, duplicates = 0, unreadable = 2, anyFromDrive = false), note = null))
        compose.onNodeWithTag("import_summary").assertExists()
        compose.onNodeWithTag("import_retry").assertDoesNotExist()
    }

    @Test fun theSummaryDialogNamesEachCountAndTheDriveNote() {
        compose.setContent {
            FamilyHealthTheme {
                ImportBatchHost(
                    ImportSessionState.Done(ImportSummary(imported = 5, duplicates = 2, unreadable = 1, anyFromDrive = true), note = null),
                    people, onSave = {}, onCancel = {}, onDismiss = { cancels++ },
                )
            }
        }
        compose.onNodeWithText("Imported 5 · 2 duplicates skipped · 1 could not be read", substring = true).assertExists()
        compose.onNodeWithText("Files from Drive are copied into your Family Health folder.", substring = true).assertExists()
        compose.onNodeWithTag("import_summary_ok").performClick()
        assertEquals(1, cancels)
    }
}
