package com.familyhealth.app.integration

import com.familyhealth.app.integration.gemini.ExtractionDocumentType
import com.familyhealth.app.integration.gemini.ExtractionSchemas
import com.familyhealth.app.integration.gemini.GeminiModelConfiguration
import com.familyhealth.app.integration.gemini.GeminiRetryPolicy
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiContractsTest {
    @Test
    fun defaultsAreExplicitStableModelIds() {
        val configuration = GeminiModelConfiguration()

        assertTrue(GeminiModelConfiguration.isStableModelId(configuration.printedModel))
        assertTrue(GeminiModelConfiguration.isStableModelId(configuration.handwrittenModel))
        assertFalse(GeminiModelConfiguration.isStableModelId("gemini-flash-latest"))
        assertFalse(GeminiModelConfiguration.isStableModelId("gemini-3.1-pro-preview"))
    }

    @Test
    fun labSchemaRequiresResultsAndVerbatimValues() {
        val schema = ExtractionSchemas.forType(ExtractionDocumentType.LAB_REPORT)
        val required = schema.getValue("required").jsonArray.map { it.jsonPrimitive.content }
        val result = schema.getValue("properties").jsonObject
            .getValue("results").jsonObject
            .getValue("items").jsonObject
        val resultRequired = result.getValue("required").jsonArray.map { it.jsonPrimitive.content }

        assertTrue("results" in required)
        assertTrue("testNameVerbatim" in resultRequired)
        assertTrue("valueVerbatim" in resultRequired)
        assertTrue("unreadable" in resultRequired)
    }

    @Test
    fun prescriptionSchemaRequiresMedicineReviewSignals() {
        val medicine = ExtractionSchemas.forType(ExtractionDocumentType.PRESCRIPTION)
            .getValue("properties").jsonObject
            .getValue("medicines").jsonObject
            .getValue("items").jsonObject
        val required = medicine.getValue("required").jsonArray.map { it.jsonPrimitive.content }

        assertEquals(listOf("nameVerbatim", "frequencyCode", "unreadable", "confidence"), required)
    }

    @Test
    fun visitAndDischargeSchemasRequestStructuredDiagnosesAndProcedures() {
        val visit = ExtractionSchemas.forType(ExtractionDocumentType.VISIT_SHEET)
        val visitRequired = visit.getValue("required").jsonArray.map { it.jsonPrimitive.content }
        val discharge = ExtractionSchemas.forType(ExtractionDocumentType.DISCHARGE_SUMMARY)
        val dischargeProperties = discharge.getValue("properties").jsonObject

        assertTrue("diagnoses" in visitRequired)
        assertTrue("procedures" in visitRequired)
        assertTrue(dischargeProperties.containsKey("diagnoses"))
        assertTrue(dischargeProperties.containsKey("procedures"))
        assertTrue(dischargeProperties.containsKey("vitals"))
        assertTrue("vitals" in discharge.getValue("required").jsonArray.map { it.jsonPrimitive.content })
    }

    @Test
    fun billSchemaRequestsTotalCurrencyAndCategory() {
        val bill = ExtractionSchemas.forType(ExtractionDocumentType.BILL)
        val required = bill.getValue("required").jsonArray.map { it.jsonPrimitive.content }

        assertTrue("total" in required)
        assertTrue("currency" in required)
        assertTrue("category" in required)
    }

    private fun rowItems(type: ExtractionDocumentType, key: String) = ExtractionSchemas.forType(type)
        .getValue("properties").jsonObject.getValue(key).jsonObject.getValue("items").jsonObject

    private fun assertOptionalRegion(row: kotlinx.serialization.json.JsonObject, label: String) {
        val properties = row.getValue("properties").jsonObject
        assertTrue("$label has a region", properties.containsKey("region"))
        assertFalse("$label region is optional", "region" in row.getValue("required").jsonArray.map { it.jsonPrimitive.content })
        val region = properties.getValue("region").jsonObject.getValue("properties").jsonObject
        assertEquals(setOf("page", "x", "y", "width", "height"), region.keys)
    }

    @Test
    fun medicineLabVitalAndVaccineRowsCarryAnOptionalRegion() {
        assertOptionalRegion(rowItems(ExtractionDocumentType.PRESCRIPTION, "medicines"), "medicine")
        assertOptionalRegion(rowItems(ExtractionDocumentType.LAB_REPORT, "results"), "lab result")
        assertOptionalRegion(rowItems(ExtractionDocumentType.DISCHARGE_SUMMARY, "vitals"), "vital")
        assertOptionalRegion(rowItems(ExtractionDocumentType.VISIT_SHEET, "vitals"), "visit-sheet vital")
        assertOptionalRegion(rowItems(ExtractionDocumentType.VACCINE_CARD, "entries"), "vaccine card entry")
        assertOptionalRegion(rowItems(ExtractionDocumentType.GROWTH_SHEET, "vaccinesGivenToday"), "vaccine given today")
        assertOptionalRegion(rowItems(ExtractionDocumentType.GROWTH_SHEET, "medicines"), "growth-sheet medicine")
    }

    @Test
    fun promptStatesPagesAreOneBasedAndBothProvidersShareTheNewVersion() {
        val prompt = com.familyhealth.app.integration.gemini.ExtractionPrompt.base(
            com.familyhealth.app.integration.gemini.ExtractionInput(
                documentId = "d", documentType = ExtractionDocumentType.LAB_REPORT,
                person = com.familyhealth.app.integration.gemini.ExtractionPersonContext("T", null, null, null),
                today = "2026-11-03", isHandwritten = false, text = "Hb 12.1",
            ),
        )
        assertTrue(prompt.contains("page is 1-based: the first page is page 1"))
        assertEquals("medical-extraction-v2", com.familyhealth.app.integration.gemini.ExtractionEngine.PROMPT_VERSION)
        assertEquals("medical-extraction-v2-claude", com.familyhealth.app.integration.claude.ClaudeExtractionEngine.PROMPT_VERSION)
    }

    @Test
    fun retriesRateLimitsAndServerErrorsButNeverBadRequests() {
        assertTrue(GeminiRetryPolicy.shouldRetry(429))
        assertTrue(GeminiRetryPolicy.shouldRetry(500))
        assertTrue(GeminiRetryPolicy.shouldRetry(503))
        assertFalse(GeminiRetryPolicy.shouldRetry(400))
        assertFalse(GeminiRetryPolicy.shouldRetry(403))
    }
}
