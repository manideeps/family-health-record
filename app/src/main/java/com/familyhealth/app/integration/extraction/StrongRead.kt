package com.familyhealth.app.integration.extraction

import androidx.work.Data
import androidx.work.WorkInfo
import com.familyhealth.app.integration.claude.ClaudeModels
import com.familyhealth.app.integration.gemini.ExtractionInput
import com.familyhealth.app.integration.gemini.GeminiModelConfiguration

/**
 * "Read again with stronger model" (spec 6.3). Pure rules, kept apart from Android so they can be unit tested:
 * which model a stronger read uses, when the action is worth offering, how the request travels in WorkManager input,
 * and whether an earlier run is still waiting.
 */
object StrongRead {
    const val KEY_STRONG = "strong_model"

    /** The model a stronger read would use for the current provider settings. */
    fun modelFor(provider: ExtractionProvider, gemini: GeminiModelConfiguration): String = when (provider) {
        ExtractionProvider.CLAUDE -> ClaudeModels.STRONG
        ExtractionProvider.GEMINI -> gemini.handwrittenModel
    }

    /** Offered only when the latest reading did not already use that model; reading again with it would change nothing. */
    fun isWorthOffering(latestExtractionModel: String?, strongModel: String?): Boolean =
        strongModel != null && latestExtractionModel != strongModel

    fun inputData(strong: Boolean, documentId: String): Data = Data.Builder()
        .putString(ExtractionWorker.KEY_DOCUMENT_ID, documentId)
        .apply { if (strong) putBoolean(KEY_STRONG, true) }
        .build()

    fun isRequested(data: Data): Boolean = data.getBoolean(KEY_STRONG, false)

    /** Carries the request from the work input into what the engines see. */
    fun applyTo(input: ExtractionInput, data: Data): ExtractionInput =
        if (isRequested(data) && !input.strongModel) input.copy(strongModel = true) else input

    /** A queued, running or blocked run with the same unique name would make a new request with KEEP vanish silently. */
    fun isPending(states: List<WorkInfo.State>): Boolean = states.any {
        it == WorkInfo.State.ENQUEUED || it == WorkInfo.State.RUNNING || it == WorkInfo.State.BLOCKED
    }
}
