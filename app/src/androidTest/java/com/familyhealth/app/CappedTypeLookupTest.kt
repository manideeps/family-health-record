package com.familyhealth.app

import android.content.Context
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyhealth.app.data.local.AuditColumns
import com.familyhealth.app.data.local.FeverReadingEntity
import com.familyhealth.app.data.local.HealthDao
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.local.MedicationSideEffectEntity
import com.familyhealth.app.data.local.SymptomEntity
import com.familyhealth.app.data.local.VitalEntity
import com.familyhealth.app.data.sync.ApplyOutcome
import com.familyhealth.app.data.sync.ChangeLogApplier
import com.familyhealth.app.domain.sync.ChangeLogMerger
import com.familyhealth.app.domain.sync.MergeDecision
import com.familyhealth.app.domain.sync.SyncChangeRecord
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * The sync merge looks a row up by id before it decides whether an incoming change wins. For vitals, symptoms, medication
 * side effects and fever readings that lookup used to scan the DAO's capped, live-only list (LIMIT 500, or 1000 for fever
 * readings, newest first), so on a large vault the OLDEST rows looked missing: an older remote edit then overwrote a newer
 * local row, and every lookup cost a full scan. These tests fill each table past its cap through the DAO and check that the
 * oldest row is still found, with its version, and that an older remote edit loses to it.
 */
@RunWith(AndroidJUnit4::class)
class CappedTypeLookupTest {
    private lateinit var database: HealthDatabase
    private lateinit var dao: HealthDao
    private lateinit var applier: ChangeLogApplier

