package com.familyhealth.app.domain.review

import com.familyhealth.app.domain.logic.HighAlertRules
import com.familyhealth.app.domain.logic.LabAliasResolver
import com.familyhealth.app.domain.logic.OrderFulfilment
import com.familyhealth.app.domain.logic.OrderFulfilmentContext
import com.familyhealth.app.domain.model.*
import com.familyhealth.app.domain.repository.*
import kotlinx.serialization.json.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** Editable strings preserve uncertainty until a person supplies a valid value. */
data class ReviewMedicineField(
    val asWritten: String,
    val name: String,
    val salt: String,
    val strength: String,
    val dose: String,
    val unit: String,
    val frequency: String,
    val times: String,
    val daysOfWeek: String,
    val food: String,
    val confidence: Double,
    val unreadable: Boolean,
    val makeCurrent: Boolean,
    val checked: Boolean = false,
    val durationDays: String = "",
    val instructions: String = "",
    val hasTaper: Boolean = false,
    /**
     * Explicit confirmation that a current high-alert medicine really runs every day (DESIGN-V3 §6).
     * Re-confirmed in every session like patient ownership: never saved in the draft, never restored.
     */
    val dailyHighAlertAcknowledged: Boolean = false,
) {
    /**
     * Applies a UI edit while clearing confirmations that no longer hold: any substantive change clears
     * "I checked this" (unless that box itself was toggled) and the daily high-alert acknowledgement.
     * Toggling only `checked` keeps the acknowledgement, and toggling only the acknowledgement keeps `checked`.
     */
    fun applyEdit(changed: ReviewMedicineField): ReviewMedicineField {
        if (changed == this) return this
        val onlyConfirmationsChanged = changed.copy(
            checked = checked, dailyHighAlertAcknowledged = dailyHighAlertAcknowledged,
        ) == this
        return if (onlyConfirmationsChanged) changed else changed.copy(
            checked = changed.checked != checked && changed.checked,
            dailyHighAlertAcknowledged = false,
        )
    }
}
data class ReviewLabField(
    val asWritten: String,
    val testName: String,
    val value: String,
    val unit: String,
    val refLow: String,
    val refHigh: String,
    val confidence: Double,
    val unreadable: Boolean,
    val verified: Boolean = false,
)
data class ReviewAppointmentField(val date: String, val orders: List<String>, val approximate: Boolean)
data class ReviewVitalField(
    val type: String,
    val value1: String,
    val value2: String,
    val unit: String,
    val confidence: Double,
    val checked: Boolean = false,
)
data class ReviewGrowthField(
    val visitDate: String,
    val weightKg: String,
    val lengthCm: String,
    val headCircCm: String,
    val confidence: Double,
    val checked: Boolean = false,
)
data class ReviewVaccineField(
    val name: String,
    val doseNumber: String,
    val dateGiven: String,
    val brand: String,
    val batch: String,
    val site: String,
    val confidence: Double,
    val unreadable: Boolean,
    val checked: Boolean = false,
)
data class ReviewNextVaccineField(
    val asWritten: String,
    val name: String,
    val doseNumber: String,
    val dueDate: String,
    val dueVerbatim: String,
    val confidence: Double,
    val checked: Boolean = false,
)
data class ReviewBillItemField(
    val description: String,
    val amount: String,
)
data class ReviewBillField(
    val date: String,
    val invoiceNumber: String,
    val items: List<ReviewBillItemField>,
    val total: String,
    val currency: String,
    val category: String,
    val paymentMode: String,
    val extractedFacilityName: String = "",
    val facilityId: String? = null,
    val checked: Boolean = false,
)
data class ReviewVisitField(
    val admissionDate: String = "",
    val dischargeDate: String = "",
    val complaint: String = "",
    val findings: String = "",
    val advice: String = "",
    val diagnoses: List<String> = emptyList(),
    val procedures: List<String> = emptyList(),
    val checked: Boolean = false,
)
data class ReviewFulfilmentField(
    val orderId: String,
    val appointmentDate: String,
    val orderLabel: String,
    val coverageSummary: String,
    val eligible: Boolean,
    val ineligibleReason: String? = null,
    val checked: Boolean = false,
)
data class ReviewPresentation(
    val documentId: String,
    val extractionId: String,
    val documentDate: String,
    val patientNameMatches: String,
    val medicines: List<ReviewMedicineField>,
    val labResults: List<ReviewLabField>,
    val vitals: List<ReviewVitalField>,
    val growth: ReviewGrowthField?,
    val vaccinesGiven: List<ReviewVaccineField>,
    val nextVaccines: List<ReviewNextVaccineField> = emptyList(),
    val bill: ReviewBillField?,
    val nextVisit: ReviewAppointmentField?,
    val visit: ReviewVisitField?,
    val orderFulfilments: List<ReviewFulfilmentField> = emptyList(),
    val warnings: List<String>,
    val correctedJson: String,
    /** Rows and sections the second read disagreed on; derived from the extraction, never edited. */
    val secondRead: ReviewSecondRead = ReviewSecondRead.None,
)

