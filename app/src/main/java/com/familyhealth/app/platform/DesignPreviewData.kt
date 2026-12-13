package com.familyhealth.app.platform

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.model.*
import com.familyhealth.app.domain.repository.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

/**
 * Creates an isolated, disposable repository for visual comparison with the supplied mockups.
 * Every value is fictional and the UI stream is permanently labelled as sample data.
 */
suspend fun createDesignPreview(context: Context): HealthRepository {
    val sessionDirectory = File(context.cacheDir, "design-preview/${UUID.randomUUID()}")
    val storageContext = object : ContextWrapper(context.applicationContext) {
        override fun getFilesDir(): File = sessionDirectory.apply { mkdirs() }
    }
    // Platform SQLite lacks FTS5, so the throwaway preview uses SQLCipher like the real vault, with a random key.
    System.loadLibrary("sqlcipher")
    val previewKey = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
    val database = Room.inMemoryDatabaseBuilder(context.applicationContext, HealthDatabase::class.java)
        .openHelperFactory(net.zetetic.database.sqlcipher.SupportOpenHelperFactory(previewKey, null, false))
        .addCallback(HealthDatabase.SEARCH_INDEX_CALLBACK)
        .allowMainThreadQueries()
        .build()
    val repository = RoomHealthRepository(storageContext, database, "design-preview", "Design preview")
    repository.initialize()

    val initialPeople = repository.healthState.first().people.associateBy(Person::name)
    check(initialPeople.size == 3)
    val today = LocalDate.now()
    val now = System.currentTimeMillis()
    fun stamp() = AuditStamp(now, now, "design-preview", "Design preview")

    val meera = requireNotNull(initialPeople["Me"]).copy(name = "Meera", nickname = "Meera", dateOfBirth = today.minusYears(34).toString(), sex = Sex.FEMALE, bloodGroup = "B+", isChildOverride = false, householdRelationship = HouseholdRelationship.SELF, colorArgb = 0xFF6C5CE7, audit = stamp())
    val arjun = requireNotNull(initialPeople["Family member"]).copy(name = "Arjun", nickname = "Arjun", dateOfBirth = today.minusYears(37).toString(), sex = Sex.MALE, bloodGroup = "O+", isChildOverride = false, householdRelationship = HouseholdRelationship.SPOUSE, relatedPersonId = meera.id, colorArgb = 0xFF2F8F86, audit = stamp())
    val anaya = requireNotNull(initialPeople["Child"]).copy(name = "Anaya", nickname = "Anaya", dateOfBirth = today.minusMonths(14).toString(), sex = Sex.FEMALE, isChildOverride = true, householdRelationship = HouseholdRelationship.CHILD, relatedPersonId = meera.id, colorArgb = 0xFFE17055, audit = stamp())
    listOf(meera, arjun, anaya).forEach { repository.upsertPerson(it) }

    val deliveryEvent = HealthEvent(
        UUID.randomUUID().toString(), meera.id, "SAMPLE — C-section delivery", HealthEventType.DELIVERY,
        today.minusMonths(14).toString(), endDate = today.minusMonths(14).plusDays(3).toString(),
        hospitalName = "Sample Women’s Hospital", doctorName = "Dr Sample", notes = "Fictional design-preview event", audit = stamp(),
    )
    repository.upsertHealthEvent(deliveryEvent)
    val birthEvent = HealthEvent(
        UUID.randomUUID().toString(), anaya.id, "SAMPLE — birth", HealthEventType.BIRTH,
        today.minusMonths(14).toString(), hospitalName = "Sample Women’s Hospital", notes = "Fictional design-preview event",
        relatedEventId = deliveryEvent.id, audit = stamp(),
    )
    repository.upsertHealthEvent(birthEvent)
    val discharge = (repository.importDocument(
        DocumentImport(
            meera.id, DocumentType.DISCHARGE_SUMMARY, "SAMPLE — delivery discharge summary", deliveryEvent.startDate,
            source = DocumentSource.FILE_PICKER, isBackfill = true, originalMimeType = "application/pdf",
            originalBytes = samplePdf("Fictional delivery discharge summary"), episodeId = deliveryEvent.id,
        ),
    ) as DocumentImportResult.Imported).document
    val dischargeDraft = repository.storeExtractionDraft(
        ExtractionDraftInput(discharge.id, "design-preview", promptVersion = "sample", rawJson = "{\"documentDate\":{\"value\":\"${deliveryEvent.startDate}\"},\"documentType\":\"DISCHARGE_SUMMARY\"}"),
    )
    repository.confirmExtraction(ConfirmExtraction(discharge.id, dischargeDraft.id, dischargeDraft.rawJson))

    repository.upsertCondition(HealthCondition(UUID.randomUUID().toString(), meera.id, "Rheumatoid arthritis — sample", today.minusYears(4).toString(), notes = "Fictional design-preview record", audit = stamp()))
    repository.upsertAllergy(Allergy(UUID.randomUUID().toString(), anaya.id, "Sample allergy", "Sample rash", AllergySeverity.MODERATE, notes = "Fictional design-preview record", audit = stamp()))

    val facility = Facility(
        UUID.randomUUID().toString(),
        "Sample Family Clinic",
        FacilityType.CLINIC,
        address = "Design preview, Sample Road",
        phone = "1800-000-0000",
        mapsUrl = "https://maps.example/sample-clinic",
        audit = stamp(),
    )
    val doctor = Doctor(
        UUID.randomUUID().toString(),
        "Dr Sample",
        "Rheumatology",
        facilityId = facility.id,
        notes = "Bring prior lab reports",
        defaultLeadDaysForTests = 7,
        usualTests = listOf("CBC", "ESR", "CRP", "LFT").map { code ->
            DoctorUsualTest(kind = OrderKind.LAB_TEST, labTestCode = code, freeText = code, fasting = code == "LFT", turnaroundDays = if (code == "LFT") 2 else 1)
        },
        audit = stamp(),
    )
    repository.upsertFacility(facility)
    repository.upsertDoctor(doctor)

    val methotrexate = Medicine(UUID.randomUUID().toString(), "Sample MTX", "Methotrexate", "15 mg", MedicineForm.TABLET, "tablet", "Fictional preview medicine", stamp())
    val folicAcid = Medicine(UUID.randomUUID().toString(), null, "Folic acid", "5 mg", MedicineForm.TABLET, "tablet", "Fictional preview medicine", stamp())
    repository.upsertMedicine(methotrexate)
    repository.upsertMedicine(folicAcid)
    val weeklyInventoryId = UUID.randomUUID().toString()
    val weeklyPlan = MedicationPlan(
        id = UUID.randomUUID().toString(), personId = meera.id, medicineId = methotrexate.id,
        label = "Sample MTX 15 mg", doseAmount = 1.0, doseUnit = "tablet", scheduleType = ScheduleType.WEEKLY,
        times = listOf("20:00"), daysOfWeek = listOf(today.dayOfWeek.value), startDate = today.minusWeeks(8).toString(),
        timingRelativeToFood = FoodTiming.AFTER, instructions = "Sample plan — once a week", inventoryItemId = weeklyInventoryId, audit = stamp(),
    )
    repository.upsertInventoryItem(InventoryItem(weeklyInventoryId, meera.id, methotrexate.id, weeklyPlan.id, InventoryUnit.TABLET, 6.0, 10.0, lowStockDays = 7, audit = stamp()))
    repository.upsertMedicationPlan(weeklyPlan)
    val dailyPlan = MedicationPlan(
        id = UUID.randomUUID().toString(), personId = meera.id, medicineId = folicAcid.id,
        label = "Sample folic acid 5 mg", doseAmount = 1.0, doseUnit = "tablet", scheduleType = ScheduleType.DAILY,
        times = listOf("08:00"), daysOfWeek = (1..6).toList(),
        startDate = today.minusWeeks(8).toString(), audit = stamp(),
    )
    repository.upsertMedicationPlan(dailyPlan)
    val dailyInventoryId = UUID.randomUUID().toString()
    repository.upsertInventoryItem(InventoryItem(dailyInventoryId, meera.id, folicAcid.id, dailyPlan.id, InventoryUnit.TABLET, 28.0, 10.0, lowStockDays = 7, audit = stamp()))
    for (daysAgo in 1L..29L) {
        val date = today.minusDays(daysAgo)
        if (date.dayOfWeek.value in 1..6 && daysAgo != 3L) {
            val at = date.atTime(8, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            repository.logDose(LogDose(dailyPlan.id, at, at + 60_000L, if (daysAgo == 5L) DoseAction.SKIPPED else DoseAction.TAKEN,
                loggedByUser = "Meera (sample)", idempotencyKey = "sample-daily-$daysAgo"))
        }
    }
    val prnMedicine = Medicine(UUID.randomUUID().toString(), "Sample as-needed medicine", "Sample PRN", "", MedicineForm.TABLET, "tablet", "Fictional preview only", stamp())
    repository.upsertMedicine(prnMedicine)
    val prnPlan = MedicationPlan(UUID.randomUUID().toString(), meera.id, medicineId = prnMedicine.id,
        label = "Sample as-needed medicine", doseAmount = 1.0, doseUnit = "tablet", scheduleType = ScheduleType.AS_NEEDED,
        startDate = today.minusDays(30).toString(), instructions = "Fictional recorded plan; no scheduled reminders", audit = stamp())
    repository.upsertMedicationPlan(prnPlan)
    repository.upsertInventoryItem(InventoryItem(UUID.randomUUID().toString(), meera.id, prnMedicine.id, prnPlan.id, InventoryUnit.TABLET, 8.0, 10.0, audit = stamp()))
    repository.logDose(LogDose(prnPlan.id, loggedAt = today.minusDays(2).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
        action = DoseAction.TAKEN, amount = 1.0, loggedByUser = "Meera (sample)", note = "Fictional dose log", idempotencyKey = "sample-prn"))
    val pastMedicine = Medicine(UUID.randomUUID().toString(), "Sample previous medicine", "Sample previous salt", "", MedicineForm.TABLET, "tablet", "Fictional preview only", stamp())
    repository.upsertMedicine(pastMedicine)
    val pastPlan = MedicationPlan(UUID.randomUUID().toString(), meera.id, medicineId = pastMedicine.id,
        label = "Sample previous medicine", doseAmount = 1.0, doseUnit = "tablet", scheduleType = ScheduleType.DAILY,
        times = listOf("09:00"), startDate = today.minusDays(45).toString(), audit = stamp())
    repository.upsertMedicationPlan(pastPlan)
    val pastAt = today.minusDays(20).atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    repository.logDose(LogDose(pastPlan.id, pastAt, pastAt + 60_000L, DoseAction.TAKEN, loggedByUser = "Meera (sample)", idempotencyKey = "sample-stopped-dose"))
    repository.stopMedicationPlan(pastPlan.id, today.minusDays(14).toString())

    val priorVisit = Visit(UUID.randomUUID().toString(), meera.id, doctorId = doctor.id, date = today.minusDays(30).toString(), reason = "Fictional follow-up", audit = stamp())
    repository.upsertVisit(priorVisit)
    val previousAppointment = Appointment(UUID.randomUUID().toString(), meera.id, doctor.id, today.minusDays(30).toString(), status = AppointmentStatus.DONE, audit = stamp())
    repository.upsertAppointment(previousAppointment)
    listOf("CBC", "ESR", "CRP", "LFT", "CREATININE").forEach { code ->
        repository.upsertOrder(MedicalOrder(UUID.randomUUID().toString(), previousAppointment.id, meera.id, OrderKind.LAB_TEST, code, code,
            status = OrderStatus.DONE, audit = stamp()))
    }
    val appointment = Appointment(UUID.randomUUID().toString(), meera.id, doctor.id, today.plusDays(28).toString(), dateApproximate = true,
        status = AppointmentStatus.PLANNED, sourceVisitId = priorVisit.id, leadDaysForTests = 7, notes = "Sample follow-up",
        questions = listOf("Morning stiffness is longer since September — around 40 minutes."), audit = stamp())
    repository.upsertAppointment(appointment)
    listOf("CBC", "ESR", "CRP", "LFT").forEachIndexed { index, code ->
        repository.upsertOrder(
            MedicalOrder(
                UUID.randomUUID().toString(), appointment.id, meera.id, OrderKind.LAB_TEST, code, code,
                fasting = code == "LFT", turnaroundDays = if (code == "LFT") 2 else 1,
                status = if (index < 3) OrderStatus.DONE else OrderStatus.PENDING, audit = stamp(),
            ),
        )
    }

    listOf(42 to 5.4, 21 to 7.2, 3 to 4.1).forEach { (daysAgo, value) ->
        val sampleDate = today.minusDays(daysAgo.toLong()).toString()
        val original = (repository.importDocument(DocumentImport(meera.id, DocumentType.LAB_REPORT, "SAMPLE — lab report $sampleDate", sampleDate,
            source = DocumentSource.FILE_PICKER, isBackfill = true, originalMimeType = "application/pdf", originalBytes = samplePdf("Fictional CRP / ESR report $sampleDate"))) as DocumentImportResult.Imported).document
        val report = LabReport(UUID.randomUUID().toString(), meera.id, original.id, facility.id, sampleDate, audit = stamp())
        repository.upsertLabReport(
            report,
            listOf(
                LabResult(UUID.randomUUID().toString(), report.id, meera.id, "CRP", valueNumber = value, unitAsPrinted = "mg/L", referenceLow = 0.0, referenceHigh = 6.0, sampleDate = sampleDate, verified = true, audit = stamp()),
                LabResult(UUID.randomUUID().toString(), report.id, meera.id, "ESR", valueNumber = value * 4, unitAsPrinted = "mm/hr", referenceLow = 0.0, referenceHigh = 20.0, sampleDate = sampleDate, verified = true, audit = stamp()),
            ),
        )
    }
    repository.upsertVital(Vital(UUID.randomUUID().toString(), meera.id, now - 86_400_000L, VitalType.WEIGHT, 61.8, unit = "kg", audit = stamp()))
    repository.upsertSymptom(SymptomEntry(UUID.randomUUID().toString(), meera.id, today.toString(), 3.0, 25, 4.0, 3.0, mdhaqFunctionRaw = 6.0, flare = false, notes = "Sample diary entry", audit = stamp()))

    repository.upsertImmunization(Immunization(UUID.randomUUID().toString(), anaya.id, "MMR-2", 2, dueDate = today.plusDays(18).toString(), status = ImmunizationStatus.DUE, audit = stamp()))
    repository.upsertImmunization(Immunization(UUID.randomUUID().toString(), anaya.id, "PENTA-3", 3, dateGiven = today.minusMonths(8).toString(), dueDate = today.minusMonths(8).toString(), status = ImmunizationStatus.GIVEN, brand = "Sample vaccine", audit = stamp()))
    val fever = FeverEpisode(UUID.randomUUID().toString(), anaya.id, now - 7_200_000L, notes = "Sample fever diary", audit = stamp())
    repository.upsertFeverEpisode(fever)
    repository.upsertFeverReading(FeverReading(UUID.randomUUID().toString(), fever.id, anaya.id, now - 3_600_000L, 100.4, TemperatureUnit.FAHRENHEIT, medicineFreeText = "Sample fever syrup", doseGiven = 5.0, notes = "Design preview", audit = stamp()))
    repository.upsertBill(Bill(UUID.randomUUID().toString(), meera.id, "design-preview-bill", today.minusDays(3).toString(), facility.id, 1250.0, category = BillCategory.LAB, insuranceClaimStatus = ClaimStatus.TO_CLAIM, audit = stamp()))

    val scheduledAt = LocalDateTime.of(today.minusWeeks(1), LocalTime.of(20, 0)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    repository.logDose(LogDose(weeklyPlan.id, scheduledAt, scheduledAt + 300_000L, DoseAction.TAKEN, loggedByUser = "Meera (sample)", idempotencyKey = "design-preview-dose"))
    val pending = (repository.importDocument(DocumentImport(meera.id, DocumentType.PRESCRIPTION, "SAMPLE — prescription to review", today.minusYears(1).toString(),
        source = DocumentSource.FILE_PICKER, isBackfill = true, originalMimeType = "application/pdf", originalBytes = samplePdf("Fictional prescription for review"))) as DocumentImportResult.Imported).document
    repository.storeExtractionDraft(ExtractionDraftInput(pending.id, "sample", promptVersion = "sample", rawJson = """{
        "patientNameMatches": true,
        "medicines": [
          {"nameVerbatim":"Sample medicine A", "brand":"Sample medicine A", "doseAmount":1, "doseUnit":"tablet", "frequencyCode":"OD", "confidence":0.96},
          {"nameVerbatim":"Sample medicine B — unclear frequency", "brand":"Sample medicine B", "doseAmount":1, "doseUnit":"tablet", "frequencyCode":"", "confidence":0.55}
        ], "warnings":["Fictional sample. Check unclear readings against the original."]
    }""", fieldConfidence = mapOf("medicines[1].frequencyCode" to 0.55)))
    // A scanned page that could not be read because no AI key is set up yet, so the Records Inbox shows a row.
    val unread = (repository.importDocument(DocumentImport(anaya.id, DocumentType.LAB_REPORT, "SAMPLE — blood test", today.toString(),
        source = DocumentSource.CAMERA, isBackfill = false, originalMimeType = "application/pdf", originalBytes = samplePdf("Fictional blood test scan"))) as DocumentImportResult.Imported).document
    repository.markExtractionFailed(unread.id, "configuration")
    listOf(10 to 5.8, 6 to 7.2, 2 to 8.8, 0 to 9.4).forEach { (monthsAgo, weight) ->
        val at = today.minusMonths(monthsAgo.toLong()).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        repository.upsertVital(Vital(UUID.randomUUID().toString(), anaya.id, at, VitalType.WEIGHT, weight, unit = "kg", audit = stamp()))
    }
    repository.upsertSymptom(SymptomEntry(UUID.randomUUID().toString(), meera.id, today.minusDays(21).toString(), 4.0, 30, 4.0, 4.0, flare = true, notes = "Fictional flare marker", audit = stamp()))
    repository.selectPerson(null)
    return DesignPreviewRepository(repository)
}

private class DesignPreviewRepository(private val delegate: HealthRepository) : HealthRepository by delegate {
    override val healthState: Flow<HealthState> = delegate.healthState.map {
        it.copy(isDemoDataVisible = true, demoLabel = "DESIGN PREVIEW • SAMPLE DATA")
    }
}

private fun samplePdf(label: String): ByteArray {
    val pdf = android.graphics.pdf.PdfDocument()
    try {
    val page = pdf.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(595, 842, 1).create())
    val paint = android.graphics.Paint().apply { textSize = 16f; color = android.graphics.Color.BLACK }
    page.canvas.drawText("DESIGN PREVIEW — FICTIONAL RECORD", 36f, 60f, paint)
    page.canvas.drawText(label, 36f, 100f, paint)
    pdf.finishPage(page)
    return java.io.ByteArrayOutputStream().use { output -> pdf.writeTo(output); output.toByteArray() }
    } finally { pdf.close() }
}
