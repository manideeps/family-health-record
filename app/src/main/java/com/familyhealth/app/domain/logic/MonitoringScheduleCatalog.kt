package com.familyhealth.app.domain.logic

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class MonitoringTestEntry(
    val labTestCode: String? = null,
    val displayName: String,
    val defaultEveryDays: Int,
)

@Serializable
data class MonitoringSaltEntry(
    val saltTokens: List<String>,
    val tests: List<MonitoringTestEntry>,
)

@Serializable
data class MonitoringScheduleBundle(
    val version: String,
    val label: String,
    val entries: List<MonitoringSaltEntry>,
)

object MonitoringScheduleCatalog {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(raw: String): MonitoringScheduleBundle {
        val bundle = json.decodeFromString<MonitoringScheduleBundle>(raw.trim())
        require(bundle.version.isNotBlank()) { "Monitoring schedule version is required" }
        require(bundle.label.isNotBlank()) { "Monitoring schedule label is required" }
        require(bundle.entries.isNotEmpty()) { "Monitoring schedule entries cannot be empty" }
        bundle.entries.forEach { entry ->
            require(entry.saltTokens.isNotEmpty()) { "Each monitoring entry needs salt tokens" }
            require(entry.tests.isNotEmpty()) { "Each monitoring entry needs at least one test" }
            entry.tests.forEach { test ->
                require(test.displayName.isNotBlank()) { "Each monitoring test needs a display name" }
                require(test.defaultEveryDays > 0) { "Monitoring interval must be positive" }
            }
        }
        return bundle
    }
}
