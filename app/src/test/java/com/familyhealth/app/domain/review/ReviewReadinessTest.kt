package com.familyhealth.app.domain.review

import com.familyhealth.app.domain.model.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

/**
 * Slice 7 guard tests: Review safety rules in the domain, written before the Review UI changes.
 * The UI enables Confirm from [ReviewReadiness.blockers]; `toCommand` stays the backstop.
 */
class ReviewReadinessTest {
    private val stamp = AuditStamp(1, 1, "test")

    private fun draft(
        raw: String,
        type: DocumentType = DocumentType.PRESCRIPTION,
        backfill: Boolean = false,
    ): ReviewDraft {
        val document = HealthDocument("doc", "person", type, "Test", "2026-09-16", source = DocumentSource.FILE_PICKER, isBackfill = backfill, status = DocumentStatus.NEEDS_REVIEW, contentHash = "test", pageCount = 1, originalMimeType = "application/pdf", originalLocalPath = "/unused", audit = stamp)
        return ReviewDraft(document, Extraction("extraction", "doc", "test-model", promptVersion = "test", runAt = 1, rawJson = raw, audit = stamp))
    }

    private fun rawMedicine(
        brand: String = "Folitrax",
        salt: String = "Methotrexate",
        frequency: String = "WEEKLY",
        days: String = "\"TUE\"",
        times: String = "\"20:00\"",
    ) = """{"patientNameMatches":"true","medicines":[{"nameVerbatim":"Tab $brand","brand":"$brand","salt":"$salt","strength":"7.5 mg","doseAmount":1,"doseUnit":"tablet","frequencyCode":"$frequency","daysOfWeek":[$days],"timesOfDay":[$times],"confidence":0.95}]}"""

    /** Parsed from the raw AI output, then edited the way the UI would: person confirmed, row checked. */
    private class Case(val draft: ReviewDraft, val presentation: ReviewPresentation) {
        val row get() = presentation.medicines.single()
        fun with(change: (ReviewMedicineField) -> ReviewMedicineField) =
            Case(draft, presentation.copy(medicines = presentation.medicines.map(change)))
        fun blockers() = ReviewReadiness.blockers(presentation, ReviewReadiness.isPersonConfirmed(presentation), draft.document.isBackfill)
        fun kinds() = blockers().map { it.kind }
        fun command() = ReviewedExtractionMapper.toCommand(draft, presentation)
    }

    private fun case(raw: String = rawMedicine(), backfill: Boolean = false): Case {
        val draft = draft(raw, backfill = backfill)
        val parsed = ReviewedExtractionMapper.parse(draft)
        return Case(draft, parsed.copy(medicines = parsed.medicines.map { it.copy(checked = true) }))
    }

    private fun mtxDaily(frequency: String = "BD") = case(rawMedicine(frequency = frequency, days = ""))

    @Test fun scheduleForIsTheOnlyFrequencyTable() {
        listOf("OD", "bd", " TDS ", "QID", "HS", "daily").forEach { assertEquals(it, ScheduleType.DAILY, ReviewedExtractionMapper.scheduleFor(it)) }
        assertEquals(ScheduleType.WEEKLY, ReviewedExtractionMapper.scheduleFor("weekly"))
        assertEquals(ScheduleType.AS_NEEDED, ReviewedExtractionMapper.scheduleFor("SOS"))
        assertEquals(ScheduleType.AS_NEEDED, ReviewedExtractionMapper.scheduleFor("as_needed"))
        listOf("", "stat", "ALTERNATE", "Q4H", "MONTHLY").forEach { assertNull(it, ReviewedExtractionMapper.scheduleFor(it)) }
    }

    @Test fun cleanWeeklyMethotrexateIsReady() {
        val c = case()
        assertEquals(emptyList<ReviewBlocker>(), c.blockers())
        assertEquals(ScheduleType.WEEKLY, c.command().payload.plans.single().scheduleType)
    }

    @Test fun personNotConfirmedBlocks() {
        val c = case()
        val blockers = ReviewReadiness.blockers(c.presentation, personConfirmed = false, isBackfill = false)
        assertEquals(listOf(ReviewBlockerKind.PERSON_NOT_CONFIRMED), blockers.map { it.kind })
        assertEquals(ReviewRowType.PERSON, blockers.single().rowType)
        assertFalse(ReviewReadiness.isPersonConfirmed(c.presentation.copy(patientNameMatches = "unknown")))
        assertTrue(runCatching { ReviewedExtractionMapper.toCommand(c.draft, c.presentation.copy(patientNameMatches = "unknown")) }.isFailure)
    }