object ReviewedExtractionMapper {
    private const val editorStateKey = "_reviewEditor"
    private const val editorStateVersion = 1
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
    fun parse(draft: ReviewDraft): ReviewPresentation {
        val root = json.parseToJsonElement(draft.correctedJson).jsonObject
        val humanCorrected = draft.extraction.correctedJson != null || draft.correctedJson != draft.extraction.rawJson
        val editor = (root[editorStateKey] as? JsonObject)
            ?.takeIf { it["version"]?.jsonPrimitive?.intOrNull == editorStateVersion && humanCorrected }
        val editorMedicines = editor?.array("medicines")
        val medicines = root.array("medicines").mapIndexed { index, element ->
            val row = element.jsonObject
            val saved = editorMedicines?.getOrNull(index) as? JsonObject
            val name = row.text("brand").ifBlank { row.text("salt") }
            val frequency = row.text("frequencyCode")
            ReviewMedicineField(
                asWritten = saved?.text("asWritten") ?: row.text("nameVerbatim"), name = saved?.text("name") ?: name,
                salt = saved?.text("salt") ?: row.text("salt"), strength = saved?.text("strength") ?: row.text("strength"),
                dose = saved?.text("dose") ?: row.text("doseAmount"), unit = saved?.text("unit") ?: row.text("doseUnit"),
                frequency = saved?.text("frequency") ?: frequency,
                times = saved?.text("times") ?: row.array("timesOfDay").mapNotNull { it.jsonPrimitive.contentOrNull }.joinToString(", ").ifBlank { defaultTimes(frequency) },
                daysOfWeek = saved?.text("daysOfWeek") ?: row.array("daysOfWeek").mapNotNull { it.jsonPrimitive.contentOrNull }.joinToString(", "),
                food = saved?.text("food") ?: row.text("timingRelativeToFood").ifBlank { "ANY" }, confidence = row.number("confidence") ?: 0.0,
                unreadable = row["unreadable"]?.jsonPrimitive?.booleanOrNull == true,
                makeCurrent = !draft.document.isBackfill && (saved?.get("makeCurrent")?.jsonPrimitive?.booleanOrNull ?: row["makeCurrent"]?.jsonPrimitive?.booleanOrNull ?: true),
                checked = humanCorrected && (saved?.get("checked")?.jsonPrimitive?.booleanOrNull ?: row["humanChecked"]?.jsonPrimitive?.booleanOrNull) == true,
                durationDays = saved?.text("durationDays") ?: row.text("durationDays"),
                instructions = saved?.text("instructions") ?: row.text("instructions"), hasTaper = row.array("taper").isNotEmpty(),
            )
        }
        val editorLabs = editor?.array("labResults")
        val labs = root.array("results").mapIndexed { index, element ->
            val row = element.jsonObject
            val saved = editorLabs?.getOrNull(index) as? JsonObject
            val written = row.text("testNameVerbatim")
            ReviewLabField(
                saved?.text("asWritten") ?: written,
                saved?.text("testName") ?: row.text("catalogCode").ifBlank { LabAliasResolver.builtInSuggest(written) },
                saved?.text("value") ?: row.text("valueNumber").ifBlank { row.text("valueText").ifBlank { row.text("valueVerbatim") } },
                saved?.text("unit") ?: row.text("unitVerbatim"), saved?.text("refLow") ?: row.text("refLow"),
                saved?.text("refHigh") ?: row.text("refHigh"), row.number("confidence") ?: 0.0,
                row["unreadable"]?.jsonPrimitive?.booleanOrNull == true,
                humanCorrected && (saved?.get("verified")?.jsonPrimitive?.booleanOrNull ?: row["verified"]?.jsonPrimitive?.booleanOrNull) == true,
            )
        }
        val editorVitals = editor?.array("vitals")
        val mapsVisitVitals = draft.document.type == DocumentType.VISIT_SHEET ||
            draft.document.type == DocumentType.DISCHARGE_SUMMARY
        val vitals = if (mapsVisitVitals) root.array("vitals").mapIndexed { index, element ->
            val row = element.jsonObject
            val saved = editorVitals?.getOrNull(index) as? JsonObject
            ReviewVitalField(
                type = saved?.text("type") ?: row.text("type"),
                value1 = saved?.text("value1") ?: row.text("value1"),
                value2 = saved?.text("value2") ?: row.text("value2"),
                unit = saved?.text("unit") ?: row.text("unit"),
                confidence = row.number("confidence") ?: 0.0,
                checked = humanCorrected && (saved?.get("checked")?.jsonPrimitive?.booleanOrNull
                    ?: row["humanChecked"]?.jsonPrimitive?.booleanOrNull) == true,
            )
        } else emptyList()
        val next = root["nextVisit"] as? JsonObject
        val savedNext = editor?.get("nextVisit") as? JsonObject
        val appointment = savedNext?.let {
            ReviewAppointmentField(
                it.text("date"),
                it.array("orders").mapNotNull { order -> order.jsonPrimitive.contentOrNull },
                it["approximate"]?.jsonPrimitive?.booleanOrNull == true,
            )
        } ?: next?.text("date")?.takeIf { it.isNotBlank() }?.let { date ->
            ReviewAppointmentField(date, next.array("orders").flatMap { entry ->
                val row = entry.jsonObject
                row.array("items").mapNotNull { it.jsonPrimitive.contentOrNull }.ifEmpty { listOf(row.text("textVerbatim")) }
            }.filter(String::isNotBlank), next["approx"]?.jsonPrimitive?.booleanOrNull == true)
        }
        val date = if (editor?.containsKey("documentDate") == true) editor.text("documentDate") else
            (root["documentDate"] as? JsonObject)?.text("value").orEmpty().ifBlank { draft.document.documentDate }
        val measurements = root["measurements"] as? JsonObject
        val savedGrowth = editor?.get("growth") as? JsonObject
        val growth = if (draft.document.type == DocumentType.GROWTH_SHEET) ReviewGrowthField(
            visitDate = savedGrowth?.text("visitDate")
                ?: (root["visitDate"] as? JsonObject)?.text("value").orEmpty().ifBlank { date },
            weightKg = savedGrowth?.text("weightKg") ?: measurements?.text("weightKg").orEmpty(),
            lengthCm = savedGrowth?.text("lengthCm") ?: measurements?.text("lengthCm").orEmpty(),
            headCircCm = savedGrowth?.text("headCircCm") ?: measurements?.text("headCircCm").orEmpty(),
            confidence = measurements?.number("confidence") ?: 0.0,
            checked = humanCorrected && (savedGrowth?.get("checked")?.jsonPrimitive?.booleanOrNull
                ?: measurements?.get("humanChecked")?.jsonPrimitive?.booleanOrNull) == true,
        ) else null
        val editorVaccines = editor?.array("vaccinesGiven")
        val mapsVaccines = draft.document.type == DocumentType.GROWTH_SHEET ||
            draft.document.type == DocumentType.VACCINE_CARD
        val vaccineSourceKey = if (draft.document.type == DocumentType.VACCINE_CARD) "entries" else "vaccinesGivenToday"
        val vaccinesGiven = if (mapsVaccines) {
            root.array(vaccineSourceKey).mapIndexed { index, element ->
                val row = element.jsonObject
                val saved = editorVaccines?.getOrNull(index) as? JsonObject
                ReviewVaccineField(
                    name = saved?.text("name") ?: row.text("nameVerbatim"),
                    doseNumber = saved?.text("doseNumber") ?: row.text("doseNumber"),
                    dateGiven = saved?.text("dateGiven") ?: row.text("dateGiven").ifBlank {
                        growth?.visitDate.orEmpty()
                    },
                    brand = saved?.text("brand") ?: row.text("brand"),
                    batch = saved?.text("batch") ?: row.text("batch"),
                    site = saved?.text("site") ?: row.text("site"),
                    confidence = row.number("confidence") ?: 0.0,
                    unreadable = row["unreadable"]?.jsonPrimitive?.booleanOrNull == true,
                    checked = humanCorrected && (saved?.get("checked")?.jsonPrimitive?.booleanOrNull
                        ?: row["humanChecked"]?.jsonPrimitive?.booleanOrNull) == true,
                )
            }
        } else emptyList()
        val savedBill = editor?.get("bill") as? JsonObject
        val facilityObj = root["facility"] as? JsonObject
        val bill = if (draft.document.type == DocumentType.BILL) ReviewBillField(
            date = savedBill?.text("date")
                ?: (root["date"] as? JsonObject)?.text("value").orEmpty().ifBlank { date },
            invoiceNumber = savedBill?.text("invoiceNumber") ?: root.text("invoiceNo"),
            items = (savedBill?.array("items") ?: root.array("items")).map { element ->
                val row = element.jsonObject
                ReviewBillItemField(row.text("description"), row.text("amount"))
            },
            total = savedBill?.text("total") ?: root.text("total"),
            currency = savedBill?.text("currency") ?: root.text("currency").ifBlank { "INR" },
            category = savedBill?.text("category") ?: root.text("category").ifBlank { BillCategory.OTHER.name },
            paymentMode = savedBill?.text("paymentMode") ?: root.text("paymentMode"),
            extractedFacilityName = savedBill?.text("extractedFacilityName")
                ?: facilityObj?.text("name").orEmpty(),
            facilityId = savedBill?.text("facilityId")?.takeIf(String::isNotBlank),
            checked = humanCorrected && (savedBill?.get("checked")?.jsonPrimitive?.booleanOrNull
                ?: root["billHumanChecked"]?.jsonPrimitive?.booleanOrNull) == true,
        ) else null
        val savedVisit = editor?.get("visit") as? JsonObject
        val visit = if (draft.document.type == DocumentType.VISIT_SHEET || draft.document.type == DocumentType.DISCHARGE_SUMMARY) {
            ReviewVisitField(
                admissionDate = savedVisit?.text("admissionDate")
                    ?: (root["admissionDate"] as? JsonObject)?.text("value").orEmpty(),
                dischargeDate = savedVisit?.text("dischargeDate")
                    ?: (root["dischargeDate"] as? JsonObject)?.text("value").orEmpty(),
                complaint = savedVisit?.text("complaint") ?: root.text("complaint"),
                findings = savedVisit?.text("findings") ?: root.text("findings"),
                advice = savedVisit?.text("advice") ?: root.text("advice").ifBlank { root.text("followUp") },
                diagnoses = savedVisit?.stringList("diagnoses") ?: root.stringList("diagnoses").ifEmpty {
                    listOfNotNull(root.text("diagnosisOrNotes").takeIf(String::isNotBlank))
                },
                procedures = savedVisit?.stringList("procedures") ?: root.stringList("procedures"),
                checked = humanCorrected && (savedVisit?.get("checked")?.jsonPrimitive?.booleanOrNull
                    ?: root["visitHumanChecked"]?.jsonPrimitive?.booleanOrNull) == true,
            )
        } else null
        val editorNextVaccines = editor?.array("nextVaccines")
        val nextVaccines = if (draft.document.type == DocumentType.GROWTH_SHEET) {
            root.array("nextVaccines").mapIndexed { index, element ->
                val row = element.jsonObject
                val saved = editorNextVaccines?.getOrNull(index) as? JsonObject
                ReviewNextVaccineField(
                    asWritten = saved?.text("asWritten") ?: row.text("nameVerbatim"),
                    name = saved?.text("name") ?: row.text("nameVerbatim"),
                    doseNumber = saved?.text("doseNumber") ?: row.text("doseNumber").ifBlank { "1" },
                    dueDate = saved?.text("dueDate") ?: row.text("dueDate"),
                    dueVerbatim = saved?.text("dueVerbatim") ?: row.text("dueVerbatim"),
                    confidence = row.number("confidence") ?: 0.0,
                    checked = humanCorrected && (saved?.get("checked")?.jsonPrimitive?.booleanOrNull == true),
                )
            }
        } else emptyList()
        val editorFulfilments = editor?.array("orderFulfilments")
        val orderFulfilments = editorFulfilments?.mapNotNull { element ->
            val row = element.jsonObject
            val orderId = row.text("orderId").ifBlank { return@mapNotNull null }
            ReviewFulfilmentField(
                orderId = orderId,
                appointmentDate = row.text("appointmentDate"),
                orderLabel = row.text("orderLabel"),
                coverageSummary = row.text("coverageSummary"),
                eligible = row["eligible"]?.jsonPrimitive?.booleanOrNull == true,
                ineligibleReason = row.text("ineligibleReason").ifBlank { null },
                checked = humanCorrected && row["checked"]?.jsonPrimitive?.booleanOrNull == true,
            )
        }.orEmpty()
        // A second-read difference that lands on a row or section is shown there (badge, listed first); only the paths
        // that map nowhere stay as warning lines, so each difference gives one clear signal.
        val secondRead = ReviewSecondReadMapper.resolve(
            draft.extraction.disagreements,
            medicineCount = medicines.size, labCount = labs.size, vitalCount = vitals.size,
            vaccineCount = vaccinesGiven.size, nextVaccineCount = nextVaccines.size,
            hasGrowth = growth != null, hasBill = bill != null, hasVisit = visit != null,
        )
        return ReviewPresentation(draft.document.id, draft.extraction.id, date, root.text("patientNameMatches"), medicines, labs, vitals, growth, vaccinesGiven, nextVaccines, bill, appointment, visit, orderFulfilments,
            root.array("warnings").mapNotNull { it.jsonPrimitive.contentOrNull } + secondRead.unmappedPaths.map { "Second read disagrees: $it" },
            draft.correctedJson, secondRead.secondRead)
    }

