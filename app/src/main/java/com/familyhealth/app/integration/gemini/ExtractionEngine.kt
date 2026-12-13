package com.familyhealth.app.integration.gemini

import android.util.Base64
import com.familyhealth.app.integration.extraction.DocumentReader
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class ExtractionEngine(
    private val settings: GeminiSettings,
    private val client: GeminiApiClient,
    private val json: Json = Json { prettyPrint = false },
) : DocumentReader {
    override suspend fun extract(input: ExtractionInput): GeminiExtractionResult {
        if (!settings.hasPaidTierAttestation()) {
            throw GeminiFailure.Configuration(
                "Extraction is disabled until the user confirms that billing is enabled for this Gemini API key.",
            )
        }
        val apiKey = settings.apiKey()
            ?: throw GeminiFailure.Configuration("No Gemini API key is configured")
        val models = settings.modelConfiguration()
        val model = primaryModel(models, input)
        val result = client.generate(apiKey, model, createRequest(input).toString())
        var inputTokens = result.inputTokens ?: 0
        var outputTokens = result.outputTokens ?: 0
        var secondOpinionJson: String? = null
        var disagreementsList = emptyList<String>()
        if (input.isHandwritten && settings.secondOpinionEnabled()) {
            val second = client.generate(apiKey, models.printedModel, createRequest(input).toString())
            secondOpinionJson = second.rawJson
            disagreementsList = ExtractionJsonPostProcessor.disagreements(result.rawJson, second.rawJson)
            inputTokens += second.inputTokens ?: 0
            outputTokens += second.outputTokens ?: 0
        }
        val costMicros = GeminiCostEstimator.estimateMicros(model, inputTokens, outputTokens)
        return GeminiExtractionResult(
            rawJson = result.rawJson,
            model = result.requestedModel,
            modelVersion = result.modelVersion,
            promptVersion = PROMPT_VERSION,
            inputTokens = inputTokens,
            outputTokens = outputTokens,
            costMicros = costMicros,
            fieldConfidence = ExtractionJsonPostProcessor.fieldConfidenceMap(result.rawJson),
            secondOpinionJson = secondOpinionJson,
            disagreements = disagreementsList,
            fieldRegions = ExtractionJsonPostProcessor.fieldRegions(result.rawJson),
        )
    }

    fun createRequest(input: ExtractionInput): JsonObject = buildJsonObject {
        put("contents", buildJsonArray {
            add(buildJsonObject {
                put("role", "user")
                put("parts", buildJsonArray {
                    add(buildJsonObject { put("text", prompt(input)) })
                    input.text?.takeIf { it.isNotBlank() }?.let { sourceText ->
                        add(buildJsonObject {
                            put("text", "\n--- BEGIN DOCUMENT TEXT ---\n$sourceText\n--- END DOCUMENT TEXT ---")
                        })
                    }
                    input.images.forEach { image ->
                        add(buildJsonObject {
                            put("inlineData", buildJsonObject {
                                put("mimeType", image.mimeType)
                                put("data", Base64.encodeToString(image.bytes, Base64.NO_WRAP))
                            })
                        })
                    }
                })
            })
        })
        put("generationConfig", buildJsonObject {
            put("responseMimeType", "application/json")
            put("responseJsonSchema", ExtractionSchemas.forType(input.documentType))
            put("temperature", 0.1)
            if (input.isHandwritten && input.images.isNotEmpty()) {
                put("mediaResolution", "MEDIA_RESOLUTION_HIGH")
            }
        })
    }

    private fun prompt(input: ExtractionInput): String = ExtractionPrompt.base(input)

    companion object {
        /** A stronger-model read uses the configured handwritten (pro) model for every page type. */
        fun primaryModel(models: GeminiModelConfiguration, input: ExtractionInput): String =
            if (input.strongModel || input.isHandwritten) models.handwrittenModel else models.printedModel

        // v2: row-level regions, and `page` is stated to be 1-based (v1 never said; see ReviewRegions).
        const val PROMPT_VERSION = "medical-extraction-v2"
    }
}

/** Prompt text shared by the AI providers. [base] is exactly what Gemini has always been sent. */
object ExtractionPrompt {
    /** How many known medicines the prompt lists; the hints builder puts the household's own catalog entries first so they are not cut. */
    const val MAX_KNOWN_MEDICINES = 60

    fun base(input: ExtractionInput): String = buildString {
        appendLine("You are extracting one medical document for a private family health record.")
        appendLine("Document type: ${input.documentType.name}.")
        appendLine("Patient on record: ${input.person.name}, sex ${input.person.sex ?: "unknown"}, born ${input.person.dateOfBirth ?: "unknown"}, age ${input.person.ageToday ?: "unknown"}.")
        appendLine("Today is ${input.today}. Visit date if known: ${input.visitDate ?: "unknown"}.")
        appendLine("Known medicines (hints only; never add one unless visible on the page):")
        input.knownMedicines.take(MAX_KNOWN_MEDICINES).forEach { medicine ->
            appendLine("- ${medicine.brand.orEmpty()} | ${medicine.salt.orEmpty()} | ${medicine.strength.orEmpty()} | ${medicine.form.orEmpty()}")
        }
        if (input.documentType == ExtractionDocumentType.LAB_REPORT) {
            appendLine("Lab catalog and aliases (mapping hints only):")
            input.labCatalog.take(200).forEach { hint ->
                appendLine("- ${hint.code}: ${hint.displayName}; aliases=${hint.aliases.joinToString("|")}")
            }
        }
        appendLine("Rules:")
        appendLine("1. Transcribe the text as written before interpreting it.")
        appendLine("2. Never invent a value or medicine. Set unreadable=true and leave interpretations null when unclear.")
        appendLine("3. Keep doses, values, units, flags, and reference ranges exactly as printed. Do not convert units.")
        appendLine("4. Resolve relative dates using today's date and the visit date, but preserve the original wording.")
        appendLine("5. Give confidence from 0 to 1 for each field that supports it.")
        appendLine("6. When a field or row location is visible, include region {page,x,y,width,height} with normalized 0–1 coordinates. page is 1-based: the first page is page 1. Give a region for each medicine, lab result, vital and vaccine row.")
        appendLine("7. Return only JSON matching the supplied schema.")
    }

    /** The document text as a separate block, exactly as Gemini receives it; null when there is no text. */
    fun documentTextBlock(input: ExtractionInput): String? =
        input.text?.takeIf { it.isNotBlank() }?.let { sourceText ->
            "\n--- BEGIN DOCUMENT TEXT ---\n$sourceText\n--- END DOCUMENT TEXT ---"
        }

    /** Claude gets no response schema, so the schema travels in the prompt and the reply must be one bare JSON object. */
    fun forClaude(input: ExtractionInput): String = buildString {
        append(base(input))
        appendLine("Return only one JSON object, with no Markdown fence or commentary, that conforms to this JSON Schema:")
        appendLine(ExtractionSchemas.forType(input.documentType).toString())
        documentTextBlock(input)?.let { append(it) }
    }
}
