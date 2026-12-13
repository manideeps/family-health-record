package com.familyhealth.app.integration.sync.runtime

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilySyncTriggersTest {
    private var now = 1_700_000_000_000L
    private var ready = true
    private var suspended = false
    private var unsent = true
    private var requests = 0

    private val triggers = FamilySyncTriggers(
        isReady = { ready },
        isSuspended = { suspended },
        hasUnsentChanges = { unsent },
        requestSoon = {
            requests++
            true
        },
        clock = { now },
    )

    @Test fun `a local change with unsent rows requests a sync`() = runBlocking {
        assertTrue(triggers.onLocalChange())
        assertEquals(1, requests)
    }

    @Test fun `a local change with nothing unsent requests nothing`() = runBlocking {
        unsent = false

        assertFalse(triggers.onLocalChange())

        assertEquals("A change that only arrived from a pull must not start another sync", 0, requests)
    }

    @Test fun `nothing is requested without a family key or ledger`() = runBlocking {
        ready = false

        assertFalse(triggers.onLocalChange())
        assertFalse(triggers.onForeground())

        assertEquals(0, requests)
    }

    @Test fun `nothing is requested while paused or while a restore is pending`() = runBlocking {
        suspended = true

        assertFalse(triggers.onLocalChange())
        assertFalse(triggers.onForeground())

        assertEquals(0, requests)
    }

    @Test fun `foreground requests a sync even with nothing unsent because the pull matters`() {
        unsent = false

        assertTrue(triggers.onForeground())

        assertEquals(1, requests)
    }

    @Test fun `foreground is limited to once every two minutes`() {
        assertTrue(triggers.onForeground())

        now += 119_999
        assertFalse(triggers.onForeground())

        now += 1
        assertTrue(triggers.onForeground())
        assertEquals(2, requests)
    }

    @Test fun `a foreground that was not requested does not use up the interval`() {
        suspended = true
        assertFalse(triggers.onForeground())

        suspended = false
        now += 1_000
        assertTrue(triggers.onForeground())
        assertEquals(1, requests)
    }

    @Test fun `local changes are not rate limited by the foreground interval`() = runBlocking {
        assertTrue(triggers.onForeground())

        assertTrue(triggers.onLocalChange())
        assertEquals(2, requests)
    }
}