    @Test fun uncheckedRowsAreReportedByTypeAndIndex() {
        val med = ReviewedExtractionMapper.parse(draft(rawMedicine()))
        assertEquals(listOf(ReviewBlockerKind.MEDICINE_UNCHECKED), ReviewReadiness.blockers(med, true, false).map { it.kind })
        assertEquals(0, ReviewReadiness.blockers(med, true, false).single().rowIndex)

        val lab = ReviewedExtractionMapper.parse(draft(ReviewedExtractionMapperTest.reviewJson))
        val labKinds = ReviewReadiness.blockers(lab, true, false)
        assertTrue(labKinds.any { it.kind == ReviewBlockerKind.LAB_UNVERIFIED && it.rowType == ReviewRowType.LAB && it.rowIndex == 0 })

        val visit = ReviewedExtractionMapper.parse(draft(ReviewedExtractionMapperTest.visitSheet, DocumentType.VISIT_SHEET))
        val visitBlockers = ReviewReadiness.blockers(visit, true, false)
        assertEquals(
            listOf(ReviewBlockerKind.VITAL_UNCHECKED, ReviewBlockerKind.VISIT_UNCHECKED),
            visitBlockers.map { it.kind },
        )
        assertEquals(listOf(ReviewRowType.VITAL, ReviewRowType.VISIT), visitBlockers.map { it.rowType })

        val growth = ReviewedExtractionMapper.parse(draft(ReviewedExtractionMapperTest.growthSheetWithVaccines, DocumentType.GROWTH_SHEET))
        assertEquals(
            listOf(ReviewBlockerKind.GROWTH_UNCHECKED, ReviewBlockerKind.VACCINE_UNCHECKED),
            ReviewReadiness.blockers(growth, true, false).map { it.kind },
        )

        val bill = ReviewedExtractionMapper.parse(draft(ReviewedExtractionMapperTest.billJson, DocumentType.BILL))
        assertEquals(listOf(ReviewBlockerKind.BILL_UNCHECKED), ReviewReadiness.blockers(bill, true, false).map { it.kind })
    }

    @Test fun weeklyWithoutWeekdayBlocksAndToCommandRefuses() {
        val c = case(rawMedicine(days = ""))
        assertEquals(listOf(ReviewBlockerKind.WEEKDAY_MISSING), c.kinds())
        assertTrue(runCatching { c.command() }.isFailure)
        assertEquals(emptyList<ReviewBlockerKind>(), c.with { it.copy(daysOfWeek = "TUE") }.kinds())
    }

    @Test fun unclearFrequencyBlocksBeforeTheClick() {
        val c = case(rawMedicine(frequency = "STAT", days = ""))
        assertEquals(listOf(ReviewBlockerKind.FREQUENCY_UNCLEAR), c.kinds())
        assertTrue(runCatching { c.command() }.isFailure)
        assertEquals(listOf(ReviewBlockerKind.FREQUENCY_UNCLEAR), c.with { it.copy(times = "") }.kinds())
    }

    @Test fun missingDoseUnitAndTimesBlock() {
        val c = case(rawMedicine(frequency = "BD", days = "", salt = "Paracetamol", brand = "Calpol"))
        assertEquals(emptyList<ReviewBlockerKind>(), c.kinds())
        assertEquals(listOf(ReviewBlockerKind.DOSE_INVALID), c.with { it.copy(dose = "one") }.kinds())
        assertEquals(listOf(ReviewBlockerKind.DOSE_INVALID), c.with { it.copy(dose = "0") }.kinds())
        assertEquals(listOf(ReviewBlockerKind.UNIT_MISSING), c.with { it.copy(unit = " ") }.kinds())
        assertEquals(listOf(ReviewBlockerKind.TIMES_MISSING), c.with { it.copy(times = "") }.kinds())
        assertEquals(listOf(ReviewBlockerKind.TIMES_INVALID), c.with { it.copy(times = "08:00, 8pm") }.kinds())
        assertEquals(listOf(ReviewBlockerKind.WEEKDAY_INVALID), c.with { it.copy(daysOfWeek = "FUNDAY") }.kinds())
        // A token naming two days is not read as its first three letters.
        assertEquals(listOf(ReviewBlockerKind.WEEKDAY_INVALID), c.with { it.copy(daysOfWeek = "TUE/THU") }.kinds())
        assertEquals(listOf(2, 4), ReviewedExtractionMapper.weekdayNumbers("Tuesday, THU"))
        assertEquals(listOf(ReviewBlockerKind.DURATION_INVALID), c.with { it.copy(durationDays = "3x") }.kinds())
        assertEquals(listOf(ReviewBlockerKind.COURSE_ENDED), c.with { it.copy(durationDays = "3") }.kinds())
        assertEquals(listOf(ReviewBlockerKind.TAPER_NOT_SUPPORTED), c.with { it.copy(hasTaper = true) }.kinds())
        // As-needed medicines need no times.
        assertEquals(emptyList<ReviewBlockerKind>(), c.with { it.copy(frequency = "SOS", times = "") }.kinds())
        // History (Make current off) does not need plan fields; backfill never makes plans.
        assertEquals(emptyList<ReviewBlockerKind>(), c.with { it.copy(dose = "", unit = "", makeCurrent = false) }.kinds())
    }