    /**
     * Serializes unfinished editor state without converting partial input into clinical values.
     * Patient ownership and future-visit activation are deliberately omitted: both require a fresh
     * explicit check in every review session.
     */
    fun draftJson(presentation: ReviewPresentation): String {
        val root = json.parseToJsonElement(presentation.correctedJson).jsonObject.toMutableMap()
        root[editorStateKey] = buildJsonObject {
            put("version", editorStateVersion)
            put("documentDate", presentation.documentDate)
            put("medicines", buildJsonArray { presentation.medicines.forEach { row -> add(buildJsonObject {
                put("asWritten", row.asWritten); put("name", row.name); put("salt", row.salt); put("strength", row.strength)
                put("dose", row.dose); put("unit", row.unit); put("frequency", row.frequency); put("times", row.times)
                put("daysOfWeek", row.daysOfWeek); put("food", row.food); put("makeCurrent", row.makeCurrent)
                put("checked", row.checked); put("durationDays", row.durationDays); put("instructions", row.instructions)
            }) } })
            put("labResults", buildJsonArray { presentation.labResults.forEach { row -> add(buildJsonObject {
                put("asWritten", row.asWritten); put("testName", row.testName); put("value", row.value); put("unit", row.unit)
                put("refLow", row.refLow); put("refHigh", row.refHigh); put("verified", row.verified)
            }) } })
            put("vitals", buildJsonArray { presentation.vitals.forEach { row -> add(buildJsonObject {
                put("type", row.type); put("value1", row.value1); put("value2", row.value2)
                put("unit", row.unit); put("checked", row.checked)
            }) } })
            presentation.growth?.let { growth -> put("growth", buildJsonObject {
                put("visitDate", growth.visitDate); put("weightKg", growth.weightKg)
                put("lengthCm", growth.lengthCm); put("headCircCm", growth.headCircCm)
                put("checked", growth.checked)
            }) }
            put("vaccinesGiven", buildJsonArray { presentation.vaccinesGiven.forEach { row -> add(buildJsonObject {
                put("name", row.name); put("doseNumber", row.doseNumber); put("dateGiven", row.dateGiven)
                put("brand", row.brand); put("batch", row.batch); put("site", row.site); put("checked", row.checked)
            }) } })
            put("nextVaccines", buildJsonArray { presentation.nextVaccines.forEach { row -> add(buildJsonObject {
                put("asWritten", row.asWritten); put("name", row.name); put("doseNumber", row.doseNumber)
                put("dueDate", row.dueDate); put("dueVerbatim", row.dueVerbatim); put("checked", row.checked)
            }) } })
            presentation.bill?.let { bill -> put("bill", buildJsonObject {
                put("date", bill.date); put("invoiceNumber", bill.invoiceNumber)
                put("items", buildJsonArray { bill.items.forEach { item -> add(buildJsonObject {
                    put("description", item.description); put("amount", item.amount)
                }) } })
                put("total", bill.total); put("currency", bill.currency); put("category", bill.category)
                put("paymentMode", bill.paymentMode)
                put("extractedFacilityName", bill.extractedFacilityName)
                put("facilityId", bill.facilityId.orEmpty())
                put("checked", bill.checked)
            }) }
            presentation.nextVisit?.let { visit -> put("nextVisit", buildJsonObject {
                put("date", visit.date); put("approximate", visit.approximate)
                put("orders", buildJsonArray { visit.orders.forEach { add(JsonPrimitive(it)) } })
            }) }
            presentation.visit?.let { visit -> put("visit", buildJsonObject {
                put("admissionDate", visit.admissionDate); put("dischargeDate", visit.dischargeDate)
                put("complaint", visit.complaint); put("findings", visit.findings); put("advice", visit.advice)
                put("diagnoses", visit.diagnoses.jsonArray()); put("procedures", visit.procedures.jsonArray())
                put("checked", visit.checked)
            }) }
            put("orderFulfilments", buildJsonArray { presentation.orderFulfilments.forEach { row -> add(buildJsonObject {
                put("orderId", row.orderId); put("appointmentDate", row.appointmentDate)
                put("orderLabel", row.orderLabel); put("coverageSummary", row.coverageSummary)
                put("eligible", row.eligible)
                row.ineligibleReason?.let { put("ineligibleReason", it) }
                put("checked", row.checked)
            }) } })
        }
        return json.encodeToString(JsonObject.serializer(), JsonObject(root))
    }

