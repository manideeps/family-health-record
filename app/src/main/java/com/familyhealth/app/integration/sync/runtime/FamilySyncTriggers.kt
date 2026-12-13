package com.familyhealth.app.integration.sync.runtime

/**
 * When the app asks for a sync on its own: after local writes, when it comes to the foreground, and when a dose alarm fires
 * ([onDoseAlarm]). Only the decisions live
 * here, so they are JVM-testable; `HealthApplication` supplies the Android parts and the debounce.
 *
 * Nothing is requested unless [isReady] (a ledger is installed and a family key exists) and sync is not [isSuspended]
 * (paused, or a restore from a checkpoint has not finished). [requestSoon] is `FamilySyncScheduler.syncSoon`, which also
 * records "dirty" when a run is in progress ([SyncRunGate]).
 */
class FamilySyncTriggers(
    private val isReady: () -> Boolean,
    private val isSuspended: () -> Boolean,
    /** True when this phone has change-log rows that Drive has not acknowledged yet. */
    private val hasUnsentChanges: suspend () -> Boolean,
    private val requestSoon: () -> Boolean,
    private val clock: () -> Long,
    private val foregroundMinIntervalMs: Long = FOREGROUND_MIN_INTERVAL_MS,
    private val alarmMinIntervalMs: Long = ALARM_MIN_INTERVAL_MS,
) {
    private var lastForegroundAt: Long? = null
    private var lastAlarmAt: Long? = null

    /**
     * The local data changed (already debounced by the caller). Sync only if there is something to send: a change that
     * arrived from a pull moves the same revision, and syncing again for it would loop for nothing.
     */
    suspend fun onLocalChange(): Boolean {
        if (!eligible()) return false
        if (!hasUnsentChanges()) return false
        return requestSoon()
    }

    /**
     * The app came to the foreground. The pull matters most here, so unsent changes are not required. At most one request
     * per [foregroundMinIntervalMs]; a request that was not made (not ready, paused) does not use up the interval.
     */
    fun onForeground(): Boolean {
        if (!eligible()) return false
        val now = clock()
        synchronized(this) {
            val last = lastForegroundAt
            if (last != null && now - last < foregroundMinIntervalMs) return false
            lastForegroundAt = now
        }
        return requestSoon()
    }

    /**
     * A dose reminder alarm fired and its notification was posted (W7). Another phone may already have logged this dose, so a
     * sync is requested soon: its pull closes the reminder here within the debounce. Like the foreground trigger it needs
     * nothing unsent. At most one request per [alarmMinIntervalMs], so several alarms in the same minute (a family's 08:00
     * doses) make one request however fast the sync itself finishes; `syncSoon`'s KEEP is the second guard. A request that was
     * not made (not ready, paused, restore pending) does not use up the interval. Never pulls here: it only enqueues work.
     */
    fun onDoseAlarm(): Boolean {
        if (!eligible()) return false
        val now = clock()
        synchronized(this) {
            val last = lastAlarmAt
            if (last != null && now - last < alarmMinIntervalMs) return false
            lastAlarmAt = now
        }
        return requestSoon()
    }

    private fun eligible(): Boolean = isReady() && !isSuspended()

    companion object {
        const val FOREGROUND_MIN_INTERVAL_MS = 2L * 60 * 1000
        const val ALARM_MIN_INTERVAL_MS = 60L * 1000
        const val LOCAL_CHANGE_DEBOUNCE_MS = 20L * 1000
    }
}