    @Before fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = TestDatabases.inMemory(context).build()
        dao = database.healthDao()
        applier = ChangeLogApplier(dao)
    }

    @After fun close() = database.close()

    private fun localAudit(deletedAt: Long? = null) = AuditColumns(
        createdAt = LOCAL_AT, updatedAt = LOCAL_AT, updatedBy = "local-device", updatedByName = "Local phone",
        deletedAt = deletedAt, hlc = LOCAL_AT, hlcDevice = "local-device",
    )

    /** The oldest row is "<prefix>-0", the newest "<prefix>-<count-1>"; every row carries the same local version. */
    private fun vital(i: Int, deletedAt: Long? = null) = VitalEntity(
        "vital-$i", "person", at = 1_000L + i, type = "WEIGHT", value1 = 60.0, value2 = null, unit = "kg", source = "MANUAL",
        visitId = null, documentId = null, note = null, glucoseContext = null, audit = localAudit(deletedAt),
    )

    private fun symptom(i: Int) = SymptomEntity(
        "symptom-$i", "person", date = LocalDate.of(2000, 1, 1).plusDays(i.toLong()).toString(), painScore = 3.0,
        morningStiffnessMinutes = 10, fatigue = 2.0, patientGlobal = 2.0, mdhaqFunctionRaw = null, rapid3 = null,
        tenderJointCount = null, swollenJointCount = null, flare = false, notes = "", sideEffectsJson = "{}", audit = localAudit(),
    )

    private fun sideEffect(i: Int) = MedicationSideEffectEntity("effect-$i", "plan", "person", loggedAt = 1_000L + i, text = "Local note $i", audit = localAudit())

    private fun fever(i: Int) = FeverReadingEntity(
        "fever-$i", "episode", "person", at = 1_000L + i, temperature = 38.0, unit = "CELSIUS", medicinePlanId = null,
        medicineFreeText = null, doseGiven = null, notes = "", audit = localAudit(),
    )

    private fun remote(type: String, id: String, json: String, lamport: Long) = SyncChangeRecord(
        sequence = 1L, deviceId = "remote-device", deviceDisplayName = "Remote phone", entityType = type, entityId = id,
        operation = "UPSERT", fieldPatchJson = json, at = lamport, lamport = lamport,
    )

    private suspend fun decide(type: String, id: String, lamport: Long): MergeDecision {
        val change = remote(type, id, "{}", lamport)
        return ChangeLogMerger.shouldApply(change, applier.localAudit(type, id), applier.localHasRecord(type, id))
    }

    /** Past the cap, the capped list does not hold the oldest row (the reason for the by-id lookups), but the merge still finds it. */
    private suspend fun assertOldestFound(type: String, listSize: Int, cap: Int, oldestId: String, oldestInList: Boolean) {
        assertEquals("the list is capped at $cap", cap, listSize)
        assertFalse("the oldest row is past the cap, so a list scan cannot find it", oldestInList)
        val audit = applier.localAudit(type, oldestId)
        assertNotNull("$type $oldestId is found by id", audit)
        assertEquals(LOCAL_AT, audit!!.hlc)
        assertEquals("local-device", audit.hlcDevice)
        assertTrue(applier.localHasRecord(type, oldestId))
        assertEquals("an older remote edit of the oldest row loses", MergeDecision.SkipConflict, decide(type, oldestId, lamport = LOCAL_AT - 500))
        assertEquals("a newer remote edit of the oldest row still wins", MergeDecision.Apply, decide(type, oldestId, lamport = LOCAL_AT + 500))
    }

    @Test fun anOlderRemoteEditOfTheOldestVitalLosesPastTheCap() = runBlocking {
        database.withTransaction { (0 until 600).forEach { dao.putVital(vital(it)) } }
        assertOldestFound("Vital", dao.vitals().size, 500, "vital-0", dao.vitals().any { it.id == "vital-0" })
        assertNull("an unknown id is still missing", applier.localAudit("Vital", "vital-none"))
        assertFalse(applier.localHasRecord("Vital", "vital-none"))
    }

    @Test fun anOlderRemoteEditOfTheOldestSymptomLosesPastTheCap() = runBlocking {
        database.withTransaction { (0 until 600).forEach { dao.putSymptom(symptom(it)) } }
        assertOldestFound("SymptomEntry", dao.symptoms().size, 500, "symptom-0", dao.symptoms().any { it.id == "symptom-0" })
        // The older bundle name resolves the same row.
        assertNotNull(applier.localAudit("Symptom", "symptom-0"))
    }

    @Test fun anOlderRemoteEditOfTheOldestSideEffectLosesPastTheCap() = runBlocking {
        database.withTransaction { (0 until 600).forEach { dao.putMedicationSideEffect(sideEffect(it)) } }
        assertOldestFound("MedicationSideEffect", dao.medicationSideEffects().size, 500, "effect-0", dao.medicationSideEffects().any { it.id == "effect-0" })
    }

    @Test fun anOlderRemoteEditOfTheOldestFeverReadingLosesPastTheCap() = runBlocking {
        database.withTransaction { (0 until 1_100).forEach { dao.putFeverReading(fever(it)) } }
        assertOldestFound("FeverReading", dao.feverReadings().size, 1_000, "fever-0", dao.feverReadings().any { it.id == "fever-0" })
    }

    @Test fun aSoftDeletedRowPastTheCapKeepsItsDeleteAgainstAnOlderUpsert() = runBlocking {
        database.withTransaction {
            dao.putVital(vital(0, deletedAt = LOCAL_AT))
            (1 until 600).forEach { dao.putVital(vital(it)) }
        }
        val audit = applier.localAudit("Vital", "vital-0")
        assertNotNull("the deleted row is still found by id", audit)
        assertEquals(LOCAL_AT, audit!!.deletedAt)
        assertEquals("the older edit must not resurrect the deleted vital", MergeDecision.SkipConflict, decide("Vital", "vital-0", lamport = LOCAL_AT - 500))
    }

    @Test fun aReplayedSideEffectPastTheCapIsAlreadyPresentNotAnInsertConflict() = runBlocking {
        database.withTransaction { (0 until 600).forEach { dao.putMedicationSideEffect(sideEffect(it)) } }
        assertFalse(dao.medicationSideEffects().any { it.id == "effect-0" })
        val json = """{"id":"effect-0","planId":"plan","personId":"person","loggedAt":1000,"text":"Local note 0","audit":{"createdAt":$LOCAL_AT,"updatedAt":$LOCAL_AT,"updatedBy":"local-device"}}"""

        // The DAO insert aborts on a duplicate id; with a list scan this row looked missing and the import would have thrown.
        assertEquals(ApplyOutcome.AlreadyPresent, applier.apply(remote("MedicationSideEffect", "effect-0", json, lamport = LOCAL_AT)))
    }

    private companion object {
        const val LOCAL_AT = 5_000_000L
    }
}