    fun correctedJson(presentation: ReviewPresentation): String {
        val root = json.parseToJsonElement(presentation.correctedJson).jsonObject.toMutableMap()
        root.remove(editorStateKey)
        val patientMatch = presentation.patientNameMatches.trim().lowercase().ifBlank { "unknown" }
        require(patientMatch in setOf("true", "false", "unknown")) { "Patient match must be true, false, or unknown" }
        root["patientNameMatches"] = JsonPrimitive(patientMatch)
        val originalDate = root["documentDate"] as? JsonObject
        root["documentDate"] = buildJsonObject {
            originalDate?.forEach { (key, value) -> put(key, value) }
            put("value", presentation.documentDate); put("precision", "DAY"); put("confidence", 1.0)
        }
        val originalMedicines = (root["medicines"] as? JsonArray).orEmpty()
        root["medicines"] = buildJsonArray { presentation.medicines.forEachIndexed { index, row -> add(buildJsonObject {
            (originalMedicines.getOrNull(index) as? JsonObject)?.forEach { (key, value) -> put(key, value) }
            put("nameVerbatim", row.asWritten); put("brand", row.name); put("salt", row.salt); put("strength", row.strength)
            put("doseAmount", row.dose.toDoubleOrNull()?.let(::JsonPrimitive) ?: JsonNull); put("doseUnit", row.unit)
            put("frequencyCode", row.frequency); put("timesOfDay", buildJsonArray { split(row.times).forEach { add(JsonPrimitive(it)) } })
            put("daysOfWeek", buildJsonArray { split(row.daysOfWeek).forEach { add(JsonPrimitive(it)) } }); put("timingRelativeToFood", row.food)
            put("durationDays", row.durationDays.toIntOrNull()?.let(::JsonPrimitive) ?: JsonNull); put("instructions", row.instructions)
            put("confidence", row.confidence); put("unreadable", row.unreadable); put("humanChecked", row.checked); put("makeCurrent", row.makeCurrent)
            put("dailyHighAlertAcknowledged", row.dailyHighAlertAcknowledged && ReviewReadiness.requiresDailyHighAlertAck(row, isBackfill = false))
        }) } }
        val originalResults = (root["results"] as? JsonArray).orEmpty()
        root["results"] = buildJsonArray { presentation.labResults.forEachIndexed { index, row -> add(buildJsonObject {
            (originalResults.getOrNull(index) as? JsonObject)?.forEach { (key, value) -> put(key, value) }
            put("testNameVerbatim", row.asWritten); put("catalogCode", row.testName); put("valueVerbatim", row.value)
            put("valueNumber", row.value.toDoubleOrNull()?.let(::JsonPrimitive) ?: JsonNull)
            put("valueText", if (row.value.toDoubleOrNull() == null) JsonPrimitive(row.value) else JsonNull)
            put("unitVerbatim", row.unit); put("refLow", row.refLow.toDoubleOrNull()?.let(::JsonPrimitive) ?: JsonNull)
            put("refHigh", row.refHigh.toDoubleOrNull()?.let(::JsonPrimitive) ?: JsonNull); put("confidence", row.confidence); put("verified", row.verified)
        }) } }
        val originalVitals = (root["vitals"] as? JsonArray).orEmpty()
        root["vitals"] = buildJsonArray { presentation.vitals.forEachIndexed { index, row -> add(buildJsonObject {
            (originalVitals.getOrNull(index) as? JsonObject)?.forEach { (key, value) -> put(key, value) }
            put("type", row.type.trim().uppercase())
            put("value1", row.value1.toDoubleOrNull()?.let(::JsonPrimitive) ?: JsonNull)
            put("value2", row.value2.toDoubleOrNull()?.takeIf { row.type.trim().equals("BP", ignoreCase = true) }?.let(::JsonPrimitive) ?: JsonNull)
            put("unit", row.unit)
            put("confidence", row.confidence)
            put("humanChecked", row.checked)
        }) } }
        presentation.growth?.let { growth ->
            root["visitDate"] = datedObject(root["visitDate"] as? JsonObject, growth.visitDate)
            val originalMeasurements = root["measurements"] as? JsonObject
            root["measurements"] = buildJsonObject {
                originalMeasurements?.forEach { (key, value) -> put(key, value) }
                put("weightKg", growth.weightKg.toDoubleOrNull()?.let(::JsonPrimitive) ?: JsonNull)
                put("lengthCm", growth.lengthCm.toDoubleOrNull()?.let(::JsonPrimitive) ?: JsonNull)
                put("headCircCm", growth.headCircCm.toDoubleOrNull()?.let(::JsonPrimitive) ?: JsonNull)
                put("confidence", growth.confidence)
                put("humanChecked", growth.checked)
            }
        }
        val correctedDocumentType = (root["documentType"] as? JsonPrimitive)?.contentOrNull
        val vaccineSourceKey = if (correctedDocumentType == DocumentType.VACCINE_CARD.name || root.containsKey("entries")) {
            "entries"
        } else {
            "vaccinesGivenToday"
        }
        val originalVaccines = (root[vaccineSourceKey] as? JsonArray).orEmpty()
        root[vaccineSourceKey] = buildJsonArray { presentation.vaccinesGiven.forEachIndexed { index, row -> add(buildJsonObject {
            (originalVaccines.getOrNull(index) as? JsonObject)?.forEach { (key, value) -> put(key, value) }
            put("nameVerbatim", row.name)
            put("doseNumber", row.doseNumber.toIntOrNull()?.let(::JsonPrimitive) ?: JsonNull)
            put("dateGiven", row.dateGiven.takeIf(String::isNotBlank)?.let(::JsonPrimitive) ?: JsonNull)
            put("brand", row.brand.takeIf(String::isNotBlank)?.let(::JsonPrimitive) ?: JsonNull)
            put("batch", row.batch.takeIf(String::isNotBlank)?.let(::JsonPrimitive) ?: JsonNull)
            put("site", row.site.takeIf(String::isNotBlank)?.let(::JsonPrimitive) ?: JsonNull)
            put("confidence", row.confidence)
            put("unreadable", row.unreadable)
            put("humanChecked", row.checked)
        }) } }
        if (correctedDocumentType == DocumentType.GROWTH_SHEET.name || root.containsKey("nextVaccines")) {
            val originalNextVaccines = (root["nextVaccines"] as? JsonArray).orEmpty()
            root["nextVaccines"] = buildJsonArray { presentation.nextVaccines.forEachIndexed { index, row -> add(buildJsonObject {
                (originalNextVaccines.getOrNull(index) as? JsonObject)?.forEach { (key, value) -> put(key, value) }
                put("nameVerbatim", row.asWritten.ifBlank { row.name })
                put("doseNumber", row.doseNumber.toIntOrNull()?.let(::JsonPrimitive) ?: JsonNull)
                put("dueDate", row.dueDate.takeIf(String::isNotBlank)?.let(::JsonPrimitive) ?: JsonNull)
                put("dueVerbatim", row.dueVerbatim.takeIf(String::isNotBlank)?.let(::JsonPrimitive) ?: JsonNull)
                put("confidence", row.confidence)
                put("humanChecked", row.checked)
            }) } }
        }
        presentation.bill?.let { bill ->
            root["date"] = datedObject(root["date"] as? JsonObject, bill.date)
            root["invoiceNo"] = bill.invoiceNumber.takeIf(String::isNotBlank)?.let(::JsonPrimitive) ?: JsonNull
            val originalItems = (root["items"] as? JsonArray).orEmpty()
            root["items"] = buildJsonArray { bill.items.forEachIndexed { index, item -> add(buildJsonObject {
                (originalItems.getOrNull(index) as? JsonObject)?.forEach { (key, value) -> put(key, value) }
                put("description", item.description)
                put("amount", item.amount.toDoubleOrNull()?.let(::JsonPrimitive) ?: JsonNull)
            }) } }
            root["total"] = bill.total.toDoubleOrNull()?.let(::JsonPrimitive) ?: JsonNull
            root["currency"] = JsonPrimitive(bill.currency.trim().uppercase())
            root["category"] = JsonPrimitive(bill.category.trim().uppercase())
            root["paymentMode"] = bill.paymentMode.takeIf(String::isNotBlank)?.let(::JsonPrimitive) ?: JsonNull
            root["billHumanChecked"] = JsonPrimitive(bill.checked)
        }
        val originalNextVisit = root["nextVisit"] as? JsonObject
        root["nextVisit"] = presentation.nextVisit?.let { appointment -> buildJsonObject {
            originalNextVisit?.forEach { (key, value) -> put(key, value) }
            put("date", appointment.date)
            put("approx", appointment.approximate)
            val originalOrders = (originalNextVisit?.get("orders") as? JsonArray).orEmpty()
            put("orders", buildJsonArray {
                appointment.orders.forEachIndexed { index, order -> add(buildJsonObject {
                    (originalOrders.getOrNull(index) as? JsonObject)?.forEach { (key, value) -> put(key, value) }
                    put("textVerbatim", order)
                    put("items", buildJsonArray { add(JsonPrimitive(order)) })
                }) }
            })
        } } ?: JsonNull
        presentation.visit?.let { visit ->
            root["complaint"] = JsonPrimitive(visit.complaint)
            root["findings"] = JsonPrimitive(visit.findings)
            root["advice"] = JsonPrimitive(visit.advice)
            root["followUp"] = JsonPrimitive(visit.advice)
            root["diagnoses"] = visit.diagnoses.jsonArray()
            root["procedures"] = visit.procedures.jsonArray()
            root["visitHumanChecked"] = JsonPrimitive(visit.checked)
            root["admissionDate"] = datedObject(root["admissionDate"] as? JsonObject, visit.admissionDate)
            root["dischargeDate"] = datedObject(root["dischargeDate"] as? JsonObject, visit.dischargeDate)
        }
        return json.encodeToString(JsonObject.serializer(), JsonObject(root))
    }

