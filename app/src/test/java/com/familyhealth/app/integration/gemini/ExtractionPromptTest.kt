package com.familyhealth.app.integration.gemini

import org.junit.Assert.assertEquals
import org.junit.Test

/** Pins the Gemini prompt to the text it had before the prompt builder was shared with the Claude engine. */
class ExtractionPromptTest {
    private val person = ExtractionPersonContext("Test Person", "2015-04-01", "F", "11")
    private val jpeg = GeminiImage("image/jpeg", byteArrayOf(1))

    private val rules = listOf(
        "Rules:",
        "1. Transcribe the text as written before interpreting it.",
        "2. Never invent a value or medicine. Set unreadable=true and leave interpretations null when unclear.",
        "3. Keep doses, values, units, flags, and reference ranges exactly as printed. Do not convert units.",
        "4. Resolve relative dates using today's date and the visit date, but preserve the original wording.",
        "5. Give confidence from 0 to 1 for each field that supports it.",
        "6. When a field or row location is visible, include region {page,x,y,width,height} with normalized 0–1 coordinates. page is 1-based: the first page is page 1. Give a region for each medicine, lab result, vital and vaccine row.",
        "7. Return only JSON matching the supplied schema.",
    )

    @Test
    fun prescriptionPromptIsUnchanged() {
        val input = ExtractionInput(
            documentId = "d1",
            documentType = ExtractionDocumentType.PRESCRIPTION,
            person = person,
            today = "2026-11-03",
            visitDate = "2026-11-01",
            isHandwritten = true,
            images = listOf(jpeg),
            knownMedicines = listOf(KnownMedicine("Brand", "Salt", "5 mg", null)),
        )
        val expected = listOf(
            "You are extracting one medical document for a private family health record.",
            "Document type: PRESCRIPTION.",
            "Patient on record: Test Person, sex F, born 2015-04-01, age 11.",
            "Today is 2026-11-03. Visit date if known: 2026-11-01.",
            "Known medicines (hints only; never add one unless visible on the page):",
            "- Brand | Salt | 5 mg | ",
        ) + rules

        assertEquals(expected.joinToString("\n", postfix = "\n"), ExtractionPrompt.base(input))
    }

    @Test
    fun labPromptIsUnchangedAndListsTheCatalog() {
        val input = ExtractionInput(
            documentId = "d2",
            documentType = ExtractionDocumentType.LAB_REPORT,
            person = ExtractionPersonContext("Test Person", null, null, null),
            today = "2026-11-03",
            isHandwritten = false,
            text = "Hb 12.1 g/dL",
            labCatalog = listOf(LabCatalogHint("HB", "Hemoglobin", listOf("Hb", "Haemoglobin"))),
        )
        val expected = listOf(
            "You are extracting one medical document for a private family health record.",
            "Document type: LAB_REPORT.",
            "Patient on record: Test Person, sex unknown, born unknown, age unknown.",
            "Today is 2026-11-03. Visit date if known: unknown.",
            "Known medicines (hints only; never add one unless visible on the page):",
            "Lab catalog and aliases (mapping hints only):",
            "- HB: Hemoglobin; aliases=Hb|Haemoglobin",
        ) + rules

        assertEquals(expected.joinToString("\n", postfix = "\n"), ExtractionPrompt.base(input))
    }

    @Test
    fun documentTextBlockMatchesTheGeminiTextPart() {
        val withText = ExtractionInput(
            documentId = "d3",
            documentType = ExtractionDocumentType.OTHER,
            person = person,
            today = "2026-11-03",
            isHandwritten = false,
            text = "hello",
        )
        assertEquals("\n--- BEGIN DOCUMENT TEXT ---\nhello\n--- END DOCUMENT TEXT ---", ExtractionPrompt.documentTextBlock(withText))
        assertEquals(null, ExtractionPrompt.documentTextBlock(withText.copy(text = null, images = listOf(jpeg))))
        assertEquals(null, ExtractionPrompt.documentTextBlock(withText.copy(text = "  ", images = listOf(jpeg))))
    }
}
