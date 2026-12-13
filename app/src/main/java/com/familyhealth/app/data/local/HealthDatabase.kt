package com.familyhealth.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.familyhealth.app.domain.sync.SyncFormat
import com.familyhealth.app.platform.DatabaseKeyProvider

@Database(
    entities = [
        PersonEntity::class, AllergyEntity::class, ConditionEntity::class, HealthEventEntity::class,
        DocumentEntity::class, DocumentPageEntity::class, ExtractionEntity::class, DoctorEntity::class,
        FacilityEntity::class, VisitEntity::class, AppointmentEntity::class, MedicalOrderEntity::class,
        LabTestEntity::class, LabReportEntity::class, LabResultEntity::class, MedicineEntity::class,
        LabTestAliasEntity::class, LabCustomTestEntity::class, MedicineCatalogEntity::class,
        PrescriptionEntity::class, PrescriptionItemEntity::class, MedicationPlanEntity::class,
        DoseEventEntity::class, InventoryItemEntity::class, InventoryEventEntity::class,
        StandingOrderEntity::class,
        VitalEntity::class, SymptomEntity::class, MedicationSideEffectEntity::class, FeverEpisodeEntity::class, FeverReadingEntity::class,
        ImmunizationEntity::class,         BillEntity::class, BillLineItemEntity::class,
        EmergencyCardEntity::class, EmergencyContactEntity::class,
        ReminderEntity::class, ChangeLogEntity::class, SyncParkedEntity::class, AppMetaEntity::class,
    ],
    version = SyncFormat.CURRENT_SCHEMA_VERSION,
    exportSchema = true,
)
abstract class HealthDatabase : RoomDatabase() {
    abstract fun healthDao(): HealthDao

