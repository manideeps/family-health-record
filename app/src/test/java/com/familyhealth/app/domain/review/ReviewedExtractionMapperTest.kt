package com.familyhealth.app.domain.review

import com.familyhealth.app.domain.model.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class ReviewedExtractionMapperTest {
    private val stamp = AuditStamp(1, 1, "test")
    private fun draft(
        backfill: Boolean = false,
        raw: String = prescription,
        type: DocumentType = DocumentType.PRESCRIPTION,
    ): ReviewDraft {
        val document = HealthDocument("doc", "person", type, "Test", "2026-09-16", source = DocumentSource.FILE_PICKER, isBackfill = backfill, status = DocumentStatus.NEEDS_REVIEW, contentHash = "test", pageCount = 1, originalMimeType = "application/pdf", originalLocalPath = "/unused", audit = stamp)
        return ReviewDraft(document, Extraction("extraction", "doc", "test-model", promptVersion = "test", runAt = 1, rawJson = raw, audit = stamp))
    }
    @Test fun uncheckedExtractionCannotActivateMedicine() {
        val draft = draft()
        assertTrue(runCatching { ReviewedExtractionMapper.toCommand(draft, ReviewedExtractionMapper.parse(draft)) }.isFailure)
    }
    @Test fun confirmedWeeklyPrescriptionKeepsWeeklySchedule() {
        val draft = draft()
        val parsed = ReviewedExtractionMapper.parse(draft)
        val command = ReviewedExtractionMapper.toCommand(draft, parsed.copy(medicines = parsed.medicines.map { it.copy(checked = true) }))
        val plan = command.payload.plans.single()
        assertEquals(ScheduleType.WEEKLY, plan.scheduleType)
        assertEquals(listOf(7), plan.daysOfWeek)
        assertEquals(listOf("20:00"), plan.times)
        assertEquals(1, command.payload.prescriptionItems.size)
        assertEquals("Do not take daily", command.payload.prescriptionItems.single().instructions)
        assertTrue(command.correctedJson.contains("Do not take daily"))
    }
    @Test fun backfillNeverPromotesEvenIfAnEditedToggleIsTrue() {
        val draft = draft(backfill = true)
        val parsed = ReviewedExtractionMapper.parse(draft)
        val command = ReviewedExtractionMapper.toCommand(draft, parsed.copy(medicines = parsed.medicines.map { it.copy(checked = true, makeCurrent = true) }))
        assertTrue(command.payload.plans.isEmpty())
        assertEquals(1, command.payload.prescriptionItems.size)
    }
    @Test fun historicalPrescriptionKeepsItsEventWhenReviewCreatesAVisit() {
        val original = draft(backfill = true)
        val draft = original.copy(document = original.document.copy(episodeId = "surgery"))
        val parsed = ReviewedExtractionMapper.parse(draft)
        val command = ReviewedExtractionMapper.toCommand(draft, parsed.copy(medicines = parsed.medicines.map { it.copy(checked = true) }))
        assertEquals("surgery", command.payload.visit?.episodeId)
        assertTrue(command.payload.plans.isEmpty())
    }
    @Test fun patientMismatchNeedsExplicitCorrection() {
        val draft = draft(raw = prescription.replace("\"true\"", "\"false\""))
        val parsed = ReviewedExtractionMapper.parse(draft)
        assertTrue(runCatching { ReviewedExtractionMapper.toCommand(draft, parsed.copy(medicines = parsed.medicines.map { it.copy(checked = true) })) }.isFailure)
    }
    @Test fun correctedReviewRoundTripsHumanChecksMappingsAndUnknownFields() {
        val initial = draft(raw = reviewJson)
        val draft = initial.copy(extraction = initial.extraction.copy(correctedJson = reviewJson))
        val parsed = ReviewedExtractionMapper.parse(draft)
        assertTrue(parsed.medicines.single().checked)
        assertFalse(parsed.medicines.single().makeCurrent)
        assertEquals("ALT", parsed.labResults.single().testName)
        assertTrue(parsed.labResults.single().verified)
        val edited = parsed.copy(
            patientNameMatches = "true",
            documentDate = "2026-10-01",
            medicines = parsed.medicines.map { it.copy(checked = true, makeCurrent = false, name = "Human corrected brand") },
            labResults = parsed.labResults.map { it.copy(testName = "ALT", verified = true, value = "31") },
            nextVisit = ReviewAppointmentField("2026-11-20", listOf("CBC", "LFT"), approximate = true),
        )
        val corrected = ReviewedExtractionMapper.correctedJson(edited)
        val reopenedDraft = draft.copy(extraction = draft.extraction.copy(correctedJson = corrected), correctedJson = corrected)
        val reopened = ReviewedExtractionMapper.parse(reopenedDraft)
        assertEquals("true", reopened.patientNameMatches)
        assertEquals("2026-10-01", reopened.documentDate)
        assertTrue(reopened.medicines.single().checked)
        assertFalse(reopened.medicines.single().makeCurrent)
        assertEquals("Human corrected brand", reopened.medicines.single().name)
        assertTrue(reopened.labResults.single().verified)
        assertEquals("ALT", reopened.labResults.single().testName)
        assertEquals(listOf("CBC", "LFT"), reopened.nextVisit?.orders)
        assertEquals("2026-11-20", reopened.nextVisit?.date)
        assertTrue(reopened.nextVisit?.approximate == true)
        val root = Json.parseToJsonElement(corrected).jsonObject
        assertEquals("keep me", root["unknownTop"]?.jsonPrimitive?.content)
        assertEquals("medicine unknown", root["medicines"]!!.jsonArray.single().jsonObject["unknownMedicineField"]?.jsonPrimitive?.content)
        assertEquals("date unknown", root["documentDate"]!!.jsonObject["verbatim"]?.jsonPrimitive?.content)
        assertEquals("keep", root["nextVisit"]!!.jsonObject["orders"]!!.jsonArray.first().jsonObject["unknownOrderField"]?.jsonPrimitive?.content)
    }
    @Test fun reopeningBackfillNeverRestoresSavedMakeCurrent() {
        val raw = prescription.replace("\"instructions\":\"Do not take daily\"", "\"instructions\":\"Do not take daily\",\"humanChecked\":true,\"makeCurrent\":true")
        val original = draft(backfill = true, raw = raw)
        val reopened = ReviewedExtractionMapper.parse(original.copy(extraction = original.extraction.copy(correctedJson = raw)))
        assertTrue(reopened.medicines.single().checked)
        assertFalse(reopened.medicines.single().makeCurrent)
    }
    @Test fun rawAiFlagsCannotStandInForHumanReview() {
        val initial = draft(raw = reviewJson)
        val parsed = ReviewedExtractionMapper.parse(initial)
        assertFalse(parsed.medicines.single().checked)
        assertFalse(parsed.labResults.single().verified)
        assertTrue(runCatching { ReviewedExtractionMapper.toCommand(initial, parsed.copy(patientNameMatches = "true")) }.isFailure)
    }
    @Test fun unfinishedDraftRoundTripsInvalidStringsChecksAndUnknownFields() {
        val initial = draft(raw = reviewJson)
        val parsed = ReviewedExtractionMapper.parse(initial)
        val edited = parsed.copy(
            documentDate = "2026-0",
            medicines = parsed.medicines.map { it.copy(dose = "1.", times = "08:", durationDays = "3x", checked = true) },
            labResults = parsed.labResults.map { it.copy(value = "<", refLow = "4.", refHigh = "??", verified = true) },
            nextVisit = ReviewAppointmentField("2026-1", listOf("CBC (fasting?)"), approximate = true),
        )
        val saved = ReviewedExtractionMapper.draftJson(edited)
        val reopened = ReviewedExtractionMapper.parse(initial.copy(
            extraction = initial.extraction.copy(correctedJson = saved), correctedJson = saved,
        ))
        assertEquals("2026-0", reopened.documentDate)
        assertEquals("1.", reopened.medicines.single().dose)
        assertEquals("08:", reopened.medicines.single().times)
        assertEquals("3x", reopened.medicines.single().durationDays)
        assertTrue(reopened.medicines.single().checked)
        assertEquals("<", reopened.labResults.single().value)
        assertEquals("4.", reopened.labResults.single().refLow)
        assertEquals("??", reopened.labResults.single().refHigh)
        assertTrue(reopened.labResults.single().verified)
        assertEquals("2026-1", reopened.nextVisit?.date)
        assertEquals(listOf("CBC (fasting?)"), reopened.nextVisit?.orders)
        val root = Json.parseToJsonElement(saved).jsonObject
        assertEquals("keep me", root["unknownTop"]?.jsonPrimitive?.content)
        assertEquals(1, root["_reviewEditor"]?.jsonObject?.get("version")?.jsonPrimitive?.int)
        assertTrue(runCatching { ReviewedExtractionMapper.toCommand(initial, reopened.copy(patientNameMatches = "true")) }.isFailure)
    }
    @Test fun unfinishedDraftPreservesExplicitlyClearedDates() {
        val initial = draft(raw = reviewJson)
        val parsed = ReviewedExtractionMapper.parse(initial)
        val saved = ReviewedExtractionMapper.draftJson(parsed.copy(
            documentDate = "",
            nextVisit = parsed.nextVisit?.copy(date = ""),
        ))
        val reopened = ReviewedExtractionMapper.parse(initial.copy(
            extraction = initial.extraction.copy(correctedJson = saved), correctedJson = saved,
        ))
        assertEquals("", reopened.documentDate)
        assertEquals("", reopened.nextVisit?.date)
    }
    @Test fun rawAiCannotInjectEditorChecksAndConfirmationRemovesEditorMetadata() {
        val injected = reviewJson.dropLast(1) + ",\"_reviewEditor\":{\"version\":1,\"medicines\":[{\"checked\":true}],\"labResults\":[{\"verified\":true}]}}"
        val initial = draft(raw = injected)
        val parsed = ReviewedExtractionMapper.parse(initial)
        assertFalse(parsed.medicines.single().checked)
        assertFalse(parsed.labResults.single().verified)
        val saved = ReviewedExtractionMapper.draftJson(parsed.copy(
            medicines = parsed.medicines.map { it.copy(checked = true) },
            labResults = parsed.labResults.map { it.copy(verified = true) },
        ))
        val resumedDraft = initial.copy(extraction = initial.extraction.copy(correctedJson = saved), correctedJson = saved)
        val resumed = ReviewedExtractionMapper.parse(resumedDraft)
        val confirmed = ReviewedExtractionMapper.correctedJson(resumed.copy(patientNameMatches = "true"))
        assertFalse(Json.parseToJsonElement(confirmed).jsonObject.containsKey("_reviewEditor"))
    }
    @Test fun visitSheetCreatesStructuredVisitWithoutMedicineRows() {
        val draft = draft(raw = visitSheet, type = DocumentType.VISIT_SHEET)
        val parsed = ReviewedExtractionMapper.parse(draft)
        val reviewedVisit = requireNotNull(parsed.visit)
        assertFalse(reviewedVisit.checked)
        assertTrue(runCatching {
            ReviewedExtractionMapper.toCommand(draft, parsed.copy(patientNameMatches = "true"))
        }.isFailure)

        val command = ReviewedExtractionMapper.toCommand(
            draft,
            parsed.copy(
                patientNameMatches = "true",
                visit = reviewedVisit.copy(checked = true),
                vitals = parsed.vitals.map { it.copy(checked = true) },
            ),
            zoneId = java.time.ZoneOffset.UTC,
        )
        val visit = requireNotNull(command.payload.visit)
        assertEquals("Persistent cough", visit.complaint)
        assertEquals("Chest clear", visit.findings)
        assertEquals(listOf("Viral upper respiratory infection"), visit.diagnoses)
        assertEquals(listOf("Nebulisation"), visit.procedures)
        assertEquals("Hydration and review if worse", visit.doctorNotes)
        assertEquals(listOf("doc"), visit.documentIds)
        val vital = command.payload.vitals.single()
        assertEquals(VitalType.BP, vital.type)
        assertEquals(118.0, vital.value1, 0.0)
        assertEquals(76.0, vital.value2!!, 0.0)
        assertEquals("mmHg", vital.unit)
        assertEquals(VitalSource.VISIT_SHEET, vital.source)
        assertEquals(visit.id, vital.visitId)
        assertEquals("doc", vital.documentId)
        assertEquals(
            "keep",
            Json.parseToJsonElement(command.correctedJson).jsonObject["vitals"]!!.jsonArray
                .single().jsonObject["unknownVitalField"]?.jsonPrimitive?.content,
        )
    }
    @Test fun dischargeBackfillCreatesEventOwnedHistoricalVisitOnly() {
        val original = draft(backfill = true, raw = dischargeSummary, type = DocumentType.DISCHARGE_SUMMARY)
        val draft = original.copy(document = original.document.copy(episodeId = "hospital-stay"))
        val parsed = ReviewedExtractionMapper.parse(draft)
        val reviewedVisit = requireNotNull(parsed.visit)
        val command = ReviewedExtractionMapper.toCommand(
            draft,
            parsed.copy(
                patientNameMatches = "true",
                medicines = parsed.medicines.map { it.copy(checked = true, makeCurrent = true) },
                vitals = parsed.vitals.map { it.copy(checked = true) },
                visit = reviewedVisit.copy(checked = true),
            ),
        )
        val visit = requireNotNull(command.payload.visit)
        assertEquals("2026-09-15", visit.date)
        assertEquals("hospital-stay", visit.episodeId)
        assertEquals(listOf("Appendicitis"), visit.diagnoses)
        assertEquals(listOf("Laparoscopic appendectomy"), visit.procedures)
        assertEquals(VitalType.TEMP, command.payload.vitals.single().type)
        assertTrue(command.payload.plans.isEmpty())
        assertNull(command.payload.appointment)
        assertTrue(command.payload.orders.isEmpty())
    }
    @Test fun dischargeDateBeforeAdmissionIsRejected() {
        val draft = draft(raw = dischargeSummary.replace("2026-09-15", "2026-09-09"), type = DocumentType.DISCHARGE_SUMMARY)
        val parsed = ReviewedExtractionMapper.parse(draft)
        val reviewedVisit = requireNotNull(parsed.visit)
        assertTrue(runCatching {
            ReviewedExtractionMapper.toCommand(
                draft,
                parsed.copy(
                    patientNameMatches = "true",
                    medicines = parsed.medicines.map { it.copy(checked = true, makeCurrent = false) },
                    vitals = parsed.vitals.map { it.copy(checked = true) },
                    visit = reviewedVisit.copy(checked = true),
                ),
            )
        }.isFailure)
    }
    @Test fun unfinishedVisitReviewRoundTripsWithoutTrustingRawCheck() {
        val draft = draft(
            raw = visitSheet
                .replace("\"findings\":\"Chest clear\"", "\"findings\":\"Chest clear\",\"visitHumanChecked\":true")
                .replace("\"confidence\":0.55", "\"confidence\":0.55,\"humanChecked\":true"),
            type = DocumentType.VISIT_SHEET,
        )
        val parsed = ReviewedExtractionMapper.parse(draft)
        val reviewedVisit = requireNotNull(parsed.visit)
        assertFalse(reviewedVisit.checked)
        assertFalse(parsed.vitals.single().checked)
        val saved = ReviewedExtractionMapper.draftJson(parsed.copy(
            visit = reviewedVisit.copy(findings = "Partially edited", diagnoses = listOf("Possible", ""), checked = true),
            vitals = parsed.vitals.map { it.copy(value1 = "118.", value2 = "7x", checked = true) },
        ))
        val reopened = ReviewedExtractionMapper.parse(draft.copy(
            extraction = draft.extraction.copy(correctedJson = saved),
            correctedJson = saved,
        ))
        val reopenedVisit = requireNotNull(reopened.visit)
        assertEquals("Partially edited", reopenedVisit.findings)
        assertEquals(listOf("Possible", ""), reopenedVisit.diagnoses)
        assertTrue(reopenedVisit.checked)
        assertEquals("118.", reopened.vitals.single().value1)
        assertEquals("7x", reopened.vitals.single().value2)
        assertTrue(reopened.vitals.single().checked)
    }
    @Test fun uncheckedOrInvalidVitalCannotBeConfirmed() {
        val draft = draft(raw = visitSheet, type = DocumentType.VISIT_SHEET)
        val parsed = ReviewedExtractionMapper.parse(draft)
        val reviewedVisit = requireNotNull(parsed.visit).copy(checked = true)
        assertTrue(runCatching {
            ReviewedExtractionMapper.toCommand(draft, parsed.copy(patientNameMatches = "true", visit = reviewedVisit))
        }.isFailure)
        assertTrue(runCatching {
            ReviewedExtractionMapper.toCommand(
                draft,
                parsed.copy(
                    patientNameMatches = "true",
                    visit = reviewedVisit,
                    vitals = parsed.vitals.map { it.copy(value1 = "NaN", checked = true) },
                ),
            )
        }.isFailure)
    }
    @Test fun growthSheetCreatesSourceLinkedHistoricalMeasurementsAtVisitDate() {
        val original = draft(backfill = true, raw = growthSheet, type = DocumentType.GROWTH_SHEET)
        val draft = original.copy(document = original.document.copy(episodeId = "child-event"))
        val parsed = ReviewedExtractionMapper.parse(draft)
        val growth = requireNotNull(parsed.growth)
        assertFalse(growth.checked)
        assertTrue(runCatching {
            ReviewedExtractionMapper.toCommand(draft, parsed.copy(patientNameMatches = "true"))
        }.isFailure)

        val command = ReviewedExtractionMapper.toCommand(
            draft,
            parsed.copy(patientNameMatches = "true", growth = growth.copy(checked = true)),
            now = java.time.Instant.parse("2026-09-16T09:00:00Z").toEpochMilli(),
            zoneId = java.time.ZoneOffset.UTC,
        )
        val visit = requireNotNull(command.payload.visit)
        assertEquals("2026-09-14", visit.date)
        assertEquals("child-event", visit.episodeId)
        assertEquals(listOf("doc"), visit.documentIds)
        assertEquals(
            setOf(VitalType.WEIGHT, VitalType.HEIGHT, VitalType.HEAD_CIRC),
            command.payload.vitals.map { it.type }.toSet(),
        )
        command.payload.vitals.forEach { vital ->
            assertEquals("person", vital.personId)
            assertEquals(visit.id, vital.visitId)
            assertEquals("doc", vital.documentId)
            assertEquals(VitalSource.VISIT_SHEET, vital.source)
            assertEquals(
                "2026-09-14",
                java.time.Instant.ofEpochMilli(vital.at).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString(),
            )
        }
        assertTrue(command.payload.plans.isEmpty())
        assertNull(command.payload.appointment)
        assertTrue(command.payload.orders.isEmpty())
        val correctedMeasurements = Json.parseToJsonElement(command.correctedJson).jsonObject["measurements"]!!.jsonObject
        assertEquals("keep", correctedMeasurements["unknownMeasurementField"]?.jsonPrimitive?.content)
    }
    @Test fun growthDraftPreservesInvalidStringsAndRejectsFutureVisitDate() {
        val draft = draft(
            raw = growthSheet.replace("\"confidence\":0.65", "\"confidence\":0.65,\"humanChecked\":true"),
            type = DocumentType.GROWTH_SHEET,
        )
        val parsed = ReviewedExtractionMapper.parse(draft)
        val growth = requireNotNull(parsed.growth)
        assertFalse(growth.checked)
        val saved = ReviewedExtractionMapper.draftJson(parsed.copy(
            growth = growth.copy(visitDate = "2026-1", weightKg = "9.", lengthCm = "??", checked = true),
        ))
        val reopened = ReviewedExtractionMapper.parse(draft.copy(
            extraction = draft.extraction.copy(correctedJson = saved),
            correctedJson = saved,
        ))
        assertEquals("2026-1", reopened.growth?.visitDate)
        assertEquals("9.", reopened.growth?.weightKg)
        assertEquals("??", reopened.growth?.lengthCm)
        assertTrue(reopened.growth?.checked == true)
        assertTrue(runCatching {
            ReviewedExtractionMapper.toCommand(draft, reopened.copy(patientNameMatches = "true"))
        }.isFailure)

        val future = requireNotNull(parsed.growth).copy(visitDate = "2026-09-17", checked = true)
        assertTrue(runCatching {
            ReviewedExtractionMapper.toCommand(
                draft,
                parsed.copy(patientNameMatches = "true", growth = future),
                now = java.time.Instant.parse("2026-09-16T09:00:00Z").toEpochMilli(),
                zoneId = java.time.ZoneOffset.UTC,
            )
        }.isFailure)
        assertTrue(runCatching {
            ReviewedExtractionMapper.toCommand(
                draft,
                parsed.copy(
                    patientNameMatches = "true",
                    growth = growth.copy(weightKg = "", lengthCm = "", headCircCm = "", checked = true),
                ),
                now = java.time.Instant.parse("2026-09-16T09:00:00Z").toEpochMilli(),
                zoneId = java.time.ZoneOffset.UTC,
            )
        }.isFailure)
    }
    @Test fun growthSheetVaccinesPersistAsSourceLinkedGivenHistory() {
        val draft = draft(backfill = true, raw = growthSheetWithVaccines, type = DocumentType.GROWTH_SHEET)
        val parsed = ReviewedExtractionMapper.parse(draft)
        val growth = requireNotNull(parsed.growth).copy(checked = true)
        val vaccine = parsed.vaccinesGiven.single()
        assertFalse(vaccine.checked)
        assertEquals("2026-09-14", vaccine.dateGiven)
        assertTrue(runCatching {
            ReviewedExtractionMapper.toCommand(
                draft,
                parsed.copy(patientNameMatches = "true", growth = growth),
                now = java.time.Instant.parse("2026-09-16T09:00:00Z").toEpochMilli(),
                zoneId = java.time.ZoneOffset.UTC,
            )
        }.isFailure)

        val command = ReviewedExtractionMapper.toCommand(
            draft,
            parsed.copy(
                patientNameMatches = "true",
                growth = growth,
                vaccinesGiven = listOf(vaccine.copy(checked = true)),
            ),
            now = java.time.Instant.parse("2026-09-16T09:00:00Z").toEpochMilli(),
            zoneId = java.time.ZoneOffset.UTC,
        )
        val immunization = command.payload.immunizations.single()
        assertEquals("MMR", immunization.code)
        assertEquals(2, immunization.doseNumber)
        assertEquals("2026-09-14", immunization.dateGiven)
        assertEquals("2026-09-14", immunization.dueDate)
        assertEquals(ImmunizationStatus.GIVEN, immunization.status)
        assertEquals("person", immunization.personId)
        assertEquals("doc", immunization.documentId)
        assertNull(command.payload.appointment)
        assertTrue(command.payload.orders.isEmpty())
        assertTrue(command.payload.plans.isEmpty())
        val corrected = Json.parseToJsonElement(command.correctedJson).jsonObject["vaccinesGivenToday"]!!
            .jsonArray.single().jsonObject
        assertEquals("keep", corrected["unknownVaccineField"]?.jsonPrimitive?.content)
        assertTrue(corrected["humanChecked"]?.jsonPrimitive?.boolean == true)
    }
    @Test fun vaccineDraftPreservesInvalidStringsAndRequiresVisitDateMatch() {
        val raw = growthSheetWithVaccines.replace("\"confidence\":0.7", "\"confidence\":0.7,\"humanChecked\":true")
        val draft = draft(raw = raw, type = DocumentType.GROWTH_SHEET)
        val parsed = ReviewedExtractionMapper.parse(draft)
        assertFalse(parsed.vaccinesGiven.single().checked)
        val saved = ReviewedExtractionMapper.draftJson(parsed.copy(
            growth = requireNotNull(parsed.growth).copy(checked = true),
            vaccinesGiven = parsed.vaccinesGiven.map {
                it.copy(doseNumber = "2x", dateGiven = "2026-0", brand = "Partially edited", checked = true)
            },
        ))
        val reopened = ReviewedExtractionMapper.parse(draft.copy(
            extraction = draft.extraction.copy(correctedJson = saved),
            correctedJson = saved,
        ))
        assertEquals("2x", reopened.vaccinesGiven.single().doseNumber)
        assertEquals("2026-0", reopened.vaccinesGiven.single().dateGiven)
        assertEquals("Partially edited", reopened.vaccinesGiven.single().brand)
        assertTrue(reopened.vaccinesGiven.single().checked)
        assertTrue(runCatching {
            ReviewedExtractionMapper.toCommand(draft, reopened.copy(patientNameMatches = "true"))
        }.isFailure)

        val wrongDate = parsed.vaccinesGiven.single().copy(dateGiven = "2026-09-13", checked = true)
        assertTrue(runCatching {
            ReviewedExtractionMapper.toCommand(
                draft,
                parsed.copy(
                    patientNameMatches = "true",
                    growth = requireNotNull(parsed.growth).copy(checked = true),
                    vaccinesGiven = listOf(wrongDate),
                ),
                now = java.time.Instant.parse("2026-09-16T09:00:00Z").toEpochMilli(),
                zoneId = java.time.ZoneOffset.UTC,
            )
        }.isFailure)
    }
    @Test fun vaccineCardEntriesPersistWithIndependentGivenDates() {
        val draft = draft(backfill = true, raw = vaccineCardJson, type = DocumentType.VACCINE_CARD)
        val parsed = ReviewedExtractionMapper.parse(draft)
        assertNull(parsed.growth)
        assertEquals(2, parsed.vaccinesGiven.size)
        assertTrue(parsed.vaccinesGiven.none { it.checked })
        val command = ReviewedExtractionMapper.toCommand(
            draft,
            parsed.copy(
                patientNameMatches = "true",
                vaccinesGiven = parsed.vaccinesGiven.map { it.copy(checked = true) },
            ),
            now = java.time.Instant.parse("2026-09-16T09:00:00Z").toEpochMilli(),
            zoneId = java.time.ZoneOffset.UTC,
        )
        assertNull(command.payload.visit)
        assertEquals(listOf("2025-01-10", "2026-02-11"), command.payload.immunizations.map { it.dateGiven })
        assertTrue(command.payload.immunizations.all {
            it.personId == "person" && it.documentId == "doc" && it.status == ImmunizationStatus.GIVEN
        })
        val correctedEntries = Json.parseToJsonElement(command.correctedJson).jsonObject["entries"]!!.jsonArray
        assertEquals("keep", correctedEntries.first().jsonObject["unknownCardField"]?.jsonPrimitive?.content)
    }
    @Test fun vaccineCardDraftPreservesInvalidDateAndRejectsFutureEntry() {
        val raw = vaccineCardJson.replace("\"confidence\":0.9", "\"confidence\":0.9,\"humanChecked\":true")
        val draft = draft(raw = raw, type = DocumentType.VACCINE_CARD)
        val parsed = ReviewedExtractionMapper.parse(draft)
        assertTrue(parsed.vaccinesGiven.none { it.checked })
        val saved = ReviewedExtractionMapper.draftJson(parsed.copy(
            vaccinesGiven = parsed.vaccinesGiven.mapIndexed { index, row ->
                if (index == 0) row.copy(dateGiven = "2025-0", doseNumber = "1x", checked = true)
                else row.copy(checked = true)
            },
        ))
        val reopened = ReviewedExtractionMapper.parse(draft.copy(
            extraction = draft.extraction.copy(correctedJson = saved),
            correctedJson = saved,
        ))
        assertEquals("2025-0", reopened.vaccinesGiven.first().dateGiven)
        assertEquals("1x", reopened.vaccinesGiven.first().doseNumber)
        assertTrue(reopened.vaccinesGiven.all { it.checked })
        assertTrue(runCatching {
            ReviewedExtractionMapper.toCommand(draft, reopened.copy(patientNameMatches = "true"))
        }.isFailure)

        val future = parsed.vaccinesGiven.mapIndexed { index, row ->
            row.copy(dateGiven = if (index == 0) "2026-09-17" else row.dateGiven, checked = true)
        }
        assertTrue(runCatching {
            ReviewedExtractionMapper.toCommand(
                draft,
                parsed.copy(patientNameMatches = "true", vaccinesGiven = future),
                now = java.time.Instant.parse("2026-09-16T09:00:00Z").toEpochMilli(),
                zoneId = java.time.ZoneOffset.UTC,
            )
        }.isFailure)
    }
    @Test fun billReviewCreatesSourceAndEventLinkedHistoricalBill() {
        val original = draft(backfill = true, raw = billJson, type = DocumentType.BILL)
        val draft = original.copy(document = original.document.copy(episodeId = "claim-event"))
        val parsed = ReviewedExtractionMapper.parse(draft)
        val bill = requireNotNull(parsed.bill)
        assertFalse(bill.checked)
        assertTrue(runCatching {
            ReviewedExtractionMapper.toCommand(draft, parsed.copy(patientNameMatches = "true"))
        }.isFailure)

        val command = ReviewedExtractionMapper.toCommand(
            draft,
            parsed.copy(patientNameMatches = "true", bill = bill.copy(checked = true)),
            now = java.time.Instant.parse("2026-09-16T09:00:00Z").toEpochMilli(),
            zoneId = java.time.ZoneOffset.UTC,
        )
        val confirmed = requireNotNull(command.payload.bill)
        assertEquals("person", confirmed.personId)
        assertEquals("doc", confirmed.documentId)
        assertEquals("2026-09-14", confirmed.date)
        assertEquals(1250.5, confirmed.amount, 0.0)
        assertEquals("INR", confirmed.currency)
        assertEquals(BillCategory.HOSPITAL, confirmed.category)
        assertEquals("claim-event", confirmed.episodeId)
        assertEquals(1, command.payload.billLineItems.size)
        assertEquals("Hospital services", command.payload.billLineItems.single().description)
        assertEquals(1250.5, command.payload.billLineItems.single().amount!!, 0.0)
        assertEquals(confirmed.id, command.payload.billLineItems.single().billId)
        assertEquals("2026-09-14", command.correctedDocumentDate)
        assertNull(command.payload.appointment)
        assertTrue(command.payload.orders.isEmpty())
        assertTrue(command.payload.plans.isEmpty())
        val correctedItem = Json.parseToJsonElement(command.correctedJson).jsonObject["items"]!!
            .jsonArray.single().jsonObject
        assertEquals("keep", correctedItem["unknownItemField"]?.jsonPrimitive?.content)
    }
    @Test fun billDraftPreservesInvalidStringsAndRejectsInvalidOrFutureValues() {
        val raw = billJson.replace("\"category\":\"HOSPITAL\"", "\"category\":\"HOSPITAL\",\"billHumanChecked\":true")
        val draft = draft(raw = raw, type = DocumentType.BILL)
        val parsed = ReviewedExtractionMapper.parse(draft)
        assertFalse(requireNotNull(parsed.bill).checked)
        val saved = ReviewedExtractionMapper.draftJson(parsed.copy(
            bill = requireNotNull(parsed.bill).copy(
                date = "2026-0",
                total = "12.",
                currency = "I",
                items = listOf(ReviewBillItemField("Consultation", "x")),
                checked = true,
            ),
        ))
        val reopened = ReviewedExtractionMapper.parse(draft.copy(
            extraction = draft.extraction.copy(correctedJson = saved),
            correctedJson = saved,
        ))
        assertEquals("2026-0", reopened.bill?.date)
        assertEquals("12.", reopened.bill?.total)
        assertEquals("x", reopened.bill?.items?.single()?.amount)
        assertTrue(reopened.bill?.checked == true)
        assertTrue(runCatching {
            ReviewedExtractionMapper.toCommand(draft, reopened.copy(patientNameMatches = "true"))
        }.isFailure)

        val future = requireNotNull(parsed.bill).copy(date = "2026-09-17", checked = true)
        assertTrue(runCatching {
            ReviewedExtractionMapper.toCommand(
                draft,
                parsed.copy(patientNameMatches = "true", bill = future),
                now = java.time.Instant.parse("2026-09-16T09:00:00Z").toEpochMilli(),
                zoneId = java.time.ZoneOffset.UTC,
            )
        }.isFailure)
    }

    @Test fun labConfirmationLinksCheckedEligiblePendingOrders() {
        val raw = """{"patientNameMatches":"true","documentDate":{"value":"2026-10-05"},"results":[
            {"testNameVerbatim":"HB","catalogCode":"HB","valueNumber":12.1,"unitVerbatim":"g/dL","confidence":0.95,"verified":true},
            {"testNameVerbatim":"RBC","catalogCode":"RBC","valueNumber":4.5,"unitVerbatim":"10^6/uL","confidence":0.95,"verified":true},
            {"testNameVerbatim":"WBC","catalogCode":"WBC","valueNumber":7.2,"unitVerbatim":"×10³/µL","confidence":0.95,"verified":true},
            {"testNameVerbatim":"PLT","catalogCode":"PLT","valueNumber":250,"unitVerbatim":"×10³/µL","confidence":0.95,"verified":true},
            {"testNameVerbatim":"Neutrophils","catalogCode":"NEUT","valueNumber":58,"unitVerbatim":"%","confidence":0.95,"verified":true},
            {"testNameVerbatim":"Lymphocytes","catalogCode":"LYMPH","valueNumber":32,"unitVerbatim":"%","confidence":0.95,"verified":true}
        ]}"""
        val draft = draft(raw = raw, type = DocumentType.LAB_REPORT).copy(
            extraction = draft(raw = raw, type = DocumentType.LAB_REPORT).extraction.copy(correctedJson = raw),
            correctedJson = raw,
        )
        val parsed = ReviewedExtractionMapper.parse(draft)
        assertTrue(parsed.labResults.all { it.verified })
        val appointment = Appointment("appt", "person", date = "2026-10-14", sourceVisitId = "visit", audit = stamp)
        val pending = MedicalOrder(
            "order-cbc", "appt", "person", OrderKind.LAB_TEST, "CBC", "CBC",
            sourceDocumentId = "source-doc", audit = stamp,
        )
        val sourceDoc = HealthDocument(
            "source-doc", "person", DocumentType.VISIT_SHEET, "Visit", "2026-09-16",
            source = DocumentSource.FILE_PICKER, isBackfill = false, status = DocumentStatus.CONFIRMED,
            contentHash = "source", pageCount = 1, originalMimeType = "application/pdf", originalLocalPath = "/tmp/source", audit = stamp,
        )
        val visit = Visit("visit", "person", date = "2026-09-16", documentIds = listOf("source-doc"), audit = stamp)
        val catalog = listOf(
            LabTest("HB", displayName = "Haemoglobin", category = "Haematology"),
            LabTest("RBC", displayName = "Red blood cell count", category = "Haematology"),
            LabTest("WBC", displayName = "Total leucocyte count", category = "Haematology"),
            LabTest("PLT", displayName = "Platelet count", category = "Haematology"),
            LabTest("NEUT", displayName = "Neutrophils", category = "Haematology"),
            LabTest("LYMPH", displayName = "Lymphocytes", category = "Haematology"),
            LabTest("CBC", displayName = "Complete blood count", category = "Panel", valueType = LabValueType.TEXT, isPanel = true, panelMembers = listOf("HB", "RBC", "WBC", "PLT", "NEUT", "LYMPH"), chartable = false),
        )
        val state = HealthState(
            visits = listOf(visit),
            appointments = listOf(appointment),
            pendingOrders = listOf(pending),
            documents = listOf(sourceDoc),
            labCatalog = catalog,
        )
        val context = requireNotNull(ReviewedExtractionMapper.fulfilmentContext(state, draft, parsed))
        val synced = ReviewedExtractionMapper.syncOrderFulfilments(parsed, context)
        assertTrue(synced.orderFulfilments.single().eligible)
        val command = ReviewedExtractionMapper.toCommand(
            draft,
            synced.copy(
                patientNameMatches = "true",
                orderFulfilments = synced.orderFulfilments.map { it.copy(checked = true) },
            ),
            context,
            now = java.time.Instant.parse("2026-10-06T09:00:00Z").toEpochMilli(),
        )
        val fulfilled = command.payload.fulfilledOrders.single()
        assertEquals(OrderStatus.DONE, fulfilled.status)
        assertEquals("doc", fulfilled.fulfilledByDocumentId)
        assertEquals("order-cbc", fulfilled.id)
    }

    @Test fun labConfirmationRejectsIneligibleFulfilmentSelection() {
        val raw = """{"patientNameMatches":"true","documentDate":{"value":"2026-09-16"},"results":[
            {"testNameVerbatim":"HB","catalogCode":"HB","valueNumber":12.1,"unitVerbatim":"g/dL","confidence":0.95,"verified":true},
            {"testNameVerbatim":"RBC","catalogCode":"RBC","valueNumber":4.5,"unitVerbatim":"10^6/uL","confidence":0.95,"verified":true},
            {"testNameVerbatim":"WBC","catalogCode":"WBC","valueNumber":7.2,"unitVerbatim":"×10³/µL","confidence":0.95,"verified":true},
            {"testNameVerbatim":"PLT","catalogCode":"PLT","valueNumber":250,"unitVerbatim":"×10³/µL","confidence":0.95,"verified":true},
            {"testNameVerbatim":"Neutrophils","catalogCode":"NEUT","valueNumber":58,"unitVerbatim":"%","confidence":0.95,"verified":true},
            {"testNameVerbatim":"Lymphocytes","catalogCode":"LYMPH","valueNumber":32,"unitVerbatim":"%","confidence":0.95,"verified":true}
        ]}"""
        val draft = draft(raw = raw, type = DocumentType.LAB_REPORT).copy(
            extraction = draft(raw = raw, type = DocumentType.LAB_REPORT).extraction.copy(correctedJson = raw),
            correctedJson = raw,
        )
        val parsed = ReviewedExtractionMapper.parse(draft)
        assertTrue(parsed.labResults.all { it.verified })
        val appointment = Appointment("appt", "person", date = "2026-10-14", sourceVisitId = "visit", audit = stamp)
        val pending = MedicalOrder("order-cbc", "appt", "person", OrderKind.LAB_TEST, "CBC", "CBC", sourceDocumentId = "source-doc", audit = stamp)
        val sourceDoc = HealthDocument(
            "source-doc", "person", DocumentType.VISIT_SHEET, "Visit", "2026-09-16",
            source = DocumentSource.FILE_PICKER, isBackfill = false, status = DocumentStatus.CONFIRMED,
            contentHash = "source", pageCount = 1, originalMimeType = "application/pdf", originalLocalPath = "/tmp/source", audit = stamp,
        )
        val visit = Visit("visit", "person", date = "2026-09-16", documentIds = listOf("source-doc"), audit = stamp)
        val catalog = listOf(
            LabTest("HB", displayName = "Haemoglobin", category = "Haematology"),
            LabTest("RBC", displayName = "Red blood cell count", category = "Haematology"),
            LabTest("WBC", displayName = "Total leucocyte count", category = "Haematology"),
            LabTest("PLT", displayName = "Platelet count", category = "Haematology"),
            LabTest("NEUT", displayName = "Neutrophils", category = "Haematology"),
            LabTest("LYMPH", displayName = "Lymphocytes", category = "Haematology"),
            LabTest("CBC", displayName = "Complete blood count", category = "Panel", valueType = LabValueType.TEXT, isPanel = true, panelMembers = listOf("HB", "RBC", "WBC", "PLT", "NEUT", "LYMPH"), chartable = false),
        )
        val state = HealthState(
            visits = listOf(visit),
            appointments = listOf(appointment),
            pendingOrders = listOf(pending),
            documents = listOf(sourceDoc),
            labCatalog = catalog,
        )
        val context = requireNotNull(ReviewedExtractionMapper.fulfilmentContext(state, draft, parsed))
        val synced = ReviewedExtractionMapper.syncOrderFulfilments(parsed, context)
        assertFalse(synced.orderFulfilments.single().eligible)
        assertTrue(runCatching {
            ReviewedExtractionMapper.toCommand(
                draft,
                synced.copy(
                    patientNameMatches = "true",
                    orderFulfilments = synced.orderFulfilments.map { it.copy(checked = true) },
                ),
                context,
            )
        }.isFailure)
    }

    @Test fun growthSheetNextVaccinesAndVisitRequireExplicitChecks() {
        val raw = """{"documentType":"GROWTH_SHEET","patientNameMatches":"true","documentDate":{"value":"2026-09-15"},"visitDate":{"value":"2026-09-14"},"measurements":{"weightKg":9.4,"lengthCm":76.0,"headCircCm":45.5,"confidence":0.9,"humanChecked":true},"medicines":[],"vaccinesGivenToday":[],"nextVaccines":[{"nameVerbatim":"Varicella","dueVerbatim":"15 m","dueDate":"2026-12-14","confidence":0.85}],"nextVisit":{"date":"2026-12-20","approx":false,"orders":[{"textVerbatim":"Weight check","items":["Weight check"]}]}}"""
        val draft = draft(raw = raw, type = DocumentType.GROWTH_SHEET).copy(
            extraction = draft(raw = raw, type = DocumentType.GROWTH_SHEET).extraction.copy(correctedJson = raw),
            correctedJson = raw,
        )
        val parsed = ReviewedExtractionMapper.parse(draft)
        assertEquals(1, parsed.nextVaccines.size)
        assertFalse(parsed.nextVaccines.single().checked)
        assertEquals("2026-12-20", parsed.nextVisit?.date)
        val command = ReviewedExtractionMapper.toCommand(
            draft,
            parsed.copy(
                patientNameMatches = "true",
                growth = requireNotNull(parsed.growth).copy(checked = true),
                nextVaccines = parsed.nextVaccines.map { it.copy(checked = true) },
                nextVisit = requireNotNull(parsed.nextVisit),
            ),
            now = java.time.Instant.parse("2026-09-16T09:00:00Z").toEpochMilli(),
            zoneId = java.time.ZoneOffset.UTC,
        )
        val due = command.payload.immunizations.single { it.status == ImmunizationStatus.DUE }
        assertEquals("Varicella", due.code)
        assertEquals(1, due.doseNumber)
        assertEquals("2026-12-14", due.dueDate)
        assertNull(due.dateGiven)
        assertEquals("doc", due.documentId)
        val appointment = requireNotNull(command.payload.appointment)
        assertEquals("2026-12-20", appointment.date)
        assertEquals(command.payload.visit?.id, appointment.sourceVisitId)
        assertEquals(1, command.payload.orders.size)
    }

    @Test fun growthSheetBackfillRejectsCheckedNextVaccines() {
        val raw = """{"documentType":"GROWTH_SHEET","patientNameMatches":"true","documentDate":{"value":"2026-09-15"},"visitDate":{"value":"2026-09-14"},"measurements":{"weightKg":9.4,"lengthCm":76.0,"confidence":0.9,"humanChecked":true},"medicines":[],"vaccinesGivenToday":[],"nextVaccines":[{"nameVerbatim":"Varicella","dueDate":"2026-12-14","confidence":0.9}]}"""
        val draft = draft(backfill = true, raw = raw, type = DocumentType.GROWTH_SHEET).copy(
            extraction = draft(backfill = true, raw = raw, type = DocumentType.GROWTH_SHEET).extraction.copy(correctedJson = raw),
            correctedJson = raw,
        )
        val parsed = ReviewedExtractionMapper.parse(draft)
        assertTrue(runCatching {
            ReviewedExtractionMapper.toCommand(
                draft,
                parsed.copy(
                    patientNameMatches = "true",
                    growth = requireNotNull(parsed.growth).copy(checked = true),
                    nextVaccines = parsed.nextVaccines.map { it.copy(checked = true) },
                ),
            )
        }.isFailure)
    }

    companion object {
        const val prescription = """{"patientNameMatches":"true","medicines":[{"nameVerbatim":"Weekly medicine","brand":"Recorded medicine","salt":"Recorded salt","strength":"15 mg","doseAmount":1,"doseUnit":"tablet","frequencyCode":"WEEKLY","daysOfWeek":["SUN"],"timesOfDay":["20:00"],"confidence":0.95,"instructions":"Do not take daily"}]}"""
        const val reviewJson = """{"patientNameMatches":"false","unknownTop":"keep me","documentDate":{"value":"2026-09-16","verbatim":"date unknown"},"medicines":[{"nameVerbatim":"Medicine","brand":"Draft brand","salt":"Draft salt","strength":"5 mg","doseAmount":1,"doseUnit":"tablet","frequencyCode":"OD","timesOfDay":["08:00"],"confidence":0.8,"humanChecked":true,"makeCurrent":false,"unknownMedicineField":"medicine unknown"}],"results":[{"testNameVerbatim":"SGPT","catalogCode":"ALT","valueNumber":30,"unitVerbatim":"U/L","refLow":0,"refHigh":40,"confidence":0.9,"verified":true}],"nextVisit":{"date":"2026-11-01","approx":false,"orders":[{"textVerbatim":"CBC","items":["CBC"],"unknownOrderField":"keep"}]}}"""
        const val visitSheet = """{"documentType":"VISIT_SHEET","patientNameMatches":"true","documentDate":{"value":"2026-09-16"},"medicines":[],"complaint":"Persistent cough","findings":"Chest clear","advice":"Hydration and review if worse","diagnoses":["Viral upper respiratory infection"],"procedures":["Nebulisation"],"vitals":[{"type":"BP","value1":118,"value2":76,"unit":"mmHg","confidence":0.55,"unknownVitalField":"keep"}]}"""
        const val dischargeSummary = """{"documentType":"DISCHARGE_SUMMARY","patientNameMatches":"true","documentDate":{"value":"2026-09-15"},"admissionDate":{"value":"2026-09-10"},"dischargeDate":{"value":"2026-09-15"},"diagnoses":["Appendicitis"],"procedures":["Laparoscopic appendectomy"],"followUp":"Review in one week","vitals":[{"type":"TEMP","value1":98.4,"value2":null,"unit":"°F","confidence":0.9}],"medicines":[{"nameVerbatim":"Pain relief","brand":"Recorded medicine","doseAmount":1,"doseUnit":"tablet","frequencyCode":"SOS","timesOfDay":[],"confidence":0.95}]}"""
        const val growthSheet = """{"documentType":"GROWTH_SHEET","patientNameMatches":"true","documentDate":{"value":"2026-09-15"},"visitDate":{"value":"2026-09-14"},"measurements":{"weightKg":9.4,"lengthCm":76.0,"headCircCm":45.5,"confidence":0.65,"unknownMeasurementField":"keep"},"medicines":[],"vaccinesGivenToday":[],"nextVaccines":[]}"""
        const val growthSheetWithVaccines = """{"documentType":"GROWTH_SHEET","patientNameMatches":"true","documentDate":{"value":"2026-09-15"},"visitDate":{"value":"2026-09-14"},"measurements":{"weightKg":9.4,"lengthCm":76.0,"headCircCm":45.5,"confidence":0.9},"medicines":[],"vaccinesGivenToday":[{"nameVerbatim":"MMR","doseNumber":2,"dateGiven":null,"brand":"Sample brand","batch":"B-12","site":"Left arm","confidence":0.7,"unreadable":false,"unknownVaccineField":"keep"}],"nextVaccines":[]}"""
        const val vaccineCardJson = """{"documentType":"VACCINE_CARD","patientNameMatches":"true","documentDate":{"value":"2026-02-11"},"entries":[{"nameVerbatim":"PENTA","doseNumber":1,"dateGiven":"2025-01-10","brand":"Sample A","batch":"A1","site":"Left thigh","confidence":0.9,"unreadable":false,"unknownCardField":"keep"},{"nameVerbatim":"MMR","doseNumber":1,"dateGiven":"2026-02-11","brand":null,"batch":null,"site":null,"confidence":0.75,"unreadable":false}]}"""
        const val billJson = """{"documentType":"BILL","patientNameMatches":"true","documentDate":{"value":"2026-09-15"},"date":{"value":"2026-09-14"},"invoiceNo":"INV-1","items":[{"description":"Hospital services","amount":1250.5,"unknownItemField":"keep"}],"total":1250.5,"currency":"INR","category":"HOSPITAL","paymentMode":"Card"}"""
    }
}