    @Test fun dailyHighAlertNeedsAcknowledgementNamingTheFrequency() {
        val c = mtxDaily("BD")
        val blocker = c.blockers().single()
        assertEquals(ReviewBlockerKind.DAILY_HIGH_ALERT_UNACKNOWLEDGED, blocker.kind)
        assertEquals("BD", blocker.detail)
        assertEquals(0, blocker.rowIndex)
        assertEquals(ReviewRowType.MEDICINE, blocker.rowType)
        assertTrue(ReviewReadiness.requiresDailyHighAlertAck(c.row, isBackfill = false))
        assertEquals(emptyList<ReviewBlocker>(), c.with { it.copy(dailyHighAlertAcknowledged = true) }.blockers())
    }

    @Test fun toCommandRefusesDailyMethotrexateWithoutAcknowledgementAndAcceptsWith() {
        for (frequency in listOf("OD", "BD", "TDS", "QID", "HS", "DAILY")) {
            val c = mtxDaily(frequency)
            val failure = runCatching { c.command() }.exceptionOrNull()
            assertTrue("$frequency without ack must fail", failure is IllegalArgumentException)
            assertTrue(failure!!.message!!.contains(frequency))
            val ack = c.with { it.copy(dailyHighAlertAcknowledged = true) }.command()
            assertEquals(ScheduleType.DAILY, ack.payload.plans.single().scheduleType)
        }
    }

    @Test fun acknowledgementIsOnlyRequiredWhereTheDailyHighAlertRuleApplies() {
        // Weekly with a weekday: no acknowledgement.
        assertFalse(ReviewReadiness.requiresDailyHighAlertAck(case().row, false))
        // Not a high-alert salt.
        assertFalse(ReviewReadiness.requiresDailyHighAlertAck(case(rawMedicine(salt = "Paracetamol", brand = "Calpol", frequency = "BD", days = "")).row, false))
        // History (Make current off) and backfill never create plans.
        assertEquals(emptyList<ReviewBlockerKind>(), mtxDaily().with { it.copy(makeCurrent = false) }.kinds())
        assertEquals(emptyList<ReviewBlockerKind>(), case(rawMedicine(frequency = "BD", days = ""), backfill = true).kinds())
        // As needed is high-alert but not daily.
        assertFalse(ReviewReadiness.requiresDailyHighAlertAck(mtxDaily("SOS").row, false))
        // Weekly with all seven weekdays is daily in effect and must be acknowledged too.
        val sevenDays = case(rawMedicine(days = "\"MON\",\"TUE\",\"WED\",\"THU\",\"FRI\",\"SAT\",\"SUN\""))
        assertTrue(ReviewReadiness.requiresDailyHighAlertAck(sevenDays.row, false))
        assertEquals(listOf(ReviewBlockerKind.DAILY_HIGH_ALERT_UNACKNOWLEDGED), sevenDays.kinds())
        assertTrue(runCatching { sevenDays.command() }.isFailure)
        assertEquals(emptyList<ReviewBlockerKind>(), sevenDays.with { it.copy(dailyHighAlertAcknowledged = true) }.kinds())
    }

