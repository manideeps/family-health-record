package com.familyhealth.app.integration.sync.runtime

/**
 * The in-process rule that keeps family sync to one run at a time and never loses a "sync soon" request made during a run.
 * Pure Kotlin so the decisions are JVM-testable; [FamilySyncRuntime] holds the one instance the app uses.
 *
 * Why it exists: `syncSoon` uses KEEP, so a request that arrives while the unique "soon" work is running is dropped by
 * WorkManager. (REPLACE would instead cancel a run in the middle of an import, and reset its backoff, under a stream of
 * local writes.) A dropped request would leave the newest rows unsent until the next period, so the request is remembered
 * here as **dirty**, and the run that is in progress enqueues exactly one follow-up when it ends.
 *
 * - [requestSoon]: true means nothing is running, so the caller enqueues the work. False means a run is in progress; the
 *   request is now remembered and the caller enqueues nothing.
 * - [tryBegin]: a run asks to start. If another run is in progress it is refused (and remembered as dirty), so the periodic
 *   and the "soon" worker never sync at the same time. Starting a run clears dirty: only requests made after the start count.
 * - [finish]: the run ended (any outcome, including a failure or cancellation). Returns null, or the follow-up slot (0 or 1)
 *   when a request arrived during the run. The slots alternate so the follow-up never shares a unique work name with the
 *   run that is still finishing, which KEEP would drop.
 */
class SyncRunGate {
    private var running = false
    private var dirty = false
    private var nextSlot = 0

    @Synchronized
    fun requestSoon(): Boolean {
        if (running) {
            dirty = true
            return false
        }
        return true
    }

    @Synchronized
    fun tryBegin(): Boolean {
        if (running) {
            dirty = true
            return false
        }
        running = true
        dirty = false
        return true
    }

    @Synchronized
    fun finish(): Int? {
        running = false
        if (!dirty) return null
        dirty = false
        return nextSlot.also { nextSlot = (nextSlot + 1) % FOLLOW_UP_SLOTS }
    }

    @Synchronized
    fun isRunning(): Boolean = running

    companion object {
        const val FOLLOW_UP_SLOTS = 2
    }
}
