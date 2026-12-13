package com.familyhealth.app.ui

import com.familyhealth.app.domain.review.ReviewBillField
import com.familyhealth.app.domain.review.ReviewBlocker
import com.familyhealth.app.domain.review.ReviewBlockerKind
import com.familyhealth.app.domain.review.ReviewGrowthField
import com.familyhealth.app.domain.review.ReviewLabField
import com.familyhealth.app.domain.review.ReviewMedicineField
import com.familyhealth.app.domain.review.ReviewPresentation
import com.familyhealth.app.domain.review.ReviewReadiness
import com.familyhealth.app.domain.review.ReviewRowType
import com.familyhealth.app.domain.review.ReviewSecondRead
import com.familyhealth.app.domain.review.ReviewVisitField
import com.familyhealth.app.domain.review.ReviewVitalField
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pure rules behind the Review screen (slice 7): weekday chips, the "to check" count and blocker row keys. */
class ReviewUiRulesTest {
    private fun medicine(
        frequency: String = "OD",
        days: String = "",
        confidence: Double = 0.95,
        unreadable: Boolean = false,
        checked: Boolean = true,
    ) = ReviewMedicineField(
        asWritten = "Tab Folitrax 7.5", name = "Folitrax", salt = "Methotrexate", strength = "7.5 mg", dose = "1", unit = "tablet",
        frequency = frequency, times = "20:00", daysOfWeek = days, food = "ANY", confidence = confidence, unreadable = unreadable,
        makeCurrent = true, checked = checked,
    )

    private fun presentation(
        medicines: List<ReviewMedicineField> = emptyList(),
        labs: List<ReviewLabField> = emptyList(),
    ) = ReviewPresentation(
        documentId = "d", extractionId = "e", documentDate = "2026-09-16", patientNameMatches = "true",
        medicines = medicines, labResults = labs, vitals = emptyList(), growth = null, vaccinesGiven = emptyList(),
        bill = null, nextVisit = null, visit = null, warnings = emptyList(), correctedJson = "{}",
    )

    @Test fun choosingAWeekdayOnADailyRowMakesItWeeklyOnThatDay() {
        val changed = medicine(frequency = "OD").withWeekdayToggled(2)
        assertEquals("WEEKLY", changed.frequency)
        assertEquals("TUE", changed.daysOfWeek)
    }

    @Test fun choosingAWeekdayOnAWeeklyRowTogglesIt() {
        val two = medicine(frequency = "WEEKLY", days = "TUE").withWeekdayToggled(5)
        assertEquals("WEEKLY", two.frequency)
        assertEquals("TUE, FRI", two.daysOfWeek)
        assertEquals("FRI", two.withWeekdayToggled(2).daysOfWeek)
    }

    @Test fun aDailyRowWithAWeekdayAlreadyChosenBecomesWeeklyKeepingIt() {
        val changed = medicine(frequency = "BD", days = "MON").withWeekdayToggled(4)
        assertEquals("WEEKLY", changed.frequency)
        assertEquals("MON, THU", changed.daysOfWeek)
    }

    @Test fun theWeekdayChipResolvesADailyMethotrexateBlocker() {
        val daily = presentation(listOf(medicine(frequency = "OD")))
        assertTrue(ReviewReadiness.blockers(daily, personConfirmed = true, isBackfill = false, today = LocalDate.parse("2026-11-03"))
            .any { it.kind == ReviewBlockerKind.DAILY_HIGH_ALERT_UNACKNOWLEDGED })
        val weekly = presentation(listOf(medicine(frequency = "OD").withWeekdayToggled(2)))
        assertTrue(ReviewReadiness.blockers(weekly, personConfirmed = true, isBackfill = false, today = LocalDate.parse("2026-11-03")).isEmpty())
    }

    @Test fun toCheckCountsUncertainRowsNotYetCheckedWithTheSameRuleAsTheBadge() {
        val lab = ReviewLabField("ALT", "ALT", "30", "U/L", "0", "40", confidence = 0.5, unreadable = false)
        val p = presentation(
            medicines = listOf(
                medicine(confidence = 0.55, checked = false),
                medicine(confidence = 0.55, checked = true),
                medicine(confidence = 0.95, unreadable = true, checked = false),
                medicine(confidence = 0.95, checked = false),
            ),
            labs = listOf(lab, lab.copy(confidence = 0.9)),
        )
        assertEquals(3, reviewUncertainCount(p))
        assertEquals(0, reviewUncertainCount(presentation()))
    }

    private val today = LocalDate.parse("2026-11-03")
    private fun weekly(confidence: Double, checked: Boolean = false) =
        medicine(frequency = "WEEKLY", days = "TUE", confidence = confidence, checked = checked)