    @Test fun highAlertIsDetectedOnTheEffectiveSaltThatWillBeStored() {
        // Salt blank: the stored salt is the name, so "Methotrexate 7.5" is high-alert.
        val c = case(rawMedicine(brand = "Methotrexate 7.5", salt = "", frequency = "OD", days = ""))
        assertTrue(ReviewReadiness.requiresDailyHighAlertAck(c.row, false))
        assertEquals(listOf(ReviewBlockerKind.DAILY_HIGH_ALERT_UNACKNOWLEDGED), c.kinds())
        assertTrue(runCatching { c.command() }.isFailure)
        val acked = c.with { it.copy(dailyHighAlertAcknowledged = true) }.command()
        assertEquals("Methotrexate 7.5", acked.payload.medicines.single().salt)
    }

    @Test fun nameSayingMethotrexateWithADifferentSaltIsABlockerNotASilentPass() {
        val c = case(rawMedicine(brand = "Methotrexate 7.5", salt = "folic acid", frequency = "OD", days = ""))
        assertEquals(listOf(ReviewBlockerKind.SALT_MISMATCH), c.kinds())
        assertTrue(runCatching { c.command() }.exceptionOrNull()!!.message!!.contains("methotrexate"))
        // It blocks even as history, because the stored Medicine record would carry the wrong salt.
        assertEquals(listOf(ReviewBlockerKind.SALT_MISMATCH), c.with { it.copy(makeCurrent = false) }.kinds())
        assertTrue(runCatching { c.with { it.copy(makeCurrent = false) }.command() }.isFailure)
        // Fixing the salt clears the mismatch; the daily acknowledgement then applies.
        val fixed = c.with { it.copy(salt = "Methotrexate") }
        assertEquals(listOf(ReviewBlockerKind.DAILY_HIGH_ALERT_UNACKNOWLEDGED), fixed.kinds())
        // A brand that does not say methotrexate with a different salt is simply not high-alert.
        assertEquals(emptyList<ReviewBlockerKind>(), case(rawMedicine(brand = "Folitrax", salt = "folic acid", frequency = "OD", days = "")).kinds())
    }

    @Test fun dailyFrequencyWithAWeekdaySubsetIsRefusedNotSilentlyRestricted() {
        // AI output "OD" + ["TUE"] used to become DAILY restricted to Tuesdays without anyone seeing it.
        val c = case(rawMedicine(frequency = "OD", days = "\"TUE\"", salt = "Paracetamol", brand = "Calpol"))
        assertEquals("TUE", c.row.daysOfWeek)
        val blocker = c.blockers().single()
        assertEquals(ReviewBlockerKind.FREQUENCY_DAYS_MISMATCH, blocker.kind)
        assertEquals("OD", blocker.detail)
        assertTrue(runCatching { c.command() }.isFailure)
        // Either resolution is explicit: clear the weekdays (every day) or choose Weekly.
        val everyDay = c.with { it.copy(daysOfWeek = "") }
        assertEquals(emptyList<ReviewBlockerKind>(), everyDay.kinds())
        assertEquals(emptyList<Int>(), everyDay.command().payload.plans.single().daysOfWeek)
        val weekly = c.with { it.copy(frequency = "WEEKLY") }
        assertEquals(emptyList<ReviewBlockerKind>(), weekly.kinds())
        assertEquals(listOf(2), weekly.command().payload.plans.single().daysOfWeek)
        // All seven days is the same as every day and is allowed for a daily frequency.
        assertEquals(emptyList<ReviewBlockerKind>(), c.with { it.copy(daysOfWeek = "MON,TUE,WED,THU,FRI,SAT,SUN") }.kinds())
        // For methotrexate the mismatch also blocks (and is not mistaken for an acknowledgement case).
        assertEquals(listOf(ReviewBlockerKind.FREQUENCY_DAYS_MISMATCH), case(rawMedicine(frequency = "OD", days = "\"TUE\"")).kinds())
    }

    @Test fun correctedJsonCarriesTheAcknowledgementForAudit() {
        val acked = mtxDaily("BD").with { it.copy(dailyHighAlertAcknowledged = true) }
        val json = Json.parseToJsonElement(acked.command().correctedJson).jsonObject
        assertEquals(true, json["medicines"]!!.jsonArray.single().jsonObject["dailyHighAlertAcknowledged"]?.jsonPrimitive?.boolean)
        // A stale acknowledgement on a row where it does not apply is not recorded as given.
        val stale = case().with { it.copy(dailyHighAlertAcknowledged = true) }
        val staleJson = Json.parseToJsonElement(stale.command().correctedJson).jsonObject
        assertEquals(false, staleJson["medicines"]!!.jsonArray.single().jsonObject["dailyHighAlertAcknowledged"]?.jsonPrimitive?.boolean)
    }

