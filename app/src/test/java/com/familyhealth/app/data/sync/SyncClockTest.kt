package com.familyhealth.app.data.sync

import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncClockTest {
    @Test
    fun tickFollowsTheWallClockWhenItIsAhead() {
        val clock = SyncClock()
        assertEquals(1_000L, clock.tick(1_000L))
        assertEquals(2_000L, clock.tick(2_000L))
    }

    @Test
    fun tickIsStrictlyIncreasingEvenWhenTheWallClockStandsStillOrGoesBack() {
        val clock = SyncClock()
        val first = clock.tick(1_000L)
        assertEquals(first + 1, clock.tick(1_000L))
        assertEquals(first + 2, clock.tick(500L))
        assertEquals(first + 3, clock.tick(0L))
    }

    @Test
    fun observeRaisesTheClockAndNeverLowersIt() {
        val clock = SyncClock()
        clock.tick(1_000L)
        clock.observe(5_000L)
        assertEquals(5_000L, clock.current())
        clock.observe(10L)
        assertEquals(5_000L, clock.current())
        // The next local write is ordered after the observed remote lamport although the wall clock is far behind.
        assertEquals(5_001L, clock.tick(1_200L))
    }

    @Test
    fun aRemoteClockFortyMinutesAheadPullsLaterLocalTicksPastIt() {
        val wall = 1_700_000_000_000L
        val remote = wall + 40 * 60_000L
        val clock = SyncClock()
        clock.tick(wall)
        clock.observe(remote)
        val edit = clock.tick(wall + 5_000L)
        assertTrue("a local edit after seeing the remote change must be ordered after it", edit > remote)
    }

    @Test
    fun seedingFromPersistedStateWorksLikeObserve() {
        val clock = SyncClock(initial = 100L)
        clock.seed(9_000L)
        clock.seed(8_000L)
        assertEquals(9_000L, clock.current())
        assertEquals(9_001L, clock.tick(50L))
    }

    @Test
    fun concurrentTicksNeverRepeat() {
        val clock = SyncClock()
        val pool = Executors.newFixedThreadPool(8)
        try {
            val tasks = List(8) { Callable { List(2_000) { clock.tick(1_000L) } } }
            val all = pool.invokeAll(tasks).flatMap { it.get() }
            assertEquals(all.size, all.toSet().size)
            assertEquals(1_000L + all.size - 1, all.max())
        } finally {
            pool.shutdownNow()
        }
    }
}
