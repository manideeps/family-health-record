package com.familyhealth.app.integration.extraction

import android.content.Context
import com.familyhealth.app.integration.claude.ClaudeSettings
import com.familyhealth.app.integration.gemini.GeminiExtractionResult
import com.familyhealth.app.integration.gemini.ExtractionInput
import com.familyhealth.app.integration.gemini.GeminiSettings

enum class ExtractionProvider { CLAUDE, GEMINI }

/**
 * Which AI provider reads documents. Claude is the default; Gemini stays available. Until someone picks one, an install
 * that is already set up for Gemini (and has no Claude key) keeps reading with Gemini, so updating the app never breaks it.
 */
class ExtractionProviderStore(private val context: Context) {
    private val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun provider(): ExtractionProvider {
        val stored = preferences.getString(PROVIDER, null)
        if (stored != null) return parse(stored)
        val gemini = GeminiSettings(context)
        return defaultFor(
            claudeKeyPresent = hasKey(ClaudeSettings(context).apiKey()),
            geminiReady = hasKey(gemini.apiKey()) && gemini.hasPaidTierAttestation(),
        )
    }

    fun setProvider(provider: ExtractionProvider) {
        preferences.edit().putString(PROVIDER, provider.name).apply()
    }

    companion object {
        private const val PREFS = "extraction_provider"
        private const val PROVIDER = "provider"

        internal fun parse(stored: String?): ExtractionProvider =
            ExtractionProvider.entries.firstOrNull { it.name == stored } ?: ExtractionProvider.CLAUDE

        /** With no stored choice: Gemini only for an install already set up for Gemini and not for Claude. */
        internal fun defaultFor(claudeKeyPresent: Boolean, geminiReady: Boolean): ExtractionProvider =
            if (geminiReady && !claudeKeyPresent) ExtractionProvider.GEMINI else ExtractionProvider.CLAUDE

        /** Claude needs a key. Gemini needs a key and the paid-tier attestation. */
        fun isReady(
            provider: ExtractionProvider,
            claudeKeyPresent: Boolean,
            geminiKeyPresent: Boolean,
            geminiPaidAttested: Boolean,
        ): Boolean = when (provider) {
            ExtractionProvider.CLAUDE -> claudeKeyPresent
            ExtractionProvider.GEMINI -> geminiKeyPresent && geminiPaidAttested
        }

        /** Whether the currently selected provider can read a document right now. */
        fun isReady(context: Context): Boolean {
            val claude = ClaudeSettings(context)
            val gemini = GeminiSettings(context)
            val claudeKeyPresent = hasKey(claude.apiKey())
            val geminiKeyPresent = hasKey(gemini.apiKey())
            return isReady(
                ExtractionProviderStore(context).provider(),
                claudeKeyPresent,
                geminiKeyPresent,
                gemini.hasPaidTierAttestation(),
            )
        }

        private fun hasKey(key: CharArray?): Boolean {
            if (key == null) return false
            val present = key.isNotEmpty()
            key.fill('\u0000')
            return present
        }
    }
}

/** Sends each document to the provider chosen at that moment, so a settings change applies to the next job. */
class RoutingDocumentReader(
    private val provider: () -> ExtractionProvider,
    private val claude: DocumentReader,
    private val gemini: DocumentReader,
) : DocumentReader {
    override suspend fun extract(input: ExtractionInput): GeminiExtractionResult = when (provider()) {
        ExtractionProvider.CLAUDE -> claude.extract(input)
        ExtractionProvider.GEMINI -> gemini.extract(input)
    }
}
