package com.familyhealth.app.integration.extraction

import com.familyhealth.app.integration.gemini.ExtractionInput
import com.familyhealth.app.integration.gemini.GeminiExtractionResult

/** Reads one prepared document with an AI provider. Failures are thrown as [com.familyhealth.app.integration.gemini.GeminiFailure]. */
interface DocumentReader {
    suspend fun extract(input: ExtractionInput): GeminiExtractionResult
}
