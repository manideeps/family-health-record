package com.familyhealth.app.integration.sync.setup

import com.familyhealth.app.integration.sync.crypto.FamilyFileCodec
import com.familyhealth.app.integration.sync.crypto.FamilyMember
import com.familyhealth.app.integration.sync.transport.InMemorySyncTransport
import com.familyhealth.app.integration.sync.transport.SyncTransport
import com.familyhealth.app.integration.sync.transport.SyncTransportFailure
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Wraps an in-memory transport so a test can hide the file from one read or interfere with one update. */
private class RacyTransport(val inner: InMemorySyncTransport = InMemorySyncTransport()) : SyncTransport by inner {
    var hideNextRead = false
    var updateCalls = 0

    /** Replaces the bytes of the next update with whatever this returns, as if another phone wrote last. */
    var replaceNextUpdate: (suspend () -> ByteArray)? = null

    override suspend fun readFamilyFile(): ByteArray? {
        if (hideNextRead) {
            hideNextRead = false
            return null
        }
        return inner.readFamilyFile()
    }

    override suspend fun updateFamilyFile(bytes: ByteArray) {
        updateCalls++
        val replacement = replaceNextUpdate
        if (replacement != null) {
            replaceNextUpdate = null
            inner.updateFamilyFile(replacement())
        } else {
            inner.updateFamilyFile(bytes)
        }
    }
}

class FamilySyncSetupTest {
    private val passphrase = "correct horse battery staple"
    private val codec = FamilyFileCodec()
    private val phoneA = FamilyDevice("phone-a", "Owner phone")
    private val phoneB = FamilyDevice("phone-b", "Second phone")
    private var now = 1_700_000_000_000L

    private fun setup(transport: SyncTransport, schema: Int = 21) =
        FamilySyncSetup(transport, clock = { now }, localSchemaVersion = schema)

    private fun chars(text: String = passphrase) = text.toCharArray()

    private fun joined(result: FamilySetupResult): FamilySetupResult.Joined = result as FamilySetupResult.Joined

    private fun failure(result: FamilySetupResult): FamilySetupFailure = (result as FamilySetupResult.Failed).failure

    private suspend fun members(transport: SyncTransport, key: ByteArray): List<FamilyMember> =
        codec.members(codec.decode(checkNotNull(transport.readFamilyFile())), key)

    @Test fun `create makes family json with this device as first member`() = runBlocking {
        val transport = InMemorySyncTransport()

        val result = joined(setup(transport).createFamily(chars(), phoneA))

        assertEquals(FamilySetupOutcome.CREATED, result.outcome)
        assertEquals(32, result.key.size)
        assertTrue(result.familyId.isNotBlank())
        val file = codec.decode(checkNotNull(transport.readFamilyFile()))
        assertEquals(result.familyId, file.familyId)
        assertTrue(codec.verifyKey(file, result.key))
        assertEquals(listOf(FamilyMember("phone-a", "Owner phone", now)), members(transport, result.key))
    }

    @Test fun `create then join from a second device with the right passphrase gives the same key`() = runBlocking {
        val transport = InMemorySyncTransport()
        val created = joined(setup(transport).createFamily(chars(), phoneA))
        now += 60_000

        val second = joined(setup(transport).joinFamily(chars(), phoneB))

        assertEquals(FamilySetupOutcome.JOINED, second.outcome)
        assertEquals(created.familyId, second.familyId)
        assertArrayEquals(created.key, second.key)
        assertEquals(
            listOf("phone-a", "phone-b"),
            members(transport, second.key).map { it.deviceId }.sorted(),
        )
    }

    @Test fun `join with a wrong passphrase fails and writes nothing`() = runBlocking {
        val racy = RacyTransport()
        joined(setup(racy).createFamily(chars(), phoneA))
        val before = racy.inner.readFamilyFile()!!

        val result = setup(racy).joinFamily(chars("not the passphrase"), phoneB)

        assertEquals(FamilySetupFailure.WrongPassphrase, failure(result))
        assertArrayEquals(before, racy.inner.readFamilyFile())
        assertEquals(0, racy.updateCalls)
    }

    @Test fun `join with no family in the drive reports no family`() = runBlocking {
        val result = setup(InMemorySyncTransport()).joinFamily(chars(), phoneB)

        assertEquals(FamilySetupFailure.NoFamily, failure(result))
    }

