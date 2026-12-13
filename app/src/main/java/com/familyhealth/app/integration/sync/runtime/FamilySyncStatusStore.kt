package com.familyhealth.app.integration.sync.runtime

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/** Why the last sync run did not complete. Stored by name, so do not rename values. */
enum class FamilySyncError {
    /** Silent Google authorization failed: the user must reconnect Drive. Changes queue locally meanwhile. */
    RECONNECT_NEEDED,

    /** The signed-in Google account is not the pinned one. Nothing was written. */
    WRONG_ACCOUNT,

    /** Offline, rate limited or a Drive server error, and the bounded retries ran out. */
    TRANSIENT,

    /** Any other failure (a corrupt chunk, a ledger error, an unexpected exception). */
    FAILED,
}

/** What [FamilySyncRunner] needs to read and record. Implemented by [FamilySyncStatusStore] and by test fakes. */
interface FamilySyncStatus {
    /** The "Pause sync" switch. A paused runner does nothing at all. */
    val paused: Boolean

    /** When the last "reconnect needed" notification was shown, or 0. */
    val lastReconnectNoticeAt: Long

    fun recordAttempt(at: Long)

    /** A run completed: sets the last-success time and clears the error and the update-needed flag. */
    fun recordSuccess(at: Long)

    fun recordError(error: FamilySyncError)

    fun setUpdateNeeded(needed: Boolean)

    /** True when the account was pinned by the first sync rather than by the user's authorization step. */
    fun setPinnedAutomatically(value: Boolean)

    fun recordReconnectNotice(at: Long)

    /**
     * True from the moment this phone joins a family until the checkpoint restore has finished (or after an interrupted
     * restore, until it resumes). While it is set a run does nothing: syncing a half-restored database would push and pull
     * against cursors that are not yet seeded.
     */
    val restorePending: Boolean

    fun setRestorePending()

    fun clearRestorePending()
}

/** Everything the Settings screen shows about sync, in one read. Times are epoch millis, null when it never happened. */
data class FamilySyncStatusSnapshot(
    val lastAttemptAt: Long?,
    val lastSuccessAt: Long?,
    val lastError: FamilySyncError?,
    val updateNeeded: Boolean,
    val paused: Boolean,
    /** The account was pinned by the first sync, so Settings should show "Syncing as <email>" for the owner to confirm. */
    val pinnedAutomatically: Boolean,
    /** This phone joined a family and its checkpoint restore has not finished yet (or was cut short and will resume). */
    val restorePending: Boolean = false,
)

/** [FamilySyncStatus] in SharedPreferences `family_sync_status`. Holds no secrets and no personal data. */
class FamilySyncStatusStore(private val preferences: SharedPreferences) : FamilySyncStatus {
    constructor(context: Context) : this(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE))

    override var paused: Boolean
        get() = preferences.getBoolean(PAUSED, false)
        set(value) = preferences.edit().putBoolean(PAUSED, value).apply()

    override val lastReconnectNoticeAt: Long get() = preferences.getLong(RECONNECT_NOTICE_AT, 0L)

    val pinnedAutomatically: Boolean get() = preferences.getBoolean(PINNED_AUTOMATICALLY, false)

    override val restorePending: Boolean get() = preferences.getBoolean(RESTORE_PENDING, false)

    // commit(), not apply(): the flag must be on disk before the join continues, or a kill could leave a restore unmarked.
    override fun setRestorePending() {
        preferences.edit().putBoolean(RESTORE_PENDING, true).commit()
    }

    override fun clearRestorePending() {
        preferences.edit().remove(RESTORE_PENDING).commit()
    }

    override fun recordAttempt(at: Long) {
        preferences.edit().putLong(LAST_ATTEMPT_AT, at).apply()
    }

    override fun recordSuccess(at: Long) {
        preferences.edit().putLong(LAST_SUCCESS_AT, at).remove(LAST_ERROR).putBoolean(UPDATE_NEEDED, false).apply()
    }

    override fun recordError(error: FamilySyncError) {
        preferences.edit().putString(LAST_ERROR, error.name).apply()
    }

    override fun setUpdateNeeded(needed: Boolean) {
        preferences.edit().putBoolean(UPDATE_NEEDED, needed).apply()
    }

    override fun setPinnedAutomatically(value: Boolean) {
        preferences.edit().putBoolean(PINNED_AUTOMATICALLY, value).apply()
    }

    override fun recordReconnectNotice(at: Long) {
        preferences.edit().putLong(RECONNECT_NOTICE_AT, at).apply()
    }

    fun snapshot(): FamilySyncStatusSnapshot = FamilySyncStatusSnapshot(
        lastAttemptAt = preferences.getLong(LAST_ATTEMPT_AT, 0L).takeIf { it > 0 },
        lastSuccessAt = preferences.getLong(LAST_SUCCESS_AT, 0L).takeIf { it > 0 },
        lastError = preferences.getString(LAST_ERROR, null)?.let { name -> FamilySyncError.entries.firstOrNull { it.name == name } },
        updateNeeded = preferences.getBoolean(UPDATE_NEEDED, false),
        paused = paused,
        pinnedAutomatically = pinnedAutomatically,
        restorePending = restorePending,
    )

    /** Emits the current status, then again whenever it changes. For the Settings screen. */
    fun snapshots(): Flow<FamilySyncStatusSnapshot> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trySend(snapshot()) }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        trySend(snapshot())
        awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()

    companion object {
        const val PREFS = "family_sync_status"
        private const val LAST_ATTEMPT_AT = "last_attempt_at"
        private const val LAST_SUCCESS_AT = "last_success_at"
        private const val LAST_ERROR = "last_error"
        private const val UPDATE_NEEDED = "update_needed"
        private const val PAUSED = "paused"
        private const val PINNED_AUTOMATICALLY = "pinned_automatically"
        private const val RECONNECT_NOTICE_AT = "reconnect_notice_at"
        private const val RESTORE_PENDING = "restore_pending"
    }
}
