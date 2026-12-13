package com.familyhealth.app.integration.gemini

import android.content.Context
import com.familyhealth.app.integration.security.KeystoreSecretStore

data class GeminiModelConfiguration(
    val printedModel: String = DEFAULT_PRINTED_MODEL,
    val handwrittenModel: String = DEFAULT_HANDWRITTEN_MODEL,
) {
    init {
        require(isStableModelId(printedModel)) { "Printed model must be an explicit stable Gemini model id" }
        require(isStableModelId(handwrittenModel)) { "Handwritten model must be an explicit stable Gemini model id" }
    }

    companion object {
        // Verified against the official model catalog on 2026-09-16. These remain user-editable.
        const val DEFAULT_PRINTED_MODEL = "gemini-3.5-flash-lite"
        const val DEFAULT_HANDWRITTEN_MODEL = "gemini-2.5-pro"
        private val MODEL_ID = Regex("gemini-[a-z0-9.-]{3,64}")

        fun isStableModelId(value: String): Boolean =
            MODEL_ID.matches(value) &&
                !value.contains("preview") &&
                !value.contains("experimental") &&
                !value.endsWith("-latest")
    }
}

/**
 * The public Gemini API does not expose a reliable billing-status endpoint for an API key.
 * Extraction therefore requires an explicit, versioned user attestation in addition to key validation.
 */
class GeminiSettings(context: Context) {
    private val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val secrets = KeystoreSecretStore(context)

    fun saveApiKey(apiKey: CharArray) = secrets.put(API_KEY, apiKey)

    fun apiKey(): CharArray? = secrets.get(API_KEY)

    fun clearApiKey() = secrets.remove(API_KEY)

    fun setPaidTierAttestation(accepted: Boolean, atEpochMillis: Long = System.currentTimeMillis()) {
        preferences.edit()
            .putBoolean(PAID_TIER, accepted)
            .putLong(PAID_TIER_AT, if (accepted) atEpochMillis else 0L)
            .apply()
    }

    fun hasPaidTierAttestation(): Boolean = preferences.getBoolean(PAID_TIER, false)

    fun paidTierAttestedAt(): Long? = preferences.getLong(PAID_TIER_AT, 0L).takeIf { it > 0L }

    fun modelConfiguration(): GeminiModelConfiguration {
        val printed = preferences.getString(PRINTED_MODEL, null)
            ?.takeIf(GeminiModelConfiguration::isStableModelId)
            ?: GeminiModelConfiguration.DEFAULT_PRINTED_MODEL
        val handwritten = preferences.getString(HANDWRITTEN_MODEL, null)
            ?.takeIf(GeminiModelConfiguration::isStableModelId)
            ?: GeminiModelConfiguration.DEFAULT_HANDWRITTEN_MODEL
        return GeminiModelConfiguration(printed, handwritten)
    }

    fun saveModelConfiguration(configuration: GeminiModelConfiguration) {
        preferences.edit()
            .putString(PRINTED_MODEL, configuration.printedModel)
            .putString(HANDWRITTEN_MODEL, configuration.handwrittenModel)
            .apply()
    }

    fun secondOpinionEnabled(): Boolean = preferences.getBoolean(SECOND_OPINION, true)

    fun setSecondOpinionEnabled(enabled: Boolean) {
        preferences.edit().putBoolean(SECOND_OPINION, enabled).apply()
    }

    private companion object {
        const val PREFS = "gemini_configuration"
        const val API_KEY = "gemini_api_key"
        const val PAID_TIER = "paid_tier_attested"
        const val PAID_TIER_AT = "paid_tier_attested_at"
        const val PRINTED_MODEL = "printed_model"
        const val HANDWRITTEN_MODEL = "handwritten_model"
        const val SECOND_OPINION = "second_opinion_enabled"
    }
}