    @Test fun `passphrase arrays are wiped by create and by join`() = runBlocking {
        val transport = InMemorySyncTransport()
        val createPhrase = chars()
        joined(setup(transport).createFamily(createPhrase, phoneA))
        val joinPhrase = chars()
        joined(setup(transport).joinFamily(joinPhrase, phoneB))
        val wrongPhrase = chars("wrong one")
        setup(transport).joinFamily(wrongPhrase, FamilyDevice("phone-c", "Third phone"))

        assertTrue(createPhrase.all { it == '\u0000' })
        assertTrue(joinPhrase.all { it == '\u0000' })
        assertTrue(wrongPhrase.all { it == '\u0000' })
    }

    @Test fun `create finding an existing family up front fails with family exists and writes nothing`() = runBlocking {
        val racy = RacyTransport()
        val first = joined(setup(racy).createFamily(chars(), phoneA))
        val before = racy.inner.readFamilyFile()!!

        // The same passphrase, so a silent join would have succeeded: it must not.
        val phrase = chars()
        val second = setup(racy).createFamily(phrase, phoneB)

        assertEquals(FamilySetupFailure.FamilyExists, failure(second))
        assertArrayEquals("family.json must be untouched", before, racy.inner.readFamilyFile())
        assertEquals(0, racy.updateCalls)
        assertEquals(listOf("phone-a"), members(racy, first.key).map { it.deviceId })
        assertTrue("the passphrase array is still consumed", phrase.all { it == '\u0000' })
    }

    @Test fun `concurrent create where the other phone wins the race fails with family exists`() = runBlocking {
        val racy = RacyTransport()
        // Phone A creates for real; phone B's create then reads "no file", derives its own key, and loses the race.
        val first = joined(setup(racy).createFamily(chars(), phoneA))
        val before = racy.inner.readFamilyFile()!!
        racy.hideNextRead = true

        val second = setup(racy).createFamily(chars(), phoneB)

        assertEquals(FamilySetupFailure.FamilyExists, failure(second))
        assertArrayEquals("A's family.json must be untouched", before, racy.inner.readFamilyFile())
        assertEquals(0, racy.updateCalls)
        assertEquals(listOf("phone-a"), members(racy, first.key).map { it.deviceId })
    }

    @Test fun `join stays the only way into an existing family`() = runBlocking {
        val transport = InMemorySyncTransport()
        val first = joined(setup(transport).createFamily(chars(), phoneA))
        assertEquals(FamilySetupFailure.FamilyExists, failure(setup(transport).createFamily(chars(), phoneB)))

        val second = joined(setup(transport).joinFamily(chars(), phoneB))

        assertEquals(FamilySetupOutcome.JOINED, second.outcome)
        assertArrayEquals(first.key, second.key)
        assertEquals(setOf("phone-a", "phone-b"), members(transport, second.key).map { it.deviceId }.toSet())
    }

    @Test fun `joining again with the same name writes nothing`() = runBlocking {
        val racy = RacyTransport()
        joined(setup(racy).createFamily(chars(), phoneA))
        joined(setup(racy).joinFamily(chars(), phoneB))
        val updatesBefore = racy.updateCalls

        val again = joined(setup(racy).joinFamily(chars(), phoneB))

        assertEquals(FamilySetupOutcome.JOINED, again.outcome)
        assertEquals(updatesBefore, racy.updateCalls)
    }

    @Test fun `a join that loses a write to another phone is repeated and keeps the other member`() = runBlocking {
        val racy = RacyTransport()
        val a = joined(setup(racy).createFamily(chars(), phoneA))
        val original = codec.decode(racy.inner.readFamilyFile()!!)
        val phoneC = FamilyMember("phone-c", "Third phone", joinedAt = now)
        // Phone C's write lands after B's and replaces it, so B's entry is missing on B's read-back.
        racy.replaceNextUpdate = { codec.encode(codec.withMembers(original, a.key, members(racy, a.key) + phoneC)) }

        val b = joined(setup(racy).joinFamily(chars(), phoneB))

        assertEquals(setOf("phone-a", "phone-b", "phone-c"), members(racy, b.key).map { it.deviceId }.toSet())
        assertEquals(2, racy.updateCalls)
    }