    companion object {
        fun create(context: Context): HealthDatabase {
            System.loadLibrary("sqlcipher")
            val passphrase = DatabaseKeyProvider(context).passphraseBytes()
            val factory = net.zetetic.database.sqlcipher.SupportOpenHelperFactory(passphrase, null, true)
            return Room.databaseBuilder(
                context.applicationContext,
                HealthDatabase::class.java,
                "family-health.db",
            ).openHelperFactory(factory).addCallback(SEARCH_INDEX_CALLBACK).addMigrations(
            MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7,
            MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13,
            MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18, MIGRATION_18_19,
            MIGRATION_19_20, MIGRATION_20_21, MIGRATION_21_22, MIGRATION_22_23, MIGRATION_23_24, MIGRATION_24_25,
            MIGRATION_25_26, MIGRATION_26_27, MIGRATION_27_28,
            ).build()
        }

        /**
         * Room never runs migrations on a database it creates at the current version, so documents_fts
         * (not a Room entity) is ensured on every open. This also repairs vaults created at v15+ without it.
         */
        val SEARCH_INDEX_CALLBACK: RoomDatabase.Callback = object : RoomDatabase.Callback() {
            override fun onOpen(db: SupportSQLiteDatabase) = ensureDocumentsFts(db)
        }

        internal fun ensureDocumentsFts(database: SupportSQLiteDatabase) {
            val exists = database.query("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'documents_fts'").use { it.moveToFirst() }
            if (exists) return
            database.execSQL(
                "CREATE VIRTUAL TABLE IF NOT EXISTS `documents_fts` USING fts5(" +
                    "`documentId` UNINDEXED, `title`, `body`, tokenize = 'porter unicode61'" +
                    ")",
            )
            database.execSQL(
                "INSERT INTO documents_fts(documentId, title, body) " +
                    "SELECT id, title, COALESCE(ocrText, '') FROM documents WHERE deletedAt IS NULL",
            )
        }

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("CREATE TABLE IF NOT EXISTS `allergies` (`id` TEXT NOT NULL, `personId` TEXT NOT NULL, `substance` TEXT NOT NULL, `reaction` TEXT, `severity` TEXT NOT NULL, `source` TEXT NOT NULL, `notes` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `updatedBy` TEXT NOT NULL, `updatedByName` TEXT NOT NULL, `deletedAt` INTEGER, PRIMARY KEY(`id`))")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_allergies_personId` ON `allergies` (`personId`)")
                database.execSQL("CREATE TABLE IF NOT EXISTS `conditions` (`id` TEXT NOT NULL, `personId` TEXT NOT NULL, `name` TEXT NOT NULL, `sinceDate` TEXT, `status` TEXT NOT NULL, `notes` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `updatedBy` TEXT NOT NULL, `updatedByName` TEXT NOT NULL, `deletedAt` INTEGER, PRIMARY KEY(`id`))")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_conditions_personId` ON `conditions` (`personId`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_conditions_status` ON `conditions` (`status`)")
                database.execSQL("CREATE TABLE IF NOT EXISTS `fever_episodes` (`id` TEXT NOT NULL, `personId` TEXT NOT NULL, `startedAt` INTEGER NOT NULL, `endedAt` INTEGER, `notes` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `updatedBy` TEXT NOT NULL, `updatedByName` TEXT NOT NULL, `deletedAt` INTEGER, PRIMARY KEY(`id`))")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_fever_episodes_personId` ON `fever_episodes` (`personId`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_fever_episodes_startedAt` ON `fever_episodes` (`startedAt`)")
                database.execSQL("CREATE TABLE IF NOT EXISTS `fever_readings` (`id` TEXT NOT NULL, `episodeId` TEXT NOT NULL, `personId` TEXT NOT NULL, `at` INTEGER NOT NULL, `temperature` REAL NOT NULL, `unit` TEXT NOT NULL, `medicinePlanId` TEXT, `medicineFreeText` TEXT, `doseGiven` REAL, `notes` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `updatedBy` TEXT NOT NULL, `updatedByName` TEXT NOT NULL, `deletedAt` INTEGER, PRIMARY KEY(`id`))")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_fever_readings_episodeId` ON `fever_readings` (`episodeId`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_fever_readings_personId` ON `fever_readings` (`personId`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_fever_readings_at` ON `fever_readings` (`at`)")
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("CREATE TABLE IF NOT EXISTS `health_events` (`id` TEXT NOT NULL, `personId` TEXT NOT NULL, `title` TEXT NOT NULL, `type` TEXT NOT NULL, `startDate` TEXT NOT NULL, `endDate` TEXT, `dateApproximate` INTEGER NOT NULL, `doctorId` TEXT, `facilityId` TEXT, `hospitalName` TEXT NOT NULL, `doctorName` TEXT NOT NULL, `notes` TEXT NOT NULL, `relatedEventId` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `updatedBy` TEXT NOT NULL, `updatedByName` TEXT NOT NULL, `deletedAt` INTEGER, PRIMARY KEY(`id`))")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_health_events_personId` ON `health_events` (`personId`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_health_events_startDate` ON `health_events` (`startDate`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_health_events_relatedEventId` ON `health_events` (`relatedEventId`)")
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE `appointments` ADD COLUMN `questionsJson` TEXT NOT NULL DEFAULT '[]'")
                database.execSQL("ALTER TABLE `medical_orders` ADD COLUMN `skipReason` TEXT")
            }
        }

        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE `visits` ADD COLUMN `diagnosesJson` TEXT NOT NULL DEFAULT '[]'")
                database.execSQL("ALTER TABLE `visits` ADD COLUMN `proceduresJson` TEXT NOT NULL DEFAULT '[]'")
            }
        }

        val MIGRATION_5_6: Migration = object : Migration(5, 6) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE `immunizations` ADD COLUMN `skipReason` TEXT")
            }
        }

        val MIGRATION_6_7: Migration = object : Migration(6, 7) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE `inventory_events` ADD COLUMN `billId` TEXT")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_inventory_events_billId` ON `inventory_events` (`billId`)")
            }
        }

        val MIGRATION_7_8: Migration = object : Migration(7, 8) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `medication_side_effects` (" +
                        "`id` TEXT NOT NULL, `planId` TEXT NOT NULL, `personId` TEXT NOT NULL, " +
                        "`loggedAt` INTEGER NOT NULL, `text` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                        "`updatedBy` TEXT NOT NULL, `updatedByName` TEXT NOT NULL, `deletedAt` INTEGER, " +
                        "PRIMARY KEY(`id`))",
                )
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_medication_side_effects_planId` ON `medication_side_effects` (`planId`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_medication_side_effects_personId` ON `medication_side_effects` (`personId`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_medication_side_effects_loggedAt` ON `medication_side_effects` (`loggedAt`)")
            }
        }

        val MIGRATION_8_9: Migration = object : Migration(8, 9) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE `inventory_items` ADD COLUMN `deviceCounterPuffs` REAL")
                database.execSQL("ALTER TABLE `inventory_items` ADD COLUMN `deviceCounterAt` INTEGER")
            }
        }

        val MIGRATION_9_10: Migration = object : Migration(9, 10) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE `medication_plans` ADD COLUMN `doseMgPerKg` REAL")
                database.execSQL("ALTER TABLE `medication_plans` ADD COLUMN `concentrationMgPerMl` REAL")
                database.execSQL("ALTER TABLE `medication_plans` ADD COLUMN `weightDoseDoctorName` TEXT")
                database.execSQL("ALTER TABLE `medication_plans` ADD COLUMN `weightDoseNoteDate` TEXT")
            }
        }

        val MIGRATION_10_11: Migration = object : Migration(10, 11) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `standing_orders` (" +
                        "`id` TEXT NOT NULL, `personId` TEXT NOT NULL, `planId` TEXT NOT NULL, " +
                        "`labTestCode` TEXT, `freeText` TEXT NOT NULL, `everyDays` INTEGER NOT NULL, " +
                        "`suggestedEveryDays` INTEGER NOT NULL, `lastDoneAt` INTEGER, `status` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `updatedBy` TEXT NOT NULL, " +
                        "`updatedByName` TEXT NOT NULL, `deletedAt` INTEGER, PRIMARY KEY(`id`))",
                )
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_standing_orders_personId` ON `standing_orders` (`personId`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_standing_orders_planId` ON `standing_orders` (`planId`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_standing_orders_status` ON `standing_orders` (`status`)")
            }
        }

        val MIGRATION_11_12: Migration = object : Migration(11, 12) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE `doctors` ADD COLUMN `usualTestsJson` TEXT NOT NULL DEFAULT '[]'")
            }
        }

        val MIGRATION_12_13: Migration = object : Migration(12, 13) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `bill_line_items` (" +
                        "`id` TEXT NOT NULL, `billId` TEXT NOT NULL, `lineIndex` INTEGER NOT NULL, " +
                        "`description` TEXT NOT NULL, `amount` REAL, " +
                        "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                        "`updatedBy` TEXT NOT NULL, `updatedByName` TEXT NOT NULL, `deletedAt` INTEGER, " +
                        "PRIMARY KEY(`id`))",
                )
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_bill_line_items_billId` ON `bill_line_items` (`billId`)")
                database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_bill_line_items_billId_lineIndex` ON `bill_line_items` (`billId`, `lineIndex`)")
            }
        }

        val MIGRATION_13_14: Migration = object : Migration(13, 14) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `document_pages` (" +
                        "`id` TEXT NOT NULL, `documentId` TEXT NOT NULL, `pageIndex` INTEGER NOT NULL, " +
                        "`localPath` TEXT NOT NULL, `width` INTEGER NOT NULL, `height` INTEGER NOT NULL, " +
                        "`rotation` INTEGER NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                        "`updatedBy` TEXT NOT NULL, `updatedByName` TEXT NOT NULL, `deletedAt` INTEGER, " +
                        "PRIMARY KEY(`id`))",
                )
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_document_pages_documentId` ON `document_pages` (`documentId`)")
                database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_document_pages_documentId_pageIndex` ON `document_pages` (`documentId`, `pageIndex`)")
            }
        }

        val MIGRATION_14_15: Migration = object : Migration(14, 15) {
            override fun migrate(database: SupportSQLiteDatabase) = ensureDocumentsFts(database)
        }

        val MIGRATION_15_16: Migration = object : Migration(15, 16) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `emergency_cards` (" +
                        "`personId` TEXT NOT NULL, `showBloodGroup` INTEGER NOT NULL, `insuranceProvider` TEXT NOT NULL, " +
                        "`insuranceNumber` TEXT NOT NULL, `extraNotes` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL, `updatedBy` TEXT NOT NULL, `updatedByName` TEXT NOT NULL, " +
                        "`deletedAt` INTEGER, PRIMARY KEY(`personId`))",
                )
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `emergency_contacts` (" +
                        "`id` TEXT NOT NULL, `personId` TEXT NOT NULL, `name` TEXT NOT NULL, `phone` TEXT NOT NULL, " +
                        "`relationship` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL, `updatedBy` TEXT NOT NULL, `updatedByName` TEXT NOT NULL, " +
                        "`deletedAt` INTEGER, PRIMARY KEY(`id`))",
                )
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_emergency_contacts_personId` ON `emergency_contacts` (`personId`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_emergency_contacts_personId_sortOrder` ON `emergency_contacts` (`personId`, `sortOrder`)")
            }
        }

        val MIGRATION_16_17: Migration = object : Migration(16, 17) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `lab_test_aliases` (" +
                        "`id` TEXT NOT NULL, `facilityId` TEXT, `aliasText` TEXT NOT NULL, `code` TEXT NOT NULL, " +
                        "`unitAsPrinted` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                        "`updatedBy` TEXT NOT NULL, `updatedByName` TEXT NOT NULL, `deletedAt` INTEGER, " +
                        "PRIMARY KEY(`id`))",
                )
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_lab_test_aliases_facilityId` ON `lab_test_aliases` (`facilityId`)")
                database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_lab_test_aliases_facilityId_aliasText` ON `lab_test_aliases` (`facilityId`, `aliasText`)")
            }
        }

        val MIGRATION_17_18: Migration = object : Migration(17, 18) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "ALTER TABLE `people` ADD COLUMN `lengthHeightPosture` TEXT NOT NULL DEFAULT 'AUTO'",
                )
            }
        }

        val MIGRATION_18_19: Migration = object : Migration(18, 19) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "ALTER TABLE `medication_plans` ADD COLUMN `effectiveTime` TEXT",
                )
            }
        }

        val MIGRATION_19_20: Migration = object : Migration(19, 20) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "ALTER TABLE `people` ADD COLUMN `householdRelationship` TEXT NOT NULL DEFAULT 'NOT_RECORDED'",
                )
                database.execSQL(
                    "ALTER TABLE `people` ADD COLUMN `relatedPersonId` TEXT",
                )
            }
        }

        /**
         * Sync groundwork: change_log keeps the sequence the writing device gave a row, and changes that cannot be
         * applied yet are parked. The migration cannot know this device's id (it lives in app preferences), so
         * originSequence stays null here; [HealthDao.backfillOwnOriginSequence] fills it for own rows at runtime.
         */
        val MIGRATION_20_21: Migration = object : Migration(20, 21) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE `change_log` ADD COLUMN `originSequence` INTEGER")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_change_log_deviceId_originSequence` ON `change_log` (`deviceId`, `originSequence`)")
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `sync_parked` (" +
                        "`originDeviceId` TEXT NOT NULL, `originSequence` INTEGER NOT NULL, `entityType` TEXT NOT NULL, " +
                        "`entityId` TEXT NOT NULL, `operation` TEXT NOT NULL, `fieldPatchJson` TEXT NOT NULL, " +
                        "`lamport` INTEGER NOT NULL, `at` INTEGER NOT NULL, `deviceDisplayName` TEXT, `reason` TEXT NOT NULL, " +
                        "`attempts` INTEGER NOT NULL DEFAULT 0, `firstSeenAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`originDeviceId`, `originSequence`))",
                )
            }
        }

        /**
         * The audited tables as they stood when [MIGRATION_21_22] added their version columns. That migration must only touch
         * these: a table added later (see [AUDITED_TABLES]) does not exist yet at version 21 and is created with the columns.
         * Symptoms are logged as "SymptomEntry" (the older name "Symptom" is read too); the emergency card is keyed by person.
         */
        internal val AUDITED_TABLES_AT_V22: List<Triple<String, String, List<String>>> = listOf(
            Triple("people", "id", listOf("Person")),
            Triple("allergies", "id", listOf("Allergy")),
            Triple("conditions", "id", listOf("Condition")),
            Triple("health_events", "id", listOf("HealthEvent")),
            Triple("documents", "id", listOf("Document")),
            Triple("document_pages", "id", listOf("DocumentPage")),
            Triple("extractions", "id", listOf("Extraction")),
            Triple("doctors", "id", listOf("Doctor")),
            Triple("facilities", "id", listOf("Facility")),
            Triple("visits", "id", listOf("Visit")),
            Triple("appointments", "id", listOf("Appointment")),
            Triple("medical_orders", "id", listOf("MedicalOrder")),
            Triple("standing_orders", "id", listOf("StandingOrder")),
            Triple("lab_test_aliases", "id", listOf("LabTestAlias")),
            Triple("lab_reports", "id", listOf("LabReport")),
            Triple("lab_results", "id", listOf("LabResult")),
            Triple("medicines", "id", listOf("Medicine")),
            Triple("prescriptions", "id", listOf("Prescription")),
            Triple("prescription_items", "id", listOf("PrescriptionItem")),
            Triple("medication_plans", "id", listOf("MedicationPlan")),
            Triple("inventory_items", "id", listOf("InventoryItem")),
            Triple("vitals", "id", listOf("Vital")),
            Triple("symptoms", "id", listOf("SymptomEntry", "Symptom")),
            Triple("medication_side_effects", "id", listOf("MedicationSideEffect")),
            Triple("fever_episodes", "id", listOf("FeverEpisode")),
            Triple("fever_readings", "id", listOf("FeverReading")),
            Triple("immunizations", "id", listOf("Immunization")),
            Triple("bills", "id", listOf("Bill")),
            Triple("bill_line_items", "id", listOf("BillLineItem")),
            Triple("emergency_cards", "personId", listOf("EmergencyCardSettings")),
            Triple("emergency_contacts", "id", listOf("EmergencyContact")),
            Triple("reminders", "id", listOf("Reminder")),
        )

        /** Every audited table and the change-log entity types the repository logs for it (table, key column, types). */
        internal val AUDITED_TABLES: List<Triple<String, String, List<String>>> = AUDITED_TABLES_AT_V22 + listOf(
            Triple("lab_test_custom", "code", listOf("LabCustomTest")),
            Triple("medicine_catalog_custom", "id", listOf("MedicineCatalogEntry")),
        )

        /**
         * Sync row versions. Each audited row gets `hlc` and `hlcDevice`, backfilled from the newest change_log row for the
         * entity: a change that lost a merge is never logged, so that row is the version the row currently holds. Where
         * the log has no row for it, the row's own `updatedAt` and `updatedBy` stand in. (`updatedAt` alone would be wrong
         * for a writer whose lamport ran ahead of its wall clock.)
         */
        val MIGRATION_21_22: Migration = object : Migration(21, 22) {
            override fun migrate(database: SupportSQLiteDatabase) {
                AUDITED_TABLES_AT_V22.forEach { (table, key, types) ->
                    database.execSQL("ALTER TABLE `$table` ADD COLUMN `hlc` INTEGER NOT NULL DEFAULT 0")
                    database.execSQL("ALTER TABLE `$table` ADD COLUMN `hlcDevice` TEXT NOT NULL DEFAULT ''")
                    val typeList = types.joinToString(", ") { "'$it'" }
                    val newest = "SELECT %s FROM change_log c WHERE c.entityType IN ($typeList) AND c.entityId = `$table`.`$key` " +
                        "ORDER BY c.lamport DESC, c.deviceId DESC LIMIT 1"
                    database.execSQL(
                        "UPDATE `$table` SET " +
                            "`hlc` = COALESCE((${newest.format("c.lamport")}), `updatedAt`), " +
                            "`hlcDevice` = COALESCE((${newest.format("c.deviceId")}), `updatedBy`)",
                    )
                }
            }
        }

        /**
         * Stock is an opening balance plus the sum of the item's events. The opening balance is what makes the stored
         * count agree with the events already on this phone, so quantityOnHand keeps its value across the upgrade.
         */
        val MIGRATION_22_23: Migration = object : Migration(22, 23) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE `inventory_items` ADD COLUMN `openingBalance` REAL NOT NULL DEFAULT 0")
                database.execSQL(
                    "UPDATE `inventory_items` SET `openingBalance` = `quantityOnHand` - " +
                        "COALESCE((SELECT SUM(e.`delta`) FROM `inventory_events` e WHERE e.`inventoryItemId` = `inventory_items`.`id`), 0)",
                )
            }
        }

        /**
         * Derived reminders: a SCHEDULED row of a derived kind is local state, no longer logged or synced, and it holds the
         * lowest version (0) so any phone's logged transition beats it. There is no schema change; the version bump gates the
         * new meaning of a Reminder change. Rows that exist already carry their creation tick as a version, which could beat
         * a transition another phone logged earlier, so their versions are reset too (appointment reminders are records and
         * keep theirs).
         */
        val MIGRATION_23_24: Migration = object : Migration(23, 24) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "UPDATE `reminders` SET `hlc` = 0, `hlcDevice` = '' WHERE `state` = 'SCHEDULED' AND " +
                        "`kind` IN ('DOSE', 'VACCINE_DUE', 'STOCK_LOW', 'EXPIRY', 'TEST_DUE_STANDING')",
                )
            }
        }

        /**
         * No schema change. From 25 on, a removal logs the whole row (with `audit.deletedAt`), the stock events of a dose and of
         * an undo log the whole InventoryEvent, a logger creates a missing dose reminder row, and two dose events for one slot
         * both stay (see `DoseSlotKeys`). An older build would misapply those payloads, so the bump makes it pause with
         * "update the app" instead. This build still applies the bare payloads of schema 24.
         */
        val MIGRATION_24_25: Migration = object : Migration(24, 25) {
            override fun migrate(database: SupportSQLiteDatabase) = Unit
        }

        /**
         * User additions to the lab catalog: a synced table keyed by the test's code, with the audit and version columns of the
         * other synced tables. Existing rows are untouched. The version bump makes an older build, which would park a
         * `LabCustomTest` change it cannot apply, pause with "update the app" instead.
         */
        val MIGRATION_25_26: Migration = object : Migration(25, 26) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `lab_test_custom` (" +
                        "`code` TEXT NOT NULL, `displayName` TEXT NOT NULL, `canonicalUnit` TEXT, `valueType` TEXT NOT NULL, " +
                        "`panelCode` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `updatedBy` TEXT NOT NULL, " +
                        "`updatedByName` TEXT NOT NULL, `deletedAt` INTEGER, `hlc` INTEGER NOT NULL DEFAULT 0, " +
                        "`hlcDevice` TEXT NOT NULL DEFAULT '', PRIMARY KEY(`code`))",
                )
            }
        }

        /**
         * A glucose vital says when it was taken (fasting, after a meal, random): a nullable column, no default, so every
         * existing reading keeps a null context and its free-text note untouched. The version bump makes an older build,
         * which would drop the field on a synced reading, pause with "update the app".
         */
        val MIGRATION_26_27: Migration = object : Migration(26, 27) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE `vitals` ADD COLUMN `glucoseContext` TEXT")
            }
        }

        /**
         * User additions to the medicine catalog (spec 6.3 "add to catalog"): a synced table keyed by id (brand names are not
         * unique) with an indexed, non-unique normalized `brandKey`, and the audit and version columns of the other synced
         * tables. Existing rows are untouched. The version bump makes an older build, which would park a `MedicineCatalogEntry`
         * change it cannot apply, pause with "update the app".
         */
        val MIGRATION_27_28: Migration = object : Migration(27, 28) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `medicine_catalog_custom` (" +
                        "`id` TEXT NOT NULL, `brand` TEXT NOT NULL, `brandKey` TEXT NOT NULL, `salt` TEXT NOT NULL, `form` TEXT, " +
                        "`notes` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `updatedBy` TEXT NOT NULL, " +
                        "`updatedByName` TEXT NOT NULL, `deletedAt` INTEGER, `hlc` INTEGER NOT NULL DEFAULT 0, " +
                        "`hlcDevice` TEXT NOT NULL DEFAULT '', PRIMARY KEY(`id`))",
                )
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_medicine_catalog_custom_brandKey` ON `medicine_catalog_custom` (`brandKey`)")
            }
        }
    }
}
