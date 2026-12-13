package com.familyhealth.app.integration.gemini

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

object ExtractionSchemas {
    fun forType(type: ExtractionDocumentType): JsonObject = when (type) {
        ExtractionDocumentType.LAB_REPORT -> labReport()
        ExtractionDocumentType.PRESCRIPTION -> prescription()
        ExtractionDocumentType.VISIT_SHEET -> visitSheet()
        ExtractionDocumentType.GROWTH_SHEET -> growthSheet()
        ExtractionDocumentType.VACCINE_CARD -> vaccineCard()
        ExtractionDocumentType.BILL -> bill()
        ExtractionDocumentType.IMAGING_REPORT -> imagingReport()
        ExtractionDocumentType.DISCHARGE_SUMMARY -> dischargeSummary()
        ExtractionDocumentType.OTHER -> common(
            extra = mapOf("transcription" to nullableString(), "summary" to nullableString()),
            requiredExtra = listOf("transcription"),
        )
    }

    private fun labReport() = common(
        extra = mapOf(
            "lab" to obj(
                mapOf("name" to nullableString(), "refNo" to nullableString()),
                listOf("name"),
            ),
            "sampleDate" to datedValue(),
            "reportDate" to datedValue(),
            "referredBy" to nullableString(),
            "results" to array(
                obj(
                    mapOf(
                        "testNameVerbatim" to string(),
                        "panelVerbatim" to nullableString(),
                        "valueVerbatim" to string(),
                        "valueNumber" to nullableNumber(),
                        "valueText" to nullableString(),
                        "unitVerbatim" to nullableString(),
                        "refRangeVerbatim" to nullableString(),
                        "refLow" to nullableNumber(),
                        "refHigh" to nullableNumber(),
                        "flagVerbatim" to nullableString(),
                        "method" to nullableString(),
                        "confidence" to confidence(),
                        "unreadable" to bool(),
                        "region" to fieldRegion(),
                    ),
                    listOf("testNameVerbatim", "valueVerbatim", "confidence", "unreadable"),
                ),
            ),
        ),
        requiredExtra = listOf("lab", "sampleDate", "results"),
    )

    private fun prescription() = common(
        extra = prescriptionFields(),
        requiredExtra = listOf("medicines"),
    )

    private fun visitSheet() = common(
        extra = prescriptionFields() + mapOf(
            "complaint" to nullableString(),
            "findings" to nullableString(),
            "advice" to nullableString(),
            "diagnoses" to array(string()),
            "procedures" to array(string()),
            "jointCounts" to obj(
                mapOf("tender" to nullableInteger(), "swollen" to nullableInteger()),
                emptyList(),
            ),
        ),
        requiredExtra = listOf("medicines", "diagnoses", "procedures"),
    )

    private fun growthSheet() = common(
        extra = mapOf(
            "visitDate" to datedValue(),
            "ageVerbatim" to nullableString(),
            "measurements" to obj(
                mapOf(
                    "weightKg" to nullableNumber(),
                    "lengthCm" to nullableNumber(),
                    "headCircCm" to nullableNumber(),
                    "confidence" to confidence(),
                ),
                listOf("confidence"),
            ),
            "vaccinesGivenToday" to array(vaccineEntry()),
            "nextVaccines" to array(
                obj(
                    mapOf(
                        "nameVerbatim" to string(),
                        "dueVerbatim" to nullableString(),
                        "dueDate" to nullableString(),
                        "confidence" to confidence(),
                    ),
                    listOf("nameVerbatim", "confidence"),
                ),
            ),
            "medicines" to array(medicine()),
            "advice" to nullableString(),
            "nextVisit" to nextVisit(),
        ),
        requiredExtra = listOf("visitDate", "measurements", "vaccinesGivenToday", "nextVaccines", "medicines"),
    )

    private fun vaccineCard() = common(
        extra = mapOf("entries" to array(vaccineEntry())),
        requiredExtra = listOf("entries"),
    )

    private fun bill() = common(
        extra = mapOf(
            "date" to datedValue(),
            "invoiceNo" to nullableString(),
            "items" to array(
                obj(
                    mapOf("description" to string(), "amount" to nullableNumber()),
                    listOf("description"),
                ),
            ),
            "total" to nullableNumber(),
            "currency" to nullableString(),
            "category" to enum("CONSULT", "LAB", "PHARMACY", "IMAGING", "HOSPITAL", "OTHER"),
            "paymentMode" to nullableString(),
        ),
        requiredExtra = listOf("date", "items", "total", "currency", "category"),
    )

    private fun imagingReport() = common(
        extra = mapOf(
            "modality" to nullableString(),
            "bodyPart" to nullableString(),
            "date" to datedValue(),
            "findings" to nullableString(),
            "impression" to nullableString(),
            "radiologist" to nullableString(),
        ),
        requiredExtra = listOf("date", "findings", "impression"),
    )

    private fun dischargeSummary() = common(
        extra = mapOf(
            "admissionDate" to datedValue(),
            "dischargeDate" to datedValue(),
            "diagnoses" to array(string()),
            "procedures" to array(string()),
            "vitals" to vitals(),
            "medicines" to array(medicine()),
            "followUp" to nullableString(),
        ),
        requiredExtra = listOf("admissionDate", "dischargeDate", "diagnoses", "vitals", "medicines"),
    )

    private fun prescriptionFields(): Map<String, JsonElement> = mapOf(
        "medicines" to array(medicine()),
        "diagnosisOrNotes" to nullableString(),
        "vitals" to vitals(),
        "nextVisit" to nextVisit(),
    )

