package com.familyhealth.app.domain.review

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentStatus
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.Extraction
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.model.ReviewDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Spec 6.3: second-read differences land on the right row, and a row's box becomes a page plus rectangle. */
class ReviewSecondReadAndRegionsTest {
    private val stamp = AuditStamp(1, 1, "test")

    private fun draft(raw: String, type: DocumentType, disagreements: List<String> = emptyList(), promptVersion: String = "test"): ReviewDraft {
        val document = HealthDocument(
            "doc", "person", type, "Test", "2026-09-16", source = DocumentSource.FILE_PICKER, isBackfill = false,
            status = DocumentStatus.NEEDS_REVIEW, contentHash = "test", pageCount = 3, originalMimeType = "application/pdf",
            originalLocalPath = "/unused", audit = stamp,
        )
        return ReviewDraft(
            document,
            Extraction("extraction", "doc", "test-model", promptVersion = promptVersion, runAt = 1, rawJson = raw, disagreements = disagreements, audit = stamp),
        )
    }

    private fun medicine(name: String) = """{"nameVerbatim":"$name","brand":"$name","frequencyCode":"OD","confidence":0.95,"unreadable":false}"""

    private val prescription = """{"documentDate":{"value":"2026-09-16"},"patientNameMatches":"true","medicines":[${medicine("A")},${medicine("B")},${medicine("C")}]}"""

    // ---- disagreement path -> row ----

    @Test fun aDisagreementOnMedicinesIndexOneFlagsThatRowAndLeavesTheOthers() {
        val parsed = ReviewedExtractionMapper.parse(draft(prescription, DocumentType.PRESCRIPTION, listOf("medicines[1].doseAmount")))
        assertEquals(setOf(1), parsed.secondRead.medicines)
        // The row shown as a badge is not repeated as a warning line.
        assertTrue(parsed.warnings.none { it.contains("medicines[1]") })
    }

    @Test fun theModelsOwnNamesMapToTheRowTypes() {
        val result = ReviewSecondReadMapper.resolve(
            listOf("medicines[0].brand", "results[2].valueVerbatim", "vitals[1].value1", "entries[3].batch", "vaccinesGivenToday[0].site", "nextVaccines[1].dueDate"),
            medicineCount = 1, labCount = 3, vitalCount = 2, vaccineCount = 4, nextVaccineCount = 2,
            hasGrowth = false, hasBill = false, hasVisit = false,
        )
        assertEquals(setOf(0), result.secondRead.medicines)
        assertEquals(setOf(2), result.secondRead.labResults)
        assertEquals(setOf(1), result.secondRead.vitals)
        assertEquals(setOf(3, 0), result.secondRead.vaccinesGiven)
        assertEquals(setOf(1), result.secondRead.nextVaccines)
        assertTrue(result.unmappedPaths.isEmpty())
    }

    @Test fun aRowThePresentationDoesNotShowStaysAWarning() {
        // medicines[5] exists only in the second read (the shown list has 3); vitals are not shown for a prescription.
        val parsed = ReviewedExtractionMapper.parse(
            draft(prescription, DocumentType.PRESCRIPTION, listOf("medicines[5]", "vitals[0].value1", "nextVisit.date")),
        )
        assertTrue(parsed.secondRead.medicines.isEmpty())
        assertTrue(parsed.secondRead.vitals.isEmpty())
        assertEquals(
            listOf("Second read disagrees: medicines[5]", "Second read disagrees: vitals[0].value1", "Second read disagrees: nextVisit.date"),
            parsed.warnings,
        )
    }

    @Test fun rowIndexesAreTheRawArrayIndexesEvenWhenEarlierRowsAreBlank() {
        // The mapper shows every array element, so a blank row 0 does not shift the flagged row 2.
        val raw = """{"documentDate":{"value":"2026-09-16"},"patientNameMatches":"true","medicines":[{},${medicine("B")},${medicine("C")}]}"""
        val parsed = ReviewedExtractionMapper.parse(draft(raw, DocumentType.PRESCRIPTION, listOf("medicines[2].unreadable")))
        assertEquals(3, parsed.medicines.size)
        assertEquals(setOf(2), parsed.secondRead.medicines)
        assertEquals("C", parsed.medicines[2].name)
    }