    @Test fun acknowledgementIsNeverRestoredFromSavedDraftOrConfirmedJson() {
        val acked = mtxDaily("BD").with { it.copy(dailyHighAlertAcknowledged = true) }
        val saved = ReviewedExtractionMapper.draftJson(acked.presentation)
        assertFalse(saved.contains("dailyHighAlertAcknowledged"))
        val reopened = ReviewedExtractionMapper.parse(acked.draft.copy(
            extraction = acked.draft.extraction.copy(correctedJson = saved), correctedJson = saved,
        ))
        assertTrue("the row's other confirmations still restore", reopened.medicines.single().checked)
        assertFalse(reopened.medicines.single().dailyHighAlertAcknowledged)
        assertEquals(listOf(ReviewBlockerKind.DAILY_HIGH_ALERT_UNACKNOWLEDGED), ReviewReadiness.blockers(reopened.copy(patientNameMatches = "true"), true, false).map { it.kind })

        val confirmed = ReviewedExtractionMapper.correctedJson(acked.presentation)
        val reread = ReviewedExtractionMapper.parse(acked.draft.copy(
            extraction = acked.draft.extraction.copy(correctedJson = confirmed), correctedJson = confirmed,
        ))
        assertFalse(reread.medicines.single().dailyHighAlertAcknowledged)
    }

    @Test fun applyEditClearsConfirmationsWhenTheRowChanges() {
        val base = mtxDaily("BD").row.copy(dailyHighAlertAcknowledged = true, checked = true)
        for (changed in listOf(
            base.copy(frequency = "OD"), base.copy(dose = "2"), base.copy(unit = "mg"), base.copy(daysOfWeek = "TUE"),
            base.copy(salt = "x"), base.copy(name = "x"), base.copy(times = "09:00"), base.copy(makeCurrent = false),
        )) {
            val result = base.applyEdit(changed)
            assertFalse("ack must clear for $changed", result.dailyHighAlertAcknowledged)
            assertFalse("checked must clear for $changed", result.checked)
        }
        // Toggling only the checkbox keeps the acknowledgement; toggling only the acknowledgement keeps the checkbox.
        assertTrue(base.applyEdit(base.copy(checked = false)).dailyHighAlertAcknowledged)
        assertFalse(base.applyEdit(base.copy(checked = false)).checked)
        val unacked = base.copy(dailyHighAlertAcknowledged = false)
        assertTrue(unacked.applyEdit(unacked.copy(dailyHighAlertAcknowledged = true)).dailyHighAlertAcknowledged)
        assertTrue(unacked.applyEdit(unacked.copy(dailyHighAlertAcknowledged = true)).checked)
        assertSame(base, base.applyEdit(base.copy()))
        // A box ticked together with a real change survives, matching the existing Review behaviour.
        val unchecked = base.copy(checked = false)
        val both = unchecked.applyEdit(unchecked.copy(checked = true, dose = "2"))
        assertTrue(both.checked)
        assertFalse(both.dailyHighAlertAcknowledged)
    }

