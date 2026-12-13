package com.familyhealth.app.integration.export

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.util.zip.ZipFile

class FullSpecExportTest {
    @Test
    fun createZip_includesNamedCsvsAndFhirJson() {
        val stamp = AuditStamp(1L, 1L, "dev", "Device")
        val person = Person("p1", "Ada Lovelace", dateOfBirth = "1815-12-10", colorArgb = 0, audit = stamp)
        val plan = MedicationPlan(
            id = "plan1",
            personId = "p1",
            medicineId = "m1",
            label = "Paracetamol",
            doseAmount = 500.0,
            doseUnit = "mg",
            scheduleType = ScheduleType.DAILY,
            times = listOf("09:00"),
            startDate = "2026-01-01",
            active = true,
            audit = stamp,
        )
        val state = HealthState(
            people = listOf(person),
            allPlans = listOf(plan),
            activePlans = listOf(plan),
        )
        val zip = File.createTempFile("export", ".zip")
        val result = FullSpecExport.createZip(state, zip, LocalDate.of(2026, 9, 16))
        assertEquals("2026-09-16", result.exportDate)
        ZipFile(zip).use { archive ->
            val names = archive.entries().asSequence().map { it.name }.toSet()
            assertTrue(names.contains("_Exports/2026-09-16/Patient.json"))
            assertTrue(names.contains("_Exports/2026-09-16/MedicationRequest.json"))
            assertTrue(names.any { it.endsWith("labs_ada-lovelace.csv") })
            assertTrue(names.any { it.endsWith("medicines_ada-lovelace.csv") })
            assertTrue(names.any { it.endsWith("vitals_ada-lovelace.csv") })
        }
        zip.delete()
    }

    @Test
    fun createZip_includesBillsCsvWithFacilityCategoryAndLineItems() {
        val stamp = AuditStamp(1L, 1L, "dev", "Device")
        val deleted = stamp.copy(deletedAt = 5L)
        val person = Person("p1", "Ada Lovelace", dateOfBirth = "1815-12-10", colorArgb = 0, audit = stamp)
        val state = HealthState(
            people = listOf(person),
            facilities = listOf(Facility("f1", "City Hospital", FacilityType.HOSPITAL, audit = stamp)),
            bills = listOf(
                Bill("b1", "p1", "d1", "2026-02-01", facilityId = "f1", amount = 900.0, category = BillCategory.HOSPITAL, insuranceClaimStatus = ClaimStatus.SUBMITTED, audit = stamp),
                Bill("b2", "p1", "d2", "2026-02-02", amount = 10.0, category = BillCategory.OTHER, audit = deleted),
            ),
            billLineItems = listOf(
                BillLineItem("l2", "b1", 1, "Room", 300.0, stamp),
                BillLineItem("l1", "b1", 0, "Surgery", 600.0, stamp),
                BillLineItem("l3", "b1", 2, "Removed", 1.0, deleted),
            ),
        )
        val zip = File.createTempFile("export-bills", ".zip")
        FullSpecExport.createZip(state, zip, LocalDate.of(2026, 9, 16))
        ZipFile(zip).use { archive ->
            val entry = requireNotNull(archive.getEntry("_Exports/2026-09-16/bills.csv")) { "bills.csv missing from the export" }
            val csv = archive.getInputStream(entry).bufferedReader(Charsets.UTF_8).readText()
            val lines = csv.trim().split("\r\n")
            assertEquals(2, lines.size)
            assertEquals(
                "\"date\",\"person\",\"facility\",\"category\",\"amount\",\"currency\",\"claim_status\",\"line_items\",\"document_id\",\"bill_id\"",
                lines[0],
            )
            assertEquals(
                "\"2026-02-01\",\"Ada Lovelace\",\"City Hospital\",\"HOSPITAL\",\"900.0\",\"INR\",\"SUBMITTED\",\"Surgery: 600.0; Room: 300.0\",\"d1\",\"b1\"",
                lines[1],
            )
        }
        zip.delete()
    }

    @Test
    fun vitalsCsvsCarryTheGlucoseContextAndLeaveItEmptyWhenThereIsNone() {
        val stamp = AuditStamp(1L, 1L, "dev", "Device")
        val person = Person("p1", "Ada Lovelace", dateOfBirth = "1815-12-10", colorArgb = 0, audit = stamp)
        val state = HealthState(
            people = listOf(person),
            recentVitals = listOf(
                Vital("v1", "p1", 1000L, VitalType.GLUCOSE, 96.0, unit = "mg/dL", glucoseContext = GlucoseContext.FASTING, audit = stamp),
                Vital("v2", "p1", 2000L, VitalType.WEIGHT, 61.0, unit = "kg", audit = stamp),
            ),
        )

        val named = NamedPersonCsvExport.vitalsCsv(state, "p1").trim().split("\r\n")
        assertEquals("\"timestamp\",\"type\",\"value\",\"value2\",\"unit\",\"glucose_context\"", named[0])
        assertEquals("\"1000\",\"GLUCOSE\",\"96.0\",\"\",\"mg/dL\",\"FASTING\"", named[1])
        assertEquals("\"2000\",\"WEIGHT\",\"61.0\",\"\",\"kg\",\"\"", named[2])

        val zip = File.createTempFile("export-vitals", ".zip")
        FullSpecExport.createZip(state, zip, LocalDate.of(2026, 9, 16))
        ZipFile(zip).use { archive ->
            val entry = requireNotNull(archive.getEntry("_Exports/2026-09-16/vitals.csv")) { "vitals.csv missing from the export" }
            val lines = archive.getInputStream(entry).bufferedReader(Charsets.UTF_8).readText().trim().split("\r\n")
            assertEquals("\"person_id\",\"timestamp\",\"type\",\"value\",\"value2\",\"unit\",\"glucose_context\"", lines[0])
            assertEquals("\"p1\",\"1000\",\"GLUCOSE\",\"96.0\",\"\",\"mg/dL\",\"FASTING\"", lines[1])
            assertEquals("\"p1\",\"2000\",\"WEIGHT\",\"61.0\",\"\",\"kg\",\"\"", lines[2])
        }
        zip.delete()
    }

    @Test
    fun createZip_listsTheHouseholdsMedicineCatalogEntriesWithoutRemovedOnes() {
        val stamp = AuditStamp(1L, 1L, "dev", "Device")
        val state = HealthState(
            people = listOf(Person("p1", "Ada Lovelace", dateOfBirth = "1815-12-10", colorArgb = 0, audit = stamp)),
            medicineCatalogCustom = listOf(
                MedicineCatalogEntry("e1", "Zincovit", "zincovit", "multivitamin", form = "tablet", notes = "from Dr A", audit = stamp),
                MedicineCatalogEntry("e2", "Removed", "removed", "x", audit = stamp.copy(deletedAt = 9L)),
            ),
        )
        val zip = File.createTempFile("export-medicine-catalog", ".zip")
        FullSpecExport.createZip(state, zip, LocalDate.of(2026, 9, 16))
        ZipFile(zip).use { archive ->
            val entry = requireNotNull(archive.getEntry("_Exports/2026-09-16/medicine-catalog.csv")) { "medicine-catalog.csv missing from the export" }
            val lines = archive.getInputStream(entry).bufferedReader(Charsets.UTF_8).readText().trim().split("\r\n")
            assertEquals(listOf("\"brand\",\"salt\",\"form\",\"notes\"", "\"Zincovit\",\"multivitamin\",\"tablet\",\"from Dr A\""), lines)
        }
        zip.delete()
    }
}
