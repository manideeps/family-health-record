package com.familyhealth.app.ui

import androidx.compose.runtime.saveable.Saver
import com.familyhealth.app.domain.model.ReviewDraft
import com.familyhealth.app.domain.review.ReviewPresentation
import com.familyhealth.app.domain.review.ReviewedExtractionMapper
import java.util.UUID
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * What Review keeps across a configuration change, and what it deliberately does not (DESIGN-V3 slice 7, R-8).
 *
 * - The editor's unsaved edits: only the mapper's `_reviewEditor` object is saved (never the whole extraction, which
 *   could exceed the Bundle limit), keyed by `extraction.id`. On restore it is merged into the draft's `correctedJson`
 *   and read back through [ReviewedExtractionMapper.parse], so the mapper's own rules apply (it honours the saved
 *   `checked` flags only because the merged JSON differs from the raw JSON).
 * - "This is the right person": survives a configuration change only. The saved value carries [processToken], a random
 *   value made once per process, plus the extraction and owner it was ticked for; any mismatch restores `false`. Process
 *   death therefore always asks again, as does any other document or owner.
 * - The daily high-alert acknowledgement is not restored: the mapper never writes it into `_reviewEditor`, so a restored
 *   editor starts with it cleared and the person ticks it again.
 */
internal object ReviewSavedState {
    /** Must stay equal to the mapper's editor-state key; a unit test fails if `draftJson` ever stops writing it. */
    const val EDITOR_KEY = "_reviewEditor"

    /** Above this many characters the editor is not saved, so a huge draft can never overflow the saved-state Bundle. */
    const val MAX_EDITOR_CHARS = 200_000

    /** Random per process: a value saved by an earlier process can never match it. Mutable only so tests can simulate process death. */
    @Volatile internal var processToken: String = newToken()

    private fun newToken() = UUID.randomUUID().toString()

    internal fun simulateNewProcessForTest() {
        processToken = newToken()
    }

    private val json = Json { ignoreUnknownKeys = true }

    /** The `_reviewEditor` object of [ReviewedExtractionMapper.draftJson], or null if it cannot be produced or is too large. */
    fun encodeEditor(edited: ReviewPresentation): String? {
        val editor = runCatching {
            json.parseToJsonElement(ReviewedExtractionMapper.draftJson(edited)).jsonObject[EDITOR_KEY] as? JsonObject
        }.getOrNull() ?: return null
        return editor.toString().takeIf { it.length <= MAX_EDITOR_CHARS }
    }

    /** Merges [editorJson] into the draft's current `correctedJson` and parses it with the mapper; null if anything is off. */
    fun restoreEdited(draft: ReviewDraft, editorJson: String): ReviewPresentation? = runCatching {
        val editor = json.parseToJsonElement(editorJson) as JsonObject
        val root = json.parseToJsonElement(draft.correctedJson).jsonObject.toMutableMap()
        root[EDITOR_KEY] = editor
        ReviewedExtractionMapper.parse(draft.copy(correctedJson = JsonObject(root).toString()))
    }.getOrNull()
}

/**
 * Saver for the editor's `edited` value. [fallback] is what the draft parses to without edits: it is the value when
 * nothing was saved, when the saved edits belong to another extraction, or when they cannot be read back. Restore is
 * never allowed to return null because the state wrapper would then hold a null.
 */
internal fun reviewEditedSaver(
    draft: ReviewDraft,
    fallback: ReviewPresentation,
    finish: (ReviewPresentation) -> ReviewPresentation = { it },
): Saver<ReviewPresentation, Any> = Saver(
    save = { edited ->
        if (edited == fallback) null
        else ReviewSavedState.encodeEditor(edited)?.let { arrayListOf(draft.extraction.id, it) }
    },
    restore = { saved ->
        val parts = saved as? List<*>
        val editor = parts?.takeIf { it.size == 2 && it[0] == draft.extraction.id }?.get(1) as? String
        editor?.let { ReviewSavedState.restoreEdited(draft, it) }?.let(finish) ?: fallback
    },
)

/** "I confirm this is the right person": see [ReviewSavedState]. Only a `true` saved by this process for the same extraction and owner is restored. */
internal fun reviewPersonCheckedSaver(
    extractionId: String,
    personId: String?,
    token: String = ReviewSavedState.processToken,
): Saver<Boolean, Any> = Saver(
    save = { checked -> arrayListOf(token, extractionId, personId.orEmpty(), checked) },
    restore = { saved ->
        val parts = saved as? List<*>
        parts != null && parts.size == 4 && parts[0] == token && parts[1] == extractionId &&
            parts[2] == personId.orEmpty() && parts[3] == true && personId != null
    },
)

/** The "next visit looks right" tick: kept across restoration only for the same extraction. */
internal fun reviewVisitCheckedSaver(extractionId: String): Saver<Boolean, Any> = Saver(
    save = { checked -> arrayListOf(extractionId, checked) },
    restore = { saved ->
        val parts = saved as? List<*>
        parts != null && parts.size == 2 && parts[0] == extractionId && parts[1] == true
    },
)

/** A pending-exit choice, saved by name. */
internal inline fun <reified E : Enum<E>> enumNameSaver(): Saver<E?, Any> = Saver(
    save = { it?.name },
    restore = { name -> enumValues<E>().firstOrNull { it.name == name } },
)
