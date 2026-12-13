package com.familyhealth.app.platform

import com.familyhealth.app.integration.sync.engine.RestoreFailure
import com.familyhealth.app.integration.sync.engine.RestoreState
import com.familyhealth.app.integration.sync.runtime.FamilySyncError
import com.familyhealth.app.integration.sync.runtime.FamilySyncStatusSnapshot
import com.familyhealth.app.integration.sync.setup.FamilySetupFailure
import com.familyhealth.app.integration.sync.transport.SyncTransportFailure
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/*
 * The decisions behind Settings > Family sync, with no Android or Compose types so they are JVM-testable: which status
 * line to show, how a setup failure reads, and whether a passphrase may be submitted. The screen is FamilySyncSettings.
 */

/** What the status line says. The order of [FamilySyncStatusLine.from] is the priority between them. */
enum class FamilySyncStatusKind { PAUSED, UPDATE_NEEDED, RECONNECT, WRONG_ACCOUNT, RETRYING, NEVER_SYNCED, SYNCED }

/** How long ago something happened, in the units the screen words ("5 min ago", "2 hours ago", "3 days ago"). */
sealed interface SyncAge {
    data object JustNow : SyncAge
    data class Minutes(val count: Int) : SyncAge
    data class Hours(val count: Int) : SyncAge
    data class Days(val count: Int) : SyncAge

    companion object {
        /** Under a minute is "just now". A time in the future (a clock set back) reads as "just now" too. */
        fun of(at: Long, now: Long): SyncAge {
            val minutes = ((now - at).coerceAtLeast(0L) / MINUTE_MS).toInt()
            return when {
                minutes < 1 -> JustNow
                minutes < 60 -> Minutes(minutes)
                minutes < 24 * 60 -> Hours(minutes / 60)
                else -> Days(minutes / (24 * 60))
            }
        }

        private const val MINUTE_MS = 60_000L
    }
}

/**
 * The status line for a set-up phone. [age] is the time since the last successful sync whenever one happened, whatever
 * the [kind], so a problem line can still say "Last synced 2 hours ago".
 */
data class FamilySyncStatusLine(val kind: FamilySyncStatusKind, val age: SyncAge?) {
    companion object {
        fun from(snapshot: FamilySyncStatusSnapshot, now: Long): FamilySyncStatusLine {
            val age = snapshot.lastSuccessAt?.let { SyncAge.of(it, now) }
            val kind = when {
                snapshot.paused -> FamilySyncStatusKind.PAUSED
                snapshot.updateNeeded -> FamilySyncStatusKind.UPDATE_NEEDED
                snapshot.lastError == FamilySyncError.RECONNECT_NEEDED -> FamilySyncStatusKind.RECONNECT
                snapshot.lastError == FamilySyncError.WRONG_ACCOUNT -> FamilySyncStatusKind.WRONG_ACCOUNT
                snapshot.lastError != null -> FamilySyncStatusKind.RETRYING
                snapshot.lastSuccessAt == null -> FamilySyncStatusKind.NEVER_SYNCED
                else -> FamilySyncStatusKind.SYNCED
            }
            return FamilySyncStatusLine(kind, age)
        }
    }
}

enum class SetupMode { SET_UP, JOIN }

/** Why set up or join did not finish. The screen words each one in plain language. */
enum class SetupProblem {
    WRONG_PASSPHRASE,

    /** Joining found no family in this Drive: offer to set one up. */
    NO_FAMILY,

    /** Setting up found a family already in this Drive: offer to join it instead. Nothing was written. */
    FAMILY_EXISTS,

    /** The family needs a newer build of the app. */
    UPDATE_NEEDED,

    /** Offline, rate limited or a Drive server error. */
    NETWORK,

    /** Drive needs to be authorized again. */
    RECONNECT,

    /** The family file could not be read. */
    UNREADABLE,

    /** Another phone kept changing the member list. Try again. */
    CONFLICT,
    OTHER,
    ;

    companion object {
        fun from(failure: FamilySetupFailure): SetupProblem = when (failure) {
            FamilySetupFailure.NoFamily -> NO_FAMILY
            FamilySetupFailure.FamilyExists -> FAMILY_EXISTS
            FamilySetupFailure.WrongPassphrase -> WRONG_PASSPHRASE
            // Only retireDevice returns this one; joining never does.
            FamilySetupFailure.WrongKey -> OTHER
            is FamilySetupFailure.UpdateNeeded -> UPDATE_NEEDED
            is FamilySetupFailure.Unreadable -> UNREADABLE
            FamilySetupFailure.Conflict -> CONFLICT
            is FamilySetupFailure.Transport -> when (failure.failure) {
                is SyncTransportFailure.AuthRequired -> RECONNECT
                is SyncTransportFailure.Transient -> NETWORK
                is SyncTransportFailure.NotFound, is SyncTransportFailure.Other -> OTHER
            }
        }
    }
}

sealed interface SetupResult {
    /** This phone is in the family and its key is saved. */
    data object Done : SetupResult

    data class Problem(val problem: SetupProblem) : SetupResult
}

enum class PassphraseIssue { TOO_SHORT, MISMATCH }

object PassphraseRules {
    /** The same minimum as the backup and bundle passphrases. */
    const val MIN_LENGTH = 12

