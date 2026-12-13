package com.familyhealth.app

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.data.sync.RepositorySyncLedger
import com.familyhealth.app.data.sync.SyncStateStore
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.Doctor
import com.familyhealth.app.integration.sync.crypto.SyncChunkCodec
import com.familyhealth.app.integration.sync.engine.SyncEngine
import com.familyhealth.app.integration.sync.transport.InMemorySyncTransport
import com.familyhealth.app.platform.DeviceIdentity
import com.familyhealth.app.platform.LocalDataWiper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration
import java.time.Instant

/**
 * "Delete everything" and rejoin, over the real sync engine. A wiped phone has an empty database, so its change log restarts at
 * sequence 1. If it kept its device id it would also keep its origin: the transport already holds a chunk with the same name
 * (the engine treats that as "already uploaded" and acknowledges it) and the other phone's cursor for that origin is already past
 * the new rows, so the phone's new writes go nowhere while both phones report "Synced". [LocalDataWiper] therefore drops the
 * device id and the next start mints a new one.
 *
 * Two phones, each with its own in-memory database, `sync_state` preferences and `device` preferences, share one
 * [InMemorySyncTransport] (which names and de-duplicates chunks like the Drive transport). Phone B is wiped by building a new
 * empty database and clearing its `sync_state`, as the wiper does. Only [LocalDataWiper.dropDeviceId] and
 * [DeviceIdentity.idOrMint] are the production code for the id: the full wipe also deletes the real app's database and secrets,
 * so it is not run on the emulator.
 */
@RunWith(AndroidJUnit4::class)
class WipedPhoneRejoinSyncTest {
    private lateinit var context: Context
    private lateinit var transport: InMemorySyncTransport
    private val email = "family@example.test"
    private val familyKey = ByteArray(32) { (it + 61).toByte() }
    private val codec = SyncChunkCodec()
    private val audit = AuditStamp(1L, 1L, "test", "Test")
    private val phones = mutableListOf<Phone>()
    private val clock = MutableClock(Instant.parse("2026-12-01T10:00:00Z"))