    fun fulfilmentContext(
        state: HealthState,
        draft: ReviewDraft,
        edited: ReviewPresentation,
    ): OrderFulfilmentContext? {
        if (draft.document.type != DocumentType.LAB_REPORT || draft.document.isBackfill || edited.labResults.isEmpty()) return null
        val sampleDate = runCatching { LocalDate.parse(edited.documentDate) }.getOrNull() ?: return null
        val resultCodes = edited.labResults
            .map { it.testName.trim().uppercase() }
            .filter { it.isNotEmpty() }
            .toSet()
        if (resultCodes.isEmpty()) return null
        return OrderFulfilmentContext(
            personId = draft.document.personId,
            sampleDate = sampleDate,
            resultCodes = resultCodes,
            orders = state.pendingOrders,
            appointments = state.appointments,
            catalog = state.labCatalog,
            documents = state.documents.associateBy { it.id },
            visits = state.visits.associateBy { it.id },
        )
    }

    fun syncOrderFulfilments(edited: ReviewPresentation, context: OrderFulfilmentContext): ReviewPresentation {
        val savedChecks = edited.orderFulfilments.associate { it.orderId to it.checked }
        val rows = OrderFulfilment.suggest(context).map { suggestion ->
            val order = suggestion.order
            val label = order.labTestCode?.takeIf { it.isNotBlank() } ?: order.freeText
            ReviewFulfilmentField(
                orderId = order.id,
                appointmentDate = suggestion.appointment.date,
                orderLabel = label,
                coverageSummary = suggestion.match.summary,
                eligible = suggestion.eligible,
                ineligibleReason = suggestion.ineligibleReason,
                checked = savedChecks[order.id] == true && suggestion.eligible,
            )
        }
        return edited.copy(orderFulfilments = rows)
    }

