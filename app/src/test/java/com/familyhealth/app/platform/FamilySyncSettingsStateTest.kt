package com.familyhealth.app.platform

import com.familyhealth.app.integration.sync.runtime.FamilySyncError
import com.familyhealth.app.integration.sync.runtime.FamilySyncStatusSnapshot
import com.familyhealth.app.integration.sync.setup.FamilySetupFailure
import com.familyhealth.app.integration.sync.transport.SyncTransportFailure
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilySyncSettingsStateTest {
    private val now = 1_000_000_000_000L
    private val minute = 60_000L

    private fun snapshot(
        lastSuccessAt: Long? = null,
        lastError: FamilySyncError? = null,
        updateNeeded: Boolean = false,
        paused: Boolean = false,
        pinnedAutomatically: Boolean = false,
    ) = FamilySyncStatusSnapshot(
        lastAttemptAt = lastSuccessAt,
        lastSuccessAt = lastSuccessAt,
        lastError = lastError,
        updateNeeded = updateNeeded,
        paused = paused,
        pinnedAutomatically = pinnedAutomatically,
    )

    // ---------- status line ----------

    @Test fun neverSyncedWhenThereWasNoSuccessAndNoError() {
        val line = FamilySyncStatusLine.from(snapshot(), now)
        assertEquals(FamilySyncStatusKind.NEVER_SYNCED, line.kind)
        assertNull(line.age)
    }

    @Test fun syncedCarriesHowLongAgo() {
        val line = FamilySyncStatusLine.from(snapshot(lastSuccessAt = now - 5 * minute), now)
        assertEquals(FamilySyncStatusKind.SYNCED, line.kind)
        assertEquals(SyncAge.Minutes(5), line.age)
    }

    @Test fun pausedWinsOverEverythingElse() {
        val line = FamilySyncStatusLine.from(
            snapshot(lastSuccessAt = now - minute, lastError = FamilySyncError.RECONNECT_NEEDED, updateNeeded = true, paused = true),
            now,
        )
        assertEquals(FamilySyncStatusKind.PAUSED, line.kind)
        assertEquals(SyncAge.Minutes(1), line.age)
    }

    @Test fun updateNeededBeatsAnErrorButNotPause() {
        val line = FamilySyncStatusLine.from(snapshot(lastError = FamilySyncError.TRANSIENT, updateNeeded = true), now)
        assertEquals(FamilySyncStatusKind.UPDATE_NEEDED, line.kind)
    }

    @Test fun errorsMapToTheirOwnLines() {
        assertEquals(FamilySyncStatusKind.RECONNECT, FamilySyncStatusLine.from(snapshot(lastError = FamilySyncError.RECONNECT_NEEDED), now).kind)
        assertEquals(FamilySyncStatusKind.WRONG_ACCOUNT, FamilySyncStatusLine.from(snapshot(lastError = FamilySyncError.WRONG_ACCOUNT), now).kind)
        assertEquals(FamilySyncStatusKind.RETRYING, FamilySyncStatusLine.from(snapshot(lastError = FamilySyncError.TRANSIENT), now).kind)
        assertEquals(FamilySyncStatusKind.RETRYING, FamilySyncStatusLine.from(snapshot(lastError = FamilySyncError.FAILED), now).kind)
    }

    @Test fun anErrorStillReportsTheLastSuccessAge() {
        val line = FamilySyncStatusLine.from(snapshot(lastSuccessAt = now - 3 * 60 * minute, lastError = FamilySyncError.RECONNECT_NEEDED), now)
        assertEquals(FamilySyncStatusKind.RECONNECT, line.kind)
        assertEquals(SyncAge.Hours(3), line.age)
    }

    // ---------- age ----------

    @Test fun ageBoundaries() {
        assertEquals(SyncAge.JustNow, SyncAge.of(now, now))
        assertEquals(SyncAge.JustNow, SyncAge.of(now - 59_999, now))
        assertEquals(SyncAge.Minutes(1), SyncAge.of(now - minute, now))
        assertEquals(SyncAge.Minutes(59), SyncAge.of(now - 59 * minute, now))
        assertEquals(SyncAge.Hours(1), SyncAge.of(now - 60 * minute, now))
        assertEquals(SyncAge.Hours(23), SyncAge.of(now - 23 * 60 * minute - 59 * minute, now))
        assertEquals(SyncAge.Days(1), SyncAge.of(now - 24 * 60 * minute, now))
        assertEquals(SyncAge.Days(10), SyncAge.of(now - 10 * 24 * 60 * minute, now))
    }

    @Test fun aTimeInTheFutureReadsAsJustNow() {
        assertEquals(SyncAge.JustNow, SyncAge.of(now + 10 * minute, now))
    }

    // ---------- failure to message ----------

    @Test fun setupFailuresMapToPlainProblems() {
        assertEquals(SetupProblem.WRONG_PASSPHRASE, SetupProblem.from(FamilySetupFailure.WrongPassphrase))
        assertEquals(SetupProblem.NO_FAMILY, SetupProblem.from(FamilySetupFailure.NoFamily))
        assertEquals(SetupProblem.FAMILY_EXISTS, SetupProblem.from(FamilySetupFailure.FamilyExists))
        assertEquals(SetupProblem.UPDATE_NEEDED, SetupProblem.from(FamilySetupFailure.UpdateNeeded(minSchemaVersion = 99)))
        assertEquals(SetupProblem.UNREADABLE, SetupProblem.from(FamilySetupFailure.Unreadable("bad")))
        assertEquals(SetupProblem.CONFLICT, SetupProblem.from(FamilySetupFailure.Conflict))
        assertEquals(SetupProblem.OTHER, SetupProblem.from(FamilySetupFailure.WrongKey))
    }

    @Test fun transportFailuresSplitIntoNetworkAndReconnect() {
        assertEquals(SetupProblem.NETWORK, SetupProblem.from(FamilySetupFailure.Transport(SyncTransportFailure.Transient("offline"))))
        assertEquals(SetupProblem.RECONNECT, SetupProblem.from(FamilySetupFailure.Transport(SyncTransportFailure.AuthRequired())))
        assertEquals(SetupProblem.OTHER, SetupProblem.from(FamilySetupFailure.Transport(SyncTransportFailure.NotFound("gone"))))
        assertEquals(SetupProblem.OTHER, SetupProblem.from(FamilySetupFailure.Transport(SyncTransportFailure.Other("odd"))))
    }

    // ---------- passphrase rules ----------

    @Test fun passphraseNeedsTwelveCharacters() {
        assertEquals(PassphraseIssue.TOO_SHORT, PassphraseRules.issue("12345678901", "12345678901"))
        assertNull(PassphraseRules.issue("123456789012", "123456789012"))
    }

    @Test fun settingUpNeedsTheRepeatToMatchButJoiningDoesNot() {
        assertEquals(PassphraseIssue.MISMATCH, PassphraseRules.issue("correct horse battery", "correct horse batterY"))
        assertNull(PassphraseRules.issue("correct horse battery", null))
    }

    // ---------- submission ----------

    private class FakeBackend(private val result: SetupResult = SetupResult.Done) : FamilySyncBackend {
        var calls = 0
        var seenMode: SetupMode? = null
        var seenPassphrase: String? = null
        var arrayHandedOver: CharArray? = null

        override fun isSetUp() = false
        override fun accountEmail(): String? = null
        override fun deviceName() = "Test phone"
        override fun snapshot() = FamilySyncStatusSnapshot(null, null, null, updateNeeded = false, paused = false, pinnedAutomatically = false)
        override fun snapshots(): Flow<FamilySyncStatusSnapshot> = flowOf(snapshot())
        override suspend fun connect(mode: SetupMode, passphrase: CharArray): SetupResult {
            calls++
            seenMode = mode
            seenPassphrase = String(passphrase)
            arrayHandedOver = passphrase
            return result
        }
        override fun setPaused(paused: Boolean) = Unit
        override fun confirmAccount() = Unit
        override fun syncNow() = true
        override fun leave() = Unit
    }

    @Test fun aShortPassphraseIsBlockedBeforeAnythingRuns() = runBlocking {
        val backend = FakeBackend()
        val outcome = FamilySyncSubmission.submit(backend, SetupMode.JOIN, "short", "")
        assertEquals(FamilySyncSubmission.Outcome.Blocked(PassphraseIssue.TOO_SHORT), outcome)
        assertEquals(0, backend.calls)
    }

    @Test fun aMismatchedRepeatIsBlockedOnlyWhenSettingUp() = runBlocking {
        val backend = FakeBackend()
        val setUp = FamilySyncSubmission.submit(backend, SetupMode.SET_UP, "correct horse battery", "different one here")
        assertEquals(FamilySyncSubmission.Outcome.Blocked(PassphraseIssue.MISMATCH), setUp)
        assertEquals(0, backend.calls)

        // Joining has no repeat field, so whatever is left in it is ignored.
        val joined = FamilySyncSubmission.submit(backend, SetupMode.JOIN, "correct horse battery", "stale")
        assertEquals(FamilySyncSubmission.Outcome.Done, joined)
        assertEquals(SetupMode.JOIN, backend.seenMode)
    }

    @Test fun theBackendGetsTheModeAndPassphraseAndTheArrayIsZeroedAfterwards() = runBlocking {
        val backend = FakeBackend()
        val outcome = FamilySyncSubmission.submit(backend, SetupMode.SET_UP, "correct horse battery", "correct horse battery")
        assertEquals(FamilySyncSubmission.Outcome.Done, outcome)
        assertEquals(SetupMode.SET_UP, backend.seenMode)
        assertEquals("correct horse battery", backend.seenPassphrase)
        assertTrue(backend.arrayHandedOver!!.all { it == '\u0000' })
    }

    @Test fun aProblemFromTheBackendIsPassedOn() = runBlocking {
        val backend = FakeBackend(SetupResult.Problem(SetupProblem.WRONG_PASSPHRASE))
        val outcome = FamilySyncSubmission.submit(backend, SetupMode.JOIN, "correct horse battery", "")
        assertEquals(FamilySyncSubmission.Outcome.Problem(SetupProblem.WRONG_PASSPHRASE), outcome)
        assertTrue(backend.arrayHandedOver!!.all { it == '\u0000' })
    }

    @Test fun settingUpOverAnExistingFamilyIsAProblemNotAJoin() = runBlocking {
        val backend = FakeBackend(SetupResult.Problem(SetupProblem.from(FamilySetupFailure.FamilyExists)))
        val outcome = FamilySyncSubmission.submit(backend, SetupMode.SET_UP, "correct horse battery", "correct horse battery")
        assertEquals(FamilySyncSubmission.Outcome.Problem(SetupProblem.FAMILY_EXISTS), outcome)
    }
}