    @Test fun aSecondReadDifferenceMakesARowUncertainAndCountsItUntilChecked() {
        val p = presentation(
            medicines = listOf(weekly(0.95), weekly(0.95), weekly(0.95, checked = true)),
        ).let { it.copy(secondRead = ReviewSecondRead(medicines = setOf(1, 2))) }
        assertTrue(p.medicineNeedsCheck(1))
        assertFalse(p.medicineNeedsCheck(0))
        // Row 2 differs too but is already checked, so only row 1 is left to look at.
        assertEquals(1, reviewUncertainCount(p))
    }

    @Test fun theFirstBlockerIsTheFirstOneAsDisplayedNotInDataOrder() {
        val p = presentation(medicines = listOf(weekly(0.95), weekly(0.5), weekly(0.95)))
        val dataOrder = ReviewReadiness.blockers(p, personConfirmed = true, isBackfill = false, today = today)
        assertEquals(listOf(0, 1, 2), dataOrder.map { it.rowIndex })
        val shown = reviewBlockersInDisplayOrder(dataOrder, p)
        assertEquals(listOf(1, 0, 2), shown.map { it.rowIndex })
        assertEquals("medicine_1", shown.first().itemKey())
    }

    @Test fun aSecondReadRowIsShownFirstEvenWhenItsConfidenceIsHigh() {
        val p = presentation(medicines = listOf(weekly(0.95), weekly(0.95), weekly(0.95)))
            .copy(secondRead = ReviewSecondRead(medicines = setOf(2)))
        val shown = reviewBlockersInDisplayOrder(ReviewReadiness.blockers(p, true, false, today), p)
        assertEquals(listOf(2, 0, 1), shown.map { it.rowIndex })
    }

    @Test fun blockersFollowTheSectionOrderOfTheForm() {
        val lab = ReviewLabField("ALT", "ALT", "30", "U/L", "0", "40", confidence = 0.9, unreadable = false)
        val p = presentation(medicines = listOf(weekly(0.95)), labs = listOf(lab, lab.copy(confidence = 0.4)))
            .copy(
                vitals = listOf(ReviewVitalField("PULSE", "80", "", "bpm", 0.9)),
                growth = ReviewGrowthField("2026-09-16", "9", "70", "44", 0.9),
                visit = ReviewVisitField(),
                bill = ReviewBillField("2026-09-16", "", emptyList(), "1", "INR", "LAB", ""),
            )
        val order = reviewBlockersInDisplayOrder(
            // Reversed on purpose: only the display rules may decide the order.
            ReviewReadiness.blockers(p, personConfirmed = false, isBackfill = false, today = today).reversed(), p,
        ).map { it.rowType to it.rowIndex }
        assertEquals(
            listOf(
                ReviewRowType.PERSON to -1,
                ReviewRowType.MEDICINE to 0,
                ReviewRowType.LAB to 1, // the uncertain lab first
                ReviewRowType.LAB to 0,
                ReviewRowType.VITAL to 0,
                ReviewRowType.VISIT to -1, // the form shows the visit section before growth, vaccines and the bill
                ReviewRowType.GROWTH to -1,
                ReviewRowType.BILL to -1,
            ),
            order,
        )
    }

    @Test fun everyBlockerRowTypeHasAListKey() {
        assertEquals("owner", ReviewBlocker(ReviewBlockerKind.PERSON_NOT_CONFIRMED, ReviewRowType.PERSON).itemKey())
        assertEquals("owner", ReviewBlocker(ReviewBlockerKind.DOCUMENT_DATE_INVALID, ReviewRowType.DOCUMENT).itemKey())
        assertEquals("medicine_2", ReviewBlocker(ReviewBlockerKind.WEEKDAY_MISSING, ReviewRowType.MEDICINE, 2).itemKey())
        assertEquals("lab_0", ReviewBlocker(ReviewBlockerKind.LAB_UNVERIFIED, ReviewRowType.LAB, 0).itemKey())
        assertEquals("vital_1", ReviewBlocker(ReviewBlockerKind.VITAL_UNCHECKED, ReviewRowType.VITAL, 1).itemKey())
        assertEquals("growth", ReviewBlocker(ReviewBlockerKind.GROWTH_UNCHECKED, ReviewRowType.GROWTH).itemKey())
        assertEquals("vaccine_3", ReviewBlocker(ReviewBlockerKind.VACCINE_UNCHECKED, ReviewRowType.VACCINE, 3).itemKey())
        assertEquals("bill", ReviewBlocker(ReviewBlockerKind.BILL_UNCHECKED, ReviewRowType.BILL).itemKey())
        assertEquals("visit", ReviewBlocker(ReviewBlockerKind.VISIT_UNCHECKED, ReviewRowType.VISIT).itemKey())
        assertFalse(ReviewRowType.entries.any { ReviewBlocker(ReviewBlockerKind.DOSE_INVALID, it, 0).itemKey().isBlank() })
    }
}