    private fun vitals() = array(
        obj(
            mapOf(
                "type" to enum("BP", "WEIGHT", "HEIGHT", "TEMP", "SPO2", "PULSE"),
                "value1" to nullableNumber(),
                "value2" to nullableNumber(),
                "unit" to nullableString(),
                "confidence" to confidence(),
                "region" to fieldRegion(),
            ),
            listOf("type", "confidence"),
        ),
    )

    private fun medicine() = obj(
        mapOf(
            "nameVerbatim" to string(),
            "brand" to nullableString(),
            "salt" to nullableString(),
            "strength" to nullableString(),
            "form" to nullableString(),
            "doseAmount" to nullableNumber(),
            "doseUnit" to nullableString(),
            "frequencyVerbatim" to nullableString(),
            "frequencyCode" to enum("OD", "BD", "TDS", "QID", "HS", "SOS", "WEEKLY", "CUSTOM", "UNKNOWN"),
            "daysOfWeek" to array(string()),
            "timesOfDay" to array(string()),
            "timingRelativeToFood" to enum("AFTER", "BEFORE", "WITH", "ANY", "UNKNOWN"),
            "durationVerbatim" to nullableString(),
            "durationDays" to nullableInteger(),
            "instructions" to nullableString(),
            "isLongTerm" to nullableBoolean(),
            "unreadable" to bool(),
            "confidence" to confidence(),
            "region" to fieldRegion(),
        ),
        listOf("nameVerbatim", "frequencyCode", "unreadable", "confidence"),
    )

    private fun vaccineEntry() = obj(
        mapOf(
            "nameVerbatim" to string(),
            "doseNumber" to nullableInteger(),
            "dateGiven" to nullableString(),
            "brand" to nullableString(),
            "batch" to nullableString(),
            "site" to nullableString(),
            "confidence" to confidence(),
            "unreadable" to bool(),
            "region" to fieldRegion(),
        ),
        listOf("nameVerbatim", "confidence", "unreadable"),
    )

    private fun nextVisit() = obj(
        mapOf(
            "dateVerbatim" to nullableString(),
            "date" to nullableString(),
            "approx" to nullableBoolean(),
            "orders" to array(
                obj(
                    mapOf(
                        "kindGuess" to enum("LAB_TEST", "IMAGING", "BRING_DOCUMENT", "NOTE", "UNKNOWN"),
                        "textVerbatim" to string(),
                        "items" to array(string()),
                        "fasting" to nullableBoolean(),
                        "confidence" to confidence(),
                    ),
                    listOf("kindGuess", "textVerbatim", "items", "confidence"),
                ),
            ),
        ),
        listOf("orders"),
    )

    private fun datedValue() = obj(
        mapOf(
            "value" to nullableString(),
            "precision" to enum("DAY", "MONTH", "YEAR", "UNKNOWN"),
            "verbatim" to nullableString(),
            "confidence" to confidence(),
            "region" to fieldRegion(),
        ),
        listOf("precision", "confidence"),
    )

    private fun common(extra: Map<String, JsonElement>, requiredExtra: List<String>): JsonObject = obj(
        mapOf(
            "documentType" to enum(*ExtractionDocumentType.entries.map { it.name }.toTypedArray()),
            "patientNameAsPrinted" to nullableString(),
            "patientNameMatches" to enum("true", "false", "unknown"),
            "documentDate" to datedValue(),
            "doctor" to obj(
                mapOf("name" to nullableString(), "specialty" to nullableString(), "confidence" to confidence()),
                listOf("confidence"),
            ),
            "facility" to obj(mapOf("name" to nullableString(), "confidence" to confidence()), listOf("confidence")),
            "handwritten" to bool(),
            "overallLegibility" to enum("good", "fair", "poor"),
            "warnings" to array(string()),
        ) + extra,
        listOf(
            "documentType",
            "patientNameMatches",
            "documentDate",
            "handwritten",
            "overallLegibility",
            "warnings",
        ) + requiredExtra,
    )

    private fun obj(properties: Map<String, JsonElement>, required: List<String>): JsonObject = buildJsonObject {
        put("type", "object")
        put("additionalProperties", false)
        put("properties", JsonObject(properties))
        if (required.isNotEmpty()) put("required", JsonArray(required.map(::JsonPrimitive)))
    }

    private fun array(items: JsonElement): JsonObject = buildJsonObject {
        put("type", "array")
        put("items", items)
    }

    private fun string(): JsonObject = buildJsonObject { put("type", "string") }
    private fun bool(): JsonObject = buildJsonObject { put("type", "boolean") }
    private fun confidence(): JsonObject = buildJsonObject {
        put("type", "number")
        put("minimum", 0)
        put("maximum", 1)
    }

    private fun fieldRegion(): JsonObject = obj(
        mapOf(
            "page" to nullableInteger(),
            "x" to nullableNumber(),
            "y" to nullableNumber(),
            "width" to nullableNumber(),
            "height" to nullableNumber(),
        ),
        emptyList(),
    )

    private fun nullableString() = nullable("string")
    private fun nullableNumber() = nullable("number")
    private fun nullableInteger() = nullable("integer")
    private fun nullableBoolean() = nullable("boolean")

    private fun nullable(type: String): JsonObject = buildJsonObject {
        put("type", buildJsonArray {
            add(JsonPrimitive(type))
            add(JsonPrimitive("null"))
        })
    }

    private fun enum(vararg values: String): JsonObject = buildJsonObject {
        put("type", "string")
        put("enum", JsonArray(values.map(::JsonPrimitive)))
    }
}