    @Test fun aConfidenceOrRegionDifferenceAloneIsNotAContentDisagreement() {
        val result = ReviewSecondReadMapper.resolve(
            listOf("medicines[0].confidence", "medicines[1].region.x"),
            medicineCount = 2, labCount = 0, vitalCount = 0, vaccineCount = 0, nextVaccineCount = 0,
            hasGrowth = false, hasBill = false, hasVisit = false,
        )
        assertTrue(result.secondRead.medicines.isEmpty())
        assertEquals(2, result.unmappedPaths.size)
    }

    @Test fun singleInstanceSectionsAreFlaggedNotReordered() {
        val bill = """{"documentDate":{"value":"2026-09-16"},"patientNameMatches":"true","date":{"value":"2026-09-16"},"items":[{"description":"x","amount":1}],"total":1,"currency":"INR","category":"LAB"}"""
        val billParsed = ReviewedExtractionMapper.parse(draft(bill, DocumentType.BILL, listOf("items[0].amount", "total")))
        assertTrue(billParsed.secondRead.bill)
        assertTrue(billParsed.warnings.isEmpty())

        val growth = """{"documentDate":{"value":"2026-09-16"},"patientNameMatches":"true","visitDate":{"value":"2026-09-16"},"measurements":{"weightKg":9.5,"confidence":0.9},"vaccinesGivenToday":[],"nextVaccines":[]}"""
        val growthParsed = ReviewedExtractionMapper.parse(draft(growth, DocumentType.GROWTH_SHEET, listOf("measurements.weightKg")))
        assertTrue(growthParsed.secondRead.growth)
        assertFalse(growthParsed.secondRead.bill)
        assertTrue(growthParsed.warnings.isEmpty())
    }

    @Test fun aGrowthSheetMapsItsVaccinesGivenTodayAndNextVaccines() {
        val raw = """{"documentDate":{"value":"2026-09-16"},"patientNameMatches":"true","visitDate":{"value":"2026-09-16"},"measurements":{"confidence":0.9},"vaccinesGivenToday":[{"nameVerbatim":"MMR","confidence":0.9},{"nameVerbatim":"OPV","confidence":0.9}],"nextVaccines":[{"nameVerbatim":"DPT","confidence":0.9}]}"""
        val parsed = ReviewedExtractionMapper.parse(draft(raw, DocumentType.GROWTH_SHEET, listOf("vaccinesGivenToday[1].batch", "nextVaccines[0].dueDate")))
        assertEquals(setOf(1), parsed.secondRead.vaccinesGiven)
        assertEquals(setOf(0), parsed.secondRead.nextVaccines)
    }

    // ---- page base, boxes and rows ----

    private fun lab(page: Any?, x: Any? = 0.1, y: Any? = 0.2, w: Any? = 0.5, h: Any? = 0.05) =
        """{"testNameVerbatim":"ALT","valueVerbatim":"30","confidence":0.9,"unreadable":false,"region":{"page":$page,"x":$x,"y":$y,"width":$w,"height":$h}}"""

    private fun labs(vararg rows: String) = """{"results":[${rows.joinToString(",")}]}"""

    @Test fun newPromptVersionsAreOneBasedSoPageOneIsTheFirstPage() {
        val regions = ReviewRegions.parse(labs(lab(1), lab(2)), "medical-extraction-v2", pageCount = 3)
        assertEquals(0, regions.labResults.getValue(0).page)
        assertEquals(1, regions.labResults.getValue(1).page)
        val claude = ReviewRegions.parse(labs(lab(1)), "medical-extraction-v2-claude", pageCount = 3)
        assertEquals(0, claude.labResults.getValue(0).page)
        // A page 0 under the 1-based prompt is invalid, not "the first page".
        assertNull(ReviewRegions.parse(labs(lab(0)), "medical-extraction-v2", pageCount = 3).labResults[0])
    }