    fun toCommand(
        draft: ReviewDraft,
        edited: ReviewPresentation,
        fulfilmentContext: OrderFulfilmentContext? = null,
        now: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): ConfirmExtraction {
        require(edited.documentId == draft.document.id && edited.extractionId == draft.extraction.id)
        require(edited.patientNameMatches.equals("true", ignoreCase = true)) { "Confirm that this document belongs to the selected person." }
        val date = LocalDate.parse(edited.documentDate).toString()
        require(edited.medicines.all { it.checked }) { "Check each medicine against the original before confirming." }
        require(edited.labResults.all { it.verified }) { "Check each lab result against the original before confirming." }
        require(edited.vitals.all { it.checked }) { "Check each vital against the original before confirming." }
        require(edited.growth?.checked != false) { "Check the growth measurements against the original before confirming." }
        require(edited.vaccinesGiven.all { it.checked }) { "Check each vaccine against the original before confirming." }
        require(edited.bill?.checked != false) { "Check the bill details against the original before confirming." }
        require(edited.visit?.checked != false) { "Check the visit or discharge details against the original before confirming." }
        val stamp = AuditStamp(now, now, "review", "This phone")
        val personId = draft.document.personId
        val visitDetails = edited.visit
        val growthDetails = edited.growth
        val visitDate = growthDetails?.visitDate?.takeIf(String::isNotBlank)
            ?: visitDetails?.dischargeDate?.takeIf(String::isNotBlank)
            ?: date
        val admissionDate = visitDetails?.admissionDate?.takeIf(String::isNotBlank)?.let { LocalDate.parse(it) }
        val parsedVisitDate = LocalDate.parse(visitDate)
        val today = Instant.ofEpochMilli(now).atZone(zoneId).toLocalDate()
        require(admissionDate == null || !parsedVisitDate.isBefore(admissionDate)) { "Discharge date cannot be before admission date." }
        if (growthDetails != null) {
            require(!parsedVisitDate.isAfter(today)) { "Growth measurements cannot be dated in the future." }
        }
        val medicines = edited.medicines.map { row ->
            require(row.name.isNotBlank() || row.salt.isNotBlank()) { "Enter a medicine name, or reject this unreadable extraction." }
            require(!HighAlertRules.nameSaysHighAlertButSaltDoesNot(row.salt, row.name)) {
                "The salt must say methotrexate when the medicine name does, so its safeguards apply."
            }
            Medicine(id(), row.name.ifBlank { null }, HighAlertRules.effectiveSalt(row.salt, row.name), row.strength, MedicineForm.OTHER, row.unit, audit = stamp)
        }
        val createsVisit = edited.medicines.isNotEmpty() ||
            draft.document.type == DocumentType.VISIT_SHEET ||
            draft.document.type == DocumentType.DISCHARGE_SUMMARY ||
            draft.document.type == DocumentType.GROWTH_SHEET
        val visit = if (createsVisit) Visit(
            id(), personId, date = visitDate,
            reason = if (draft.document.type == DocumentType.DISCHARGE_SUMMARY) "Discharge summary" else null,
            complaint = visitDetails?.complaint?.takeIf(String::isNotBlank),
            doctorNotes = visitDetails?.advice?.takeIf(String::isNotBlank),
            findings = visitDetails?.findings.orEmpty(),
            documentIds = listOf(draft.document.id),
            episodeId = draft.document.episodeId,
            audit = stamp,
            diagnoses = visitDetails?.diagnoses.orEmpty().normalizedClinicalList(),
            procedures = visitDetails?.procedures.orEmpty().normalizedClinicalList(),
        ) else null
        val vitalAt = parsedVisitDate.atTime(12, 0).atZone(zoneId).toInstant().toEpochMilli()
        val reviewedVitals = edited.vitals.map { row ->
            val type = runCatching { VitalType.valueOf(row.type.trim().uppercase()) }
                .getOrElse { error("Choose a supported vital type.") }
            val value1 = requireNotNull(row.value1.toDoubleOrNull()) { "Enter a numeric vital value." }
            val value2 = if (type == VitalType.BP) row.value2.takeIf(String::isNotBlank)?.let {
                requireNotNull(it.toDoubleOrNull()) { "Enter a numeric second vital value." }
            } else null
            require(value1.isFinite() && value2?.isFinite() != false) { "Vital values must be finite." }
            require(row.unit.isNotBlank()) { "Vital unit is required." }
            Vital(
                id(), personId, vitalAt, type, value1, value2, row.unit.trim(),
                source = VitalSource.VISIT_SHEET,
                visitId = requireNotNull(visit).id,
                documentId = draft.document.id,
                audit = stamp,
            )
        }
        val growthVitals = growthDetails?.let { growth ->
            val values = listOf(
                Triple(VitalType.WEIGHT, growth.weightKg, "kg"),
                Triple(VitalType.HEIGHT, growth.lengthCm, "cm"),
                Triple(VitalType.HEAD_CIRC, growth.headCircCm, "cm"),
            ).mapNotNull { (type, value, unit) ->
                if (value.isBlank()) return@mapNotNull null
                val number = requireNotNull(value.toDoubleOrNull()) { "Growth measurements must be numeric or empty." }
                require(number.isFinite() && number > 0.0) { "Growth measurements must be finite and positive." }
                Vital(
                    id(), personId, vitalAt, type, number, unit = unit,
                    source = VitalSource.VISIT_SHEET,
                    visitId = requireNotNull(visit).id,
                    documentId = draft.document.id,
                    note = if (type == VitalType.HEIGHT) "Length/height as recorded on growth sheet" else null,
                    audit = stamp,
                )
            }
            require(values.isNotEmpty()) { "Enter at least one growth measurement." }
            values
        }.orEmpty()
        val vitals = reviewedVitals + growthVitals
        val immunizationsGiven = edited.vaccinesGiven.map { row ->
            require(row.name.isNotBlank()) { "Enter the vaccine name as written." }
            val doseNumber = requireNotNull(row.doseNumber.toIntOrNull()) { "Enter a numeric vaccine dose number." }
            require(doseNumber > 0) { "Vaccine dose number must be positive." }
            val dateGiven = LocalDate.parse(row.dateGiven).toString()
            require(!LocalDate.parse(dateGiven).isAfter(today)) { "Vaccine date cannot be in the future." }
            if (draft.document.type == DocumentType.GROWTH_SHEET) {
                require(dateGiven == visitDate) { "A vaccine given today must use the growth visit date." }
            }
            Immunization(
                id(), personId, row.name.trim(), doseNumber,
                dateGiven = dateGiven,
                dueDate = dateGiven,
                status = ImmunizationStatus.GIVEN,
                brand = row.brand.trim().takeIf(String::isNotBlank),
                batchNumber = row.batch.trim().takeIf(String::isNotBlank),
                site = row.site.trim().takeIf(String::isNotBlank),
                documentId = draft.document.id,
                audit = stamp,
            )
        }
        val immunizationsDue = if (draft.document.type == DocumentType.GROWTH_SHEET && !draft.document.isBackfill) {
            edited.nextVaccines.filter { it.checked }.map { row ->
                require(row.name.isNotBlank()) { "Enter the next vaccine name as written." }
                val doseNumber = requireNotNull(row.doseNumber.toIntOrNull()) { "Enter a numeric next-vaccine dose number." }
                require(doseNumber > 0) { "Next-vaccine dose number must be positive." }
                val dueDate = LocalDate.parse(row.dueDate)
                val status = if (dueDate.isBefore(today)) ImmunizationStatus.OVERDUE else ImmunizationStatus.DUE
                Immunization(
                    id(), personId, row.name.trim(), doseNumber,
                    dateGiven = null,
                    dueDate = dueDate.toString(),
                    status = status,
                    documentId = draft.document.id,
                    audit = stamp,
                )
            }
        } else {
            require(edited.nextVaccines.none { it.checked }) { "Historical backfill cannot schedule next vaccines." }
            emptyList()
        }
        val immunizations = immunizationsGiven + immunizationsDue
        val confirmedBill = edited.bill?.let { bill ->
            val billDate = LocalDate.parse(bill.date)
            require(!billDate.isAfter(today)) { "Bill date cannot be in the future." }
            val total = requireNotNull(bill.total.toDoubleOrNull()) { "Enter the bill total." }
            require(total.isFinite() && total >= 0.0) { "Bill total must be finite and non-negative." }
            val currency = bill.currency.trim().uppercase()
            require(currency.matches(Regex("[A-Z]{3}"))) { "Use a three-letter currency code." }
            val category = runCatching { BillCategory.valueOf(bill.category.trim().uppercase()) }
                .getOrElse { error("Choose a supported bill category.") }
            bill.items.forEach { item ->
                require(item.description.isNotBlank()) { "Bill item description is required." }
                item.amount.takeIf(String::isNotBlank)?.let { amount ->
                    val number = requireNotNull(amount.toDoubleOrNull()) { "Bill item amounts must be numeric or empty." }
                    require(number.isFinite() && number >= 0.0) { "Bill item amounts must be finite and non-negative." }
                }
            }
            val billId = id()
            Bill(
                billId, personId, draft.document.id, billDate.toString(),
                facilityId = bill.facilityId?.takeIf(String::isNotBlank),
                amount = total,
                currency = currency,
                category = category,
                episodeId = draft.document.episodeId,
                audit = stamp,
            ) to bill.items.mapIndexed { index, item ->
                BillLineItem(
                    id(), billId, index, item.description.trim(),
                    item.amount.takeIf(String::isNotBlank)?.toDoubleOrNull(),
                    audit = stamp,
                )
            }
        }
        val confirmedBillLineItems = confirmedBill?.second.orEmpty()
        val billRecord = confirmedBill?.first
        val prescription = if (medicines.isNotEmpty()) Prescription(id(), personId, visit?.id, draft.document.id, date = visitDate, audit = stamp) else null
        val items = edited.medicines.mapIndexed { index, row -> PrescriptionItem(
            id(), prescription!!.id, medicineId = medicines[index].id, nameAsWritten = row.asWritten,
            salt = row.salt, strength = row.strength, doseAmount = row.dose.toDoubleOrNull(), doseUnit = row.unit,
            frequencyCode = FrequencyCode.entries.firstOrNull { it.name == row.frequency },
            timesOfDay = split(row.times), daysOfWeek = split(row.daysOfWeek).mapNotNull { runCatching { dayNumber(it) }.getOrNull() },
            durationDays = row.durationDays.toIntOrNull(), instructions = row.instructions,
            timingRelativeToFood = FoodTiming.entries.firstOrNull { it.name == row.food } ?: FoodTiming.ANY,
            confidence = row.confidence, audit = stamp,
        ) }
        val plans = edited.medicines.mapIndexedNotNull { index, row ->
            if (!row.makeCurrent || draft.document.isBackfill) return@mapIndexedNotNull null
            require(!row.hasTaper) { "This prescription has a taper. Save it as history and add the exact taper plan separately." }
            val amount = requireNotNull(row.dose.toDoubleOrNull()) { "Enter a numeric dose." }
            require(amount.isFinite() && amount > 0 && row.unit.isNotBlank()) { "Dose and unit are required." }
            val schedule = scheduleFor(row.frequency)
                ?: error("Choose a supported frequency; unclear schedules cannot become current medicines.")
            val times = if (schedule == ScheduleType.AS_NEEDED) emptyList() else split(row.times).also { values ->
                require(values.isNotEmpty()); values.forEach { java.time.LocalTime.parse(it) }
            }
            val days = split(row.daysOfWeek).map { dayNumber(it) }
            if (schedule == ScheduleType.WEEKLY) require(days.isNotEmpty()) { "Choose a weekday for a weekly medicine." }
            require(!ReviewReadiness.dailyWithWeekdaySubset(schedule, days)) {
                "The frequency ${row.frequency.trim().uppercase()} means every day, but weekdays are chosen. Choose Weekly, or clear the weekdays."
            }
            require(!ReviewReadiness.requiresDailyHighAlertAck(row, draft.document.isBackfill) || row.dailyHighAlertAcknowledged) {
                "This high-alert medicine would be taken every day (${row.frequency.trim().uppercase()}). Confirm that is intended, or choose Weekly and a weekday."
            }
            val duration = row.durationDays.takeIf(String::isNotBlank)?.let { requireNotNull(it.toIntOrNull()).also { days -> require(days > 0) } }
            val end = duration?.let { LocalDate.parse(visitDate).plusDays(it.toLong() - 1).toString() }
            require(end == null || !LocalDate.parse(end).isBefore(LocalDate.now())) { "This course has ended. Save it as history with Make current turned off." }
            MedicationPlan(id(), personId, prescriptionItemId = items[index].id, medicineId = medicines[index].id, label = listOf(row.name.ifBlank { row.salt }, row.strength).filter(String::isNotBlank).joinToString(" "), doseAmount = amount, doseUnit = row.unit, scheduleType = schedule, times = times, daysOfWeek = days, startDate = visitDate, endDate = end, instructions = row.instructions, timingRelativeToFood = FoodTiming.entries.firstOrNull { it.name == row.food } ?: FoodTiming.ANY, audit = stamp)
        }
        val report = if (edited.labResults.isNotEmpty()) LabReport(id(), personId, draft.document.id, sampleDate = date, audit = stamp) else null
        val results = edited.labResults.map { row ->
            require(row.testName.isNotBlank() && row.value.isNotBlank()) { "A test code/name and result are required." }
            require(row.value.toDoubleOrNull()?.isFinite() != false) { "Lab numbers must be finite." }
            val low = row.refLow.takeIf(String::isNotBlank)?.let { requireNotNull(it.toDoubleOrNull()) { "Reference limits must be numeric or empty." } }
            val high = row.refHigh.takeIf(String::isNotBlank)?.let { requireNotNull(it.toDoubleOrNull()) { "Reference limits must be numeric or empty." } }
            require(low == null || high == null || low <= high) { "Reference range is reversed." }
            LabResult(id(), report!!.id, personId, row.testName, valueNumber = row.value.toDoubleOrNull(), valueText = row.value.takeIf { it.toDoubleOrNull() == null }, unitAsPrinted = row.unit, referenceLow = low, referenceHigh = high, sampleDate = date, confidence = row.confidence, verified = true, audit = stamp)
        }
        val future = edited.nextVisit?.takeIf { !draft.document.isBackfill && runCatching { !LocalDate.parse(it.date).isBefore(today) }.getOrDefault(false) }
        val appointment = future?.let {
            Appointment(
                id(), personId, date = it.date, dateApproximate = it.approximate,
                sourceVisitId = if (draft.document.type == DocumentType.GROWTH_SHEET) visit?.id else null,
                audit = stamp,
            )
        }
        val orders = future?.orders.orEmpty().map { MedicalOrder(id(), appointment!!.id, personId, OrderKind.LAB_TEST, freeText = it, sourceDocumentId = draft.document.id, audit = stamp) }
        val fulfilledOrders = if (report != null && fulfilmentContext != null) {
            val suggestions = OrderFulfilment.suggest(fulfilmentContext).associateBy { it.order.id }
            edited.orderFulfilments.filter { it.checked }.map { row ->
                require(row.eligible) { "Only eligible pending orders can be linked to this report." }
                val suggestion = requireNotNull(suggestions[row.orderId]) { "Selected fulfilment no longer matches pending orders." }
                require(suggestion.eligible) { suggestion.ineligibleReason ?: "Selected fulfilment is not eligible." }
                suggestion.order.copy(
                    status = OrderStatus.DONE,
                    fulfilledByDocumentId = draft.document.id,
                    fulfilledAt = now,
                    audit = stamp,
                )
            }
        } else {
            require(edited.orderFulfilments.none { it.checked }) { "Pending-order fulfilment requires a lab report confirmation context." }
            emptyList()
        }
        return ConfirmExtraction(
            draft.document.id,
            draft.extraction.id,
            correctedJson(edited),
            ConfirmationPayload(visit = visit, appointment = appointment, orders = orders, fulfilledOrders = fulfilledOrders, labReport = report, labResults = results, plans = plans, medicines = medicines, prescription = prescription, prescriptionItems = items, vitals = vitals, immunizations = immunizations, bill = billRecord, billLineItems = confirmedBillLineItems),
            correctedDocumentDate = billRecord?.date ?: date,
        )
    }

