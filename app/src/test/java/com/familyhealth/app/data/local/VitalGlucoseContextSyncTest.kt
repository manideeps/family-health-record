package com.familyhealth.app.data.local

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.GlucoseContext
import com.familyhealth.app.domain.model.Vital
import com.familyhealth.app.domain.model.VitalType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sync rows are JSON of the domain model: a v26 vital has no `glucoseContext` key and must still apply on v27. */
class VitalGlucoseContextSyncTest {
    private val audit = AuditStamp(1, 2, "device", "Device")

    @Test fun aVersion26VitalRowWithoutTheFieldDecodesWithANullContext() {
        val v26Row = """{"id":"v1","personId":"p1","at":1000,"type":"GLUCOSE","value1":96.0,"value2":null,"unit":"mg/dL","source":"MANUAL","visitId":null,"documentId":null,"note":"fasting, before breakfast","audit":{"createdAt":1,"updatedAt":2,"updatedBy":"device","updatedByName":"Device","deletedAt":null,"hlc":7,"hlcDevice":"phone-a"}}"""

        val vital = v26Row.fromJson<Vital>()

        assertNull(vital.glucoseContext)
        assertEquals("fasting, before breakfast", vital.note)
        assertNull(vital.entity().glucoseContext)
    }

    @Test fun aVersion27VitalKeepsItsContextThroughJsonAndTheEntity() {
        GlucoseContext.entries.forEach { context ->
            val vital = Vital("v1", "p1", 1000L, VitalType.GLUCOSE, 140.0, unit = "mg/dL", glucoseContext = context, audit = audit)

            val json = vital.asJson()
            assertTrue(json.contains("\"glucoseContext\":\"${context.name}\""))
            assertEquals(vital, json.fromJson<Vital>())
            assertEquals(context.name, vital.entity().glucoseContext)
            assertEquals(vital, vital.entity().domain())
        }
    }

    @Test fun aVitalWithoutAContextEncodesItAsNullAndStaysNull() {
        val vital = Vital("v1", "p1", 1000L, VitalType.WEIGHT, 61.0, unit = "kg", audit = audit)

        assertTrue(vital.asJson().contains("\"glucoseContext\":null"))
        assertNull(vital.asJson().fromJson<Vital>().glucoseContext)
        assertNull(vital.entity().domain().glucoseContext)
    }
}