    private class PhoneContext(base: Context, private val phone: String) : ContextWrapper(base) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            super.getSharedPreferences("wipe-$phone-$name", mode)
    }

    private inner class Phone(val install: String, val deviceId: String) {
        val database: HealthDatabase = TestDatabases.inMemory(context).build()
        val repository = RoomHealthRepository(
            context, database, deviceId, "Phone $install",
            syncStateStore = SyncStateStore(PhoneContext(context, install)), clock = clock,
        )
        val engine = SyncEngine(RepositorySyncLedger(repository), transport, codec, familyKey, email)

        suspend fun doctors() = repository.healthState.first().doctors.map { it.id }.toSet()
    }

    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        transport = InMemorySyncTransport(accountEmail = email)
        clearPrefs()
    }

    @After fun close() {
        phones.forEach { it.database.close() }
        clearPrefs()
    }

    private fun clearPrefs() {
        listOf("a", "b-before", "b-after").forEach { install ->
            listOf("sync_state", "device").forEach { name ->
                context.getSharedPreferences("wipe-$install-$name", Context.MODE_PRIVATE).edit().clear().commit()
            }
        }
    }

    private fun phone(install: String, deviceId: String) = Phone(install, deviceId).also { phones += it }

    private suspend fun doctor(on: Phone, id: String) {
        clock.advance(Duration.ofSeconds(30))
        on.repository.upsertDoctor(Doctor(id, "Dr $id", audit = audit))
    }

    private suspend fun push(from: Phone) = from.engine.push().also { assertTrue("push from ${from.install}: ${it.failure}", it.ok) }

    private suspend fun pull(to: Phone) = to.engine.pull().also { assertTrue("pull on ${to.install}: ${it.failure} ${it.origins}", it.ok) }

    /**
     * The first life of phone B: it writes one record, A learns it, and B has pushed a chunk (origin = B's device id, sequence
     * 1..1). Returns A and the old B; B's device preferences hold its id and name, as in the app.
     */
    private suspend fun familyWithBsFirstLife(): Pair<Phone, Phone> {
        val oldId = "device-b-original"
        val devicePrefs = context.getSharedPreferences("wipe-b-before-device", Context.MODE_PRIVATE)
        devicePrefs.edit().putString("id", oldId).putString("name", "Second phone").commit()
        val a = phone("a", "device-a")
        val bBefore = phone("b-before", DeviceIdentity.idOrMint(devicePrefs))
        assertEquals(oldId, bBefore.deviceId)
        doctor(bBefore, "doctor-from-first-life")
        push(bBefore)
        pull(a)
        assertTrue("A holds B's first record", "doctor-from-first-life" in a.doctors())
        return a to bBefore
    }

    @Test fun aWipedPhoneThatRejoinsWithANewIdGetsItsNewWritesToTheOtherPhone() = runBlocking {
        val (a, bBefore) = familyWithBsFirstLife()
        val devicePrefs = context.getSharedPreferences("wipe-b-before-device", Context.MODE_PRIVATE)

        // The wipe: the id is dropped (the name stays), the database and sync cursors are gone; the next start mints an id.
        assertEquals(bBefore.deviceId, LocalDataWiper.dropDeviceId(devicePrefs))
        assertEquals("Second phone", devicePrefs.getString("name", null))
        val newId = DeviceIdentity.idOrMint(devicePrefs)
        assertNotEquals("a wiped phone is a new device", bBefore.deviceId, newId)
        bBefore.database.close()
        context.getSharedPreferences("wipe-b-before-sync_state", Context.MODE_PRIVATE).edit().clear().commit()
        val bAfter = phone("b-after", newId)

        // The rejoined phone hears the family, then writes. Its change log starts again at sequence 1, under its new origin.
        pull(bAfter)
        doctor(bAfter, "doctor-after-the-wipe")
        val pushed = push(bAfter)
        assertEquals("the new chunk is really uploaded", 1, pushed.chunksUploaded)
        assertEquals(0, pushed.chunksAlreadyPresent)
        pull(a)

        assertTrue("A receives the rejoined phone's new write", "doctor-after-the-wipe" in a.doctors())
        assertTrue("and keeps the old one", "doctor-from-first-life" in a.doctors())
        assertTrue("the rejoined phone is the new origin on A", a.database.healthDao().hasOrigin(newId, pushed.acknowledgedThrough))
        // And the other way round: A's writes reach the rejoined phone.
        doctor(a, "doctor-from-a")
        push(a)
        pull(bAfter)
        assertTrue("doctor-from-a" in bAfter.doctors())
    }

    @Test fun reusingTheOldIdAfterAWipeLosesTheNewWritesWhileEveryoneSaysSynced() = runBlocking {
        // This is the failure the wipe's new id prevents. It is asserted here so the reason stays on record: if this test ever
        // starts to fail the transport or engine changed its handling of a repeated origin, and the wipe's id rotation should
        // be reviewed (it stays correct, it may just no longer be necessary).
        val (a, bBefore) = familyWithBsFirstLife()
        bBefore.database.close()
        context.getSharedPreferences("wipe-b-before-sync_state", Context.MODE_PRIVATE).edit().clear().commit()
        val bSameId = phone("b-after", bBefore.deviceId)

        pull(bSameId)
        doctor(bSameId, "doctor-after-the-wipe")
        val created = transport.chunksCreated
        val pushed = push(bSameId)
        pull(a)

        assertEquals("the engine found the old chunk under the same name and acknowledged it", 1, pushed.chunksAlreadyPresent)
        assertEquals("nothing was uploaded", created, transport.chunksCreated)
        assertTrue("the push reported success", pushed.ok)
        assertFalse("A never gets the new write: the phones' status would read Synced", "doctor-after-the-wipe" in a.doctors())
    }
}