    private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun JsonObject.number(key: String) = (this[key] as? JsonPrimitive)?.doubleOrNull
    private fun JsonObject.array(key: String) = (this[key] as? JsonArray).orEmpty()
    private fun JsonObject.stringList(key: String) = array(key).mapNotNull { it.jsonPrimitive.contentOrNull }
    private fun List<String>.jsonArray() = buildJsonArray { forEach { add(JsonPrimitive(it)) } }
    private fun List<String>.normalizedClinicalList() = map(String::trim).filter(String::isNotBlank).distinct()
    private fun datedObject(original: JsonObject?, value: String) = buildJsonObject {
        original?.forEach { (key, existing) -> put(key, existing) }
        put("value", value.takeIf(String::isNotBlank)?.let(::JsonPrimitive) ?: JsonNull)
        put("precision", if (value.isBlank()) "UNKNOWN" else "DAY")
        put("confidence", 1.0)
    }
    private fun split(value: String) = splitList(value)
    internal fun splitList(value: String) = value.split(',').map(String::trim).filter(String::isNotBlank)

    /**
     * The one frequency-to-schedule table, shared by [toCommand] and `ReviewReadiness` so they cannot
     * drift. Null means unclear: such a medicine cannot become current.
     */
    internal fun scheduleFor(frequency: String): ScheduleType? = when (frequency.trim().uppercase()) {
        "OD", "BD", "TDS", "QID", "HS", "DAILY" -> ScheduleType.DAILY
        "WEEKLY" -> ScheduleType.WEEKLY
        "SOS", "AS_NEEDED" -> ScheduleType.AS_NEEDED
        else -> null
    }

    /** ISO weekday numbers for a comma-separated MON-SUN / 1-7 list, or null if any entry is not a weekday. */
    internal fun weekdayNumbers(value: String): List<Int>? = runCatching { splitList(value).map { dayNumber(it) } }.getOrNull()

    private fun id() = UUID.randomUUID().toString()
    private fun defaultTimes(frequency: String) = when (frequency.uppercase()) { "OD" -> "08:00"; "BD" -> "08:00, 20:00"; "TDS" -> "08:00, 14:00, 20:00"; "QID" -> "08:00, 12:00, 16:00, 20:00"; "HS" -> "21:00"; else -> "" }
    // A whole token must name one day ("TUE" or "Tuesday"): "TUE/THU" is not quietly read as Tuesday, it becomes a
    // WEEKDAY_INVALID blocker so the person picks the days with the chips.
    private fun dayNumber(value: String): Int = value.trim().toIntOrNull()?.also { require(it in 1..7) }
        ?: java.time.DayOfWeek.entries.firstOrNull { day -> value.trim().uppercase().let { it == day.name.take(3) || it == day.name } }?.value
        ?: error("Use MON–SUN or 1–7 for weekdays.")
}