    @Test fun `a family that needs a newer build is not joined`() = runBlocking {
        val transport = InMemorySyncTransport()
        joined(setup(transport, schema = 22).createFamily(chars(), phoneA))
        val before = transport.readFamilyFile()!!

        val result = setup(transport, schema = 21).joinFamily(chars(), phoneB)

        assertEquals(FamilySetupFailure.UpdateNeeded(22), failure(result))
        assertArrayEquals(before, transport.readFamilyFile())
    }

    @Test fun `a corrupt family file is reported as unreadable`() = runBlocking {
        val transport = InMemorySyncTransport()
        transport.createFamilyFileIfAbsent("not json".encodeToByteArray())

        val result = setup(transport).joinFamily(chars(), phoneB)

        assertTrue(failure(result) is FamilySetupFailure.Unreadable)
    }

    @Test fun `a transport failure is returned and not thrown`() = runBlocking {
        val racy = RacyTransport()
        joined(setup(racy).createFamily(chars(), phoneA))
        val failing = object : SyncTransport by racy {
            override suspend fun readFamilyFile(): ByteArray? = throw SyncTransportFailure.Transient("offline")
        }

        val result = setup(failing).joinFamily(chars(), phoneB)

        val failure = failure(result)
        assertTrue(failure is FamilySetupFailure.Transport && failure.failure is SyncTransportFailure.Transient)
    }

    @Test fun `retiring a member marks it retired and keeps the others`() = runBlocking {
        val transport = InMemorySyncTransport()
        val a = joined(setup(transport).createFamily(chars(), phoneA))
        joined(setup(transport).joinFamily(chars(), phoneB))
        now += 5_000

        val result = setup(transport).retireDevice(a.key, "phone-b")

        assertEquals(RemoveDeviceResult.Retired, result)
        val members = members(transport, a.key).associateBy { it.deviceId }
        assertEquals(now, members.getValue("phone-b").retiredAt)
        assertNull(members.getValue("phone-a").retiredAt)
    }

    @Test fun `retiring twice or an unknown device or with a wrong key changes nothing`() = runBlocking {
        val transport = InMemorySyncTransport()
        val a = joined(setup(transport).createFamily(chars(), phoneA))
        joined(setup(transport).joinFamily(chars(), phoneB))
        assertEquals(RemoveDeviceResult.Retired, setup(transport).retireDevice(a.key, "phone-b"))
        val afterRetire = transport.readFamilyFile()!!

        assertEquals(RemoveDeviceResult.AlreadyRetired, setup(transport).retireDevice(a.key, "phone-b"))
        assertEquals(RemoveDeviceResult.UnknownDevice, setup(transport).retireDevice(a.key, "phone-zzz"))
        val wrongKey = setup(transport).retireDevice(ByteArray(32) { 9 }, "phone-a")

        assertEquals(RemoveDeviceResult.Failed(FamilySetupFailure.WrongKey), wrongKey)
        assertArrayEquals(afterRetire, transport.readFamilyFile())
    }

    @Test fun `retiring with no family reports no family`() = runBlocking {
        val result = setup(InMemorySyncTransport()).retireDevice(ByteArray(32), "phone-b")

        assertEquals(RemoveDeviceResult.Failed(FamilySetupFailure.NoFamily), result)
    }

    @Test fun `a retired device that joins again is active again and keeps its join time`() = runBlocking {
        val transport = InMemorySyncTransport()
        val a = joined(setup(transport).createFamily(chars(), phoneA))
        joined(setup(transport).joinFamily(chars(), phoneB))
        val joinedAt = members(transport, a.key).first { it.deviceId == "phone-b" }.joinedAt
        now += 10_000
        setup(transport).retireDevice(a.key, "phone-b")
        now += 10_000

        joined(setup(transport).joinFamily(chars(), phoneB))

        val b = members(transport, a.key).first { it.deviceId == "phone-b" }
        assertNull(b.retiredAt)
        assertEquals(joinedAt, b.joinedAt)
        assertNotEquals(now, b.joinedAt)
    }

    @Test fun `a device id that is not a safe path segment is refused`() {
        val setup = setup(InMemorySyncTransport())

        val error = runCatching { runBlocking { setup.createFamily(chars(), FamilyDevice("../evil", "Phone")) } }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
    }
}
