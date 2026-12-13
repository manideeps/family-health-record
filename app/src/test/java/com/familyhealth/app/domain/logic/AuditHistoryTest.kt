package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.AuditEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class AuditHistoryTest {
    private val zone = ZoneId.of("UTC")

    private fun entry(
        sequence: Long,
        type: String,
        id: String,
        operation: String = "UPSERT",
        patch: String = "{}",
        at: Long = sequence * 1_000L,
        deviceId: String = "phone-a",
        deviceName: String = "Phone A",
    ) = AuditEntry(sequence, type, id, operation, patch, at, deviceId, deviceName)

    @Test
    fun filtersEntityHistoryNewestFirst() {
        val rows = AuditHistory.forEntity(
            listOf(
                entry(1, "Document", "doc-1", patch = "{\"status\":\"CAPTURED\"}"),
                entry(2, "Document", "doc-1", patch = "{\"status\":\"CONFIRMED\"}"),
                entry(3, "Bill", "bill-1"),
            ),
            "Document",
            "doc-1",
            zone,
        )
        assertEquals(2, rows.size)
        assertEquals(2L, rows.first().sequence)
        assertEquals("Confirmed after review", rows.first().detail)
    }

    @Test
    fun detectsDualEditNoticeWithinSameMinute() {
        val first = entry(1, "MedicationPlan", "plan-1", at = 1_000L, deviceId = "phone-a", deviceName = "Phone A")
        val second = entry(2, "MedicationPlan", "plan-1", at = 30_000L, deviceId = "phone-b", deviceName = "Phone B")
        assertTrue(AuditHistory.dualEditNotice(second, first))
        val rows = AuditHistory.forEntity(listOf(first, second), "MedicationPlan", "plan-1", zone)
        assertTrue(rows.first().dualEditNotice)
    }

    @Test
    fun ignoresDualEditAcrossDifferentDevicesAfterOneMinute() {
        val first = entry(1, "Bill", "bill-1", at = 0L, deviceId = "phone-a")
        val second = entry(2, "Bill", "bill-1", at = 120_000L, deviceId = "phone-b")
        assertFalse(AuditHistory.dualEditNotice(second, first))
    }

    @Test
    fun summarizesDeleteAndPatchHints() {
        assertEquals("Removed from active lists", AuditHistory.summarizePatch("DELETE", "{\"deletedAt\":123}"))
        // From schema 25 a removal logs the whole row (its audit holds "deletedAt"); a merge adds `mergedInto` and stays "Deleted".
        assertEquals("Removed from active lists", AuditHistory.summarizePatch("DELETE", "{\"id\":\"a\",\"audit\":{\"deletedAt\":123,\"hlc\":4}}"))
        assertEquals("Deleted", AuditHistory.summarizePatch("DELETE", "{\"id\":\"a\",\"audit\":{\"deletedAt\":123},\"mergedInto\":\"b\"}"))
        assertEquals("Deleted", AuditHistory.summarizePatch("DELETE", "{\"mergedInto\":\"b\"}"))
        assertEquals("Health event link changed", AuditHistory.summarizePatch("UPSERT", "{\"episodeId\":\"event-1\"}"))
        assertEquals("Archived", AuditHistory.operationLabel("DELETE", "HealthEvent"))
    }

    @Test
    fun recentHouseholdLimitsRows() {
        val entries = (1L..60L).map { entry(it, "Document", "doc-$it") }
        assertEquals(50, AuditHistory.recentHousehold(entries, limit = 50, zone).size)
        assertEquals(60L, AuditHistory.recentHousehold(entries, limit = 50, zone).first().sequence)
    }
}
