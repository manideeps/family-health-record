package com.familyhealth.app

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.familyhealth.app.data.local.HealthDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HealthDatabaseMigrationTest {
    // Migrations run on SQLCipher, as in production; platform SQLite lacks the FTS5 module documents_fts needs.
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        HealthDatabase::class.java,
        emptyList(),
        System.loadLibrary("sqlcipher").let { SupportOpenHelperFactory("migration-test".toByteArray(), null, false) },
    )

    @Test fun migratesVersionOneThroughThreeWithoutLosingExistingState() {
        helper.createDatabase(TEST_DATABASE, 1).apply {
            execSQL("INSERT INTO app_meta (`key`, `value`) VALUES ('migration_probe', 'preserved')")
            close()
        }

        val migrated = helper.runMigrationsAndValidate(
            TEST_DATABASE,
            3,
            true,
            HealthDatabase.MIGRATION_1_2,
            HealthDatabase.MIGRATION_2_3,
        )

        assertEquals("preserved", migrated.singleString("SELECT value FROM app_meta WHERE `key` = 'migration_probe'"))
        assertTrue(migrated.hasTable("allergies"))
        assertTrue(migrated.hasTable("conditions"))
        assertTrue(migrated.hasTable("fever_episodes"))
        assertTrue(migrated.hasTable("fever_readings"))
        assertTrue(migrated.hasTable("health_events"))
        migrated.close()
    }

    @Test fun migratesVersionThreeToFourWithVisitDataAndDefaults() {
        helper.createDatabase(V3_DATABASE, 3).apply {
            execSQL("INSERT INTO appointments (id, personId, doctorId, date, dateApproximate, status, sourceVisitId, leadDaysForTests, notes, createdAt, updatedAt, updatedBy, updatedByName, deletedAt) VALUES ('appointment-probe', 'person-probe', NULL, '2026-10-14', 0, 'PLANNED', NULL, 7, 'preserved', 1, 1, 'test', 'Test', NULL)")
            execSQL("INSERT INTO medical_orders (id, appointmentId, personId, kind, labTestCode, freeText, fasting, turnaroundDays, status, bookedFor, fulfilledByDocumentId, fulfilledAt, sourceDocumentId, createdAt, updatedAt, updatedBy, updatedByName, deletedAt) VALUES ('order-probe', 'appointment-probe', 'person-probe', 'LAB_TEST', 'CBC', 'CBC', 0, 1, 'PENDING', NULL, NULL, NULL, NULL, 1, 1, 'test', 'Test', NULL)")
            close()
        }

        val migrated = helper.runMigrationsAndValidate(V3_DATABASE, 4, true, HealthDatabase.MIGRATION_3_4)
        assertEquals("preserved", migrated.singleString("SELECT notes FROM appointments WHERE id = 'appointment-probe'"))
        assertEquals("PLANNED", migrated.singleString("SELECT status FROM appointments WHERE id = 'appointment-probe'"))
        assertEquals("[]", migrated.singleString("SELECT questionsJson FROM appointments WHERE id = 'appointment-probe'"))
        assertEquals("CBC", migrated.singleString("SELECT freeText FROM medical_orders WHERE id = 'order-probe'"))
        assertEquals("PENDING", migrated.singleString("SELECT status FROM medical_orders WHERE id = 'order-probe'"))
        assertEquals(null, migrated.singleString("SELECT skipReason FROM medical_orders WHERE id = 'order-probe'"))
        migrated.close()
    }

    @Test fun migratesVersionFourToFiveWithStructuredVisitDefaults() {
        helper.createDatabase(V4_DATABASE, 4).apply {
            execSQL("INSERT INTO visits (id, personId, doctorId, facilityId, date, reason, complaint, doctorNotes, findings, prescriptionId, nextAppointmentId, documentIdsJson, episodeId, createdAt, updatedAt, updatedBy, updatedByName, deletedAt) VALUES ('visit-probe', 'person-probe', NULL, NULL, '2026-09-15', 'Discharge summary', NULL, 'preserved', 'preserved findings', NULL, NULL, '[\"document-probe\"]', 'event-probe', 1, 1, 'test', 'Test', NULL)")
            close()
        }

        val migrated = helper.runMigrationsAndValidate(V4_DATABASE, 5, true, HealthDatabase.MIGRATION_4_5)
        assertEquals("preserved findings", migrated.singleString("SELECT findings FROM visits WHERE id = 'visit-probe'"))
        assertEquals("event-probe", migrated.singleString("SELECT episodeId FROM visits WHERE id = 'visit-probe'"))
        assertEquals("[]", migrated.singleString("SELECT diagnosesJson FROM visits WHERE id = 'visit-probe'"))
        assertEquals("[]", migrated.singleString("SELECT proceduresJson FROM visits WHERE id = 'visit-probe'"))
        migrated.close()
    }

    @Test fun migratesVersionFiveToSixWithImmunizationSkipReason() {
        helper.createDatabase(V5_DATABASE, 5).apply {
            execSQL(
                "INSERT INTO immunizations (id, personId, code, doseNumber, dateGiven, dueDate, status, brand, batchNumber, site, facilityId, documentId, reactionNotes, createdAt, updatedAt, updatedBy, updatedByName, deletedAt) " +
                    "VALUES ('imm-probe', 'person-probe', 'PENTA', 1, NULL, '2026-01-01', 'DUE', NULL, NULL, NULL, NULL, NULL, NULL, 1, 1, 'test', 'Test', NULL)",
            )
            close()
        }

        val migrated = helper.runMigrationsAndValidate(V5_DATABASE, 6, true, HealthDatabase.MIGRATION_5_6)
        assertEquals("DUE", migrated.singleString("SELECT status FROM immunizations WHERE id = 'imm-probe'"))
        assertEquals(null, migrated.singleString("SELECT skipReason FROM immunizations WHERE id = 'imm-probe'"))
        migrated.close()
    }

    @Test fun migratesVersionElevenToTwelveWithDoctorUsualTestsDefault() {
        helper.createDatabase(V11_DATABASE, 11).apply {
            execSQL(
                "INSERT INTO doctors (id, name, specialty, phone, facilityId, notes, defaultLeadDaysForTests, createdAt, updatedAt, updatedBy, updatedByName, deletedAt) " +
                    "VALUES ('doctor-probe', 'Dr Probe', 'Rheumatology', NULL, NULL, 'preserved notes', 10, 1, 1, 'test', 'Test', NULL)",
            )
            close()
        }

        val migrated = helper.runMigrationsAndValidate(V11_DATABASE, 12, true, HealthDatabase.MIGRATION_11_12)
        assertEquals("preserved notes", migrated.singleString("SELECT notes FROM doctors WHERE id = 'doctor-probe'"))
        assertEquals("10", migrated.singleString("SELECT defaultLeadDaysForTests FROM doctors WHERE id = 'doctor-probe'"))
        assertEquals("[]", migrated.singleString("SELECT usualTestsJson FROM doctors WHERE id = 'doctor-probe'"))
        migrated.close()
    }

    @Test fun migratesVersionTwelveToThirteenWithBillLineItemsTable() {
        helper.createDatabase(V12_DATABASE, 12).apply {
            execSQL("INSERT INTO app_meta (`key`, `value`) VALUES ('migration_probe', 'preserved')")
            close()
        }

        val migrated = helper.runMigrationsAndValidate(V12_DATABASE, 13, true, HealthDatabase.MIGRATION_12_13)
        assertEquals("preserved", migrated.singleString("SELECT value FROM app_meta WHERE `key` = 'migration_probe'"))
        assertTrue(migrated.hasTable("bill_line_items"))
        migrated.close()
    }

    @Test fun migratesVersionThirteenToFourteenWithDocumentPagesTable() {
        helper.createDatabase(V13_DATABASE, 13).apply {
            execSQL("INSERT INTO app_meta (`key`, `value`) VALUES ('migration_probe', 'preserved')")
            close()
        }

        val migrated = helper.runMigrationsAndValidate(V13_DATABASE, 14, true, HealthDatabase.MIGRATION_13_14)
        assertEquals("preserved", migrated.singleString("SELECT value FROM app_meta WHERE `key` = 'migration_probe'"))
        assertTrue(migrated.hasTable("document_pages"))
        migrated.close()
    }

    @Test fun migratesVersionFourteenToFifteenWithDocumentsFts() {
        helper.createDatabase(V14_DATABASE, 14).apply {
            execSQL(
                "INSERT INTO documents (id, personId, type, title, documentDate, documentDateApproximate, datePrecision, doctorId, facilityId, visitId, episodeId, source, isBackfill, status, contentHash, pageCount, originalMimeType, originalLocalPath, searchablePdfPath, ocrText, driveFileId, drivePath, driveState, tagsJson, createdAt, updatedAt, updatedBy, updatedByName, deletedAt) " +
                    "VALUES ('doc-probe', 'person-probe', 'LAB_REPORT', 'Probe lab', '2026-01-01', 0, 'DAY', NULL, NULL, NULL, NULL, 'FILE_PICKER', 0, 'CONFIRMED', 'hash', 1, 'application/pdf', '/tmp/probe.pdf', NULL, 'crp esr', NULL, NULL, 'PENDING', '[]', 1, 1, 'test', 'Test', NULL)",
            )
            close()
        }

        // documents_fts is deliberately outside Room's entities, so skip the unexpected-table check.
        val migrated = helper.runMigrationsAndValidate(V14_DATABASE, 15, false, HealthDatabase.MIGRATION_14_15)
        assertTrue(migrated.hasTable("documents_fts"))
        migrated.close()
    }

    @Test fun openRestoresDocumentsFtsMissingFromCurrentVersion() {
        // Room creates a fresh vault from entities without running migrations, so documents_fts is absent.
        helper.createDatabase(V20_DATABASE, 20).apply {
            execSQL(
                "INSERT INTO documents (id, personId, type, title, documentDate, documentDateApproximate, datePrecision, doctorId, facilityId, visitId, episodeId, source, isBackfill, status, contentHash, pageCount, originalMimeType, originalLocalPath, searchablePdfPath, ocrText, driveFileId, drivePath, driveState, tagsJson, createdAt, updatedAt, updatedBy, updatedByName, deletedAt) " +
                    "VALUES ('doc-probe', 'person-probe', 'LAB_REPORT', 'Probe lab', '2026-01-01', 0, 'DAY', NULL, NULL, NULL, NULL, 'FILE_PICKER', 0, 'CONFIRMED', 'hash', 1, 'application/pdf', '/tmp/probe.pdf', NULL, 'crp esr', NULL, NULL, 'PENDING', '[]', 1, 1, 'test', 'Test', NULL)",
            )
            assertFalse(hasTable("documents_fts"))
            HealthDatabase.SEARCH_INDEX_CALLBACK.onOpen(this)
            assertTrue(hasTable("documents_fts"))
            assertEquals("doc-probe", singleString("SELECT documentId FROM documents_fts WHERE documents_fts MATCH 'crp'"))
            HealthDatabase.SEARCH_INDEX_CALLBACK.onOpen(this)
            assertEquals("1", singleString("SELECT COUNT(*) FROM documents_fts"))
            close()
        }
    }

    @Test fun migratesVersionNineteenToTwentyWithHouseholdRelationship() {
        helper.createDatabase(V19_DATABASE, 19).apply {
            execSQL(
                "INSERT INTO people (id, name, nickname, dateOfBirth, sex, bloodGroup, photoPath, isChildOverride, notes, colorArgb, heightUnit, weightUnit, temperatureUnit, lengthHeightPosture, createdAt, updatedAt, updatedBy, updatedByName, deletedAt) " +
                    "VALUES ('person-probe', 'Probe', '', '2000-01-01', 'UNSPECIFIED', NULL, NULL, 0, '', 1, 'cm', 'kg', 'FAHRENHEIT', 'AUTO', 1, 1, 'test', 'Test', NULL)",
            )
            close()
        }

        val migrated = helper.runMigrationsAndValidate(V19_DATABASE, 20, true, HealthDatabase.MIGRATION_19_20)
        assertEquals("Probe", migrated.singleString("SELECT name FROM people WHERE id = 'person-probe'"))
        assertEquals("NOT_RECORDED", migrated.singleString("SELECT householdRelationship FROM people WHERE id = 'person-probe'"))
        assertEquals(null, migrated.singleString("SELECT relatedPersonId FROM people WHERE id = 'person-probe'"))
        migrated.close()
    }

    @Test fun migratesVersionTwentyToTwentyOneWithOriginSequenceAndParkedTable() {
        helper.createDatabase(V20_SYNC_DATABASE, 20).apply {
            execSQL(
                "INSERT INTO change_log (sequence, deviceId, deviceDisplayName, entityType, entityId, operation, fieldPatchJson, at, lamport) " +
                    "VALUES (7, 'device-probe', 'Probe phone', 'Person', 'person-probe', 'UPSERT', '{}', 1, 1)",
            )
            close()
        }

        val migrated = helper.runMigrationsAndValidate(V20_SYNC_DATABASE, 21, true, HealthDatabase.MIGRATION_20_21)
        // The migration cannot know this device's id, so the column starts empty and existing rows survive intact.
        assertEquals("Person", migrated.singleString("SELECT entityType FROM change_log WHERE sequence = 7"))
        assertEquals(null, migrated.singleString("SELECT originSequence FROM change_log WHERE sequence = 7"))
        assertTrue(migrated.hasTable("sync_parked"))
        migrated.execSQL(
            "INSERT INTO sync_parked (originDeviceId, originSequence, entityType, entityId, operation, fieldPatchJson, lamport, at, deviceDisplayName, reason, firstSeenAt) " +
                "VALUES ('device-other', 3, 'Allergy', 'allergy-probe', 'DELETE', '{}', 5, 6, NULL, 'MissingLocal', 8)",
        )
        assertEquals("0", migrated.singleString("SELECT attempts FROM sync_parked WHERE originDeviceId = 'device-other' AND originSequence = 3"))
        migrated.close()
    }

    @Test fun migratesVersionTwentyOneToTwentyTwoWithRowVersionsFromTheNewestChangeLogRow() {
        helper.createDatabase(V21_DATABASE, 21).apply {
            fun person(id: String, updatedAt: Long, updatedBy: String) = execSQL(
                "INSERT INTO people (id, name, nickname, dateOfBirth, sex, bloodGroup, photoPath, isChildOverride, notes, colorArgb, heightUnit, weightUnit, temperatureUnit, lengthHeightPosture, householdRelationship, relatedPersonId, createdAt, updatedAt, updatedBy, updatedByName, deletedAt) " +
                    "VALUES ('$id', 'Probe', '', '2000-01-01', 'UNSPECIFIED', NULL, NULL, 0, '', 1, 'cm', 'kg', 'CELSIUS', 'AUTO', 'NOT_RECORDED', NULL, 1, $updatedAt, '$updatedBy', 'Probe', NULL)",
            )
            fun log(type: String, id: String, device: String, lamport: Long, sequence: Long) = execSQL(
                "INSERT INTO change_log (sequence, deviceId, deviceDisplayName, entityType, entityId, operation, fieldPatchJson, at, lamport) " +
                    "VALUES ($sequence, '$device', '$device', '$type', '$id', 'UPSERT', '{}', 1, $lamport)",
            )
            // updatedAt (100) is far below the newest log row's lamport (900): a writer whose lamport ran ahead of its wall clock.
            person("person-logged", updatedAt = 100, updatedBy = "dev-a")
            log("Person", "person-logged", "dev-a", 50, 1)
            log("Person", "person-logged", "dev-b", 900, 2)
            // A log row of another entity type for the same id must not be taken for this table's row.
            log("Allergy", "person-logged", "dev-z", 5_000, 3)
            // An exact lamport tie goes to the higher device id, as the merger does.
            person("person-tie", updatedAt = 10, updatedBy = "dev-a")
            log("Person", "person-tie", "dev-a", 700, 4)
            log("Person", "person-tie", "dev-c", 700, 5)
            // No log row at all: the row's own updatedAt and updatedBy stand in.
            person("person-nolog", updatedAt = 321, updatedBy = "dev-n")
            // Symptoms are logged as SymptomEntry now and as Symptom by older builds; the newest of either counts.
            execSQL(
                "INSERT INTO symptoms (id, personId, date, painScore, morningStiffnessMinutes, fatigue, patientGlobal, mdhaqFunctionRaw, rapid3, tenderJointCount, swollenJointCount, flare, notes, sideEffectsJson, createdAt, updatedAt, updatedBy, updatedByName, deletedAt) " +
                    "VALUES ('symptom-1', 'person-logged', '2026-01-01', 1.0, 0, 1.0, 1.0, NULL, NULL, NULL, NULL, 0, '', '[]', 1, 20, 'dev-a', 'A', NULL)",
            )
            log("Symptom", "symptom-1", "dev-a", 70, 6)
            log("SymptomEntry", "symptom-1", "dev-b", 80, 7)
            // The emergency card is keyed by person id and logged as EmergencyCardSettings.
            execSQL(
                "INSERT INTO emergency_cards (personId, showBloodGroup, insuranceProvider, insuranceNumber, extraNotes, createdAt, updatedAt, updatedBy, updatedByName, deletedAt) " +
                    "VALUES ('person-logged', 1, '', '', '', 1, 30, 'dev-a', 'A', NULL)",
            )
            log("EmergencyCardSettings", "person-logged", "dev-c", 60, 8)
            close()
        }

        val migrated = helper.runMigrationsAndValidate(V21_DATABASE, 22, true, HealthDatabase.MIGRATION_21_22)

        fun version(table: String, key: String, id: String) =
            migrated.singleString("SELECT hlc || '/' || hlcDevice FROM $table WHERE $key = '$id'")
        assertEquals("900/dev-b", version("people", "id", "person-logged"))
        assertEquals("700/dev-c", version("people", "id", "person-tie"))
        assertEquals("321/dev-n", version("people", "id", "person-nolog"))
        assertEquals("80/dev-b", version("symptoms", "id", "symptom-1"))
        assertEquals("60/dev-c", version("emergency_cards", "personId", "person-logged"))
        // Every audited table carries both columns after the migration, with the defaults for new rows.
        HealthDatabase.AUDITED_TABLES_AT_V22.forEach { (table, _, _) ->
            val columns = migrated.query("PRAGMA table_info(`$table`)").use { cursor ->
                buildSet { while (cursor.moveToNext()) add(cursor.getString(cursor.getColumnIndexOrThrow("name"))) }
            }
            assertTrue("$table has hlc", "hlc" in columns)
            assertTrue("$table has hlcDevice", "hlcDevice" in columns)
        }
        assertEquals(32, HealthDatabase.AUDITED_TABLES_AT_V22.size)
        // lab_test_custom came with v26, and carries both columns from the start.
        assertFalse(migrated.hasTable("lab_test_custom"))
        assertFalse(migrated.hasTable("medicine_catalog_custom"))
        assertEquals(34, HealthDatabase.AUDITED_TABLES.size)
        migrated.close()
    }

    @Test fun migratesVersionTwentyTwoToTwentyThreeWithAnOpeningBalanceThatKeepsEachStockCount() {
        helper.createDatabase(V22_DATABASE, 22).apply {
            fun item(id: String, quantity: Double) = execSQL(
                "INSERT INTO inventory_items (id, personId, medicineId, planId, unit, quantityOnHand, packSize, expiryDate, lowStockDays, lastRefillAt, deviceCounterPuffs, deviceCounterAt, createdAt, updatedAt, updatedBy, updatedByName, deletedAt) " +
                    "VALUES ('$id', 'person-probe', 'medicine-probe', NULL, 'TABLET', $quantity, 10.0, NULL, 7, NULL, NULL, NULL, 1, 1, 'test', 'Test', NULL)",
            )
            fun event(id: String, item: String, delta: Double) = execSQL(
                "INSERT INTO inventory_events (id, inventoryItemId, at, delta, reason, note, doseEventId, billId) VALUES ('$id', '$item', 1, $delta, 'ADJUST', NULL, NULL, NULL)",
            )
            // 10 refilled, 3 taken: 7 on hand, so the opening balance is 0.
            item("stock-with-events", 7.0)
            event("e1", "stock-with-events", 10.0)
            event("e2", "stock-with-events", -3.0)
            // A count that was typed in with no events behind it becomes the opening balance.
            item("stock-no-events", 12.5)
            // A count the events do not explain (a lost decrement) is kept as it was: opening = 8 - 10 = -2.
            item("stock-drifted", 8.0)
            event("e3", "stock-drifted", 10.0)
            // Another item's events must not leak in.
            event("e4", "stock-no-events-other", 99.0)
            close()
        }

        val migrated = helper.runMigrationsAndValidate(V22_DATABASE, 23, true, HealthDatabase.MIGRATION_22_23)

        fun opening(id: String) = migrated.singleString("SELECT openingBalance FROM inventory_items WHERE id = '$id'")?.toDouble()
        assertEquals(0.0, opening("stock-with-events")!!, 0.0)
        assertEquals(12.5, opening("stock-no-events")!!, 0.0)
        assertEquals(-2.0, opening("stock-drifted")!!, 0.0)
        // The count itself is untouched.
        assertEquals(7.0, migrated.singleString("SELECT quantityOnHand FROM inventory_items WHERE id = 'stock-with-events'")!!.toDouble(), 0.0)
        migrated.close()
    }

    @Test fun migratesVersionTwentyThreeToTwentyFourResettingTheVersionOfScheduledDerivedReminders() {
        helper.createDatabase(V23_DATABASE, 23).apply {
            fun reminder(id: String, kind: String, state: String, fireAt: Long) = execSQL(
                "INSERT INTO reminders (id, personId, kind, refId, fireAt, originalFireAt, state, message, createdAt, updatedAt, updatedBy, updatedByName, deletedAt, hlc, hlcDevice) " +
                    "VALUES ('$id', 'person-probe', '$kind', 'ref-probe', $fireAt, $fireAt, '$state', 'preserved', 1, 1, 'test', 'Test', NULL, 5000, 'device-probe')",
            )
            reminder("dose-scheduled", "DOSE", "SCHEDULED", 1)
            reminder("stock-scheduled", "STOCK_LOW", "SCHEDULED", 2)
            reminder("dose-done", "DOSE", "DONE", 3)
            reminder("visit-scheduled", "VISIT_TOMORROW", "SCHEDULED", 4)
            close()
        }

        val migrated = helper.runMigrationsAndValidate(V23_DATABASE, 24, true, HealthDatabase.MIGRATION_23_24)

        fun version(id: String) = migrated.singleString("SELECT hlc || '/' || hlcDevice FROM reminders WHERE id = '$id'")
        // A SCHEDULED derived row is local state again, at the lowest version.
        assertEquals("0/", version("dose-scheduled"))
        assertEquals("0/", version("stock-scheduled"))
        // A transition, and a record (an appointment reminder), keep theirs.
        assertEquals("5000/device-probe", version("dose-done"))
        assertEquals("5000/device-probe", version("visit-scheduled"))
        assertEquals("preserved", migrated.singleString("SELECT message FROM reminders WHERE id = 'dose-scheduled'"))
        migrated.close()
    }

    @Test fun migratesVersionTwentyFourToTwentyFiveLeavingTheDataAsItIs() {
        helper.createDatabase(V24_DATABASE, 24).apply {
            execSQL(
                "INSERT INTO reminders (id, personId, kind, refId, fireAt, originalFireAt, state, message, createdAt, updatedAt, updatedBy, updatedByName, deletedAt, hlc, hlcDevice) " +
                    "VALUES ('dose-done', 'person-probe', 'DOSE', 'ref-probe', 3, 3, 'DONE', 'preserved', 1, 1, 'test', 'Test', NULL, 5000, 'device-probe')",
            )
            close()
        }

        val migrated = helper.runMigrationsAndValidate(V24_DATABASE, 25, true, HealthDatabase.MIGRATION_24_25)

        assertEquals("5000/device-probe/preserved", migrated.singleString("SELECT hlc || '/' || hlcDevice || '/' || message FROM reminders WHERE id = 'dose-done'"))
        migrated.close()
    }

    @Test fun migratesVersionTwentyFiveToTwentySixAddingTheCustomLabTestTableAndKeepingTheData() {
        helper.createDatabase(V25_DATABASE, 25).apply {
            execSQL(
                "INSERT INTO lab_test_aliases (id, facilityId, aliasText, code, unitAsPrinted, createdAt, updatedAt, updatedBy, updatedByName, deletedAt, hlc, hlcDevice) " +
                    "VALUES ('alias-probe', NULL, 'Hemoglobin A', 'HB', NULL, 1, 1, 'test', 'Test', NULL, 5000, 'device-probe')",
            )
            execSQL(
                "INSERT INTO lab_results (id, labReportId, personId, code, valueNumber, valueText, unitAsPrinted, valueCanonical, unitCanonical, referenceLow, referenceHigh, referenceText, flag, sampleDate, confidence, verified, createdAt, updatedAt, updatedBy, updatedByName, deletedAt, hlc, hlcDevice) " +
                    "VALUES ('result-probe', 'report-probe', 'person-probe', 'HB', 12.5, NULL, 'g/dL', 12.5, 'g/dL', NULL, NULL, NULL, 'NORMAL', '2026-01-01', 1.0, 1, 1, 1, 'test', 'Test', NULL, 6000, 'device-probe')",
            )
            close()
        }

        val migrated = helper.runMigrationsAndValidate(V25_DATABASE, 26, true, HealthDatabase.MIGRATION_25_26)

        assertEquals("5000/device-probe/HB", migrated.singleString("SELECT hlc || '/' || hlcDevice || '/' || code FROM lab_test_aliases WHERE id = 'alias-probe'"))
        assertEquals("6000/12.5", migrated.singleString("SELECT hlc || '/' || valueNumber FROM lab_results WHERE id = 'result-probe'"))
        assertTrue(migrated.hasTable("lab_test_custom"))
        assertEquals("0", migrated.singleString("SELECT COUNT(*) FROM lab_test_custom"))
        // The new table takes rows, with the version columns defaulted.
        migrated.execSQL(
            "INSERT INTO lab_test_custom (code, displayName, canonicalUnit, valueType, panelCode, createdAt, updatedAt, updatedBy, updatedByName, deletedAt) " +
                "VALUES ('ZINC', 'Zinc', 'ug/dL', 'NUMBER', NULL, 1, 1, 'test', 'Test', NULL)",
        )
        assertEquals("ZINC/0/", migrated.singleString("SELECT code || '/' || hlc || '/' || hlcDevice FROM lab_test_custom"))
        migrated.close()
    }

    @Test fun migratesVersionTwentySixToTwentySevenAddingTheGlucoseContextAndKeepingEveryReading() {
        helper.createDatabase(V26_DATABASE, 26).apply {
            execSQL(
                "INSERT INTO vitals (id, personId, at, type, value1, value2, unit, source, visitId, documentId, note, createdAt, updatedAt, updatedBy, updatedByName, deletedAt, hlc, hlcDevice) " +
                    "VALUES ('vital-probe', 'person-probe', 1000, 'GLUCOSE', 96.0, NULL, 'mg/dL', 'MANUAL', NULL, NULL, 'fasting, before breakfast', 1, 1, 'test', 'Test', NULL, 7000, 'device-probe')",
            )
            close()
        }

        val migrated = helper.runMigrationsAndValidate(V26_DATABASE, 27, true, HealthDatabase.MIGRATION_26_27)

        // The reading survives untouched: the free-text note stays a note and the new context is NULL (not migrated from it).
        assertEquals(
            "96.0/fasting, before breakfast/7000/device-probe",
            migrated.singleString("SELECT value1 || '/' || note || '/' || hlc || '/' || hlcDevice FROM vitals WHERE id = 'vital-probe'"),
        )
        assertEquals("1", migrated.singleString("SELECT COUNT(*) FROM vitals WHERE id = 'vital-probe' AND glucoseContext IS NULL"))
        // The new column takes a value.
        migrated.execSQL("UPDATE vitals SET glucoseContext = 'POST_MEAL' WHERE id = 'vital-probe'")
        assertEquals("POST_MEAL", migrated.singleString("SELECT glucoseContext FROM vitals WHERE id = 'vital-probe'"))
        migrated.close()
    }

    @Test fun migratesVersionTwentySevenToTwentyEightAddingTheMedicineCatalogTableAndKeepingTheData() {
        helper.createDatabase(V27_DATABASE, 27).apply {
            execSQL(
                "INSERT INTO vitals (id, personId, at, type, value1, value2, unit, source, visitId, documentId, note, glucoseContext, createdAt, updatedAt, updatedBy, updatedByName, deletedAt, hlc, hlcDevice) " +
                    "VALUES ('vital-probe', 'person-probe', 1000, 'GLUCOSE', 96.0, NULL, 'mg/dL', 'MANUAL', NULL, NULL, 'note', 'FASTING', 1, 1, 'test', 'Test', NULL, 7000, 'device-probe')",
            )
            close()
        }

        val migrated = helper.runMigrationsAndValidate(V27_DATABASE, 28, true, HealthDatabase.MIGRATION_27_28)

        assertEquals("96.0/FASTING/7000/device-probe", migrated.singleString("SELECT value1 || '/' || glucoseContext || '/' || hlc || '/' || hlcDevice FROM vitals WHERE id = 'vital-probe'"))
        assertMedicineCatalogTableWorks(migrated)
        migrated.close()
    }

    @Test fun migratesVersionTwentySixAllTheWayToTwentyEightKeepingEveryReading() {
        helper.createDatabase(V26_CHAIN_DATABASE, 26).apply {
            execSQL(
                "INSERT INTO vitals (id, personId, at, type, value1, value2, unit, source, visitId, documentId, note, createdAt, updatedAt, updatedBy, updatedByName, deletedAt, hlc, hlcDevice) " +
                    "VALUES ('vital-probe', 'person-probe', 1000, 'GLUCOSE', 96.0, NULL, 'mg/dL', 'MANUAL', NULL, NULL, 'fasting', 1, 1, 'test', 'Test', NULL, 7000, 'device-probe')",
            )
            close()
        }

        val migrated = helper.runMigrationsAndValidate(V26_CHAIN_DATABASE, 28, true, HealthDatabase.MIGRATION_26_27, HealthDatabase.MIGRATION_27_28)

        assertEquals("96.0/fasting/7000", migrated.singleString("SELECT value1 || '/' || note || '/' || hlc FROM vitals WHERE id = 'vital-probe'"))
        assertEquals("1", migrated.singleString("SELECT COUNT(*) FROM vitals WHERE id = 'vital-probe' AND glucoseContext IS NULL"))
        assertMedicineCatalogTableWorks(migrated)
        migrated.close()
    }

    /** The medicine catalog table exists and is empty, takes rows keyed by id with defaulted version columns, and its brand key index is not unique. */
    private fun assertMedicineCatalogTableWorks(db: SupportSQLiteDatabase) {
        assertTrue(db.hasTable("medicine_catalog_custom"))
        assertEquals("0", db.singleString("SELECT COUNT(*) FROM medicine_catalog_custom"))
        db.execSQL(
            "INSERT INTO medicine_catalog_custom (id, brand, brandKey, salt, form, notes, createdAt, updatedAt, updatedBy, updatedByName, deletedAt) " +
                "VALUES ('catalog-1', 'Zorbex', 'zorbex', 'zorbexine', NULL, NULL, 1, 1, 'test', 'Test', NULL)",
        )
        db.execSQL(
            "INSERT INTO medicine_catalog_custom (id, brand, brandKey, salt, form, notes, createdAt, updatedAt, updatedBy, updatedByName, deletedAt) " +
                "VALUES ('catalog-2', 'Zorbex', 'zorbex', 'other salt', 'tablet', 'note', 1, 1, 'test', 'Test', NULL)",
        )
        assertEquals("catalog-1/0/", db.singleString("SELECT id || '/' || hlc || '/' || hlcDevice FROM medicine_catalog_custom WHERE id = 'catalog-1'"))
        assertEquals("2", db.singleString("SELECT COUNT(*) FROM medicine_catalog_custom WHERE brandKey = 'zorbex'"))
        assertEquals(
            "0",
            db.singleString("SELECT \"unique\" FROM pragma_index_list('medicine_catalog_custom') WHERE name = 'index_medicine_catalog_custom_brandKey'"),
        )
    }

    private fun SupportSQLiteDatabase.singleString(sql: String): String? = query(sql).use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }

    private fun SupportSQLiteDatabase.hasTable(name: String): Boolean = query(
        "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?",
        arrayOf(name),
    ).use { it.moveToFirst() }

    companion object {
        private const val TEST_DATABASE = "health-migration-test"
        private const val V3_DATABASE = "health-migration-v3-test"
        private const val V4_DATABASE = "health-migration-v4-test"
        private const val V5_DATABASE = "health-migration-v5-test"
        private const val V11_DATABASE = "health-migration-v11-test"
        private const val V12_DATABASE = "health-migration-v12-test"
        private const val V13_DATABASE = "health-migration-v13-test"
        private const val V14_DATABASE = "health-migration-v14-test"
        private const val V19_DATABASE = "health-migration-v19-test"
        private const val V20_DATABASE = "health-migration-v20-test"
        private const val V20_SYNC_DATABASE = "health-migration-v20-sync-test"
        private const val V21_DATABASE = "health-migration-v21-test"
        private const val V22_DATABASE = "health-migration-v22-test"
        private const val V23_DATABASE = "health-migration-v23-test"
        private const val V24_DATABASE = "health-migration-v24-test"
        private const val V25_DATABASE = "health-migration-v25-test"
        private const val V26_DATABASE = "health-migration-v26-test"
        private const val V27_DATABASE = "health-migration-v27-test"
        private const val V26_CHAIN_DATABASE = "health-migration-v26-chain-test"
    }
}