    @Test fun olderExtractionsAreZeroBasedOnlyWhenAPageZeroAppears() {
        val zeroBased = ReviewRegions.parse(labs(lab(0), lab(1)), "medical-extraction-v1", pageCount = 3)
        assertEquals(0, zeroBased.labResults.getValue(0).page)
        assertEquals(1, zeroBased.labResults.getValue(1).page)
        val oneBased = ReviewRegions.parse(labs(lab(1), lab(2)), "medical-extraction-v1", pageCount = 3)
        assertEquals(0, oneBased.labResults.getValue(0).page)
        assertEquals(1, oneBased.labResults.getValue(1).page)
        val unknownVersion = ReviewRegions.parse(labs(lab(1)), "test", pageCount = 3)
        assertEquals(0, unknownVersion.labResults.getValue(0).page)
    }

    @Test fun aPagePastTheEndIsClampedWhenTheCountIsKnown() {
        assertEquals(1, ReviewRegions.parse(labs(lab(9)), "medical-extraction-v2", pageCount = 2).labResults.getValue(0).page)
        assertEquals(8, ReviewRegions.parse(labs(lab(9)), "medical-extraction-v2", pageCount = null).labResults.getValue(0).page)
    }

    @Test fun invalidBoxesAreIgnored() {
        val rows = arrayOf(
            lab(1, x = 1.5), lab(1, y = -0.1), lab(1, w = 0), lab(1, h = -1), lab(1, x = "null"),
            lab(1, x = 12, y = 40, w = 100, h = 20), // 0-1000 style coordinates
            """{"testNameVerbatim":"ALT","region":{"x":0.1,"y":0.2,"width":0.5,"height":0.05}}""", // no page
            lab("1.5"), lab(null), lab("\"two\""),
            lab(1),
        )
        val regions = ReviewRegions.parse(labs(*rows), "medical-extraction-v2", pageCount = 3)
        assertEquals(setOf(rows.lastIndex), regions.labResults.keys)
    }

    @Test fun aBoxThatOverhangsThePageEdgeIsTrimmedToIt() {
        val region = ReviewRegions.parse(labs(lab(1, x = 0.8, y = 0.9, w = 0.5, h = 0.5)), "medical-extraction-v2", pageCount = 1).labResults.getValue(0)
        assertEquals(0.2, region.width, 1e-9)
        assertEquals(0.1, region.height, 1e-9)
    }

    @Test fun regionsMapToTheRowsOfEachSectionByOriginalIndex() {
        val raw = """{
            "medicines":[{"nameVerbatim":"A"},{"nameVerbatim":"B","region":{"page":2,"x":0.1,"y":0.1,"width":0.3,"height":0.1}}],
            "results":[${lab(1)},{"testNameVerbatim":"B"},${lab(3)}],
            "vitals":[{"type":"BP","region":{"page":1,"x":0.2,"y":0.3,"width":0.2,"height":0.05}}],
            "entries":[{"nameVerbatim":"MMR","region":{"page":1,"x":0.2,"y":0.6,"width":0.2,"height":0.05}}]
        }"""
        val regions = ReviewRegions.parse(raw, "medical-extraction-v2", pageCount = 3)
        assertEquals(setOf(1), regions.medicines.keys)
        assertEquals(1, regions.medicines.getValue(1).page)
        assertEquals(setOf(0, 2), regions.labResults.keys)
        assertEquals(2, regions.labResults.getValue(2).page)
        assertEquals(setOf(0), regions.vitals.keys)
        assertEquals(setOf(0), regions.vaccinesGiven.keys)
        assertEquals(regions.labResults.getValue(2), regions.forKey("lab_2"))
        assertEquals(regions.medicines.getValue(1), regions.forKey("medicine_1"))
        assertNull(regions.forKey("lab_1"))
        assertNull(regions.forKey("owner"))
        assertNull(regions.forKey("bill"))
    }

    @Test fun growthSheetVaccinesGivenTodayAreReadAndGarbageIsNotFatal() {
        val growth = """{"vaccinesGivenToday":[{"nameVerbatim":"OPV","region":{"page":1,"x":0.1,"y":0.1,"width":0.2,"height":0.1}}]}"""
        assertEquals(setOf(0), ReviewRegions.parse(growth, "medical-extraction-v2", pageCount = 1).vaccinesGiven.keys)
        assertEquals(ReviewRowRegions.None, ReviewRegions.parse("{not json", "medical-extraction-v2", pageCount = 1))
        assertEquals(ReviewRowRegions.None, ReviewRegions.parse("""{"results":[null,1,{"region":null}]}""", "medical-extraction-v2", pageCount = 1))
    }
}
