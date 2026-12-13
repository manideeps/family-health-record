package com.familyhealth.app

import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.Bill
import com.familyhealth.app.domain.model.BillCategory
import com.familyhealth.app.domain.model.ClaimStatus
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentStatus
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.Person
import com.familyhealth.app.domain.model.Sex
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.ui.BillsScreen
import com.familyhealth.app.ui.FamilyHealthTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** DESIGN-V3 slice 6: Bills on the kit (a worded claim-status badge, a claim-status sheet that saves once). */
class BillsUiTest {
    @get:Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule(order = 0) val closeDatabase = closeAfterComposition { database }
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "bills-ui", "Bills UI")
        repository.initialize()
    }

    /** Records the claim-status save and holds it open until [release]; every other call goes to the real repository. */
    private class RecordingRepository(private val delegate: HealthRepository) : HealthRepository by delegate {
        val calls = mutableListOf<Pair<String, ClaimStatus>>()
        val release = CompletableDeferred<Unit>()

        override suspend fun updateBillClaimStatus(billId: String, status: ClaimStatus) {
            calls += billId to status
            release.await()
        }
    }

    private fun audit() = AuditStamp(1L, 1L, "test", "Bills UI test")

    private fun state(status: ClaimStatus) = HealthState(
        people = listOf(Person(id = "ada", name = "Ada", dateOfBirth = "", sex = Sex.UNSPECIFIED, colorArgb = 0xFF6C5CE7, audit = audit())),
        documents = listOf(
            HealthDocument(
                id = "doc-bill", personId = "ada", type = DocumentType.BILL, title = "Pharmacy bill", documentDate = "2026-09-01",
                source = DocumentSource.FILE_PICKER, isBackfill = false, status = DocumentStatus.CONFIRMED, contentHash = "bill",
                pageCount = 1, originalMimeType = "application/pdf", originalLocalPath = "/tmp/bill.pdf", audit = audit(),
            ),
        ),
        bills = listOf(
            Bill(
                id = "bill-1", personId = "ada", documentId = "doc-bill", date = "2026-09-01", amount = 1200.0,
                category = BillCategory.PHARMACY, insuranceClaimStatus = status, audit = audit(),
            ),
        ),
    )

    @Test fun claimStatusBadgeCarriesWordsForEveryStatus() {
        var current by mutableStateOf(state(ClaimStatus.NONE))
        compose.setContent {
            val scope = rememberCoroutineScope()
            FamilyHealthTheme { BillsScreen(current, repository, scope, SnackbarHostState(), {}) }
        }
        listOf(
            ClaimStatus.NONE to "Note: Claim not tracked",
            ClaimStatus.TO_CLAIM to "Needs review: To claim",
            ClaimStatus.SUBMITTED to "Note: Claim submitted",
            ClaimStatus.SETTLED to "Done: Claim settled",
        ).forEach { (status, words) ->
            compose.runOnIdle { current = state(status) }
            compose.onNode(hasContentDescription(words)).assertExists()
        }
    }

    @Test fun aBillStaysEditableAfterItsDocumentWasDeleted() {
        compose.setContent {
            val scope = rememberCoroutineScope()
            // The deleted document is no longer in the state; the bill, which was saved from it, is.
            FamilyHealthTheme { BillsScreen(state(ClaimStatus.NONE).copy(documents = emptyList()), repository, scope, SnackbarHostState(), {}) }
        }
        compose.onNodeWithTag("bill_claim_status").assertIsEnabled()
    }

    @Test fun claimStatusSheetUpdatesOnce() {
        val recording = RecordingRepository(repository)
        compose.setContent {
            val scope = rememberCoroutineScope()
            FamilyHealthTheme { BillsScreen(state(ClaimStatus.NONE), recording, scope, SnackbarHostState(), {}) }
        }
        compose.onNodeWithTag("bill_claim_status").assertIsEnabled().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("bill_claim_save").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("bill_claim_option_submitted").performClick()
        compose.onNodeWithTag("bill_claim_save").performClick()
        compose.waitUntil(10_000) { recording.calls.size == 1 }
        // While the save is running the button and Cancel are off, so a second tap cannot save again.
        compose.onNodeWithTag("bill_claim_save").assertIsNotEnabled().performClick()
        compose.onNodeWithTag("bill_claim_cancel").assertIsNotEnabled()
        recording.release.complete(Unit)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("bill_claim_save").fetchSemanticsNodes().isEmpty() }

        assertEquals(listOf("bill-1" to ClaimStatus.SUBMITTED), recording.calls)
    }
}
