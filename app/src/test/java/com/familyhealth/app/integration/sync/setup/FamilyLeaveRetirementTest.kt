package com.familyhealth.app.integration.sync.setup

import com.familyhealth.app.integration.sync.crypto.FamilyFileCodec
import com.familyhealth.app.integration.sync.transport.InMemorySyncTransport
import com.familyhealth.app.integration.sync.transport.SyncTransport
import com.familyhealth.app.integration.sync.transport.SyncTransportFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilyLeaveRetirementTest {
    private val phone = FamilyDevice("phone-a", "This phone")
    private val codec = FamilyFileCodec()

    private fun created(transport: SyncTransport): FamilySetupResult.Joined =
        runBlocking { FamilySyncSetup(transport).createFamily("correct horse battery staple".toCharArray(), phone) } as FamilySetupResult.Joined

    private fun allZero(bytes: ByteArray) = bytes.all { it == 0.toByte() }

    @Test fun `leaving retires this device in family json`() = runBlocking {
        val transport = InMemorySyncTransport()
        val key = created(transport).key
        val copy = key.copyOf()

        val retired = FamilyLeaveRetirement.retireBestEffort(FamilySyncSetup(transport), copy, phone.deviceId)

        assertTrue(retired)
        val members = codec.members(codec.decode(checkNotNull(transport.readFamilyFile())), key)
        assertNotNull(members.single { it.deviceId == phone.deviceId }.retiredAt)
        assertTrue("The key copy is wiped", allZero(copy))
    }

    @Test fun `a transport that fails does not stop leaving and wipes the key`() = runBlocking {
        val inner = InMemorySyncTransport()
        val key = created(inner).key
        val offline = object : SyncTransport by inner {
            override suspend fun readFamilyFile(): ByteArray? = throw SyncTransportFailure.Transient("offline")
        }
        val copy = key.copyOf()

        val retired = FamilyLeaveRetirement.retireBestEffort(FamilySyncSetup(offline), copy, phone.deviceId)

        assertFalse(retired)
        assertTrue(allZero(copy))
        val members = codec.members(codec.decode(checkNotNull(inner.readFamilyFile())), key)
        assertNull("Nothing was written", members.single().retiredAt)
    }

    @Test fun `an auth failure is swallowed too`() = runBlocking {
        val inner = InMemorySyncTransport()
        val key = created(inner).key
        val unauthorized = object : SyncTransport by inner {
            override suspend fun readFamilyFile(): ByteArray? = throw SyncTransportFailure.AuthRequired()
        }

        assertFalse(FamilyLeaveRetirement.retireBestEffort(FamilySyncSetup(unauthorized), key.copyOf(), phone.deviceId))
    }

    @Test fun `a wrong key or a missing family file is a quiet false`() = runBlocking {
        val transport = InMemorySyncTransport()
        assertFalse("No family file", FamilyLeaveRetirement.retireBestEffort(FamilySyncSetup(transport), ByteArray(32) { 1 }, phone.deviceId))

        created(transport)
        assertFalse("Wrong key", FamilyLeaveRetirement.retireBestEffort(FamilySyncSetup(transport), ByteArray(32) { 1 }, phone.deviceId))
    }

    @Test fun `an unexpected exception is swallowed`() = runBlocking {
        val key = ByteArray(32) { 7 }

        val retired = FamilyLeaveRetirement.retireBestEffort(key, "phone-a", 1_000) { _, _ -> throw IllegalStateException("boom") }

        assertFalse(retired)
        assertTrue(allZero(key))
    }

    @Test fun `a hung transport gives up after the timeout`() = runBlocking {
        val key = ByteArray(32) { 7 }

        val retired = FamilyLeaveRetirement.retireBestEffort(key, "phone-a", 50) { _, _ ->
            delay(60_000)
            RemoveDeviceResult.Retired
        }

        assertFalse(retired)
        assertTrue(allZero(key))
    }

    @Test fun `cancellation is not swallowed`() {
        val key = ByteArray(32) { 7 }

        val thrown = try {
            runBlocking { FamilyLeaveRetirement.retireBestEffort(key, "phone-a", 1_000) { _, _ -> throw CancellationException("stop") } }
            null
        } catch (cancelled: CancellationException) {
            cancelled
        }

        assertNotNull(thrown)
        assertEquals(0.toByte(), key[0])
    }
}
