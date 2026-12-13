package com.familyhealth.app

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.DatePrecision
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentStatus
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.Person
import com.familyhealth.app.domain.model.Sex
import com.familyhealth.app.ui.BackfillFilter
import com.familyhealth.app.ui.backfillSnapshot
import com.familyhealth.app.ui.captureMode
import com.familyhealth.app.ui.matches
import com.familyhealth.app.ui.BackfillScreen
import com.familyhealth.app.ui.FamilyHealthTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performScrollToNode
import org.junit.Rule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackfillUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun selectedPersonOwnsBackfillListCoverageAndCapture() {
        val me = person("me", "Me", 0xFF6C5CE7)
        val family = person("family", "Family", 0xFFE17055)
        val selectedRecord = document("family-record", family.id, "2025-03-10", DocumentStatus.NEEDS_REVIEW)
        val otherRecord = document("me-record", me.id, "2025-03-11", DocumentStatus.CONFIRMED)
        val unrelatedCurrent = document("family-current", family.id, "2025-03-12", DocumentStatus.CONFIRMED, isBackfill = false)

        val snapshot = backfillSnapshot(
            HealthState(
                people = listOf(me, family),
                selectedPersonId = family.id,
                documents = listOf(selectedRecord, otherRecord, unrelatedCurrent),
            ),
            family.id,
        )

        assertEquals(family.id, snapshot.personId)
        assertEquals(listOf(selectedRecord.id), snapshot.documents.map { it.id })
        assertEquals(1, snapshot.needsReviewCount)
        assertEquals(family.id, snapshot.captureMode()?.personId)
        assertTrue(snapshot.captureMode()?.isBackfill == true)
        assertEquals(2025, snapshot.coverage.single().year)
        assertEquals(3, snapshot.coverage.single().month)
        assertEquals(1, snapshot.coverage.single().countsByType[DocumentType.PRESCRIPTION])
        assertTrue(BackfillFilter.NEEDS_REVIEW.matches(selectedRecord))
        assertFalse(BackfillFilter.SAVED.matches(selectedRecord))
    }

    @Test
    fun missingSelectionFallsBackToFirstPersonAndNoPeopleCannotCapture() {
        val first = person("first", "First", 0xFF6C5CE7)
        val second = person("second", "Second", 0xFFE17055)
        val state = HealthState(
            people = listOf(first, second),
            selectedPersonId = "deleted-selection",
            documents = listOf(document("first-record", first.id, "2024-01-01", DocumentStatus.CONFIRMED)),
        )

        val fallback = backfillSnapshot(state, "deleted-selection")
        assertEquals(first.id, fallback.personId)
        assertEquals(first.id, fallback.documents.single().personId)
        assertEquals(null, backfillSnapshot(HealthState(), null).captureMode())
        assertNull(backfillSnapshot(HealthState(), null).personId)
    }

    @Test
    fun personSwitchUpdatesRowsAndRoutesCaptureAndReviewToThatPerson() {
        val me = person("me", "Me", 0xFF6C5CE7)
        val family = person("family", "Family", 0xFFE17055)
        val meRecord = document("me-record", me.id, "2025-03-11", DocumentStatus.CONFIRMED)
        val familyRecord = document("family-record", family.id, "2025-03-10", DocumentStatus.NEEDS_REVIEW)
        var captured: com.familyhealth.app.domain.model.CaptureMode? = null
        var reviewed: String? = null

        compose.setContent {
            var scopedPersonId by remember { mutableStateOf(me.id) }
            val state = HealthState(
                people = listOf(me, family),
                documents = listOf(meRecord, familyRecord),
            )
            FamilyHealthTheme {
                BackfillScreen(
                    state = state,
                    personId = scopedPersonId,
                    onBack = {},
                    onCapture = { captured = it },
                    onSelectPerson = { scopedPersonId = it },
                    onReviewDocument = { reviewed = it.id },
                    onOpenDocument = {},
                )
            }
        }

        compose.onNodeWithText("Family").performClick()
        compose.onNodeWithText("family-record").assertIsDisplayed()
        compose.onNodeWithText("me-record").assertDoesNotExist()
        compose.onNodeWithTag("backfill_capture").performClick()
        assertEquals(family.id, captured?.personId)
        assertTrue(captured?.isBackfill == true)
        compose.onNodeWithTag("backfill_action_family-record").performClick()
        assertEquals(familyRecord.id, reviewed)
    }

    @Test
    fun importFilesButtonSitsBesideCaptureAndReportsThePersonOnScreen() {
        var imported: String? = null
        compose.setContent {
            FamilyHealthTheme {
                BackfillScreen(
                    state = coverageState(),
                    personId = "me",
                    onBack = {},
                    onCapture = {},
                    onSelectPerson = {},
                    onReviewDocument = {},
                    onOpenDocument = {},
                    onImport = { imported = it },
                )
            }
        }
        compose.onNodeWithTag("backfill_capture").assertIsDisplayed()
        compose.onNodeWithTag("backfill_import").assertIsDisplayed().assertIsEnabled().performClick()
        assertEquals("me", imported)
    }

    @Test
    fun importFilesButtonIsDisabledWhenThereIsNoPerson() {
        var imported: String? = null
        compose.setContent {
            FamilyHealthTheme {
                BackfillScreen(HealthState(), null, {}, {}, {}, {}, {}, onImport = { imported = it })
            }
        }
        compose.onNodeWithTag("backfill_import").assertIsNotEnabled().performClick()
        assertNull(imported)
    }

    private fun coverageState(): HealthState {
        val me = person("me", "Me", 0xFF6C5CE7)
        return HealthState(
            people = listOf(me),
            documents = listOf(
                document("march-a", me.id, "2025-03-10", DocumentStatus.CONFIRMED),
                document("march-b", me.id, "2025-03-20", DocumentStatus.NEEDS_REVIEW),
                document("july", me.id, "2025-07-01", DocumentStatus.CONFIRMED),
                document("year-only", me.id, "2024", DocumentStatus.CONFIRMED, precision = DatePrecision.YEAR),
            ),
        )
    }

    private fun showCoverage(fontScale: Float = 1f) = compose.setContent {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
            FamilyHealthTheme {
                BackfillScreen(
                    state = coverageState(),
                    personId = "me",
                    onBack = {},
                    onCapture = {},
                    onSelectPerson = {},
                    onReviewDocument = {},
                    onOpenDocument = {},
                )
            }
        }
    }

    @Test
    fun coverageGridDescribesEachYearRowForTalkBackAndFlagsYearOnlyRecords() {
        showCoverage()
        compose.onNodeWithTag("backfill_coverage_2025").assertIsDisplayed()
            .assertContentDescriptionEquals("2025: March 2, July 1")
        compose.onNodeWithTag("backfill_coverage_2024").assertContentDescriptionEquals("2024: no records with a month")
        // The year-only count is a warning badge: colour, icon and words, announced as such.
        compose.onAllNodesWithContentDescription("Warning: 1 year-only record").assertCountEquals(1)
    }

    @Test
    fun coverageGridStaysReadableAtLargeText() = assertCoverageReadableAt(1.3f)

    @Test
    fun coverageGridStaysReadableAtTheLargestSystemTextSize() = assertCoverageReadableAt(2.0f)

    private fun assertCoverageReadableAt(fontScale: Float) {
        showCoverage(fontScale)
        compose.onNodeWithTag("backfill_coverage_2025").assertIsDisplayed()
            .assertContentDescriptionEquals("2025: March 2, July 1")
        compose.onNodeWithTag("backfill_capture").assertIsDisplayed()
    }

    private fun scrollTo(tag: String) {
        compose.onNode(hasScrollAction()).performScrollToNode(hasTestTag(tag))
    }

    @Test
    fun statusFiltersNarrowTheQueueAndKeepTheirTags() {
        showCoverage()
        scrollTo("backfill_document_march-a")
        compose.onNodeWithText("march-a").assertIsDisplayed()
        scrollTo("backfill_filter_needs_review")
        compose.onNodeWithTag("backfill_filter_needs_review").performClick()
        scrollTo("backfill_document_march-b")
        compose.onNodeWithText("march-b").assertIsDisplayed()
        compose.onAllNodesWithText("march-a").assertCountEquals(0)
        scrollTo("backfill_filter_saved")
        compose.onNodeWithTag("backfill_filter_saved").performClick()
        scrollTo("backfill_document_march-a")
        compose.onNodeWithText("march-a").assertIsDisplayed()
        compose.onAllNodesWithText("march-b").assertCountEquals(0)
    }

    private fun person(id: String, name: String, color: Long) = Person(
        id = id,
        name = name,
        dateOfBirth = "",
        sex = Sex.UNSPECIFIED,
        colorArgb = color,
        audit = audit(),
    )

    private fun document(
        id: String,
        personId: String,
        date: String,
        status: DocumentStatus,
        isBackfill: Boolean = true,
        precision: DatePrecision = DatePrecision.DAY,
    ) = HealthDocument(
        id = id,
        personId = personId,
        type = DocumentType.PRESCRIPTION,
        title = id,
        documentDate = date,
        datePrecision = precision,
        source = DocumentSource.FILE_PICKER,
        isBackfill = isBackfill,
        status = status,
        contentHash = id,
        pageCount = 1,
        originalMimeType = "application/pdf",
        originalLocalPath = "/tmp/$id.pdf",
        audit = audit(),
    )

    private fun audit() = AuditStamp(1L, 1L, "test", "Backfill UI test")
}