    @Test fun blockersAreEmptyExactlyWhenToCommandSucceeds() {
        val presentations = mutableListOf<Triple<String, ReviewDraft, ReviewPresentation>>()
        fun add(label: String, draft: ReviewDraft, edit: (ReviewPresentation) -> ReviewPresentation = { it }) {
            val parsed = ReviewedExtractionMapper.parse(draft)
            presentations += Triple(label, draft, edit(parsed))
        }
        fun checkAll(p: ReviewPresentation) = p.copy(
            medicines = p.medicines.map { it.copy(checked = true) },
            labResults = p.labResults.map { it.copy(verified = true) },
            vitals = p.vitals.map { it.copy(checked = true) },
            growth = p.growth?.copy(checked = true),
            vaccinesGiven = p.vaccinesGiven.map { it.copy(checked = true) },
            bill = p.bill?.copy(checked = true),
            visit = p.visit?.copy(checked = true),
        )
        val documents = listOf(
            Triple("prescription", draft(ReviewedExtractionMapperTest.prescription), DocumentType.PRESCRIPTION),
            Triple("visit", draft(ReviewedExtractionMapperTest.visitSheet, DocumentType.VISIT_SHEET), DocumentType.VISIT_SHEET),
            Triple("discharge", draft(ReviewedExtractionMapperTest.dischargeSummary, DocumentType.DISCHARGE_SUMMARY), DocumentType.DISCHARGE_SUMMARY),
            Triple("growth", draft(ReviewedExtractionMapperTest.growthSheetWithVaccines, DocumentType.GROWTH_SHEET), DocumentType.GROWTH_SHEET),
            Triple("vaccine card", draft(ReviewedExtractionMapperTest.vaccineCardJson, DocumentType.VACCINE_CARD), DocumentType.VACCINE_CARD),
            Triple("bill", draft(ReviewedExtractionMapperTest.billJson, DocumentType.BILL), DocumentType.BILL),
            Triple("lab and history medicine", draft(ReviewedExtractionMapperTest.reviewJson, DocumentType.LAB_REPORT), DocumentType.LAB_REPORT),
        )
        for ((label, d, _) in documents) {
            add("$label unchecked", d) { it.copy(patientNameMatches = "true") }
            add("$label checked", d) { checkAll(it.copy(patientNameMatches = "true")) }
            add("$label checked, person unknown", d) { checkAll(it).copy(patientNameMatches = "unknown") }
        }

        // Medicine matrix: every frequency/weekday/salt/brand/acknowledgement/make-current combination.
        for (frequency in listOf("OD", "BD", "DAILY", "WEEKLY", "SOS", "AS_NEEDED", "", "stat"))
            for (days in listOf("", "TUE", "MON, TUE", "MON,TUE,WED,THU,FRI,SAT,SUN", "FUNDAY"))
                for ((brand, salt) in listOf(
                    "Folitrax" to "Methotrexate", "Methotrexate 7.5" to "", "Methotrexate 7.5" to "folic acid",
                    "Calpol" to "Paracetamol", "Folitrax" to "",
                ))
                    for (ack in listOf(false, true))
                        for (current in listOf(true, false))
                            for (backfill in listOf(false, true)) {
                                val d = draft(rawMedicine(brand = brand, salt = salt, frequency = "WEEKLY", days = ""), backfill = backfill)
                                add("med $frequency/$days/$brand/$salt/ack=$ack/current=$current/backfill=$backfill", d) { p ->
                                    p.copy(patientNameMatches = "true", medicines = p.medicines.map {
                                        it.copy(
                                            frequency = frequency, daysOfWeek = days, checked = true, makeCurrent = current && !backfill,
                                            dailyHighAlertAcknowledged = ack, times = if (frequency == "SOS" || frequency == "AS_NEEDED") "" else "20:00",
                                        )
                                    })
                                }
                            }
        // Single-field plan problems.
        for (change in listOf<(ReviewMedicineField) -> ReviewMedicineField>(
            { it.copy(dose = "") }, { it.copy(dose = "0") }, { it.copy(dose = "-1") }, { it.copy(dose = "NaN") }, { it.copy(unit = "") },
            { it.copy(times = "") }, { it.copy(times = "8pm") }, { it.copy(times = "08:00, 20:00") }, { it.copy(durationDays = "0") },
            { it.copy(durationDays = "x") }, { it.copy(durationDays = "1") }, { it.copy(durationDays = "3000") }, { it.copy(hasTaper = true) },
            { it.copy(name = "", salt = "") }, { it.copy(name = "", salt = "Methotrexate") }, { it.copy(checked = false) },
        )) {
            add("single-field", draft(rawMedicine(salt = "Paracetamol", brand = "Calpol", frequency = "BD", days = ""))) { p ->
                p.copy(patientNameMatches = "true", medicines = p.medicines.map { change(it.copy(checked = true)) })
            }
        }

        assertTrue("fixture set too small", presentations.size > 1000)
        var ready = 0
        var refused = 0
        for ((label, d, p) in presentations) {
            val personConfirmed = ReviewReadiness.isPersonConfirmed(p)
            val blockers = ReviewReadiness.blockers(p, personConfirmed, d.document.isBackfill)
            val failure = runCatching { ReviewedExtractionMapper.toCommand(d, p) }.exceptionOrNull()
            assertEquals("drift for $label: blockers=${blockers.map { it.kind }} toCommand=${failure?.message}", blockers.isEmpty(), failure == null)
            if (failure == null) ready++ else refused++
        }
        assertTrue("some fixtures must be ready ($ready) and some refused ($refused)", ready > 50 && refused > 50)
    }
}