    /** Why [passphrase] cannot be submitted yet, or null. [confirmation] is null when joining (nothing to repeat). */
    fun issue(passphrase: String, confirmation: String?): PassphraseIssue? = when {
        passphrase.length < MIN_LENGTH -> PassphraseIssue.TOO_SHORT
        confirmation != null && passphrase != confirmation -> PassphraseIssue.MISMATCH
        else -> null
    }
}

/**
 * Everything the screen needs from the app. [DriveFamilySyncBackend] is the real one; tests pass a fake. Methods that
 * touch storage are cheap enough for the main thread; [connect] is the slow one (Argon2id, then Drive) and the caller
 * runs it in a coroutine.
 */
interface FamilySyncBackend {
    /** True when this phone holds a family key, which is what "set up" means. */
    fun isSetUp(): Boolean

    /** The Google account sync uses, or null until the first sync pins it. */
    fun accountEmail(): String?

    /** This phone's name as the family sees it. */
    fun deviceName(): String

    fun snapshot(): FamilySyncStatusSnapshot

    /** Emits [snapshot] now and whenever the status changes. */
    fun snapshots(): Flow<FamilySyncStatusSnapshot>

    /**
     * Creates the family or joins it, saves the key, and schedules sync. Consumes [passphrase]: the array is zeroed when
     * this returns. Never throws for an expected failure.
     */
    suspend fun connect(mode: SetupMode, passphrase: CharArray): SetupResult

    /** The "Pause sync" switch. Resuming schedules sync again. */
    fun setPaused(paused: Boolean)

    /** The owner confirmed the automatically pinned account. */
    fun confirmAccount()

    /** Requests one sync as soon as possible. False when sync is not ready to run on this phone. */
    fun syncNow(): Boolean

    /** Forgets the family key and stops sync work. Deletes no records. */
    fun leave()

    /** The restore of the family's records after joining or reinstalling. [RestoreState.Idle] until an attempt is made. */
    fun restoreState(): Flow<RestoreState> = flowOf(RestoreState.Idle)

    /**
     * Starts one restore attempt if one is pending. [auto] is true when the screen opened (skipped when an attempt was already
     * made in this process, so a rotation cannot retry) and false for the Try again button. Returns at once.
     */
    fun resumeRestore(auto: Boolean) = Unit
}

/** What the restore section of Family sync shows. */
enum class FamilySyncRestoreKind { RESTORING, DONE, NO_CHECKPOINT, UPDATE_NEEDED, NETWORK, RECONNECT, UNREADABLE, OTHER }

/**
 * The restore line, or null when there is nothing to show. [applied] is the record count for [FamilySyncRestoreKind.DONE].
 * [retryable] kinds get a Try again button: every one that left the restore pending.
 */
data class FamilySyncRestoreLine(val kind: FamilySyncRestoreKind, val applied: Int = 0) {
    val retryable: Boolean get() = kind != FamilySyncRestoreKind.RESTORING && kind != FamilySyncRestoreKind.DONE

    companion object {
        /**
         * [pending] is the status flag. A finished restore ([RestoreState.Done]) is shown whatever the flag says; every other
         * result only while the flag is still set (leaving the family clears it, and the old result must not linger).
         * [RestoreState.Idle] with the flag set is "about to resume": shown as restoring.
         */
        fun from(pending: Boolean, state: RestoreState): FamilySyncRestoreLine? = when (state) {
            is RestoreState.Done -> FamilySyncRestoreLine(FamilySyncRestoreKind.DONE, state.applied)
            else -> if (!pending) null else when (state) {
                RestoreState.Idle, RestoreState.Running -> FamilySyncRestoreLine(FamilySyncRestoreKind.RESTORING)
                RestoreState.NoCheckpoint -> FamilySyncRestoreLine(FamilySyncRestoreKind.NO_CHECKPOINT)
                RestoreState.UpdateNeeded -> FamilySyncRestoreLine(FamilySyncRestoreKind.UPDATE_NEEDED)
                is RestoreState.Failed -> FamilySyncRestoreLine(
                    when (state.failure) {
                        RestoreFailure.NETWORK -> FamilySyncRestoreKind.NETWORK
                        RestoreFailure.RECONNECT -> FamilySyncRestoreKind.RECONNECT
                        RestoreFailure.UNREADABLE -> FamilySyncRestoreKind.UNREADABLE
                        RestoreFailure.OTHER -> FamilySyncRestoreKind.OTHER
                    },
                )
                is RestoreState.Done -> null
            }
        }
    }
}

/** Validates, then runs [FamilySyncBackend.connect] with a passphrase copy that is zeroed afterwards. */
object FamilySyncSubmission {
    sealed interface Outcome {
        data class Blocked(val issue: PassphraseIssue) : Outcome
        data object Done : Outcome
        data class Problem(val problem: SetupProblem) : Outcome
    }

    suspend fun submit(backend: FamilySyncBackend, mode: SetupMode, passphrase: String, confirmation: String): Outcome {
        PassphraseRules.issue(passphrase, confirmation.takeIf { mode == SetupMode.SET_UP })?.let { return Outcome.Blocked(it) }
        val chars = passphrase.toCharArray()
        return try {
            when (val result = backend.connect(mode, chars)) {
                SetupResult.Done -> Outcome.Done
                is SetupResult.Problem -> Outcome.Problem(result.problem)
            }
        } finally {
            chars.fill('\u0000')
        }
    }
}
