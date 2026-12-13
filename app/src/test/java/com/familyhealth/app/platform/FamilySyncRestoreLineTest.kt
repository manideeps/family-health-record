package com.familyhealth.app.platform

import com.familyhealth.app.integration.sync.engine.RestoreFailure
import com.familyhealth.app.integration.sync.engine.RestoreState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilySyncRestoreLineTest {
    private fun line(pending: Boolean, state: RestoreState) = FamilySyncRestoreLine.from(pending, state)

    @Test fun `running and not yet started both read as restoring with no retry`() {
        listOf(RestoreState.Running, RestoreState.Idle).forEach { state ->
            val shown = line(pending = true, state = state)!!
            assertEquals(FamilySyncRestoreKind.RESTORING, shown.kind)
            assertFalse(shown.retryable)
        }
    }

    @Test fun `a finished restore shows the count and stays after the flag clears`() {
        val shown = line(pending = false, state = RestoreState.Done(42))!!
        assertEquals(FamilySyncRestoreKind.DONE, shown.kind)
        assertEquals(42, shown.applied)
        assertFalse(shown.retryable)
    }

    @Test fun `no snapshot and update needed offer try again`() {
        val none = line(true, RestoreState.NoCheckpoint)!!
        val update = line(true, RestoreState.UpdateNeeded)!!
        assertEquals(FamilySyncRestoreKind.NO_CHECKPOINT, none.kind)
        assertEquals(FamilySyncRestoreKind.UPDATE_NEEDED, update.kind)
        assertTrue(none.retryable)
        assertTrue(update.retryable)
    }

    @Test fun `each failure has its own kind and offers try again`() {
        val expected = mapOf(
            RestoreFailure.NETWORK to FamilySyncRestoreKind.NETWORK,
            RestoreFailure.RECONNECT to FamilySyncRestoreKind.RECONNECT,
            RestoreFailure.UNREADABLE to FamilySyncRestoreKind.UNREADABLE,
            RestoreFailure.OTHER to FamilySyncRestoreKind.OTHER,
        )
        expected.forEach { (failure, kind) ->
            val shown = line(true, RestoreState.Failed(failure))!!
            assertEquals(kind, shown.kind)
            assertTrue(shown.retryable)
        }
    }

    @Test fun `an old result does not linger once the restore is no longer pending`() {
        listOf(
            RestoreState.Idle,
            RestoreState.Running,
            RestoreState.NoCheckpoint,
            RestoreState.UpdateNeeded,
            RestoreState.Failed(RestoreFailure.NETWORK),
        ).forEach { state -> assertNull(line(pending = false, state = state)) }
    }
}
