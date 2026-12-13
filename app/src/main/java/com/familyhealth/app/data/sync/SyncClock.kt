package com.familyhealth.app.data.sync

import java.util.concurrent.atomic.AtomicLong

/**
 * The device's hybrid logical clock. Every local write takes a [tick] that is both the row's version (`audit.hlc`) and the
 * change's lamport; every remote change that is processed, whatever its outcome, is [observe]d so that a later local write
 * is ordered after everything this device has seen, even when the other phone's wall clock runs ahead.
 * Pure logic, safe to call from any thread.
 */
class SyncClock(initial: Long = 0L) {
    private val last = AtomicLong(initial)

    /** The next version: strictly above the previous tick and never below the wall clock. */
    fun tick(wallMillis: Long): Long = last.updateAndGet { previous -> maxOf(previous + 1, wallMillis) }

    /** Moves the clock up to a remote lamport; never moves it back. */
    fun observe(remote: Long) {
        last.accumulateAndGet(remote) { previous, value -> maxOf(previous, value) }
    }

    /** Raises the clock to at least [floor], for seeding from persisted state. Same rule as [observe]. */
    fun seed(floor: Long) = observe(floor)

    /** The highest value ticked or observed so far. */
    fun current(): Long = last.get()
}
