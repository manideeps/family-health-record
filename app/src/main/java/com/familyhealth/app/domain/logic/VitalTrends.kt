package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.EntityId
import com.familyhealth.app.domain.model.Vital
import com.familyhealth.app.domain.model.VitalType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class BpTrendReading(val vital: Vital, val date: LocalDate, val systolic: Double, val diastolic: Double)

/** BP trend helpers for manual and confirmed vitals. */
object VitalTrends {
    const val NORMAL_SYSTOLIC_LOW = 90.0
    const val NORMAL_SYSTOLIC_HIGH = 120.0
    const val NORMAL_DIASTOLIC_LOW = 60.0
    const val NORMAL_DIASTOLIC_HIGH = 80.0

    fun bpReadings(vitals: List<Vital>, personId: EntityId, zone: ZoneId = ZoneId.systemDefault()): List<BpTrendReading> =
        vitals
            .asSequence()
            .filter { vital ->
                vital.personId == personId &&
                    vital.type == VitalType.BP &&
                    vital.audit.deletedAt == null &&
                    vital.value2 != null
            }
            .mapNotNull { vital ->
                val diastolic = vital.value2 ?: return@mapNotNull null
                val date = Instant.ofEpochMilli(vital.at).atZone(zone).toLocalDate()
                BpTrendReading(vital, date, vital.value1, diastolic)
            }
            .sortedBy { it.vital.at }
            .toList()
}
