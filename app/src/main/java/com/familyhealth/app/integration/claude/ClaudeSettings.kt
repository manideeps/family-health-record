package com.familyhealth.app.integration.claude

import android.content.Context
import com.familyhealth.app.integration.security.KeystoreSecretStore

data class ClaudeModelConfiguration(
    val printedModel: String = ClaudeModels.DEFAULT_PRINTED,
    val handwrittenModel: String = ClaudeModels.DEFAULT_HANDWRITTEN,
) {
    init {
        require(ClaudeModels.isAllowedModelId(printedModel)) { "Printed model must be a supported Claude model id" }
        require(ClaudeModels.isAllowedModelId(handwrittenModel)) { "Handwritten model must be a supported Claude model id" }
    }

    companion object {
        /** Stored ids that are missing or not allowed fall back to the defaults. */
        fun resolve(storedPrinted: String?, storedHandwritten: String?): ClaudeModelConfiguration =
            ClaudeModelConfiguration(
                printedModel = storedPrinted?.takeIf(ClaudeModels::isAllowedModelId) ?: ClaudeModels.DEFAULT_PRINTED,
                handwrittenModel = storedHandwritten?.takeIf(ClaudeModels::isAllowedModelId) ?: ClaudeModels.DEFAULT_HANDWRITTEN,
            )
    }
}

/** What [ClaudeExtractionEngine] needs from its settings; a seam so the engine can be tested without Android. */
interface ClaudeEngineSettings {
    /** A fresh copy of the key on every call; the caller zeroes it. Null when no key is saved. */
    fun apiKey(): CharArray?
    fun modelConfiguration(): ClaudeModelConfiguration
    fun secondOpinionEnabled(): Boolean
}

/**
 * Claude key, model choices and second-opinion switch. There is no paid-tier attestation:
 * Anthropic API data is not used for model training by default.
 */
class ClaudeSettings(context: Context) : ClaudeEngineSettings {
    private val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val secrets = KeystoreSecretStore(context)

    fun saveApiKey(apiKey: CharArray) = secrets.put(API_KEY, apiKey)

    override fun apiKey(): CharArray? = secrets.get(API_KEY)

    fun clearApiKey() = secrets.remove(API_KEY)

    override fun modelConfiguration(): ClaudeModelConfiguration = ClaudeModelConfiguration.resolve(
        preferences.getString(PRINTED_MODEL, null),
        preferences.getString(HANDWRITTEN_MODEL, null),
    )

    /** Rejects ids that are not allowed Claude models; nothing is saved in that case. */
    fun saveModels(printed: String, handwritten: String) {
        val configuration = ClaudeModelConfiguration(printed, handwritten)
        preferences.edit()
            .putString(PRINTED_MODEL, configuration.printedModel)
            .putString(HANDWRITTEN_MODEL, configuration.handwrittenModel)
            .apply()
    }

    override fun secondOpinionEnabled(): Boolean = preferences.getBoolean(SECOND_OPINION, true)

    fun setSecondOpinionEnabled(enabled: Boolean) {
        preferences.edit().putBoolean(SECOND_OPINION, enabled).apply()
    }

    private companion object {
        const val PREFS = "claude_configuration"
        const val API_KEY = "claude_api_key"
        const val PRINTED_MODEL = "printed_model"
        const val HANDWRITTEN_MODEL = "handwritten_model"
        const val SECOND_OPINION = "second_opinion_enabled"
    }
}
