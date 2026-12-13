package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.VaccineScheduleEntry
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class IapScheduleBundle(
    val version: String,
    val label: String,
    val verifyPrompt: String,
    val entries: List<VaccineScheduleEntry>,
)

object IapScheduleCatalog {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(raw: String): IapScheduleBundle {
        val bundle = json.decodeFromString<IapScheduleBundle>(raw.trim())
        require(bundle.version.isNotBlank()) { "IAP schedule version is required" }
        require(bundle.label.isNotBlank()) { "IAP schedule label is required" }
        require(bundle.verifyPrompt.isNotBlank()) { "IAP schedule verify prompt is required" }
        require(bundle.entries.isNotEmpty()) { "IAP schedule entries cannot be empty" }
        bundle.entries.forEach { entry ->
            require(entry.code.isNotBlank() && entry.displayName.isNotBlank()) { "Each schedule row needs a code and display name" }
            require(entry.doseNumber >= 0) { "Dose number cannot be negative" }
            require(entry.dueAgeDays >= 0) { "Due age cannot be negative" }
            entry.dueAgeDaysMax?.let { require(it >= entry.dueAgeDays) { "Maximum due age cannot be before minimum due age" } }
            require(entry.ageLabel.isNotBlank()) { "Each schedule row needs an age label" }
        }
        return bundle
    }
}
