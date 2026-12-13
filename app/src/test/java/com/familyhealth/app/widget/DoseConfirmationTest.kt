package com.familyhealth.app.widget

import com.familyhealth.app.domain.repository.UNDO_DOSE_WINDOW_MILLIS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DoseConfirmationTest {
    private val written = 1_000_000L
    private val confirmation = DoseConfirmation("plan-1", 1_790_000_000_000L, "event-1", loggedAt = written - 5_000, writtenAt = written)

    @Test fun roundTripsThroughItsStoredForm() {
        assertEquals(confirmation, DoseConfirmation.decode(confirmation.encode()))
    }

    @Test fun malformedStoredValuesDecodeToNull() {
        assertNull(DoseConfirmation.decode(null))
        assertNull(DoseConfirmation.decode(""))
        assertNull(DoseConfirmation.decode("a|1|b|2"))
        assertNull(DoseConfirmation.decode("a|x|b|2|3"))
        assertNull(DoseConfirmation.decode("|1|b|2|3"))
        assertNull(DoseConfirmation.decode("a|1||2|3"))
    }

    @Test fun staysLiveForLessThanTheUndoWindowAndThenExpires() {
        assertTrue(confirmation.isLive(written))
        assertTrue(confirmation.isLive(written + DoseConfirmation.LIVE_MILLIS))
        assertFalse(confirmation.isLive(written + DoseConfirmation.LIVE_MILLIS + 1))
        assertFalse(confirmation.isLive(written + UNDO_DOSE_WINDOW_MILLIS))
    }

    @Test fun neverOutlivesTheRepositorysUndoWindow() {
        assertTrue(DoseConfirmation.LIVE_MILLIS < UNDO_DOSE_WINDOW_MILLIS)
    }

    @Test fun aClockSetBackwardsIsNotLive() {
        assertFalse(confirmation.isLive(written - 1))
    }
}
