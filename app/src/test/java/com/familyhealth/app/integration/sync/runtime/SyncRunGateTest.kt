package com.familyhealth.app.integration.sync.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncRunGateTest {
    private val gate = SyncRunGate()

    @Test fun `a request with nothing running is for the caller to enqueue`() {
        assertTrue(gate.requestSoon())
        assertTrue("Asking twice does not remember anything", gate.requestSoon())
        assertTrue(gate.tryBegin())
        assertNull("Nothing was requested during the run", gate.finish())
    }

    @Test fun `a request during a run is remembered and gives exactly one follow up`() {
        assertTrue(gate.tryBegin())

        assertFalse(gate.requestSoon())
        assertFalse(gate.requestSoon())
        assertFalse(gate.requestSoon())

        assertEquals("Three requests, one follow-up", 0, gate.finish())
        assertNull(gate.finish())
    }

    @Test fun `only requests made after the run started count`() {
        assertTrue(gate.requestSoon())
        assertTrue(gate.tryBegin())
        assertNull(gate.finish())
    }

    @Test fun `a second run is refused while one is in progress and leaves a follow up`() {
        assertTrue(gate.tryBegin())
        assertFalse(gate.tryBegin())
        assertTrue(gate.isRunning())

        assertEquals(0, gate.finish())
        assertFalse(gate.isRunning())
        assertTrue(gate.tryBegin())
    }

    @Test fun `follow up slots alternate so a follow up never shares a name with the run that enqueued it`() {
        val slots = List(4) {
            assertTrue(gate.tryBegin())
            gate.requestSoon()
            gate.finish()
        }

        assertEquals(listOf(0, 1, 0, 1), slots)
    }

    @Test fun `a run that starts after a follow up was taken does not inherit its dirty flag`() {
        assertTrue(gate.tryBegin())
        gate.requestSoon()
        gate.finish()

        assertTrue(gate.tryBegin())
        assertNull(gate.finish())
    }
}
