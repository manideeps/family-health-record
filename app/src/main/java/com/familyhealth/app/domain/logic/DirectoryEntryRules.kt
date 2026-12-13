package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.Doctor
import com.familyhealth.app.domain.model.Facility
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/** Directory contact CRUD validation; review/backfill never create or edit these rows. */
object DirectoryEntryRules {
    fun preparedDoctorContact(candidate: Doctor, existing: Doctor? = null): Doctor {
        val name = candidate.name.trim()
        require(name.isNotEmpty()) { "Doctor name is required" }
        val base = existing ?: candidate
        return base.copy(
            name = name,
            specialty = candidate.specialty.trim(),
            phone = normalizePhone(candidate.phone),
            facilityId = candidate.facilityId?.trim()?.takeIf(String::isNotEmpty),
        )
    }

    fun preparedFacility(facility: Facility): Facility {
        val name = facility.name.trim()
        require(name.isNotEmpty()) { "Facility name is required" }
        return facility.copy(
            name = name,
            address = facility.address?.trim()?.takeIf(String::isNotEmpty),
            phone = normalizePhone(facility.phone),
            mapsUrl = normalizeMapsUrl(facility.mapsUrl),
        )
    }

    fun dialUri(phone: String): String {
        val normalized = phone.trim()
        require(normalized.isNotEmpty()) { "Phone number is missing" }
        val dialable = buildString {
            normalized.forEach { char ->
                when {
                    char.isDigit() -> append(char)
                    char == '+' && isEmpty() -> append(char)
                }
            }
        }
        require(dialable.length >= 5) { "Enter a valid phone number" }
        return "tel:$dialable"
    }

    fun mapsUri(address: String?, mapsUrl: String?): String? {
        normalizeMapsUrl(mapsUrl)?.let { return it }
        val query = address?.trim()?.takeIf(String::isNotEmpty) ?: return null
        val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.toString())
        return "geo:0,0?q=$encoded"
    }

    fun canDial(phone: String?): Boolean = !phone.isNullOrBlank()

    fun canOpenMaps(address: String?, mapsUrl: String?): Boolean = mapsUri(address, mapsUrl) != null

    private fun normalizePhone(raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf(String::isNotEmpty) ?: return null
        require(trimmed.length in 5..24) { "Enter a valid phone number" }
        require(trimmed.any(Char::isDigit)) { "Enter a valid phone number" }
        return trimmed
    }

    private fun normalizeMapsUrl(raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf(String::isNotEmpty) ?: return null
        require(
            trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) ||
                trimmed.startsWith("geo:", ignoreCase = true),
        ) { "Maps link must start with http://, https://, or geo:" }
        return trimmed
    }
}
