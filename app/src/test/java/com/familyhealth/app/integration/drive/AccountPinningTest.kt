package com.familyhealth.app.integration.drive

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

private class MemoryAccountStore(var pinned: String? = null) : PinnedAccountStore {
    override fun email() = pinned
    override fun pin(email: String) {
        pinned = email
    }
}

class AccountPinningTest {
    @Test fun `pinIfAbsent stores the fetched email when none is pinned`() = runBlocking {
        val store = MemoryAccountStore()

        val outcome = AccountPinning.pinIfAbsent(store) { "  Owner@Example.test " }

        assertEquals(PinOutcome.NewlyPinned("Owner@Example.test"), outcome)
        assertEquals("Owner@Example.test", store.pinned)
    }

    @Test fun `pinIfAbsent leaves an existing pin alone and does not call Drive`() = runBlocking {
        val store = MemoryAccountStore("owner@example.test")
        var fetches = 0

        val outcome = AccountPinning.pinIfAbsent(store) { fetches++; "other@example.test" }

        assertEquals(PinOutcome.AlreadyPinned("owner@example.test"), outcome)
        assertEquals("owner@example.test", store.pinned)
        assertEquals(0, fetches)
    }

    @Test fun `pinIfAbsent pins nothing when the fetch fails`() = runBlocking {
        val store = MemoryAccountStore()

        try {
            AccountPinning.pinIfAbsent(store) { throw DriveFailure.AuthorizationRequired }
            fail("The failure must propagate")
        } catch (_: DriveFailure.AuthorizationRequired) {
            // expected
        }

        assertNull(store.pinned)
    }

    @Test fun `pinOrCompare pins when empty, confirms a match ignoring case, and reports a different account`() = runBlocking {
        val empty = MemoryAccountStore()
        assertEquals(PinOutcome.NewlyPinned("a@example.test"), AccountPinning.pinOrCompare(empty) { "a@example.test" })

        val store = MemoryAccountStore("Owner@Example.test")
        assertEquals(PinOutcome.AlreadyPinned("Owner@Example.test"), AccountPinning.pinOrCompare(store) { "owner@example.TEST" })

        val different = AccountPinning.pinOrCompare(store) { "spouse@example.test" }
        assertEquals(PinOutcome.Different("Owner@Example.test", "spouse@example.test"), different)
        assertEquals("The pin must not move", "Owner@Example.test", store.pinned)
    }

    @Test fun `sameAccount ignores case and surrounding spaces`() {
        assertTrue(AccountPinning.sameAccount(" A@x.test", "a@X.TEST "))
        assertFalse(AccountPinning.sameAccount("a@x.test", "b@x.test"))
    }
}
