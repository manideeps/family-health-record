package com.familyhealth.app.integration.sync.checkpoint

import com.familyhealth.app.integration.sync.transport.CheckpointRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckpointRetentionTest {
    private val base = 1_764_900_000_000L // 2025-12-05 02:00:00 UTC

    private fun ref(device: String, epoch: Long) = CheckpointRef("id-$device-$epoch", device, CheckpointNames.format(epoch))

    private fun daily(device: String, count: Int) = (0 until count).map { ref(device, base + it * 86_400_000L) }

    @Test fun `names format and parse in UTC`() {
        assertEquals("20251205-020000", CheckpointNames.format(base))
        assertEquals(base, CheckpointNames.parse("20251205-020000"))
        assertNull(CheckpointNames.parse("20251345-020000"))
        assertNull(CheckpointNames.parse("nonsense"))
    }

    @Test fun `name round trips through the checkpoint path rules`() {
        com.familyhealth.app.integration.sync.transport.SyncPaths.requireCheckpointName(CheckpointNames.format(base))
    }

    @Test fun `keeps everything up to fourteen`() {
        assertEquals(emptyList<CheckpointRef>(), CheckpointRetention.toTrash(daily("phoneA", 14), "phoneA"))
        assertEquals(emptyList<CheckpointRef>(), CheckpointRetention.toTrash(emptyList(), "phoneA"))
    }

    @Test fun `trashes the oldest beyond fourteen oldest first`() {
        val refs = daily("phoneA", 17)

        val trash = CheckpointRetention.toTrash(refs.shuffled(java.util.Random(1)), "phoneA")

        assertEquals(refs.take(3), trash)
    }

    @Test fun `never trashes another device's checkpoints and does not count them`() {
        val own = daily("phoneA", 15)
        val others = daily("phoneB", 20)

        val trash = CheckpointRetention.toTrash(others + own, "phoneA")

        assertEquals(own.take(1), trash)
    }

    @Test fun `a custom keep count is honoured`() {
        assertEquals(daily("phoneA", 5).take(3), CheckpointRetention.toTrash(daily("phoneA", 5), "phoneA", keep = 2))
    }

    @Test fun `a new checkpoint is due when there is none`() {
        assertTrue(CheckpointRetention.isDue(emptyList(), "phoneA", base))
        assertTrue(CheckpointRetention.isDue(daily("phoneB", 3), "phoneA", base + 10 * 86_400_000L))
    }

    @Test fun `due only when the newest is older than 24 hours`() {
        val refs = listOf(ref("phoneA", base - 3 * 86_400_000L), ref("phoneA", base))

        assertFalse(CheckpointRetention.isDue(refs, "phoneA", base + 24L * 3_600_000))
        assertTrue(CheckpointRetention.isDue(refs, "phoneA", base + 24L * 3_600_000 + 1_000))
        assertFalse(CheckpointRetention.isDue(refs, "phoneA", base + 3_600_000))
    }
}
